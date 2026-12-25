package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.EpubPosition
import com.allient.folio.reader.epubLocator
import com.allient.folio.reader.epubPosition
import com.allient.folio.reader.PdfInkStroke
import com.allient.folio.reader.pdfInkAnchor
import com.allient.folio.reader.pdfInkStroke
import kotlin.math.abs
import com.allient.folio.reader.PdfMarkRect
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.pdfAnchor
import com.allient.folio.reader.pdfAnchorRects
import com.allient.folio.reader.ReaderJson
import com.allient.folio.reader.readingNotes
import okio.FileSystem
import okio.HashingSource
import okio.blackholeSink
import okio.buffer
import okio.use
import okio.Path.Companion.toPath
import okio.SYSTEM

/**
 * The books on iOS. Each PDF is copied into Documents/books and listed in `knotes-reader.db`, with the same JSON a book
 * has on Android. The stored path is the file name only: the app's folder moves between installs.
 */
class IosBooks(private val directory: String = documentsPath("books"), database: String = documentsPath("knotes-reader.db")) {
    private val db = BundledSQLiteDriver().open(database).also {
        it.execSQL("CREATE TABLE IF NOT EXISTS documents(id TEXT PRIMARY KEY, payload TEXT NOT NULL)")
        it.execSQL("CREATE TABLE IF NOT EXISTS annotations(id TEXT PRIMARY KEY, document_id TEXT NOT NULL, payload TEXT NOT NULL, created_at INTEGER NOT NULL)")
    }
    var documents: List<ReaderDocument> by mutableStateOf(load())
        private set

    init {
        // The first iPad builds wrote their own id as the hash and "PDF" as the format, which Android can't match.
        documents.filter { it.format == "PDF" }.forEach { document ->
            val file = "$directory/${document.path}".toPath()
            val page = document.locator.toIntOrNull()
            put(document.copy(format = "pdf",
                contentHash = if (document.contentHash == document.id && FileSystem.SYSTEM.exists(file)) sha256(file) else document.contentHash,
                locator = if (page != null) pageLocator(page) else document.locator))
        }
    }

    private fun load(): List<ReaderDocument> {
        val statement = db.prepare("SELECT payload FROM documents")
        try {
            val reader = NotebookJsonReader()
            return buildList { while (statement.step()) add(ReaderJson.readDocument(reader.metadata(statement.getText(0)))) }
        } finally {
            statement.close()
        }
    }

    private fun put(document: ReaderDocument) {
        val statement = db.prepare("INSERT OR REPLACE INTO documents(id, payload) VALUES(?, ?)")
        try {
            statement.bindText(1, document.id)
            statement.bindText(2, ReaderJson.document(document))
            statement.step()
        } finally {
            statement.close()
        }
        documents = documents.filterNot { it.id == document.id } + document
    }

    /** Null when the library knows the book but not its file, as after restoring a backup: backups carry no books. */
    fun filePath(id: String): String? = documents.firstOrNull { it.id == id && it.path.isNotBlank() }?.let { "$directory/${it.path}" }

    /**
     * Copies the PDF or EPUB at [source] into the library; returns false when it could not. A book the library already knows,
     * by the content of its file, gets the file back and keeps its place, marks and folder.
     */
    fun import(source: String, title: String, pageCount: Int, folderId: String?): Boolean = try {
        val hash = sha256(source.toPath())
        val existing = documents.firstOrNull { it.contentHash == hash }
        val id = existing?.id ?: newId()
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        val format = if (source.endsWith(".epub", ignoreCase = true)) "epub" else "pdf"
        FileSystem.SYSTEM.copy(source.toPath(), "$directory/$id.$format".toPath())
        put(existing?.copy(path = "$id.$format", pageCount = pageCount, folderId = folderId ?: existing.folderId, deletedAt = 0)
            ?: ReaderDocument(id = id, title = title, format = format, path = "$id.$format", contentHash = hash, pageCount = pageCount, folderId = folderId, createdAt = nowMillis()))
        true
    } catch (_: okio.IOException) {
        false
    }

    /** Every book with its marks, for a library backup. */
    fun backup(): List<ImportedBook> = documents.map { ImportedBook(it, annotations(it.id)) }

    /** Adds the books and marks of a library backup, matching books already here by the content of their file. */
    fun restore(books: List<ImportedBook>) = books.forEach { (incoming, annotations) ->
        val found = documents.firstOrNull { it.contentHash == incoming.contentHash }
        val id = found?.id ?: newId()
        if (found == null) put(incoming.copy(id = id, path = "", coverPath = "", deletedAt = if (incoming.deletedAt > 0) nowMillis() else 0))
        else put(found.copy(folderId = incoming.folderId))
        val known = annotations(id).map { it.id }.toSet()
        annotations.filterNot { it.id in known }.forEach { save(it.copy(documentId = id)) }
    }

