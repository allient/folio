package com.allient.folio

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HourInkTest {
    private val thursday = CalendarDays.of(2026, 12, 31)
    private val monday = thursday - 3
    private fun title(year: Int) = "Calendar $year"
    /** A mark on the hours of [squares]: [day] at hour [hour], from [from] to [to] hours into the day's width. */
    private fun mark(squares: HourSquares, day: Int, hour: Float, from: Float = .2f, to: Float = 1f) = InkStroke(brush = "Pen", color = 0xFF232927.toInt(), width = 2f, points = List(9) { step ->
        InkPoint(((day - squares.start) * squares.wide + from + (to - from) * step / 8) / squares.across, (hour + step % 2 * .2f) / (squares.across * 1.6f), .5f)
    })
    private fun near(a: Float, b: Float) = assertTrue(abs(a - b) < .002f, "$a is not $b")
    private fun hour(stroke: HourStroke, squares: HourSquares) = stroke.shown.points[0].y * squares.across * 1.6f

    @Test fun theSheetIsToldByItsTemplate() {
        assertEquals("week-2026-12-28", WeekSheet.on(thursday).id)
        assertEquals(WeekSheet(monday), WeekSheet.of("week-2026-12-28"))
        assertEquals(null, WeekSheet.of("week-2026-12-29"), "not a Monday"); assertEquals(null, WeekSheet.of("week-2026-02-31")); assertEquals(null, WeekSheet.of("weekly"))
    }

    @Test fun whatIsWrittenOnADayIsAtItsHourInTheWeekAndOnAnyScreen() {
        val one = HourSquares(thursday, 1, 1.8f)
        val (notes, now) = HourInk.write(emptyList(), one, emptyList(), listOf(mark(one, thursday, 15f)), ::title)
        assertEquals(thursday, now.single().day); assertEquals(2026, notes.single().calendar)
        assertEquals(now.single().kept, HourInk.read(notes, one).single().kept)
        near(now.single().shown.points[4].x, HourInk.read(notes, one).single().shown.points[4].x)
        for (squares in listOf(HourSquares(monday, 7, 1.7f), HourSquares(monday - 1, 7, 3.4f), HourSquares(thursday, 1, 5f))) {
            val stroke = HourInk.read(notes, squares).single()
            assertEquals(thursday, stroke.day); near(15f, hour(stroke, squares))
            assertEquals(thursday to 15 * 60, squares.at(stroke.shown.points[0].x, stroke.shown.points[0].y + .0001f).let { it.first to it.second / 60 * 60 })
        }
        assertTrue(HourInk.read(notes, HourSquares(thursday + 1, 1, 1.8f)).isEmpty())
    }

    @Test fun aNarrowDayShowsAllOfWhatIsWrittenOnIt() {
        val broad = HourSquares(thursday, 1, 2.2f); val narrow = HourSquares(monday, 7, 1.2f)
        val notes = HourInk.write(emptyList(), broad, emptyList(), listOf(mark(broad, thursday, 9f, to = 2.1f)), ::title).first
        val end = HourInk.read(notes, narrow).single().shown.points.maxOf { it.x } * narrow.across
        assertTrue(end <= 4 * 1.2f + .001f, "it ends at $end, on its own day")
    }

    @Test fun inkStaysOnTheHours() {
        val one = HourSquares(thursday, 1, 1.8f)
        val notes = HourInk.write(emptyList(), one, emptyList(), listOf(mark(one, thursday, 23.9f, to = 6f)), ::title).first
        val stroke = HourInk.read(notes, one).single().shown
        assertTrue(stroke.points.all { it.x * one.across <= 1.801f && it.y * one.across * 1.6f <= 24.001f })
    }

    @Test fun aLineOverTwoSheetsKeepsBothItsParts() {
        // Weeks from Sunday: the first day is on the sheet of the week before.
        val week = HourSquares(monday - 1, 7, 1.7f); val line = mark(week, monday - 1, 10f, to = 6f)
        val (notes, now) = HourInk.write(emptyList(), week, emptyList(), listOf(line), ::title)
        assertEquals(listOf(monday - 1, monday), now.map { it.day }); assertEquals(setOf(monday - 1, monday), HourInk.days(notes)); assertTrue(MonthInk.days(notes).isEmpty())
        near(line.points.last().x, HourInk.read(notes, week).maxOf { it.shown.points.last().x })
    }

    @Test fun erasingTakesOnlyThatStrokeAndAnotherWriteChangesNothingElse() {
        val week = HourSquares(monday, 7, 1.7f); val a = mark(week, monday, 8f); val b = mark(week, thursday, 9f)
        val (notes, now) = HourInk.write(emptyList(), week, emptyList(), listOf(a, b), ::title)
        val (next, left) = HourInk.write(notes, week, now, listOf(now[1].shown), ::title)
        assertEquals(listOf(b.id), left.map { it.kept.id }); assertEquals(listOf(b.id), next.single().pages.flatMap { it.strokes }.map { it.id })
        assertTrue(HourInk.write(next, week, left, left.map { it.shown }, ::title).first === next)
    }

    @Test fun aTapFindsTheLineWrittenThereOnly() {
        val one = HourSquares(thursday, 1, 2f)
        val notes = HourInk.write(emptyList(), one, emptyList(), listOf(mark(one, thursday, 9f), mark(one, thursday, 9.1f, from = 1.1f, to = 1.6f), mark(one, thursday, 12f)), ::title).first
        assertEquals(2, HourInk.near(notes, thursday, 9 * 60).size); assertEquals(1, HourInk.near(notes, thursday, 12 * 60).size)
        assertEquals(9 * 60, HourInk.begins(HourInk.near(notes, thursday, 9 * 60 + 10)))
        val all = HourMarks(HourInk.read(notes, one))
        assertTrue(all.written(thursday, 9 * 60, 10 * 60)); assertTrue(!all.written(thursday, 10 * 60, 11 * 60)); assertTrue(!all.written(monday, 9 * 60, 10 * 60))
        assertTrue(HourInk.near(notes, thursday, 16 * 60).isEmpty()); assertTrue(HourInk.near(notes, monday, 9 * 60).isEmpty())
    }

    /** A line on [day] from ([x], [from]) to ([to], [until]), in hours. */
    private fun line(squares: HourSquares, day: Int, x: Float, from: Float, to: Float, until: Float) = InkStroke("Pen", 0xFF232927.toInt(), 2f, List(5) { i -> val f = i / 4f
        InkPoint(((day - squares.start) * squares.wide + x + (to - x) * f) / squares.across, (from + (until - from) * f) / squares.down, .5f) })
    private fun strokes(notes: List<Notebook>) = notes.flatMap { it.pages }.flatMap { page -> page.strokes.map { it.id to (page.id to it) } }.toMap()
    private fun event(id: String, day: Int, minute: Int, length: Int = 60, repeat: String = "") = CalendarEvent(id, day, id, minute, length = length, repeat = repeat)

    @Test fun anEventTakesItsWritingAlongAndUndoGivesItBackPointByPoint() {
        val week = HourSquares(monday, 7, 1.7f)
        // An ordinary word, a line on over two days, one longer than the event, and one near its end.
        for (mine in listOf(line(week, thursday, .2f, 9.3f, 1.2f, 9.4f), line(week, thursday, .2f, 9.3f, 3.2f, 9.5f), line(week, thursday, .2f, 9.1f, .4f, 10.8f), line(week, thursday, .2f, 9.8f, 1f, 9.95f))) {
            val before = event("Walk", thursday, 9 * 60); val other = line(week, thursday, .2f, 13f, 1f, 13.2f)
            val had = HourInk.write(CalendarNotes.save(emptyList(), before, ::title), week, emptyList(), listOf(mine, other), ::title).first
            val ink = HourMarks(HourInk.read(had, week)).on(thursday, 9 * 60, 10 * 60); assertEquals(setOf(mine.id), ink)
            for ((to, minute) in listOf(thursday to 11 * 60, monday to 9 * 60, thursday + 9 to 20 * 60, thursday to 23 * 60, thursday - 200 to 0)) {
                val then = HourInk.drag(had, before, before.copy(day = to, minute = minute), thursday, to, ink, ::title); val moved = strokes(then)
                val sheet = WeekSheet.on(to); val at = moved.getValue(mine.id).second.points
                assertEquals(to, sheet.start + ((at[0].x - WeekSheet.LEFT) / WeekSheet.COLUMN).toInt())
                assertTrue(at.all { it.y >= WeekSheet.TOP - 1e-4 && it.y <= WeekSheet.TOP + 24 * WeekSheet.HOUR + 1e-4 }, "on the hours of its day")
                near(at.last().y - at[0].y, strokes(had).getValue(mine.id).second.points.let { it.last().y - it[0].y })
                assertTrue(strokes(had).getValue(other.id).second === moved.getValue(other.id).second)
                // Undo, after something else was written and the event was renamed.
                val since = HourInk.write(then, week, HourInk.read(then, week), HourInk.read(then, week).map { it.shown } + line(week, monday, .2f, 5f, 1f, 5.2f), ::title).first.let { CalendarNotes.save(it, CalendarNotes.events(it).single().copy(title = "Run"), ::title) }
                val back = HourInk.undrag(since, had, then, before, ::title)
                assertEquals(strokes(had).getValue(mine.id), strokes(back).getValue(mine.id)); assertEquals(3, strokes(back).size)
                fun order(notes: List<Notebook>) = strokes(notes).values.filter { it.second.id == mine.id || it.second.id == other.id }.map { it.second.id }
                assertEquals(order(had), order(back))
                assertEquals(Triple("Run", thursday, 9 * 60), CalendarNotes.events(back).single().let { Triple(it.title, it.day, it.minute) })
            }
        }
    }

    @Test fun onlyItsOwnWritingGoesWithAnEvent() {
        val one = HourSquares(thursday, 1, 4f); val a = line(one, thursday, .2f, 9.3f, 1.5f, 9.4f); val b = line(one, thursday, 2.3f, 9.3f, 3.5f, 9.4f)
        val marks = HourMarks(HourInk.read(HourInk.write(emptyList(), one, emptyList(), listOf(a, b), ::title).first, one))
        assertEquals(setOf(a.id), marks.on(thursday, 9 * 60, 10 * 60, 0f, .5f)); assertEquals(setOf(b.id), marks.on(thursday, 9 * 60, 10 * 60, .5f, 1f)); assertEquals(setOf(a.id, b.id), marks.on(thursday, 9 * 60, 10 * 60))
        val mark = HourMarks(HourInk.read(HourInk.write(emptyList(), one, emptyList(), listOf(a.copy(brush = "Highlighter")), ::title).first, one)); assertTrue(!mark.written(thursday, 9 * 60, 10 * 60))
    }

    @Test fun anEventThatRepeatsTakesTheWritingOfAllItsDays() {
        val week = HourSquares(monday, 7, 1.7f); val before = event("Walk", monday, 9 * 60, repeat = CalendarEvent.DAY)
        val lines = List(3) { line(week, monday + it, .2f, 9.3f, 1.2f, 9.4f) }
        // On Wednesday something else is at that time: it could be about that.
        val had = HourInk.write(CalendarNotes.save(CalendarNotes.save(emptyList(), before, ::title), event("Dentist", monday + 2, 9 * 60 + 30), ::title), week, emptyList(), lines, ::title).first
        val then = HourInk.drag(had, before, before.copy(minute = 11 * 60), monday, monday, setOf(lines[0].id), ::title)
        val at = HourInk.read(then, week).associate { it.day - monday to hour(it, week) }; near(11.3f, at.getValue(0)); near(11.3f, at.getValue(1)); near(9.3f, at.getValue(2))
        assertEquals(strokes(had), strokes(HourInk.undrag(then, had, then, before, ::title)))
    }

    @Test fun aTapBesideWritingIsNotOnIt() {
        val one = HourSquares(thursday, 1, 2f); val notes = HourInk.write(emptyList(), one, emptyList(), listOf(line(one, thursday, .2f, 9.4f, 1.2f, 9.85f), line(one, thursday, .2f, 11.8f, 1.2f, 11.98f)), ::title).first
        assertTrue(HourInk.near(notes, thursday, 10 * 60 + 5).isEmpty()); assertEquals(1, HourInk.near(notes, thursday, 9 * 60 + 40).size); assertEquals(1, HourInk.near(notes, thursday, 11 * 60 + 52).size)
    }

    @Test fun blackInkIsLightInTheDarkAndKeptBlack() {
        val dark = HourSquares(thursday, 1, 1.8f, dark = true); val light = mark(dark, thursday, 9f).copy(color = PagePaper.LIGHT_INK)
        val notes = HourInk.write(emptyList(), dark, emptyList(), listOf(light), ::title).first
        assertEquals(0xFF232927.toInt(), notes.single().pages.flatMap { it.strokes }.single().color)
        assertEquals(PagePaper.LIGHT_INK, HourInk.read(notes, dark).single().shown.color)
    }
}
