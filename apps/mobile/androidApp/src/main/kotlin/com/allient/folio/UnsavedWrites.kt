package com.allient.folio

import com.allient.folio.home.LibrarySettings
import java.util.UUID

/** What one notebook model could not save: its state, and what the database held when it last read or wrote it. */
internal class UnsavedWrite(
    val owner: Long,
    val base: List<Notebook>,
    val notebooks: List<Notebook>,
    val baseLibrary: LibrarySettings,
    val library: LibrarySettings,
)

/**
 * Failed saves, kept for the whole process: the reader has its own notebook model, so its unsaved edits must outlive it
 * and reach the library's model. Models are numbered in the order they are created.
 */
internal object UnsavedWrites {
    private var models = 0L
    private val writes = mutableMapOf<Long, UnsavedWrite>()
    private val closed = mutableSetOf<Long>()
    private val listeners = mutableMapOf<Long, () -> Unit>()

    @Synchronized fun register(listener: (Long) -> Unit): Long {
        val id = ++models
        listeners[id] = { listener(id) }
        return id
    }

    @Synchronized fun put(write: UnsavedWrite) { writes[write.owner] = write }
    @Synchronized fun remove(owner: Long) { writes.remove(owner) }
    /** Removes [write] only if its owner has not failed again since. */
    @Synchronized fun adopted(write: UnsavedWrite) { if (writes[write.owner] === write) writes.remove(write.owner) }
    @Synchronized fun of(owner: Long): UnsavedWrite? = writes[owner]

    /** What [model] should take over: failed saves of models created after it (the reader's) and of closed ones. */
    @Synchronized fun adoptable(model: Long): List<UnsavedWrite> =
        writes.values.filter { it.owner != model && (it.owner > model || it.owner in closed) }.sortedBy { it.owner }

    @Synchronized fun unregister(model: Long) { listeners.remove(model) }
    @Synchronized fun close(model: Long) { closed.add(model) }
    /** True when a model created before [model] is still open and can take its failed save. */
    @Synchronized fun hasHost(model: Long) = listeners.keys.any { it < model }
    fun notifyHosts(model: Long) = synchronized(this) { listeners.filterKeys { it < model }.values.toList() }.forEach { it() }
}

/** The same title, pages and files; compared as stored, because stored points are rounded. */
private fun sameContent(first: Notebook, second: Notebook) = first.title == second.title && first.attachments == second.attachments &&
    first.pins == second.pins && first.deletedAt == second.deletedAt && first.folderId == second.folderId && first.pages.size == second.pages.size &&
    first.pages.indices.all { first.pages[it] === second.pages[it] || PageJson.write(first.pages[it]) == PageJson.write(second.pages[it]) }

/**
 * Applies unsaved edits ([mine], made on top of [base]) to the notebooks now stored ([theirs]). Notebooks that were not
 * edited are the same instance in [base] and [mine] and take the stored version. A notebook changed on both sides keeps
 * both: the stored one, and the unsaved one as a copy titled by [copyTitle].
 */
internal fun mergeUnsaved(base: List<Notebook>, mine: List<Notebook>, theirs: List<Notebook>, copyTitle: (String) -> String): List<Notebook> {
    val before = base.associateBy { it.id }
    val edited = mine.associateBy { it.id }
    val result = LinkedHashMap<String, Notebook>().apply { theirs.forEach { put(it.id, it) } }
    val added = mutableListOf<Notebook>()
    before.forEach { (id, old) ->
        // Deleted here: stays deleted unless the stored one was edited since.
        if (id !in edited && result[id]?.updatedAt == old.updatedAt) result.remove(id)
    }
    mine.forEach { note ->
        val old = before[note.id]
        if (note === old) return@forEach
        val stored = result[note.id]
        when {
            stored == null -> added += note
            old == null || stored.updatedAt == old.updatedAt -> result[note.id] = note
            sameContent(note, stored) || sameContent(note, old) -> Unit
            else -> added += note.asCopy(copyTitle(note.title))
        }
    }
    // Page ids are unique across notebooks; a page moved on one side only could otherwise appear twice.
    val seen = mutableSetOf<String>()
    return (added + result.values).map { note ->
        val repeated = note.pages.filterNot { seen.add(it.id) }.map { it.id }.toSet()
        if (repeated.isEmpty()) note else note.copy(pages = note.pages.map { if (it.id in repeated) it.copy(id = UUID.randomUUID().toString()) else it })
    }
}

private fun Notebook.asCopy(newTitle: String): Notebook {
    val ids = pages.associate { it.id to UUID.randomUUID().toString() }
    return copy(id = UUID.randomUUID().toString(), title = newTitle, pages = pages.map { it.copy(id = ids.getValue(it.id)) },
        lastViewedPageId = lastViewedPageId?.let { ids[it] ?: it })
}
