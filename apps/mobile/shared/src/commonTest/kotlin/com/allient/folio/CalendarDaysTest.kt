package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CalendarDaysTest {
    private fun day(year: Int, month: Int, day: Int) = CalendarDays.of(year, month, day)
    private fun text(day: Int?) = day?.let { CalendarDays.date(it) }?.let { "${it.year}-${it.month}-${it.day}" }
    private fun title(year: Int) = "Calendar $year"

    @Test fun everyDayOfTheRangeGoesThereAndBack() {
        assertEquals(0, day(1970, 1, 1)); assertEquals(CalendarDays.RANGE.last, day(2199, 12, 31))
        var date = CalendarDate(1970, 1, 1)
        for (n in 0..CalendarDays.RANGE.last) {
            assertEquals(date, CalendarDays.date(n)); assertEquals(n, day(date.year, date.month, date.day))
            date = when {
                date.day < CalendarDays.daysIn(date.year, date.month) -> date.copy(day = date.day + 1)
                date.month < 12 -> CalendarDate(date.year, date.month + 1, 1)
                else -> CalendarDate(date.year + 1, 1, 1)
            }
        }
        assertEquals(4, CalendarDays.weekday(day(2027, 1, 1)), "1 January 2027 is a Friday")
    }

    @Test fun aMonthIsAlwaysSixWeeksFromTheChosenFirstDay() {
        for (first in listOf(0, 5, 6)) for (year in 2024..2028) for (month in 1..12) {
            val grid = CalendarDays.monthGrid(year, month, first)
            assertEquals(6, grid.size); assertEquals(first, CalendarDays.weekday(grid[0][0]))
            assertTrue(day(year, month, 1) in grid[0]); assertTrue(day(year, month, CalendarDays.daysIn(year, month)) in grid.flatten())
        }
    }

    @Test fun repeatsKeepTheirDayAfterAShortMonth() {
        fun next(event: CalendarEvent, times: Int) = generateSequence(event.day) { event.next(it + 1) }.take(times).map(::text).toList()
        assertEquals(listOf("2027-1-31", "2027-2-28", "2027-3-31", "2027-4-30"), next(CalendarEvent(day = day(2027, 1, 31), title = "Rent", repeat = CalendarEvent.MONTH), 4))
        assertEquals(listOf("2024-2-29", "2025-2-28", "2026-2-28", "2027-2-28", "2028-2-29"), next(CalendarEvent(day = day(2024, 2, 29), title = "Birthday", repeat = CalendarEvent.YEAR), 5))
        assertEquals(listOf("2026-12-30", "2027-1-6"), next(CalendarEvent(day = day(2026, 12, 30), title = "Class", repeat = CalendarEvent.WEEK), 2))
        assertNull(CalendarEvent(day = 100, title = "Once").next(101))
        assertNull(CalendarEvent(day = 100, title = "Daily", repeat = CalendarEvent.DAY).next(CalendarDays.RANGE.last + 1))
    }

    @Test fun nextAndOccursOnAgree() {
        for (repeat in CalendarEvent.REPEATS) for (start in listOf(day(2024, 1, 31), day(2024, 2, 29), day(2025, 12, 31))) {
            val event = CalendarEvent(day = start, title = "x", repeat = repeat)
            for (from in start - 3..start + 1_600) assertEquals((from..from + 400).firstOrNull(event::occursOn), event.next(from)?.takeIf { it <= from + 400 }, "$repeat from ${text(from)}")
        }
    }

    @Test fun remindersComeBeforeTheirDay() {
        val at = day(2027, 1, 10)
        val dentist = CalendarEvent(day = at, title = "Dentist", minute = 9 * 60, remind = 60)
        assertEquals(at * 1_440L + 8 * 60 to at, dentist.nextReminder(0))
        assertNull(dentist.nextReminder(at * 1_440L + 8 * 60), "It rang already"); assertNull(dentist.copy(remind = -1).nextReminder(0))
        val birthday = CalendarEvent(day = at, title = "Birthday", remind = 1_440, repeat = CalendarEvent.YEAR)
        assertEquals((at - 1) * 1_440L + 9 * 60 to at, birthday.nextReminder(0), "A whole day counts from nine in the morning")
        // This week's rang (a week before), so the next one is for a week later.
        val weekly = CalendarEvent(day = at, title = "Class", minute = 600, remind = 10_080, repeat = CalendarEvent.WEEK)
        assertEquals(at * 1_440L + 600 to at + 7, weekly.nextReminder((at - 7) * 1_440L + 600))
    }

    @Test fun aDayGetsOnePageInTheNotebookOfItsYear() {
        val note = Notebook(title = "Physics")
        val (one, book, page) = CalendarNotes.openDay(listOf(note), day(2027, 5, 2), ::title)
        assertEquals("Calendar 2027", one.first { it.id == book }.title); assertSame(note, one.first { it.id == note.id })
        val (again, _, same) = CalendarNotes.openDay(one, day(2027, 5, 2), ::title)
        assertSame(one, again); assertEquals(page, same)
        val more = listOf(day(2027, 1, 9), day(2027, 12, 1), day(2028, 1, 1)).fold(one) { all, d -> CalendarNotes.openDay(all, d, ::title).first }
        assertEquals(listOf("2027-1-9", "2027-5-2", "2027-12-1"), CalendarNotes.of(more, 2027)!!.pages.map { text(it.day) })
        assertEquals(1, CalendarNotes.of(more, 2028)!!.pages.size)
        assertFalse(CalendarNotes.pages(more).getValue(day(2027, 5, 2)).single().written, "An empty page is no mark")
    }

    @Test fun eventsAreSavedChangedAndDeletedByTheirId() {
        val bill = CalendarEvent(day = day(2027, 1, 1), title = "  Electricity bill  ", repeat = CalendarEvent.MONTH)
        var all = CalendarNotes.save(listOf(Notebook(title = "Other")), bill, ::title)
        assertEquals("Electricity bill", CalendarNotes.events(all).single().title)
        all = CalendarNotes.save(all, bill.copy(day = day(2028, 3, 1), title = "Water"), ::title)
        assertEquals("Water" to day(2028, 3, 1), CalendarNotes.events(all).single().let { it.title to it.day }); assertEquals(2, all.size)
        val restored = all + all.last { it.calendar > 0 }.copy(id = "copy")
        assertEquals(1, CalendarNotes.events(restored).size)
        assertTrue(CalendarNotes.events(CalendarNotes.delete(restored, bill.id)).isEmpty(), "The restored copy's goes too")
        assertTrue(CalendarNotes.events(all.map { it.copy(deletedAt = 5) }).isEmpty(), "Trash is not on the calendar")
        assertTrue(all.map { it.duplicate("Copy") }.all { it.events.isEmpty() && it.calendar == 0 && it.pages.all { page -> page.day == 0 } })
    }

    @Test fun anOlderCopyOfACalendarHidesNothing() {
        val dentist = CalendarEvent("e", day(2027, 1, 10), "Dentist", 540, 60)
        val old = CalendarNotes.save(emptyList(), dentist, ::title).single().let { it.copy(events = it.events.map { event -> event.copy(edited = 1_000) }) }
        val now = CalendarNotes.save(listOf(old), dentist.copy(day = day(2027, 1, 15)), ::title)
        // A restored backup comes first, with new ids and as if it was just changed.
        val restored = CalendarNotes.join(listOf(old.copy(id = "0", updatedAt = Long.MAX_VALUE, pages = old.pages.map { it.copy(id = "old") })), now)
        assertEquals(day(2027, 1, 15), CalendarNotes.events(restored).single().day); assertEquals(listOf(0, 2027), restored.map { it.calendar })
        val pages = CalendarNotes.pages(restored).getValue(day(2027, 1, 10))
        assertEquals(listOf(true, false), pages.map { it.own }); assertEquals("old", pages[1].pageId)
        assertEquals(now.single().id, CalendarNotes.openDay(restored, day(2027, 1, 10), ::title).second)
        assertEquals(2027, CalendarNotes.join(listOf(old), listOf(Notebook(title = "Other"))).first().calendar, "The only calendar stays one")
        assertEquals(0, SyncNotes.copy(old, "copy", "Copy").calendar)
    }

    @Test fun ofTwoCalendarsOnePageIsTheDaysOwn() {
        fun calendar(id: String, created: Long) = Notebook(id = id, title = id, calendar = 2027, createdAt = created, pages = listOf(NotebookPage(id = "p$id", day = 20_820)))
        for (notes in listOf(calendar("a", 2), calendar("b", 1)).let { listOf(it, it.reversed()) }) {
            assertEquals(listOf("pb" to true, "pa" to false), CalendarNotes.pages(notes).getValue(20_820).map { it.pageId to it.own })
            assertEquals("b", CalendarNotes.openDay(notes, 20_820, ::title).second)
        }
    }

    @Test fun anyPageCanStandOnADay() {
        val note = Notebook(title = "Trip", pages = listOf(NotebookPage(id = "a"), NotebookPage(id = "b")))
        val marked = CalendarNotes.mark(note, "b", 20_800)
        assertEquals("b", CalendarNotes.pages(listOf(marked)).getValue(20_800).single().pageId)
        assertTrue(CalendarNotes.pages(listOf(CalendarNotes.mark(marked, "b", 0))).isEmpty())
    }

    @Test fun theCalendarIsStoredOnlyWhereThereIsOne() {
        val plain = NotebookJson.notebook(Notebook(title = "Plain"))
        listOf("\"day\"", "calendar", "events").forEach { assertFalse(it in plain, it) }
        val note = Notebook(title = "Calendar 2027", calendar = 2027, pages = listOf(NotebookPage(day = 20_819)), events = listOf(
            CalendarEvent("e1", 20_819, "Birthday \"J\"", repeat = CalendarEvent.YEAR), CalendarEvent("e2", 20_820, "TV", 23 * 60, 0)))
        val read = NotebookJsonReader().readNote(NotebookJsonReader().metadata(NotebookJson.notebook(note)))
        assertEquals(note.events, read.events); assertEquals(2027, read.calendar); assertEquals(20_819, read.pages.single().day)
        val damaged = NotebookJsonReader().readNote(NotebookJsonReader().metadata(
            """{"id":"n","title":"t","calendar":"x","events":[7,{"id":"a","day":-4},{"id":"b","day":9,"minute":9999,"remind":-7,"repeat":"never","title":"ok"}],"pages":[{"id":"p","day":-1}],"version":2}"""))
        assertEquals(listOf(CalendarEvent("b", 9, "ok")), damaged.events); assertEquals(0, damaged.calendar); assertEquals(0, damaged.pages.single().day)
    }

    @Test fun whatWasLeftUndoneIsStillToDoToday() {
        val late = CalendarEvent("late", 100, "Late", todo = true); val old = CalendarEvent("old", 100, "Old", todo = true, doneOn = 103)
        val now = CalendarEvent("now", 105, "Now", todo = true); val event = CalendarEvent("event", 105, "Class")
        val all = listOf(now, old, event, late)
        assertEquals(listOf("late", "now"), CalendarNotes.todos(all, 105, 105).map { it.id })
        // On its own day it is seen too, and another day has only its own.
        assertEquals(listOf("late", "old"), CalendarNotes.todos(all, 100, 105).map { it.id })
        assertEquals(emptyList(), CalendarNotes.todos(all, 106, 105).map { it.id })
        // Done late, it is on the day it was due and on the day it was done.
        assertEquals(listOf("old"), CalendarNotes.todos(all, 103, 105).map { it.id })
        // Ticked by mistake and taken back, it is due when it was.
        val ticked = CalendarNotes.ticked(late, true, 105); assertTrue(ticked.done); assertEquals(100, ticked.day)
        assertEquals(late, CalendarNotes.ticked(ticked, false, 105))
        assertEquals(now, CalendarNotes.ticked(CalendarNotes.ticked(now, true, 105), false, 105))
    }
}
