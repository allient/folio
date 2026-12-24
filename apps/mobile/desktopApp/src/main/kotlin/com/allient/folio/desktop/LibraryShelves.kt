package com.allient.folio.desktop

import com.allient.folio.Notebook
import com.allient.folio.home.NoteFolder
import com.allient.folio.matchesAll
import java.text.Collator

/** What the sidebar can choose. */
internal sealed interface Place {
    data object Library : Place
    /** What was opened on the tablet, the last first. */
    data object Recent : Place
    data object Favorites : Place
    data class Folder(val id: String) : Place
}

internal enum class NoteKind { All, Notebooks, Canvases }
internal enum class NoteSort { Edited, Created, Name }

/** What the library shows, in the order it is shown. The counts are of the place, whatever the filter. */
internal class Shelves(val folders: List<NoteFolder>, val notebooks: List<Notebook>, val canvases: List<Notebook>, private val counts: Pair<Int, Int>) {
    val empty get() = folders.isEmpty() && notebooks.isEmpty() && canvases.isEmpty()
    fun count(kind: NoteKind) = when (kind) { NoteKind.All -> counts.first + counts.second; NoteKind.Notebooks -> counts.first; NoteKind.Canvases -> counts.second }
}

/** The library itself when the folder of [place] is gone: it can go away on the tablet while it shows here. */
internal fun OpenLibrary.reachable(place: Place): Place = if (place is Place.Folder && tree.none { it.first.id == place.id }) Place.Library else place

/** The notes of [place] that hold every word of [query]; a folder holds what is in the folders inside it too. */
internal fun OpenLibrary.shelves(place: Place, query: String, kind: NoteKind, sort: NoteSort): Shelves {
    val inside = (place as? Place.Folder)?.let { subtree(it.id).mapTo(HashSet()) { (folder, _) -> folder.id } }
    val names = Collator.getInstance().apply { strength = Collator.PRIMARY }
    val order: Comparator<Notebook> = when {
        place == Place.Recent -> compareByDescending { it.openedAt }
        sort == NoteSort.Edited -> compareByDescending { it.updatedAt }
        sort == NoteSort.Created -> compareByDescending { it.createdAt }
        else -> Comparator { one, other -> names.compare(one.title, other.title) }
    }
    val found = notebooks.filter { note ->
        when (place) { Place.Library -> true; Place.Recent -> note.openedAt > 0; Place.Favorites -> note.favorite; is Place.Folder -> note.folderId in inside!! } && matches(note, query)
    }.sortedWith(order)
    val (canvases, books) = found.partition { it.infiniteCanvas }
    // Without a search the folders right here; with one, those at any depth whose name fits.
    val folders = if (kind != NoteKind.All || place == Place.Recent || place == Place.Favorites) emptyList() else {
        val here = (place as? Place.Folder)?.let { subtree(it.id).drop(1) } ?: tree
        val top = here.firstOrNull()?.second
        here.filter { (folder, depth) -> if (query.isBlank()) depth == top else matchesAll(query, listOf(folder.name)) }.map { it.first }
    }
    return Shelves(folders, if (kind == NoteKind.Canvases) emptyList() else books, if (kind == NoteKind.Notebooks) emptyList() else canvases, books.size to canvases.size)
}

/** The folders on the way to [folder], itself last. */
internal fun OpenLibrary.path(folder: String): List<NoteFolder> {
    val at = tree.indexOfFirst { it.first.id == folder }
    if (at < 0) return emptyList()
    val way = ArrayDeque(listOf(tree[at]))
    // Above a folder in the tree, the nearest one that is less deep holds it.
    for (i in at downTo 0) if (tree[i].second < way.first().second) way.addFirst(tree[i])
    return way.map { it.first }
}
