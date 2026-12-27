package com.allient.folio

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.allient.folio.home.FolderSyncUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** The choices of Preferences → Sync folder. */
internal class FolderSyncStore(context: Context) {
    val preferences = context.getSharedPreferences("folder-sync", Context.MODE_PRIVATE)!!
    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) { preferences.edit().putBoolean("enabled", value).commit() }
    val folder: Uri? get() = preferences.getString("folderUri", null)?.let(Uri::parse)
    val folderName: String? get() = preferences.getString("folderName", null)
    var lastSync: Long
        get() = preferences.getLong("lastSync", 0)
        set(value) { preferences.edit().putLong("lastSync", value).apply() }
    fun configure(uri: Uri, name: String?, changed: Boolean) {
        preferences.edit().putString("folderUri", uri.toString()).putString("folderName", name).putBoolean("enabled", true).apply { if (changed) remove("lastSync") }.commit()
    }

    companion object {
        /** Whether the permission for [uri] is this feature's too: backups may use the same folder. */
        fun uses(context: Context, uri: Uri) = FolderSyncStore(context).folder == uri
    }
}

/** Runs [FolderSync] while the library is on screen: after the start, on coming back, some seconds after a change, and when asked. */
internal class FolderSyncModel(application: Application) : AndroidViewModel(application) {
    private val store = FolderSyncStore(application)
    private val memory = SyncDatabase(application)
    private val files = NotebookFiles(application)
    private val digests = SyncDigests()
    private val main = Handler(Looper.getMainLooper())

    var enabled by mutableStateOf(store.enabled); private set
    var running by mutableStateOf(false); private set
    var choosing by mutableStateOf(false); private set
    private var lastSync by mutableStateOf(store.lastSync)
    private var folder by mutableStateOf(store.folder)
    private var report by mutableStateOf<SyncReport?>(null)
    private var error by mutableStateOf<Int?>(null)

    private var repository: NotebookViewModel? = null
    private var openNote: () -> String? = { null }
    private var started = false
    private var settling: Job? = null
    private var firstChange = 0L
    private var later: Job? = null
    private var pass: Job? = null
    private var again: Boolean? = null

    fun attach(repository: NotebookViewModel, openNote: () -> String?) { this.repository = repository; this.openNote = openNote }

    private fun host(repository: NotebookViewModel) = SyncHost(
        notes = repository::storedForSync,
        change = repository::changeForSync,
        free = { id -> started && openNote() != id && repository.recordingNotebookId != id },
        post = { main.post(it) },
    )

    fun started() { started = true; sync() }
    /** Another app is in front: what was written here still goes out; what came in waits. */
    fun stopped() { started = false; if (settling?.isActive == true) sync() }

    /** The library changed: goes out once nothing more changes for a while, or after a few minutes of steady writing. */
    fun changed() {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (settling?.isActive != true) firstChange = now
        settling?.cancel()
        settling = viewModelScope.launch { delay(minOf(SETTLE, (firstChange + LONGEST_WAIT - now).coerceAtLeast(0))); settling = null; sync() }
    }

