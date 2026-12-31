package com.allient.folio

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.work.*
import androidx.work.ForegroundInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

internal data class LocalBackupState(
    val enabled: Boolean = false,
    val folderUri: String? = null,
    /** What the settings screen shows for the folder; null when no folder was chosen. */
    val folderName: BackupFolderName? = null,
    val generation: Long = 0,
    val lastSuccess: Long = 0,
    val lastFile: String? = null,
    val lastExport: Long = 0,
    val lastExportFile: String? = null,
    val signature: String? = null,
    /** The last backup failure in English, for logs. Versions before 2026-11 stored only this. */
    val error: String? = null,
    /** Which failure [error] is, as a stable code for [BackupProblems]; null for failures stored by older versions. */
    val errorCode: String? = null,
    /** For a "low-space" failure: the bytes a backup needs and the bytes that were free. */
    val errorNeeded: Long = 0,
    val errorFree: Long = 0,
    /** When the oldest change not yet in a backup was made; 0 when everything is backed up. */
    val firstUnbackedChange: Long = 0,
    /** How many backups pruning leaves: one of [BackupRetention.LIMITS]. */
    val keep: Int = BackupRetention.DEFAULT_KEPT,
) {
    val mostRecentBackup: Long get() = maxOf(lastSuccess, lastExport)
    val mostRecentFile: String? get() = if (lastExport >= lastSuccess) lastExportFile ?: lastFile else lastFile ?: lastExportFile
    val hasUnbackedChanges: Boolean get() = firstUnbackedChange > 0

    /** Home banner: changes have gone unbacked for three days. */
    fun needsReminder(now: Long): Boolean {
        if (!hasUnbackedChanges) return false
        val reference = if (mostRecentBackup > 0) mostRecentBackup else firstUnbackedChange
        return now - reference > REMINDER_AFTER_MS
    }

    companion object { const val REMINDER_AFTER_MS = 3L * 24 * 60 * 60 * 1000 }
}

internal class LocalBackupStore(context: Context, name: String = PREFERENCES) {
    val preferences: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    fun read() = LocalBackupState(
        enabled = preferences.getBoolean("enabled", false), folderUri = preferences.getString("folderUri", null),
        folderName = preferences.getString("folderUri", null)?.let { folderName(Uri.parse(it), preferences.getString("folderLabel", null)) },
        generation = preferences.getLong("generation", 0), lastSuccess = preferences.getLong("lastSuccess", 0),
        lastFile = preferences.getString("lastFile", null), lastExport = preferences.getLong("lastExport", 0),
        lastExportFile = preferences.getString("lastExportFile", null), signature = preferences.getString("signature", null), error = preferences.getString("error", null),
        errorCode = preferences.getString("errorCode", null),
        errorNeeded = preferences.getLong("errorNeeded", 0), errorFree = preferences.getLong("errorFree", 0),
        firstUnbackedChange = preferences.getLong("firstUnbackedChange", 0),
        // A folder chosen before the setting existed keeps everything it kept then, so updating deletes nothing.
        keep = preferences.getInt("keep", if (preferences.contains("folderUri")) BackupRetention.MAX_KEPT else BackupRetention.DEFAULT_KEPT),
    )
    fun setKeep(count: Int) { preferences.edit().putInt("keep", count).putBoolean("keepChosen", true).commit() }
    /**
     * [name] is the folder's own display name, if the provider gave one. [existing] is how many backups the folder
     * already holds, null when it could not be listed.
     */
    fun configure(uri: Uri, name: String?, enabled: Boolean, existing: Int? = 0) {
        val previous = read()
        // Unless the user picked a number, a folder with a history (after a reinstall, say) keeps all it can.
        val history = !preferences.getBoolean("keepChosen", false) && previous.folderUri != uri.toString() &&
            (existing == null || existing > BackupRetention.DEFAULT_KEPT)
        val keep = if (history) BackupRetention.MAX_KEPT else previous.keep
        preferences.edit().putString("folderUri", uri.toString()).apply { if (name.isNullOrBlank()) remove("folderLabel") else putString("folderLabel", name) }
            .putBoolean("enabled", enabled).putInt("keep", keep).putLong("generation", previous.generation + 1).remove("error").remove("errorCode").remove("errorNeeded").remove("errorFree")
            .apply { if (previous.folderUri != uri.toString()) remove("signature").remove("lastFile").remove("lastSuccess") }.commit()
    }
    fun disable() { preferences.edit().putBoolean("enabled", false).putLong("generation", read().generation + 1).commit() }
    fun isCurrent(state: LocalBackupState): Boolean = preferences.getBoolean("enabled", false) &&
        preferences.getLong("generation", 0) == state.generation && preferences.getString("folderUri", null) == state.folderUri
    /** Records that the library changed. Only the first change after a backup writes to disk. */
    fun markChanged(now: Long = System.currentTimeMillis()) {
        if (preferences.getLong("firstUnbackedChange", 0) == 0L) preferences.edit().putLong("firstUnbackedChange", now).apply()
    }
    /** Changes made after [snapshotAt] were not part of the snapshot and stay pending. */
    private fun SharedPreferences.Editor.clearPending(snapshotAt: Long): SharedPreferences.Editor = apply {
        if (preferences.getLong("firstUnbackedChange", 0) < snapshotAt) remove("firstUnbackedChange")
    }
    fun success(state: LocalBackupState, filename: String, signature: String, snapshotAt: Long) {
        if (isCurrent(state)) preferences.edit().putLong("lastSuccess", System.currentTimeMillis()).putString("lastFile", filename)
            .putString("signature", signature).remove("error").remove("errorCode").remove("errorNeeded").remove("errorFree").clearPending(snapshotAt).commit()
    }
    fun latestDeleted(remaining: BackupVersion?) {
        preferences.edit().remove("signature").apply {
            if (remaining == null) remove("lastFile").remove("lastSuccess")
            else putString("lastFile", remaining.name).putLong("lastSuccess", remaining.createdAt)
        }.commit()
        markChanged()
    }
    fun upToDate(state: LocalBackupState, snapshotAt: Long) { if (isCurrent(state)) preferences.edit().clearPending(snapshotAt).commit() }
    /** [message] is English, for logs; [code] is what the settings screen shows ([BackupProblems]). */
    fun error(state: LocalBackupState, message: String, code: String) {
        if (isCurrent(state)) preferences.edit().putString("error", message).putString("errorCode", code).commit()
    }
    fun lowSpace(state: LocalBackupState, message: String, needed: Long, free: Long) {
        if (isCurrent(state)) preferences.edit().putString("error", message).putString("errorCode", BackupProblems.LOW_SPACE)
            .putLong("errorNeeded", needed).putLong("errorFree", free).commit()
    }
    /** A manual full-library export also counts as a backup of the changes made before [snapshotAt]. */
    fun exported(filename: String, snapshotAt: Long = System.currentTimeMillis()) {
        preferences.edit().putLong("lastExport", System.currentTimeMillis()).putString("lastExportFile", filename).clearPending(snapshotAt).commit()
    }

