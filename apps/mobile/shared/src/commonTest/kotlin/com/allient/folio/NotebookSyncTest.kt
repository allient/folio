package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A database of notebooks in memory, with the transaction rule of SQLite: a failure undoes the whole block. */
private class MemoryRows : NotebookRows {
    class Row(val title: String, val updatedAt: Long, val payload: String)
    class PageRow(val notebookId: String, val position: Int, val payload: String)
    var notebooks = linkedMapOf<String, Row>()
    var pages = linkedMapOf<String, PageRow>()
    var library = LibrarySettings()
    var pageWrites = 0

    override fun <T> transaction(block: () -> T): T {
        val (n, p, l) = Triple(LinkedHashMap(notebooks), LinkedHashMap(pages), library)
        try { return block() } catch (error: Throwable) { notebooks = n; pages = p; library = l; throw error }
    }
    override fun notebookExists(id: String) = id in notebooks
    override fun notebookIds() = notebooks.keys.toList()
    override fun pageIds() = pages.keys.toList()
    override fun pageIdsOf(notebookId: String) = pages.filterValues { it.notebookId == notebookId }.keys.toList()
    override fun notebooksHoldingPage(pageId: String) = listOfNotNull(pages[pageId]?.notebookId)
    override fun metadata(id: String) = notebooks[id]?.payload
    override fun deletePage(id: String) { pages.remove(id) }
    override fun deletePagesOf(notebookId: String) { pages.keys.removeAll(pageIdsOf(notebookId).toSet()) }
    override fun deleteNotebook(id: String) { notebooks.remove(id) }
    override fun putNotebook(id: String, title: String, updatedAt: Long, payload: String) { notebooks[id] = Row(title, updatedAt, payload) }
    override fun putPage(id: String, notebookId: String, position: Int, payload: String) { pageWrites++; pages[id] = PageRow(notebookId, position, payload) }
    override fun library() = library
    override fun putLibrary(settings: LibrarySettings) { library = settings }
}

class NotebookSyncTest {
    private val rows = MemoryRows()
    private val revisions = Revisions()
    private fun writer() = NotebookSync(rows, revisions)
    private fun note(id: String, vararg pages: String) = Notebook(id = id, title = "Note $id", pages = pages.map { NotebookPage(id = it) })

    private fun loaded(sync: NotebookSync, notes: List<Notebook>, library: LibrarySettings = LibrarySettings()) {
        sync.adopt(notes, library, notes.associate { it.id to sync.revisionOf(it.id) }, emptySet())
    }

    @Test fun savingNeedsALoadedBaseline() {
        assertFailsWith<IllegalStateException> { writer().saveChanges(emptyList(), LibrarySettings(), emptySet()) { it } }
    }

    @Test fun onlyWhatChangedIsWritten() {
        val sync = writer()
        val a = note("a", "a1", "a2")
        loaded(sync, emptyList())
        assertFalse(sync.saveChanges(listOf(a), LibrarySettings(), emptySet()) { "$it copy" })
        assertEquals(setOf("a"), rows.notebooks.keys); assertEquals(listOf("a1", "a2"), rows.pages.keys.toList())
        rows.pageWrites = 0
        val edited = a.copy(pages = listOf(a.pages[0].copy(template = "lined"), a.pages[1]))
        assertFalse(sync.saveChanges(listOf(edited), LibrarySettings(), emptySet()) { "$it copy" })
        assertEquals(1, rows.pageWrites)
        // Nothing changed: nothing is written.
        rows.pageWrites = 0
        sync.saveChanges(listOf(edited), LibrarySettings(), emptySet()) { it }
        assertEquals(0, rows.pageWrites)
    }

