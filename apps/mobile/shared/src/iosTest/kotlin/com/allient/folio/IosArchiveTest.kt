package com.allient.folio

import okio.use
import okio.buffer
import okio.Path
import com.squareup.zstd.okio.zstdCompress
import com.allient.folio.reader.ReaderJson
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.LibrarySettings
import okio.ByteString.Companion.decodeBase64
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IosArchiveTest {
    private val directory = NSTemporaryDirectory() + "folio-archive-test-" + newId()
    private val archives by lazy {
        FileSystem.SYSTEM.createDirectories("$directory/media".toPath())
        IosArchives("$directory/media", "$directory/scratch")
    }

    @AfterTest fun clean() = FileSystem.SYSTEM.deleteRecursively(directory.toPath())

    @Test fun anExportedNotebookComesBackWithItsPagesTextAndPictureUnderNewIds() {
        archives
        val picture = "$directory/media/photo.jpg"
        val bytes = ByteArray(200_000) { (it * 31).toByte() }
        FileSystem.SYSTEM.write(picture.toPath()) { write(bytes) }
        val page = NotebookPage(template = "grid", texts = listOf(InkText(text = "Corazón 𝛂", x = .2f, y = .3f)), images = listOf(InkImage(path = picture)))
        val note = Notebook(title = "Heart / notes", pages = listOf(page, NotebookPage(paperColor = "beige")))

        val path = archives.export(note)
        assertTrue(path.endsWith("/Heart _ notes.folio"))
        val read = archives.read(path).notebooks.single()

        assertNotEquals(note.id, read.id)
        assertEquals(note.title, read.title)
        assertEquals(listOf("grid", note.pages[1].template), read.pages.map { it.template })
        assertEquals("beige", read.pages[1].paperColor)
        assertEquals("Corazón 𝛂", read.pages[0].texts.single().text)
        val copied = read.pages[0].images.single().path
        assertNotEquals(picture, copied)
        assertContentEquals(bytes, FileSystem.SYSTEM.read(copied.toPath()) { readByteArray() })
    }

    @Test fun aLibraryBackupBringsNotebooksInTheirFoldersAndBooksWithTheirMarks() {
        archives
        val folder = NoteFolder("f", "Cardiology")
        val note = Notebook(title = "Heart", folderId = "f", pages = listOf(NotebookPage()))
        val book = ReaderDocument(id = "b", title = "Atlas", format = "pdf", path = "", contentHash = "h", folderId = "f")
        val mark = ReaderAnnotation("m", "b", AnnotationKind.HIGHLIGHT, "{\"page\":1}", quote = "atrium", createdAt = 1, updatedAt = 1)
        val library = StringBuilder(ArchiveJson.libraryHead(LibrarySettings(folders = listOf(folder)), listOf(note.id to "notebooks/n/notebook.json.zst")).dropLast(1))
        library.append(",\"reader\":")
        ReaderJson.writeLibrary(listOf(book), { _, each -> each(mark) }) { _, text -> library.append(text) }
        library.append("}")
        fun file(name: String, text: String, compressed: Boolean): Path {
            val path = "$directory/$name".toPath()
            val sink = FileSystem.SYSTEM.sink(path)
            (if (compressed) sink.zstdCompress() else sink).buffer().use { it.writeUtf8(text) }
            return path
        }
        val archive = "$directory/library.folio".toPath()
        FileSystem.SYSTEM.write(archive) {
            with(archives) {
                writeStoredZip(listOf(
                    "manifest.json" to file("manifest", ArchiveJson.manifest("library", 1, 1, "libraryPath", "library.json.zst"), false),
                    "notebooks/n/notebook.json.zst" to file("note", NotebookJson.notebook(note), true),
                    "library.json.zst" to file("index", library.toString(), true),
                ))
            }
        }

        val imported = archives.read(archive.toString())

        val moved = imported.settings.folders.single()
        assertEquals("Cardiology", moved.name)
        assertNotEquals("f", moved.id)
        assertEquals(moved.id, imported.notebooks.single().folderId)
        val (restored, marks) = imported.books.single()
        assertEquals(moved.id, restored.folderId)
        assertEquals("h", restored.contentHash)
        assertEquals("atrium", marks.single().quote)
    }

    @Test fun anExportedLibraryComesBackAndNeverHoldsWhatAndroidWouldRefuse() {
        archives
        val note = Notebook(title = "Heart", folderId = "f", pages = listOf(NotebookPage()))
        val trashed = Notebook(title = "Old", deletedAt = 5, pages = listOf(NotebookPage()))
        val book = ReaderDocument(id = "b", title = "Atlas", format = "pdf", path = "b.pdf", contentHash = "h", folderId = "gone")
        val mark = ReaderAnnotation("m", "b", AnnotationKind.BOOKMARK, "{\"page\":1}", createdAt = 1, updatedAt = 1)
        val twice = ImportedBook(book.copy(id = "c"), listOf(mark.copy(id = "n", documentId = "c")))

        val path = archives.exportLibrary(listOf(note, trashed), LibrarySettings(folders = listOf(NoteFolder("f", "Cardiology"))),
            listOf(ImportedBook(book, listOf(mark)), twice))
        val read = archives.read(path)

        assertEquals(listOf("Heart", "Old"), read.notebooks.map { it.title })
        assertEquals(read.settings.folders.single().id, read.notebooks[0].folderId)
        assertEquals(5L, read.notebooks[1].deletedAt)
        val (document, marks) = read.books.single()
        assertEquals(null, document.folderId)
        assertEquals("", document.path)
        assertEquals(2, marks.size)
    }

    @Test fun aFileThatIsNotAnArchiveImportsNothing() {
        archives
        val path = "$directory/bad.folio"
        FileSystem.SYSTEM.write(path.toPath()) { writeUtf8("not a zip") }
        assertFailsWith<ArchiveException> { archives.read(path) }
        assertTrue(FileSystem.SYSTEM.list("$directory/media".toPath()).isEmpty())
    }

    @Test fun aNotebookExportedByAndroidKeepsItsShapeTextAndPicture() {
        archives
        val path = "$directory/android.folio"
        FileSystem.SYSTEM.write(path.toPath()) { write(ANDROID_ARCHIVE.decodeBase64()!!) }

        val note = archives.read(path).notebooks.single()

        assertEquals("From Android", note.title)
        val page = note.pages.single()
        assertEquals("grid", page.template)
        assertEquals("Aurícula 𝛂", page.texts.single().text)
        val stroke = page.strokes.single()
        assertEquals("shape-v1", stroke.engine)
        assertTrue(stroke.filled)
        assertEquals(-65536, stroke.fillColor)
        assertEquals(20L, stroke.points[1].elapsedMillis)
        assertTrue(FileSystem.SYSTEM.exists(page.images.single().path.toPath()))
    }
}

