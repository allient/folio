package com.allient.folio

import com.allient.folio.home.NoteFolder
import com.allient.folio.home.parentOf

/**
 * The library for the SwiftUI screens: the shared [LibraryCore] with plain calls Swift can make. All calls are made on
 * the main thread; [onChange] tells the screen to read again.
 */
class IosLibrary(path: String = documentsPath("knotes.db")) {
    var onChange: (() -> Unit)? = null
    val books = IosBooks()
    internal val core = LibraryCore(IosLibraryBackend(path), IosLibraryScheduler { onChange?.invoke() }, IosLibraryMessages())

    val loading: Boolean get() = core.loading
    val error: String? get() = core.loadError ?: core.saveError

    fun start() = core.start()
    fun clearError() { core.clearSaveError(); onChange?.invoke() }

    private fun save(notes: List<Notebook>) { core.saveNotes(notes); onChange?.invoke() }
    private fun edit(id: String, change: (Notebook) -> Notebook) = save(core.notebooks.map { if (it.id == id) change(it) else it })

    /** Notebooks of a folder (null: the root), or every match of [query] by title; newest first. */
    fun notebooks(folderId: String?, query: String): List<Notebook> {
        val known = core.library.activeFolders.map { it.id }.toSet()
        return LibraryTrash.active(core.notebooks)
            .filter { if (query.isBlank()) it.folderId?.takeIf(known::contains) == folderId else it.title.contains(query.trim(), ignoreCase = true) }
            .sortedByDescending { it.updatedAt }
    }
    fun favorites(): List<Notebook> = LibraryTrash.active(core.notebooks).filter { it.favorite }.sortedByDescending { it.updatedAt }
    fun trashedNotebooks(): List<Notebook> = core.notebooks.filter { it.deletedAt > 0 }.sortedByDescending { it.deletedAt }
    fun notebook(id: String): Notebook? = core.notebooks.firstOrNull { it.id == id }

    fun createNotebook(title: String, folderId: String?, template: String): String {
        val note = Notebook(title = title.ifBlank { "Untitled" }, pages = listOf(NotebookPage(template = template)), folderId = folderId)
        save(core.notebooks + note)
        return note.id
    }
    fun rename(id: String, title: String) { if (title.isNotBlank()) edit(id) { it.copy(title = title.trim(), updatedAt = nowMillis()) } }
    fun toggleFavorite(id: String) = edit(id) { it.copy(favorite = !it.favorite, updatedAt = nowMillis()) }
    fun move(id: String, folderId: String?) = edit(id) { it.copy(folderId = folderId, updatedAt = nowMillis()) }
    fun duplicate(id: String) {
        val source = notebook(id) ?: return
        val now = nowMillis()
        save(core.notebooks + source.copy(id = newId(), title = source.title + " copy", pages = source.pages.map { it.copy(id = newId()) }, createdAt = now, updatedAt = now))
    }
    fun trash(id: String) = save(LibraryTrash.trashNotebooks(core.notebooks, setOf(id), nowMillis()))
    fun restore(id: String) = save(LibraryTrash.restoreNotebook(core.notebooks, id))
    fun deleteForever(id: String) = save(LibraryTrash.deleteNotebooksForever(core.notebooks, setOf(id)))

    /** The folders directly inside [parentId] (null: the root). */
    fun folders(parentId: String?): List<NoteFolder> {
        val active = core.library.activeFolders
        return active.filter { active.parentOf(it) == parentId }.sortedBy { it.name.lowercase() }
    }
    fun allFolders(): List<NoteFolder> = core.library.activeFolders.sortedBy { it.name.lowercase() }
    fun createFolder(name: String, parentId: String?) {
        if (name.isBlank()) return
        core.updateLibrary(core.library.copy(folders = core.library.folders + NoteFolder(newId(), name.trim(), parentId = parentId)))
        onChange?.invoke()
    }
    fun trashFolder(id: String) { core.updateLibrary(LibraryTrash.trashFolder(core.library, id, nowMillis())); onChange?.invoke() }

    fun addPage(noteId: String) = edit(noteId) { it.copy(updatedAt = nowMillis(), pages = it.pages + it.pages.last().blankLike()) }
    private fun editPages(noteId: String, change: (Notebook) -> Notebook) = edit(noteId) { change(it).copy(updatedAt = nowMillis()) }
    fun movePage(noteId: String, pageId: String, to: Int) = editPages(noteId) { it.withPageMoved(pageId, to) }
    /** A notebook always keeps one page. */
    fun deletePage(noteId: String, pageId: String) = editPages(noteId) { note ->
        if (note.pages.size < 2) note else note.copy(pages = note.pages.filterNot { it.id == pageId })
    }
    fun duplicatePage(noteId: String, pageId: String) = editPages(noteId) { note ->
        val at = note.pages.indexOfFirst { it.id == pageId }
        if (at < 0) note else note.withPageInserted(at + 1, note.pages[at].copy(id = newId()))
    }
    fun setPaper(noteId: String, pageId: String, template: String, paperColor: String) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { page -> if (page.id == pageId) page.copy(template = template, paperColor = PagePaper.stored(paperColor)) else page })
    }
    fun strokes(noteId: String, pageId: String): List<NativeStroke> =
        notebook(noteId)?.pages?.firstOrNull { it.id == pageId }?.strokes?.map { it.toNative() }.orEmpty()
    fun saveStrokes(noteId: String, pageId: String, strokes: List<NativeStroke>) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { page -> if (page.id == pageId) page.copy(strokes = strokes.map { it.toInkStroke() }) else page })
    }
}
