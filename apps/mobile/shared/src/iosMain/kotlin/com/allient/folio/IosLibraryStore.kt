package com.allient.folio

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.allient.folio.home.LibrarySettings
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_time
import platform.darwin.DISPATCH_TIME_NOW
import platform.Foundation.NSThread

/** The notebook database on iOS: the tables of Android's `knotes.db`, through the bundled SQLite. */
class IosNotebookRows(path: String) : NotebookRows {
    private val db: SQLiteConnection = BundledSQLiteDriver().open(path)

    init {
        db.execSQL("CREATE TABLE IF NOT EXISTS notebooks(id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS pages(id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS pages_notebook_position ON pages(notebook_id, position)")
        db.execSQL("CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    fun close() = db.close()

    private fun <T> statement(sql: String, vararg args: Any, block: (SQLiteStatement) -> T): T {
        val statement = db.prepare(sql)
        try {
            args.forEachIndexed { index, value ->
                when (value) {
                    is String -> statement.bindText(index + 1, value)
                    is Long -> statement.bindLong(index + 1, value)
                    is Int -> statement.bindLong(index + 1, value.toLong())
                    else -> error("Unsupported argument")
                }
            }
            return block(statement)
        } finally {
            statement.close()
        }
    }

    private fun run(sql: String, vararg args: Any) { statement(sql, *args) { it.step() } }
    private fun texts(sql: String, vararg args: Any): List<String> =
        statement(sql, *args) { rows -> buildList { while (rows.step()) add(rows.getText(0)) } }

    override fun <T> transaction(block: () -> T): T {
        db.execSQL("BEGIN IMMEDIATE")
        val result = try {
            block()
        } catch (error: Throwable) {
            db.execSQL("ROLLBACK")
            throw error
        }
        db.execSQL("COMMIT")
        return result
    }

    override fun notebookExists(id: String) = texts("SELECT id FROM notebooks WHERE id = ?", id).isNotEmpty()
    override fun notebookIds() = texts("SELECT id FROM notebooks")
    override fun pageIds() = texts("SELECT id FROM pages")
    override fun pageIdsOf(notebookId: String) = texts("SELECT id FROM pages WHERE notebook_id = ?", notebookId)
    override fun notebooksHoldingPage(pageId: String) = texts("SELECT notebook_id FROM pages WHERE id = ?", pageId)
    override fun metadata(id: String) = texts("SELECT payload FROM notebooks WHERE id = ?", id).firstOrNull()
    override fun deletePage(id: String) = run("DELETE FROM pages WHERE id = ?", id)
    override fun deletePagesOf(notebookId: String) = run("DELETE FROM pages WHERE notebook_id = ?", notebookId)
    override fun deleteNotebook(id: String) = run("DELETE FROM notebooks WHERE id = ?", id)
    override fun putNotebook(id: String, title: String, updatedAt: Long, payload: String) =
        run("INSERT OR REPLACE INTO notebooks(id, title, updated_at, payload) VALUES(?, ?, ?, ?)", id, title, updatedAt, payload)
    override fun putPage(id: String, notebookId: String, position: Int, payload: String) =
        run("INSERT OR REPLACE INTO pages(id, notebook_id, position, payload) VALUES(?, ?, ?, ?)", id, notebookId, position, payload)
    override fun library(): LibrarySettings =
        texts("SELECT value FROM settings WHERE key = 'library'").firstOrNull()?.let { LibrarySettingsJson.read(it) } ?: LibrarySettings()
    override fun putLibrary(settings: LibrarySettings) =
        run("INSERT OR REPLACE INTO settings(key, value) VALUES('library', ?)", LibrarySettingsJson.write(settings))

    /** Every notebook with its pages, newest first. */
    fun read(): Pair<List<Notebook>, Set<String>> {
        val reader = NotebookJsonReader()
        val rewrite = mutableSetOf<String>()
        val rows = statement("SELECT id, payload FROM notebooks ORDER BY updated_at DESC") { rows ->
            buildList { while (rows.step()) add(rows.getText(0) to rows.getText(1)) }
        }
        val notes = rows.map { (id, payload) ->
            val json = reader.metadata(payload)
            val pages = texts("SELECT payload FROM pages WHERE notebook_id = ? ORDER BY position", id).map { text ->
                val page = reader.pageObject(StringCharSource(text))
                if (reader.lacksIds(page)) rewrite += id
                reader.readPage(page, json)
            }
            reader.readNote(json, pages)
        }
        return notes to rewrite
    }
}

/** The library on iOS for [LibraryCore]: one database in Documents and the changes not saved yet. */
class IosLibraryBackend(path: String = documentsPath("knotes.db")) : LibraryBackend {
    private val rows = IosNotebookRows(path)
    private val revisions = Revisions()
    private val sync = NotebookSync(rows, revisions)
    private var unsaved: Pair<List<Notebook>, LibrarySettings>? = null
    private val trashed = mutableSetOf<String>()
    override var stale = false
        private set
    override var loadError: String? = null
        private set
    override val hasUnsaved get() = unsaved != null

    fun close() = rows.close()
    override fun databaseExists() = false
    override var onboarded: Boolean
        get() = NSUserDefaults.standardUserDefaults.boolForKey("library-initialized")
        set(value) { NSUserDefaults.standardUserDefaults.setBool(value, "library-initialized") }
    override fun flushOthers() = FlushResult(false, null)

    override fun read(): LoadedLibrary? = try {
        val (notes, rewrite) = rows.read()
        loadError = null
        LoadedLibrary(notes, rows.library(), rewrite, notes.associate { it.id to revisions.of(it.id) })
    } catch (error: Exception) {
        loadError = error.message ?: "Could not read saved notebooks"
        null
    }

    override fun adopt(loaded: LoadedLibrary): Boolean {
        if (unsaved != null) return false
        sync.adopt(loaded.notebooks, loaded.library, loaded.revisions, loaded.rewrite)
        trashed.clear()
        noteTrash(loaded.notebooks, loaded.library)
        stale = false
        return true
    }

    private fun noteTrash(notebooks: List<Notebook>, library: LibrarySettings) {
        notebooks.forEach { if (it.deletedAt > 0) trashed.add(it.id) else trashed.remove(it.id) }
        library.folders.forEach { if (it.deletedAt > 0) trashed.add(it.id) else trashed.remove(it.id) }
    }

    // LibraryCore calls submit on the main thread and flush on its one worker, and submits again after every change.
    override fun submit(notebooks: List<Notebook>, library: LibrarySettings) {
        noteTrash(notebooks, library)
        unsaved = notebooks to library
    }

    override fun flush(): Throwable? {
        while (true) {
            val next = unsaved ?: return null
            try {
                if (sync.saveChanges(next.first, next.second, trashed.toSet()) { "$it (unsaved copy)" }) stale = true
            } catch (error: Exception) {
                return error
            }
            if (unsaved === next) unsaved = null
        }
    }

    override fun libraryChanged() {}
}

class IosLibraryScheduler(
    /** Called on the main thread after work posted there, so a SwiftUI screen can read the new state. */
    private val changed: () -> Unit = {},
) : LibraryScheduler {
    private val queue = dispatch_queue_create("folio-local-storage", null)
    override fun onMain(action: () -> Unit) { if (NSThread.isMainThread) action() else postMain(action) }
    override fun postMain(action: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { action(); changed() }
    override fun postMainDelayed(millis: Long, action: () -> Unit) =
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, millis * 1_000_000), dispatch_get_main_queue(), action)
    override fun worker(action: () -> Unit) = dispatch_async(queue, action)
    override fun afterWorker(action: () -> Unit) = dispatch_async(queue) { postMain(action) }
}

class IosLibraryMessages : LibraryMessages {
    override val loading = "Notebooks are still loading."
    override val notLoaded = "Saved notebooks were not loaded. Nothing was changed."
    override fun save(failure: Throwable?) = failure?.let { "Could not save your notebooks. ${it.message.orEmpty()}" }
    override fun firstSave(failure: Throwable) = "Could not save your first notebook."
    override fun firstNotebook() = Notebook(title = "My notebook")
}

fun documentsPath(name: String): String =
    (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String) + "/" + name
