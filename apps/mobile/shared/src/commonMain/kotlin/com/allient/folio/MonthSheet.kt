package com.allient.folio

/**
 * The page a month is written on with the pen: six weeks of seven days, each with its number. It is told by its template
 * ([id]), so it is a page like any other of the year's notebook. [first] is the weekday its weeks begin on (0 is Monday):
 * the person may choose another later, and what is written stays on its day.
 */
data class MonthSheet(val year: Int, val month: Int, val first: Int) {
    val id get() = "month-$year-${month.toString().padStart(2, '0')}-${first + 1}"
    /** The day in its first square. */
    val start get() = CalendarDays.weekStart(CalendarDays.of(year, month, 1), first)

    companion object {
        /** The squares, in fractions of the page's width and height. */
        const val LEFT = .04f; const val COLUMN = .92f / 7; const val TOP = .1f; const val ROW = .86f / 6
        /** Height by width of the page ink is laid out on. */
        const val ASPECT = 1.6f
        private val ID = Regex("month-(\\d{4})-(\\d{2})-([1-7])")

        fun of(template: String): MonthSheet? = ID.matchEntire(template)?.destructured?.let { (year, month, first) ->
            if (month.toInt() !in 1..12 || year.toInt() !in 1970..2199) null else MonthSheet(year.toInt(), month.toInt(), first.toInt() - 1)
        }
    }

    internal fun draw(canvas: PageCanvas, w: Float, h: Float, paint: PagePaint, ink: Int, rule: Int) {
        val left = LEFT * w; val right = left + 7 * COLUMN * w; val top = TOP * h; val bottom = top + 6 * ROW * h
        for (row in 0..6) canvas.drawLine(left, top + row * ROW * h, right, top + row * ROW * h, paint)
        for (column in 0..7) canvas.drawLine(left + column * COLUMN * w, top, left + column * COLUMN * w, bottom, paint)
        paint.style = PaintStyle.FILL; paint.color = ink; paint.textSize = w * .036f
        // Numbers only, so there is nothing to translate.
        canvas.drawText("$year-${month.toString().padStart(2, '0')}", left, top - w * .025f, paint)
        paint.textAlign = PaintAlign.CENTER; paint.textSize = w * .018f
        for (square in 0 until 42) {
            val date = CalendarDays.date(start + square)
            paint.color = if (date.month == month) ink else rule
            canvas.drawText(date.day.toString(), left + (square % 7 + .5f) * COLUMN * w, top + square / 7 * ROW * h + w * .026f, paint)
        }
        paint.textAlign = PaintAlign.LEFT; paint.color = rule
    }
}

/** The squares of a month on the screen: [weeks] rows from the day [start], [ratio] is the height of one by its width. [dark]: on a dark ground, where Folio's black inks are shown light. */
data class MonthSquares(val start: Int, val weeks: Int, val ratio: Float, val dark: Boolean = false)

/** A stroke of a [MonthSheet] ([kept], on page [pageId]) as it is [shown] over [squares], on [day]. One that is [locked], with its layer, is not erased. */
class MonthStroke(val pageId: String, val day: Int, val kept: InkStroke, val shown: InkStroke, internal val squeeze: Float, internal val squares: MonthSquares, internal val locked: Boolean = false)

/**
 * The pen on the days of the month. A stroke belongs to the day it begins on, whose square it keeps whatever the shape of
 * the screen and the weekday the weeks begin on. Squares are measured in their own width, so writing keeps its shape; one
 * lower than what is written in it shows it a little flatter instead of cutting it.
 */
object MonthInk {
    /** The height of a sheet's square, by its width. */
    private const val TALLEST = MonthSheet.ROW * MonthSheet.ASPECT / MonthSheet.COLUMN
    private const val LIGHT = PagePaper.LIGHT_INK and 0xFFFFFF
    private const val BLACK = 0x232927

    /** The pages of the month [day] is in, the one that is written on first. There can be more: a page put in beside it takes its paper, and two devices can have made a calendar each. */
    private fun sheets(notebooks: List<Notebook>, day: Int): List<NotebookPage> {
        val date = CalendarDays.date(day)
        return CalendarNotes.calendars(notebooks, date.year).flatMap { note -> note.pages.filter { page -> MonthSheet.of(page.template)?.let { it.year == date.year && it.month == date.month } == true } }
    }

    private class Spot(val stroke: InkStroke, val day: Int, val column: Int, val row: Int) { val low = (stroke.points[0].y - MonthSheet.TOP - row * MonthSheet.ROW) * MonthSheet.ASPECT / MonthSheet.COLUMN }

