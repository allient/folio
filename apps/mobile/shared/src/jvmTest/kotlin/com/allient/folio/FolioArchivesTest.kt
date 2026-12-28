package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The archive reader on the desktop's Java runtime: its ZIP, Zstandard and file code differ from the iPad's. */
class FolioArchivesTest {
    private val directory = createTempDirectory("folio-archives-test").toFile()
    private val media = File(directory, "media").apply { mkdirs() }
    private val archives = FolioArchives(media.path, File(directory, "scratch").path)

    @AfterTest fun clean() { directory.deleteRecursively() }

    private fun zip(vararg entries: Pair<String, String>) = File(directory, "made.folio").also { file ->
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, text) -> out.putNextEntry(ZipEntry(name)); out.write(text.toByteArray()); out.closeEntry() }
        }
    }

    @Test fun aNotebookComesBackWithItsInkTextAndPicture() {
        val picture = File(media, "photo.jpg").apply { writeBytes(ByteArray(200_000) { (it * 31).toByte() }) }
        val ink = InkStroke("Pencil", 0xFF252525.toInt(), 3f, listOf(InkPoint(.1f, .2f, .5f), InkPoint(.3f, .4f, .9f, 12)), engine = "jetpack-ink-v5")
        val page = NotebookPage(template = "grid", strokes = listOf(ink), texts = listOf(InkText(text = "Corazón 𝛂")), images = listOf(InkImage(path = picture.path)))

        val read = archives.read(archives.export(Notebook(title = "Heart", pages = listOf(page)))).notebooks.single()

        assertEquals("Heart", read.title)
        assertEquals(ink.points, read.pages[0].strokes.single().points)
        assertEquals("Corazón 𝛂", read.pages[0].texts.single().text)
        assertContentEquals(picture.readBytes(), File(read.pages[0].images.single().path).readBytes())
    }

    @Test fun aNotebookBringsItsCover() {
        val picture = File(media, "cover.jpg").apply { writeBytes(ByteArray(90_000) { (it * 7).toByte() }) }
        val read = archives.read(archives.export(Notebook(title = "Heart").withCover("own:" + picture.path))).notebooks.single()
        assertContentEquals(picture.readBytes(), File(read.coverImage).readBytes())
        assertEquals("art:waves", archives.read(archives.export(Notebook(title = "Sea").withCover("art:waves"))).notebooks.single().cover)
    }

    @Test fun aLibraryKeepsItsNotebooksInTheirFolders() {
        val folder = NoteFolder("f", "Cardiology")
        val path = archives.exportLibrary(listOf(Notebook(title = "Heart", folderId = "f"), Notebook(title = "Loose")), LibrarySettings(listOf(folder)), emptyList())
        val read = archives.read(path)
        assertEquals("Cardiology", read.settings.folders.single().name)
        assertEquals(listOf(read.settings.folders.single().id, null), read.notebooks.map { it.folderId })
    }

    @Test fun aLegacyArchiveWithPlainJsonOpens() {
        val file = zip("manifest.json" to ArchiveJson.manifest("notebook", 1, 1, "notebookPath", "notebook.json").replace(ArchiveFormat.ARCHIVE, ArchiveFormat.LEGACY_ARCHIVE),
            "notebook.json" to NotebookJson.notebook(Notebook(title = "Old")))
        assertEquals("Old", archives.read(file.path).notebooks.single().title)
    }

    @Test fun anUnsafeOrDamagedFileIsRefusedAndLeavesNothing() {
        val manifest = "manifest.json" to ArchiveJson.manifest("notebook", 1, 1, "notebookPath", "notebook.json")
        val outside = zip(manifest, "../outside.txt" to "x")
        assertFailsWith<ArchiveException> { archives.read(outside.path) }
        assertFailsWith<ArchiveException> { archives.read(zip(manifest, "notebook.json" to "{\"title\":").path) }
        assertFailsWith<ArchiveException> { archives.read(File(directory, "no.folio").apply { writeText("not a zip") }.path) }
        assertTrue(media.listFiles().orEmpty().isEmpty())
        assertTrue(directory.walk().none { it.name == "outside.txt" })
    }
}
