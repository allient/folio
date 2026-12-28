package com.allient.folio

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/** The files of the synced folder itself, not of folders in it. [Entry.key] is where the platform finds one. */
internal interface SyncDirectory {
    class Entry(val file: SyncFile, val key: String)

    fun list(): List<Entry>
    /** [entry] as it is now, or null when it is gone. */
    fun now(entry: Entry): Entry?
    fun open(entry: Entry): InputStream
    fun create(name: String, write: (OutputStream) -> Unit): Entry
    /** Gives the file another name, never in place of another file: the result has a different name when [name] is taken. */
    fun rename(entry: Entry, name: String): Entry
    fun delete(entry: Entry)
    fun freeBytes(): Long?
}

/** A folder chosen with the system's picker. */
internal class SafSyncDirectory(private val context: Context, private val tree: Uri) : SyncDirectory {
    private val resolver get() = context.contentResolver
    private val treeId get() = DocumentsContract.getTreeDocumentId(tree)
    private val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_MIME_TYPE)

    private fun query(uri: Uri): List<SyncDirectory.Entry>? = resolver.query(uri, columns, null, null, null)?.use { cursor -> buildList {
        while (cursor.moveToNext()) {
            val name = cursor.getString(1) ?: continue
            if (cursor.getString(4) == DocumentsContract.Document.MIME_TYPE_DIR) continue
            val file = SyncFile(name, if (cursor.isNull(2)) 0 else cursor.getLong(2), if (cursor.isNull(3)) 0 else cursor.getLong(3))
            add(SyncDirectory.Entry(file, DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString()))
        }
    } }

    override fun list() = query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)) ?: throw IOException("The folder cannot be read")
    // The provider says a file is gone with an exception.
    override fun now(entry: SyncDirectory.Entry) = try { query(Uri.parse(entry.key))?.firstOrNull() } catch (_: IllegalArgumentException) { null }
    override fun open(entry: SyncDirectory.Entry) = resolver.openInputStream(Uri.parse(entry.key)) ?: throw IOException("The file cannot be opened")

    override fun create(name: String, write: (OutputStream) -> Unit): SyncDirectory.Entry {
        val uri = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, treeId), "application/octet-stream", name)
            ?: throw IOException("The file cannot be created")
        try {
            (resolver.openOutputStream(uri, "w") ?: throw IOException("The file cannot be written")).use(write)
            return query(uri)?.firstOrNull() ?: throw IOException("The new file cannot be read")
        } catch (error: Throwable) { runCatching { DocumentsContract.deleteDocument(resolver, uri) }; throw error }
    }

    override fun rename(entry: SyncDirectory.Entry, name: String): SyncDirectory.Entry {
        val uri = DocumentsContract.renameDocument(resolver, Uri.parse(entry.key), name) ?: throw IOException("The file cannot be renamed")
        return query(uri)?.firstOrNull() ?: throw IOException("The renamed file cannot be read")
    }

    override fun delete(entry: SyncDirectory.Entry) { DocumentsContract.deleteDocument(resolver, Uri.parse(entry.key)) }
    override fun freeBytes() = SafBackupFolder(context, tree).freeBytes()
}

/** A plain folder: tests, and anywhere a path is at hand. */
internal class FileSyncDirectory(private val directory: File) : SyncDirectory {
    private fun entry(file: File) = SyncDirectory.Entry(SyncFile(file.name, file.length(), file.lastModified()), file.path)
    override fun list() = (directory.listFiles() ?: throw IOException("The folder cannot be read")).filter { it.isFile }.map(::entry)
    override fun now(entry: SyncDirectory.Entry) = File(entry.key).takeIf { it.isFile }?.let(::entry)
    override fun open(entry: SyncDirectory.Entry) = File(entry.key).inputStream()
    override fun create(name: String, write: (OutputStream) -> Unit): SyncDirectory.Entry {
        val file = File(directory, name)
        try { file.outputStream().use(write) } catch (error: Throwable) { file.delete(); throw error }
        return entry(file)
    }
    override fun rename(entry: SyncDirectory.Entry, name: String): SyncDirectory.Entry {
        val target = File(directory, name)
        if (target.exists()) return entry
        if (!File(entry.key).renameTo(target)) throw IOException("The file cannot be renamed")
        return entry(target)
    }
    override fun delete(entry: SyncDirectory.Entry) { File(entry.key).delete() }
    override fun freeBytes() = directory.usableSpace
}