/** Written by Android's `NotebookFiles.exportBackup` (deflated manifest entry included). */
private val ANDROID_ARCHIVE = (
        "UEsDBBQACAgIAPawk10AAAAAAAAAAAAAAAANAAAAbWFuaWZlc3QuanNvbnWPwW7CMAyG38VXSkcZoyI3tBeYtGknLiZ11UAbR06KVKa9O6Yrgw" +
        "tH258///6BmqXDBAYwhNZZTI797uXkq7zm1nGOYht3otnZBcgm+pskKgamyGCafw2BVOI50Z75qKgVwkTVVt1FuSnL1/Vi/bZa6IrlLgjFPwWo" +
        "eHaOqZofotbZv+LTNtShAr14M2YxcWyZG2GWirduLyjDc3oCTKEweStD0FRgamwj3a+9c+/T+NCt84Gpefgov8bLNSj8XgBQSwcIbC7w/cEAAA" +
        "A1AQAAUEsDBAoAAAgAAPawk1314YuwUQMAAFEDAAARAAAAbm90ZWJvb2suanNvbi56c3QotS/9AFgsGgD296ExcEmSB/z//07PquKqzvlD+giZ" +
        "ZQna1j4l1hjZofshjfyvFSCII9tYueVKWCtS+v8QApEAkgCXANJN1JRTiP9qALt5xZl8f6GQnrMrnu8zy+eKl4ZT/NMutI9DA9jNrUyf9PbnY9" +
        "lHwb5LbfAnkH2+sU5hN964LuBzvZXe2qcb9iTwih+YD+Frgty47ePe0ZCEHM49p2DnAPOzT4bRp2dd8LwBGhYLHtCw3+aa+7Qzptycx4uSIqTR" +
        "iF4phtRajqRsh7+TDXvWnhA42qWByAj+VtsHOVpDEGy82EWAtZXOt7bSPq0a6BlXNMr9fL1ib/RJsN8q16tjpU9DEgn2Y0aO8JlG9xibo0dKaM" +
        "oYUXuSobnaQkh7GtVkDwvOTR+HiPkPcrF9noEz7LexNrXRp1UDfggv0LB/4bdPP9yKH8Lt32ozY8FKw/7slll8QpNjUirj84XaU46OSBlKAtKZ" +
        "ztjzL65SreOflyGr9Vz72CX26eY6goU2lyx2sLVgv4Ta9EFesl5aT6mDrXWslLyV1mkKFSxkaHDLkBcwYEaAht3tzfeaU4hcE7V3ESGJZEh5dK" +
        "Tc+6QhKcIhIq2WSK2diAS7qdZWA/Mbxu33UU3zmIHooxIJdoSeUBemzwFbkWeF0AdRyzmHKNmn8d9q/9YBDVvRMAIRq/EgFxsTQ1hCXkuJJRLs" +
        "rFDqK/o81xLFkmMhENRSiFLpMaWUyySaZsHyAUuyIdO5Y9GhJJOI/BOG6FoROXPTlUsADpr8TeMNW5Gd6dMPOeh0P2V8D7EXH3qOMsRkZIgmy1" +
        "Py1KL2cYg4YEtgwFRLFzDV0j4pe15wH2Qx5liynjoSSUGEJb6CPffpW90yDXve+qDcGkeogSSiECRIISQSzUxNYYYDUAIhZMrUAxLAYOGES41Z" +
        "mLQt178DMqWRaklNAJgIbexGwcLxtVftZqKGyxAkKB4VuOyA9F5D9V2F4uliE7jzMWiWNbGqADTtpaT5Bo+iWCUtAhkftR4yo4GWuDI23+km9v" +
        "jC7WstYKb6SO+8IU11rA+LGLFDJB+HLRbGTNwH1Vtgjzd2gBkF1xTyDYslnxGMINgh+TgkcoNS/dzyn81ByC5jTzjcLhuCxFUBAABQSwMECgAA" +
        "CAAA9rCTXYe0uellAAAAZQAAADUAAABhc3NldHMvY2ExYWQ3NGEtYjIyZi00OGVhLWI4YzAtN2I0N2E3ZDY1YzA0X2Nyb3NzLnBuZ4lQTkcNCh" +
        "oKAAAADUlIRFIAAAAIAAAACAgGAAAAxA++iwAAAAFzUkdCAK7OHOkAAAAEc0JJVAgICAh8CGSIAAAAD0lEQVQYlWNgGAUMDAwMAAEIAAF9QaXO" +
        "AAAAAElFTkSuQmCCUEsBAhQAFAAICAgA9rCTXWwu8P3BAAAANQEAAA0AAAAAAAAAAAAAAAAAAAAAAG1hbmlmZXN0Lmpzb25QSwECCgAKAAAIAA" +
        "D2sJNd9eGLsFEDAABRAwAAEQAAAAAAAAAAAAAAAAD8AAAAbm90ZWJvb2suanNvbi56c3RQSwECCgAKAAAIAAD2sJNdh7S56WUAAABlAAAANQAA" +
        "AAAAAAAAAAAAAAB8BAAAYXNzZXRzL2NhMWFkNzRhLWIyMmYtNDhlYS1iOGMwLTdiNDdhN2Q2NWMwNF9jcm9zcy5wbmdQSwUGAAAAAAMAAwDdAA" +
        "AANAUAAAAA"
    )
