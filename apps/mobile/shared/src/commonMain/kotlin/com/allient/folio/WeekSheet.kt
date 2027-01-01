package com.allient.folio

/**
 * The page the hours of a week are written on with the pen: seven days from the Monday [start], each with its 24 hours.
 * Like the [MonthSheet] it is told by its template ([id]) and is a page of the year's notebook. It always begins on a
 * Monday; the calendar shows the days in the order the person chose.
 */
data class WeekSheet(val start: Int) {
    val id get() = CalendarDays.date(start).let { "week-${it.year}-${two(it.month)}-${two(it.day)}" }

    companion object {
        const val LEFT = .04f; const val COLUMN = .92f / 7; const val TOP = .1f; const val HOUR = .86f / 24
        const val ASPECT = 1.6f
        private val ID = Regex("week-(\\d{4})-(\\d{2})-(\\d{2})")
        private fun two(number: Int) = number.toString().padStart(2, '0')

        /** The sheet [day] is on. */
        fun on(day: Int) = WeekSheet(CalendarDays.weekStart(day, 0))
        fun of(template: String): WeekSheet? = ID.matchEntire(template)?.destructured?.let { (year, month, date) ->
            if (month.toInt() !in 1..12 || year.toInt() !in 1970..2199 || date.toInt() !in 1..31) return null
            WeekSheet(CalendarDays.of(year.toInt(), month.toInt(), date.toInt())).takeIf { it.id == template && CalendarDays.weekday(it.start) == 0 }
        }
    }

    internal fun draw(canvas: PageCanvas, w: Float, h: Float, paint: PagePaint, ink: Int, rule: Int) {
        val left = LEFT * w; val right = left + 7 * COLUMN * w; val top = TOP * h
        for (hour in 0..24) canvas.drawLine(left, top + hour * HOUR * h, right, top + hour * HOUR * h, paint)
        for (column in 0..7) canvas.drawLine(left + column * COLUMN * w, top, left + column * COLUMN * w, top + 24 * HOUR * h, paint)
        paint.style = PaintStyle.FILL; paint.textAlign = PaintAlign.CENTER; paint.color = ink; paint.textSize = w * .016f
        // Numbers only, so there is nothing to translate.
        for (column in 0 until 7) canvas.drawText(CalendarDays.date(start + column).let { "${it.year}-${two(it.month)}-${two(it.day)}" }, left + (column + .5f) * COLUMN * w, top - w * .012f, paint)
        paint.color = rule; paint.textSize = w * .013f
        for (hour in 1..23) canvas.drawText(hour.toString(), left * .55f, top + hour * HOUR * h + w * .005f, paint)
        paint.textAlign = PaintAlign.LEFT
    }
}

/**
 * The hours of [count] days from [start] on the screen, a day [wide] hours wide. Ink is laid out on a surface of the shape
 * of a page, [across] hours wide, that covers them. [dark]: on a dark ground, where Folio's black inks are shown light.
 */
data class HourSquares(val start: Int, val count: Int, val wide: Float, val dark: Boolean = false) {
    val across get() = maxOf(24 / WeekSheet.ASPECT, count * wide)
    internal val down get() = across * WeekSheet.ASPECT
    /** The day and the minute under a point of that surface. */
    fun at(x: Float, y: Float): Pair<Int, Int> = start + (x * across / wide).toInt().coerceIn(0, count - 1) to (y * down * 60).toInt().coerceIn(0, DayHours.MINUTES - 1)
}

/** A stroke of a [WeekSheet] ([kept], on page [pageId]) as it is [shown] over [squares], on [day]. */
class HourStroke(val pageId: String, val day: Int, val kept: InkStroke, val shown: InkStroke, internal val squeeze: Float, internal val squares: HourSquares, internal val locked: Boolean = false)

