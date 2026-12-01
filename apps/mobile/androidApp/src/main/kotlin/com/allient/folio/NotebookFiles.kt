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
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import com.github.luben.zstd.Zstd
import com.github.luben.zstd.ZstdInputStream

/**
 * Folio's file format. Exports and backups are written as `.folio` with the Folio archive id;
 * archives from before the rename (`.knotes`, `application/vnd.knotes.archive+zip`) still import.
 */
internal object FolioFormat {
    const val EXTENSION = "folio"
    const val LEGACY_EXTENSION = "knotes"
    const val ARCHIVE = "application/vnd.folio.archive+zip"
    const val LEGACY_ARCHIVE = "application/vnd.knotes.archive+zip"
    val archiveFormats = setOf(ARCHIVE, LEGACY_ARCHIVE)
    const val NOTEBOOK_SCHEMA = "urn:folio:schema:notebook:2"
    const val LIBRARY_SCHEMA = "urn:folio:schema:library:1"
}

internal data class ImportedLibrary(
    val notebooks: List<Notebook>,
    val settings: com.allient.folio.home.LibrarySettings,
)

/** Import and export operations use only app storage and user-selected document URIs. */
internal class NotebookFiles(private val context: Context) {
    private val mediaDir get() = File(context.filesDir, "media").apply { mkdirs() }
    private val exportDir get() = File(context.cacheDir, "exports").apply { mkdirs() }

