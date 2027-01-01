package com.allient.folio

import android.util.AtomicFile
import android.content.Context
import android.content.ContentValues
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/** What [NotebookStorage.openBackupSnapshot] returns; [library] can be read only until this is closed. */
internal class BackupSnapshot(private val copy: SQLiteDatabase, private val directory: File, val library: ImportedLibrary) : java.io.Closeable {
    override fun close() {
        try { copy.close() } finally { directory.deleteRecursively() }
    }
}

internal class NotebookStorage(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "knotes-notebooks.json"))
    val databaseFile: File = context.getDatabasePath("knotes.db")
    private val helper = Database(context.applicationContext)
    private val sync = NotebookSync(SqliteRows(), revisionsOf(databaseFile.path), prepare = { migrateLegacy(helper.writableDatabase) })

    /** Non-null means existing storage could not be read; save is blocked to preserve it. */
    var loadError: String? = null
        private set

    /**
     * The reader's notebook editor has its own connection, so a page row can change between two of its read chunks.
     * Such a torn read fails to parse; reading again then sees the finished write. Corrupt data fails every attempt.
     */
    fun load(): List<Notebook> = synchronized(LOCK) {
        val result = loadWithRetry() ?: return emptyList()
        remember(result)
        result.notebooks
    }

    /** The library and its settings, without changing what this instance compares its saves with. Null: see [loadError]. */
    fun read(): LoadedLibrary? = synchronized(LOCK) {
        val result = loadWithRetry() ?: return null
        try {
            LoadedLibrary(result.notebooks, readLibrary(helper.readableDatabase), result.rewrite, result.revisions)
        } catch (error: Exception) {
            loadError = error.message ?: "Could not read saved notebooks"
            null
        }
    }

    /** Takes [loaded] as what this instance's list shows from now on. */
    fun adopt(loaded: LoadedLibrary) = synchronized(LOCK) { sync.adopt(loaded.notebooks, loaded.library, loaded.revisions, loaded.rewrite) }

    private fun remember(loaded: LoadedLibrary) = sync.remember(loaded.notebooks, loaded.revisions, loaded.rewrite)

    /**
     * The reader's notebook editor has its own connection, and a backup may read while a page is written. A torn read
     * fails to parse; reading again then sees the finished write. Corrupt data fails every attempt.
     */
    private fun loadWithRetry(): LoadedLibrary? {
        val result = loadOnce()
        if (result != null || loadErrorIsMemory) return result
        // One retry only: a big corrupt library would otherwise take several times as long to fail.
        Thread.sleep(300)
        return loadOnce()
    }
    private var loadErrorIsMemory = false

    /** A failure leaves everything this instance knows as it was. */
    private fun loadOnce(): LoadedLibrary? = try {
        loadErrorIsMemory = false
        val db = helper.writableDatabase
        migrateLegacy(db)
        val notes = mutableListOf<Notebook>()
        val rewrite = mutableSetOf<String>()
        db.query("notebooks", arrayOf("id", "payload"), null, null, null, null, "updated_at DESC").use { rows ->
            while (rows.moveToNext()) {
                val id = rows.getString(0)
                val json = notebookReader.metadata(rows.getString(1))
                // Each page is streamed from SQLite and turned into a NotebookPage before the next one is read, so the
                // peak is one page of compact points, not every page's JSON text and tree at once (that ran out of memory).
                val pages = mutableListOf<NotebookPage>()
                db.query("pages", arrayOf("id", "length(payload)"), "notebook_id = ?", arrayOf(id), null, null, "position ASC").use { pageRows ->
                    while (pageRows.moveToNext()) {
                        val pageJson = PageReader(db, pageRows.getString(0), pageRows.getLong(1)).use { notebookReader.pageObject(it.asCharSource()) }
                        pages += notebookReader.readPage(pageJson, json)
                        // A page whose elements got new random ids (none were stored) is written on the first save so the
                        // ids stay the same from then on, as before.
                        if (notebookReader.lacksIds(pageJson)) rewrite += id
                    }
                }
                val note = notebookReader.readNote(json, pages)
                // So is a notebook that reading migrated to a newer shape.
                if (note.infiniteCanvas && json.optInt("canvasVersion", 0) == 0) rewrite += id
                notes.add(note)
            }
        }
        loadError = null
        LoadedLibrary(notes, com.allient.folio.home.LibrarySettings(), rewrite, notes.associate { it.id to sync.revisionOf(it.id) })
    } catch (error: Exception) {
        loadError = error.message ?: "Could not read saved notebooks"
        null
    } catch (error: OutOfMemoryError) {
        // Fail like any unreadable library (saving stays blocked, so nothing is overwritten) instead of crashing on every start.
        AppAnalytics.recordError(error, "notebook-load")
        loadErrorIsMemory = true
        loadError = "Not enough memory to open your notebooks. Your notes are safe on this device."
        null
    }

    /**
     * Streams a page's JSON from SQLite in small substr chunks. SQLite's CursorWindow cannot hold an arbitrarily large
     * row, and building the whole text first ran out of memory on large pages; length/substr count characters.
     */
    internal class PageReader(
        private val db: SQLiteDatabase, private val pageId: String, private val characterCount: Long,
        /** The reader store reads its large rows the same way, from its own table. */
        private val table: String = "pages", private val key: String = "id",
    ) : java.io.Reader() {
        private var chunk = ""
        private var index = 0
        private var offset = 1L
        // Big pages are read in big chunks (see BIG_CHUNK), unless the phone cannot give a window that large.
        private var big = android.os.Build.VERSION.SDK_INT >= 28 && characterCount > CHUNK * 2
        init { require(characterCount in 1..Int.MAX_VALUE.toLong()) { "Invalid notebook page size" } }
        override fun read(buffer: CharArray, start: Int, length: Int): Int {
            if (length == 0) return 0
            if (index >= chunk.length) {
                if (offset > characterCount) return -1
                val size = if (big) BIG_CHUNK else CHUNK
                val sql = "SELECT substr(payload, ?, ?) FROM $table WHERE $key = ?"
                val args = arrayOf(offset.toString(), size.toString(), pageId)
                val row = if (!big || android.os.Build.VERSION.SDK_INT < 28) db.rawQuery(sql, args) else try {
                    bigWindowQuery(sql, args)
                } catch (error: Exception) {
                    // No room for such a window: the small chunks always fit.
                    big = false
                    db.rawQuery(sql, arrayOf(offset.toString(), CHUNK.toString(), pageId))
                }
                val used = if (big) BIG_CHUNK else CHUNK
                row.use { cursor ->
                    check(cursor.moveToFirst()) { "Notebook page disappeared while reading" }
                    val next = cursor.getString(0)
                    check(!next.isNullOrEmpty()) { "Notebook page could not be read completely" }
                    chunk = next
                }
                index = 0; offset += used
            }
            val count = minOf(length, chunk.length - index)
            chunk.toCharArray(buffer, start, index, index + count)
            index += count
            return count
        }
        override fun close() { chunk = "" }

        /** The query on a window of its own that holds a whole chunk even at 4 bytes a character. */
        @androidx.annotation.RequiresApi(28)
        private fun bigWindowQuery(sql: String, args: Array<String>): android.database.Cursor {
            val window = android.database.CursorWindow("page", BIG_CHUNK * 4 + 65_536)
            return db.rawQueryWithFactory({ _, driver, editTable, query -> android.database.sqlite.SQLiteCursor(driver, editTable, query).also { it.window = window } }, sql, args, table)
        }
        // SQLite finds a substr offset by walking the row from its start, so small chunks made large pages quadratic
        // (minutes for a heavy library). 256K characters stay well inside the 2 MB CursorWindow even as 3-byte UTF-8.
        // A page of tens of millions of characters (a canvas of ten thousand strokes) took seconds in 150 queries that each
        // walked the row; 2 million characters at a time take a fifth of that (measured: 3.8 s against 0.7 s).
        companion object { const val CHUNK = 262_144L; const val BIG_CHUNK = 2_000_000L }
    }

    /**
     * Replaces the whole stored library with [notebooks]: every other row is deleted. The app never calls this, because
     * another writer's notebooks would be lost; it saves with [saveChanges].
     */
    fun save(notebooks: List<Notebook>, library: com.allient.folio.home.LibrarySettings? = null): Unit = synchronized(LOCK) {
        check(loadError == null) { "Saved notebooks could not be loaded. Original data preserved: $loadError" }
        sync.save(notebooks, library)
    }

    /**
     * Writes only what differs between what this instance last read or wrote and [notebooks] and [library], so another
     * writer's changes stay (the rules are `NotebookSync`'s). Returns true when the stored library is now not what was
     * passed, and should be read again.
     */
    fun saveChanges(
        notebooks: List<Notebook>, library: com.allient.folio.home.LibrarySettings,
        trashed: Set<String>, copyTitle: (String) -> String,
    ): Boolean = synchronized(LOCK) { sync.saveChanges(notebooks, library, trashed, copyTitle) }

    /** Forgets the notebooks that have nothing to save and returns the others (see `NotebookSync.keepOnlyChanged`). */
    fun keepOnlyChanged(notebooks: List<Notebook>): List<Notebook> = synchronized(LOCK) { sync.keepOnlyChanged(notebooks) }

    /** The rows of `knotes.db` for [NotebookSync]. */
    private inner class SqliteRows : NotebookRows {
        private val db get() = helper.writableDatabase
        private fun ids(query: String, vararg arguments: String): List<String> =
            db.rawQuery(query, arguments).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }

        override fun <T> transaction(block: () -> T): T {
            db.beginTransaction()
            try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
        }
        override fun notebookExists(id: String) = ids("SELECT id FROM notebooks WHERE id = ?", id).isNotEmpty()
        override fun notebookIds() = ids("SELECT id FROM notebooks")
        override fun pageIds() = ids("SELECT id FROM pages")
        override fun pageIdsOf(notebookId: String) = ids("SELECT id FROM pages WHERE notebook_id = ?", notebookId)
        override fun notebooksHoldingPage(pageId: String) = ids("SELECT notebook_id FROM pages WHERE id = ?", pageId)
        override fun metadata(id: String): String? = db.rawQuery("SELECT payload FROM notebooks WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getString(0) else null }
        /** Tells the copies being made that a row is about to change. */
        private fun changing(table: String, id: String) = copying.forEach { if (it.database == databaseFile.path) it.add(table, id) }
        override fun deletePage(id: String) { changing("pages", id); db.delete("pages", "id = ?", arrayOf(id)) }
        override fun deletePagesOf(notebookId: String) { if (copying.isNotEmpty()) pageIdsOf(notebookId).forEach { changing("pages", it) }; db.delete("pages", "notebook_id = ?", arrayOf(notebookId)) }
        override fun deleteNotebook(id: String) { changing("notebooks", id); db.delete("notebooks", "id = ?", arrayOf(id)) }
        override fun putNotebook(id: String, title: String, updatedAt: Long, payload: String) {
            changing("notebooks", id)
            db.replaceOrThrow("notebooks", null, ContentValues().apply { put("id", id); put("title", title); put("updated_at", updatedAt); put("payload", payload) })
        }
        override fun putPage(id: String, notebookId: String, position: Int, payload: String) {
            changing("pages", id)
            db.replaceOrThrow("pages", null, ContentValues().apply { put("id", id); put("notebook_id", notebookId); put("position", position); put("payload", payload) })
        }
        override fun library() = readLibrary(db)
        override fun putLibrary(settings: com.allient.folio.home.LibrarySettings) = writeLibrary(db, settings)
    }

    @Synchronized
    fun loadLibrary(): com.allient.folio.home.LibrarySettings = readLibrary(helper.readableDatabase)

    private fun readLibrary(db: SQLiteDatabase): com.allient.folio.home.LibrarySettings {
        db.rawQuery("SELECT value FROM settings WHERE key = 'library'", null).use { rows ->
            if (!rows.moveToFirst()) return com.allient.folio.home.LibrarySettings()
            return LibrarySettingsJson.read(rows.getString(0))
        }
    }

    private fun writeLibrary(db: SQLiteDatabase, settings: com.allient.folio.home.LibrarySettings) {
        db.replaceOrThrow("settings", null, ContentValues().apply {
            put("key", "library")
            put("value", LibrarySettingsJson.write(settings))
        })
    }

    @Synchronized
    fun close() = helper.close()

    /**
     * The library as it was at one moment, for a backup that runs next to the app: a private copy of the database is made
     * in [directory] and each notebook reads a page from it only when asked, keeping none. Close it to remove the copy.
     *
     * The live database is only read, one row per statement, so a save waits for one row at most and never for the backup.
     * Rows saved meanwhile are noted ([ChangedRows]) and copied again; only for the last of them do saves wait. It used to
     * start over at every save and gave up after five times, so someone who kept writing got no backup.
     */
    @Synchronized
    fun openBackupSnapshot(directory: File, checkActive: () -> Unit = {}, onRowCopied: () -> Unit = {}): BackupSnapshot {
        migrateLegacy(helper.writableDatabase)
        check(directory.mkdirs()) { "Could not prepare the backup copy." }
        var copy: SQLiteDatabase? = null
        try {
            // Never the default error handler: on corruption it deletes the database files, attached ones included.
            val db = SQLiteDatabase.openDatabase(File(directory, "knotes.db").path, null,
                SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("Notebook database is damaged; original files preserved") })
            copy = db
            copyDatabase(db, checkActive, onRowCopied)
            return BackupSnapshot(db, directory, ImportedLibrary(snapshotNotebooks(db), readLibrary(db)))
        } catch (error: Throwable) {
            runCatching { copy?.close() }
            directory.deleteRecursively()
            throw error
        }
    }

    private fun copyDatabase(copy: SQLiteDatabase, checkActive: () -> Unit, onRowCopied: () -> Unit) {
        /**
         * A save that takes longer than SQLite waits (2.5 s) makes a read fail as locked; then the row is read once the
         * save is done. Not always under the lock: taking it again for every row could keep a save waiting.
         */
        fun reading(copyRow: () -> Unit) = try { copyRow() } catch (_: android.database.sqlite.SQLiteDatabaseLockedException) { synchronized(LOCK) { copyRow() } }
        reading { copy.execSQL("ATTACH DATABASE ? AS live", arrayOf(databaseFile.path)) }
        // The copy is thrown away after the backup, so it need not survive a crash.
        copy.execSQL("PRAGMA main.synchronous = OFF")
        val tables = mapOf(
            "settings" to "key TEXT PRIMARY KEY, value TEXT NOT NULL",
            "notebooks" to "id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL",
            "pages" to "id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL",
        )
        tables.forEach { (table, columns) -> copy.execSQL("CREATE TABLE main.$table($columns)") }
        copy.execSQL("CREATE INDEX main.pages_notebook_position ON pages(notebook_id, position)")
        val names = tables.mapValues { (_, columns) -> columns.split(", ").joinToString { it.substringBefore(' ') } }
        /** Inside SQLite, so a page of any size never reaches the Java heap. */
        fun copyAgain(table: String, key: String, id: String) = reading {
            copy.execSQL("DELETE FROM main.$table WHERE $key = ?", arrayOf(id))
            copy.execSQL("INSERT INTO main.$table(${names[table]}) SELECT ${names[table]} FROM live.$table WHERE $key = ?", arrayOf(id))
        }
        fun copyAgain(changed: List<Pair<String, String>>, onCopied: () -> Unit = {}) = changed.forEach { (table, id) -> checkActive(); copyAgain(table, "id", id); onCopied() }
        val changes = synchronized(LOCK) { ChangedRows(databaseFile.path).also { copying += it } }
        try {
            for (table in tables.keys) {
                // Under the lock: Android reads a long list in parts, and a row deleted in between would shift the next part.
                val rows = synchronized(LOCK) { copy.rawQuery("SELECT rowid FROM live.$table ORDER BY rowid", null).use { ids ->
                    buildList { while (ids.moveToNext()) add(ids.getLong(0)) }
                } }
                for (row in rows) {
                    checkActive()
                    // A row saved again gets a new place, which can be one still to come here: it replaces its older copy.
                    reading { copy.execSQL("INSERT OR REPLACE INTO main.$table(${names[table]}) SELECT ${names[table]} FROM live.$table WHERE rowid = $row") }
                    onRowCopied()
                }
            }
            // What was saved meanwhile, while the person goes on writing: each round has less to copy than the one before.
            for (round in 1..CATCH_UP_ROUNDS) {
                val changed = synchronized(LOCK) { changes.take() }
                if (changed.isEmpty()) break
                copyAgain(changed, onRowCopied)
            }
            // The last few rows with saves waiting: from here on the copy is the library as it is at this moment.
            synchronized(LOCK) { copyAgain(changes.take()); copy.execSQL("DELETE FROM main.settings"); copy.execSQL("INSERT INTO main.settings(${names["settings"]}) SELECT ${names["settings"]} FROM live.settings") }
        } finally { synchronized(LOCK) { copying -= changes } }
        copy.execSQL("DETACH DATABASE live")
    }

    /** Notebooks in the order [load] gives them, with pages that are read from [db] on each access. */
    private fun snapshotNotebooks(db: SQLiteDatabase): List<Notebook> =
        db.query("notebooks", arrayOf("id", "payload"), null, null, null, null, "updated_at DESC").use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val json = notebookReader.metadata(rows.getString(1))
                    val pageRows = db.query("pages", arrayOf("id", "length(payload)"), "notebook_id = ?", arrayOf(rows.getString(0)), null, null, "position ASC").use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getLong(1)) }
                    }
                    val pages = object : AbstractList<NotebookPage>() {
                        override val size get() = pageRows.size
                        // A page that cannot be read fails the whole backup; it is never left out.
                        override fun get(index: Int): NotebookPage = try {
                            val (id, length) = pageRows[index]
                            notebookReader.readPage(PageReader(db, id, length).use { notebookReader.pageObject(it.asCharSource()) }, json)
                        } catch (error: Exception) {
                            if (error is kotlin.coroutines.cancellation.CancellationException) throw error
                            throw IllegalStateException("Could not read your notebooks. No backup was created.", error)
                        }
                    }
                    // A canvas from before canvas version 1 is converted as it is read, which visits its pages over and over: read each once.
                    val oldCanvas = json.optBoolean("infiniteCanvas", false) && json.optInt("canvasVersion", 0) == 0
                    add(notebookReader.readNote(json, if (oldCanvas) pages.toList() else pages))
                }
            }
        }

    private fun migrateLegacy(db: SQLiteDatabase) {
        db.rawQuery("SELECT value FROM settings WHERE key = 'legacy_migrated'", null).use { if (it.moveToFirst()) return }
        val notes = try {
            val root = file.openRead().bufferedReader(Charsets.UTF_8).use { notebookReader.metadata(it.readText()) }
            require(root.has("notes")) { "Missing notes array in legacy storage" }
            root.getArray("notes").let { list -> List(list.length) { notebookReader.readNote(list.getObject(it)) } }
        } catch (error: FileNotFoundException) {
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) throw error
            emptyList()
        }
        db.beginTransaction()
        try {
            notes.forEach { note ->
                val json = NotebookJson.metadata(note)
                db.insertOrThrow("notebooks", null, ContentValues().apply {
                    put("id", note.id); put("title", note.title); put("updated_at", note.updatedAt); put("payload", json)
                })
                note.pages.forEachIndexed { index, page ->
                    db.insertOrThrow("pages", null, ContentValues().apply {
                        put("id", page.id); put("notebook_id", note.id); put("position", index); put("payload", NotebookJson.page(page))
                    })
                }
            }
            db.execSQL("INSERT INTO settings(key, value) VALUES('legacy_migrated', '1')")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private class Database(context: Context) : SQLiteOpenHelper(
        context, "knotes.db", null, 1,
        DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("Notebook database is damaged; original files preserved") },
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE notebooks(id TEXT PRIMARY KEY, title TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
            db.execSQL("CREATE TABLE pages(id TEXT PRIMARY KEY, notebook_id TEXT NOT NULL, position INTEGER NOT NULL, payload TEXT NOT NULL)")
            db.execSQL("CREATE INDEX pages_notebook_position ON pages(notebook_id, position)")
            db.execSQL("CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("Unsupported notebook database upgrade: $oldVersion to $newVersion")
        }
    }

    fun serializeNotebook(note: Notebook): String = Companion.serializeNotebook(note)
    fun deserializeNotebook(json: String): Notebook = Companion.deserializeNotebook(json)

    companion object {
        private const val CATCH_UP_ROUNDS = 4

        /** The rows of a database that were written since its copy began. Guarded by [LOCK], which every writer holds. */
        private class ChangedRows(val database: String) {
            private val rows = LinkedHashSet<Pair<String, String>>()
            fun add(table: String, id: String) { rows += table to id }
            fun take(): List<Pair<String, String>> = rows.toList().also { rows.clear() }
        }
        /** The copies being made now. */
        private val copying = mutableListOf<ChangedRows>()

        /** Loads and writes of every instance take turns, so a read never mixes two writes. Guards the revisions. */
        private val LOCK = Any()
        /**
         * Which commit last changed the content of each notebook (see sameContent) or removed it, by database and id.
         * Every writer is in this process and no baseline outlives it, so nothing needs to be stored.
         */
        private val revisionBooks = HashMap<String, Revisions>()
        private fun revisionsOf(databasePath: String): Revisions = synchronized(LOCK) { revisionBooks.getOrPut(databasePath) { Revisions() } }

        /** Metadata and vectors only; portable archives must bundle image/attachment files separately. */
        fun serializeNotebook(note: Notebook): String = NotebookJson.notebook(note)

        /** Feeds [digest] the same bytes as `serializeNotebook(note)`, one page at a time (see [writeNotebookJson]). */
        fun digestNotebook(digest: java.security.MessageDigest, note: Notebook) =
            writeNotebookJson(note, { digest.update(it.toByteArray(Charsets.UTF_8)) })

        /**
         * Hands [emit] the text of `serializeNotebook(note)` in pieces: the note's own fields, then one page at a time.
         * Building the whole of a heavy notebook as JSON objects and one string ran the app out of memory.
         */
        fun writeNotebookJson(note: Notebook, emit: (String) -> Unit, page: (NotebookPage) -> String = NotebookJson::page) = NotebookJson.notebook(note, emit, page)

        /**
         * Reads notebook JSON of any size one page at a time, and hands each page to [onPage] without keeping it ([open] is
         * called twice; see [NotebookJsonReader.readStream]). [visit] sees every object before it is read (to check and
         * rewrite file paths). The note's fields together may take [metadataChars] and each page [pageChars].
         * Returns the note without pages.
         */
        fun readNotebookStream(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JObject) -> Unit, onPage: (NotebookPage) -> Unit): Notebook =
            notebookReader.readStream({ open().asCharSource() }, metadataChars, pageChars, ::dataTooLarge, visit, onPage)

        /** [readNotebookStream] keeping the pages: what `deserializeNotebook` returns for the same text. */
        fun readNotebook(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JObject) -> Unit): Notebook =
            notebookReader.read({ open().asCharSource() }, metadataChars, pageChars, ::dataTooLarge, visit)

        private fun dataTooLarge() = requireUser(false, R.string.error_backup_data_too_large) { "Notebook data exceeds the size limit." }

        fun deserializeNotebook(json: String): Notebook = notebookReader.parse(json)
}
}

