package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NotebookCoversTest {
    private val note = Notebook(id = "n", title = "Biology", updatedAt = 5, createdAt = 5)
    private fun read(note: Notebook) = NotebookJsonReader().parse(NotebookJson.notebook(note))

    @Test
    fun aNoteWithoutACoverIsWrittenAsBefore() = assertFalse(NotebookJson.metadata(note).contains("cover"))

    @Test
    fun coversComeBackFromTheFile() {
        val drawn = note.withCover("art:waves")
        assertTrue("\"cover\":\"art:waves\"" in NotebookJson.metadata(drawn))
        assertEquals("art:waves", read(drawn).cover)
        val own = note.withCover("own:/media/a.jpg")
        assertTrue("\"coverPicture\":{\"path\":" in NotebookJson.metadata(own))
        assertEquals("/media/a.jpg", read(own).coverImage)
    }

    @Test
    fun aCoverReplacesTheOneBefore() {
        val own = note.withCover("art:waves").withCover("own:/media/a.jpg")
        assertEquals("" to "/media/a.jpg", own.cover to own.coverImage)
        assertEquals("rose" to "", own.withCover("rose").let { it.cover to it.coverImage })
        assertEquals(note, own.withCover(""))
        assertEquals("own:/media/a.jpg", NotebookCovers.choiceOf(own))
    }

    @Test
    fun onlyCoversAreKept() {
        NotebookCovers.all.forEach { assertEquals(it, NotebookCovers.stored(it)) }
        assertEquals("#AABBCC", NotebookCovers.stored("#aabbcc"))
        // A drawing of a later version is kept, so saving here does not lose it.
        assertEquals("art:from-2030", NotebookCovers.stored("art:from-2030"))
        listOf("red", "art:", "art:../x", "art:" + "a".repeat(60), "#12", "own:/x").forEach { assertEquals("", NotebookCovers.stored(it), it) }
    }

    @Test
    fun aCoverCountsAsAChangeOfTheNoteForTheSyncFolder() {
        fun body(note: Notebook, media: (String) -> String) = StringBuilder().also { out -> SyncNotes.body(note, media) { out.append(it) } }.toString()
        val same: (String) -> String = { "hash" }
        assertNotEquals(body(note, same), body(note.withCover("art:cat"), same))
        // The same picture has another path on each device.
        assertEquals(body(note.withCover("own:/one/a.jpg"), same), body(note.withCover("own:/two/b.jpg"), same))
        assertNotEquals(SyncNotes.stamp(note), SyncNotes.stamp(note.withCover("art:cat")))
        assertFalse(SyncNotes.sameInstance(note, note.withCover("art:cat")))
    }

    @Test
    fun aCoverChangedMeanwhileIsNotUndoneByTheEditor() {
        val changed = note.withCover("art:cat")
        assertEquals("art:cat", note.copy(title = "x").keepingChangesSince(note, changed).cover)
        assertEquals("rose", note.withCover("rose").keepingChangesSince(note, changed).cover)
    }

    @Test
    fun everyTemplateShelfOfAFieldHasCoversAndTheOwnFieldComesFirst() {
        Professions.all.forEach { assertTrue(NotebookCovers.onShelf(it.shelf.lowercase()).isNotEmpty(), it.id); assertEquals(it.shelf.lowercase(), NotebookCovers.shelves(it.id)[1]) }
        assertEquals(NotebookCovers.shelves.toSet(), NotebookCovers.shelves("medical").toSet())
        assertEquals(NotebookCovers.shelves, NotebookCovers.shelves(""))
        assertEquals(NotebookCovers.all.size, NotebookCovers.all.toSet().size)
    }
}
