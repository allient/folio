package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.home.LibrarySettings
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** Where [LibraryCore] runs its work: the main thread for state, one worker for the disk. */
interface LibraryScheduler {
    /** Runs [action] now when already on the main thread, else posts it. */
    fun onMain(action: () -> Unit)
    fun postMain(action: () -> Unit)
    fun postMainDelayed(millis: Long, action: () -> Unit)
    /** Queues [action] on the single worker, in order. */
    fun worker(action: () -> Unit)
    /** Runs [action] on the main thread after every action queued on the worker so far (also when the worker is gone). */
    fun afterWorker(action: () -> Unit)
}

/** The writes of other models, retried before this one reads: whether any saved, and why one failed. */
class FlushResult(val saved: Boolean, val failure: Throwable?)

/** Storage, the unsaved changes and the first-run flag, as [LibraryCore] sees them. */
interface LibraryBackend {
    fun databaseExists(): Boolean
    /** Whether the library was set up before: an empty library then stays empty. */
    var onboarded: Boolean
    fun flushOthers(): FlushResult
    fun read(): LoadedLibrary?
    val loadError: String?
    /** Takes [loaded] as what the model shows; false when there is something unsaved. */
    fun adopt(loaded: LoadedLibrary): Boolean
    fun submit(notebooks: List<Notebook>, library: LibrarySettings)
    /** Saves what is unsaved. Returns why it could not. */
    fun flush(): Throwable?
    val hasUnsaved: Boolean
    /** The stored library differs from what the model shows. */
    val stale: Boolean
    /** Every library change goes through here, so backups learn about it in one place. */
    fun libraryChanged()
}

/** The texts [LibraryCore] shows, translated by the platform. */
interface LibraryMessages {
    val loading: String
    val notLoaded: String
    /** Why a save failed, or null when it did not. Edits whose save failed stay in memory and the next save tries again. */
    fun save(failure: Throwable?): String?
    fun firstSave(failure: Throwable): String
    fun firstNotebook(): Notebook
}

/**
 * The library a screen shows and its saving: the list, the folders, loading and save state, and the rules that keep an
 * unsaved change from being read over (reload waits for pending writes, a read that overlaps a change is read again).
 * It is the part of the notebook view model with no Android in it; each platform's view model owns one and adds what
 * only it can do (imports, recording).
 */