    companion object {
        const val PREFERENCES = "backup"
        /**
         * The folder as the settings screen names it. Device storage folders are named by their path; for other
         * providers [stored] is the display name saved when the folder was chosen. Versions before 2026-11 saved English
         * placeholders ("Selected folder", "Internal storage", "SD card / …") there; they are read as no name.
         */
        fun folderName(uri: Uri, stored: String? = null): BackupFolderName {
            val id = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            if (id != null && uri.authority == "com.android.externalstorage.documents") {
                val volume = id.substringBefore(':')
                val path = id.substringAfter(':', "")
                return when {
                    volume != "primary" -> BackupFolderName.SdCard(path)
                    path.isBlank() -> BackupFolderName.InternalStorage
                    else -> BackupFolderName.Named(path)
                }
            }
            return stored?.takeIf { it.isNotBlank() && it !in LEGACY_PLACEHOLDERS && !it.startsWith("SD card / ") }
                ?.let { BackupFolderName.Named(it) } ?: BackupFolderName.Selected
        }
        private val LEGACY_PLACEHOLDERS = setOf("Selected folder", "No folder selected", "Internal storage")
        private const val DEVICE = "com.android.externalstorage.documents"
        /**
         * Where the folder picker opens: the folder in use, but only one on this device. Opened inside a folder of Google
         * Drive the picker can hide the menu that leads elsewhere, so no other folder could be chosen.
         */
        fun initialFolder(current: String?): Uri = current?.let { runCatching {
            val tree = Uri.parse(it).takeIf { uri -> uri.authority == DEVICE } ?: return@runCatching null
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        }.getOrNull() } ?: DocumentsContract.buildDocumentUri(DEVICE, "primary:Documents")
    }
}

/**
 * Deletes one backup the user chose. When it was the latest, the state falls back to the newest one left and the
 * notes count as not backed up, so the next run writes a new one instead of finding nothing changed.
 */
internal fun deleteBackup(folder: BackupFolder, store: LocalBackupStore, id: String) {
    val version = folder.list().firstOrNull { it.id == id } ?: return
    folder.delete(version)
    if (version.name == store.read().lastFile) store.latestDeleted(folder.list().filterNot { it.partial }.maxByOrNull { it.createdAt })
}

/** One backup file in the backup folder. Only files matching the app's own name pattern are ever listed. */
internal data class BackupVersion(val id: String, val name: String, val createdAt: Long, val size: Long, val partial: Boolean = false)

internal object BackupNames {
    private val pattern = Regex("""^(Folio|Knotes)-Backup-(\d{8}-\d{6})(?:-(\d{3}))?\.(?:folio|knotes)(\.partial)?$""")
    fun create(now: Long): String =
        "Folio-Backup-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.US).format(java.util.Date(now))}.${FolioFormat.EXTENSION}"
    fun isOwned(name: String) = pattern.matches(name)
    fun isPartial(name: String) = name.endsWith(".partial") && isOwned(name)
    /** The creation time in the name (local time, as written), or null for a name this app did not create. */
    fun timestamp(name: String): Long? {
        val match = pattern.matchEntire(name) ?: return null
        return runCatching {
            java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.US).apply { isLenient = false }
                .parse("${match.groupValues[2]}-${match.groupValues[3].ifBlank { "000" }}")?.time
        }.getOrNull()
    }
}

/**
 * Version retention. At the full limit: the 5 most recent backups, plus the newest backup of each of the last
 * 7 days, 4 weeks and 6 months (at most 22 files). At a smaller limit: the newest, then the latest of each earlier
 * day that has one, so a mistake backed up today does not push out every good copy. The newest is always kept.
 */
internal object BackupRetention {
    const val RECENT = 5
    const val DAYS = 7
    const val WEEKS = 4
    const val MONTHS = 6
    const val MAX_KEPT = RECENT + DAYS + WEEKS + MONTHS
    /** Each one is a whole library, which can take gigabytes. */
    const val DEFAULT_KEPT = 2
    val LIMITS = listOf(DEFAULT_KEPT, 3, 10, MAX_KEPT)