/** What is written on the hours, as it is seen there. A part of a day is from [left] to [right] of its width: events at the same time stand side by side. */
class HourMarks(private val strokes: List<HourStroke>) {
    private fun part(stroke: HourStroke): Float {
        val squares = stroke.squares; fun at(x: Float) = (x * squares.across - (stroke.day - squares.start) * squares.wide) / squares.wide
        // A line drawn on over other days is where it begins.
        return at((stroke.shown.bounds.left + stroke.shown.bounds.right) / 2).let { if (it < 1) it else at(stroke.shown.points[0].x) }.coerceIn(0f, .999f)
    }
    private fun of(day: Int, left: Float, right: Float) = strokes.filter { it.day == day && part(it).let { at -> at >= left && at < right } }

    /** The ids of what lies mostly there between two minutes of [day]. What is on a locked layer stays where it is. */
    fun on(day: Int, from: Int, to: Int, left: Float = 0f, right: Float = 1f): Set<String> =
        of(day, left, right).filter { !it.locked && HourInk.minute((it.kept.bounds.top + it.kept.bounds.bottom) / 2) in from until to }.mapTo(HashSet()) { it.kept.id }

    /** Whether there is writing there; a highlighter only marks what is. */
    fun written(day: Int, from: Int, to: Int, left: Float = 0f, right: Float = 1f): Boolean =
        of(day, left, right).any { stroke -> stroke.kept.brush != "Highlighter" && stroke.kept.brush != "Marker" && HourInk.minutes(stroke.kept).let { it.first < to && it.last > from } }
}

/**
 * The pen on the hours. A stroke belongs to the day it begins on and stays at its hour whatever the size of the screen.
 * An hour measures both ways, so writing keeps its shape; a day narrower than what is written on it shows it narrower.
 */
object HourInk {
    private const val HOUR_ACROSS = WeekSheet.HOUR * WeekSheet.ASPECT
    /** The width of a sheet's day, in hours. */
    private const val WIDEST = WeekSheet.COLUMN / HOUR_ACROSS

    /** What is left free beside writing that fills its day, in hours: the pen has a width. */
    private const val EDGE = .04f

    private fun sheets(notebooks: List<Notebook>, sheet: WeekSheet): List<NotebookPage> =
        CalendarNotes.calendars(notebooks, CalendarDays.date(sheet.start).year).flatMap { note -> note.pages.filter { it.template == sheet.id } }

    private fun squeeze(wide: Float, widest: Float) = if (wide > WIDEST) wide / WIDEST else if (widest + EDGE > wide) wide / (widest + EDGE) else 1f

    private class Spot(val stroke: InkStroke, val column: Int, val day: Int) {
        private fun hours(x: Float) = (x - WeekSheet.LEFT - column * WeekSheet.COLUMN) / HOUR_ACROSS
        /** How far it reaches on its day; a line drawn on over other days is meant to. */
        val reach = hours(stroke.bounds.right).let { if (it <= WIDEST) it else hours(stroke.points[0].x) }
    }

    /** The strokes on the days of [squares]. Those of [before] that are the same are given again as they are. */
    fun read(notebooks: List<Notebook>, squares: HourSquares, before: List<HourStroke> = emptyList()): List<HourStroke> {
        val days = squares.start until squares.start + squares.count
        val known = before.associateBy { it.kept.id }
        return days.map(WeekSheet::on).distinct().flatMap { sheet -> sheets(notebooks, sheet).flatMap { page ->
            val hidden = page.layers.filterNot { it.visible }.mapTo(HashSet()) { it.id }; val locked = page.layers.filter { it.locked }.mapTo(HashSet()) { it.id }
            val spots = page.strokes.mapNotNull { stroke ->
                val at = stroke.points.firstOrNull() ?: return@mapNotNull null
                // What is over the hours is of the page alone.
                if (at.y < WeekSheet.TOP || stroke.layerId in hidden) return@mapNotNull null
                val column = ((at.x - WeekSheet.LEFT) / WeekSheet.COLUMN).toInt().coerceIn(0, 6)
                Spot(stroke, column, sheet.start + column).takeIf { it.day in days }
            }
            val widest = spots.groupBy { it.day }.mapValues { (_, all) -> all.maxOf { it.reach } }
            spots.map { spot ->
                val stroke = spot.stroke; val squeeze = squeeze(squares.wide, widest.getValue(spot.day))
                known[stroke.id]?.takeIf { it.kept === stroke && it.pageId == page.id && it.squeeze == squeeze && it.squares == squares && it.locked == (stroke.layerId in locked) }
                    ?: HourStroke(page.id, spot.day, stroke, shown(spot, squares, squeeze), squeeze, squares, stroke.layerId in locked)
            }
        } }.distinctBy { it.kept.id }
    }