    /** [asked]: the person pressed Sync now, so files found damaged are tried again and missing ones written at once. */
    fun sync(asked: Boolean = false) {
        val repository = repository ?: return
        val uri = store.folder
        if (!enabled || uri == null || repository.loading) return
        if (pass?.isActive == true) { again = asked || again == true; return }
        settling?.cancel(); settling = null
        later?.cancel(); later = null
        running = true
        pass = viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { oneAtATime.withLock {
                    val job = coroutineContext
                    run(host(repository), SafSyncDirectory(getApplication(), uri), asked) { job.ensureActive() }
                } }
                report = result; error = null
                lastSync = System.currentTimeMillis().also { store.lastSync = it }
                if (result.again) later = viewModelScope.launch { delay(FolderSync.MISSING_WAIT + 1000); later = null; sync() }
            } catch (stopped: CancellationException) { throw stopped }
            catch (_: SyncNotebooks.NotReady) { if (repository.loadError == null) later = viewModelScope.launch { delay(NOT_STORED_WAIT); later = null; sync() } }
            catch (failure: Throwable) {
                if (failure is Error && failure !is OutOfMemoryError) throw failure
                if (failure !is IOException && failure !is SecurityException) AppAnalytics.recordFailure(failure, "folder-sync")
                error = when (failure) { is OutOfMemoryError -> R.string.sync_error_memory; is SecurityException -> R.string.sync_error_access; else -> R.string.sync_error_folder }
            } finally {
                // A pass that was stopped may end after another began.
                if (pass == null || pass === coroutineContext[Job]) { running = false; pass = null }
                again?.let { asked -> again = null; main.post { sync(asked) } }
            }
        }
    }

    /** One pass; tests call it with a plain folder. */
    fun run(host: SyncHost, directory: SyncDirectory, asked: Boolean, checkActive: () -> Unit): SyncReport =
        run(getApplication(), host, directory, memory, files, digests, asked, checkActive)

    fun enable(on: Boolean, choose: () -> Unit) {
        val uri = store.folder
        if (!on) { store.enabled = false; enabled = false; again = null; settling?.cancel(); later?.cancel(); pass?.cancel(); return }
        if (uri == null || getApplication<Application>().contentResolver.persistedUriPermissions.none { it.uri == uri && it.isWritePermission && it.isReadPermission }) return choose()
        store.enabled = true; enabled = true
        sync()
    }

    fun chooseFolder(uri: Uri) {
        choosing = true; error = null
        pass?.cancel()
        viewModelScope.launch {
            try {
                val problem = withContext(Dispatchers.IO) { oneAtATime.withLock { take(uri) } }
                error = problem
                if (problem == null) { enabled = true; report = null; folder = store.folder; lastSync = store.lastSync }
            } catch (stopped: CancellationException) { throw stopped }
            catch (failure: Exception) { AppAnalytics.recordFailure(failure, "folder-sync-choose"); error = R.string.error_backup_folder_unusable }
            finally { choosing = false }
            if (error == null) sync(asked = true)
        }
    }

    /** Keeps the permission for [uri] and starts afresh with it. Returns what is wrong with the folder. */
    private fun take(uri: Uri): Int? {
        val resolver = getApplication<Application>().contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val previous = store.folder
        fun release(old: Uri) { if (LocalBackupStore(getApplication()).read().folderUri != old.toString()) runCatching { resolver.releasePersistableUriPermission(old, flags) } }
        resolver.takePersistableUriPermission(uri, flags)
        var name: String? = null
        val problem = try {
            resolver.query(DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
                when {
                    !cursor.moveToFirst() || cursor.getString(1) != DocumentsContract.Document.MIME_TYPE_DIR -> R.string.error_backup_folder_not_local
                    cursor.getInt(2) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE == 0 -> R.string.error_backup_folder_read_only
                    else -> { name = cursor.getString(0); null }
                }
            } ?: if (name == null) R.string.error_backup_folder_open else null
        } catch (_: Exception) { R.string.error_backup_folder_open }
        if (problem != null) { if (previous != uri) release(uri); return problem }
        if (previous != uri) memory.forgetFolder()
        store.configure(uri, name, changed = previous != uri)
        if (previous != null && previous != uri) release(previous)
        return null
    }

    /** What the settings screen shows. */
    fun ui(resources: android.content.res.Resources, date: (Long) -> String): FolderSyncUi {
        val shown = report
        val names = shown?.problems.orEmpty()
        return FolderSyncUi(enabled = enabled, folder = folder?.let { LocalBackupStore.folderName(it, store.folderName).label(resources) },
            lastSync = lastSync.takeIf { it > 0 }?.let(date), running = running, choosing = choosing, waiting = shown?.waiting ?: 0,
            error = error?.let(resources::getString), problems = names.map { (name, problem) -> name to resources.getString(text(problem)) })
    }

    private fun text(problem: SyncProblem) = when (problem) {
        SyncProblem.Damaged -> R.string.sync_problem_damaged; SyncProblem.Newer -> R.string.sync_problem_newer; SyncProblem.Unreadable -> R.string.sync_problem_unreadable
        SyncProblem.Memory -> R.string.sync_problem_memory; SyncProblem.Space -> R.string.sync_problem_space; SyncProblem.Media -> R.string.sync_problem_media
        SyncProblem.TooLarge -> R.string.sync_problem_too_large
    }

    override fun onCleared() {
        // A pass that is stopping may still use the database.
        Thread { kotlinx.coroutines.runBlocking { oneAtATime.withLock { memory.close() } } }.start()
        super.onCleared()
    }

    companion object {
        const val SETTLE = 20_000L
        /** After a pass that found something the library could not save yet. */
        const val NOT_STORED_WAIT = 30_000L
        const val LONGEST_WAIT = 3 * 60_000L
        /** One pass in the whole process, whoever asked. */
        private val oneAtATime = Mutex()

        fun run(context: Context, host: SyncHost, directory: SyncDirectory, memory: SyncDatabase, files: NotebookFiles, digests: SyncDigests, asked: Boolean, checkActive: () -> Unit): SyncReport {
            val resources = AppLocales.resources(context)
            val library = SyncNotebooks(host, memory, files, digests, { resources.getString(R.string.sync_copy_title, it) }, checkActive)
            val archives = SyncArchives(context, directory, memory, files, library::note, library::place, library::mediaHash, asked, checkActive)
            library.archives = archives
            return FolderSync(library, archives, memory, checkActive = checkActive).run(force = asked)
        }
    }
}

/** Tells [model] when to look: the screen comes and goes, the library changes, a note closes. */
@Composable
internal fun FolderSyncEffects(model: FolderSyncModel, repository: NotebookViewModel, openNote: () -> String?) {
    val open by rememberUpdatedState(openNote)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(model, repository, owner) {
        model.attach(repository) { open() }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_START) model.started() else if (event == Lifecycle.Event.ON_STOP) model.stopped() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(repository.loading) { if (!repository.loading) model.sync() }
    LaunchedEffect(repository.notebooks, repository.library) { model.changed() }
    val current = openNote()
    LaunchedEffect(current) { if (current == null) { delay(1500); model.sync() } }
}
