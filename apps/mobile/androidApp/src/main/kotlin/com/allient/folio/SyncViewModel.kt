package com.allient.folio

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The sync settings, and what the last run came to. */
internal data class SyncState(val on: Boolean = false, val folderUri: String? = null, val folderName: BackupFolderName? = null, val lastSuccess: Long = 0,
                              /** One of [SyncProblems]' codes, or null. */ val problem: String? = null, val failed: Int = 0, val locked: Boolean = false)

internal class SyncStore(private val context: Context) {
    val preferences = context.applicationContext.getSharedPreferences("sync", Context.MODE_PRIVATE)
    val memoryFile get() = File(context.noBackupFilesDir, "sync/memory.json")

    fun read() = preferences.run {
        val uri = getString("folderUri", null)
        SyncState(getBoolean("on", false), uri, uri?.let { LocalBackupStore.folderName(Uri.parse(it), getString("folderLabel", null)) },
            getLong("lastSuccess", 0), getString("problem", null), getInt("failed", 0), BackupPassword(context, KEY).isSet)
    }
    /** Another folder starts anew: what was in step with the old one says nothing about it. */
    fun begin(uri: Uri, name: String?) {
        if (preferences.getString("folderUri", null) != uri.toString()) { memoryFile.delete(); preferences.edit().remove("lastSuccess").remove("purged").commit() }
        preferences.edit().putString("folderUri", uri.toString()).putString("folderLabel", name).putBoolean("on", true).remove("problem").remove("failed").commit()
    }
    fun stop() { preferences.edit().putBoolean("on", false).remove("problem").remove("failed").commit() }
    fun done(failed: Int) = preferences.edit().putLong("lastSuccess", System.currentTimeMillis()).putInt("failed", failed).apply { if (failed > 0) putString("problem", SyncProblems.SOME) else remove("problem") }.commit()
    fun problem(code: String) = preferences.edit().putString("problem", code).remove("failed").commit()

    val purged: Set<String> get() = preferences.getStringSet("purged", null).orEmpty()
    /** Notebooks and folders deleted for good: other devices move theirs to Trash. Only counted once a folder was chosen. */
    fun addPurged(ids: Collection<String>) { if (ids.isNotEmpty() && preferences.contains("folderUri")) preferences.edit().putStringSet("purged", purged + ids).apply() }

    companion object { const val KEY = "sync-password" }
}

internal object SyncProblems {
    const val SOME = "some"
    fun code(error: Throwable): String = when {
        error is SecurityException -> "access"
        error is SealedBackup.WrongPassword -> "password"
        error.findUserMessage()?.messageRes == R.string.error_sync_folder || error is java.io.IOException -> "folder"
        else -> "failed"
    }
    fun message(resources: android.content.res.Resources, state: SyncState): String? = when (state.problem) {
        null -> null
        SOME -> resources.getQuantityString(R.plurals.error_sync_some, state.failed, state.failed)
        "access" -> resources.getString(R.string.error_sync_access)
        "password" -> resources.getString(R.string.error_sync_password)
        "folder" -> resources.getString(R.string.error_sync_folder)
        else -> resources.getString(R.string.error_sync_failed)
    }
}

/** The file that makes a folder a sync folder, and tells other devices how it is locked. */
internal class SyncMarker(val salt: ByteArray? = null, val rounds: Int = 0, val check: ByteArray? = null) {
    val locked get() = salt != null
    fun json(): JSONObject = JSONObject().put("format", FolderSync.FORMAT).put("version", 1).apply {
        if (salt != null) put("lock", JSONObject().put("salt", text(salt)).put("rounds", rounds).put("check", text(checkNotNull(check))))
    }
    /** The key [password] gives, or null when it is not the folder's. */
    fun key(password: String): SealedBackup.Key? = SealedBackup.key(password, checkNotNull(salt), rounds).takeIf { java.security.MessageDigest.isEqual(it.check, check) }

    companion object {
        fun of(key: SealedBackup.Key?) = if (key == null) SyncMarker() else SyncMarker(key.salt, key.rounds, key.check)
        fun read(json: JSONObject): SyncMarker {
            check(json.optString("format") == FolderSync.FORMAT) { "Not a sync folder." }
            if (json.optInt("version") != 1) throw UserInputException(R.string.error_sync_newer, "The folder is of a newer version.")
            val lock = json.optJSONObject("lock") ?: return SyncMarker()
            return SyncMarker(bytes(lock.getString("salt")), lock.getInt("rounds").also { require(it in 1..10_000_000) }, bytes(lock.getString("check")))
        }
        private fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
        private fun bytes(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
    }
}

/** Sets the sync folder up and runs [FolderSync] while the library is on screen; it never works in the background. */
internal class SyncViewModel(application: Application) : AndroidViewModel(application) {
    /** A chosen folder waiting for an answer: a new one for a password or none, a [locked] one for its password. */
    data class Setup(val uri: Uri, val name: String?, val marker: SyncMarker?, val wrong: Boolean = false) { val locked get() = marker?.locked == true }

