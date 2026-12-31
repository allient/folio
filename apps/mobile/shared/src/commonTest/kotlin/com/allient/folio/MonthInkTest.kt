package com.allient.folio

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MonthInkTest {
    private fun title(year: Int) = "Calendar $year"
    /** January 2027 with weeks from Monday: 28 December to 31 January. */
    private val start = CalendarDays.weekStart(CalendarDays.of(2027, 1, 1), 0)
    private val upright = MonthSquares(start, 5, .7f)
    private fun day(month: Int, day: Int, year: Int = 2027) = CalendarDays.of(year, month, day)
    /** A line in the square of [on], from ([x], [y]) in fractions of it. */
    private fun line(squares: MonthSquares, on: Int, id: String, x: Float = .3f, y: Float = .5f, color: Int = 0xFF232927.toInt()): InkStroke {
        val at = on - squares.start
        return InkStroke("Pen", color, 2f, List(3) { InkPoint((at % 7 + x + it * .1f) / 7, (at / 7 + y + it * .1f) / squares.weeks, .5f, it * 10L) }, id = id)
    }
    private fun same(a: InkStroke, b: InkStroke) = assertTrue(a.points.zip(b.points).all { (p, q) -> abs(p.x - q.x) < 1e-4 && abs(p.y - q.y) < 1e-4 } && abs(a.width - b.width) < 1e-3, "$a\n$b")

    @Test fun aStrokeGoesToThePageOfItsMonthAndComesBackWhereItWas() {
        val here = line(upright, day(1, 13), "a"); val before = line(upright, day(12, 29, 2026), "b")
        val (notes, shown) = MonthInk.write(emptyList(), upright, emptyList(), listOf(here, before), 0, ::title)
        assertEquals(mapOf(2027 to "month-2027-01-1", 2026 to "month-2026-12-1"), notes.associate { it.calendar to it.pages.single().template })
        assertSame(here, shown[0].shown)
        val read = MonthInk.read(notes, upright)
        assertEquals(mapOf("a" to day(1, 13), "b" to day(12, 29, 2026)), read.associate { it.kept.id to it.day })
        same(here, read.single { it.kept.id == "a" }.shown); same(before, read.single { it.kept.id == "b" }.shown)
        assertSame(shown[0], MonthInk.read(notes, upright, shown).single { it.kept.id == "a" }, "not built again")
        // On the page it lies in the square of the 13th.
        val sheet = MonthSheet(2027, 1, 0); val at = read.single { it.kept.id == "a" }.kept.points[0]; val square = day(1, 13) - sheet.start
        assertEquals(square % 7, ((at.x - MonthSheet.LEFT) / MonthSheet.COLUMN).toInt()); assertEquals(square / 7, ((at.y - MonthSheet.TOP) / MonthSheet.ROW).toInt())
    }

    @Test fun itStaysOnItsDayWhenTheWeekBeginsOnAnotherOne() {
        val notes = MonthInk.write(emptyList(), upright, emptyList(), listOf(line(upright, day(1, 10), "sunday")), 0, ::title).first
        val sunday = MonthSquares(CalendarDays.weekStart(day(1, 1), 6), 6, .7f)
        val read = MonthInk.read(notes, sunday).single()
        assertEquals(day(1, 10), read.day); same(line(sunday, day(1, 10), "sunday"), read.shown)
        // More of it goes on the same sheet.
        val more = MonthInk.write(notes, sunday, listOf(read), listOf(read.shown, line(sunday, day(1, 11), "more")), 6, ::title).first
        assertEquals(listOf("sunday", "more"), more.single().pages.single().strokes.map { it.id }); assertEquals("month-2027-01-1", more.single().pages.single().template)
    }

    @Test fun aLowerSquareShowsAllOfItAndWritingThereDoesNotMoveIt() {
        val tall = MonthSquares(start, 5, 1.2f); val low = MonthSquares(start, 5, .6f)
        var (notes, _) = MonthInk.write(emptyList(), tall, emptyList(), listOf(line(tall, day(1, 13), "deep", y = .9f)), 0, ::title)
        val read = MonthInk.read(notes, low); val row = (day(1, 13) - start) / 7
        assertTrue(read.single().shown.points[0].y * 5 <= row + 1.0001f, "in its square")
        val new = line(low, day(1, 13), "new", x = .7f, y = .8f)
        val (more, shown) = MonthInk.write(notes, low, read, listOf(read.single().shown, new), 0, ::title); notes = more
        val again = MonthInk.read(notes, low)
        same(new, again.single { it.kept.id == "new" }.shown); assertSame(read.single().kept, again.single { it.kept.id == "deep" }.kept)
        assertEquals(2, MonthInk.read(notes, low, shown).size); assertTrue(again.all { it.day == day(1, 13) })
    }

    @Test fun erasingTakesOnlyThatStrokeAndKeepsTheRestAsItWas() {
        val (notes, shown) = MonthInk.write(emptyList(), upright, emptyList(), listOf(line(upright, day(1, 13), "a"), line(upright, day(1, 14), "b")), 0, ::title)
        val (after, left) = MonthInk.write(notes, upright, shown, listOf(shown[1].shown), 0, ::title)
        assertSame(notes.single().pages.single().strokes[1], after.single().pages.single().strokes.single()); assertSame(shown[1], left.single())
        val (same, _) = MonthInk.write(notes, upright, shown, shown.map { it.shown }, 0, ::title)
        assertSame(notes, same)
    }

    @Test fun blackInkIsLightOnADarkGroundAndKeptBlack() {
        val dark = upright.copy(dark = true)
        val notes = MonthInk.write(emptyList(), dark, emptyList(), listOf(line(dark, day(1, 13), "a", color = PagePaper.LIGHT_INK), line(dark, day(1, 13), "red", color = 0xFFCC0000.toInt())), 0, ::title).first
        assertEquals(listOf(0xFF232927.toInt(), 0xFFCC0000.toInt()), notes.single().pages.single().strokes.map { it.color })
        assertEquals(listOf(PagePaper.LIGHT_INK, 0xFFCC0000.toInt()), MonthInk.read(notes, dark).map { it.shown.color }); assertEquals(0xFF232927.toInt(), MonthInk.read(notes, upright)[0].shown.color)
    }

    @Test fun theSheetStandsBeforeTheDaysOfItsMonth() {
        var notes = CalendarNotes.openDay(emptyList(), day(1, 1), ::title).first
        notes = CalendarNotes.openDay(notes, day(2, 1), ::title).first
        val february = MonthSquares(CalendarDays.weekStart(day(2, 1), 0), 4, .7f)
        notes = MonthInk.write(notes, february, emptyList(), listOf(line(february, day(2, 3), "a")), 0, ::title).first
        notes = MonthInk.write(notes, upright, emptyList(), listOf(line(upright, day(1, 3), "b")), 0, ::title).first
        notes = CalendarNotes.openDay(notes, day(1, 20), ::title).first
        assertEquals(listOf("month-2027-01-1", day(1, 1), day(1, 20), "month-2027-02-1", day(2, 1)), notes.single().pages.map { if (it.day > 0) it.day else it.template })
        assertTrue(CalendarNotes.pages(notes).values.flatten().none { it.written }, "a sheet is of no one day")
    }

    @Test fun whatIsWrittenOnThePageItselfShowsToo() {
        val top = InkStroke("Pen", 0, 2f, listOf(InkPoint(.5f, .05f, .5f)))
        val page = NotebookPage(template = "month-2027-01-1", strokes = listOf(top, top.copy(id = "in", points = listOf(InkPoint(.5f, .2f, .5f)))))
        assertEquals(listOf("in"), MonthInk.read(listOf(Notebook(title = "C", calendar = 2027, pages = listOf(page))), upright).map { it.kept.id })
    }

    @Test fun onlyRealMonthsAreSheets() {
        assertEquals(MonthSheet(2027, 1, 6), MonthSheet.of("month-2027-01-7"))
        for (id in listOf("month-2027-13-1", "month-2027-01-8", "month-1960-01-1", "monthly", "month-2027-01")) assertNull(MonthSheet.of(id), id)
    }

    @Test fun theDayUnderAPoint() {
        assertEquals(start, MonthInk.dayAt(upright, 0f, 0f)); assertEquals(start + 34, MonthInk.dayAt(upright, 1f, 1f)); assertEquals(start + 8, MonthInk.dayAt(upright, .2f, .3f))
    }
}
