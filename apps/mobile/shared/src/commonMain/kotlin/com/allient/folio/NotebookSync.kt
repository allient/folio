package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder

/**
 * What the sync logic needs from a database of notebooks. Android implements it over SQLite, iOS over its own driver;
 * the rows are `notebooks(id, title, updated_at, payload)`, `pages(id, notebook_id, position, payload)` and the library
 * setting. Calls are made inside [transaction] when they write.
 */
interface NotebookRows {
    /** Runs [block] in one transaction: it commits when [block] returns and rolls back when it throws. */
    fun <T> transaction(block: () -> T): T
    fun notebookExists(id: String): Boolean
    fun notebookIds(): List<String>
    fun pageIds(): List<String>
    fun pageIdsOf(notebookId: String): List<String>
    /** The ids of the notebooks whose pages include [pageId]. */
    fun notebooksHoldingPage(pageId: String): List<String>
    /** The stored metadata text of a notebook, or null. */
    fun metadata(id: String): String?
    fun deletePage(id: String)
    fun deletePagesOf(notebookId: String)
    fun deleteNotebook(id: String)
    fun putNotebook(id: String, title: String, updatedAt: Long, payload: String)
    fun putPage(id: String, notebookId: String, position: Int, payload: String)
    fun library(): LibrarySettings
    fun putLibrary(settings: LibrarySettings)
}

/** The library as one read found it. `NotebookStorage.adopt` makes it what later `NotebookStorage.saveChanges` calls compare with. */
class LoadedLibrary(
    val notebooks: List<Notebook>,
    val library: LibrarySettings,
    /** Notebooks whose rows must be written again even if unchanged (ids made up on read, or a migrated shape). */
    val rewrite: Set<String>,
    val revisions: Map<String, Long>,
)

/**
 * Which commit last changed the content of each notebook (see [NotebookSync]) or removed it. Every writer of a database
 * is in one process and no baseline outlives it, so nothing is stored. Guard it with the same lock as the writes.
 */
class Revisions {
    private val revisions = HashMap<String, Long>()
    private var last = 0L
    fun of(notebookId: String): Long = revisions[notebookId] ?: 0
    fun bump(notebookIds: Set<String>) = notebookIds.forEach { revisions[it] = ++last }
}

/**
 * Saves only what changed since this instance last read or wrote the library, so another writer's changes stay: a
 * notebook someone else changed meanwhile is kept as it is and this one is added as a copy; a notebook or folder is
 * deleted only when it was in Trash here and nobody changed it. The rules are the same on every platform; not
 * thread-safe, so the platform serializes calls (and loads) with one lock.
 */