    private fun shown(spot: Spot, squares: HourSquares, squeeze: Float): InkStroke = spot.stroke.copy(layerId = MonthInk.LAYER, width = spot.stroke.width / (HOUR_ACROSS * squares.across), color = MonthInk.shownColour(spot.stroke.color, squares.dark), points = spot.stroke.points.map {
        val x = (it.x - WeekSheet.LEFT - spot.column * WeekSheet.COLUMN) / HOUR_ACROSS
        it.copy(x = ((spot.day - squares.start) * squares.wide + x * squeeze) / squares.across, y = (it.y - WeekSheet.TOP) / WeekSheet.HOUR / squares.down)
    })

    /** [notebooks] once the strokes [before] over the hours became [after], and the strokes to show then. [title] names a new calendar. */
    fun write(notebooks: List<Notebook>, squares: HourSquares, before: List<HourStroke>, after: List<InkStroke>, title: (Int) -> String): Pair<List<Notebook>, List<HourStroke>> {
        val known = before.associateBy { it.kept.id }; val left = after.mapTo(HashSet()) { it.id }
        var notes = notebooks
        for ((page, strokes) in before.filter { it.kept.id !in left && !it.locked }.groupBy { it.pageId }) { val ids = strokes.mapTo(HashSet()) { it.kept.id }; notes = MonthInk.put(notes, page) { all -> all.filter { it.id !in ids } } }
        val squeezes = before.associate { it.day to it.squeeze }
        val right = squares.count * squares.wide / squares.across; val bottom = 24 / squares.down
        fun put(stroke: InkStroke): List<HourStroke> {
            val at = stroke.points.firstOrNull() ?: return emptyList()
            val day = squares.at(at.x, at.y).first.takeIf { it in CalendarDays.RANGE } ?: return emptyList()
            val sheet = WeekSheet.on(day); val column = day - sheet.start; val squeeze = squeezes[day] ?: squeeze(squares.wide, 0f)
            fun x(point: InkPoint) = WeekSheet.LEFT + column * WeekSheet.COLUMN + (point.x * squares.across - (day - squares.start) * squares.wide) / squeeze * HOUR_ACROSS
            fun off(point: InkPoint) = x(point) !in -.0001f..1.0001f
            // What runs off its week goes on as another stroke, on the days it is on.
            if (stroke.points.any(::off)) {
                val close = MonthInk.close(stroke.points, squares.across / squares.wide, squares.down); val out = close.indexOfFirst(::off)
                if (out > 0 && squares.at(close[out].x, close[out].y).first != day) return put(stroke.copy(points = close.take(out))) + put(stroke.copy(id = newId(), points = close.drop(out)))
            }
            val (made, page) = open(notes, sheet, title)
            val kept = stroke.copy(layerId = (page.layers.lastOrNull { it.visible && !it.locked } ?: page.layers.last()).id, width = stroke.width * HOUR_ACROSS * squares.across, color = MonthInk.keptColour(stroke.color, squares.dark),
                points = stroke.points.map { it.copy(x = x(it).coerceIn(0f, 1f), y = WeekSheet.TOP + it.y * squares.down * WeekSheet.HOUR) })
            notes = MonthInk.put(made, page.id) { it + kept }
            return listOf(HourStroke(page.id, day, kept, stroke, squeeze, squares))
        }
        // Ink stays on the hours: the surface under it goes on below and beside them.
        fun inside(stroke: InkStroke) = if (stroke.points.all { it.x <= right && it.y <= bottom }) stroke else stroke.copy(points = stroke.points.map { it.copy(x = it.x.coerceAtMost(right), y = it.y.coerceAtMost(bottom)) })
        val shown = before.filter { it.locked && it.kept.id !in left } + after.flatMap { stroke -> known[stroke.id]?.let(::listOf) ?: put(inside(stroke)) }
        return notes to shown
    }

