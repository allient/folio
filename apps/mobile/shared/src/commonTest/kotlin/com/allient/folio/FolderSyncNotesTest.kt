package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderSyncNotesTest {
    private fun stroke(x: Float = .5f) = InkStroke("Pen", 1, 3f, listOf(InkPoint(.1f, .2f, .3f, 4), InkPoint(x, .2f, .3f, 5)), id = "s")
    private fun note() = Notebook("n", "Title", 10, listOf(NotebookPage("p1", listOf(stroke()), images = listOf(InkImage("i", "/a/b.png")),
        texts = listOf(InkText("t", "words", fontFiles = listOf("/a/f.ttf")))), NotebookPage("p2")), listOf("tag"), listOf(NoteAttachment("a", "sound", "/a/s.m4a", "audio/mp4")))
    private fun body(note: Notebook, media: (String) -> String = { "hash of ${it.substringAfterLast('/')}" }) = buildString { SyncNotes.body(note, media) { append(it) } }

    @Test fun openingMovingAndNamingANoteIsNotWritingInIt() {
        val note = note()
        val seen = note.copy(title = "Other", updatedAt = 99, openedAt = 5, lastViewedPageId = "p2", folderId = "f", favorite = true, createdAt = 3, id = "m", deletedAt = 0)
        assertEquals(body(note), body(seen))
        assertEquals(SyncNotes.stamp(note), SyncNotes.stamp(seen))
        assertTrue(SyncNotes.sameInstance(note, seen))
    }

    @Test fun everyChangeOfContentShows() {
        val note = note()
        fun page(change: (NotebookPage) -> NotebookPage) = note.copy(pages = listOf(change(note.pages[0]), note.pages[1]))
        listOf(note.copy(tags = emptyList()), note.copy(pages = note.pages.reversed()), note.copy(pageAspect = .5f), note.copy(cover = "blue"), note.copy(attachments = emptyList()),
            page { it.copy(strokes = listOf(stroke(.50001f))) }, page { it.copy(strokes = listOf(stroke().copy(fillColor = 0))) }, page { it.copy(paperColor = "dark") },
            page { it.copy(texts = it.texts.map { text -> text.copy(text = "word") }) }).forEach { changed ->
            assertNotEquals(body(note), body(changed))
            assertNotEquals(SyncNotes.stamp(note), SyncNotes.stamp(changed))
            assertFalse(SyncNotes.sameInstance(note, changed))
        }
    }

    @Test fun filesCountByWhatTheyHoldNotWhereTheyAre() {
        val moved = note().let { note -> note.copy(attachments = note.attachments.map { it.copy(path = "/z/s.m4a") }) }
        assertEquals(body(note()), body(moved))
        assertNotEquals(body(note()), body(note()) { "other" })
        assertFalse("/a/" in body(note()))
    }

    @Test fun copiesMadeOnTwoDevicesAreTheSame() {
        val a = SyncNotes.copy(note(), "c", "Title (a)"); val b = SyncNotes.copy(note().copy(openedAt = 9), "c", "Title (b)")
        assertEquals(body(a), body(b))
        assertEquals(a.pages.map { it.id }, b.pages.map { it.id })
        assertTrue(a.pages.none { page -> note().pages.any { it.id == page.id } })
    }

    @Test fun whatTheLibraryCannotHoldIsRefused() {
        val note = note()
        assertTrue(SyncNotes.isUsable(note, "n", note))
        assertFalse(SyncNotes.isUsable(note, "m", null))
        assertFalse(SyncNotes.isUsable(note.copy(pages = listOf(note.pages[0], note.pages[0])), "n", null))
        assertFalse(SyncNotes.isUsable(note.copy(infiniteCanvas = true), "n", null))
        val canvas = Notebook("n", "C", pages = listOf(NotebookPage("p", template = "inf-dots")), infiniteCanvas = true)
        assertTrue(SyncNotes.isUsable(canvas, "n", null))
        assertFalse(SyncNotes.isUsable(canvas, "n", note))
    }

    @Test fun foldersAreFoundByTheirNamesOrMade() {
        val library = LibrarySettings(listOf(NoteFolder("folder-1", "School"), NoteFolder("folder-2", "Maths", parentId = "folder-1"),
            NoteFolder("folder-3", "Old", deletedAt = 5)))
        assertEquals(listOf("School", "Maths"), SyncNotes.folders(library, "folder-2"))
        assertEquals(emptyList(), SyncNotes.folders(library, "folder-3"))
        assertEquals(library to "folder-2", SyncNotes.folder(library, listOf("School", "Maths")))
        assertNull(SyncNotes.folder(library, emptyList()).second)
        val (made, id) = SyncNotes.folder(library, listOf("School", "Maths", "Old", "New"))
        assertEquals(listOf("School", "Maths", "Old", "New"), SyncNotes.folders(made, id))
        assertEquals(5, made.folders.size)
        assertEquals(made to id, SyncNotes.folder(made, listOf("School", "Maths", "Old", "New")))
    }
}
