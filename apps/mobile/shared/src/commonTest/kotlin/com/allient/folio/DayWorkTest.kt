package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DayWorkTest {
    private val hour = 3_600_000L
    private val dayMillis = 24 * hour
    private fun dayOf(at: Long) = (at / dayMillis).toInt()
    private val stroke = InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f)))
    private val first = NotebookPage(id = "p1"); private val second = NotebookPage(id = "p2")
    private val note = Notebook(id = "n", title = "Physics", updatedAt = 10 * dayMillis, createdAt = 10 * dayMillis, pages = listOf(first, second))
    private val other = Notebook(id = "o", title = "Other", updatedAt = 10 * dayMillis, createdAt = 10 * dayMillis)

    /** The change the note itself knew, kept when a newer one replaces it. */
    private val before = NoteEdit("n", "", 10 * dayMillis)

    @Test fun onlyThePageThatWasWrittenOnCounts() {
        val written = note.copy(updatedAt = 11 * dayMillis, pages = listOf(first, second.copy(strokes = listOf(stroke))))
        assertEquals(listOf(before, NoteEdit("n", "p2", 11 * dayMillis)), DayWork.edits(listOf(other, note), listOf(other, written), ::dayOf))
        assertEquals(listOf(before, NoteEdit("n", "p2", 11 * dayMillis)), DayWork.edits(listOf(other, note), listOf(written, other), ::dayOf), "in another place of the list")
        assertEquals(listOf(before, NoteEdit("n", "p3", 11 * dayMillis)), DayWork.edits(listOf(note), listOf(note.copy(updatedAt = 11 * dayMillis, pages = note.pages + NotebookPage(id = "p3"))), ::dayOf), "a new page")
    }

    @Test fun openingNamingMovingDatingAndAddingANoteIsNotWorkOnIt() {
        val later = 11 * dayMillis
        for (same in listOf(note, note.copy(openedAt = later), note.copy(title = "Maths", updatedAt = later), note.copy(folderId = "f", updatedAt = later),
            note.copy(updatedAt = later, pages = listOf(first.copy(day = 400), second)))) assertTrue(DayWork.edits(listOf(note), listOf(same), ::dayOf).isEmpty(), same.toString())
        assertTrue(DayWork.edits(emptyList(), listOf(note), ::dayOf).isEmpty(), "an import")
        assertTrue(DayWork.edits(listOf(note.copy(calendar = 2027)), listOf(note.copy(calendar = 2027, updatedAt = later, pages = listOf(first.copy(strokes = listOf(stroke))))), ::dayOf).isEmpty(), "the calendar's own pages")
    }

    @Test fun aDayHasEachNoteOnceWithItsPagesAndTheLastFirst() {
        val days = DayWork.notes(listOf(NoteEdit("n", "p1", 12 * dayMillis + hour), NoteEdit("n", "p2", 12 * dayMillis + 3 * hour), NoteEdit("o", other.pages[0].id, 12 * dayMillis + 2 * hour), NoteEdit("gone", "x", 12 * dayMillis)),
            listOf(note, other), ::dayOf)
        assertEquals(listOf(DayNote("n", "p2", "Physics", 12 * dayMillis + 3 * hour, listOf(WorkedPage("p1", 1), WorkedPage("p2", 2)),
            times = listOf(12 * dayMillis + hour, 12 * dayMillis + 3 * hour).map { Stretch(it, it) }), DayNote("o", other.pages[0].id, "Other", 12 * dayMillis + 2 * hour, listOf(WorkedPage(other.pages[0].id, 1)))), days[12])
        assertEquals(listOf("n", "o"), days.getValue(10).map { it.noteId }); assertTrue(days.getValue(10).all { it.made })
    }

    @Test fun aNoteFromBeforeIsOnTheDaysItKnows() {
        val old = note.copy(updatedAt = 20 * dayMillis, lastViewedPageId = "p2")
        val days = DayWork.notes(emptyList(), listOf(old, other.copy(deletedAt = 1), other.copy(id = "c", calendar = 2027)), ::dayOf)
        assertEquals(setOf(10, 20), days.keys)
        assertEquals(DayNote("n", "p2", "Physics", 20 * dayMillis), days.getValue(20).single())
        assertEquals(DayNote("n", "p2", "Physics", 10 * dayMillis, made = true), days.getValue(10).single())
    }

    @Test fun theLastChangeOfAnOlderDayIsNotLostToANewOne() {
        val old = note.copy(updatedAt = 20 * dayMillis, lastViewedPageId = "p2")
        val written = old.copy(updatedAt = 25 * dayMillis, pages = listOf(first.copy(strokes = listOf(stroke)), second))
        val logged = DayWork.edits(listOf(old), listOf(written), ::dayOf)
        val days = DayWork.notes(logged, listOf(written), ::dayOf)
        assertEquals(setOf(10, 20, 25), days.keys)
        assertEquals(DayNote("n", "p2", "Physics", 20 * dayMillis), days.getValue(20).single())
        assertEquals(DayNote("n", "p1", "Physics", 25 * dayMillis, listOf(WorkedPage("p1", 1))), days.getValue(25).single())
        val again = written.copy(updatedAt = 25 * dayMillis + hour, pages = listOf(first.copy(strokes = listOf(stroke, stroke)), second))
        assertEquals(listOf(NoteEdit("n", "p1", 25 * dayMillis + hour)), DayWork.edits(listOf(written), listOf(again), ::dayOf), "only the first edit of a day")
    }

    @Test fun aPageDeletedSinceOpensTheNoteAnyway() {
        val days = DayWork.notes(listOf(NoteEdit("n", "p1", 12 * dayMillis), NoteEdit("n", "deleted", 12 * dayMillis + 1)), listOf(note), ::dayOf)
        assertEquals("p1", days.getValue(12).single().pageId); assertEquals(12 * dayMillis + 1, days.getValue(12).single().at)
        assertEquals(listOf(WorkedPage("p1", 1)), days.getValue(12).single().pages)
    }
}
