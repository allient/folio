package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.reader.ReaderDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What another device may change in the library, and what it may not. */
class LibraryChangeTest {
    private val note = Notebook(id = "n1", title = "Birds", updatedAt = 5, folderId = "a", pages = listOf(NotebookPage(id = "p", texts = listOf(InkText(id = "t", text = "Owl", x = 0f, y = 0f)))))
    private val gone = Notebook(id = "n2", title = "Gone", deletedAt = 9)
    private val notes = listOf(note, gone)
    private val library = LibrarySettings(listOf(NoteFolder("a", "Work"), NoteFolder("b", "Clients", parentId = "a"), NoteFolder("c", "Old", deletedAt = 3)), setOf("paper"))
    private val book = ReaderDocument(id = "b1", title = "Dune", format = "epub", path = "/x", contentHash = "h", folderId = "a")
    private fun apply(text: String) = LibraryChange.read(text)?.apply(notes, library, listOf(book)) { "$it copy" }

    @Test fun renamesOneThing() {
        val changed = apply("""{"do":"rename","notes":["n1"],"title":"  Water\n birds "}""")!!
        assertEquals("Water birds", changed.notes[0].title); assertTrue(changed.notes[0].updatedAt > 5); assertEquals(note.pages, changed.notes[0].pages)
        assertEquals(gone, changed.notes[1]); assertEquals(library, changed.library)
        assertEquals(listOf("Jobs", "Clients", "Old"), apply("""{"do":"rename","folders":["a"],"title":"Jobs"}""")!!.library.folders.map { it.name })
        assertEquals("Dune II", LibraryChange.read("""{"do":"rename","books":["b1"],"title":"Dune II"}""")!!.book(book).title)
        assertEquals(setOf("b1"), apply("""{"do":"rename","books":["b1"],"title":"Dune II"}""")!!.books)
    }

    @Test fun refusesNamesThatAreNone() {
        for (text in listOf("""{"do":"rename","notes":["n1"],"title":"  "}""", """{"do":"rename","notes":["n1"]}""", """{"do":"rename","title":"No one"}""", """{"do":"rename","notes":["n1"],"books":["b1"],"title":"Two"}"""))
            assertNull(apply(text), text)
        assertEquals(LibraryChange.MAX_NAME, apply("""{"do":"rename","notes":["n1"],"title":"${"x".repeat(5000)}"}""")!!.notes[0].title.length)
        // As in the app: two folders never get the same name.
        assertNull(apply("""{"do":"rename","folders":["a"],"title":"clients"}""")); assertNull(apply("""{"do":"folder","title":"WORK"}"""))
        assertNotNull(apply("""{"do":"rename","folders":["a"],"title":"work"}"""))
    }

    @Test fun movesNotesBooksAndFoldersTogether() {
        val changed = apply("""{"do":"move","notes":["n1"],"books":["b1"],"to":"b"}""")!!
        assertEquals("b", changed.notes[0].folderId); assertEquals(5, changed.notes[0].updatedAt); assertEquals(setOf("b1"), changed.books)
        assertEquals("b", LibraryChange.read("""{"do":"move","books":["b1"],"to":"b"}""")!!.book(book).folderId)
        assertNull(apply("""{"do":"move","notes":["n1"],"to":null}""")!!.notes[0].folderId)
        assertNull(apply("""{"do":"move","folders":["b"]}""")!!.library.folders[1].parentId)
    }

    @Test fun aFolderNeverGoesIntoItselfAndNothingIntoTrash() {
        for (to in listOf("a", "b")) assertNull(apply("""{"do":"move","folders":["a"],"to":"$to"}"""))
        for (to in listOf("c", "nowhere")) assertNull(apply("""{"do":"move","notes":["n1"],"to":"$to"}"""))
    }

    @Test fun favouritesAreSetNotTurned() {
        assertTrue(apply("""{"do":"favorite","notes":["n1"],"on":true}""")!!.notes[0].favorite)
        assertEquals(false, apply("""{"do":"favorite","notes":["n1"],"on":false}""")!!.notes[0].favorite)
        assertTrue(LibraryChange.read("""{"do":"favorite","books":["b1"],"on":true}""")!!.book(book).favorite)
        assertNull(apply("""{"do":"favorite","folders":["a"],"on":true}"""))
    }

    @Test fun aCopyHasNothingOfTheOriginalButItsContent() {
        val changed = apply("""{"do":"copy","notes":["n1"]}""")!!
        val copy = changed.notes[0]
        assertEquals(3, changed.notes.size); assertEquals("Birds copy", copy.title); assertEquals("a", copy.folderId); assertEquals(notes, changed.notes.drop(1))
        assertNotEquals("n1", copy.id); assertNotEquals("p", copy.pages[0].id); assertNotEquals("t", copy.pages[0].texts[0].id); assertEquals("Owl", copy.pages[0].texts[0].text)
        assertNull(apply("""{"do":"copy","books":["b1"]}"""))
    }

    @Test fun makesAFolderWhereItIsAsked() {
        val changed = apply("""{"do":"folder","title":"Ideas","to":"a","color":"rose"}""")!!.library
        assertEquals(library.folders, changed.folders.dropLast(1)); assertEquals(library.downloaded, changed.downloaded)
        changed.folders.last().let { assertEquals("Ideas", it.name); assertEquals("a", it.parentId); assertEquals("rose", it.color) }
        assertEquals("#12AB34", apply("""{"do":"folder","title":"Ideas","color":"#12ab34"}""")!!.library.folders.last().color)
        assertEquals("sage", apply("""{"do":"folder","title":"Ideas","color":"<b>"}""")!!.library.folders.last().color)
    }

    @Test fun aNameIsNeverCutThroughALetter() {
        val title = apply("""{"do":"rename","notes":["n1"],"title":"${"a".repeat(LibraryChange.MAX_NAME - 1)}😀"}""")!!.notes[0].title
        assertEquals("a".repeat(LibraryChange.MAX_NAME - 1), title)
    }

    @Test fun writingOnANoteDoesNotTakeBackWhatABrowserChanged() {
        val shown = notes[0]; val now = shown.copy(title = "From the web", folderId = null, favorite = !shown.favorite)
        val written = shown.copy(pages = shown.pages + NotebookPage(id = "new")).keepingChangesSince(shown, now)
        assertEquals(now.copy(pages = written.pages), written); assertEquals(shown.pages.size + 1, written.pages.size)
        assertEquals("Here", shown.copy(title = "Here").keepingChangesSince(shown, now).title)
    }

    @Test fun whatItDoesNotKnowChangesNothing() {
        for (text in listOf("", "[]", "{", "{}", """{"do":"delete","notes":["n1"]}""", """{"do":"trash","notes":["n1"]}""", """{"do":"move","notes":["n2"]}""", """{"do":"move","notes":["zz"]}""", """{"do":"move","notes":"n1"}""", """{"do":"move"}""", """{"do":"copy","notes":["n2"]}"""))
            assertNull(apply(text), text)
    }
}