    private fun sha256(file: okio.Path): String = HashingSource.sha256(FileSystem.SYSTEM.source(file)).use { hashing ->
        hashing.buffer().readAll(blackholeSink())
        hashing.hash.hex()
    }
    private fun pageLocator(page: Int) = "{\"page\":$page}"

    private fun change(id: String, edit: (ReaderDocument) -> ReaderDocument) {
        documents.firstOrNull { it.id == id }?.let { put(edit(it)) }
    }
    fun opened(id: String) = change(id) { it.copy(openedAt = nowMillis()) }
    fun progress(id: String, page: Int, pageCount: Int) =
        change(id) { it.copy(locator = pageLocator(page), progress = if (pageCount > 1) page.toDouble() / (pageCount - 1) else 1.0) }
    fun savedPage(id: String): Int = documents.firstOrNull { it.id == id }?.locator?.takeIf { it.startsWith("{") }
        ?.let { NotebookJsonReader().metadata(it).optInt("page") } ?: 0
    fun format(id: String): String = documents.firstOrNull { it.id == id }?.format.orEmpty()
    fun epubPlace(id: String): EpubPosition? = documents.firstOrNull { it.id == id }?.let { epubPosition(it.locator) }
    fun epubProgress(id: String, href: String, progression: Double, total: Double) =
        change(id) { it.copy(locator = epubLocator(href, progression, total), progress = total.coerceIn(0.0, 1.0)) }
    fun move(id: String, folderId: String?) = change(id) { it.copy(folderId = folderId) }
    fun setFavorite(id: String, favorite: Boolean) = change(id) { it.copy(favorite = favorite) }
    fun trash(id: String) = change(id) { it.copy(deletedAt = nowMillis()) }
    fun restore(id: String) = change(id) { it.copy(deletedAt = 0) }

    /** Bookmarks and marks of a book, oldest first. */
    fun annotations(documentId: String): List<ReaderAnnotation> {
        val statement = db.prepare("SELECT payload FROM annotations WHERE document_id = ? ORDER BY created_at")
        try {
            statement.bindText(1, documentId)
            val reader = NotebookJsonReader()
            return buildList { while (statement.step()) add(ReaderJson.readAnnotation(reader.metadata(statement.getText(0)))) }
        } finally {
            statement.close()
        }
    }

    private fun save(annotation: ReaderAnnotation) {
        val statement = db.prepare("INSERT OR REPLACE INTO annotations(id, document_id, payload, created_at) VALUES(?, ?, ?, ?)")
        try {
            statement.bindText(1, annotation.id)
            statement.bindText(2, annotation.documentId)
            statement.bindText(3, ReaderJson.annotation(annotation))
            statement.bindLong(4, annotation.createdAt)
            statement.step()
        } finally {
            statement.close()
        }
    }

    fun removeAnnotation(id: String) {
        val statement = db.prepare("DELETE FROM annotations WHERE id = ?")
        try { statement.bindText(1, id); statement.step() } finally { statement.close() }
    }

    /** Adds the bookmark of [page], or removes it when the page has one. */
    fun toggleBookmark(documentId: String, page: Int, label: String) {
        val existing = annotations(documentId).firstOrNull { it.kind == AnnotationKind.BOOKMARK && it.page == page }
        if (existing != null) removeAnnotation(existing.id)
        else save(ReaderAnnotation(newId(), documentId, AnnotationKind.BOOKMARK, pdfAnchor(page), note = label, createdAt = nowMillis()))
    }

    /** Highlights or underlines the text boxed by [rects]. */
    fun mark(documentId: String, page: Int, rects: List<PdfMarkRect>, quote: String, underline: Boolean, color: Int, style: String) {
        if (rects.isEmpty()) return
        save(ReaderAnnotation(newId(), documentId, if (underline) AnnotationKind.UNDERLINE else AnnotationKind.HIGHLIGHT,
            pdfAnchor(page, rects).let { if (underline && style != "solid") it.dropLast(1) + ",\"underlineStyle\":\"$style\"}" else it },
            quote = quote, color = color, createdAt = nowMillis()))
    }

    /** "solid", "dashed" or "wavy", as Android's reader stores it in the anchor. */
    fun underlineStyle(annotation: ReaderAnnotation): String =
        listOf("dashed", "wavy").firstOrNull { annotation.anchor.contains("\"underlineStyle\":\"$it\"") } ?: "solid"

