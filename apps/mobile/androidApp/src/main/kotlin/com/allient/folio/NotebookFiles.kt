package com.allient.folio

import kotlin.math.roundToInt
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import com.allient.folio.reader.ReaderJson
import com.allient.folio.reader.ReaderPart
import java.io.File
import okio.sink
import okio.source
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import com.github.luben.zstd.ZstdInputStream
import com.github.luben.zstd.ZstdOutputStream

private const val SHEET_WIDTH = 1200
private const val SHEET_HEIGHT = 1920
/** An endless page's picture is at most this many sheets tall (1200 x 7680, about 37 MB). */
private const val PICTURE_SHEETS = 4

/**
 * Folio's file format. Exports and backups are written as `.folio` with the Folio archive id;
 * archives from before the rename (`.knotes`, `application/vnd.knotes.archive+zip`) still import.
 */
internal object FolioFormat {
    const val EXTENSION = "folio"
    const val LEGACY_EXTENSION = "knotes"
    const val ARCHIVE = ArchiveFormat.ARCHIVE
    const val LEGACY_ARCHIVE = ArchiveFormat.LEGACY_ARCHIVE
    val archiveFormats = setOf(ARCHIVE, LEGACY_ARCHIVE)
    const val NOTEBOOK_SCHEMA = ArchiveFormat.NOTEBOOK_SCHEMA
    const val LIBRARY_SCHEMA = ArchiveFormat.LIBRARY_SCHEMA
}

internal data class ImportedLibrary(
    val notebooks: List<Notebook>,
    val settings: com.allient.folio.home.LibrarySettings,
)

/**
 * Temporary files of exports and restores in the cache. A killed process leaves them behind; a later run removes them.
 * The app runs in one process, so whatever is in use now is [claim]ed here.
 */
internal object ScratchFiles {
    private const val ID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"
    private val partial = Regex("""$ID(\.json\.zst)?\.partial""")
    private val scratch = Regex("(restore|backup-snapshot)-$ID")
    private val sync = Regex("sync-$ID")
    private val inUse = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Call before creating [file], and [release] once it is gone. */
    fun claim(file: File): File = file.also { inUse.add(it.absolutePath) }
    fun release(file: File) { inUse.remove(file.absolutePath) }

    /** Only touches names this class's users create: `restore-<id>` and `backup-snapshot-<id>` folders, `sync-<id>` and `exports/<id>.partial` files. */
    fun removeLeftovers(cacheDir: File) {
        cacheDir.listFiles().orEmpty().filter { scratch.matches(it.name) && it.isDirectory && it.absolutePath !in inUse }
            .forEach { it.deleteRecursively() }
        // One is made without a claim and gone within a second.
        cacheDir.listFiles().orEmpty().filter { sync.matches(it.name) && it.isFile && it.absolutePath !in inUse && System.currentTimeMillis() - it.lastModified() > 60 * 60 * 1000 }.forEach { it.delete() }
        File(cacheDir, "exports").listFiles().orEmpty().filter { partial.matches(it.name) && it.isFile && it.absolutePath !in inUse }
            .forEach { it.delete() }
    }
}

/** Calls [check] before every read, so reading a long stream stops as soon as [check] throws. */
internal class CheckedInput(source: InputStream, private val check: () -> Unit) : java.io.FilterInputStream(source) {
    override fun read(): Int { check(); return super.read() }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int { check(); return super.read(buffer, offset, length) }
}

/** What is known about a document picked as the destination of a save; null where its provider does not say. */
internal data class DocumentState(val size: Long?, val modified: Long?)

internal interface SavedDocuments {
    fun state(uri: Uri): DocumentState
    fun delete(uri: Uri)
}