/** One folder for the sync folder, in the bytes the library uses. */
internal fun folderJson(folder: com.allient.folio.home.NoteFolder): JSONObject = JSONObject(NotebookJson.folder(folder))

internal fun readFolder(json: JSONObject) = com.allient.folio.home.NoteFolder(json.getString("id"), json.getString("name"), json.optString("color", "sage"), json.optString("style", "classic"),
    json.optLong("deletedAt", 0).coerceAtLeast(0), json.optString("parentId", "").ifBlank { null }, json.optInt("exam", 0).coerceAtLeast(0))

internal fun serializeNotebook(note: Notebook): String = NotebookStorage.serializeNotebook(note)
internal fun deserializeNotebook(json: String): Notebook = NotebookStorage.deserializeNotebook(json)

/** The one notebook reader. A font file counts only while it still sits inside an app media folder ("files/media"). */
internal val notebookReader = NotebookJsonReader { path ->
    runCatching { File(path).let { it.isFile && it.canonicalPath.contains("${File.separator}files${File.separator}media${File.separator}") } }.getOrDefault(false)
}

internal fun java.io.Reader.asCharSource(): CharSource = object : CharSource {
    override fun read(buffer: CharArray, offset: Int, length: Int) = this@asCharSource.read(buffer, offset, length)
    override fun close() = this@asCharSource.close()
}