    fun keep(versions: List<BackupVersion>, now: Long, zone: TimeZone = TimeZone.getDefault(), protect: Set<String> = emptySet(), limit: Int = MAX_KEPT): Set<String> {
        val complete = versions.filterNot { it.partial }.sortedWith(compareByDescending<BackupVersion> { it.createdAt }.thenByDescending { it.name })
        val keep = linkedSetOf<String>()
        complete.take(RECENT).forEach { keep += it.id }
        fun calendar(time: Long) = Calendar.getInstance(zone, java.util.Locale.US).apply {
            firstDayOfWeek = Calendar.MONDAY; minimalDaysInFirstWeek = 4; timeInMillis = time
        }
        fun startOfDay(time: Long) = calendar(time).apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        fun dayKey(time: Long) = startOfDay(time).timeInMillis
        if (limit < MAX_KEPT) {
            // The latest of each day first; with too few days to fill the limit, the next most recent.
            val chosen = (complete.distinctBy { dayKey(it.createdAt) } + complete).map { it.id }.distinct().take(limit.coerceAtLeast(1))
            return chosen.toSet() + protect.filter { id -> complete.any { it.id == id } }
        }
        fun weekKey(time: Long) = startOfDay(time).apply {
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_MONTH, -1)
        }.timeInMillis
        fun monthKey(time: Long) = calendar(time).let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }
        fun bucketKeys(count: Int, field: Int, key: (Long) -> Long): Set<Long> = (0 until count).map { offset ->
            key(startOfDay(now).apply { add(field, -offset) }.timeInMillis)
        }.toSet()
        fun newestPerBucket(allowed: Set<Long>, key: (Long) -> Long) {
            val seen = mutableSetOf<Long>()
            complete.forEach { version -> val bucket = key(version.createdAt); if (bucket in allowed && seen.add(bucket)) keep += version.id }
        }
        newestPerBucket(bucketKeys(DAYS, Calendar.DAY_OF_MONTH, ::dayKey), ::dayKey)
        newestPerBucket(bucketKeys(WEEKS, Calendar.WEEK_OF_YEAR, ::weekKey), ::weekKey)
        newestPerBucket(bucketKeys(MONTHS, Calendar.MONTH) { monthKey(it).toLong() }) { monthKey(it).toLong() }
        complete.firstOrNull()?.let { keep += it.id }
        keep += protect.filter { id -> complete.any { it.id == id } }
        return keep
    }
}

/** Reads a library archive back and rejects it unless it is a complete, consistent ZIP. */
internal object BackupArchiveVerifier {
    private const val EOCD_MAX = 22 + 65535

    /** Returns the number of bytes read. Throws [IOException] when the archive is incomplete or inconsistent. */
    fun verify(input: InputStream, expectedNotebookCount: Int): Long {
        val tail = TailStream(input, EOCD_MAX)
        var entries = 0
        var manifest: JObject? = null
        var notebookEntries = 0
        var library = false
        try {
            val zip = ZipInputStream(tail.buffered())
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                val bytes = if (entry.name == "manifest.json") java.io.ByteArrayOutputStream() else null
                while (true) {
                    val count = zip.read(buffer); if (count < 0) break
                    if (bytes != null) { bytes.write(buffer, 0, count); if (bytes.size() > 64 * 1024) throw IOException("Backup manifest is too large.") }
                }
                when {
                    bytes != null -> { if (manifest != null) throw IOException("Backup has duplicate manifests."); manifest = notebookReader.metadata(bytes.toString("UTF-8")) }
                    entry.name == "library.json.zst" -> library = true
                    entry.name.startsWith("notebooks/") && entry.name.endsWith("/notebook.json.zst") -> notebookEntries++
                }
                zip.closeEntry()
            }
            tail.drain()
        } catch (error: IOException) { throw error }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { throw IOException("Backup archive could not be read back: ${error.message}", error) }
        val found = requireNotNullIo(manifest) { "Backup archive has no manifest." }
        if (found.optString("format") !in FolioFormat.archiveFormats || found.optString("archiveType") != "library") throw IOException("Backup archive has an unexpected manifest.")
        if (found.optInt("notebookCount", -1) != expectedNotebookCount || notebookEntries != expectedNotebookCount) throw IOException("Backup archive notebook count does not match the library.")
        if (!library) throw IOException("Backup archive has no library index.")
        val directoryEntries = tail.endOfCentralDirectoryEntries() ?: throw IOException("Backup archive is truncated.")
        if (directoryEntries != entries) throw IOException("Backup archive directory does not match its contents.")
        return tail.total
    }

    private inline fun <T : Any> requireNotNullIo(value: T?, message: () -> String): T = value ?: throw IOException(message())

    /** Counts bytes and keeps the last [capacity] bytes so the ZIP end record can be checked. */
    private class TailStream(source: InputStream, private val capacity: Int) : FilterInputStream(source) {
        private val ring = ByteArray(capacity)
        var total = 0L; private set
        private fun record(bytes: ByteArray, offset: Int, count: Int) {
            for (i in 0 until count) ring[((total + i) % capacity).toInt()] = bytes[offset + i]
            total += count
        }
        override fun read(): Int = super.read().also { if (it >= 0) { ring[(total % capacity).toInt()] = it.toByte(); total++ } }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) record(b, off, it) }
        override fun skip(n: Long): Long { val b = ByteArray(8192); var left = n; while (left > 0) { val r = read(b, 0, minOf(left, 8192).toInt()); if (r < 0) break; left -= r }; return n - left }
        override fun markSupported() = false
        fun drain() { val b = ByteArray(64 * 1024); while (read(b, 0, b.size) >= 0) Unit }
        fun endOfCentralDirectoryEntries(): Int? {
            val length = minOf(total, capacity.toLong()).toInt()
            val bytes = ByteArray(length) { ring[((total - length + it) % capacity).toInt()] }
            for (start in length - 22 downTo 0) {
                if (bytes[start] == 0x50.toByte() && bytes[start + 1] == 0x4b.toByte() && bytes[start + 2] == 0x05.toByte() && bytes[start + 3] == 0x06.toByte()) {
                    val comment = (bytes[start + 20].toInt() and 0xff) or ((bytes[start + 21].toInt() and 0xff) shl 8)
                    if (start + 22 + comment != length) continue
                    return (bytes[start + 10].toInt() and 0xff) or ((bytes[start + 11].toInt() and 0xff) shl 8)
                }
            }
            return null
        }
    }
}

