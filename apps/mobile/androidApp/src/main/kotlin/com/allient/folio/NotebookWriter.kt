package com.allient.folio

import com.allient.folio.home.LibrarySettings

/**
 * The changes one notebook model has not saved yet. They stay here, and in [NotebookWriters], until a save succeeds, even
 * after the model is cleared. They are only in memory: if the process dies while saving fails, they are lost.
 */
internal class NotebookWriter(private val storage: NotebookStorage, private val copyTitle: (String) -> String) {
    private class Unsaved(val notebooks: List<Notebook>, val library: LibrarySettings, val trashed: Set<String>)

    /** One flush at a time. The state is guarded by `this`, which is never held during disk work. */
    private val writing = Any()
    private var unsaved: Unsaved? = null
    private var loaded = false
    private var closed = false
    /** Notebooks and folders that were in Trash the last time this model listed them: the only ones it may delete. */
    private val trashed = mutableSetOf<String>()
    /** The stored library differs from what this model shows, until [adopt]. */
    @Volatile var stale = false
        private set

    val database: String get() = storage.databaseFile.path
    val hasUnsaved: Boolean @Synchronized get() = unsaved != null

    /** Takes what [NotebookStorage.read] returned as what the model shows. False when there is something unsaved. */
    @Synchronized
    fun adopt(read: LoadedLibrary): Boolean {
        if (unsaved != null) return false
        storage.adopt(read)
        trashed.clear()
        noteTrash(read.notebooks, read.library)
        loaded = true
        stale = false
        return true
    }

    /** The model's whole list after a change. Ignored until a library was loaded: nothing is saved from a failed load. */
    @Synchronized
    fun submit(notebooks: List<Notebook>, library: LibrarySettings) {
        if (!loaded) return
        noteTrash(notebooks, library)
        unsaved = Unsaved(notebooks, library, trashed.toSet())
        NotebookWriters.add(this)
    }

    private fun noteTrash(notebooks: List<Notebook>, library: LibrarySettings) {
        notebooks.forEach { if (it.deletedAt > 0) trashed.add(it.id) else trashed.remove(it.id) }
        library.folders.forEach { if (it.deletedAt > 0) trashed.add(it.id) else trashed.remove(it.id) }
    }

    /** Saves what is unsaved, on a worker thread. Returns why it could not; it then stays unsaved. */
    fun flush(): Throwable? = synchronized(writing) {
        while (true) {
            val next = synchronized(this) { unsaved } ?: break
            try {
                if (storage.saveChanges(next.notebooks, next.library, next.trashed, copyTitle)) stale = true
            } catch (error: Exception) {
                android.util.Log.e("Folio", "Could not save notebooks", error)
                AppAnalytics.recordFailure(error, "notebook-save")
                return error
            } catch (error: OutOfMemoryError) {
                // An Error, not an Exception: uncaught it ended the process, and the edits with it.
                android.util.Log.e("Folio", "Out of memory while saving notebooks", error)
                AppAnalytics.recordError(error, "notebook-save")
                return error
            }
            synchronized(this) {
                if (unsaved === next) {
                    unsaved = null
                    NotebookWriters.remove(this)
                }
            }
        }
        if (synchronized(this) { closed }) storage.close()
        null
    }

    /** The model is gone: saves, and if that fails keeps only the changed notebooks for a later try. */
    fun close() {
        synchronized(this) { closed = true }
        if (flush() == null) return
        synchronized(writing) {
            synchronized(this) {
                unsaved?.let { unsaved = Unsaved(storage.keepOnlyChanged(it.notebooks), it.library, it.trashed) }
            }
            storage.close()
        }
    }
}

/** Every writer in this process with something unsaved. */
internal object NotebookWriters {
    class Result(val saved: Boolean, val failure: Throwable?)

    private val unsaved = linkedSetOf<NotebookWriter>()

    @Synchronized fun add(writer: NotebookWriter) { unsaved.add(writer) }
    @Synchronized fun remove(writer: NotebookWriter) { unsaved.remove(writer) }

    /** Tries again what other models of the same library could not save, oldest first. */
    fun flushOthers(own: NotebookWriter): Result {
        val others = synchronized(this) { unsaved.filter { it !== own && it.database == own.database } }
        var saved = false
        var failure: Throwable? = null
        others.forEach { writer ->
            val error = writer.flush()
            if (error == null) saved = true else failure = error
        }
        return Result(saved, failure)
    }
}