    fun exportPdf(note: Notebook): File = exportFile(note.title, "pdf").also { output ->
        try {
            val document = PdfDocument()
            try {
                note.pages.forEachIndexed { index, page ->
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
        val (width, height) = exportPageSize(note)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            drawExportPage(android.graphics.Canvas(bitmap), note, page)
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch (error: Throwable) { output.delete(); throw error }
        finally { bitmap.recycle() }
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
    fun exportBackup(note: Notebook): File {
        val json = JSONObject(serializeNotebook(note))
        val assets = linkedMapOf<String, File>()
        val entryBySource = hashMapOf<String, String>()
        visitPaths(json) { path ->
            val source = File(path)
            requireUser(source.isFile && source.canonicalPath.startsWith(mediaDir.canonicalPath + File.separator), R.string.error_attachment_missing) {
                "A notebook attachment is missing."
            }
            entryBySource.getOrPut(source.absolutePath) { "assets/${UUID.randomUUID()}_${safeName(source.name).replace("..", "_")}".also { assets[it] = source } }
        }
        // Every successful export must fit the same limits used by our importer.
        requireUser(assets.size + 2 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Backup contains too many files to restore." }
        val jsonBytes = json.toString().toByteArray(Charsets.UTF_8)
        requireUser(jsonBytes.size.toLong() <= MAX_JSON_BYTES, R.string.error_backup_data_too_large) { "Notebook content exceeds the 32 MiB backup limit." }
        assets.values.forEach { source ->
            requireUser(source.length() <= MAX_ASSET_BYTES, R.string.error_backup_attachment_too_large_named, source.name) { "An attachment exceeds the 128 MiB backup limit: ${source.name}" }
        }
        requireUser(jsonBytes.size.toLong() + assets.values.sumOf { it.length() } <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) { "Notebook backup exceeds the 2 GiB restore limit." }
        val manifest = archiveManifest("notebook", 1).put("notebookPath", "notebook.json.zst")
        return exportFile(note.title, FolioFormat.EXTENSION).also { output ->
            writeZip(output, linkedMapOf(
                "manifest.json" to manifest.toString().toByteArray(Charsets.UTF_8),
                "notebook.json.zst" to Zstd.compress(jsonBytes, ZSTD_LEVEL),
            ), assets)
        }
    }

    /** One portable archive contains the whole local library, its folders, and all referenced assets. */
    fun exportLibraryBackup(notebooks: List<Notebook>, settings: com.allient.folio.home.LibrarySettings): File {
        require(notebooks.map { it.id }.distinct().size == notebooks.size) { "Notebook IDs must be unique." }
        val files = linkedMapOf<String, ByteArray>()
        val assets = linkedMapOf<String, File>()
        val entryBySource = hashMapOf<String, String>()
        val index = JSONArray()
        val readerSnapshot = ReaderStore(context).use { it.snapshot() }
        var totalJsonBytes = 0L
        notebooks.forEach { note ->
            val json = JSONObject(serializeNotebook(note))
            visitPaths(json) { path ->
                val source = File(path)
                requireUser(source.isFile && source.canonicalPath.startsWith(mediaDir.canonicalPath + File.separator), R.string.error_attachment_missing) {
                    "A notebook attachment is missing."
                }
                entryBySource.getOrPut(source.canonicalPath) { "assets/${UUID.randomUUID()}_${safeName(source.name).replace("..", "_")}".also { assets[it] = source } }
            }
            val path = "notebooks/${safeName(note.id)}/notebook.json.zst"
            val bytes = json.toString().toByteArray(Charsets.UTF_8)
            totalJsonBytes += bytes.size
            requireUser(totalJsonBytes <= MAX_JSON_BYTES, R.string.error_backup_data_too_large) { "Library notebook data exceeds the 32 MiB backup limit." }
            files[path] = Zstd.compress(bytes, ZSTD_LEVEL)
            index.put(JSONObject().put("id", note.id).put("path", path))
        }
        val library = JSONObject()
            .put("schemaVersion", 1)
            .put("folders", JSONArray().apply { settings.folders.forEach { put(folderJson(it)) } })
            .put("downloadedTemplates", JSONArray().apply { settings.downloaded.sorted().forEach(::put) })
            .put("notebooks", index)
            .put("reader", readerSnapshot)
        val libraryBytes = library.toString().toByteArray(Charsets.UTF_8)
        requireUser(totalJsonBytes + libraryBytes.size <= MAX_JSON_BYTES, R.string.error_backup_data_too_large) { "Library data exceeds the 32 MiB backup limit." }
        files["library.json.zst"] = Zstd.compress(libraryBytes, ZSTD_LEVEL)
        requireUser(files.size + assets.size + 1 <= MAX_BACKUP_ENTRIES, R.string.error_backup_too_many_files) { "Library backup contains too many files." }
        requireUser(assets.values.all { it.length() <= MAX_ASSET_BYTES }, R.string.error_backup_attachment_too_large) { "An attachment exceeds the 128 MiB backup limit." }
        requireUser(totalJsonBytes + libraryBytes.size + assets.values.sumOf { it.length() } <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) {
            "Library backup exceeds the 2 GiB limit."
        }
        val manifest = archiveManifest("library", notebooks.size)
            .put("libraryPath", "library.json.zst")
            .put("notebookCount", notebooks.size)
        return exportFile("Folio Library Backup", FolioFormat.EXTENSION).also { output ->
            writeZip(output, linkedMapOf("manifest.json" to manifest.toString().toByteArray(Charsets.UTF_8)) + files, assets)
        }
    }

    /**
     * Upper-bound size of a library archive, used to check free space before writing: uncompressed
     * notebook JSON plus each distinct notebook asset. Reader originals are never part of an archive.
     */
    fun estimateLibraryBackupBytes(notebooks: List<Notebook>): Long {
        val assets = mutableSetOf<String>()
        var total = 64L * 1024
        notebooks.forEach { note ->
            val json = JSONObject(serializeNotebook(note))
            total += json.toString().length
            visitPaths(json) { path -> File(path).takeIf { it.isFile }?.let { if (assets.add(it.canonicalPath)) total += it.length() }; path }
        }
        return total
    }

    fun backupArchiveType(uri: Uri): String? = runCatching {
        input(uri).use { source -> ZipInputStream(source.buffered()).use { zip ->
            val entry = zip.nextEntry ?: return@use null
            if (entry.name != "manifest.json") return@use null
            val bytes = java.io.ByteArrayOutputStream()
            boundedCopy(zip, bytes, 64 * 1024)
            JSONObject(bytes.toString("UTF-8")).optString("archiveType").takeIf { it in setOf("notebook", "library") }
        } }
    }.getOrNull()

    /** Restores a library archive by merging it as fresh notebook/folder copies. */
    fun importLibraryBackup(uri: Uri): ImportedLibrary {
        val staging = File(mediaDir, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val jsonEntries = mutableMapOf<String, ByteArray>()
            val assetPaths = mutableMapOf<String, String>()
            var expandedTotal = 0L
            var entryCount = 0
            var manifest: JSONObject? = null
            input(uri).use { source -> ZipInputStream(source.buffered()).use { zip ->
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
                            manifest = JSONObject(bytes.toString("UTF-8"))
                        }
                        entry.name == "library.json.zst" || entry.name.startsWith("notebooks/") && entry.name.endsWith("/notebook.json.zst") -> {
                            requireUser(!jsonEntries.containsKey(entry.name), R.string.error_backup_damaged) { "Library backup has duplicate notebook data." }
                            val bytes = java.io.ByteArrayOutputStream()
                            expandedTotal += boundedCopy(zip, bytes, MAX_JSON_CONTAINER_BYTES)
                            jsonEntries[entry.name] = bytes.toByteArray()
                        }
                        entry.name.startsWith("assets/") -> {
                            requireUser(!assetPaths.containsKey(entry.name), R.string.error_backup_damaged) { "Library backup has duplicate assets." }
                            val file = File(staging, "${UUID.randomUUID()}_${safeName(entry.name.substringAfterLast('/'))}")
                            file.outputStream().use { expandedTotal += boundedCopy(zip, it, MAX_ASSET_BYTES) }
                            assetPaths[entry.name] = file.absolutePath
                        }
                        else -> throw UserInputException(R.string.error_backup_damaged, "Library backup contains an unexpected file.")
                    }
                    requireUser(expandedTotal <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) { "Library backup exceeds the 2 GiB restore limit." }
                    zip.closeEntry()
                }
            } }
            val archiveManifest = requireNotNull(manifest) { "Backup archive manifest is missing." }
            requireUser(archiveManifest.optString("format") in FolioFormat.archiveFormats && archiveManifest.optInt("formatVersion") == 1, R.string.error_backup_unsupported) { "Unsupported backup archive version." }
            requireUser(archiveManifest.optString("archiveType") == "library" && archiveManifest.optString("compression") == "zip+zstd-json", R.string.error_backup_not_library) { "This is not a supported Folio library backup." }
            val libraryBytes = decompressJson(requireNotNull(jsonEntries.remove("library.json.zst")) { "Library index is missing." })
            var decodedJsonBytes = libraryBytes.size.toLong()
            val libraryJson = JSONObject(libraryBytes.toString(Charsets.UTF_8))
            requireUser(libraryJson.optInt("schemaVersion") == 1, R.string.error_backup_unsupported) { "Unsupported library schema version." }
            val importedFolders = libraryJson.optJSONArray("folders") ?: JSONArray()
            val folderIdMap = mutableMapOf<String, String>()
            // Trashed items stay in Trash after a restore; their retention period restarts now.
            val restoredAt = System.currentTimeMillis()
            val folders = (0 until importedFolders.length()).map { index ->
                val folder = importedFolders.getJSONObject(index)
                val oldId = folder.getString("id")
                requireUser(!folderIdMap.containsKey(oldId), R.string.error_backup_damaged) { "Library backup has duplicate folder IDs." }
                val newId = UUID.randomUUID().toString(); folderIdMap[oldId] = newId
                com.allient.folio.home.NoteFolder(newId, folder.optString("name", "Folder"), folder.optString("color", "sage"), folder.optString("style", "classic"),
                    if (folder.optLong("deletedAt", 0) > 0) restoredAt else 0, parentId = folder.optString("parentId").takeIf { it.isNotBlank() })
            }.map { folder -> folder.copy(parentId = folder.parentId?.let { folderIdMap[it] }) }
            val records = libraryJson.optJSONArray("notebooks") ?: JSONArray()
            requireUser(records.length() == archiveManifest.optInt("notebookCount", -1), R.string.error_backup_damaged) { "Library backup notebook count does not match its manifest." }
            val usedPaths = mutableSetOf<String>()
            val recordIds = mutableSetOf<String>()
            val notebooks = (0 until records.length()).map { index ->
                val record = records.getJSONObject(index)
                val path = record.getString("path")
                requireUser(path.startsWith("notebooks/") && path.endsWith("/notebook.json.zst") && usedPaths.add(path), R.string.error_backup_damaged) { "Invalid or duplicate notebook path in library index." }
                requireUser(recordIds.add(record.getString("id")), R.string.error_backup_damaged) { "Library backup has duplicate notebook IDs." }
                val compressed = requireNotNull(jsonEntries.remove(path)) { "Library backup is missing a notebook." }
                val notebookBytes = decompressJson(compressed)
                decodedJsonBytes += notebookBytes.size
                requireUser(decodedJsonBytes <= MAX_JSON_BYTES, R.string.error_backup_data_too_large) { "Library JSON exceeds the 32 MiB restore limit." }
                val json = JSONObject(notebookBytes.toString(Charsets.UTF_8))
                visitPaths(json) { asset -> requireNotNull(assetPaths[asset]) { "Library backup is missing a referenced asset." } }
                val note = deserializeNotebook(json.toString())
                requireUser(note.id == record.optString("id"), R.string.error_backup_damaged) { "Library index and notebook IDs do not match." }
                val pageIds = note.pages.associate { it.id to UUID.randomUUID().toString() }
                requireUser(pageIds.size == note.pages.size, R.string.error_backup_damaged) { "Notebook has duplicate page IDs." }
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
            val downloaded = libraryJson.optJSONArray("downloadedTemplates")?.let { array ->
                (0 until array.length()).map { array.getString(it) }.toSet()
            }.orEmpty()
            libraryJson.optJSONObject("reader")?.let { reader ->
                // Reader backups contain metadata and source URI references only; they never carry book files.
                val readerDocs = reader.optJSONArray("documents") ?: JSONArray()
                for (index in 0 until readerDocs.length()) {
                    val doc = readerDocs.getJSONObject(index)
                    val oldFolderId = doc.optString("folderId").takeIf { it.isNotBlank() }
                    if (oldFolderId != null) {
                        requireUser(folderIdMap.containsKey(oldFolderId), R.string.error_backup_damaged) { "A reader book references a missing folder." }
                        doc.put("folderId", folderIdMap.getValue(oldFolderId))
                    }
                }
                ReaderStore(context).use { it.restore(reader) }
            }
            staging.delete() // Only removes the folder when the backup had no assets.
            return ImportedLibrary(notebooks, com.allient.folio.home.LibrarySettings(folders, downloaded))
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun archiveManifest(type: String, notebookCount: Int) = JSONObject()
        .put("format", FolioFormat.ARCHIVE)
        .put("formatVersion", 1)
        .put("archiveType", type)
        .put("createdAt", System.currentTimeMillis())
        .put("compression", "zip+zstd-json")
        .put("notebookSchema", FolioFormat.NOTEBOOK_SCHEMA)
        .put("librarySchema", FolioFormat.LIBRARY_SCHEMA)
        .put("encrypted", false)
        .put("notebookCount", notebookCount)

    private fun writeZip(output: File, jsonFiles: Map<String, ByteArray>, assets: Map<String, File>) {
        try {
            ZipOutputStream(output.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                var total = 0L
                jsonFiles.forEach { (path, bytes) ->
                    total += bytes.size
                    requireUser(total <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) { "Backup exceeds the 2 GiB limit." }
                    val entry = ZipEntry(path)
                    if (path.endsWith(".zst")) {
                        entry.method = ZipEntry.STORED
                        entry.size = bytes.size.toLong()
                        entry.compressedSize = bytes.size.toLong()
                        entry.crc = CRC32().apply { update(bytes) }.value
                    }
                    zip.putNextEntry(entry); zip.write(bytes); zip.closeEntry()
                }
                assets.forEach { (path, file) ->
                    val stored = isAlreadyCompressed(file)
                    val entry = ZipEntry(path)
                    if (stored) {
                        val crc = CRC32().apply { file.inputStream().use { input ->
                            val buffer = ByteArray(8192); while (true) { val n = input.read(buffer); if (n < 0) break; update(buffer, 0, n) }
                        } }
                        entry.method = ZipEntry.STORED; entry.size = file.length(); entry.compressedSize = file.length(); entry.crc = crc.value
                    }
                    zip.putNextEntry(entry)
                    file.inputStream().use { total += boundedCopy(it, zip, MAX_ASSET_BYTES) }
                    requireUser(total <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) { "Backup exceeds the 2 GiB limit." }
                    zip.closeEntry()
                }
            }
        } catch (error: Throwable) { output.delete(); throw error }
    }

    private fun isAlreadyCompressed(file: File): Boolean = file.extension.lowercase() in setOf(
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif", "mp3", "m4a", "aac", "ogg", "opus", "mp4", "mov", "pdf", "zip", "gz", "webm",
    )

    private fun decompressJson(compressed: ByteArray): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        ZstdInputStream(compressed.inputStream()).use { input -> boundedCopy(input, output, MAX_JSON_BYTES) }
        return output.toByteArray()
    }

    fun importBackup(uri: Uri): Notebook {
        val staging = File(mediaDir, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            var jsonText: String? = null
            val seenJsonEntries = mutableSetOf<String>()
            val assets = mutableMapOf<String, String>()
            var total = 0L
            var entries = 0
            input(uri).use { source ->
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
                                val bytes = java.io.ByteArrayOutputStream()
                                total += boundedCopy(zip, bytes, MAX_JSON_BYTES)
                                if (entry.name == "notebook.json" || entry.name == "notebook.json.zst") {
                                    requireUser(jsonText == null, R.string.error_backup_damaged) { "Backup contains duplicate notebook data." }
                                    val content = if (entry.name.endsWith(".zst")) decompressJson(bytes.toByteArray()) else bytes.toByteArray()
                                    jsonText = content.toString(Charsets.UTF_8)
                                }
                                else if (entry.name == "manifest.json") {
                                    val manifest = JSONObject(bytes.toString("UTF-8"))
                                    requireUser(manifest.optString("format") in FolioFormat.archiveFormats && manifest.optInt("formatVersion") == 1, R.string.error_backup_unsupported) { "Unsupported backup archive version." }
                                    requireUser(manifest.optString("compression") in setOf("zip-deflate", "zip+zstd-json"), R.string.error_backup_unsupported) { "Unsupported backup compression format." }
                                    requireUser(manifest.optString("archiveType") == "notebook", R.string.error_backup_is_library) { "This is a whole-library backup, which is not yet supported by the single-notebook import flow." }
                                } else if (entry.name == "library.json" || entry.name == "library.json.zst" || entry.name.endsWith("/notebook.json") || entry.name.endsWith("/notebook.json.zst")) {
                                    throw UserInputException(R.string.error_backup_is_library, "This is a whole-library backup, which is not yet supported by the single-notebook import flow.")
                                }
                            } else {
                                requireUser(!assets.containsKey(entry.name), R.string.error_backup_damaged) { "Duplicate backup asset." }
                                val output = File(staging, UUID.randomUUID().toString() + "_" + safeName(entry.name.substringAfterLast('/')))
                                output.outputStream().use { total += boundedCopy(zip, it, MAX_ASSET_BYTES) }
                                assets[entry.name] = output.absolutePath
                            }
                            requireUser(total <= MAX_BACKUP_BYTES, R.string.error_backup_too_large) { "Backup exceeds the import size limit." }
                            zip.closeEntry()
                        }
                    }
                } else {
                    val bytes = java.io.ByteArrayOutputStream()
                    boundedCopy(buffered, bytes, MAX_JSON_BYTES)
                    jsonText = bytes.toString("UTF-8")
                }
            }
            val json = JSONObject(requireNotNull(jsonText) { "Notebook data is missing." })
            visitPaths(json) { path -> requireNotNull(assets[path]) { "Backup is missing a referenced asset." } }
            val note = deserializeNotebook(json.toString())
            val pageIds = note.pages.map { UUID.randomUUID().toString() }
            val lastViewedIndex = note.pages.indexOfFirst { it.id == note.lastViewedPageId }
            staging.delete() // Only removes the folder when the backup had no assets.
            return note.copy(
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

    /** [pageAspect] is the target notebook's page shape ([Notebook.pageAspect], 0 = portrait). */
    fun importImages(uri: Uri, pageAspect: Float = 0f): List<NotebookPage> {
        val image = copyAttachment(uri)
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(image.path, bounds)
            requireUser(bounds.outWidth > 0 && bounds.outHeight > 0, R.string.error_image_unsupported) { "This image format cannot be opened." }
            val rotation = runCatching { androidx.exifinterface.media.ExifInterface(image.path).rotationDegrees }.getOrDefault(0)
            val imageRatio = if (rotation == 90 || rotation == 270) bounds.outHeight.toFloat() / bounds.outWidth
                else bounds.outWidth.toFloat() / bounds.outHeight
            val pageRatio = 1f / pageHeightRatio(pageAspect)
            val width = if (imageRatio >= pageRatio) 1f else imageRatio / pageRatio
            val height = if (imageRatio >= pageRatio) pageRatio / imageRatio else 1f
            return listOf(NotebookPage(images = listOf(InkImage(path = image.path, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height))))
        } catch (error: Throwable) { File(image.path).delete(); throw error }
    }

    /**
     * One picture per PDF page, fitted inside the notebook page. [pageAspect] is the target notebook's page shape
     * ([Notebook.pageAspect], 0 = portrait); null picks it from the first page, so a landscape document gets wide pages
     * ([ImportedPages.pageAspect]) that its pages fill.
     */
    fun importPdfPages(uri: Uri, pageAspect: Float? = null): ImportedPages {
        val copied = mutableListOf<File>()
        // PdfRenderer requires a seekable descriptor; SAF providers may return a pipe.
        val localPdf = File(context.cacheDir, "pdf-import-${UUID.randomUUID()}.pdf")
        try {
            copyForImport(uri, localPdf)
            val descriptor = ParcelFileDescriptor.open(localPdf, ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor.use { PdfRenderer(it).use { renderer ->
                requireUser(renderer.pageCount >= 1, R.string.error_pdf_page_count, 1, MAX_PDF_PAGES) { "Import a PDF with 1–$MAX_PDF_PAGES pages." }
                // Each page becomes a picture, so pages (not file size) are what a notebook import is capped on.
                requireUser(renderer.pageCount <= MAX_PDF_PAGES, R.string.error_pdf_too_many_pages, renderer.pageCount, MAX_PDF_PAGES) {
                    "This PDF has ${renderer.pageCount} pages; a notebook holds up to $MAX_PDF_PAGES. Open it as a book instead." }
                val aspect = pageAspect ?: renderer.openPage(0).use { first -> landscapePageAspect(first.width, first.height) }
                // Wide pages are shown across a landscape screen, so they get more pixels than the 1200-wide portrait page.
                val pageWidth = if (aspect > 0f) 1920f else 1200f
                val pageHeight = pageWidth * pageHeightRatio(aspect)
                return ImportedPages((0 until renderer.pageCount).map { index ->
                    renderer.openPage(index).use { page ->
                        val scale = minOf(pageWidth / page.width, pageHeight / page.height)
                        val bitmap = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                        val file = File(mediaDir, "${UUID.randomUUID()}.png").also(copied::add)
                        val width = (bitmap.width / pageWidth).coerceAtMost(1f); val height = (bitmap.height / pageHeight).coerceAtMost(1f)
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            file.outputStream().use { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
                        } finally { bitmap.recycle() }
                        NotebookPage(images = listOf(InkImage(path = file.absolutePath, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height)))
                    }
                }, aspect)
            } }
        } catch (error: Throwable) { copied.forEach(File::delete); throw error }
        finally { localPdf.delete() }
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
     */
    fun importOfficePages(uri: Uri, kind: OfficeRenderer.Kind, allowFontDownload: Boolean = false, editableText: Boolean = true): ImportedPages {
        val id = UUID.randomUUID()
        val localDocument = File(context.cacheDir, "office-import-$id.${kind.extension}")
        val pdf = File(context.cacheDir, "office-import-$id.pdf")
        var text: OfficeText? = null
        try {
            copyForImport(uri, localDocument)
            if (!editableText) {
                OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload)
                return importPdfPages(Uri.fromFile(pdf))
            }
            val lifted = OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload, liftText = true)
            text = lifted
            val pages = importPdfPages(Uri.fromFile(pdf))
            if (lifted != null && lifted.pages.size == pages.size) {
                val fonts = lifted.faces.mapValues { (_, face) -> storeFontFile(face.file) }
                return ImportedPages(pages.mapIndexed { index, page -> withOfficeText(page, lifted.pages[index], lifted.faces, fonts, pages.pageAspect) }, pages.pageAspect)
            }
            android.util.Log.w(TAG, "Office text pages (${text?.pages?.size}) don't match the PDF (${pages.size}); importing pictures with their text")
            pages.forEach { page -> page.images.forEach { File(it.path).delete() } }
            OfficeRenderer(context).renderToPdf(localDocument, kind, pdf, allowFontDownload)
            return importPdfPages(Uri.fromFile(pdf))
        } finally { localDocument.delete(); pdf.delete(); text?.deleteFiles() }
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

    private fun normalizeZipPath(path: String): String {
        val parts = ArrayDeque<String>()
        path.split('/').forEach { part -> when (part) { "", "." -> Unit; ".." -> parts.removeLastOrNull(); else -> parts.addLast(part) } }
        return parts.joinToString("/")
    }

    private fun epubTextPages(chapters: List<List<String>>): List<NotebookPage> {
        // Measured on the reference page (1200 px wide); InkText scales with the page, so the wrap holds on any screen.
        val pageWidth = 1200f; val pageHeight = 1920f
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

    fun copyAttachment(uri: Uri): NoteAttachment {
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
        try { input(uri).use { source -> file.outputStream().use { boundedCopy(source, it, 20L * 1024 * 1024) } } }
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

    private fun boundedCopy(input: InputStream, output: OutputStream, limit: Long, @androidx.annotation.StringRes tooLarge: Int = R.string.error_file_too_large): Long {
        val buffer = ByteArray(8192); var total = 0L
        while (true) { val count = input.read(buffer); if (count < 0) break; total += count; requireUser(total <= limit, tooLarge) { "Selected file is too large." }; output.write(buffer, 0, count) }
        return total
    }

    private fun visitPaths(value: Any, map: (String) -> String) {
        when (value) {
            is JSONObject -> value.keys().asSequence().toList().forEach { key ->
                val child = value.get(key)
                if (key == "path" && child is String && child.isNotBlank()) value.put(key, map(child)) else visitPaths(child, map)
            }
            is JSONArray -> (0 until value.length()).forEach { visitPaths(value.get(it), map) }
        }
    }

    private fun isSafeArchivePath(path: String): Boolean = path.isNotBlank() &&
        !path.startsWith('/') && !path.contains('\\') && path.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
        (path == "notebook.json" || path == "notebook.json.zst" || path == "manifest.json" || path == "library.json" || path == "library.json.zst" || path.startsWith("notebooks/") || path.startsWith("assets/"))

    companion object {
        // Each page of a PDF imported as a notebook is one picture, so a library holds thousands of assets.
        const val MAX_BACKUP_ENTRIES = 20_000
        const val MAX_JSON_BYTES = 32L * 1024 * 1024
        const val MAX_JSON_CONTAINER_BYTES = MAX_JSON_BYTES + 1024L * 1024
        const val MAX_ASSET_BYTES = 128L * 1024 * 1024
        const val MAX_BACKUP_BYTES = 2048L * 1024 * 1024
        const val ZSTD_LEVEL = 3
        const val MAX_EPUB_PAGES = 600
        const val MAX_LEGACY_OFFICE_BYTES = 256L * 1024 * 1024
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