/** The destination of local backups. Implementations only ever list or delete the app's own files. */
internal interface BackupFolder {
    fun list(): List<BackupVersion>
    /** Writes to a temporary name, verifies the copy, then renames it to [name]. */
    fun write(archive: File, name: String, expectedNotebookCount: Int, checkActive: () -> Unit): BackupVersion
    fun delete(version: BackupVersion)
    /** Free bytes on the destination volume, when the provider reports it. */
    fun freeBytes(): Long?
    fun open(version: BackupVersion): InputStream

    companion object {
        /** Verifies a written copy by size, SHA-256 and ZIP structure. */
        fun verifyCopy(archive: File, copy: InputStream, expectedNotebookCount: Int, checkActive: () -> Unit = {}) {
            val expected = MessageDigest.getInstance("SHA-256").let { digest ->
                CheckedInput(archive.inputStream(), checkActive).use { input -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
                digest.digest()
            }
            val digest = MessageDigest.getInstance("SHA-256")
            // A protected archive was opened and compared when it was sealed; its copy only has to be the same bytes.
            val sealed = archive.inputStream().use(SealedBackup::isSealed)
            val read = DigestInputStream(CheckedInput(copy, checkActive), digest).use { input ->
                if (!sealed) return@use BackupArchiveVerifier.verify(input, expectedNotebookCount)
                val buffer = ByteArray(64 * 1024); var total = 0L
                while (true) { val n = input.read(buffer); if (n < 0) break; total += n }
                total
            }
            if (read != archive.length() || !MessageDigest.isEqual(expected, digest.digest())) throw UserIoException(R.string.error_backup_verify, "The backup copy does not match the archive. The previous backups were kept.")
        }
    }
}

/** A backup folder chosen through the Storage Access Framework; no storage permission is needed. */
internal class SafBackupFolder(private val context: Context, private val tree: Uri) : BackupFolder {
    private val resolver get() = context.contentResolver
    private val parent get() = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override fun list(): List<BackupVersion> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_MIME_TYPE)
        return resolver.query(children, columns, null, null, null)?.use { cursor -> buildList {
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (!BackupNames.isOwned(name) || cursor.getString(4) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val modified = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                add(BackupVersion(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString(), name,
                    BackupNames.timestamp(name) ?: modified, if (cursor.isNull(2)) 0L else cursor.getLong(2), BackupNames.isPartial(name)))
            }
        } } ?: throw UserIoException(R.string.error_backup_folder_unreadable, "Could not read the backup folder.")
    }

    override fun write(archive: File, name: String, expectedNotebookCount: Int, checkActive: () -> Unit): BackupVersion {
        checkActive()
        val destination = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", "$name.partial")
            ?: throw UserIoException(R.string.error_backup_create_file, "Could not create a backup in the selected folder.")
        try {
            (resolver.openOutputStream(destination, "w") ?: throw UserIoException(R.string.error_backup_create_file, "Could not open the backup destination.")).use { out ->
                archive.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) { checkActive(); val count = input.read(buffer); if (count == -1) break; out.write(buffer, 0, count) }
                    out.flush()
                }
            }
            checkActive()
            (resolver.openInputStream(destination) ?: throw UserIoException(R.string.error_backup_verify, "Could not read the backup back.")).use { BackupFolder.verifyCopy(archive, it, expectedNotebookCount, checkActive) }
            checkActive()
            val complete = DocumentsContract.renameDocument(resolver, destination, name)
                ?: throw UserIoException(R.string.error_backup_documents_folder, "Could not finish the backup. Choose a folder in Documents on this device.")
            return BackupVersion(complete.toString(), name, BackupNames.timestamp(name) ?: System.currentTimeMillis(), archive.length())
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, destination) }
            throw error
        }
    }

    override fun delete(version: BackupVersion) {
        require(BackupNames.isOwned(version.name)) { "Refusing to delete a file Folio did not create." }
        DocumentsContract.deleteDocument(resolver, Uri.parse(version.id))
    }

    override fun freeBytes(): Long? = runCatching {
        val documentId = DocumentsContract.getTreeDocumentId(tree)
        resolver.query(DocumentsContract.buildRootsUri(tree.authority!!), arrayOf(DocumentsContract.Root.COLUMN_DOCUMENT_ID, DocumentsContract.Root.COLUMN_AVAILABLE_BYTES),
            null, null, null)?.use { cursor ->
            var best: Long? = null; var bestLength = -1
            while (cursor.moveToNext()) {
                val rootDoc = cursor.getString(0) ?: continue
                if (!cursor.isNull(1) && documentId.startsWith(rootDoc) && rootDoc.length > bestLength) { best = cursor.getLong(1); bestLength = rootDoc.length }
            }
            best
        }
    }.getOrNull()

    override fun open(version: BackupVersion): InputStream = resolver.openInputStream(Uri.parse(version.id)) ?: throw UserIoException(R.string.error_backup_open, "Could not open the backup.")
}

