package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** The edits kept for the calendar, in a database in memory, and the page a memo is written on. */
@RunWith(AndroidJUnit4::class)
class NoteEditsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val utc = ZoneId.of("UTC")
    private val hour = 3_600_000L
    private val stroke = InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f)))
    private fun title(year: Int) = "Calendar $year"

    @Test fun aPageIsKeptOncePerDayWithItsLastTime() = NoteEdits(context, null).use { edits ->
        edits.add(listOf(NoteEdit("n", "p", 25 * hour), NoteEdit("n", "q", 26 * hour)), utc)
        edits.add(listOf(NoteEdit("n", "p", 30 * hour)), utc)
        edits.add(listOf(NoteEdit("n", "p", 27 * hour)), utc)
        edits.add(listOf(NoteEdit("n", "p", 49 * hour)), utc)
        assertEquals(setOf(NoteEdit("n", "p", 30 * hour), NoteEdit("n", "q", 26 * hour), NoteEdit("n", "p", 49 * hour)), edits.all().toSet())
        assertEquals(3, edits.all().size)
    }

    @Test fun theDayIsTheOneWhereThePersonIs() {
        assertEquals(0, dayOf(23 * hour, utc)); assertEquals(1, dayOf(23 * hour, ZoneId.of("Asia/Tokyo"))); assertEquals(0, dayOf(26 * hour, ZoneId.of("America/Bogota")))
    }

    @Test fun aDayGetsItsPageWithTheFirstStroke() {
        val day = CalendarDays.of(2027, 1, 13)
        val blank = NotebookPage()
        val none = emptyList<Notebook>()
        assertSame("Only looked at", none, withMemo(none, day, blank, ::title) { it })
        val written = withMemo(none, day, blank, ::title) { it.copy(strokes = listOf(stroke)) }
        val (note, page) = ownPage(written, day)!!
        assertEquals(2027, note.calendar); assertEquals(day, page.day); assertEquals(blank.id, page.id); assertEquals(listOf(stroke), page.strokes)
        assertSame(written, withMemo(written, day, blank, ::title) { it })
        val more = withMemo(written, day, blank, ::title) { it.copy(strokes = it.strokes + stroke.copy(id = "2")) }
        assertEquals("The same page", 1, more.single().pages.size); assertEquals(2, ownPage(more, day)!!.second.strokes.size)
        assertTrue(ownPage(more, day + 1) == null)
    }
}
