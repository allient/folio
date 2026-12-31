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
            if (month.toInt() !in 1..12 || CalendarDays.of(year.toInt(), month.toInt(), 1) !in CalendarDays.RANGE) null else MonthSheet(year.toInt(), month.toInt(), first.toInt() - 1)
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

/** A stroke of a [MonthSheet] ([kept], on page [pageId]) as it is [shown] over the squares of [day] on the screen. */
class MonthStroke(val pageId: String, val day: Int, val kept: InkStroke, val shown: InkStroke, internal val squeeze: Float)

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

    /** The page of the month [day] is in, if there is one, with the calendar it is in. */
    private fun sheet(notebooks: List<Notebook>, day: Int): Pair<Notebook, NotebookPage>? {
        val date = CalendarDays.date(day)
        return CalendarNotes.calendars(notebooks, date.year).firstNotNullOfOrNull { note -> note.pages.firstOrNull { page -> MonthSheet.of(page.template)?.let { it.year == date.year && it.month == date.month } == true }?.let { note to it } }
    }

    private class Spot(val stroke: InkStroke, val day: Int, val column: Int, val row: Int) { val low = (stroke.points[0].y - MonthSheet.TOP - row * MonthSheet.ROW) * MonthSheet.ASPECT / MonthSheet.COLUMN }

    /** The strokes on the days of [squares]. Those of [before] that are the same are given again as they are, so nothing is built twice. */
    fun read(notebooks: List<Notebook>, squares: MonthSquares, before: List<MonthStroke> = emptyList()): List<MonthStroke> {
        val days = squares.start until squares.start + squares.weeks * 7
        val known = before.associateBy { it.kept.id }
        return days.map { CalendarDays.date(it).let { date -> CalendarDays.of(date.year, date.month, 1) } }.distinct().flatMap { month ->
            val page = sheet(notebooks, month.coerceIn(CalendarDays.RANGE))?.second ?: return@flatMap emptyList()
            val sheet = MonthSheet.of(page.template)!!; val hidden = page.layers.filterNot { it.visible }.mapTo(HashSet()) { it.id }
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
                known[spot.stroke.id]?.takeIf { it.kept === spot.stroke && it.day == spot.day && it.squeeze == squeeze } ?: MonthStroke(page.id, spot.day, spot.stroke, shown(spot, squares, squeeze), squeeze)
            }
        }
    }

    /** What heights in a square are multiplied by on the screen. */
    private fun squeeze(ratio: Float, lowest: Float) = if (ratio > TALLEST) ratio / TALLEST else if (lowest > ratio) ratio / lowest else 1f

    private fun shown(spot: Spot, squares: MonthSquares, squeeze: Float): InkStroke {
        val square = spot.day - squares.start; val column = square % 7; val row = square / 7
        return spot.stroke.copy(layerId = LAYER, width = spot.stroke.width / (7 * MonthSheet.COLUMN), color = if (squares.dark) PagePaper.inkOn("dark", spot.stroke.color) else spot.stroke.color, points = spot.stroke.points.map {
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
        val gone = before.filter { it.kept.id !in left }
        for ((page, strokes) in gone.groupBy { it.pageId }) { val ids = strokes.mapTo(HashSet()) { it.kept.id }; notes = put(notes, page) { all -> all.filter { it.id !in ids } } }
        val squeezes = before.associate { it.day to it.squeeze }
        val shown = after.mapNotNull { stroke ->
            known[stroke.id]?.let { return@mapNotNull it }
            val at = stroke.points.firstOrNull() ?: return@mapNotNull null
            val day = dayAt(squares, at.x, at.y).takeIf { it in CalendarDays.RANGE } ?: return@mapNotNull null
            val (made, page) = open(notes, day, firstWeekday, title); val sheet = MonthSheet.of(page.template)!!
            val square = day - squares.start; val place = day - sheet.start; val squeeze = squeezes[day] ?: squeeze(squares.ratio, 0f)
            val kept = stroke.copy(layerId = (page.layers.lastOrNull { it.visible && !it.locked } ?: page.layers.last()).id, width = stroke.width * 7 * MonthSheet.COLUMN,
                color = if (squares.dark && stroke.color and 0xFFFFFF == LIGHT) (stroke.color and 0xFF000000.toInt()) or BLACK else stroke.color, points = stroke.points.map {
                    val x = it.x * 7 - square % 7; val y = (it.y * squares.weeks - square / 7) * squares.ratio / squeeze
                    it.copy(x = (MonthSheet.LEFT + (place % 7 + x) * MonthSheet.COLUMN).coerceIn(0f, 1f), y = (MonthSheet.TOP + place / 7 * MonthSheet.ROW + y * MonthSheet.COLUMN / MonthSheet.ASPECT).coerceIn(0f, 1f))
                })
            notes = put(made, page.id) { it + kept }
            MonthStroke(page.id, day, kept, stroke, squeeze)
        }
        return notes to shown
    }

    /** The strokes of page [pageId] changed; the same notes when nothing did. */
    fun put(notebooks: List<Notebook>, pageId: String, change: (List<InkStroke>) -> List<InkStroke>): List<Notebook> = notebooks.map { note ->
        if (note.calendar == 0 || note.pages.none { it.id == pageId }) note
        else note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (it.id == pageId) it.copy(strokes = change(it.strokes)) else it })
    }

    private fun open(notebooks: List<Notebook>, day: Int, firstWeekday: Int, title: (Int) -> String): Pair<List<Notebook>, NotebookPage> {
        sheet(notebooks, day)?.let { return notebooks to it.second }
        val date = CalendarDays.date(day)
        val page = NotebookPage(template = MonthSheet(date.year, date.month, firstWeekday).id)
        return CalendarNotes.add(notebooks, date.year, page, title).first to page
    }

    /** The one layer of what is shown. */
    const val LAYER = "ink"
}