/** A plain directory destination; used by tests and anywhere a File path is available. */
internal class DirectoryBackupFolder(private val directory: File) : BackupFolder {
    override fun list(): List<BackupVersion> = (directory.listFiles() ?: emptyArray()).filter { it.isFile && BackupNames.isOwned(it.name) }.map {
        BackupVersion(it.absolutePath, it.name, BackupNames.timestamp(it.name) ?: it.lastModified(), it.length(), BackupNames.isPartial(it.name))
    }
    override fun write(archive: File, name: String, expectedNotebookCount: Int, checkActive: () -> Unit): BackupVersion {
        val temporary = File(directory, "$name.partial")
        try {
            checkActive()
            archive.inputStream().use { input -> temporary.outputStream().use { input.copyTo(it); it.fd.sync() } }
            temporary.inputStream().use { BackupFolder.verifyCopy(archive, it, expectedNotebookCount, checkActive) }
            checkActive()
            val target = File(directory, name)
            if (!temporary.renameTo(target)) throw UserIoException(R.string.error_backup_failed, "Could not finish the backup.")
            return BackupVersion(target.absolutePath, name, BackupNames.timestamp(name) ?: target.lastModified(), target.length())
        } catch (error: Throwable) { temporary.delete(); throw error }
    }
    override fun delete(version: BackupVersion) {
        require(BackupNames.isOwned(version.name) && File(version.id).parentFile?.canonicalPath == directory.canonicalPath) { "Refusing to delete a file Folio did not create." }
        File(version.id).delete()
    }
    override fun freeBytes(): Long = directory.usableSpace
    override fun open(version: BackupVersion): InputStream = File(version.id).inputStream()
}

/** The backup itself, independent of WorkManager so it can be tested directly. */
internal class LocalBackupRunner(
    private val context: Context,
    private val store: LocalBackupStore,
    private val folderFor: (LocalBackupState) -> BackupFolder,
    private val localFreeBytes: () -> Long = { context.cacheDir.usableSpace },
    private val now: () -> Long = System::currentTimeMillis,
    private val files: () -> NotebookFiles = { NotebookFiles(context) },
    private val onRowCopied: () -> Unit = {},
) {
    sealed interface Outcome {
        data object Disabled : Outcome
        data object Unchanged : Outcome
        data class LowSpace(val needed: Long, val free: Long) : Outcome
        data class Saved(val version: BackupVersion, val deleted: List<String>) : Outcome
    }

    fun run(force: Boolean, checkActive: () -> Unit = {}): Outcome {
        val settings = store.read()
        if (!settings.enabled || settings.folderUri == null) return Outcome.Disabled
        runCatching { ScratchFiles.removeLeftovers(context.cacheDir) }
        val startedAt = now()
        val folder = folderFor(settings)
        val storage = NotebookStorage(context)
        var archive: File? = null
        var copy: BackupSnapshot? = null
        var reader: ReaderSnapshot? = null
        var copyDirectory: File? = null
        try {
            // The backup reads a private copy of the database, which needs room of its own.
            val databaseBytes = listOf(storage.databaseFile, context.getDatabasePath(ReaderStore.DATABASE))
                .sumOf { it.length() + File(it.path + "-wal").length() }
            val localFree = localFreeBytes()
            if (localFree < databaseBytes + COPY_MARGIN_BYTES) return lowSpace(settings, databaseBytes + MIN_FREE_BYTES, localFree)
            val directory = ScratchFiles.claim(File(context.cacheDir, "backup-snapshot-${java.util.UUID.randomUUID()}")).also { copyDirectory = it }
            val opened = storage.openBackupSnapshot(directory, checkActive, onRowCopied).also { copy = it }
            val snapshot = opened.library
            val marks = ReaderStore(context).use { it.openSnapshot() }.also { reader = it }
            var readerChars = 0L
            val signature = LocalBackupWorker.signature(snapshot) { emit ->
                marks.writeJson { _, text -> checkActive(); readerChars += text.length; emit(text) }
            }
            if (!force && signature == settings.signature && settings.error == null) {
                store.upToDate(settings, startedAt)
                return Outcome.Unchanged
            }
            checkActive()
            // Asked for first: with a password that cannot be used, nothing is written, protected or not.
            val password = BackupPassword(context).key()
            val files = files()
            val estimate = files.estimateLibraryBackupBytes(snapshot.notebooks, checkActive) + readerChars
            val needed = maxOf(2 * estimate, MIN_FREE_BYTES)
            // [localFree] was measured before the copy was made, so the copy comes out of it.
            val free = minOf(localFree - databaseBytes, folder.freeBytes() ?: Long.MAX_VALUE)
            if (free < needed) return lowSpace(settings, needed, free)
            archive = files.exportLibraryBackup(snapshot.notebooks, snapshot.settings, checkActive, marks)
            if (password != null) archive = SealedBackup.sealFile(archive, password, checkActive)
            val name = BackupNames.create(now())
            val saved = folder.write(archive, name, snapshot.notebooks.size, checkActive)
            store.success(settings, name, signature, startedAt)
            return Outcome.Saved(saved, prune(folder, saved))
        } catch (error: OutOfMemoryError) {
            // Writing a very heavy library can still need more memory than the app has: report a failed backup, don't crash.
            AppAnalytics.recordError(error, "backup")
            throw UserIoException(R.string.error_backup_memory, "Not enough memory to write the backup.", cause = error)
        } finally {
            archive?.delete()
            runCatching { copy?.close() }
            runCatching { reader?.close() }
            copyDirectory?.let { it.deleteRecursively(); ScratchFiles.release(it) }
            storage.close()
        }
    }

    private fun lowSpace(settings: LocalBackupState, needed: Long, free: Long): Outcome {
        store.lowSpace(settings, "Not enough free space for a backup: about ${megabytes(needed)} is needed and ${megabytes(free)} is free.", needed, free)
        return Outcome.LowSpace(needed, free)
    }

    /** Runs only after [newest] was verified; never deletes it or any file the app did not name. */
    private fun prune(folder: BackupFolder, newest: BackupVersion): List<String> {
        val versions = runCatching { folder.list() }.getOrElse { return emptyList() }
        val time = now()
        val keep = BackupRetention.keep(versions, time, protect = setOf(newest.id), limit = store.read().keep) + newest.id
        val stale = versions.filter { it.partial && it.name != "${newest.name}.partial" && time - it.createdAt > STALE_PARTIAL_MS }
        val doomed = versions.filter { !it.partial && it.id !in keep && it.name != newest.name } + stale
        return doomed.mapNotNull { version -> runCatching { folder.delete(version); version.name }.getOrNull() }
    }

    companion object {
        const val MIN_FREE_BYTES = 200L * 1024 * 1024
        const val COPY_MARGIN_BYTES = 16L * 1024 * 1024
        const val STALE_PARTIAL_MS = 24L * 60 * 60 * 1000
        fun megabytes(bytes: Long): String = "${(bytes + 512 * 1024) / (1024 * 1024)} MB"
    }
}

