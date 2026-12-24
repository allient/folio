package com.allient.folio.desktop

import com.allient.folio.InkText
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.home.NoteFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the library shows for a place, a search, a filter and an order. */
class LibraryShelvesTest {
    private val folders = listOf(NoteFolder("med", "Medicine"), NoteFolder("cardio", "Cardiology", parentId = "med"), NoteFolder("home", "Home"))
    private val library = OpenLibrary("Mine", listOf(
        Notebook(id = "a", title = "banana", updatedAt = 10, createdAt = 9, openedAt = 1, folderId = "med"),
        Notebook(id = "b", title = "Ábaco", updatedAt = 30, createdAt = 1, favorite = true, folderId = "cardio", pages = listOf(NotebookPage(texts = listOf(InkText(text = "valve"))))),
        Notebook(id = "c", title = "Cherry", updatedAt = 20, createdAt = 5, openedAt = 7, infiniteCanvas = true),
        Notebook(id = "d", title = "10 plans", updatedAt = 5, createdAt = 4, openedAt = 3, favorite = true, infiniteCanvas = true, folderId = "a folder in Trash"),
        Notebook(id = "e", title = "2 plans", updatedAt = 4, createdAt = 3),
        Notebook(id = "gone", title = "Gone", updatedAt = 99, favorite = true, openedAt = 99, deletedAt = 5),
    ), folders, File("unused"))
    private fun shelves(place: Place = Place.Library, query: String = "", kind: NoteKind = NoteKind.All, sort: NoteSort = NoteSort.Edited) = library.shelves(place, query, kind, sort)
    private fun List<Notebook>.ids() = joinToString("") { it.id }
    private fun Shelves.names() = folders.map { it.name }

    @Test fun notebooksAndCanvasesStandApartAndAreCounted() {
        val all = shelves()
        assertEquals("bae" to "cd", all.notebooks.ids() to all.canvases.ids())
        assertEquals(listOf(5, 3, 2), NoteKind.entries.map(all::count))
        assertEquals(listOf("Medicine", "Home"), all.names())
        // A filter hides the rest, folders too, and still says how many there are of each.
        val canvases = shelves(kind = NoteKind.Canvases)
        assertEquals("" to "cd", canvases.notebooks.ids() to canvases.canvases.ids())
        assertEquals(listOf(5, 3, 2), NoteKind.entries.map(canvases::count)); assertEquals(emptyList(), canvases.names())
        assertEquals("bae" to "", shelves(kind = NoteKind.Notebooks).let { it.notebooks.ids() to it.canvases.ids() })
    }

    @Test fun favoritesAndRecentsLeaveOutTheRest() {
        assertEquals("b" to "d", shelves(Place.Favorites).let { it.notebooks.ids() to it.canvases.ids() })
        // Last opened first, whatever the order chosen for the library.
        assertEquals("a" to "cd", shelves(Place.Recent, sort = NoteSort.Name).let { it.notebooks.ids() to it.canvases.ids() })
        assertEquals(emptyList(), shelves(Place.Recent).names() + shelves(Place.Favorites).names())
    }

    @Test fun aFolderShowsItsFoldersFirstAndWhatIsInsideThem() {
        val med = shelves(Place.Folder("med"))
        assertEquals(listOf("Cardiology"), med.names()); assertEquals("ba", med.notebooks.ids())
        assertEquals("b", shelves(Place.Folder("cardio")).notebooks.ids())
        assertEquals(listOf(2, 1, 0), folders.map { library.held(it.id) })
        assertEquals(listOf("Medicine", "Cardiology"), library.path("cardio").map { it.name })
        // One that went away on the tablet is not an empty screen.
        assertEquals(Place.Library, library.reachable(Place.Folder("gone"))); assertEquals(Place.Folder("med"), library.reachable(Place.Folder("med")))
    }

    @Test fun theOrderIsTheOneChosen() {
        assertEquals("aeb", shelves(sort = NoteSort.Created).notebooks.ids())
        assertEquals("eba", shelves(sort = NoteSort.Name).notebooks.ids(), "accents and capitals do not change the place")
    }

    @Test fun aSearchLooksInsideThePlaceAndAtTheNamesOfFolders() {
        assertEquals("b", shelves(query = "VALVE").notebooks.ids())
        assertEquals("", shelves(Place.Folder("home"), "valve").notebooks.ids())
        assertEquals(listOf("Cardiology"), shelves(query = "cardio").names())
    }
}
