package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderJson
import com.allient.folio.reader.ReaderPart
import java.io.StringReader
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The reader's books and annotations, the manifest, the library head and the library row are written by shared code
 * ([ReaderJson], [ArchiveJson], [LibrarySettingsJson]) and `library.json` is read by [LibraryJsonReader]. Each must give
 * exactly what the org.json code it replaced gave ([LegacyReaderJson], [LegacyLibraryJson]).
 */
@RunWith(AndroidJUnit4::class)
class ReaderJsonTest {
    private val random = Random(42)
    private val texts = listOf("", "Plain", "Slash / and \\ and \"quote\"", "Tab\tNL\nCR\r\u0001 control", "ñandú 🖊️ 日本語 — dash", "</script>", "  spaced  ", "12345", "null", "{\"a\":1}")

    private fun text() = texts.random(random) + if (random.nextInt(3) == 0) random.nextInt().toString() else ""

    private fun document(index: Int) = ReaderDocument(
        id = "doc-$index", title = text(), author = text(), format = listOf("pdf", "epub").random(random), path = text(), coverPath = text(),
        contentHash = "h${random.nextLong()}", pageCount = random.nextInt(0, 5000), locator = text(),
        progress = listOf(0.0, 1.0, 0.5, 0.123456789, 1e-7, 3.0E10, random.nextDouble(), -0.0).random(random), openedAt = random.nextLong(0, Long.MAX_VALUE / 2),
        sourceUri = text(), folderId = listOf(null, "f1", "f/2").random(random), favorite = random.nextBoolean(), createdAt = random.nextLong(0, 1_900_000_000_000), deletedAt = listOf(0L, 5L).random(random),
    )

