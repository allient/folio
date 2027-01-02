package com.allient.folio

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import com.allient.folio.reader.*
import kotlinx.coroutines.ensureActive
import org.readium.r2.shared.publication.services.coverFitting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Closeable
import java.security.MessageDigest
import java.util.UUID

/** Hears of every write to the reader's books, on the thread that made it. [marks]: also what is marked in [book] changed; [inkPage] is the page of ink that was saved, else -1. */
internal fun interface ReaderWatcher { fun changed(book: String, marks: Boolean, inkPage: Int) }

/** All methods run on a storage dispatcher. Each annotation is committed independently in WAL. */
internal class ReaderStore(private val context: Context) : Closeable {
    private val helper = object : SQLiteOpenHelper(context, DATABASE, null, 1) {
        override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE documents (id TEXT PRIMARY KEY, hash TEXT NOT NULL UNIQUE, payload TEXT NOT NULL, opened_at INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE annotations (id TEXT PRIMARY KEY, document_id TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE, payload TEXT NOT NULL, created_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX annotations_document ON annotations(document_id, created_at)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { error("Unsupported reader database migration") }
    }.apply { setWriteAheadLoggingEnabled(true) }

    val documentsDir = File(context.filesDir, "media/reader").apply { mkdirs() }
    fun documents(): List<ReaderDocument> = helper.readableDatabase.rawQuery("SELECT payload FROM documents ORDER BY opened_at DESC", null).use { rows ->
        buildList { while (rows.moveToNext()) add(readDocument(rows.getString(0))) }
    }
    fun document(id: String): ReaderDocument? = helper.readableDatabase.rawQuery("SELECT payload FROM documents WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) readDocument(it.getString(0)) else null }
    fun annotations(id: String): List<ReaderAnnotation> = buildList {
        helper.readableDatabase.forEachPayload("annotations", "document_id = ? ORDER BY created_at", arrayOf(id)) { add(readAnnotation(it)) }
    }
    /** Highlights, underlines and notes in every book. The kind stands before the anchor, so the points of the ink are not read. */
    fun markCount(): Int = helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM annotations WHERE instr(substr(payload, 1, 400), '\"kind\":\"INK\"') = 0 " +
        "AND instr(substr(payload, 1, 400), '\"kind\":\"BOOKMARK\"') = 0", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    /** The words of the vocabulary with the title of their book, in every book that is not in Trash. */
    fun words(): List<Pair<ReaderAnnotation, String>> {
        val titles = documents().filter { it.deletedAt == 0L }.associate { it.id to it.title }
        return buildList {
            helper.readableDatabase.forEachPayload("annotations", "instr(substr(payload, 1, 400), '\"kind\":\"UNDERLINE\"') > 0 AND instr(payload, 'double') > 0", emptyArray()) { payload ->
                val mark = readAnnotation(payload)
                if (mark.markStyle == MarkStyle.Word) titles[mark.documentId]?.let { add(mark to it) }
            }
        }
    }
    /**
     * The marks of a book one at a time, and in [ink] the pages that have ink. Ink is known by how its JSON starts, so the
     * thousands of numbers of its points are never read here.
     */
    fun marks(id: String, ink: MutableSet<Int>, action: (ReaderAnnotation) -> Unit) {
        val db = helper.readableDatabase
        db.rawQuery("SELECT rowid, substr(payload, 1, 400) FROM annotations WHERE document_id = ? ORDER BY created_at", arrayOf(id)).use { rows ->
            while (rows.moveToNext()) {
                val page = InkStart.find(rows.getString(1))?.groupValues?.get(1)?.toIntOrNull()
                if (page != null) ink += page
                else db.forEachPayload("annotations", "rowid = ?", arrayOf(rows.getLong(0).toString())) { payload -> readAnnotation(payload).let { if (it.kind == AnnotationKind.INK) ink += it.page else action(it) } }
            }
        }
    }
    private fun changed(book: String, marks: Boolean, inkPage: Int = -1) { LocalBackupScheduler.changed(context); watchers.forEach { it.changed(book, marks, inkPage) } }

    fun saveDocument(doc: ReaderDocument) {
        val values = ContentValues().apply { put("id", doc.id); put("hash", doc.contentHash); put("payload", ReaderJson.document(doc)); put("opened_at", doc.openedAt) }
        // UPDATE, rather than REPLACE, preserves foreign-key children.
        if (helper.writableDatabase.update("documents", values, "id = ?", arrayOf(doc.id)) == 0) helper.writableDatabase.insertOrThrow("documents", null, values)
        changed(doc.id, marks = false)
    }
    fun saveAnnotation(annotation: ReaderAnnotation) {
        requireUser(annotation.anchor.length <= 2_000_000 && annotation.note.length <= 100_000 && annotation.quote.length <= 100_000, R.string.error_annotation_too_large) { "Annotation is too large." }
        val doc = requireNotNull(document(annotation.documentId)) { "Document no longer exists" }
        val anchor = JSONObject(annotation.anchor)
        if (doc.format == "pdf") {
            require(anchor.getInt("page") in 0 until doc.pageCount) { "Invalid annotation page" }
            for (key in listOf("rects", "points")) anchor.optJSONArray(key)?.let { entries ->
                require(entries.length() <= 10000) { "Annotation contains too many points" }
                for (i in 0 until entries.length()) {
                    val coordinates = entries.getJSONArray(i)
                    require(coordinates.length() == if (key == "rects") 4 else 2) { "Invalid annotation geometry" }
                    for (j in 0 until coordinates.length()) require(coordinates.getDouble(j).isFinite()) { "Invalid annotation coordinates" }
                }
            }
            if (annotation.kind == AnnotationKind.HIGHLIGHT || annotation.kind == AnnotationKind.UNDERLINE) require((anchor.optJSONArray("rects")?.length() ?: 0) > 0) { "Highlight has no text geometry" }
            if (annotation.kind == AnnotationKind.INK) require((anchor.optJSONArray("points")?.length() ?: 0) >= 2) { "Ink has no stroke geometry" }
        } else require(org.readium.r2.shared.publication.Locator.fromJSON(anchor) != null) { "Invalid EPUB locator" }
        helper.readableDatabase.rawQuery("SELECT document_id FROM annotations WHERE id = ?", arrayOf(annotation.id)).use {
            require(!it.moveToFirst() || it.getString(0) == annotation.documentId) { "Annotation belongs to another document" }
        }
        helper.writableDatabase.insertWithOnConflict("annotations", null, ContentValues().apply {
            put("id", annotation.id); put("document_id", annotation.documentId); put("payload", ReaderJson.annotation(annotation)); put("created_at", annotation.createdAt)
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) { "Could not save annotation" } }
        changed(annotation.documentId, marks = true, if (annotation.kind == AnnotationKind.INK) annotation.page else -1)
    }
    /** Takes [removed] off a book and adds [added], both or neither. */
    fun replaceAnnotations(removed: List<ReaderAnnotation>, added: List<ReaderAnnotation>) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try { added.forEach(::saveAnnotation); removed.forEach { deleteAnnotation(it.id) }; db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    fun deleteAnnotation(id: String) {
        val book = helper.readableDatabase.rawQuery("SELECT document_id FROM annotations WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getString(0) else null }
        helper.writableDatabase.delete("annotations", "id = ?", arrayOf(id))
        if (book != null) changed(book, marks = true) else LocalBackupScheduler.changed(context)
    }
    fun deleteDocument(id: String) {
        // Keep content-addressed originals for now: an in-flight export or backup may still use them.
        helper.writableDatabase.delete("documents", "id = ?", arrayOf(id))
        changed(id, marks = true)
    }
    fun updatePosition(id: String, locator: String, progress: Double) {
        val doc = document(id) ?: return
        saveDocument(doc.copy(locator = locator, progress = progress.coerceIn(0.0, 1.0), openedAt = System.currentTimeMillis()))
    }
    suspend fun importDocument(uri: Uri, targetFolderId: String? = null): ReaderDocument = withContext(Dispatchers.IO) {
        var name = "Document"
        var size = -1L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getString(0) ?: name
                if (!cursor.isNull(1)) size = cursor.getLong(1)
            }
        }
        requireUser(size <= MAX_DOCUMENT_BYTES, R.string.error_document_too_large) { "Documents must be smaller than 1 GiB." }
        // The import keeps its own copy of the book: fail before copying instead of filling the disk partway.
        if (size > 0) requireUser(documentsDir.usableSpace > size + FREE_SPACE_MARGIN, R.string.error_not_enough_storage) { "Not enough free storage to import this document." }
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val staged = File(documentsDir, "${UUID.randomUUID()}.partial")
        var created: File? = null
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open document" }.use { input -> staged.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024); var total = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val count = input.read(buffer); if (count < 0) break
                    total += count; requireUser(total <= MAX_DOCUMENT_BYTES, R.string.error_document_too_large) { "Documents must be smaller than 1 GiB." }
                    digest.update(buffer, 0, count); output.write(buffer, 0, count)
                }
                output.fd.sync()
            } }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val existing = documents().firstOrNull { it.contentHash == hash }
            if (existing != null && File(existing.path).isFile) {
                // Importing a book again takes it out of Trash.
                val assigned = existing.copy(folderId = targetFolderId ?: existing.folderId, deletedAt = 0)
                if (assigned != existing) saveDocument(assigned)
                return@withContext assigned
            }
            // PDF readers accept a header anywhere in the first 1 KiB (some generators prepend bytes).
            val header = ByteArray(1024); val read = staged.inputStream().use { it.read(header) }.coerceAtLeast(0)
            val format = if (String(header, 0, read, Charsets.ISO_8859_1).contains("%PDF-")) "pdf" else "epub"
            if (format == "epub") validateEpub(staged)
            val local = File(documentsDir, "$hash.$format")
            if (!local.exists()) { check(staged.renameTo(local)) { "Could not keep original document" }; created = local }
            val base = ReaderDocument(existing?.id ?: UUID.randomUUID().toString(), name.substringBeforeLast('.', name), format = format, path = local.absolutePath, contentHash = hash, sourceUri = uri.toString(), folderId = targetFolderId ?: existing?.folderId, favorite = existing?.favorite ?: false, createdAt = existing?.createdAt?.takeIf { it > 0 } ?: System.currentTimeMillis())
            val doc = if (format == "pdf") PdfReaderSession(local).use { pdf ->
                val cover = File(documentsDir, "$hash.jpg")
                val bitmap = pdf.render(0, 640)
                try { cover.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) } } finally { bitmap.recycle() }
                base.copy(pageCount = pdf.pageCount, coverPath = cover.absolutePath)
            } else {
                val publication = EpubReaderEngine.open(context, local)
                try {
                    val cover = File(documentsDir, "$hash.jpg")
                    val bitmap = publication.coverFitting(android.util.Size(320, 480))
                    if (bitmap != null) try { cover.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) } } finally { bitmap.recycle() }
                    base.copy(title = publication.metadata.title ?: base.title, author = publication.metadata.authors.joinToString { it.name }, coverPath = if (cover.isFile) cover.absolutePath else "")
                } finally { publication.close() }
            }
            val restored = existing?.let { doc.copy(locator=it.locator, progress=it.progress, openedAt=it.openedAt, sourceUri=uri.toString(), pageOrder=it.pageOrder) } ?: doc
            saveDocument(restored)
            created = null
            restored
        } finally { staged.delete(); created?.delete() }
    }

    /** Reject path traversal and expansion bombs before handing an EPUB to the navigator. */
    private fun validateEpub(file: File) {
        val archive = try { java.util.zip.ZipFile(file) } catch (notZip: java.util.zip.ZipException) { throw UserInputException(R.string.error_book_not_supported, "This file is not a PDF or EPUB book.", cause = notZip) }
        archive.use { zip ->
            requireUser(zip.getEntry("META-INF/container.xml") != null, R.string.error_book_not_epub) { "This file is not an EPUB book. Import a PDF or DRM-free EPUB." }
            var expanded = 0L; var entries = 0
            zip.entries().asSequence().forEach { entry ->
                requireUser(++entries <= 20_000 && !entry.name.startsWith('/') && !entry.name.contains('\\') && entry.name.split('/').none { it == ".." }, R.string.error_epub_damaged) { "Invalid EPUB archive" }
                requireUser(entry.size in 0..64L * 1024 * 1024 || entry.isDirectory, R.string.error_epub_too_large) { "EPUB resource is too large" }
                expanded += entry.size.coerceAtLeast(0)
                requireUser(expanded <= 512L * 1024 * 1024, R.string.error_epub_too_large) { "EPUB expands beyond the 512 MiB limit" }
            }
        }
    }

    /**
     * A private copy of every book and mark, made by one statement: a consistent view that the app's own writes (the
     * database is in WAL mode) neither wait for nor change. The live database is only read. Close it to remove the copy.
     */
    fun openSnapshot(): ReaderSnapshot {
        val live = helper.readableDatabase.path
        val directory = ScratchFiles.claim(File(context.cacheDir, "backup-snapshot-${UUID.randomUUID()}"))
        var copy: SQLiteDatabase? = null
        try {
            check(directory.mkdirs()) { "Could not prepare the backup copy." }
            // Never the default error handler: on corruption it deletes the database files, attached ones included.
            val db = SQLiteDatabase.openDatabase(File(directory, DATABASE).path, null,
                SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                DatabaseErrorHandler { throw SQLiteDatabaseCorruptException("Reader database is damaged; original files preserved") })
            copy = db
            db.execSQL("ATTACH DATABASE ? AS live", arrayOf(live))
            db.execSQL("PRAGMA main.synchronous = OFF")
            db.execSQL("CREATE TABLE main.items(kind INTEGER NOT NULL, source INTEGER NOT NULL, owner TEXT NOT NULL, payload TEXT NOT NULL, at INTEGER NOT NULL)")
            // One statement, so both tables are of the same moment; the rows never reach the Java heap.
            db.execSQL("INSERT INTO main.items SELECT 0, rowid, id, payload, opened_at FROM live.documents " +
                "UNION ALL SELECT 1, rowid, document_id, payload, created_at FROM live.annotations")
            db.execSQL("DETACH DATABASE live")
            db.execSQL("CREATE INDEX main.items_owner ON items(kind, owner, at, source)")
            return ReaderSnapshot(db, directory)
        } catch (error: Throwable) {
            runCatching { copy?.close() }
            directory.deleteRecursively()
            ScratchFiles.release(directory)
            throw error
        }
    }

    /**
     * Merges a library backup's reader data in one transaction: any failure leaves the database as it was. [books] are the
     * backup's documents without their annotations; [annotations] hands them over one at a time, in book order, with the
     * position of their book.
     */
    fun restore(version: Int, books: List<JObject>, annotations: ((Int, JObject) -> Unit) -> Unit) {
        require(version in 1..2) { "Unsupported reader backup" }
        val db = helper.writableDatabase
        var restored = emptyList<String>()
        db.beginTransaction()
        try {
            val existing = documents().associateBy { it.contentHash }
            val hashes = mutableSetOf<String>()
            val ids = books.map { json ->
                val incoming = ReaderJson.readDocument(json)
                require(incoming.format in setOf("pdf", "epub") && hashes.add(incoming.contentHash)) { "Invalid or duplicate reader document" }
                if (version == 1) {
                    require(File(incoming.path).canonicalPath.startsWith(File(context.filesDir, "media").canonicalPath + File.separator) && File(incoming.path).isFile) { "Reader original is missing" }
                    val digest = MessageDigest.getInstance("SHA-256")
                    File(incoming.path).inputStream().use { input -> val bytes = ByteArray(65536); while (true) { val count = input.read(bytes); if (count < 0) break; digest.update(bytes, 0, count) } }
                    require(digest.digest().joinToString("") { "%02x".format(it) } == incoming.contentHash) { "Reader original failed its integrity check" }
                } else require(incoming.path.isBlank()) { "Reader metadata backup must not contain a document path." }
                val found = existing[incoming.contentHash]
                val id = found?.id ?: UUID.randomUUID().toString()
                // A book that was in Trash stays there; its retention period restarts now.
                if (found == null) saveDocument(incoming.copy(id = id, path = "", coverPath = "", deletedAt = if (incoming.deletedAt > 0) System.currentTimeMillis() else 0))
                else saveDocument(found.copy(folderId = incoming.folderId))
                id
            }
            restored = ids
            var book = -1
            var known = emptySet<String>()
            annotations { index, json ->
                if (index != book) {
                    book = index
                    known = db.rawQuery("SELECT id FROM annotations WHERE document_id = ?", arrayOf(ids[index])).use { rows ->
                        buildSet { while (rows.moveToNext()) add(rows.getString(0)) }
                    }
                }
                val annotation = ReaderJson.readAnnotation(json)
                if (annotation.id !in known) saveAnnotation(annotation.copy(documentId = ids[index]))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        // What was told while it ran could not be seen by others yet.
        restored.forEach { changed(it, marks = true) }
    }
    override fun close() { helper.close() }

    companion object {
        const val DATABASE = "knotes-reader.db"
        val watchers = java.util.concurrent.CopyOnWriteArraySet<ReaderWatcher>()
        /** The start of an ink mark as [ReaderJson.annotation] writes it, up to its page. */
        private val InkStart = Regex("""^\{"id":"[^"]*","documentId":"[^"]*","kind":"INK","anchor":"\{\\"page\\":(\d+)[,}]""")
        fun readDocument(payload: String) = ReaderJson.readDocument(notebookReader.metadata(payload))
        fun readAnnotation(payload: String) = ReaderJson.readAnnotation(notebookReader.metadata(payload))
        /** Books are streamed to disk and Pdfium renders one page at a time, so size costs storage, not memory. */
        const val MAX_DOCUMENT_BYTES = 1024L * 1024 * 1024
        const val FREE_SPACE_MARGIN = 64L * 1024 * 1024
    }
}

/** What [ReaderStore.openSnapshot] copied, read one row at a time. */
internal class ReaderSnapshot(private val copy: SQLiteDatabase, private val directory: File) : Closeable {
    /** The books as they are backed up (written without file paths). With [folderIds], a book filed in any other folder is unfiled. */
    fun books(folderIds: Set<String>? = null): List<ReaderDocument> = buildList {
        copy.forEachPayload("items", "kind = 0 ORDER BY at DESC, source", emptyArray()) { payload ->
            val book = ReaderStore.readDocument(payload)
            add(if (folderIds != null && book.folderId !in folderIds) book.copy(folderId = null) else book)
        }
    }

    fun forEachAnnotation(documentId: String, action: (ReaderAnnotation) -> Unit) =
        copy.forEachPayload("items", "kind = 1 AND owner = ? ORDER BY at, source", arrayOf(documentId)) { action(ReaderStore.readAnnotation(it)) }

    /**
     * Hands [emit] the reader's part of `library.json` in pieces, one book or annotation at a time. Without [folderIds] it
     * is the text `JSONObject.toString` gave for the whole of it, which the backup signature is made from.
     */
    fun writeJson(folderIds: Set<String>? = null, emit: (ReaderPart, String) -> Unit) =
        ReaderJson.writeLibrary(books(folderIds), ::forEachAnnotation, emit)

    override fun close() {
        try { copy.close() } finally { directory.deleteRecursively(); ScratchFiles.release(directory) }
    }
}

/**
 * The `payload` of each row of [table] matching [where]. A payload larger than a chunk is read in pieces, because a whole
 * annotation can exceed Android's 2 MB cursor window.
 */
private fun SQLiteDatabase.forEachPayload(table: String, where: String, args: Array<String>, action: (String) -> Unit) {
    val limit = NotebookStorage.PageReader.CHUNK
    rawQuery("SELECT rowid, length(payload), CASE WHEN length(payload) <= $limit THEN payload END FROM $table WHERE $where", args).use { rows ->
        while (rows.moveToNext()) {
            action(if (!rows.isNull(2)) rows.getString(2)
                else NotebookStorage.PageReader(this, rows.getLong(0).toString(), rows.getLong(1), table, "rowid").use { it.readText() })
        }
    }
}

/**
 * Whether [uri] is a PDF or EPUB. The app that provides the file can fail in its own process (a NullPointerException
 * in its provider reached Folio through the binder and closed it): a step that fails counts as "not known", and the
 * file then goes through the notebook import, which reports what went wrong.
 */
internal fun isReaderDocument(context: Context, uri: Uri): Boolean {
    val resolver = context.contentResolver
    val mime = providerCall { resolver.getType(uri) }
    if (mime == "application/pdf" || mime == "application/epub+zip") return true
    val named = providerCall {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            it.moveToFirst() && it.getString(0)?.substringAfterLast('.')?.lowercase() in setOf("pdf", "epub")
        }
    }
    if (named == true) return true
    return providerCall {
        resolver.openInputStream(uri)?.use { input ->
            val header = ByteArray(5); input.read(header) == 5 && String(header, Charsets.US_ASCII) == "%PDF-"
        }
    } ?: false
}

/** [block] against another app's content provider; its failures (any exception from the binder) become null. */
private inline fun <T> providerCall(block: () -> T): T? = try {
    block()
} catch (error: kotlinx.coroutines.CancellationException) {
    throw error
} catch (error: Exception) {
    null
}
