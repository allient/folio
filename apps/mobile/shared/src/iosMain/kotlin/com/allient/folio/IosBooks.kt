package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.allient.folio.reader.ReaderDocument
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

    fun deleteForever(ids: Collection<String>) {
        documents.filter { it.id in ids && it.deletedAt > 0 }.forEach { document ->
            val statement = db.prepare("DELETE FROM documents WHERE id = ?")
            try { statement.bindText(1, document.id); statement.step() } finally { statement.close() }
            FileSystem.SYSTEM.delete("$directory/${document.path}".toPath(), mustExist = false)
            documents = documents.filterNot { it.id == document.id }
        }
    }
}
