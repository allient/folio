package com.allient.folio

import com.allient.folio.home.BookCloth
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.moveFolders
import com.allient.folio.reader.ReaderDocument

/**
 * Something the person does to the library from another device, as in the library here: rename, move, favourites, copy and new
 * folder. It came over the network, so all of it is checked: what is not known, in Trash or not possible changes nothing. There is
 * no way to delete.
 */
class LibraryChange private constructor(private val what: String, val notes: Set<String>, val books: Set<String>, private val folders: Set<String>,
                                        private val title: String, private val to: String?, private val color: String, private val on: Boolean) {
    /** The library afterwards. The books of [books] are kept elsewhere: each is to be changed with [book]. */
    class Result(val notes: List<Notebook>, val library: LibrarySettings, val books: Set<String>)

    /** The library with the change made, or null when it can't be. [copyTitle] names a copy. */
    fun apply(all: List<Notebook>, library: LibrarySettings, documents: List<ReaderDocument>, copyTitle: (String) -> String): Result? {
        val active = library.activeFolders
        if (!all.has(notes) { it.id.takeIf { _ -> it.deletedAt == 0L } } || !documents.has(books) { it.id.takeIf { _ -> it.deletedAt == 0L } } || !active.has(folders) { it.id }) return null
        if (to != null && active.none { it.id == to }) return null
        val count = notes.size + books.size + folders.size
        fun changed(edit: (Notebook) -> Notebook) = if (notes.isEmpty()) all else all.map { if (it.id in notes) edit(it) else it }
        fun taken() = active.any { it.id !in folders && it.name.equals(title, ignoreCase = true) }
        return when (what) {
            "rename" -> if (count != 1 || title.isEmpty() || folders.isNotEmpty() && taken()) null
                else Result(changed { it.copy(title = title, updatedAt = nowMillis()) }, if (folders.isEmpty()) library else library.copy(folders = library.folders.map { if (it.id in folders) it.copy(name = title) else it }), books)
            "move" -> {
                val moved = if (folders.isEmpty()) library else library.copy(folders = library.folders.moveFolders(folders, to))
                // Unchanged also where a folder would go into itself.
                if (count == 0 || folders.isNotEmpty() && folders.any { id -> moved.folders.first { it.id == id } === library.folders.first { it.id == id } }) null
                else Result(changed { it.copy(folderId = to) }, moved, books)
            }
            "favorite" -> if (count == 0 || folders.isNotEmpty()) null else Result(changed { it.copy(favorite = on) }, library, books)
            "copy" -> if (notes.isEmpty() || count != notes.size) null else Result(all.filter { it.id in notes }.map { it.duplicate(copyTitle(it.title)) } + all, library, emptySet())
            "folder" -> if (count != 0 || title.isEmpty() || taken()) null
                else Result(all, library.copy(folders = library.folders + NoteFolder(library.newFolderId(), title, color, parentId = to)), emptySet())
            else -> null
        }
    }

    fun book(document: ReaderDocument): ReaderDocument = when (what) {
        "rename" -> document.copy(title = title)
        "move" -> document.copy(folderId = to)
        "favorite" -> document.copy(favorite = on)
        else -> document
    }

    private fun <T> List<T>.has(ids: Set<String>, id: (T) -> String?) = ids.isEmpty() || mapNotNullTo(HashSet(), id).containsAll(ids)

    companion object {
        const val MAX_NAME = 200
        private const val MAX_ITEMS = 5000

        /** Reads what the other device sent, or null when it makes no sense. */
        fun read(text: String): LibraryChange? = try {
            val json = NotebookJsonReader().metadata(text)
            fun ids(key: String) = if (!json.has(key)) emptySet() else json.getArray(key).let { list -> require(list.length <= MAX_ITEMS); (0 until list.length).mapTo(LinkedHashSet()) { list.getString(it) } }
            LibraryChange(json.getString("do"), ids("notes"), ids("books"), ids("folders"),
                json.optString("title").map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().replace(Regex(" {2,}"), " ").take(MAX_NAME).trimEnd { it.isHighSurrogate() }.trim(),
                if (json.isNull("to")) null else json.getString("to"), BookCloth.stored(json.optString("color")).ifEmpty { "sage" }, json.optBoolean("on"))
        } catch (_: Exception) { null }
    }
}

internal fun LibrarySettings.newFolderId() = generateSequence(1) { it + 1 }.map { "folder-$it" }.first { id -> folders.none { it.id == id } }

/**
 * This note as the editor wants to save it, made from [shown]. Its name, folder, favourite and cover may have been changed from a
 * browser since: what the editor left as it was shown stays as it is [now].
 */
fun Notebook.keepingChangesSince(shown: Notebook, now: Notebook): Notebook = copy(
    title = if (title == shown.title) now.title else title,
    folderId = if (folderId == shown.folderId) now.folderId else folderId,
    favorite = if (favorite == shown.favorite) now.favorite else favorite,
    cover = if (cover == shown.cover && coverImage == shown.coverImage) now.cover else cover,
    coverImage = if (cover == shown.cover && coverImage == shown.coverImage) now.coverImage else coverImage,
    events = if (events == shown.events) now.events else events,
)

/** A copy of the note called [title], with ids of its own. */
fun Notebook.duplicate(title: String): Notebook = copy(id = newId(), title = title, updatedAt = nowMillis(), openedAt = 0, lastViewedPageId = null,
    // The copy is a note of its own: the calendar keeps showing the first one.
    calendar = 0, events = emptyList(), pages = pages.map { page -> page.copy(id = newId(), day = 0, strokes = page.strokes.map { it.copy(id = newId()) }, texts = page.texts.map { it.copy(id = newId()) }, images = page.images.map { it.copy(id = newId()) }) },
    attachments = attachments.map { it.copy(id = newId()) })