    /** The strokes on the days of [squares]. Those of [before] that are the same are given again as they are, so nothing is built twice. */
    fun read(notebooks: List<Notebook>, squares: MonthSquares, before: List<MonthStroke> = emptyList()): List<MonthStroke> {
        val days = squares.start until squares.start + squares.weeks * 7
        val known = before.associateBy { it.kept.id }
        return days.map { CalendarDays.date(it).let { date -> CalendarDays.of(date.year, date.month, 1) } }.distinct().flatMap { sheets(notebooks, it.coerceIn(CalendarDays.RANGE)) }.flatMap { page ->
            val sheet = MonthSheet.of(page.template)!!; val hidden = page.layers.filterNot { it.visible }.mapTo(HashSet()) { it.id }; val locked = page.layers.filter { it.locked }.mapTo(HashSet()) { it.id }
            val spots = page.strokes.mapNotNull { stroke ->
                val at = stroke.points.firstOrNull() ?: return@mapNotNull null
                // What is over the squares is of the page alone.
                if (at.y < MonthSheet.TOP || stroke.layerId in hidden) return@mapNotNull null
                val column = ((at.x - MonthSheet.LEFT) / MonthSheet.COLUMN).toInt().coerceIn(0, 6); val row = ((at.y - MonthSheet.TOP) / MonthSheet.ROW).toInt().coerceIn(0, 5)
                Spot(stroke, sheet.start + row * 7 + column, column, row).takeIf { it.day in days }
            }
            val lowest = spots.groupBy { it.day }.mapValues { (_, all) -> all.maxOf { it.low } }
            spots.map { spot ->
                val squeeze = squeeze(squares.ratio, lowest.getValue(spot.day))
                known[spot.stroke.id]?.takeIf { it.kept === spot.stroke && it.pageId == page.id && it.squeeze == squeeze && it.squares == squares && it.locked == (spot.stroke.layerId in locked) } ?: MonthStroke(page.id, spot.day, spot.stroke, shown(spot, squares, squeeze), squeeze, squares, spot.stroke.layerId in locked)
            }
        }.distinctBy { it.kept.id }
    }

    /** What heights in a square are multiplied by on the screen. */
    private fun squeeze(ratio: Float, lowest: Float) = if (ratio > TALLEST) ratio / TALLEST else if (lowest > ratio) ratio / lowest else 1f

    private fun shown(spot: Spot, squares: MonthSquares, squeeze: Float): InkStroke {
        val square = spot.day - squares.start; val column = square % 7; val row = square / 7
        return spot.stroke.copy(layerId = LAYER, width = spot.stroke.width / (7 * MonthSheet.COLUMN), color = shownColour(spot.stroke.color, squares.dark), points = spot.stroke.points.map {
            val x = (it.x - MonthSheet.LEFT) / MonthSheet.COLUMN - spot.column; val y = ((it.y - MonthSheet.TOP) - spot.row * MonthSheet.ROW) * MonthSheet.ASPECT / MonthSheet.COLUMN
            it.copy(x = (column + x) / 7, y = (row + y * squeeze / squares.ratio) / squares.weeks)
        })
    }

    /** The day under a point of the squares, in fractions of them. */
    fun dayAt(squares: MonthSquares, x: Float, y: Float): Int = squares.start + (y * squares.weeks).toInt().coerceIn(0, squares.weeks - 1) * 7 + (x * 7).toInt().coerceIn(0, 6)

    /** [notebooks] once the strokes [before] over the squares became [after], and the strokes to show then. A new sheet has weeks that begin on [firstWeekday]; [title] names a new calendar. */
    fun write(notebooks: List<Notebook>, squares: MonthSquares, before: List<MonthStroke>, after: List<InkStroke>, firstWeekday: Int, title: (Int) -> String): Pair<List<Notebook>, List<MonthStroke>> {
        val known = before.associateBy { it.kept.id }; val left = after.mapTo(HashSet()) { it.id }
        var notes = notebooks
        val gone = before.filter { it.kept.id !in left && !it.locked }
        for ((page, strokes) in gone.groupBy { it.pageId }) { val ids = strokes.mapTo(HashSet()) { it.kept.id }; notes = put(notes, page) { all -> all.filter { it.id !in ids } } }
        val squeezes = before.associate { it.day to it.squeeze }
        fun put(stroke: InkStroke): List<MonthStroke> {
            val at = stroke.points.firstOrNull() ?: return emptyList()
            val day = dayAt(squares, at.x, at.y).takeIf { it in CalendarDays.RANGE } ?: return emptyList()
            val (made, page) = open(notes, day, firstWeekday, title); val sheet = MonthSheet.of(page.template)!!
            val square = day - squares.start; val place = day - sheet.start; val squeeze = squeezes[day] ?: squeeze(squares.ratio, 0f)
            fun kept(point: InkPoint): InkPoint {
                val x = point.x * 7 - square % 7; val y = (point.y * squares.weeks - square / 7) * squares.ratio / squeeze
                return point.copy(x = MonthSheet.LEFT + (place % 7 + x) * MonthSheet.COLUMN, y = MonthSheet.TOP + place / 7 * MonthSheet.ROW + y * MonthSheet.COLUMN / MonthSheet.ASPECT)
            }
            fun off(point: InkPoint) = kept(point).let { it.x !in -.0001f..1.0001f || it.y !in -.0001f..1.0001f }
            // What runs off its page (into another month, or past the end of weeks that began on another weekday) goes on as another stroke, on the days it is on.
            if (stroke.points.any(::off)) {
                val close = close(stroke.points, 7f, squares.weeks.toFloat()); val out = close.indexOfFirst(::off)
                val next = if (out > 1 && close[out - 1].let { dayAt(squares, it.x, it.y) } != day) out - 1 else out
                if (out > 0 && close[next].let { dayAt(squares, it.x, it.y) } != day) return put(stroke.copy(points = close.take(out))) + put(stroke.copy(id = newId(), points = close.drop(next)))
            }
            val kept = stroke.copy(layerId = (page.layers.lastOrNull { it.visible && !it.locked } ?: page.layers.last()).id, width = stroke.width * 7 * MonthSheet.COLUMN,
                color = keptColour(stroke.color, squares.dark), points = stroke.points.map { kept(it).let { point -> point.copy(x = point.x.coerceIn(0f, 1f), y = point.y.coerceIn(0f, 1f)) } })
            notes = put(made, page.id) { it + kept }
            return listOf(MonthStroke(page.id, day, kept, stroke, squeeze, squares))
        }
        val shown = before.filter { it.locked && it.kept.id !in left } + after.flatMap { stroke -> known[stroke.id]?.let(::listOf) ?: put(stroke) }
        return notes to shown
    }