    fun setMarkColor(id: String, documentId: String, color: Int) {
        annotations(documentId).firstOrNull { it.id == id }?.let { save(it.copy(color = color, updatedAt = nowMillis())) }
    }

    /** Marks and bookmarks of an EPUB; [anchor] is the locator Android's reader stores. */
    fun epubMark(documentId: String, anchor: String, quote: String, note: String, underline: Boolean, color: Int) =
        save(ReaderAnnotation(newId(), documentId, if (underline) AnnotationKind.UNDERLINE else AnnotationKind.HIGHLIGHT,
            anchor, quote = quote, note = note, color = color, createdAt = nowMillis()))
    fun epubBookmark(documentId: String, anchor: String, label: String) =
        save(ReaderAnnotation(newId(), documentId, AnnotationKind.BOOKMARK, anchor, note = label, createdAt = nowMillis()))
    /** A note on a place of the book rather than on some words. */
    fun addNote(documentId: String, anchor: String, note: String) {
        if (note.isNotBlank()) save(ReaderAnnotation(newId(), documentId, AnnotationKind.NOTE, anchor, note = note, createdAt = nowMillis()))
    }
    fun readingNotes(id: String): String = readingNotes(documents.firstOrNull { it.id == id }?.title.orEmpty(), annotations(id))
    fun setNote(id: String, documentId: String, note: String) {
        annotations(documentId).firstOrNull { it.id == id }?.let { save(it.copy(note = note, updatedAt = nowMillis())) }
    }

    /** Android keeps a bookmark's own name in its quote; empty goes back to the default. */
    fun renameBookmark(id: String, documentId: String, title: String) {
        annotations(documentId).firstOrNull { it.id == id }?.let { save(it.copy(quote = title.trim(), updatedAt = nowMillis())) }
    }

    /** The pages with pen writing, in order. */
    fun inkPages(documentId: String): List<Int> =
        annotations(documentId).filter { it.kind == AnnotationKind.INK }.map { it.page }.distinct().sorted()

    /** The pen strokes written on a page, oldest first. */
    fun ink(documentId: String, page: Int): List<PdfInkStroke> = pageInk(documentId, page).map { it.second }
    fun inkColors(documentId: String, page: Int): List<Int> = pageInk(documentId, page).map { it.first.color }

    private fun pageInk(documentId: String, page: Int) = annotations(documentId)
        .filter { it.kind == AnnotationKind.INK && it.page == page }
        .mapNotNull { annotation -> pdfInkStroke(annotation.anchor)?.let { annotation to it } }

    /**
     * The page's ink after the pen canvas changed it. A stroke whose points came back unchanged keeps its saved
     * annotation, with the Android brush, note and dates; the others were drawn or erased.
     */
    fun saveInk(documentId: String, page: Int, strokes: List<PdfInkStroke>, colors: List<Int>) {
        val old = pageInk(documentId, page).toMutableList()
        strokes.forEachIndexed { index, stroke ->
            val same = old.indexOfFirst { (_, saved) -> samePoints(saved, stroke) }
            if (same >= 0) old.removeAt(same)
            else {
                val now = nowMillis()
                save(ReaderAnnotation(newId(), documentId, AnnotationKind.INK, pdfInkAnchor(page, stroke), color = colors[index], createdAt = now, updatedAt = now))
            }
        }
        old.forEach { removeAnnotation(it.first.id) }
    }

    /** Within a tenth of a PDF point: the canvas works in screen units and back. */
    private fun samePoints(a: PdfInkStroke, b: PdfInkStroke) = a.points.size == b.points.size &&
        a.points.indices.all { abs(a.points[it].x - b.points[it].x) < .1f && abs(a.points[it].y - b.points[it].y) < .1f }

    fun rects(annotation: ReaderAnnotation): List<PdfMarkRect> = pdfAnchorRects(annotation.anchor)

    fun deleteForever(ids: Collection<String>) {
        documents.filter { it.id in ids && it.deletedAt > 0 }.forEach { document ->
            val statement = db.prepare("DELETE FROM documents WHERE id = ?")
            try { statement.bindText(1, document.id); statement.step() } finally { statement.close() }
            annotations(document.id).forEach { removeAnnotation(it.id) }
            if (document.path.isNotBlank()) FileSystem.SYSTEM.delete("$directory/${document.path}".toPath(), mustExist = false)
            documents = documents.filterNot { it.id == document.id }
        }
    }
}