/**
 * Change-triggered backups. All one-time requests share one unique name: an editing session
 * batches into at most one backup every 15 minutes (KEEP), while closing a note or leaving
 * the app replaces it with a backup two minutes later. A 6-hour periodic job is a safety net.
 */
internal object LocalBackupScheduler {
    const val CHANGE = "folio-local-backup-change"
    const val PERIODIC = "folio-local-backup-periodic"
    const val NOW = "folio-local-backup-now"
    private const val LEGACY_DAILY = "knotes-local-backup-daily"
    // Queued under the pre-com.allient.folio worker class name, which no longer exists.
    private const val LEGACY_PERIODIC = "knotes-local-backup-periodic"
    const val SESSION_DELAY_MINUTES = 15L
    const val CLOSE_DELAY_MINUTES = 2L
    private val lastSessionRequest = AtomicLong(0)
    private val observing = AtomicBoolean(false)

    private fun enabled(context: Context) = LocalBackupStore(context).read().let { it.enabled && it.folderUri != null }

    fun enable(context: Context) {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(LEGACY_DAILY); cancelUniqueWork(LEGACY_PERIODIC)
            enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<LocalBackupWorker>(6, TimeUnit.HOURS).setInitialDelay(6, TimeUnit.HOURS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
        }
    }

    /** Called when a library save is queued. Cheap: one preference write per backup, one enqueue per minute. */
    fun changed(context: Context) {
        runCatching {
            val app = context.applicationContext
            LocalBackupStore(app).markChanged()
            if (!enabled(app)) return
            val now = System.currentTimeMillis()
            val last = lastSessionRequest.get()
            if (now - last < 60_000 || !lastSessionRequest.compareAndSet(last, now)) return
            enqueue(app, ExistingWorkPolicy.KEEP, SESSION_DELAY_MINUTES)
        }
    }

    /** A note was closed or the app left the foreground: back up soon, if anything changed. */
    fun soon(context: Context) {
        runCatching {
            val app = context.applicationContext
            val state = LocalBackupStore(app).read()
            if (!state.enabled || state.folderUri == null || !state.hasUnbackedChanges) return
            enqueue(app, ExistingWorkPolicy.REPLACE, CLOSE_DELAY_MINUTES)
        }
    }

    private fun enqueue(context: Context, policy: ExistingWorkPolicy, delayMinutes: Long) {
        WorkManager.getInstance(context).enqueueUniqueWork(CHANGE, policy,
            OneTimeWorkRequestBuilder<LocalBackupWorker>().setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
    }

    fun now(context: Context, force: Boolean = true) {
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<LocalBackupWorker>().setInputData(workDataOf("force" to force))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())
    }

    fun disable(context: Context) {
        WorkManager.getInstance(context).apply { listOf(LEGACY_DAILY, LEGACY_PERIODIC, PERIODIC, CHANGE, NOW).forEach(::cancelUniqueWork) }
    }

    /** Leaving the app (all activities stopped) schedules a backup two minutes later. Registered once per process. */
    fun observeProcess(context: Context) {
        if (!observing.compareAndSet(false, true)) return
        val app = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = soon(app)
        })
    }
}