    private val context get() = getApplication<Application>()
    private val store = SyncStore(application)
    var state by mutableStateOf(store.read()); private set
    var running by mutableStateOf(false); private set
    /** The folder is being looked at, or its key made. */
    var preparing by mutableStateOf(false); private set
    var setup by mutableStateOf<Setup?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    /** Raised when a folder was just set up, so the first run starts at once. */
    var ready by mutableStateOf(0); private set
    private var again = false

    fun clearError() { error = null }

    private fun prepare(work: suspend () -> Unit) {
        if (preparing) return
        preparing = true; error = null
        viewModelScope.launch {
            try { work() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AppAnalytics.recordFailure(failure, "sync-setup"); error = failure.userMessage(AppLocales.resources(context), R.string.error_backup_folder_unusable) }
            finally { preparing = false; state = store.read() }
        }
    }

    fun choose(uri: Uri) = prepare {
        val found = withContext(Dispatchers.IO) {
            val name = takeFolder(context, uri, keep = store.read().let { it.on && it.folderUri == uri.toString() })
            val folder = SafSyncFolder(context, uri)
            val marker = folder.list()[SyncName.MARKER]?.let { id -> folder.open(id).use { SyncMarker.read(JSONObject(it.readBytes().toString(Charsets.UTF_8))) } }
            Setup(uri, name, marker)
        }
        // A folder already in use without a password has nothing to ask.
        if (found.marker != null && !found.locked) finish(found, null) else setup = found
    }

    /** [password]: null sets a new folder up without one. */
    fun answer(password: String?) {
        val asked = setup ?: return
        prepare {
            val key = withContext(Dispatchers.Default) { password?.let { if (asked.marker != null) asked.marker.key(it) else SealedBackup.key(it) } }
            if (asked.locked && key == null) setup = asked.copy(wrong = true) else { setup = null; finish(asked, key) }
        }
    }

    fun cancelSetup() { setup?.let { release(it.uri) }; setup = null }

    private suspend fun finish(setup: Setup, key: SealedBackup.Key?) {
        withContext(Dispatchers.IO) {
            if (setup.marker == null) {
                val file = File(context.cacheDir, "sync-${java.util.UUID.randomUUID()}").apply { writeText(SyncMarker.of(key).json().toString()) }
                try { SafSyncFolder(context, setup.uri).write(SyncName.MARKER, file) } finally { file.delete() }
            }
            val password = BackupPassword(context, SyncStore.KEY)
            if (key == null) password.clear() else password.store(key)
            val previous = store.read().folderUri
            store.begin(setup.uri, setup.name)
            if (previous != null && previous != setup.uri.toString()) release(Uri.parse(previous))
        }
        AppAnalytics.event("sync_on", "locked" to if (key == null) "no" else "yes")
        ready++
    }

    /** The files stay in the folder and the notes on every device. The key and the access to the folder go: both are asked for again. */
    fun turnOff() {
        val folder = store.read().folderUri
        store.stop(); BackupPassword(context, SyncStore.KEY).clear()
        folder?.let { release(Uri.parse(it)) }
        state = store.read()
    }

    /** Folders this app also uses for something else keep their permission. */
    private fun release(uri: Uri) {
        if (store.read().let { it.on && uri.toString() == it.folderUri } || uri.toString() == LocalBackupStore(context).read().folderUri) return
        runCatching { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    /** [receive] off sends only: used when Folio is being left. A call during a run makes one more run after it. */
    fun sync(library: SyncLibrary, receive: Boolean = true) {
        val settings = store.read()
        if (!settings.on || settings.folderUri == null || preparing) return
        if (running) { again = again || receive; return }
        running = true
        /** Off, or on with another folder, this run is over: what it knows says nothing about the new one. */
        fun stillOn() = store.read().let { it.on && it.folderUri == settings.folderUri }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val job = coroutineContext
                    val uri = Uri.parse(settings.folderUri)
                    val key = BackupPassword(context, SyncStore.KEY).key()
                    // Turned off just now, the key is gone: nothing may reach a locked folder without it.
                    if (!stillOn() || (settings.locked && key == null)) throw CancellationException("Sync was turned off")
                    LocalBackupWorker.checkFolderGrant(context, uri)
                    FolderSync(context, SafSyncFolder(context, uri), library, SyncMemory(store.memoryFile), key) {
                        job.ensureActive(); if (!stillOn()) throw CancellationException("Sync was turned off")
                    }.run(receive)
                }
                result.firstFailure?.let { AppAnalytics.recordFailure(it, "sync-item") }
                if (stillOn()) store.done(result.failed)
            } catch (cancelled: CancellationException) { if (stillOn()) throw cancelled }
            catch (unsaved: UserStateException) { if (unsaved.messageRes != R.string.error_sync_unsaved && stillOn()) store.problem(SyncProblems.code(unsaved)) }
            catch (failure: Exception) {
                // The access to the folder went while this ran: nothing is wrong.
                if (stillOn()) {
                    android.util.Log.w("Folio", "Sync failed", failure)
                    AppAnalytics.recordFailure(failure, "sync")
                    store.problem(SyncProblems.code(failure))
                }
            } catch (memory: OutOfMemoryError) { AppAnalytics.recordError(memory, "sync"); store.problem("failed") }
            finally { running = false; state = store.read() }
            if (again) { again = false; sync(library) }
        }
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
