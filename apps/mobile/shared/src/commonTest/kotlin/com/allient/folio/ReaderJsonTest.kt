package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReaderJsonTest {
    private val book = ReaderDocument("b1", "Title / \"quoted\"", "Ana", "pdf", "/files/media/b1.pdf", "/files/media/b1.jpg", "hash", 12, "loc", 0.5, 7, "content://x", "f1", true, 3, 0)
    private val note = ReaderAnnotation("a1", "b1", AnnotationKind.NOTE, "{\"page\":2}", "quote", "note\nline", -256, 5, 6)

    @Test fun aBookAndAnAnnotationRoundTrip() {
        val reader = NotebookJsonReader()
        assertEquals(book, ReaderJson.readDocument(reader.metadata(ReaderJson.document(book))))
        assertEquals(note, ReaderJson.readAnnotation(reader.metadata(ReaderJson.annotation(note))))
    }

    @Test fun keysAndNumbersAreSpelledAsTheyAlwaysWere() {
        assertEquals(
            "{\"id\":\"b1\",\"title\":\"T\",\"author\":\"\",\"format\":\"pdf\",\"path\":\"p\",\"cover\":{\"path\":\"c\"},\"hash\":\"h\",\"pageCount\":0,\"locator\":\"\",\"progress\":1,\"openedAt\":0,\"sourceUri\":\"\",\"favorite\":false,\"createdAt\":0,\"deletedAt\":0}",
            ReaderJson.document(ReaderDocument("b1", "T", format = "pdf", path = "p", coverPath = "c", contentHash = "h", progress = 1.0)),
        )
    }

    @Test fun aBackedUpBookHasNoPathsAndLeavesItsAnnotationsOpen() {
        assertEquals(
            "{\"id\":\"b1\",\"title\":\"T\",\"author\":\"\",\"format\":\"pdf\",\"path\":\"\",\"cover\":{\"path\":\"\"},\"hash\":\"h\",\"pageCount\":0,\"locator\":\"\",\"progress\":0,\"openedAt\":0,\"sourceUri\":\"\",\"favorite\":false,\"createdAt\":0,\"deletedAt\":0,\"annotations\":[",
            ReaderJson.bookStart(ReaderDocument("b1", "T", format = "pdf", path = "p", coverPath = "c", contentHash = "h")),
        )
    }

    @Test fun theLibraryIsWrittenAndReadBackPieceByPiece() {
        val settings = LibrarySettings(listOf(NoteFolder("f1", "Folder", "sage", "classic", 0, parentId = null)), setOf("tpl"))
        val out = StringBuilder(ArchiveJson.libraryHead(settings, listOf("n" to "notebooks/n/notebook.json.zst")).dropLast(1)).append(",\"reader\":")
        ReaderJson.writeLibrary(listOf(book, book.copy(id = "b2", contentHash = "h2")), { id, each -> if (id == "b1") listOf(note, note.copy(id = "a2")).forEach(each) }) { _, text -> out.append(text) }
        out.append("}")
        val reader = LibraryJsonReader(LibraryLimits(1 shl 20, 1 shl 20, 1 shl 20)) { _, message -> throw IllegalStateException(message) }
        val index = reader.readIndex { StringCharSource(out.toString()) }
        assertEquals(1, index.getInt("schemaVersion"))
        assertEquals(2, index.getObject("reader").getArray("documents").length)
        assertEquals(listOf("downloadedTemplates", "folders", "notebooks", "reader", "schemaVersion"), index.keys().sorted())
        val seen = mutableListOf<String>()
        reader.readAnnotations({ StringCharSource(out.toString()) }) { position, json -> seen += "$position ${json.getString("id")}" }
        assertEquals(listOf("0 a1", "0 a2"), seen)
    }

    @Test fun aDuplicateFieldAndATooLargeLibraryAreRefused() {
        val problems = mutableListOf<LibraryProblem>()
        val reader = LibraryJsonReader(LibraryLimits(100, 100, 100)) { problem, message -> problems += problem; throw IllegalStateException(message) }
        assertFailsWith<IllegalStateException> { reader.readIndex { StringCharSource("{\"a\":1,\"a\":2}") } }
        assertFailsWith<IllegalStateException> { reader.readIndex { StringCharSource("{\"a\":\"" + "x".repeat(200_000) + "\"}") } }
        assertEquals(listOf(LibraryProblem.DAMAGED, LibraryProblem.TOO_LARGE), problems)
    }

    @Test fun theManifestAndTheLibraryRowRoundTrip() {
        val manifest = NotebookJsonReader().metadata(ArchiveJson.manifest("library", 99, 3, "libraryPath", "library.json.zst"))
        assertEquals("library", manifest.optString("archiveType")); assertEquals(3, manifest.optInt("notebookCount")); assertEquals(ArchiveFormat.ARCHIVE, manifest.optString("format"))
        val settings = LibrarySettings(listOf(NoteFolder("f1", "Folder", "ink", "mosaic", 9, parentId = "f0")), setOf("a", "b"))
        assertEquals(settings, LibrarySettingsJson.read(LibrarySettingsJson.write(settings)))
    }
}
