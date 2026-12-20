package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.PdfMarkRect
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.pdfAnchor
import com.allient.folio.reader.pdfAnchorRects
import com.allient.folio.reader.ReaderJson
import okio.FileSystem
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

    fun filePath(id: String): String? = documents.firstOrNull { it.id == id }?.let { "$directory/${it.path}" }

    /** Copies the PDF at [source] into the library; returns false when it could not. */
    fun import(source: String, title: String, pageCount: Int, folderId: String?): Boolean = try {
        val id = newId()
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        FileSystem.SYSTEM.copy(source.toPath(), "$directory/$id.pdf".toPath())
        put(ReaderDocument(id = id, title = title, format = "PDF", path = "$id.pdf", contentHash = id, pageCount = pageCount, folderId = folderId, createdAt = nowMillis()))
        true
    } catch (_: okio.IOException) {
        false
    }

    private fun change(id: String, edit: (ReaderDocument) -> ReaderDocument) {
        documents.firstOrNull { it.id == id }?.let { put(edit(it)) }
    }
    fun opened(id: String) = change(id) { it.copy(openedAt = nowMillis()) }
    fun progress(id: String, page: Int, pageCount: Int) =
        change(id) { it.copy(locator = page.toString(), progress = if (pageCount > 1) page.toDouble() / (pageCount - 1) else 1.0) }
    fun savedPage(id: String): Int = documents.firstOrNull { it.id == id }?.locator?.toIntOrNull() ?: 0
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
    fun mark(documentId: String, page: Int, rects: List<PdfMarkRect>, quote: String, underline: Boolean) {
        if (rects.isEmpty()) return
        save(ReaderAnnotation(newId(), documentId, if (underline) AnnotationKind.UNDERLINE else AnnotationKind.HIGHLIGHT,
            pdfAnchor(page, rects), quote = quote, createdAt = nowMillis()))
    }

    fun rects(annotation: ReaderAnnotation): List<PdfMarkRect> = pdfAnchorRects(annotation.anchor)

    fun deleteForever(ids: Collection<String>) {
        documents.filter { it.id in ids && it.deletedAt > 0 }.forEach { document ->
            val statement = db.prepare("DELETE FROM documents WHERE id = ?")
            try { statement.bindText(1, document.id); statement.step() } finally { statement.close() }
            annotations(document.id).forEach { removeAnnotation(it.id) }
            FileSystem.SYSTEM.delete("$directory/${document.path}".toPath(), mustExist = false)
            documents = documents.filterNot { it.id == document.id }
        }
    }
}