    /** The ids of what belongs to [event] on [day], where nobody sees it on the hours; none where another event has the same time, for it could be of that one. */
    private fun of(notebooks: List<Notebook>, event: CalendarEvent, day: Int): Set<String> {
        fun until(one: CalendarEvent) = one.minute + maxOf(one.length, 30)
        if (event.minute < 0 || CalendarNotes.on(CalendarNotes.events(notebooks), day).any { it.id != event.id && !it.done && it.minute in 0 until until(event) && until(it) > event.minute }) return emptySet()
        return HourMarks(read(notebooks, HourSquares(day, 1, WIDEST))).on(day, event.minute, until(event))
    }

    /**
     * [notebooks] once event [before] was dragged from day [from] to [to] and became [after]. What is written on it goes along:
     * [ink] where it was seen on the hours. An event that repeats takes the writing of all its days.
     */
    fun drag(notebooks: List<Notebook>, before: CalendarEvent, after: CalendarEvent, from: Int, to: Int, ink: Set<String>?, title: (Int) -> String): List<Notebook> {
        val by = after.minute - before.minute
        var notes = move(CalendarNotes.save(notebooks, after, title), ink ?: of(notebooks, before, from), from, to, by, title)
        if (before.repeat.isNotEmpty() && by != 0) for (day in days(notebooks) - from) if (before.occursOn(day)) notes = move(notes, of(notebooks, before, day), day, day, by, title)
        return notes
    }

    /** [notebooks] with the drag taken back that made [then] of [had]: the event at its time and its writing as it was, point by point. What was changed or erased since stays so. */
    fun undrag(notebooks: List<Notebook>, had: List<Notebook>, then: List<Notebook>, before: CalendarEvent, title: (Int) -> String): List<Notebook> {
        val event = CalendarNotes.events(notebooks).firstOrNull { it.id == before.id } ?: return notebooks
        var notes = CalendarNotes.save(notebooks, event.copy(day = before.day, minute = before.minute), title)
        fun strokes(all: List<Notebook>) = all.filter { it.calendar > 0 }.flatMap { it.pages }.filter { WeekSheet.of(it.template) != null }.flatMap { page -> page.strokes.map { it.id to (page.id to it) } }.toMap()
        val were = strokes(had); val are = strokes(notes)
        // Only what the drag moved, and is still there.
        val moved = strokes(then).filter { (id, at) -> were[id]?.let { it.second !== at.second } == true && id in are }.keys
        // Where it did not leave its page it keeps its place among the others; else it goes in where it was.
        val (here, away) = moved.partition { are.getValue(it).first == were.getValue(it).first }.let { (a, b) -> a.toSet() to b.toSet() }
        for (page in moved.mapTo(HashSet()) { are.getValue(it).first }) notes = MonthInk.put(notes, page) { all -> all.mapNotNull { if (it.id in away) null else if (it.id in here) were.getValue(it.id).second else it } }
        for ((page, ids) in away.groupBy { were.getValue(it).first }) {
            val order = had.flatMap { it.pages }.first { it.id == page }.strokes
            notes = MonthInk.put(notes, page) { all -> ArrayList(all).apply { order.forEachIndexed { index, stroke -> if (stroke.id in ids) add(index.coerceAtMost(size), stroke) } } }
        }
        return notes
    }