@OptIn(ExperimentalAtomicApi::class)
class LibraryCore(
    private val backend: LibraryBackend,
    private val scheduler: LibraryScheduler,
    private val messages: LibraryMessages,
    /** Sees every list before it is shown and saved (the view model notes the ink written while recording). */
    private val beforeSave: (List<Notebook>) -> Unit = {},
    /** Called on the main thread once the first load is done. */
    private val onLoaded: () -> Unit = {},
    /** Sees the folders and notebooks each time they were read from storage, once they show. */
    private val onRead: () -> Unit = {},
) {
    var notebooks: List<Notebook> by mutableStateOf(emptyList())
    var loading: Boolean by mutableStateOf(true)
    var loadError: String? by mutableStateOf(null)
    var saveError: String? by mutableStateOf(null)
    var isSaving: Boolean by mutableStateOf(false)
    /** True once the first notebook was created because the library was new. */
    var firstLaunch: Boolean by mutableStateOf(false)
    var library by mutableStateOf(LibrarySettings())

    /** True once this model has saved any notebook change (the reader reports it to the library). */
    var changedNotes = false
        private set

    /** A read is underway: what shows may be about to change (syncing waits for it). */
    var reloading = false
        private set

    /** Counts changes, so a read that overlaps one is not shown over it. */
    private var revision = 0L
    @Volatile var cleared = false
        private set
    private val saveQueued = AtomicBoolean(false)

    /** Reads the library on the worker; call once. */
    fun start() = scheduler.worker {
        var initial = emptyList<Notebook>()
        var initialLoadError: String? = null
        var initialSaveError: String? = null
        var created = false
        var loadedLibrary = LibrarySettings()
        try {
            // An existing database may deliberately contain no notebooks after deletion.
            val initialized = backend.onboarded || backend.databaseExists()
            // What another model could not save goes to disk before this one reads it.
            initialSaveError = messages.save(backend.flushOthers().failure)
            val loaded = backend.read()
            if (loaded == null) initialLoadError = backend.loadError else {
                backend.adopt(loaded)
                initial = loaded.notebooks
                loadedLibrary = loaded.library
                if (initial.isEmpty() && !initialized) {
                    initial = listOf(messages.firstNotebook())
                    created = true
                    backend.submit(initial, loadedLibrary)
                    backend.flush()?.let { initialSaveError = messages.firstSave(it) }
                }
            }
            if (initialLoadError == null && initialSaveError == null) backend.onboarded = true
        } catch (error: Exception) {
            // A technical detail shown under the translated explanation.
            initialLoadError = error.message ?: error::class.simpleName
        }
        postMain {
            notebooks = initial
            library = loadedLibrary
            loadError = initialLoadError
            saveError = initialSaveError
            firstLaunch = created
            loading = false
            onRead()
            onLoaded()
        }
    }

    fun markOpened(id: String, pageId: String? = null) {
        val now = nowMillis()
        saveNotes(notebooks.map { note ->
            if (note.id != id || note.deletedAt > 0) note
            else note.copy(openedAt = now, lastViewedPageId = pageId?.takeIf { target -> note.pages.any { it.id == target } || note.pins.any { it.id == target } } ?: note.lastViewedPageId)
        })
    }

    fun saveNotes(updated: List<Notebook>) {
        onMain {
            if (cleared) return@onMain
            if (loading) {
                saveError = messages.loading
                return@onMain
            }
            if (loadError != null) {
                saveError = messages.notLoaded
                return@onMain
            }
            beforeSave(updated)
            // Models and nested lists are immutable snapshots from the editor.
            notebooks = updated.toList()
            changedNotes = true
            revision += 1
            backend.submit(notebooks, library)
            isSaving = true
            if (saveQueued.compareAndSet(expectedValue = false, newValue = true)) scheduler.worker(::saveUnsaved)
            backend.libraryChanged()
        }
    }

    /** Runs [action] on the main thread after every write queued so far has reached the database. */
    fun afterPendingWrites(action: () -> Unit) = scheduler.afterWorker(action)

    /**
     * Reload changes written by the reader's separate activity-scoped notebook editor. With [showLoading] off the
     * current list stays on screen while the library is read again. While this model has changes that cannot be saved,
     * nothing is read: the list in memory is the only complete copy of them.
     */
    fun reload(showLoading: Boolean = true) {
        onMain {
            if (isSaving) {
                scheduler.postMainDelayed(100) { reload(showLoading) }
                return@onMain
            }
            if (showLoading) loading = true
            reloading = true
            val started = revision
            scheduler.worker {
                val failure = backend.flush()
                val others = backend.flushOthers()
                if (backend.hasUnsaved) {
                    postMain {
                        // A change made meanwhile is only waiting for its own save: read once that is done.
                        if (failure == null) reload(showLoading) else {
                            loading = false; reloading = false
                            saveError = messages.save(failure)
                        }
                    }
                    return@worker
                }
                val loaded = backend.read()
                val readError = backend.loadError
                postMain {
                    // Changed while reading: what was read may not have that change, so read again.
                    if (revision != started || (loaded != null && !backend.adopt(loaded))) {
                        reload(showLoading)
                        return@postMain
                    }
                    notebooks = loaded?.notebooks.orEmpty()
                    loadError = if (loaded == null) readError else null
                    if (loaded != null) {
                        library = loaded.library
                        saveError = messages.save(others.failure)
                    }
                    loading = false; reloading = false
                    if (loaded != null) onRead()
                }
            }
        }
    }

    fun updateLibrary(settings: LibrarySettings) {
        onMain {
            if (loading || loadError != null) return@onMain
            library = settings
            saveNotes(notebooks)
        }
    }

    /** Notebook and folder changes that belong together, such as purging Trash, share one write. */
    fun saveAll(updated: List<Notebook>, settings: LibrarySettings) {
        onMain {
            if (loading || loadError != null) return@onMain
            library = settings
            saveNotes(updated)
        }
    }

    fun clearSaveError() = onMain { saveError = null }

    /** Runs [action] on the main thread unless the model was cleared. */
    fun onMain(action: () -> Unit) = scheduler.onMain { if (!cleared) action() }

    fun postMain(action: () -> Unit) = scheduler.postMain { if (!cleared) action() }

    /** The screen is gone: nothing more runs on the main thread. */
    fun clear() { cleared = true }

    private fun saveUnsaved() {
        saveQueued.store(false)
        val failure = backend.flush()
        val others = backend.flushOthers()
        postMain {
            // A completed older write must not mark newer changes as saved.
            if (saveQueued.load() || (failure == null && backend.hasUnsaved)) return@postMain
            saveError = messages.save(failure ?: others.failure)
            isSaving = false
            // Show what is stored now: a copy of a conflicting change, or what another model had left unsaved.
            if (failure == null && (backend.stale || others.saved) && loadError == null) reload(showLoading = false)
        }
    }
}