class NotebookSync(
    private val rows: NotebookRows,
    private val revisions: Revisions,
    /** Called before every write transaction (Android migrates the old storage format there). */
    private val prepare: () -> Unit = {},
) {
    /**
     * A notebook as this instance last read or wrote it, and the revision its rows had then. A notebook equal to [note]
     * (normally the same instance) is not written again. No serialized copy is kept: holding every page's JSON doubled
     * the memory a large library needs. With [rewrite], the rows differ from [note] and are all written next time.
     */
    private class Known(val note: Notebook, val revision: Long, val rewrite: Boolean = false)

    /** Where later changes to a notebook go after it was saved as a copy: the copy, and its new page ids. */
    private class Redirect(val copyId: String, val revision: Long, val pageIds: Map<String, String>)

    private val known = mutableMapOf<String, Known>()
    private val redirects = mutableMapOf<String, Redirect>()
    private var knownLibrary = LibrarySettings()
    private var hasBaseline = false

    /** Takes [notebooks] as what this instance's list shows from now on; [rewrite] holds the ids whose rows differ from them. */
    fun remember(notebooks: List<Notebook>, revisionOf: Map<String, Long>, rewrite: Set<String>) {
        known.clear()
        redirects.clear()
        notebooks.forEach { known[it.id] = Known(it, revisionOf[it.id] ?: 0, it.id in rewrite) }
    }

    fun adopt(notebooks: List<Notebook>, library: LibrarySettings, revisionOf: Map<String, Long>, rewrite: Set<String>) {
        remember(notebooks, revisionOf, rewrite)
        knownLibrary = library
        hasBaseline = true
    }

    fun revisionOf(notebookId: String) = revisions.of(notebookId)

    /**
     * Replaces the whole stored library with [notebooks]: every other row is deleted. The app never calls this, because
     * another writer's notebooks would be lost; it saves with [saveChanges].
     */
    fun save(notebooks: List<Notebook>, library: LibrarySettings? = null) {
        requireUniqueIds(notebooks)
        val pageIds = notebooks.flatMap { note -> note.pages.map { it.id } }
        require(pageIds.distinct().size == pageIds.size) { "Page IDs must be unique across notebooks" }
        prepare()
        val changed = mutableSetOf<String>()
        rows.transaction {
            val noteIds = notebooks.mapTo(HashSet()) { it.id }
            val keptPages = pageIds.toHashSet()
            rows.pageIds().filterNot { it in keptPages }.forEach { rows.deletePage(it) }
            rows.notebookIds().filterNot { it in noteIds }.forEach { rows.deleteNotebook(it); changed += it }
            val writes = notebooks.filter { note ->
                val before = known[note.id]
                before?.let { requireSameType(it.note, note) }
                before == null || before.rewrite || before.note != note
            }
            // Pages that left a notebook go first, so a page moved between two of them keeps its id.
            writes.forEach { deleteLeftPages(it) }
            writes.forEach { note ->
                val before = known[note.id]
                writeRows(note, before?.takeIf { !it.rewrite }?.note)
                if (before == null || !sameContent(note, before.note)) changed += note.id
            }
            if (library != null) rows.putLibrary(library)
        }
        revisions.bump(changed)
        known.clear()
        redirects.clear()
        notebooks.forEach { known[it.id] = Known(it, revisions.of(it.id)) }
        library?.let { knownLibrary = it }
    }

    /**
     * Writes only what differs between what this instance last read or wrote and [notebooks] and [library]. Returns true
     * when the stored library is now not what was passed, and should be read again.
     *
     * - A notebook someone else changed or removed meanwhile is left as it is; this one is added as a copy named by
     *   [copyTitle] (nothing is added when only "last opened" differs).
     * - A notebook or folder is deleted only when it is missing from the list, is in [trashed] (this instance last saw
     *   it in Trash) and nobody else changed it.
     */
    fun saveChanges(notebooks: List<Notebook>, library: LibrarySettings, trashed: Set<String>, copyTitle: (String) -> String): Boolean {
        check(hasBaseline) { "Saved notebooks were not loaded. Original data preserved." }
        requireUniqueIds(notebooks)
        prepare()
        var diverged = false
        val changed = mutableSetOf<String>()
        /** Notebooks to write in place, with what their rows hold now (null: write every page). */
        val inPlace = mutableListOf<Pair<Notebook, Notebook?>>()
        val copies = mutableMapOf<String, Pair<Notebook, Map<String, String>>>()
        val untouched = mutableListOf<Notebook>()
        val removed = mutableListOf<String>()
        /** Written notebooks of which a page got a new id: their rows differ from the list. */
        val renamed = mutableSetOf<String>()
        rows.transaction {
            fun unchangedSince(id: String, revision: Long) = revisions.of(id) == revision && rows.notebookExists(id)
            notebooks.forEach { note ->
                val before = known[note.id]
                val redirect = redirects[note.id]
                if (before != null && !before.rewrite && before.note == note) return@forEach
                before?.let { requireSameType(it.note, note) }
                when {
                    redirect != null -> {
                        diverged = true
                        val reuse = unchangedSince(redirect.copyId, redirect.revision)
                        copies[note.id] = asCopy(note, if (reuse) redirect.copyId else newId(),
                            if (reuse) redirect.pageIds else emptyMap(), copyTitle)
                    }
                    before == null && !rows.notebookExists(note.id) -> inPlace += note to null
                    before != null && unchangedSince(note.id, before.revision) -> inPlace += note to before.note.takeIf { !before.rewrite }
                    else -> {
                        diverged = true
                        val onlyViewed = before != null && note.copy(openedAt = before.note.openedAt, lastViewedPageId = before.note.lastViewedPageId) == before.note
                        if (onlyViewed) untouched += note else copies[note.id] = asCopy(note, newId(), emptyMap(), copyTitle)
                    }
                }
            }
            val listed = notebooks.mapTo(HashSet()) { it.id }
            known.forEach { (id, before) ->
                if (id in listed) return@forEach
                val redirect = redirects[id]
                val target = redirect?.copyId ?: id
                if (id in trashed && unchangedSince(target, redirect?.revision ?: before.revision)) {
                    rows.deletePagesOf(target)
                    rows.deleteNotebook(target)
                    changed += target
                } else diverged = true
                removed += id
            }
            val writes = inPlace + copies.values.map { it.first to null }
            // Pages that left a notebook go first, so a page moved between two written notebooks keeps its id.
            writes.forEach { (note, _) -> deleteLeftPages(note) }
            writes.forEach { (note, before) ->
                // A copy has no known notebook under its id, and always counts as a change.
                val seen = known[note.id]?.note
                if (writeRows(note, before, seen)) { diverged = true; renamed += note.id }
                if (seen == null || !sameContent(note, seen)) changed += note.id
            }
            if (library != knownLibrary) {
                val stored = rows.library()
                val merged = mergeLibrary(knownLibrary, library, stored, trashed)
                if (merged != stored) rows.putLibrary(merged)
                if (merged.folders.toSet() != library.folders.toSet() || merged.downloaded != library.downloaded) diverged = true
            }
        }
        // Only after the commit: a failed save leaves what this instance knows as it was.
        revisions.bump(changed)
        inPlace.forEach { (note, _) -> known[note.id] = Known(note, revisions.of(note.id), note.id in renamed) }
        val originals = notebooks.associateBy { it.id }
        copies.forEach { (id, copy) ->
            known[id] = Known(originals.getValue(id), STALE)
            redirects[id] = Redirect(copy.first.id, revisions.of(copy.first.id), copy.second)
        }
        untouched.forEach { known[it.id] = Known(it, STALE) }
        removed.forEach { known.remove(it); redirects.remove(it) }
        knownLibrary = library
        return diverged
    }

    /**
     * Forgets the notebooks in [notebooks] that have nothing to save and returns the others, so that unsaved changes
     * kept after their screen closed do not hold the whole library in memory. [saveChanges] with the result does the same.
     */
    fun keepOnlyChanged(notebooks: List<Notebook>): List<Notebook> {
        val clean = notebooks.filter { known[it.id]?.note == it }.mapTo(HashSet()) { it.id }
        clean.forEach { known.remove(it); redirects.remove(it) }
        return notebooks.filterNot { it.id in clean }
    }

    private fun asCopy(note: Notebook, id: String, pageIds: Map<String, String>, copyTitle: (String) -> String): Pair<Notebook, Map<String, String>> {
        val ids = note.pages.associate { it.id to (pageIds[it.id] ?: newId()) }
        val copy = note.copy(id = id, title = copyTitle(note.title), updatedAt = nowMillis(),
            pages = note.pages.map { it.copy(id = ids.getValue(it.id)) }, lastViewedPageId = note.lastViewedPageId?.let { ids[it] ?: it })
        return copy to ids
    }

    /**
     * Applies what changed from [base] to [mine] on top of [stored]. A folder field is applied only while the stored one
     * is still what [base] had, so a newer value is never overwritten.
     */
    private fun mergeLibrary(base: LibrarySettings, mine: LibrarySettings, stored: LibrarySettings, trashed: Set<String>): LibrarySettings {
        val before = base.folders.associateBy { it.id }
        val folders = LinkedHashMap(stored.folders.associateBy { it.id })
        mine.folders.forEach { folder ->
            val seen = before[folder.id]
            val now = folders[folder.id]
            if (folder == seen) return@forEach
            // Added here. One this instance saw and another has since removed stays removed.
            if (now == null) { if (seen == null) folders[folder.id] = folder }
            else if (seen != null) {
                fun <T> field(get: (NoteFolder) -> T): T = if (get(now) == get(seen)) get(folder) else get(now)
                folders[folder.id] = now.copy(name = field { it.name }, color = field { it.color }, style = field { it.style },
                    deletedAt = field { it.deletedAt }, parentId = field { it.parentId }, exam = field { it.exam })
            }
        }
        val listed = mine.folders.mapTo(HashSet()) { it.id }
        base.folders.forEach { if (it.id !in listed && it.id in trashed && folders[it.id] == it) folders.remove(it.id) }
        return stored.copy(folders = folders.values.toList(),
            downloaded = stored.downloaded - (base.downloaded - mine.downloaded) + (mine.downloaded - base.downloaded))
    }

    /**
     * Whether two notebooks differ only in when and where they were last opened. Revisions count changes of everything
     * else, so opening a notebook, or writing it again only to store ids or a migrated shape, is not a conflict.
     */
    private fun sameContent(note: Notebook, other: Notebook) =
        note.copy(openedAt = other.openedAt, lastViewedPageId = other.lastViewedPageId) == other

    /**
     * [note] with the newer view fields: another instance may have opened it since this one saw it as [seen]. The latest
     * opening wins, and the stored page stays unless this instance moved.
     */
    private fun withStoredView(note: Notebook, seen: Notebook): Notebook {
        val text = rows.metadata(note.id) ?: return note
        val stored = NotebookJsonReader().metadata(text)
        val page = stored.optString("lastViewedPageId", "").takeIf { id ->
            note.lastViewedPageId == seen.lastViewedPageId && note.pages.any { it.id == id }
        }
        return note.copy(openedAt = maxOf(note.openedAt, stored.optLong("openedAt", 0)), lastViewedPageId = page ?: note.lastViewedPageId)
    }

    private fun requireUniqueIds(notebooks: List<Notebook>) {
        require(notebooks.map { it.id }.distinct().size == notebooks.size) { "Notebook IDs must be unique" }
    }

    private fun requireSameType(before: Notebook, note: Notebook) {
        require(before.infiniteCanvas == note.infiniteCanvas) { "Canvas type is fixed when a notebook is created" }
    }

    private fun deleteLeftPages(note: Notebook) {
        val kept = note.pages.mapTo(HashSet()) { it.id }
        rows.pageIdsOf(note.id).filterNot { it in kept }.forEach { rows.deletePage(it) }
    }

    /**
     * Writes one notebook's row and the pages that differ from [before]. A page id that another notebook holds gets a new
     * one, so that notebook keeps its page; returns true when that happened.
     */
    private fun writeRows(note: Notebook, before: Notebook?, seen: Notebook? = null): Boolean {
        require(!note.infiniteCanvas || (note.pages.size <= 1 && note.pages.all { it.template == "blank" || it.template.startsWith("inf-") })) { "Infinite canvases use one surface" }
        require(note.pages.map { it.id }.distinct().size == note.pages.size) { "Page IDs must be unique across notebooks" }
        val json = NotebookJson.metadata(if (seen == null) note else withStoredView(note, seen))
        rows.putNotebook(note.id, note.title, note.updatedAt, json)
        // Include order so page moves also update correctly. The comparison is by identity for untouched pages
        // (data-class equals checks that first), so a stroke only serializes its own page.
        val saved = HashMap<String, Pair<Int, NotebookPage>>()
        before?.pages?.forEachIndexed { index, page -> saved[page.id] = index to page }
        // Another instance may have stored this page under another id (it had none, so each one made its own).
        val present = rows.pageIdsOf(note.id).toHashSet()
        var renamed = false
        note.pages.forEachIndexed { index, page ->
            val old = saved[page.id]
            if (old != null && old.first == index && old.second == page && page.id in present) return@forEachIndexed
            val taken = rows.notebooksHoldingPage(page.id).any { it != note.id }
            val stored = if (taken) page.copy(id = newId()).also { renamed = true } else page
            // Straight to text: building a JSON object per point ran large pages out of memory.
            rows.putPage(stored.id, note.id, index, NotebookJson.page(stored))
        }
        return renamed
    }

    private companion object { const val STALE = -1L }
}