    /** [notebooks] with the strokes [ids] of day [from] on day [to], [by] minutes later, as one thing that stays on the hours of its day. */
    private fun move(notebooks: List<Notebook>, ids: Set<String>, from: Int, to: Int, by: Int, title: (Int) -> String): List<Notebook> {
        if (ids.isEmpty() || (from == to && by == 0) || to !in CalendarDays.RANGE) return notebooks
        val there = WeekSheet.on(to); val here = WeekSheet.on(from)
        val taken = sheets(notebooks, here).flatMap { page -> page.strokes.filter { it.id in ids } }
        if (taken.isEmpty()) return notebooks
        val across = ((to - there.start) - (from - here.start)) * WeekSheet.COLUMN
        val down = (by / 60f * WeekSheet.HOUR).coerceAtMost(maxOf(0f, WeekSheet.TOP + 24 * WeekSheet.HOUR - taken.maxOf { it.bounds.bottom })).coerceAtLeast(minOf(0f, WeekSheet.TOP - taken.minOf { it.bounds.top }))
        fun InkStroke.moved(layer: String = layerId) = copy(layerId = layer, points = points.map { it.copy(x = (it.x + across).coerceIn(0f, 1f), y = it.y + down) })
        if (here == there) return sheets(notebooks, here).filter { page -> page.strokes.any { it.id in ids } }.fold(notebooks) { all, page -> MonthInk.put(all, page.id) { strokes -> strokes.map { if (it.id in ids) it.moved() else it } } }
        val left = sheets(notebooks, here).filter { page -> page.strokes.any { it.id in ids } }.fold(notebooks) { all, page -> MonthInk.put(all, page.id) { strokes -> strokes.filter { it.id !in ids } } }
        val (made, page) = open(left, there, title)
        val layer = (page.layers.lastOrNull { it.visible && !it.locked } ?: page.layers.last()).id
        return MonthInk.put(made, page.id) { it + taken.map { stroke -> stroke.moved(layer) } }
    }

    /** The days with something written on their hours. */
    fun days(notebooks: List<Notebook>): Set<Int> = notebooks.filter { it.calendar > 0 && it.deletedAt == 0L }.flatMap { it.pages }.flatMapTo(HashSet()) { page ->
        val sheet = WeekSheet.of(page.template) ?: return@flatMapTo emptySet()
        page.strokes.filter { it.points.isNotEmpty() && it.points[0].y >= WeekSheet.TOP }.map { sheet.start + column(it) }
    }

    private fun column(stroke: InkStroke) = ((stroke.points[0].x - WeekSheet.LEFT) / WeekSheet.COLUMN).toInt().coerceIn(0, 6)
    internal fun minute(y: Float) = ((y - WeekSheet.TOP) / WeekSheet.HOUR * 60).toInt().coerceIn(0, DayHours.MINUTES - 1)

    private fun open(notebooks: List<Notebook>, sheet: WeekSheet, title: (Int) -> String): Pair<List<Notebook>, NotebookPage> {
        sheets(notebooks, sheet).firstOrNull()?.let { return notebooks to it }
        val page = NotebookPage(template = sheet.id)
        return CalendarNotes.add(notebooks, CalendarDays.date(sheet.start).year, page, title).first to page
    }

    /** The minutes of the day a kept stroke is over. */
    internal fun minutes(stroke: InkStroke): IntRange = minute(stroke.bounds.top)..minute(stroke.bounds.bottom)

    /** The half hour that kept [strokes] begin in: what an event with their name is at. */
    fun begins(strokes: List<InkStroke>): Int = strokes.minOf { minutes(it).first } / 30 * 30

    /** What is written at [minute] of [day], or some minutes beside it, as a finger is wide: the strokes of its line, as they are kept. */
    fun near(notebooks: List<Notebook>, day: Int, minute: Int): List<InkStroke> {
        val sheet = WeekSheet.on(day); val y = WeekSheet.TOP + minute / 60f * WeekSheet.HOUR; val some = WeekSheet.HOUR * 8 / 60
        return sheets(notebooks, sheet).flatMap { page ->
            val hidden = page.layers.filterNot { it.visible }.mapTo(HashSet()) { it.id }
            val written = page.strokes.filter { it.layerId !in hidden && it.points.isNotEmpty() && it.points[0].y >= WeekSheet.TOP && column(it) == day - sheet.start }
            // From what is at the tap, on through what touches it in height: a line, not the whole day.
            var top = y - some; var bottom = y + some; var found = emptyList<InkStroke>()
            while (true) {
                val next = written.filter { it.bounds.bottom >= top && it.bounds.top <= bottom }
                if (next.size == found.size) break
                found = next; top = next.minOf { it.bounds.top }.coerceAtLeast(y - WeekSheet.HOUR); bottom = next.maxOf { it.bounds.bottom }.coerceAtMost(y + WeekSheet.HOUR)
            }
            found
        }
    }
}