    private fun annotation(index: Int, doc: String) = ReaderAnnotation(
        id = "a-$index", documentId = doc, kind = AnnotationKind.values().random(random), anchor = "{\"page\":${random.nextInt(0, 50)},\"rects\":[[0.1,0.2,0.3,0.4]],\"t\":\"${texts.random(random).replace("\\", "\\\\").replace("\"", "\\\"").filter { it >= ' ' }}\"}",
        quote = text(), note = text(), color = random.nextInt(), createdAt = random.nextLong(0, 1_900_000_000_000), updatedAt = random.nextLong(0, 1_900_000_000_000),
    )

    @Test fun booksAndAnnotationsAreWrittenExactlyAsBefore() {
        repeat(2000) { index ->
            val doc = document(index)
            if (doc.progress.isFinite()) {
                assertEquals(LegacyReaderJson.writeDocument(doc).toString(), ReaderJson.document(doc))
                assertEquals(LegacyReaderJson.backupDocument(doc).toString(), ReaderJson.backupDocument(doc))
                assertEquals(LegacyReaderJson.backupDocument(doc).put("annotations", org.json.JSONArray()).toString().dropLast(2), ReaderJson.bookStart(doc))
            }
            val note = annotation(index, doc.id)
            assertEquals(LegacyReaderJson.writeAnnotation(note).toString(), ReaderJson.annotation(note))
        }
    }

    @Test fun booksAndAnnotationsReadExactlyAsBefore() {
        repeat(2000) { index ->
            val doc = document(index)
            val stored = LegacyReaderJson.writeDocument(doc).toString()
            assertEquals(LegacyReaderJson.readDocument(org.json.JSONObject(stored)), ReaderJson.readDocument(notebookReader.metadata(stored)))
            val note = annotation(index, doc.id)
            val storedNote = LegacyReaderJson.writeAnnotation(note).toString()
            assertEquals(LegacyReaderJson.readAnnotation(org.json.JSONObject(storedNote)), ReaderJson.readAnnotation(notebookReader.metadata(storedNote)))
        }
        // Values of an odd type, and a book from before favorites, creation times and Trash.
        for (stored in listOf(
            """{"id":5,"title":true,"format":"pdf","hash":"h","pageCount":"7","progress":"0.5","openedAt":"12","favorite":"TRUE","createdAt":-4,"deletedAt":"-1","cover":{"path":9},"folderId":"  "}""",
            """{"id":"a","title":"t","format":"epub","hash":"h","author":null,"cover":"none","folderId":7}""",
            """{"id":"a","title":"t","format":"epub","hash":"h","pageCount":3.9,"openedAt":1.0E3}""",
        )) assertEquals(LegacyReaderJson.readDocument(org.json.JSONObject(stored)), ReaderJson.readDocument(notebookReader.metadata(stored)))
        for (stored in listOf(
            """{"id":"a","documentId":"d","kind":"INK","anchor":"{}","color":"-5","createdAt":"7","updatedAt":8.0}""",
            """{"id":1,"documentId":2,"kind":"NOTE","anchor":3,"quote":null,"note":4.5,"color":12,"createdAt":1,"updatedAt":2}""",
        )) assertEquals(LegacyReaderJson.readAnnotation(org.json.JSONObject(stored)), ReaderJson.readAnnotation(notebookReader.metadata(stored)))
        // What cannot be read fails in both.
        for (stored in listOf("""{"title":"t","format":"pdf","hash":"h"}""", """{"id":"a","title":"t","format":"pdf"}""")) {
            val old = runCatching { LegacyReaderJson.readDocument(org.json.JSONObject(stored)) }.isFailure
            val new = runCatching { ReaderJson.readDocument(notebookReader.metadata(stored)) }.isFailure
            assertTrue(old && new)
        }
        assertTrue(runCatching { ReaderJson.readAnnotation(notebookReader.metadata("""{"id":"a","documentId":"d","kind":"NOPE","anchor":"{}","color":1,"createdAt":1,"updatedAt":1}""")) }.isFailure)
    }

    private fun library(): Pair<List<ReaderDocument>, Map<String, List<ReaderAnnotation>>> {
        val books = List(6) { document(it).copy(progress = random.nextInt(0, 100) / 100.0, id = "book-$it") }
        return books to books.associate { it.id to List(if (it.id == "book-2") 0 else random.nextInt(1, 6)) { n -> annotation(n, it.id) } }
    }

    @Test fun theReaderPartOfLibraryJsonIsWrittenExactlyAsBefore() {
        val (books, notes) = library()
        val old = LegacyReaderJson.library(books.map { it.copy(path = "", coverPath = "") }) { notes.getValue(it) }
        val parts = mutableListOf<Pair<ReaderPart, String>>()
        ReaderJson.writeLibrary(books, { id, action -> notes.getValue(id).forEach(action) }) { part, text -> parts += part to text }
        assertEquals(old, parts.joinToString("") { it.second })
        assertEquals(books.size, parts.count { it.first == ReaderPart.BOOK })
        assertEquals(notes.values.sumOf { it.size }, parts.count { it.first == ReaderPart.ANNOTATION })
        assertEquals("{\"version\":2,\"documents\":[", parts.first().second)
    }

    private fun settings(): LibrarySettings = LibrarySettings(
        folders = List(6) { NoteFolder("folder-$it", text(), listOf("sage", "ink").random(random), listOf("classic", "mosaic").random(random), listOf(0L, 99L).random(random), parentId = listOf(null, "folder-0").random(random)) },
        downloaded = setOf("b-template", "a/template", "c\"x"),
    )

    @Test fun manifestsHeadsSignatureAndLibraryRowAreWrittenExactlyAsBefore() {
        val settings = settings()
        val index = List(5) { "note-$it" to "notebooks/note-$it/notebook.json.zst" }
        assertEquals(LegacyReaderJson.libraryManifest(5, 1234567890123), ArchiveJson.manifest("library", 1234567890123, 5, "libraryPath", "library.json.zst"))
        assertEquals(LegacyReaderJson.notebookManifest(77), ArchiveJson.manifest("notebook", 77, 1, "notebookPath", "notebook.json.zst"))
        assertEquals(LegacyReaderJson.libraryHead(settings, index), ArchiveJson.libraryHead(settings, index))
        assertEquals(LegacyReaderJson.libraryHead(LibrarySettings(), emptyList()), ArchiveJson.libraryHead(LibrarySettings(), emptyList()))
        assertEquals(LegacyReaderJson.signatureHead(settings), ArchiveJson.signatureHead(settings))
        assertEquals(LegacyReaderJson.settingsRow(settings), LibrarySettingsJson.write(settings))
        assertEquals(LegacyReaderJson.readSettingsRow(LegacyReaderJson.settingsRow(settings)), LibrarySettingsJson.read(LegacyReaderJson.settingsRow(settings)))
        assertEquals(settings.copy(downloaded = settings.downloaded), LibrarySettingsJson.read(LibrarySettingsJson.write(settings)))
        assertEquals(LibrarySettings(), LibrarySettingsJson.read("{}"))
    }

    private val limits = BackupLimits()

    private fun libraryText(books: List<ReaderDocument>, notes: Map<String, List<ReaderAnnotation>>, settings: LibrarySettings): String {
        val head = ArchiveJson.libraryHead(settings, listOf("n" to "notebooks/n/notebook.json.zst"))
        val out = StringBuilder(head.dropLast(1)).append(",\"reader\":")
        ReaderJson.writeLibrary(books, { id, action -> notes.getValue(id).forEach(action) }) { _, text -> out.append(text) }
        return out.append("}").toString()
    }

    @Test fun libraryJsonReadsExactlyAsBefore() {
        val (books, notes) = library()
        val text = libraryText(books, notes, settings())
        val old = LegacyLibraryJson.readIndex({ StringReader(text) }, limits)
        val new = LibraryJson.readIndex({ StringReader(text) }, limits)
        assertEquals(old.toString(), new.toString())
        val oldNotes = mutableListOf<String>(); val newNotes = mutableListOf<String>()
        LegacyLibraryJson.readAnnotations({ StringReader(text) }, limits) { book, json -> oldNotes += "$book ${json}" }
        LibraryJson.readAnnotations({ StringReader(text) }, limits) { book, json -> newNotes += "$book ${json}" }
        assertEquals(oldNotes, newNotes)
        assertEquals(notes.values.sumOf { it.size }, newNotes.size)
        // A byte order mark and a library with no reader part.
        val bom = "\uFEFF$text"
        assertEquals(old.toString(), LibraryJson.readIndex({ StringReader(bom) }, limits).toString())
        val bare = ArchiveJson.libraryHead(LibrarySettings(), emptyList())
        assertEquals(LegacyLibraryJson.readIndex({ StringReader(bare) }, limits).toString(), LibraryJson.readIndex({ StringReader(bare) }, limits).toString())
    }

    private fun refused(text: String, limits: BackupLimits = this.limits): Pair<Boolean, Boolean> {
        fun fails(block: () -> Unit) = try { block(); false } catch (_: Exception) { true }
        return fails { LegacyLibraryJson.readIndex({ StringReader(text) }, limits) } to fails { LibraryJson.readIndex({ StringReader(text) }, limits) }
    }

    @Test fun libraryJsonRefusesWhatItRefusedBefore() {
        val (books, notes) = library()
        val good = libraryText(books, notes, settings())
        val broken = listOf(
            good.dropLast(10),                                                                       // cut short
            good + "x",                                                                              // trailing junk
            good.replaceFirst("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":2"),     // duplicate field
            good.replaceFirst("\"annotations\":[", "\"annotations\":[],\"annotations\":["),          // duplicate annotations
            good.replaceFirst(",\"annotations\":", ",\"notes\":"),                                   // a book with no annotation list
            "[]", "", "{", "{\"reader\":{\"documents\":[{\"annotations\":[1]}]}}",
        )
        broken.forEachIndexed { index, text -> val (old, new) = refused(text); assertEquals("case $index", old, new) }
        val tight = BackupLimits(metadataBytes = 300)
        val (old, new) = refused(good, tight)
        assertEquals("tight metadata limit: old=$old new=$new", true to true, old to new)
        val oneBook = BackupLimits(bookChars = 20)
        refused(good, oneBook).let { assertEquals(it.first, it.second) }
        // An annotation over its limit is refused while the annotations are read, in both. (The parser reads ahead in blocks, so the
        // annotation has to be well past a block.)
        val huge = notes.toMutableMap().also { it["book-0"] = listOf(annotation(0, "book-0").copy(note = "x".repeat(60_000))) }
        val text = libraryText(books, huge, settings())
        val small = BackupLimits(annotationChars = 20_000)
        fun annotationsFail(read: () -> Unit) = try { read(); false } catch (_: Exception) { true }
        assertTrue(annotationsFail { LegacyLibraryJson.readAnnotations({ StringReader(text) }, small) { _, _ -> } })
        assertTrue(annotationsFail { LibraryJson.readAnnotations({ StringReader(text) }, small) { _, _ -> } })
        assertTrue(!annotationsFail { LibraryJson.readAnnotations({ StringReader(text) }, BackupLimits()) { _, _ -> } })
    }
}