    /** Folio's black inks are light on a dark ground, and are kept black. */
    internal fun shownColour(colour: Int, dark: Boolean) = if (dark) PagePaper.inkOn("dark", colour) else colour
    internal fun keptColour(colour: Int, dark: Boolean) = if (dark && colour and 0xFFFFFF == LIGHT) (colour and 0xFF000000.toInt()) or BLACK else colour

    /** [points] with none further than a tenth of a square from the one before, where there are [across] by [down] squares. */
    internal fun close(points: List<InkPoint>, across: Float, down: Float): List<InkPoint> = ArrayList<InkPoint>().apply {
        for (point in points) {
            val last = lastOrNull()
            if (last != null) { val steps = (maxOf(kotlin.math.abs(point.x - last.x) * across, kotlin.math.abs(point.y - last.y) * down) * 10).toInt()
                for (step in 1..steps) { val part = step / (steps + 1f); add(InkPoint(last.x + (point.x - last.x) * part, last.y + (point.y - last.y) * part, last.pressure + (point.pressure - last.pressure) * part, last.elapsedMillis + ((point.elapsedMillis - last.elapsedMillis) * part).toLong())) } }
            add(point)
        }
    }

    /** The change that turned page strokes [had] into [now] taken back from [strokes], which may have changed since. */
    fun back(strokes: List<InkStroke>, had: List<InkStroke>, now: List<InkStroke>): List<InkStroke> {
        val before = had.mapTo(HashSet()) { it.id }; val after = now.mapTo(HashSet()) { it.id }
        val left = strokes.filterTo(ArrayList()) { it.id in before || it.id !in after }; val there = left.mapTo(HashSet()) { it.id }
        had.forEachIndexed { index, stroke -> if (stroke.id !in after && stroke.id !in there) left.add(index.coerceAtMost(left.size), stroke) }
        return left
    }

    /** The strokes of page [pageId] changed; the same notes when nothing did. */
    fun put(notebooks: List<Notebook>, pageId: String, change: (List<InkStroke>) -> List<InkStroke>): List<Notebook> = notebooks.map { note ->
        if (note.calendar == 0 || note.pages.none { it.id == pageId }) note
        else note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (it.id == pageId) it.copy(strokes = change(it.strokes)) else it })
    }

    private fun open(notebooks: List<Notebook>, day: Int, firstWeekday: Int, title: (Int) -> String): Pair<List<Notebook>, NotebookPage> {
        sheets(notebooks, day).firstOrNull()?.let { return notebooks to it }
        val date = CalendarDays.date(day)
        val page = NotebookPage(template = MonthSheet(date.year, date.month, firstWeekday).id)
        return CalendarNotes.add(notebooks, date.year, page, title).first to page
    }

    /** The days with something written on their square. */
    fun days(notebooks: List<Notebook>): Set<Int> = notebooks.filter { it.calendar > 0 && it.deletedAt == 0L }.flatMap { it.pages }.flatMapTo(HashSet()) { page ->
        val sheet = MonthSheet.of(page.template) ?: return@flatMapTo emptySet()
        page.strokes.mapNotNull { it.points.firstOrNull() }.filter { it.y >= MonthSheet.TOP }.map { sheet.start + ((it.y - MonthSheet.TOP) / MonthSheet.ROW).toInt().coerceIn(0, 5) * 7 + ((it.x - MonthSheet.LEFT) / MonthSheet.COLUMN).toInt().coerceIn(0, 6) }
    }

    /** The one layer of what is shown. */
    const val LAYER = "ink"
}