/** Durable, off-UI-thread backups. Disabling or replacing a folder cancels partial copies. */
class LocalBackupWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Asked for by the person ("Back up now"): with a notification it may take as long as a library of gigabytes needs.
        // Google Play allows that only for what the person starts, so automatic backups stay ordinary work.
        if (inputData.getBoolean("force", false)) {
            // Refused when a retry starts with Folio in the background: it then runs as ordinary work.
            try { setForeground(getForegroundInfo()) } catch (error: IllegalStateException) {
                if (error is CancellationException) throw error
                android.util.Log.w("Folio", "Backup without a notification", error)
            }
        }
        return backUp()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val resources = AppLocales.resources(applicationContext)
        if (Build.VERSION.SDK_INT >= 26) NotificationManagerCompat.from(applicationContext)
            .createNotificationChannel(NotificationChannel(CHANNEL, resources.getString(R.string.backup_channel), NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF2F7A68.toInt())
            .setContentTitle(resources.getString(R.string.backup_running))
            .setContentIntent(AppShortcut.pending(applicationContext, null))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(NOTIFICATION, notification)
    }

    private suspend fun backUp(): Result = backupMutex.withLock { withContext(Dispatchers.IO) {
        val store = LocalBackupStore(applicationContext)
        val settings = store.read()
        if (!settings.enabled || settings.folderUri == null) return@withContext Result.success()
        try {
            val uri = Uri.parse(settings.folderUri)
            checkFolderGrant(applicationContext, uri)
            val job = coroutineContext
            LocalBackupRunner(applicationContext, store, { SafBackupFolder(applicationContext, uri) }).run(inputData.getBoolean("force", false)) {
                job.ensureActive()
                if (!store.isCurrent(settings)) throw CancellationException("Local backup settings changed")
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            // Settings changed mid-copy: the new settings schedule their own backup, so this run just ends.
            if (isActive) return@withContext Result.success()
            // Android's time was up. Said in Backup settings, where "Back up now" has no such limit.
            if (Build.VERSION.SDK_INT >= 31 && stopReason == WorkInfo.STOP_REASON_TIMEOUT) store.error(settings, "Android stopped the backup because it took too long.", BackupProblems.TOO_LONG)
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("Folio", "Smart backup failed", error)
            AppAnalytics.recordFailure(error, "smart-backup")
            store.error(settings, error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName, BackupProblems.code(error))
            // A database busy with saves is worth another try, like a failed read or write.
            if ((error is IOException || error is android.database.sqlite.SQLiteDatabaseLockedException) && runAttemptCount < 2) Result.retry() else Result.failure()
        }
    } }

    companion object {
        private val backupMutex = Mutex()
        private const val CHANNEL = "backup"
        private const val NOTIFICATION = 42
        /** [reader] hands over the reader's JSON in pieces. */
        internal fun signature(snapshot: ImportedLibrary, reader: ((String) -> Unit) -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            snapshot.notebooks.sortedBy { it.id }.forEach { NotebookStorage.digestNotebook(digest, it) }
            digest.update(ArchiveJson.signatureHead(snapshot.settings).toByteArray(Charsets.UTF_8))
            reader { digest.update(it.toByteArray(Charsets.UTF_8)) }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        internal fun checkFolderGrant(context: Context, uri: Uri) {
            if (!context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission })
                throw SecurityException("Folder access is no longer available. Choose the backup folder again.") // BackupProblems shows error_backup_folder_access
        }
    }
}

internal class LocalBackupViewModel(application: Application) : AndroidViewModel(application) {
    private val store = LocalBackupStore(application)
    private val main = Handler(Looper.getMainLooper())
    var state by mutableStateOf(store.read())
        private set
    var running by mutableStateOf(false)
        private set
    var choosingFolder by mutableStateOf(false)
        private set
    var folderError by mutableStateOf<String?>(null)
        private set
    fun clearFolderError() { folderError = null }
    /** Kept versions in the backup folder, newest first. */
    var versions by mutableStateOf<List<BackupVersion>>(emptyList())
        private set
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        main.post { state = store.read(); if (key == "lastSuccess" || key == "folderUri") refreshVersions() }
    }
    init {
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        val work = WorkManager.getInstance(application)
        viewModelScope.launch {
            combine(work.getWorkInfosForUniqueWorkFlow(LocalBackupScheduler.NOW), work.getWorkInfosForUniqueWorkFlow(LocalBackupScheduler.CHANGE),
                work.getWorkInfosForUniqueWorkFlow(LocalBackupScheduler.PERIODIC)) { now, change, periodic ->
                now.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } ||
                    (change + periodic).any { it.state == WorkInfo.State.RUNNING }
            }.collect { running = it }
        }
        if (state.enabled && state.folderUri != null) {
            LocalBackupScheduler.enable(application)
            if (state.lastSuccess == 0L) LocalBackupScheduler.now(application, false)
        }
        refreshVersions()
    }
    fun refreshVersions() {
        val settings = store.read()
        val folder = settings.folderUri ?: run { versions = emptyList(); return }
        viewModelScope.launch {
            versions = withContext(Dispatchers.IO) {
                runCatching { SafBackupFolder(getApplication(), Uri.parse(folder)).list().filterNot { it.partial }.sortedByDescending { it.createdAt } }.getOrDefault(emptyList())
            }
        }
    }
    fun disable() {
        store.disable(); state = store.read()
        LocalBackupScheduler.disable(getApplication())
    }
    fun chooseFolder(uri: Uri, enable: Boolean) {
        choosingFolder = true; folderError = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    val previous = store.read()
                    val name = takeFolder(context, uri, keep = previous.folderUri == uri.toString() || FolderSyncStore.uses(context, uri))
                    val existing = runCatching { SafBackupFolder(context, uri).list().count { !it.partial } }.getOrNull()
                    store.configure(uri, name, enable, existing)
                    LocalBackupScheduler.disable(context)
                    if (previous.folderUri != null && previous.folderUri != uri.toString() && !FolderSyncStore.uses(context, Uri.parse(previous.folderUri))) runCatching {
                        context.contentResolver.releasePersistableUriPermission(Uri.parse(previous.folderUri), flags)
                    }
                    if (enable) { LocalBackupScheduler.enable(context); LocalBackupScheduler.now(context) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { folderError = error.userMessage(AppLocales.resources(getApplication()), R.string.error_backup_folder_unusable) }
            finally { state = store.read(); choosingFolder = false; refreshVersions() }
        }
    }
    fun deleteVersion(id: String) {
        val folder = store.read().folderUri ?: return
        folderError = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { deleteBackup(SafBackupFolder(getApplication(), Uri.parse(folder)), store, id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                AppAnalytics.recordFailure(error, "backup-delete")
                folderError = error.userMessage(AppLocales.resources(getApplication()), R.string.error_backup_folder_unusable)
            }
            finally { state = store.read(); refreshVersions() }
        }
    }
    /** Whether backups are protected with a password. */
    var protected by mutableStateOf(BackupPassword(application).isSet)
        private set
    var protecting by mutableStateOf(false)
        private set
    /** Sets the password of the backups made from now on, or takes it off with null, and makes one at once. */
    fun setPassword(password: String?) {
        if (protecting) return
        protecting = true; folderError = null
        viewModelScope.launch {
            val store = BackupPassword(getApplication())
            try { withContext(Dispatchers.IO) { if (password == null) store.clear() else store.set(password) }; backUpNow() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "backup-password"); folderError = error.userMessage(AppLocales.resources(getApplication()), R.string.error_backup_password_set) }
            finally { protected = store.isSet; protecting = false }
        }
    }
    /** Takes effect at the next backup, which is when older files are deleted. */
    fun keepBackups(count: Int) { store.setKeep(count); state = store.read() }
    fun backUpNow() { if (state.enabled && state.folderUri != null) LocalBackupScheduler.now(getApplication()) }
    fun recordExport(filename: String) { store.exported(filename); state = store.read() }
    override fun onCleared() { store.preferences.unregisterOnSharedPreferenceChangeListener(listener); super.onCleared() }
}