private class ProviderDocuments(private val context: Context) : SavedDocuments {
    override fun state(uri: Uri): DocumentState = context.contentResolver.query(uri,
        arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { cursor ->
        fun value(column: String) = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
        if (!cursor.moveToFirst()) null
        else DocumentState(value(DocumentsContract.Document.COLUMN_SIZE), value(DocumentsContract.Document.COLUMN_LAST_MODIFIED))
    } ?: DocumentState(null, null)

    override fun delete(uri: Uri) { DocumentsContract.deleteDocument(context.contentResolver, uri) }
}

/**
 * Import and export operations use only app storage and user-selected document URIs.
 * [beforeVerify] lets tests damage a written library archive before it is checked.
 */
internal class NotebookFiles(
    private val context: Context,
    private val limits: BackupLimits = BackupLimits(),
    private val beforeVerify: (File) -> Unit = {},
    private val documents: SavedDocuments = ProviderDocuments(context),
) {
    private val mediaDir get() = File(context.filesDir, "media").apply { mkdirs() }
    private val exportDir get() = File(context.cacheDir, "exports").apply { mkdirs() }

    fun exportPdf(note: Notebook): File = exportFile(note.title, "pdf").also { output ->
        try {
            val document = PdfDocument()
            try {
                val endless = note.endlessPage
                if (endless != null) repeat(endless.endlessSheets()) { index ->
                    val sheet = document.startPage(PdfDocument.PageInfo.Builder(SHEET_WIDTH, SHEET_HEIGHT, index + 1).create())
                    try { drawEndless(sheet.canvas, endless, index, index + 1, 1f) } finally { document.finishPage(sheet) }
                }
                else note.pages.forEachIndexed { index, page ->
                    val (width, height) = exportPageSize(note)
                    val pdfPage = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                    try { drawExportPage(pdfPage.canvas, note, page) }
                    finally { document.finishPage(pdfPage) }
                }
                output.outputStream().use(document::writeTo)
            } finally { document.close() }
        } catch (error: Throwable) { output.delete(); throw error }
    }

    fun exportPng(note: Notebook, page: NotebookPage): File = exportFile(note.title, "png").also { output ->
        val sheets = note.endlessPage?.endlessSheets() ?: 0
        val (width, height) = if (sheets > 0) SHEET_WIDTH to SHEET_HEIGHT * minOf(sheets, PICTURE_SHEETS) else exportPageSize(note)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            // A long page is made smaller to fit: a picture has a largest size, a PDF has as many sheets as it needs.
            if (sheets > 0) drawEndless(android.graphics.Canvas(bitmap), page, 0, sheets, minOf(1f, PICTURE_SHEETS / sheets.toFloat()))
            else drawExportPage(android.graphics.Canvas(bitmap), note, page)
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch (error: Throwable) { output.delete(); throw error }
        finally { bitmap.recycle() }
    }

    /** Sheets [from] until [until] of an endless page one under the other, [scale] times their size and in the middle. */
    private fun drawEndless(canvas: android.graphics.Canvas, page: NotebookPage, from: Int, until: Int, scale: Float) {
        canvas.drawColor(InfinitePaper.parse(page.template)?.background ?: Color.WHITE)
        val factor = SHEET_WIDTH / 600f * scale
        canvas.save()
        try {
            canvas.translate(SHEET_WIDTH * (1f - scale) / 2f, -from * SHEET_HEIGHT * scale); canvas.scale(factor, factor)
            canvas.clipRect(0f, from * 960f, 600f, until * 960f)
            NotebookRenderer.drawInfinitePattern(canvas, page.template, 600f, 0f, from * 960f, 600f, until * 960f, factor)
            NotebookRenderer.drawPage(canvas, page, 600, 960, context.filesDir, drawBackground = false)
        } finally { canvas.restore() }
    }

    /** A page as exports draw it, [scale] times their size; of an endless page the [sheet] with that number. The caller recycles it. */
    fun pagePicture(note: Notebook, page: NotebookPage, scale: Float, sheet: Int = 0): Bitmap {
        val (width, height) = exportPageSize(note)
        val bitmap = Bitmap.createBitmap((width * scale).roundToInt(), (height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap).apply { scale(scale, scale) }
        try { if (note.endlessPage != null) drawEndless(canvas, page, sheet, sheet + 1, 1f) else drawExportPage(canvas, note, page) } catch (error: Throwable) { bitmap.recycle(); throw error }
        return bitmap
    }

    /** 1200 × 1920 for portrait pages; a wide page keeps its shape at the 1920-wide size it was imported at. */
    private fun exportPageSize(note: Notebook): Pair<Int, Int> =
        note.widePageAspect?.let { 1920 to (1920 * it).roundToInt().coerceAtLeast(1) } ?: (1200 to 1920)

    private fun drawExportPage(canvas: android.graphics.Canvas, note: Notebook, page: NotebookPage) {
        if (!note.infiniteCanvas) { val (width, height) = exportPageSize(note); NotebookRenderer.drawPage(canvas, page, width, height, context.filesDir); return }
        val bounds = worldContentBounds(page)
        val scale = minOf(1120f/(bounds.width()*600f).coerceAtLeast(1f),1840f/(bounds.height()*960f).coerceAtLeast(1f))
        canvas.drawColor(com.allient.folio.InfinitePaper.parse(page.template)?.background ?: Color.WHITE)
        canvas.save()
        try {
            canvas.translate(600f-bounds.centerX()*600f*scale,960f-bounds.centerY()*960f*scale)
            canvas.scale(scale,scale)
            NotebookRenderer.drawInfinitePattern(canvas,page.template,600f,bounds.left*600f,bounds.top*960f,bounds.right*600f,bounds.bottom*960f,scale)
            NotebookRenderer.drawPage(canvas,page,600,960,context.filesDir,drawBackground=false)
        } finally { canvas.restore() }
    }

    /** A .folio ZIP package (legacy .knotes packages import the same way). JSON uses the standard Zstandard frame format; legacy ZIP exports remain importable. */
    /** [sync] is what a synced copy says about its version, in the manifest. */
    fun exportBackup(note: Notebook, sync: JSONObject? = null): File = backingUp {
        val assets = AssetEntries(single = true)
        // Every successful export must fit the same limits used by our importer.
        writeArchive(note.title) { archive ->
            archive.stored("manifest.json", ArchiveJson.manifest("notebook", System.currentTimeMillis(), 1, "notebookPath", "notebook.json.zst", sync?.toString()).toByteArray(Charsets.UTF_8))
            archive.notebook("notebook.json.zst", note, assets)
            requireUser(assets.files.size + 2 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Backup contains too many files to restore." }
            archive.assets(assets.files)
        }
    }

    /**
     * [note] as a file of a synced folder: a notebook archive any version imports, whose manifest also holds [sync]. The same
     * note always makes the same bytes, so files are named by their content ([media]) and no time of writing is kept.
     */
    fun exportSynced(note: Notebook, sync: String, media: (File) -> String, checkActive: () -> Unit): File = backingUp {
        val assets = AssetEntries(single = true) { file -> media(file) + file.extension.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(8).let { if (it.isEmpty()) "" else ".$it" } }
        writeArchive(note.title, checkActive = checkActive, entryTime = java.util.GregorianCalendar(2000, 0, 1).timeInMillis) { archive ->
            archive.stored("manifest.json", ArchiveJson.manifest("notebook", note.updatedAt, 1, "notebookPath", "notebook.json.zst", sync).toByteArray(Charsets.UTF_8))
            archive.notebook("notebook.json.zst", SyncNotes.forFile(note), assets)
            requireUser(assets.files.size + 2 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Backup contains too many files to restore." }
            archive.assets(assets.files)
        }
    }

    /**
     * Reads a file of a synced folder with the checks of [importBackup] and keeps the ids in it. New media are written to
     * [staging], a folder inside the app's media that the caller deletes if it does not use the note; [known] names a file
     * already here by the hash of its content.
     */
    fun importSynced(file: File, staging: File, known: (hash: String) -> File?, checkActive: () -> Unit): Notebook = restoring {
        readNotebookArchive({ CheckedInput(file.inputStream(), checkActive) }, staging) { name -> known(name.removePrefix("assets/").substringBefore('.')) }
    }

    /** A new folder for the media of one imported note. */
    fun newMediaFolder() = File(mediaDir, UUID.randomUUID().toString())

    /**
     * One portable archive contains the whole local library, its folders, and all referenced assets. The returned file
     * has been read back and checked against [notebooks] ([verifyLibraryBackup]).
     */
    fun exportLibraryBackup(
        notebooks: List<Notebook>, settings: com.allient.folio.home.LibrarySettings, checkActive: () -> Unit = {},
        /** The reader data to include; without it a copy is made for this export. */
        reader: ReaderSnapshot? = null,
    ): File = backingUp {
        require(notebooks.map { it.id }.distinct().size == notebooks.size) { "Notebook IDs must be unique." }
        requireUser(notebooks.size + 2 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Library backup contains too many files." }
        val assets = AssetEntries(single = false)
        val marks = reader ?: ReaderStore(context).use { it.openSnapshot() }
        // A folder deleted for good unfiles its books in a separate step, so a stored book can still point to it. The app
        // shows such a book as unfiled and the archive says the same; the stored book is left as it is.
        val folderIds = settings.folders.mapTo(hashSetOf()) { it.id }
        val manifest = ArchiveJson.manifest("library", System.currentTimeMillis(), notebooks.size, "libraryPath", "library.json.zst")
        try {
            writeArchive("Folio Library Backup", verify = { beforeVerify(it); verifyLibraryBackup(it, notebooks, checkActive, marks) }, checkActive = checkActive, limit = limits.libraryBytes) { archive ->
                archive.stored("manifest.json", manifest.toByteArray(Charsets.UTF_8))
                val index = notebooks.map { note ->
                    val path = "notebooks/${safeName(note.id)}/notebook.json.zst"
                    archive.notebook(path, note, assets)
                    note.id to path
                }
                val head = ArchiveJson.libraryHead(settings, index)
                archive.library("library.json.zst", head, marks, folderIds)
                requireUser(notebooks.size + assets.files.size + 2 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Library backup contains too many files." }
                archive.assets(assets.files)
            }
        } finally { if (reader == null) marks.close() }
    }

    /**
     * Upper-bound size of a library archive, used to check free space before writing: uncompressed
     * notebook JSON plus each distinct notebook asset. Reader originals are never part of an archive.
     */
    fun estimateLibraryBackupBytes(notebooks: List<Notebook>, checkActive: () -> Unit = {}): Long {
        val assets = mutableSetOf<String>()
        var total = 64L * 1024
        fun add(path: String) { File(path).takeIf { it.isFile }?.let { if (assets.add(it.canonicalPath)) total += it.length() } }
        notebooks.forEach { note ->
            NotebookStorage.writeNotebookJson(note, { checkActive(); total += it.length }) { page ->
                pagePaths(page).forEach(::add)
                NotebookJson.page(page)
            }
            note.attachments.forEach { if (it.path.isNotBlank()) add(it.path) }
            if (note.coverImage.isNotBlank()) add(note.coverImage)
        }
        return total
    }

    /**
     * Reads a library archive back the way a restore does and throws unless it holds every notebook of [notebooks] with
     * the same number of pages, strokes and points, and every file they reference with the same content. It also fails on
     * what [importLibraryBackup] would refuse. With [reader], its books and annotations must be the archive's.
     */
    fun verifyLibraryBackup(archive: File, notebooks: List<Notebook>, checkActive: () -> Unit = {}, reader: ReaderSnapshot? = null) {
        try {
            archive.inputStream().use { BackupArchiveVerifier.verify(CheckedInput(it, checkActive), notebooks.size) }
            java.util.zip.ZipFile(archive).use { zip -> verifyContent(zip, notebooks, checkActive, reader) }
        } catch (error: Exception) {
            if (error is kotlin.coroutines.cancellation.CancellationException) throw error
            throw UserIoException(R.string.error_backup_verify, "The backup could not be verified: ${error.message}", cause = error)
        }
    }

    private data class Content(val pages: Int, val strokes: Long, val points: Long, val files: List<Pair<Long, Long>>)

    private fun verifyContent(zip: java.util.zip.ZipFile, notebooks: List<Notebook>, checkActive: () -> Unit, reader: ReaderSnapshot?) {
        fun entry(name: String) = checkNotNull(zip.getEntry(name)) { "Missing entry $name" }
        fun open(item: ZipEntry): InputStream = CheckedInput(zip.getInputStream(item), checkActive)
        zip.entries().asSequence().forEach { check(isSafeArchivePath(it.name)) { "Invalid entry ${it.name}" } }
        requireLibraryManifest(notebookReader.metadata(open(entry("manifest.json")).use { it.reader().readText() }))
        val sources = hashMapOf<String, Pair<Long, Long>>()
        val entries = hashMapOf<String, Pair<Long, Long>>()
        val index = entry("library.json.zst")
        val text = { zstdText(open(index), limits.libraryBytes) }
        val library = LibraryJson.readIndex(text, limits)
        val folderIds = libraryFolderIds(library)
        requireReaderFolders(library, folderIds)
        verifyReader(library, text, folderIds.toHashSet(), reader, checkActive)
        val records = library.getArray("notebooks")
        check(records.length == notebooks.size) { "Library index count differs" }
        val paths = (0 until records.length).associate { records.getObject(it).getString("id") to records.getObject(it).getString("path") }
        check(paths.size == notebooks.size && paths.values.distinct().size == notebooks.size) { "Library index has duplicates" }
        notebooks.forEach { note ->
            var expectedStrokes = 0L; var expectedPoints = 0L
            val referenced = note.attachments.mapTo(mutableListOf(note.coverImage)) { it.path }
            note.pages.forEach { page ->
                checkActive()
                expectedStrokes += page.strokes.size
                page.strokes.forEach { expectedPoints += it.points.size }
                referenced += pagePaths(page)
            }
            val expected = Content(note.pages.size, expectedStrokes, expectedPoints, referenced.filter { it.isNotBlank() }
                .map { path -> sources.getOrPut(path) { CheckedInput(File(path).inputStream(), checkActive).use(::fingerprint) } }.sortedWith(FILE_ORDER))
            val item = entry(checkNotNull(paths[note.id]) { "Notebook missing from the library index" })
            var pages = 0; var strokes = 0L; var points = 0L
            val pageIds = mutableListOf<String>()
            val found = mutableListOf<Pair<Long, Long>>()
            val read = NotebookStorage.readNotebookStream({ zstdText(open(item), limits.libraryBytes) }, limits.metadataBytes + READ_SLACK, limits.pageChars + READ_SLACK,
                { json -> visitPaths(json) { path -> found += entries.getOrPut(path) { open(entry(path)).use(::fingerprint) }; path } },
                { page -> checkActive(); pageIds += page.id; pages++; strokes += page.strokes.size; page.strokes.forEach { points += it.points.size } })
            check(read.id == note.id) { "Notebook id differs" }
            requireUniquePageIds(pageIds)
            check(Content(pages, strokes, points, found.sortedWith(FILE_ORDER)) == expected) { "Notebook content differs" }
        }
    }

    /** Reads every annotation back and, with [expected], compares each book and annotation with it. */
    private fun verifyReader(library: JObject, text: () -> java.io.Reader, folderIds: Set<String>, expected: ReaderSnapshot?, checkActive: () -> Unit) {
        fun digest() = java.security.MessageDigest.getInstance("SHA-256")
        fun java.security.MessageDigest.add(item: String) { update(item.toByteArray(Charsets.UTF_8)); update(0) }
        val found = digest()
        readerBooks(library.optObject("reader")).forEach { found.add(ReaderJson.backupDocument(ReaderJson.readDocument(it))) }
        LibraryJson.readAnnotations(text, limits) { book, json ->
            checkActive()
            found.add("$book ${ReaderJson.annotation(ReaderJson.readAnnotation(json))}")
        }
        if (expected == null) return
        val wanted = digest()
        val books = expected.books(folderIds)
        books.forEach { wanted.add(ReaderJson.backupDocument(it)) }
        books.forEachIndexed { book, doc ->
            expected.forEachAnnotation(doc.id) { checkActive(); wanted.add("$book ${ReaderJson.annotation(it)}") }
        }
        check(java.security.MessageDigest.isEqual(wanted.digest(), found.digest())) { "Reader data differs" }
    }

    // The checks of a library restore that verification shares, so an archive a restore would refuse never counts.

    private fun requireSupportedManifest(manifest: JObject) =
        requireUser(manifest.optString("format") in FolioFormat.archiveFormats && manifest.optInt("formatVersion") == 1, R.string.error_backup_unsupported) { "Unsupported backup archive version." }

    private fun requireLibraryManifest(manifest: JObject) {
        requireSupportedManifest(manifest)
        requireUser(manifest.optString("archiveType") == "library" && manifest.optString("compression") == "zip+zstd-json", R.string.error_backup_not_library) { "This is not a supported Folio library backup." }
    }

    /** Checks the library index's version and folders and returns the folder IDs. */
    private fun libraryFolderIds(library: JObject): List<String> {
        requireUser(library.optInt("schemaVersion") == 1, R.string.error_backup_unsupported) { "Unsupported library schema version." }
        val folders = library.optArray("folders") ?: JArray()
        val ids = (0 until folders.length).map { folders.getObject(it).getString("id") }
        requireUser(ids.distinct().size == ids.size, R.string.error_backup_damaged) { "Library backup has duplicate folder IDs." }
        return ids
    }

    private fun readerBooks(reader: JObject?): List<JObject> = reader?.optArray("documents")
        ?.let { books -> (0 until books.length).map { books.getObject(it) } }.orEmpty()

    private fun folderOf(book: JObject): String? = book.optString("folderId").takeIf { it.isNotBlank() }

    private fun requireReaderFolders(library: JObject, folderIds: List<String>) {
        val known = folderIds.toHashSet()
        readerBooks(library.optObject("reader")).forEach { book ->
            requireUser(folderOf(book).let { it == null || it in known }, R.string.error_backup_damaged) { "A reader book references a missing folder." }
        }
    }

    private fun requireUniquePageIds(ids: List<String>) =
        requireUser(ids.distinct().size == ids.size, R.string.error_backup_damaged) { "Notebook has duplicate page IDs." }

    /** Size and CRC of a stream. */
    private fun fingerprint(input: InputStream): Pair<Long, Long> {
        val crc = CRC32(); val buffer = ByteArray(64 * 1024); var size = 0L
        while (true) { val count = input.read(buffer); if (count < 0) break; crc.update(buffer, 0, count); size += count }
        return size to crc.value
    }

    private fun pagePaths(page: NotebookPage): List<String> = ArchivePaths.pagePaths(page)

    private fun zstdText(compressed: InputStream, limit: Long): java.io.Reader =
        java.io.InputStreamReader(BoundedInput(ZstdInputStream(compressed), limit), Charsets.UTF_8)

    private object NoOutput : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    /** Fails once more than [limit] bytes have been read; [total] counts them. */
    private class BoundedInput(source: InputStream, private val limit: Long) : java.io.FilterInputStream(source) {
        var total = 0L
            private set
        private fun add(count: Long) {
            total += count
            requireUser(total <= limit, R.string.error_backup_too_large) { "Backup data exceeds the size limit." }
        }
        override fun read(): Int = super.read().also { if (it >= 0) add(1) }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = super.read(buffer, offset, length).also { if (it > 0) add(it.toLong()) }
    }

    /** Running out of memory (or of stack, on absurdly nested data) fails the backup with a message instead of crashing. */
    private inline fun <T> backingUp(block: () -> T): T = try { removeLeftovers(); block() } catch (error: OutOfMemoryError) {
        AppAnalytics.recordError(error, "backup")
        throw UserIoException(R.string.error_backup_memory, "Not enough memory to write the backup.", cause = error)
    }

    private fun removeLeftovers() { runCatching { ScratchFiles.removeLeftovers(context.cacheDir) } }

    private inline fun <T> restoring(block: () -> T): T = try { removeLeftovers(); block() } catch (error: OutOfMemoryError) {
        AppAnalytics.recordError(error, "restore")
        throw UserStateException(R.string.error_restore_memory, "Not enough memory to restore the backup.", cause = error)
    } catch (error: StackOverflowError) {
        throw UserInputException(R.string.error_backup_damaged, "Backup data is nested too deeply.", cause = error)
    }

    fun backupArchiveType(uri: Uri): String? = runCatching {
        // Only whole libraries are protected with a password.
        if (input(uri).use(SealedBackup::isSealed)) return@runCatching "library"
        input(uri).use { source -> ZipInputStream(source.buffered()).use { zip ->
            val entry = zip.nextEntry ?: return@use null
            if (entry.name != "manifest.json") return@use null
            val bytes = java.io.ByteArrayOutputStream()
            boundedCopy(zip, bytes, 64 * 1024)
            notebookReader.metadata(bytes.toString("UTF-8")).optString("archiveType").takeIf { it in setOf("notebook", "library") }
        } }
    }.getOrNull()

    /**
     * Restores a library archive by merging it as fresh notebook/folder copies. It stops where [checkActive] throws. A
     * protected one opens with this device's own backup password or with [password], else it throws [SealedBackup.WrongPassword].
     */
    fun importLibraryBackup(uri: Uri, password: String? = null, checkActive: () -> Unit = {}): ImportedLibrary = restoring {
        fun open(uri: Uri) = SealedBackup.open(input(uri).buffered()) { salt, rounds -> BackupPassword(context).keyFor(salt) ?: password?.let { SealedBackup.key(it, salt, rounds) } }
        val staging = File(mediaDir, UUID.randomUUID().toString()).apply { mkdirs() }
        // Compressed notebook data waits here until the library index (written after it) says what it is; the index too.
        val scratch = ScratchFiles.claim(File(context.cacheDir, "restore-${UUID.randomUUID()}")).apply { mkdirs() }
        try {
            val jsonEntries = mutableMapOf<String, File>()
            var libraryCompressed: File? = null
            val assetPaths = mutableMapOf<String, String>()
            var expandedTotal = 0L
            var assetBytes = 0L
            var entryCount = 0
            var manifest: JObject? = null
            open(uri).use { source -> ZipInputStream(source.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    requireUser(++entryCount <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Library backup contains too many files." }
                    if (entry.isDirectory) { zip.closeEntry(); continue }
                    requireUser(isSafeArchivePath(entry.name), R.string.error_backup_damaged) { "Invalid library backup entry." }
                    when {
                        entry.name == "manifest.json" -> {
                            requireUser(manifest == null, R.string.error_backup_damaged) { "Library backup has duplicate manifests." }
                            val bytes = java.io.ByteArrayOutputStream()
                            expandedTotal += boundedCopy(zip, bytes, 64 * 1024)
                            manifest = notebookReader.metadata(bytes.toString("UTF-8"))
                        }
                        entry.name == "library.json.zst" -> {
                            requireUser(libraryCompressed == null, R.string.error_backup_damaged) { "Library backup has duplicate notebook data." }
                            val file = File(scratch, UUID.randomUUID().toString())
                            file.outputStream().use { expandedTotal += boundedCopy(zip, it, limits.libraryBytes, R.string.error_backup_too_large) }
                            libraryCompressed = file
                        }
                        entry.name.startsWith("notebooks/") && entry.name.endsWith("/notebook.json.zst") -> {
                            requireUser(!jsonEntries.containsKey(entry.name), R.string.error_backup_damaged) { "Library backup has duplicate notebook data." }
                            val file = File(scratch, UUID.randomUUID().toString())
                            file.outputStream().use { expandedTotal += boundedCopy(zip, it, limits.libraryBytes, R.string.error_backup_too_large) }
                            jsonEntries[entry.name] = file
                        }
                        entry.name.startsWith("assets/") -> {
                            requireUser(!assetPaths.containsKey(entry.name), R.string.error_backup_damaged) { "Library backup has duplicate assets." }
                            val file = File(staging, "${UUID.randomUUID()}_${safeName(entry.name.substringAfterLast('/'))}")
                            val size = file.outputStream().use { boundedCopy(zip, it, MAX_ASSET_BYTES) }
                            expandedTotal += size; assetBytes += size
                            assetPaths[entry.name] = file.absolutePath
                        }
                        else -> throw UserInputException(R.string.error_backup_damaged, "Library backup contains an unexpected file.")
                    }
                    requireUser(expandedTotal <= limits.libraryBytes, R.string.error_backup_too_large) { "Library backup exceeds the restore limit." }
                    zip.closeEntry()
                }
            } }
            val archiveManifest = requireNotNull(manifest) { "Backup archive manifest is missing." }
            requireLibraryManifest(archiveManifest)
            val libraryFile = requireNotNull(libraryCompressed) { "Library index is missing." }
            val libraryPasses = mutableListOf<BoundedInput>()
            val libraryText = {
                val bounded = BoundedInput(ZstdInputStream(libraryFile.inputStream()), limits.libraryBytes - assetBytes).also(libraryPasses::add)
                java.io.InputStreamReader(bounded, Charsets.UTF_8)
            }
            val libraryJson = LibraryJson.readIndex(libraryText, limits)
            var decodedBytes = assetBytes + libraryPasses.maxOf { it.total }
            val oldFolderIds = libraryFolderIds(libraryJson)
            val importedFolders = libraryJson.optArray("folders") ?: JArray()
            val folderIdMap = mutableMapOf<String, String>()
            // Trashed items stay in Trash after a restore; their retention period restarts now.
            val restoredAt = System.currentTimeMillis()
            val folders = (0 until importedFolders.length).map { index ->
                val folder = importedFolders.getObject(index)
                val oldId = folder.getString("id")
                val newId = UUID.randomUUID().toString(); folderIdMap[oldId] = newId
                com.allient.folio.home.NoteFolder(newId, folder.optString("name", "Folder"), folder.optString("color", "sage"), folder.optString("style", "classic"),
                    if (folder.optLong("deletedAt", 0) > 0) restoredAt else 0, parentId = folder.optString("parentId").takeIf { it.isNotBlank() }, exam = folder.optInt("exam", 0).coerceAtLeast(0))
            }.map { folder -> folder.copy(parentId = folder.parentId?.let { folderIdMap[it] }) }
            val records = libraryJson.optArray("notebooks") ?: JArray()
            requireUser(records.length == archiveManifest.optInt("notebookCount", -1), R.string.error_backup_damaged) { "Library backup notebook count does not match its manifest." }
            val usedPaths = mutableSetOf<String>()
            val recordIds = mutableSetOf<String>()
            val notebooks = (0 until records.length).map { index ->
                checkActive()
                val record = records.getObject(index)
                val path = record.getString("path")
                requireUser(path.startsWith("notebooks/") && path.endsWith("/notebook.json.zst") && usedPaths.add(path), R.string.error_backup_damaged) { "Invalid or duplicate notebook path in library index." }
                requireUser(recordIds.add(record.getString("id")), R.string.error_backup_damaged) { "Library backup has duplicate notebook IDs." }
                val compressed = requireNotNull(jsonEntries.remove(path)) { "Library backup is missing a notebook." }
                val (note, size) = readNotebookFile(compressed, zstd = true, assetPaths, limits.libraryBytes - decodedBytes, "Library backup is missing a referenced asset.")
                decodedBytes += size
                compressed.delete()
                requireUser(note.id == record.optString("id"), R.string.error_backup_damaged) { "Library index and notebook IDs do not match." }
                val pageIds = note.pages.associate { it.id to UUID.randomUUID().toString() }
                requireUniquePageIds(note.pages.map { it.id })
                val lastPage = pageIds[note.lastViewedPageId]
                note.copy(
                    id = UUID.randomUUID().toString(), updatedAt = System.currentTimeMillis(),
                    folderId = note.folderId?.let(folderIdMap::get), deletedAt = if (note.deletedAt > 0) restoredAt else 0,
                    pages = note.pages.map { page -> page.copy(
                        id = pageIds.getValue(page.id),
                        strokes = page.strokes.map { it.copy(id = UUID.randomUUID().toString()) },
                        texts = page.texts.map { it.copy(id = UUID.randomUUID().toString()) },
                        images = page.images.map { it.copy(id = UUID.randomUUID().toString()) },
                    ) },
                    lastViewedPageId = lastPage,
                    attachments = note.attachments.map { it.copy(id = UUID.randomUUID().toString()) },
                )
            }
            requireUser(jsonEntries.isEmpty(), R.string.error_backup_damaged) { "Library backup contains unreferenced notebook data." }
            val downloaded = libraryJson.optArray("downloadedTemplates")?.let { array ->
                (0 until array.length).map { array.getString(it) }.toSet()
            }.orEmpty()
            libraryJson.optObject("reader")?.let { reader ->
                // Reader backups contain metadata and source URI references only; they never carry book files.
                requireReaderFolders(libraryJson, oldFolderIds)
                readerBooks(reader).forEach { book -> folderOf(book)?.let { book.put("folderId", folderIdMap.getValue(it)) } }
                // Last, in one transaction: a failure anywhere leaves the reader database as it was.
                ReaderStore(context).use { store ->
                    reader.getArray("documents")
                    store.restore(reader.getInt("version"), readerBooks(reader)) { action ->
                        LibraryJson.readAnnotations(libraryText, limits) { book, json -> checkActive(); action(book, json) }
                    }
                }
            }
            staging.delete() // Only removes the folder when the backup had no assets.
            ImportedLibrary(notebooks, com.allient.folio.home.LibrarySettings(folders, downloaded))
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        } finally { scratch.deleteRecursively(); ScratchFiles.release(scratch) }
    }

    /**
     * Reads one notebook's JSON file page by page, points its paths at the restored [assets] (every referenced one must
     * be there) and returns the note with the number of JSON bytes it took, at most [limit].
     */
    private fun readNotebookFile(file: File, zstd: Boolean, assets: Map<String, String>, limit: Long, missing: String): Pair<Notebook, Long> {
        val passes = mutableListOf<BoundedInput>()
        val note = NotebookStorage.readNotebook({
            val source = file.inputStream()
            val bounded = BoundedInput(if (zstd) ZstdInputStream(source) else source.buffered(), limit).also(passes::add)
            java.io.InputStreamReader(bounded, Charsets.UTF_8)
        }, limits.metadataBytes + READ_SLACK, limits.pageChars + READ_SLACK) { json -> visitPaths(json) { path -> requireNotNull(assets[path]) { missing } } }
        // The first pass reads to the end of the data; the second may stop at the closing brace.
        return note to passes.maxOf { it.total }
    }

    /**
     * Writes an archive to a temporary file, checks it with [verify] and only then gives it its name.
     * A failure leaves no file behind.
     */
    private fun writeArchive(title: String, verify: (File) -> Unit = {}, checkActive: () -> Unit = {}, entryTime: Long? = null, limit: Long = limits.totalBytes, content: (ArchiveWriter) -> Unit): File {
        val output = exportFile(title, FolioFormat.EXTENSION)
        // A short name of its own: a long title already uses most of the 255 bytes a file name may have, with no room for a suffix.
        val partial = ScratchFiles.claim(File(output.parentFile, "${UUID.randomUUID()}.partial"))
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                content(ArchiveWriter(zip, checkActive, entryTime, limit))
            }
            verify(partial)
            if (!partial.renameTo(output)) throw UserIoException(R.string.error_backup_failed, "Could not finish the backup.")
            return output
        } catch (error: Throwable) { partial.delete(); throw error }
        finally { ScratchFiles.release(partial) }
    }

    /** Archive names of the files notebooks refer to; a file used several times is stored once. */
    private inner class AssetEntries(private val single: Boolean, private val name: (File) -> String = { "${UUID.randomUUID()}_${safeName(it.name).replace("..", "_")}" }) {
        val files = linkedMapOf<String, File>()
        private val bySource = hashMapOf<String, String>()
        private val mediaRoot = mediaDir.canonicalPath + File.separator

        fun entry(path: String): String {
            if (path.isBlank()) return path
            val source = File(path)
            val canonical = source.canonicalPath
            requireUser(source.isFile && canonical.startsWith(mediaRoot), R.string.error_attachment_missing) {
                "A notebook attachment is missing."
            }
            return bySource.getOrPut(canonical) {
                if (single) requireUser(source.length() <= MAX_ASSET_BYTES, R.string.error_backup_attachment_too_large_named, source.name) { "An attachment exceeds the 128 MiB backup limit: ${source.name}" }
                else requireUser(source.length() <= MAX_ASSET_BYTES, R.string.error_backup_attachment_too_large) { "An attachment exceeds the 128 MiB backup limit." }
                "assets/${name(source)}".also { files[it] = source }
            }
        }
    }

    private inner class ArchiveWriter(private val zip: ZipOutputStream, private val checkActive: () -> Unit, private val entryTime: Long?, private val limit: Long) {
        private var total = 0L
        private fun entryNamed(path: String) = ZipEntry(path).also { entry -> entryTime?.let { entry.time = it } }

        fun count(bytes: Long) {
            checkActive()
            total += bytes
            requireUser(total <= limit, R.string.error_backup_too_large) { "Backup exceeds the limit of $limit bytes." }
        }

        /** The manifest: small, and already in memory. */
        fun stored(path: String, bytes: ByteArray) {
            count(bytes.size.toLong())
            zip.putNextEntry(entryNamed(path)); zip.write(bytes); zip.closeEntry()
        }

        /**
         * Compresses [content] into a temporary file, then copies it into a stored entry (which needs its size and CRC
         * before the first byte). Changing the deflate level between entries to skip the file corrupts archives on Android.
         */
        private fun compressed(path: String, content: (write: (String) -> Unit) -> Unit) {
            val packed = ScratchFiles.claim(File(exportDir, "${UUID.randomUUID()}.json.zst.partial"))
            try {
                ZstdOutputStream(packed.outputStream(), ZSTD_LEVEL).use { zstd ->
                    val counted = object : java.io.FilterOutputStream(zstd) {
                        override fun write(buffer: ByteArray, offset: Int, length: Int) { count(length.toLong()); zstd.write(buffer, offset, length) }
                    }
                    val writer = java.io.OutputStreamWriter(counted, Charsets.UTF_8)
                    // In slices: encoding a whole page in one call copies it again.
                    content { text ->
                        var start = 0
                        while (start < text.length) { val length = minOf(WRITE_SLICE, text.length - start); writer.write(text.substring(start, start + length)); start += length }
                    }
                    writer.flush()
                }
                val (size, crc) = CheckedInput(packed.inputStream(), checkActive).use(::fingerprint)
                zip.putNextEntry(entryNamed(path).apply { method = ZipEntry.STORED; this.size = size; compressedSize = size; this.crc = crc })
                CheckedInput(packed.inputStream(), checkActive).use { it.copyTo(zip) }
                zip.closeEntry()
            } finally { packed.delete(); ScratchFiles.release(packed) }
        }

        /** `library.json`: [head] (the library without "reader") and the reader data, a book or annotation at a time. */
        fun library(path: String, head: String, reader: ReaderSnapshot, folderIds: Set<String>) = compressed(path) { write ->
            var metadata = 0L
            fun described(length: Int) {
                metadata += length
                requireUser(metadata <= limits.metadataBytes, R.string.error_backup_data_too_large) { "Library data exceeds the metadata limit." }
            }
            described(head.length)
            write(head.dropLast(1))
            write(",\"reader\":")
            reader.writeJson(folderIds) { part, text ->
                checkActive()
                when (part) {
                    ReaderPart.BOOK -> {
                        requireUser(text.length <= limits.bookChars, R.string.error_backup_data_too_large) { "A reader book's details exceed the backup limit." }
                        described(text.length)
                    }
                    ReaderPart.ANNOTATION -> requireUser(text.length <= limits.annotationChars, R.string.error_backup_data_too_large) { "An annotation exceeds the backup limit." }
                    ReaderPart.STRUCTURE -> Unit
                }
                write(text)
            }
            write("}")
        }

        /** One notebook a page at a time. The JSON is the same as `serializeNotebook` with file paths replaced by archive names. */
        fun notebook(path: String, note: Notebook, assets: AssetEntries) = compressed(path) { write ->
            var metadata = 0L
            var inPage = false
            val renamed = note.copy(attachments = note.attachments.map { it.copy(path = assets.entry(it.path)) }, coverImage = assets.entry(note.coverImage))
            NotebookStorage.writeNotebookJson(renamed, { text ->
                if (!inPage) {
                    metadata += text.length
                    requireUser(metadata <= limits.metadataBytes, R.string.error_backup_data_too_large) { "Notebook details exceed the metadata limit." }
                }
                inPage = false
                write(text)
            }) { page ->
                checkActive()
                val text = NotebookJson.page(page.copy(
                    images = page.images.map { it.copy(path = assets.entry(it.path), video = assets.entry(it.video)) },
                    texts = page.texts.map { item -> if (item.fontFiles.isEmpty()) item else item.copy(fontFiles = item.fontFiles.map(assets::entry)) },
                ))
                requireUser(text.length <= limits.pageChars, R.string.error_backup_data_too_large) { "A page exceeds the backup limit." }
                inPage = true
                text
            }
        }

        fun assets(files: Map<String, File>) {
            files.forEach { (path, file) ->
                val entry = entryNamed(path)
                if (isAlreadyCompressed(file)) {
                    val crc = CheckedInput(file.inputStream(), checkActive).use(::fingerprint).second
                    entry.method = ZipEntry.STORED; entry.size = file.length(); entry.compressedSize = file.length(); entry.crc = crc
                }
                zip.putNextEntry(entry)
                count(CheckedInput(file.inputStream(), checkActive).use { boundedCopy(it, zip, MAX_ASSET_BYTES) })
                zip.closeEntry()
            }
        }
    }

    private fun isAlreadyCompressed(file: File): Boolean = file.extension.lowercase() in setOf(
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "mp3", "m4a", "aac", "ogg", "opus", "mp4", "mov", "pdf", "zip", "gz", "webm",
    )

    fun importBackup(uri: Uri): Notebook = restoring {
        val staging = newMediaFolder()
        try {
            val note = readNotebookArchive({ input(uri) }, staging)
            val pageIds = note.pages.map { UUID.randomUUID().toString() }
            val lastViewedIndex = note.pages.indexOfFirst { it.id == note.lastViewedPageId }
            note.copy(
                id = UUID.randomUUID().toString(),
                updatedAt = System.currentTimeMillis(), deletedAt = 0,
                lastViewedPageId = pageIds.getOrNull(lastViewedIndex),
                pages = note.pages.mapIndexed { index, page -> page.copy(
                    id = pageIds[index],
                    strokes = page.strokes.map { it.copy(id = UUID.randomUUID().toString()) },
                    texts = page.texts.map { it.copy(id = UUID.randomUUID().toString()) },
                    images = page.images.map { it.copy(id = UUID.randomUUID().toString()) },
                ) },
                attachments = note.attachments.map { it.copy(id = UUID.randomUUID().toString()) },
            )
        } catch (error: Throwable) { staging.deleteRecursively(); throw error }
    }

    /** The one notebook of an archive, checked and as it is in there, with its files in [staging] or, when [present] has them, where those are. */
    private fun readNotebookArchive(open: () -> InputStream, staging: File, present: (entry: String) -> File? = { null }): Notebook {
        staging.mkdirs()
        // The notebook JSON is copied here (as it is in the archive) and then read page by page.
        val scratch = ScratchFiles.claim(File(context.cacheDir, "restore-${UUID.randomUUID()}")).apply { mkdirs() }
        try {
            val jsonFile = File(scratch, "notebook")
            var jsonFound = false
            var jsonCompressed = false
            val seenJsonEntries = mutableSetOf<String>()
            val assets = mutableMapOf<String, String>()
            var total = 0L
            var assetBytes = 0L
            var entries = 0
            open().use { source ->
                val buffered = source.buffered()
                buffered.mark(4)
                val first = buffered.read(); val second = buffered.read(); buffered.reset()
                if (first == 'P'.code && second == 'K'.code) {
                    ZipInputStream(buffered).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            requireUser(++entries <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Backup contains too many files." }
                            if (entry.isDirectory) continue
                            requireUser(isSafeArchivePath(entry.name), R.string.error_backup_damaged) { "Invalid backup entry." }
                            if (entry.name == "manifest.json" || entry.name == "library.json" || entry.name == "library.json.zst" ||
                                entry.name.endsWith("/notebook.json") || entry.name.endsWith("/notebook.json.zst") ||
                                entry.name == "notebook.json" || entry.name == "notebook.json.zst") {
                                requireUser(seenJsonEntries.add(entry.name), R.string.error_backup_damaged) { "Duplicate JSON entry in backup." }
                                if (entry.name == "notebook.json" || entry.name == "notebook.json.zst") {
                                    requireUser(!jsonFound, R.string.error_backup_damaged) { "Backup contains duplicate notebook data." }
                                    jsonFound = true
                                    jsonCompressed = entry.name.endsWith(".zst")
                                    jsonFile.outputStream().use { total += boundedCopy(zip, it, limits.totalBytes, R.string.error_backup_too_large) }
                                }
                                else if (entry.name == "manifest.json") {
                                    val bytes = java.io.ByteArrayOutputStream()
                                    total += boundedCopy(zip, bytes, limits.metadataBytes, R.string.error_backup_data_too_large)
                                    val manifest = notebookReader.metadata(bytes.toString("UTF-8"))
                                    requireSupportedManifest(manifest)
                                    requireUser(manifest.optString("compression") in setOf("zip-deflate", "zip+zstd-json"), R.string.error_backup_unsupported) { "Unsupported backup compression format." }
                                    requireUser(manifest.optString("archiveType") == "notebook", R.string.error_backup_is_library) { "This is a whole-library backup, which is not yet supported by the single-notebook import flow." }
                                } else {
                                    throw UserInputException(R.string.error_backup_is_library, "This is a whole-library backup, which is not yet supported by the single-notebook import flow.")
                                }
                            } else {
                                requireUser(!assets.containsKey(entry.name), R.string.error_backup_damaged) { "Duplicate backup asset." }
                                val here = present(entry.name)
                                val output = here ?: File(staging, UUID.randomUUID().toString() + "_" + safeName(entry.name.substringAfterLast('/')))
                                val size = (if (here != null) NoOutput else output.outputStream()).use { boundedCopy(zip, it, MAX_ASSET_BYTES) }
                                total += size; assetBytes += size
                                assets[entry.name] = output.absolutePath
                            }
                            requireUser(total <= limits.totalBytes, R.string.error_backup_too_large) { "Backup exceeds the import size limit." }
                            zip.closeEntry()
                        }
                    }
                } else {
                    jsonFile.outputStream().use { boundedCopy(buffered, it, limits.totalBytes) }
                    jsonFound = true
                }
            }
            require(jsonFound) { "Notebook data is missing." }
            val note = readNotebookFile(jsonFile, jsonCompressed, assets, limits.totalBytes - assetBytes, "Backup is missing a referenced asset.").first
            staging.delete() // Only removes the folder when the backup had no assets.
            return note
        } catch (error: Throwable) { staging.deleteRecursively(); throw error }
        finally { scratch.deleteRecursively(); ScratchFiles.release(scratch) }
    }

    /** [pageAspect] is the target notebook's page shape ([Notebook.pageAspect], 0 = portrait). */
    fun importImages(uri: Uri, pageAspect: Float = 0f): List<NotebookPage> {
        val image = copyAttachment(uri)
        try { return listOf(NotebookPage(images = listOf(fitPicture(image.path, pageAspect)))) }
        catch (error: Throwable) { File(image.path).delete(); throw error }
    }

    /** A video as its picture, which plays where it stands ([NoteVideo]). */
    fun importVideo(uri: Uri): List<NotebookPage> {
        val video = copyAttachment(uri, MAX_VIDEO_BYTES, R.string.video_too_large); val written = mutableListOf(File(video.path))
        try {
            val picture = VideoPicture.of(written.first()); requireUser(picture != null, R.string.video_unsupported) { "This video cannot be opened." }
            return listOf(NotebookPage(images = listOf(fitPicture(still(picture!!, written)).copy(video = video.path))))
        } catch (error: Throwable) { written.forEach(File::delete); throw error }
    }

    /** A YouTube video as its picture, [uri], or a plain one when there was none. */
    fun importVideoLink(uri: Uri, link: String): List<NotebookPage> {
        val written = mutableListOf<File>()
        try {
            val picture = if (uri == Uri.EMPTY) null else input(uri).use { BitmapFactory.decodeStream(it) }
            return listOf(NotebookPage(images = listOf(fitPicture(still(VideoPicture.wide(picture), written)).copy(link = link))))
        } catch (error: Throwable) { written.forEach(File::delete); throw error }
    }

    private fun still(picture: android.graphics.Bitmap, written: MutableList<File>): String {
        val file = File(mediaDir, "${UUID.randomUUID()}_video.jpg").also { written += it }
        file.outputStream().use { check(picture.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it)) { "The picture could not be written" } }
        return file.path
    }

    /** The picture at [path] as an image as large as fits a page of [pageAspect], centred; refuses a file that is not a picture. */
    fun fitPicture(path: String, pageAspect: Float = 0f): InkImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        requireUser(bounds.outWidth > 0 && bounds.outHeight > 0, R.string.error_image_unsupported) { "This image format cannot be opened." }
        val rotation = runCatching { androidx.exifinterface.media.ExifInterface(path).rotationDegrees }.getOrDefault(0)
        val imageRatio = if (rotation == 90 || rotation == 270) bounds.outHeight.toFloat() / bounds.outWidth
            else bounds.outWidth.toFloat() / bounds.outHeight
        val pageRatio = 1f / pageHeightRatio(pageAspect)
        val width = if (imageRatio >= pageRatio) 1f else imageRatio / pageRatio
        val height = if (imageRatio >= pageRatio) pageRatio / imageRatio else 1f
        return InkImage(path = path, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height)
    }

    /**
     * The picture for a page's own template: an image, or page [pdfPage] (0-based) of a PDF, with the same checks and
     * size limits as inserting either. [pageAspect] is the notebook's page shape. Call on a worker thread.
     */
    fun importTemplate(uri: Uri, pageAspect: Float = 0f, pdfPage: Int = 0): InkImage =
        if (!isPdf(uri)) importImages(uri, pageAspect).single().images.single()
        else withPdf(uri) { renderer, sources ->
            val written = mutableListOf<File>()
            try { pictureOfPage(renderer, pdfPage.coerceIn(0, renderer.pageCount - 1), pageAspect, written, sources) }
            catch (error: Throwable) { written.forEach(File::delete); throw error }
        }

    fun isPdf(uri: Uri): Boolean = context.contentResolver.getType(uri) == "application/pdf" ||
        uri.lastPathSegment?.endsWith(".pdf", ignoreCase = true) == true ||
        // Some providers name no type: look at the file's first bytes.
        runCatching { input(uri).use { stream -> val head = ByteArray(5); stream.read(head) == 5 && String(head) == "%PDF-" } }.getOrDefault(false)

    /** Call on a worker thread. */
    fun pdfPageCount(uri: Uri): Int = withPdf(uri, takePages = false) { renderer, _ -> renderer.pageCount }

    /** Opens a copy of an untrusted PDF within the import limits (size, free storage, page count). */
    private fun <T> withPdf(uri: Uri, takePages: Boolean = true, use: (PdfRenderer, PdfPages?) -> T): T {
        // PdfRenderer requires a seekable descriptor; SAF providers may return a pipe.
        val localPdf = File(context.cacheDir, "pdf-import-${UUID.randomUUID()}.pdf")
        try {
            copyForImport(uri, localPdf)
            return ParcelFileDescriptor.open(localPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor -> PdfRenderer(descriptor).use { renderer ->
                requireUser(renderer.pageCount >= 1, R.string.error_pdf_page_count, 1, MAX_PDF_PAGES) { "Import a PDF with 1–$MAX_PDF_PAGES pages." }
                // Each page becomes a picture, so pages (not file size) are what a notebook import is capped on.
                requireUser(renderer.pageCount <= MAX_PDF_PAGES, R.string.error_pdf_too_many_pages, renderer.pageCount, MAX_PDF_PAGES) {
                    "This PDF has ${renderer.pageCount} pages; a notebook holds up to $MAX_PDF_PAGES. Open it as a book instead." }
                (if (takePages) PdfPages.open(context, localPdf) else null).use { pages -> use(renderer, pages) }
            } }
        } finally { localPdf.delete() }
    }

    /**
     * An open copy of an untrusted PDF for choosing pages (checked like [withPdf]: size, free storage, 1 to
     * [MAX_PDF_PAGES] pages). Calls are serialized, because [PdfRenderer] draws one page at a time; [close] deletes the copy.
     */
    inner class PdfSession internal constructor(private val local: File, private val descriptor: ParcelFileDescriptor, private val renderer: PdfRenderer) : java.io.Closeable {
        private var closed = false
        val pageCount: Int = renderer.pageCount

        fun isLandscape(index: Int): Boolean = synchronized(this) { check(!closed); renderer.openPage(index).use { it.width > it.height } }

        /** Page [index] drawn [width] px wide in its own proportions, on white. */
        fun thumbnail(index: Int, width: Int): Bitmap = synchronized(this) {
            check(!closed)
            renderer.openPage(index).use { page ->
                val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.WHITE); page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }
        }

        /** Page [index] fitted and centred on a white [width] x [height] picture. */
        fun fitted(index: Int, width: Int, height: Int): Bitmap = synchronized(this) {
            check(!closed)
            renderer.openPage(index).use { page ->
                val scale = minOf(width.toFloat() / page.width, height.toFloat() / page.height)
                val w = (page.width * scale).toInt().coerceIn(1, width); val h = (page.height * scale).toInt().coerceIn(1, height)
                val inner = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    inner.eraseColor(Color.WHITE); page.render(inner, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE); android.graphics.Canvas(it).drawBitmap(inner, (width - w) / 2f, (height - h) / 2f, null)
                    }
                } finally { inner.recycle() }
            }
        }

        override fun close() = synchronized(this) {
            if (!closed) { closed = true; runCatching { renderer.close() }; runCatching { descriptor.close() }; local.delete(); Unit }
        }
    }

    /** Opens [uri] for choosing pages. A refused file (too large, corrupt, encrypted, no pages) leaves nothing behind. Call on a worker thread. */
    fun openPdfSession(uri: Uri): PdfSession {
        val local = File(context.cacheDir, "pdf-import-${UUID.randomUUID()}.pdf")
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            copyForImport(uri, local)
            descriptor = ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)
            requireUser(renderer.pageCount >= 1, R.string.error_pdf_page_count, 1, MAX_PDF_PAGES) { "Import a PDF with 1–$MAX_PDF_PAGES pages." }
            requireUser(renderer.pageCount <= MAX_PDF_PAGES, R.string.error_pdf_too_many_pages, renderer.pageCount, MAX_PDF_PAGES) {
                "This PDF has ${renderer.pageCount} pages; a notebook holds up to $MAX_PDF_PAGES. Open it as a book instead." }
            return PdfSession(local, descriptor, renderer)
        } catch (error: Throwable) {
            runCatching { renderer?.close() }; runCatching { descriptor?.close() }; local.delete()
            throw error
        }
    }

    /** Page [index] as a picture in [mediaDir], fitted inside a notebook page; its file is added to [written] and holds the page itself from [sources] ([PagePdf]). */
    private fun pictureOfPage(renderer: PdfRenderer, index: Int, aspect: Float, written: MutableList<File>, sources: PdfPages?): InkImage {
        // Wide pages are shown across a landscape screen, so they get more pixels than the 1200-wide portrait page.
        val pageWidth = if (aspect > 0f) 1920f else 1200f
        val pageHeight = pageWidth * pageHeightRatio(aspect)
        return renderer.openPage(index).use { page ->
            val scale = minOf(pageWidth / page.width, pageHeight / page.height)
            val bitmap = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
            val file = File(mediaDir, "${UUID.randomUUID()}.png").also(written::add)
            val width = (bitmap.width / pageWidth).coerceAtMost(1f); val height = (bitmap.height / pageHeight).coerceAtMost(1f)
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                file.outputStream().use { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
                sources?.page(index)?.let { PagePdf.attach(file, it) }
            } finally { bitmap.recycle() }
            InkImage(path = file.absolutePath, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height)
        }
    }

    /**
     * One picture per PDF page, fitted inside the notebook page. [pageAspect] is the target notebook's page shape
     * ([Notebook.pageAspect], 0 = portrait); null picks it from the first page, so a landscape document gets wide pages
     * ([ImportedPages.pageAspect]) that its pages fill.
     */
    fun importPdfPages(uri: Uri, pageAspect: Float? = null): ImportedPages {
        val copied = mutableListOf<File>()
        try {
            return withPdf(uri) { renderer, sources ->
                val aspect = pageAspect ?: renderer.openPage(0).use { first -> landscapePageAspect(first.width, first.height) }
                ImportedPages((0 until renderer.pageCount).map { index -> NotebookPage(images = listOf(pictureOfPage(renderer, index, aspect, copied, sources))) }, aspect)
            }
        } catch (error: Throwable) { copied.forEach(File::delete); throw error }
    }

    /**
     * Imports a Word (.docx) or PowerPoint (.pptx) file as notebook pages: [OfficeRenderer] lays it out offline and
     * prints it to a PDF, which then imports like a PDF (one picture per page or slide, same page cap). Same size and
     * free-storage limits as a PDF. Call on a worker thread.
     */
    /**
     * Word and PowerPoint: each page or slide keeps its exact design as a picture on a locked "Page" layer, and its
     * text becomes editable text blocks on a "Text" layer above, drawn with the document's own font files (copied
     * into [mediaDir] as `font-<sha256>.ttf`, shared between notes). If the renderer's pages and the PDF disagree,
     * the file is imported again as pictures with the text in them, so no text is lost.
     * With [editableText] false (the user chose an exact picture), each page is only the picture, text included.
     * [landscape] is the orientation chosen for a PowerPoint file: false puts each slide on a normal portrait page,
     * true makes wide pages, null (and every Word file) follows the file's own orientation.
     */
    fun importOfficePages(uri: Uri, kind: OfficeRenderer.Kind, allowFontDownload: Boolean = false, editableText: Boolean = true, landscape: Boolean? = null): ImportedPages {
        val id = UUID.randomUUID()
        val localDocument = File(context.cacheDir, "office-import-$id.${kind.extension}")
        val pdf = File(context.cacheDir, "office-import-$id.pdf")
        var text: OfficeText? = null
        fun printedPages() = importPdfPages(Uri.fromFile(pdf), when (landscape.takeIf { kind == OfficeRenderer.Kind.Pptx }) {
            null -> null
            false -> 0f
            true -> widePageAspectOf(pdf)
        })
        try {
            copyForImport(uri, localDocument)
            if (!editableText) {
                OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload)
                return printedPages()
            }
            val lifted = OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload, liftText = true)
            text = lifted
            val pages = printedPages()
            if (lifted != null && lifted.pages.size == pages.size) {
                val fonts = lifted.faces.mapValues { (_, face) -> storeFontFile(face.file) }
                return ImportedPages(pages.mapIndexed { index, page -> withOfficeText(page, lifted.pages[index], lifted.faces, fonts, pages.pageAspect) }, pages.pageAspect)
            }
            android.util.Log.w(TAG, "Office text pages (${text?.pages?.size}) don't match the PDF (${pages.size}); importing pictures with their text")
            pages.forEach { page -> page.images.forEach { File(it.path).delete() } }
            OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload)
            return printedPages()
        } finally { localDocument.delete(); pdf.delete(); text?.deleteFiles() }
    }

    /** The first page's shape lying down, as a wide page's [Notebook.pageAspect]. */
    private fun widePageAspectOf(pdf: File): Float =
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor -> PdfRenderer(descriptor).use { renderer ->
            renderer.openPage(0).use { page -> (minOf(page.width, page.height).toFloat() / maxOf(page.width, page.height, 1)).coerceIn(WIDE_PAGE_ASPECT_RANGE) }
        } }

    /**
     * Whether a PowerPoint (.pptx) file's slides are wider than tall, from the slide size in the presentation part;
     * null when it cannot be read (the import itself reports what is wrong). Call on a worker thread.
     */
    fun pptxIsLandscape(uri: Uri): Boolean? {
        val local = File(context.cacheDir, "office-orientation-${UUID.randomUUID()}.pptx")
        return try {
            copyForImport(uri, local)
            java.util.zip.ZipFile(local).use { zip ->
                val entry = zip.getEntry("ppt/presentation.xml") ?: return null
                // The slide size is near the start of a small part; a crafted huge one is not read further.
                val xml = zip.getInputStream(entry).use { input ->
                    val bytes = ByteArray(MAX_PRESENTATION_XML_BYTES)
                    var length = 0
                    while (length < bytes.size) { val read = input.read(bytes, length, bytes.size - length); if (read < 0) break; length += read }
                    String(bytes, 0, length, Charsets.UTF_8)
                }
                val size = Regex("<(?:\\w+:)?sldSz\\b[^>]*>").find(xml)?.value ?: return null
                fun side(name: String) = Regex("\\b$name=[\"'](\\d+)[\"']").find(size)?.groupValues?.get(1)?.toLongOrNull()
                val width = side("cx") ?: return null
                val height = side("cy") ?: return null
                width > height
            }
        } catch (error: Exception) {
            android.util.Log.w(TAG, "Could not read the slide size", error)
            null
        } finally { local.delete() }
    }

    /** A font file in [mediaDir], named by its content so notes that use the same font share one copy. */
    private fun storeFontFile(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) } }
        val name = "font-" + digest.digest().joinToString("") { "%02x".format(it) } + ".ttf"
        val target = File(mediaDir, name)
        if (!target.exists() || target.length() != file.length()) {
            val partial = File(mediaDir, "$name.partial")
            file.copyTo(partial, overwrite = true)
            if (!partial.renameTo(target)) { partial.delete(); throw java.io.IOException("Could not store font $name") }
        }
        return target.absolutePath
    }

    /**
     * Puts the lifted [blocks] of one page on top of its picture: positions map through the picture's place on the
     * notebook page (letterboxed by [importPdfPages]); the line pitch is matched with the block's own font.
     */
    private fun withOfficeText(page: NotebookPage, blocks: List<OfficeText.Block>, faces: Map<String, OfficeText.Face>, fonts: Map<String, String>, pageAspect: Float): NotebookPage {
        val picture = page.images.singleOrNull() ?: return page
        val paint = android.graphics.Paint()
        val texts = blocks.map { block ->
            val files = block.faces.mapNotNull(fonts::get)
            val size = (block.size * picture.width * 600f).coerceIn(1f, 512f)
            paint.typeface = files.firstOrNull()?.let { runCatching { android.graphics.Typeface.createFromFile(it) }.getOrNull() } ?: android.graphics.Typeface.DEFAULT
            paint.textSize = size * 1200f / 600f
            val pitch = block.pitch * picture.height * 1200f * pageHeightRatio(pageAspect)
            val primary = block.faces.firstOrNull()?.let(faces::get)
            InkText(
                text = block.text,
                x = picture.x + block.x * picture.width,
                y = picture.y + block.baseline * picture.height,
                size = size,
                color = block.color,
                layerId = OFFICE_TEXT_LAYER,
                font = builtInFont(primary?.family, block.font),
                bold = block.bold,
                italic = block.italic,
                alignment = block.align,
                lineSpacing = if (pitch > 0f && paint.fontSpacing > 0f) (pitch / paint.fontSpacing).coerceIn(.6f, 2.5f) else 1f,
                fontFiles = files,
            )
        }
        return page.copy(
            layers = listOf(InkLayer(OFFICE_PAGE_LAYER, "Page", locked = true), InkLayer(OFFICE_TEXT_LAYER, "Text")) + page.layers,
            images = page.images.map { it.copy(layerId = OFFICE_PAGE_LAYER) },
            texts = page.texts + texts,
        )
    }

    /** The built-in font closest to [family], used where the font file is missing (older Folio, a damaged file). */
    private fun builtInFont(family: String?, fallback: String): String {
        val name = family.orEmpty().lowercase(java.util.Locale.ROOT)
        return when {
            name.isEmpty() -> fallback
            "mono" in name || "courier" in name -> "Mono"
            ("serif" in name && "sans" !in name) || "caladea" in name || "cambria" in name || "times" in name -> "Serif"
            else -> "Sans"
        }
    }

    /**
     * Imports a legacy Word 97–2003 (.doc) or PowerPoint 97–2003 (.ppt) file as pages of typed text, like an EPUB: the
     * shared [legacyWordParagraphs] / [legacyPowerPointSlides] read only the text (each slide starts a new page).
     * Formatting and pictures are left out. Call on a worker thread.
     */
    fun importLegacyOfficePages(uri: Uri, powerPoint: Boolean): List<NotebookPage> {
        val local = File(context.cacheDir, "legacy-office-import-${UUID.randomUUID()}")
        try {
            copyForImport(uri, local)
            requireUser(local.length() <= MAX_LEGACY_OFFICE_BYTES, R.string.error_file_too_large) { "Legacy Office files must be smaller than 256 MiB." }
            val chapters = try {
                val bytes = local.readBytes()
                if (powerPoint) legacyPowerPointSlides(bytes) else listOf(legacyWordParagraphs(bytes))
            } catch (error: LegacyOfficeException) {
                if (error.reason == LegacyOfficeException.Reason.Encrypted) throw UserInputException(R.string.error_office_protected, error.message.orEmpty(), cause = error)
                throw UserInputException(R.string.error_office_unreadable, "Could not read the legacy Office file: ${error.message}", cause = error)
            }
            val pages = epubTextPages(chapters)
            requireUser(pages.isNotEmpty(), R.string.error_office_no_text) { "This document has no text to import." }
            requireUser(pages.size <= MAX_EPUB_PAGES, R.string.error_epub_too_long, MAX_EPUB_PAGES) { "This document is too long to import as a notebook (more than $MAX_EPUB_PAGES pages)." }
            return pages
        } finally { local.delete() }
    }

    /**
     * Turns a DRM-free EPUB into notebook pages of typed text you can write over. Each spine document starts a new page;
     * text is wrapped and paginated for the reference 1200×1920 page. Images and styling are not kept.
     */
    fun importEpubPages(uri: Uri): Pair<String?, List<NotebookPage>> {
        val localEpub = File(context.cacheDir, "epub-import-${UUID.randomUUID()}.epub")
        try {
            copyForImport(uri, localEpub)
            val zip = try { java.util.zip.ZipFile(localEpub) } catch (notZip: java.util.zip.ZipException) { throw UserInputException(R.string.error_epub_not_epub, "This file is not an EPUB book.", cause = notZip) }
            zip.use {
                fun read(path: String): String? = zip.getEntry(path)?.let { entry ->
                    requireUser(entry.size <= 16L * 1024 * 1024, R.string.error_epub_chapter_too_large) { "This EPUB has a chapter that is too large to import." }
                    zip.getInputStream(entry).use { stream -> stream.readBytes().toString(Charsets.UTF_8) }
                }
                requireUser(zip.getEntry("META-INF/encryption.xml") == null, R.string.error_epub_drm_import) { "This EPUB is protected (DRM) and can't be imported." }
                val container = read("META-INF/container.xml") ?: throw UserInputException(R.string.error_epub_not_epub, "This file is not an EPUB book.")
                val opfPath = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(container)?.groupValues?.get(1)
                    ?: throw UserInputException(R.string.error_epub_no_package, "This EPUB has no package file.")
                val opf = read(opfPath) ?: throw UserInputException(R.string.error_epub_no_package, "This EPUB has no package file.")
                val base = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val manifest = Regex("<(?:\\w+:)?item\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf).mapNotNull { tag ->
                    val attributes = Regex("([\\w:-]+)\\s*=\\s*\"([^\"]*)\"").findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                    val id = attributes["id"] ?: return@mapNotNull null
                    id to (attributes["href"] ?: return@mapNotNull null)
                }.toMap()
                val spine = Regex("<(?:\\w+:)?itemref\\b[^>]*idref\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE).findAll(opf).map { it.groupValues[1] }.toList()
                val title = Regex("<dc:title[^>]*>(.*?)</dc:title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(opf)
                    ?.groupValues?.get(1)?.let { epubParagraphs(it).joinToString(" ") }?.ifBlank { null }
                val chapters = spine.mapNotNull { idref -> manifest[idref] }.map { href ->
                    val path = normalizeZipPath(base + Uri.decode(href.substringBefore('#')))
                    epubParagraphs(read(path).orEmpty())
                }
                val pages = epubTextPages(chapters)
                requireUser(pages.isNotEmpty(), R.string.error_epub_no_text) { "This EPUB has no text to import." }
                requireUser(pages.size <= MAX_EPUB_PAGES, R.string.error_epub_too_long, MAX_EPUB_PAGES) { "This book is too long to import as a notebook (more than $MAX_EPUB_PAGES pages). Open it in the reader instead." }
                return title to pages
            }
        } finally { localEpub.delete() }
    }

    /** An Anki deck as square pages of flashcards. Call on a worker thread. */
    fun importAnki(uri: Uri): ImportedPages {
        val local = File(context.cacheDir, "anki-import-${UUID.randomUUID()}.apkg")
        try { copyForImport(uri, local); return ImportedPages(AnkiImport(context).read(local).pages, AnkiPages.ASPECT) } finally { local.delete() }
    }

    private fun normalizeZipPath(path: String): String {
        val parts = ArrayDeque<String>()
        path.split('/').forEach { part -> when (part) { "", "." -> Unit; ".." -> parts.removeLastOrNull(); else -> parts.addLast(part) } }
        return parts.joinToString("/")
    }

    /** The text of a recording on pages of its own, in a notebook of [pageAspect] pages; its stretches of speech are gathered into paragraphs. */
    fun transcriptPages(name: String, transcript: String, pageAspect: Float = 0f): List<NotebookPage> {
        val paragraphs = mutableListOf<String>()
        transcript.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            if (paragraphs.isEmpty() || paragraphs.last().length > 400) paragraphs += line.trim() else paragraphs[paragraphs.lastIndex] += " " + line.trim()
        }
        return epubTextPages(listOf(paragraphs), if (pageAspect > 0f) 1200f * pageAspect else 1920f).mapIndexed { index, page -> if (index == 0) page.copy(outline = name) else page }
    }

    private fun epubTextPages(chapters: List<List<String>>, pageHeight: Float = 1920f): List<NotebookPage> {
        // Measured on the reference page (1200 px wide); InkText scales with the page, so the wrap holds on any screen.
        val pageWidth = 1200f
        val paint = android.text.TextPaint().apply { isAntiAlias = true; typeface = android.graphics.Typeface.SERIF; textSize = EPUB_TEXT_SIZE * pageWidth / 600f }
        val maxWidth = (EPUB_BOX_WIDTH * pageWidth).toInt()
        val lineHeight = paint.fontSpacing * EPUB_LINE_SPACING
        val linesPerPage = (((EPUB_BOTTOM - EPUB_TOP) * pageHeight) / lineHeight).toInt().coerceAtLeast(1)
        val wrapped = chapters.map { paragraphs ->
            paragraphs.flatMapIndexed { index, paragraph ->
                val layout = android.text.StaticLayout.Builder.obtain(paragraph, 0, paragraph.length, paint, maxWidth).build()
                val lines = (0 until layout.lineCount).map { paragraph.substring(layout.getLineStart(it), layout.getLineEnd(it)).trimEnd() }
                if (index == 0) lines else listOf("") + lines
            }
        }
        val firstBaseline = EPUB_TOP + -paint.fontMetrics.ascent / pageHeight
        return paginateChapterLines(wrapped, linesPerPage).map { lines ->
            NotebookPage(texts = listOf(InkText(text = lines.joinToString("\n"), x = (1f - EPUB_BOX_WIDTH) / 2f, y = firstBaseline,
                size = EPUB_TEXT_SIZE, font = "Serif", lineSpacing = EPUB_LINE_SPACING, boxWidth = EPUB_BOX_WIDTH)))
        }
    }

    fun copyAttachment(uri: Uri, limit: Long = 20L * 1024 * 1024, @androidx.annotation.StringRes tooLarge: Int = R.string.error_file_too_large): NoteAttachment {
        var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Attachment"
        // Metadata is optional: some document providers expose a readable stream without a query.
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) name = cursor.getString(column) ?: name
            }
        }
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val file = File(mediaDir, "${UUID.randomUUID()}_${safeName(name)}")
        try { input(uri).use { source -> file.outputStream().use { boundedCopy(source, it, limit, tooLarge) } } }
        catch (error: Throwable) { file.delete(); throw error }
        return NoteAttachment(name = name, path = file.absolutePath, mimeType = mime)
    }

    fun shareFile(file: File, mimeType: String) {
        val uri = contentUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share notebook").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openAttachment(attachment: NoteAttachment) {
        val uri = contentUri(File(attachment.path))
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, attachment.mimeType)
            clipData = ClipData.newRawUri(attachment.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun writeToUri(file: File, destination: Uri) {
        // Some providers (cloud drives) reject the truncate mode; the destination is a freshly created document.
        val stream = runCatching { context.contentResolver.openOutputStream(destination, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(destination, "w")
        requireNotNull(stream) { "Cannot save this document." }.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /** Reads a saved copy back and fails unless it has the same size and content as [file]. */
    fun verifyWritten(file: File, destination: Uri) {
        val same = input(destination).use(::fingerprint) == file.inputStream().use(::fingerprint)
        if (!same) throw UserIoException(R.string.error_backup_verify, "The saved copy does not match the backup.")
    }

    /**
     * Saves [archive] to the document picked for a manual backup and reads it back. When that fails the document is
     * deleted, but only if the picker made it for this save: empty and modified no earlier than [pickedSince]. Anything
     * else, or a provider that does not say, is never deleted.
     */
    fun saveBackup(archive: File, destination: Uri, pickedSince: Long, beforeCheck: () -> Unit = {}) {
        val before = runCatching { documents.state(destination) }.getOrNull()
        val isNew = pickedSince > 0 && before?.size == 0L && (before.modified ?: 0L) >= pickedSince - TIMESTAMP_SLACK_MS
        try {
            writeToUri(archive, destination)
            beforeCheck()
            verifyWritten(archive, destination)
        } catch (error: Throwable) {
            if (isNew) runCatching { documents.delete(destination) }.onFailure(error::addSuppressed)
            throw error
        }
    }

    private fun contentUri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    private fun input(uri: Uri) = requireNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open the selected document." }
    private fun exportFile(title: String, extension: String) = File(exportDir, "${safeName(title)}-${UUID.randomUUID()}.$extension")
    private fun safeName(name: String) = name.toSafeFileName("Notebook")

    /**
     * Copies a PDF, EPUB, Word or PowerPoint file picked for "Import as notebook" to [target] (a seekable local file). Same limits as the
     * reader import: up to 1 GiB, and only when the copy fits in free storage, so a large book never fills the disk.
     */
    private fun copyForImport(uri: Uri, target: File) {
        val size = runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            }
        }.getOrNull() ?: -1L
        requireUser(size <= ReaderStore.MAX_DOCUMENT_BYTES, R.string.error_document_too_large) { "Documents must be smaller than 1 GiB." }
        if (size > 0) requireUser(target.parentFile!!.usableSpace > size + ReaderStore.FREE_SPACE_MARGIN, R.string.error_not_enough_storage) {
            "Not enough free storage to import this document." }
        input(uri).use { source -> target.outputStream().use { boundedCopy(source, it, ReaderStore.MAX_DOCUMENT_BYTES, R.string.error_document_too_large) } }
    }

    private fun boundedCopy(input: InputStream, output: OutputStream, limit: Long, @androidx.annotation.StringRes tooLarge: Int = R.string.error_file_too_large): Long =
        copyBounded(input.source(), output.sink(), limit) { requireUser(false, tooLarge) { "Selected file is too large." }; error("unreachable") }

    private fun visitPaths(value: Any, map: (String) -> String) = ArchivePaths.visit(value, map)

    private fun isSafeArchivePath(path: String) = ArchivePaths.isSafe(path)

    companion object {
        // Each page of a PDF imported as a notebook is one picture, so a library holds thousands of assets.
        const val MAX_BACKUP_ENTRIES = BackupSizes.MAX_BACKUP_ENTRIES
        const val MAX_METADATA_BYTES = BackupSizes.MAX_METADATA_BYTES
        const val MAX_ASSET_BYTES = BackupSizes.MAX_ASSET_BYTES
        /** As large as a file in a backup or a .folio file may be. */
        const val MAX_VIDEO_BYTES = MAX_ASSET_BYTES
        const val MAX_BACKUP_BYTES = BackupSizes.MAX_BACKUP_BYTES
        const val ZSTD_LEVEL = 3
        private const val WRITE_SLICE = 64 * 1024
        /** Some providers keep modification times only to the second or two. */
        private const val TIMESTAMP_SLACK_MS = 2_000L
        /** The JSON reader reads a little ahead, so import allows slightly more than export writes. */
        private const val READ_SLACK = 64L * 1024
        private val FILE_ORDER = compareBy<Pair<Long, Long>>({ it.first }, { it.second })
        const val MAX_EPUB_PAGES = 600
        const val MAX_LEGACY_OFFICE_BYTES = 256L * 1024 * 1024
        const val MAX_PRESENTATION_XML_BYTES = 1024 * 1024
        const val MAX_PDF_PAGES = 500
        const val TAG = "NotebookFiles"
        /** Layers of an imported Word or PowerPoint page: the design picture (locked) and the lifted text. */
        const val OFFICE_PAGE_LAYER = "office-page"
        const val OFFICE_TEXT_LAYER = "office-text"
        const val EPUB_TEXT_SIZE = 19f
        const val EPUB_LINE_SPACING = 1.3f
        const val EPUB_BOX_WIDTH = .84f
        const val EPUB_TOP = .06f
        const val EPUB_BOTTOM = .95f
    }
}
