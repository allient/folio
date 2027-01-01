package com.allient.folio

import okio.Buffer
import okio.Sink
import okio.Source

/** Size limits shared by export and import of `.folio` archives. */
object BackupSizes {
    // Each page of a PDF imported as a notebook is one picture, so a library holds thousands of assets.
    const val MAX_BACKUP_ENTRIES = 20_000
    const val MAX_METADATA_BYTES = 32L * 1024 * 1024
    const val MAX_ASSET_BYTES = 128L * 1024 * 1024
    const val MAX_BACKUP_BYTES = 2048L * 1024 * 1024
    /** A whole library: pictures of pages and recordings add up, and a library over the limit could not be backed up at all. */
    const val MAX_LIBRARY_BYTES = 16L * 1024 * 1024 * 1024
}

/**
 * Size limits of portable archives, enforced while streaming; export keeps to what import accepts.
 * A notebook's pages are written and read one at a time, so only one page and the metadata are ever held as JSON.
 */
data class BackupLimits(
    /** JSON characters of one page. */
    val pageChars: Long = 128L * 1024 * 1024,
    /** JSON of `library.json` without annotations, of a manifest, and of a notebook's own fields (without its pages). */
    val metadataBytes: Long = BackupSizes.MAX_METADATA_BYTES,
    /** All uncompressed notebook JSON, metadata and attachments of one notebook's archive together. */
    val totalBytes: Long = BackupSizes.MAX_BACKUP_BYTES,
    /** The same of a whole library. */
    val libraryBytes: Long = BackupSizes.MAX_LIBRARY_BYTES,
    /** JSON characters of one reader annotation; the app's own limits allow about 13 million when every one is escaped. */
    val annotationChars: Long = 16L * 1024 * 1024,
    /** JSON characters of one reader book's own fields. */
    val bookChars: Long = 4L * 1024 * 1024,
)

/** What an archive may hold and where its files go. */
object ArchivePaths {
    /** Only the names an archive of ours holds, never an absolute path, a backslash or a `..` step (zip-slip). */
    fun isSafe(path: String): Boolean = path.isNotBlank() &&
        !path.startsWith('/') && !path.contains('\\') && path.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
        (path == "notebook.json" || path == "notebook.json.zst" || path == "manifest.json" || path == "library.json" || path == "library.json.zst" || path.startsWith("notebooks/") || path.startsWith("assets/"))

    /** Every file a page refers to, one per reference: with the note's attachments, what [visit] finds in its JSON. */
    fun pagePaths(page: NotebookPage): List<String> =
        (page.images.flatMap { listOf(it.path, it.video) } + page.texts.flatMap { it.fontFiles }).filter { it.isNotBlank() }

    /** Replaces every non-blank string under a key `"path"`, wherever it sits in [value], by what [map] returns. */
    fun visit(value: Any, map: (String) -> String) {
        when (value) {
            is JObject -> value.keys().forEach { key ->
                val child = value.get(key)
                if (key == "path" && child is String && child.isNotBlank()) value.put(key, map(child)) else visit(child, map)
            }
            is JArray -> (0 until value.length).forEach { visit(value.get(it), map) }
        }
    }
}

/**
 * Copies [source] to [sink] and fails through [tooLarge] as soon as more than [limit] bytes came, so hostile data
 * can't fill the disk. Returns the byte count; neither side is closed.
 */
fun copyBounded(source: Source, sink: Sink, limit: Long, tooLarge: () -> Nothing): Long {
    val buffer = Buffer()
    var total = 0L
    while (true) {
        val count = source.read(buffer, 8192)
        if (count < 0) break
        total += count
        if (total > limit) tooLarge()
        sink.write(buffer, buffer.size)
    }
    sink.flush()
    return total
}

/** A file or document the person picked, read through [open]. */
class PickedDocument(val name: String, val size: Long, val mimeType: String?, val open: () -> Source)

/**
 * The system's document picker and save dialog. Android uses the storage access framework, iOS `UIDocumentPicker`;
 * the code that imports and exports sees only this.
 */
interface DocumentPicker {
    /** Asks for one document of the given MIME [types]; null when the person cancelled. */
    suspend fun pick(types: List<String>): PickedDocument?
    /** Asks where to save [name]; the sink writes there, null when the person cancelled. */
    suspend fun create(name: String, mimeType: String): Sink?
}

/** One file in the location the person chose for automatic backups. */
class BackupLocationFile(val name: String, val size: Long, val modifiedAt: Long)

/**
 * The folder the person chose for automatic backups (a tree of the storage access framework on Android, a security
 * scoped bookmark on iOS).
 */
interface BackupLocation {
    /** False when the permission to the folder was lost: the person must choose it again. */
    fun isGranted(): Boolean
    fun list(): List<BackupLocationFile>
    fun open(name: String): Source
    /** A new file, replaced only when the sink is closed without failing. */
    fun create(name: String): Sink
    fun delete(name: String): Boolean
}
