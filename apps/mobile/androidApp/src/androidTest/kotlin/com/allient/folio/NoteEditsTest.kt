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

    @Test fun eachStretchOfWorkOnAPageIsKeptWithItsTimes() = NoteEdits(context, null).use { edits ->
        edits.add(listOf(NoteEdit("n", "p", 25 * hour), NoteEdit("n", "q", 26 * hour)), utc)
        val minute = 60_000L
        edits.add(listOf(NoteEdit("n", "p", 25 * hour + 10 * minute)), utc)
        edits.add(listOf(NoteEdit("n", "p", 25 * hour + 20 * minute)), utc)
        edits.add(listOf(NoteEdit("n", "p", 30 * hour)), utc)
        edits.add(listOf(NoteEdit("n", "p", 49 * hour)), utc)
        assertEquals(setOf(NoteEdit("n", "p", 25 * hour + 20 * minute, 25 * hour), NoteEdit("n", "p", 30 * hour), NoteEdit("n", "q", 26 * hour), NoteEdit("n", "p", 49 * hour)), edits.all().toSet())
        assertEquals(4, edits.all().size)
    }

    @Test fun theFirstVersionsDatabaseIsKept() {
        val name = "note-edits-test.db"
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL("CREATE TABLE edits (day INTEGER NOT NULL, note TEXT NOT NULL, page TEXT NOT NULL, first_at INTEGER NOT NULL, last_at INTEGER NOT NULL, PRIMARY KEY (day, note, page))")
                db.execSQL("INSERT INTO edits VALUES (1, 'n', 'p', ${25 * hour}, ${25 * hour + 60_000}), (1, 'n', 'q', ${25 * hour}, ${40 * hour})")
                db.version = 1
            }
            NoteEdits(context, name).use { assertEquals(setOf(NoteEdit("n", "p", 25 * hour + 60_000, 25 * hour), NoteEdit("n", "q", 25 * hour), NoteEdit("n", "q", 40 * hour)), it.all().toSet()) }
        } finally { context.deleteDatabase(name) }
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

    @Test fun whoHadDayPlanGoesOnWithTheDailyPlanner() {
        val settings = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("memo-paper-test", 0)
        fun paper(id: String?) = settings.edit().putString("memo-paper", id).commit().let { memoPaper(settings) }
        assertEquals(listOf("blank", "todo", "daily", "daily", "blank"), listOf(null, "todo", "daily", "day-plan", "unknown").map(::paper))
        settings.edit().clear().commit()
    }

    @Test fun aDeletedMemoTakesOnlyItsPageAndComesBackWhole() {
        val day = CalendarDays.of(2027, 1, 13); val blank = NotebookPage(); val text = InkText(text = "typed", x = .1f, y = .1f)
        val one = withMemo(emptyList(), day, NotebookPage(id = "a"), ::title) { it.copy(strokes = listOf(stroke), texts = listOf(text)) }
        val two = withMemo(one, day + 1, NotebookPage(id = "b"), ::title) { it.copy(strokes = listOf(stroke)) }
        val less = withoutMemo(two, day, blank)
        assertTrue(ownPage(less, day) == null); assertEquals("the other day stays", listOf("b"), less.single().pages.map { it.id })
        val page = ownPage(two, day)!!.second
        assertEquals("taken back", page, ownPage(withMemo(less, day, blank, ::title) { page }, day)!!.second)
        val last = withoutMemo(one, day, blank)
        assertEquals("a notebook keeps a page", 1, last.single().pages.size); assertTrue(ownPage(last, day)!!.second.let { it.strokes.isEmpty() && it.texts.isEmpty() && it.id != "a" })
        assertEquals(page, ownPage(withMemo(last, day, blank, ::title) { page }, day)!!.second)
        assertSame("nothing there", one, withoutMemo(one, day + 5, blank))
    }
}