/** Notes as files of [directory]. One pass uses one of these. */
internal class SyncArchives(
    private val context: Context, private val directory: SyncDirectory, private val memory: SyncDatabase, private val files: NotebookFiles,
    private val note: (id: String) -> Notebook, private val place: (Notebook) -> SyncPlace, private val media: (File) -> String,
    /** Files that could not be read before are tried again. */
    private val retry: Boolean, private val checkActive: () -> Unit,
) : SyncFolder {
    private var entries = emptyMap<String, SyncDirectory.Entry>()
    private val headers = hashMapOf<SyncFile, SyncHeader>()

    override fun list(): List<SyncFile> = directory.list().also { all ->
        entries = all.associateBy { it.file.name }
        // What a stopped write left. Syncthing never lists them; the wait leaves alone what another device on a shared drive writes now.
        val old = System.currentTimeMillis() - LEFTOVER_AGE
        all.filter { it.file.name.startsWith(SyncNames.TEMPORARY) && it.file.modified in 1..old }.forEach { runCatching { directory.delete(it) } }
    }.map { it.file }

    override fun header(file: SyncFile): SyncHeader = headers[file] ?: memory.header(file)?.also { headers[file] = it } ?: reading(file) {
        directory.open(entry(file)).use { source -> ZipInputStream(source.buffered()).use { zip ->
            if (zip.nextEntry?.name != "manifest.json") throw SyncFileProblem(SyncProblem.Damaged)
            val text = java.io.ByteArrayOutputStream()
            copyBoundedText(zip, text)
            val manifest = notebookReader.metadata(text.toString("UTF-8"))
            if (manifest.optString("format") !in FolioFormat.archiveFormats) throw SyncFileProblem(SyncProblem.Damaged)
            if (manifest.optInt("formatVersion") > 1) throw SyncFileProblem(SyncProblem.Newer)
            SyncJson.readHeader(manifest.getObject("sync"))
        } }
    }.also { headers[file] = it; memory.putHeader(file, it, whole = false) }

    private fun copyBoundedText(zip: ZipInputStream, out: OutputStream) {
        val buffer = ByteArray(8192); var total = 0
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) return
            total += count
            if (total > MAX_MANIFEST) throw SyncFileProblem(SyncProblem.Damaged)
            out.write(buffer, 0, count)
        }
    }

    private fun entry(file: SyncFile) = entries[file.name]?.takeIf { it.file == file } ?: throw SyncBusy()

    /** Runs [block] on [file], remembering that it could not be read until it changes or [retry]. */
    private fun <T> reading(file: SyncFile, block: () -> T): T {
        if (!retry) problems[file]?.let { throw SyncFileProblem(it) }
        return try { block() } catch (error: Exception) {
            if (error is kotlin.coroutines.cancellation.CancellationException || error is SyncBusy || error is SecurityException) throw error
            // It was being replaced while it was read.
            if (directory.now(entry(file))?.file != file) throw SyncBusy()
            val problem = (error as? SyncFileProblem) ?: SyncFileProblem(problemOf(error), error)
            if (problem.problem != SyncProblem.Space && problem.problem != SyncProblem.Unreadable) problems[file] = problem.problem
            throw problem
        }
    }

    /** The note in [file] with the ids it has there. The caller owns [staging]. */
    fun read(file: SyncFile, staging: File, known: (String) -> File?): Notebook = copied(file) { files.importSynced(it, staging, known, checkActive) }

    /** Runs [use] on a copy of [file] in the cache: the one in the folder can change at any moment. */
    private fun <T> copied(file: SyncFile, use: (File) -> T): T = reading(file) {
        val folder = ScratchFiles.claim(File(context.cacheDir, "restore-${UUID.randomUUID()}")).apply { mkdirs() }
        try {
            if (file.size > BackupSizes.MAX_BACKUP_BYTES) throw SyncFileProblem(SyncProblem.TooLarge)
            if (folder.usableSpace < file.size * 2 + SPACE_MARGIN) throw SyncFileProblem(SyncProblem.Space)
            val copy = File(folder, "note")
            directory.open(entry(file)).use { source -> copy.outputStream().use { CheckedInput(source, checkActive).copyTo(it, 64 * 1024) } }
            if (directory.now(entry(file))?.file != file) throw SyncBusy()
            use(copy)
        } finally { folder.deleteRecursively(); ScratchFiles.release(folder) }
    }.also { memory.putHeader(file, header(file), whole = true) }

    override fun write(id: String, name: String, version: SyncVersion, replaces: SyncFile?): SyncFile {
        // A file another program put there is replaced only if it is a whole one: a damaged file is the person's to look at.
        if (replaces != null && !memory.isWhole(replaces)) copied(replaces) { copy ->
            java.util.zip.ZipFile(copy).use { zip -> val buffer = ByteArray(64 * 1024)
                zip.entries().asSequence().forEach { entry -> zip.getInputStream(entry).use { while (it.read(buffer) >= 0) checkActive() } } }
        }
        val note = note(id)
        val header = SyncHeader(id, version, place(note))
        val archive = try { files.exportSynced(note, SyncJson.header(header), media, checkActive) }
            catch (error: Exception) { if (error is kotlin.coroutines.cancellation.CancellationException) throw error; throw SyncFileProblem(problemOf(error), error) }
        try {
            directory.freeBytes()?.let { if (it < archive.length() + SPACE_MARGIN) throw SyncFileProblem(SyncProblem.Space) }
            val ready = directory.create(SyncNames.temporary()) { out -> archive.inputStream().use { CheckedInput(it, checkActive).copyTo(out, 64 * 1024) } }
            val written = try {
                if (ready.file.size != archive.length()) throw IOException("The file was not written whole")
                swap(ready, name, replaces)
            } catch (error: Throwable) { runCatching { directory.delete(ready) }; throw error }
            entries = entries + (name to written)
            headers[written.file] = header
            memory.putHeader(written.file, header, whole = true)
            return written.file
        } catch (error: IOException) { throw SyncFileProblem(SyncProblem.Unreadable, error) }
        finally { archive.delete() }
    }

    /** Puts [ready] at [name]. No other program can write between a look and a rename unseen: the old file is looked at after it moved. */
    private fun swap(ready: SyncDirectory.Entry, name: String, replaces: SyncFile?): SyncDirectory.Entry {
        val aside = replaces?.let { old ->
            val moved = directory.rename(directory.now(entry(old))?.takeIf { it.file == old } ?: throw SyncBusy(), SyncNames.temporary())
            if (moved.file.size != old.size || moved.file.modified != old.modified) { directory.rename(moved, name); throw SyncBusy() }
            moved
        }
        try {
            val named = directory.rename(ready, name)
            if (named.file.name != name) { runCatching { directory.delete(named) }; throw SyncBusy() }
            aside?.let { runCatching { directory.delete(it) } }
            return named
        } catch (error: Throwable) {
            // Put back, unless a newer file took the name meanwhile: then what it held is known here already.
            aside?.let { old -> runCatching { directory.rename(old, name).let { if (it.file.name != name) directory.delete(it) } } }
            throw error
        }
    }

    companion object {
        private const val MAX_MANIFEST = 1024 * 1024
        private const val SPACE_MARGIN = 32L * 1024 * 1024
        private const val LEFTOVER_AGE = 24 * 3600_000L
        /** Files found damaged since the app started. */
        private val problems = java.util.Collections.synchronizedMap(object : LinkedHashMap<SyncFile, SyncProblem>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SyncFile, SyncProblem>?) = size > 500
        })

        fun problemOf(error: Throwable): SyncProblem {
            val causes = generateSequence(error) { it.cause }.take(16).toList()
            causes.firstNotNullOfOrNull { it as? SyncFileProblem }?.let { return it.problem }
            if (causes.any { it is OutOfMemoryError }) return SyncProblem.Memory
            return when (error.findUserMessage()?.messageRes) {
                R.string.error_attachment_missing -> SyncProblem.Media
                R.string.error_backup_unsupported -> SyncProblem.Newer
                R.string.error_backup_too_large, R.string.error_file_too_large, R.string.error_backup_data_too_large, R.string.error_backup_too_many_files,
                R.string.error_backup_attachment_too_large, R.string.error_backup_attachment_too_large_named -> SyncProblem.TooLarge
                null -> if (causes.any { it is java.util.zip.ZipException || it is java.io.EOFException || it is com.github.luben.zstd.ZstdIOException } || error !is IOException) SyncProblem.Damaged else SyncProblem.Unreadable
                else -> SyncProblem.Damaged
            }
        }
    }
}