    @Test fun aNotebookAnotherWriterChangedIsKeptAndThisOneBecomesACopy() {
        val mine = writer()
        val a = note("a", "a1")
        loaded(mine, emptyList()); mine.saveChanges(listOf(a), LibrarySettings(), emptySet()) { it }
        // Another writer (a second sync over the same rows and revisions) edits it.
        val other = NotebookSync(rows, revisions)
        loaded(other, listOf(a))
        other.saveChanges(listOf(a.copy(title = "Theirs")), LibrarySettings(), emptySet()) { it }
        val diverged = mine.saveChanges(listOf(a.copy(title = "Mine")), LibrarySettings(), emptySet()) { "$it (copy)" }
        assertTrue(diverged)
        assertEquals(2, rows.notebooks.size)
        assertEquals("Theirs", rows.notebooks.getValue("a").title)
        assertEquals("Mine (copy)", rows.notebooks.values.single { it.title.endsWith("(copy)") }.title)
        // The copy takes its own page ids, so the other writer keeps its page.
        assertEquals(2, rows.pages.size)
    }

    @Test fun aTrashedNotebookIsDeletedOnlyWhenNobodyChangedIt() {
        val sync = writer()
        val a = note("a", "a1"); val b = note("b", "b1")
        loaded(sync, emptyList()); sync.saveChanges(listOf(a, b), LibrarySettings(), emptySet()) { it }
        assertFalse(sync.saveChanges(listOf(b), LibrarySettings(), setOf("a")) { it })
        assertEquals(setOf("b"), rows.notebooks.keys); assertEquals(listOf("b1"), rows.pages.keys.toList())
        // Missing from the list but not in Trash: kept, and the library is reported as different.
        assertTrue(sync.saveChanges(emptyList(), LibrarySettings(), emptySet()) { it })
        assertEquals(setOf("b"), rows.notebooks.keys)
    }

    @Test fun aPageIdAnotherNotebookHoldsGetsANewId() {
        val sync = writer()
        loaded(sync, emptyList())
        sync.saveChanges(listOf(note("a", "shared")), LibrarySettings(), emptySet()) { it }
        val diverged = sync.saveChanges(listOf(note("a", "shared"), note("b", "shared")), LibrarySettings(), emptySet()) { it }
        assertTrue(diverged)
        assertEquals(2, rows.pages.size)
        assertEquals("a", rows.pages.getValue("shared").notebookId)
    }

    @Test fun folderChangesMergeFieldByFieldAndRemovedFoldersStayRemoved() {
        val sync = writer()
        val f = NoteFolder("f1", "Old", "sage", "classic", 0, parentId = null)
        val base = LibrarySettings(listOf(f))
        rows.library = base
        loaded(sync, emptyList(), base)
        // Another writer renames it; this one recolours it.
        rows.library = LibrarySettings(listOf(f.copy(name = "Theirs")))
        val diverged = sync.saveChanges(emptyList(), LibrarySettings(listOf(f.copy(color = "ink"))), emptySet()) { it }
        // The stored folder now differs from the list that was passed, so the caller reads the library again.
        assertTrue(diverged)
        assertEquals(NoteFolder("f1", "Theirs", "ink", "classic", 0, parentId = null), rows.library.folders.single())
    }

    @Test fun aFailedSaveLeavesTheDatabaseAndTheBaselineAsTheyWere() {
        val sync = writer()
        loaded(sync, emptyList())
        sync.saveChanges(listOf(note("a", "a1")), LibrarySettings(), emptySet()) { it }
        val bad = Notebook(id = "c", title = "C", infiniteCanvas = true, pages = listOf(NotebookPage(id = "p1"), NotebookPage(id = "p2")))
        assertFailsWith<IllegalArgumentException> { sync.saveChanges(listOf(note("a", "a1"), bad), LibrarySettings(), emptySet()) { it } }
        assertEquals(setOf("a"), rows.notebooks.keys)
        assertEquals(1, sync.keepOnlyChanged(listOf(note("a", "a1").copy(title = "edited"))).size)
    }

    @Test fun savingTheWholeLibraryReplacesEveryOtherRow() {
        val sync = writer()
        loaded(sync, emptyList())
        sync.saveChanges(listOf(note("a", "a1"), note("b", "b1")), LibrarySettings(), emptySet()) { it }
        sync.save(listOf(note("b", "b1")), LibrarySettings(listOf(NoteFolder("f", "F", "sage", "classic", 0, parentId = null))))
        assertEquals(setOf("b"), rows.notebooks.keys); assertEquals(listOf("b1"), rows.pages.keys.toList())
        assertEquals(1, rows.library.folders.size)
    }
}