/** The backup folder as the settings screen names it ([label]); kept apart from display text so it follows the app language. */
internal sealed interface BackupFolderName {
    /** A path on the device or the folder's own name: shown as is. */
    data class Named(val name: String) : BackupFolderName
    data object InternalStorage : BackupFolderName
    data class SdCard(val path: String) : BackupFolderName
    /** A folder whose provider gave no name. */
    data object Selected : BackupFolderName

    fun label(resources: android.content.res.Resources): String = when (this) {
        is Named -> name
        InternalStorage -> resources.getString(R.string.backup_label_internal_storage)
        is SdCard -> resources.getString(R.string.backup_label_sd_card, path)
        Selected -> resources.getString(R.string.backup_label_selected_folder)
    }
}

/**
 * Smart backup failures are stored (by the worker) as stable codes, not text, so the settings screen shows them in the
 * current app language. Unknown codes and failures stored by older versions show the generic message.
 */
internal object BackupProblems {
    private const val FAILED = "failed"
    const val LOW_SPACE = "low-space"
    const val TOO_LONG = "too-long"
    private val messages = linkedMapOf(
        FAILED to R.string.error_backup_failed,
        "folder-access" to R.string.error_backup_folder_access,
        "verify" to R.string.error_backup_verify,
        "folder-unreadable" to R.string.error_backup_folder_unreadable,
        "create-file" to R.string.error_backup_create_file,
        "documents-folder" to R.string.error_backup_documents_folder,
        "too-large" to R.string.error_backup_too_large,
        TOO_LONG to R.string.error_backup_too_long,
        "data-too-large" to R.string.error_backup_data_too_large,
        "too-many-files" to R.string.error_backup_too_many_files,
        "password-lost" to R.string.error_backup_password_lost,
        "attachment-missing" to R.string.error_attachment_missing,
        "attachment-too-large" to R.string.error_backup_attachment_too_large,
    )

    fun code(error: Throwable): String {
        if (error is SecurityException) return "folder-access"
        val res = error.findUserMessage()?.messageRes ?: return FAILED
        if (res == R.string.error_backup_attachment_too_large_named) return "attachment-too-large"
        return messages.entries.firstOrNull { it.value == res }?.key ?: FAILED
    }

    /** The message for [state]'s last failure, or null when the last backup worked. */
    fun message(resources: android.content.res.Resources, state: LocalBackupState): String? {
        if (state.error == null && state.errorCode == null) return null
        if (state.errorCode == LOW_SPACE) return resources.getString(R.string.error_backup_low_space,
            formatBackupSize(resources, state.errorNeeded), formatBackupSize(resources, state.errorFree))
        return resources.getString(messages[state.errorCode] ?: R.string.error_backup_failed)
    }
}

/**
 * Takes the lasting permission for a folder the user picked and checks that Folio can write there; returns its own name. A
 * folder that is refused gives the permission back (apps have a limited number), unless it was in use before ([keep]).
 */
internal fun takeFolder(context: Context, uri: Uri, keep: Boolean): String? {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    context.contentResolver.takePersistableUriPermission(uri, flags)
    try {
        val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        var name: String? = null
        context.contentResolver.query(parent, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
            requireUser(cursor.moveToFirst() && cursor.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR, R.string.error_backup_folder_not_local) { "Choose a folder on this device." }
            requireUser(cursor.getInt(2) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0, R.string.error_backup_folder_read_only) { "Folio cannot write to this folder. Choose another folder." }
            name = cursor.getString(0)
        } ?: throw UserStateException(R.string.error_backup_folder_open, "Could not open this folder. Choose another folder.")
        return name
    } catch (error: Exception) {
        if (!keep) runCatching { context.contentResolver.releasePersistableUriPermission(uri, flags) }
        throw error
    }
}
