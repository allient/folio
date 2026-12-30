package com.allient.folio.reader

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The order the parts of a page are read in. The names are saved with the book: never rename them. */
enum class PartOrder {
    /** Along each row, from the left. */
    Rows,
    /** Along each row, from the right: comics from Japan. */
    RowsFromRight,
    /** Down each column, from the left: articles and papers. */
    Columns,
    /** Down each column, from the right. */
    ColumnsFromRight,
}

/** A box in fractions of the page. */
data class PartBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top

    /** An edge or a corner dragged to [x], [y]: [left] is true for the left edge, false for the right one, null for neither; [top] likewise. It stays on the page and never closes. */
    fun dragged(left: Boolean?, top: Boolean?, x: Float, y: Float) = PartBox(
        if (left == true) x.coerceIn(0f, max(0f, right - LEAST)) else this.left, if (top == true) y.coerceIn(0f, max(0f, bottom - LEAST)) else this.top,
        if (left == false) x.coerceIn(min(1f, this.left + LEAST), 1f) else right, if (top == false) y.coerceIn(min(1f, this.top + LEAST), 1f) else bottom)

    companion object { const val LEAST = .15f }
}

/** One screen of a page read by parts: which part it belongs to, which window of that part it is, and what it shows. */
data class PartStep(val part: Int, val window: Int, val box: PartBox)

/** Where the person is on a page read by parts. */
data class PartPlace(val page: Int, val part: Int = 0, val window: Int = 0) {
    companion object {
        /** The last part of [page], whatever their number: where going back from the page after it leads. */
        fun lastOf(page: Int) = PartPlace(page, Int.MAX_VALUE, Int.MAX_VALUE)
    }
}

/**
 * A page read by parts: enlarged, one part after another. [across] and [down] are where the lines between the columns
 * and the rows stand, as fractions of the part of the page that is read: [area], when the person framed it (with [evenArea]
 * for the even pages, whose margins are the other way round), else what the page holds.
 */
data class PageParts(val across: List<Float>, val down: List<Float>, val order: PartOrder, val area: PartBox? = null, val evenArea: PartBox? = null) {
    /** The area framed for the page at [index]; null when it is the page's own content. */
    fun areaOn(index: Int): PartBox? = if (index % 2 == 1) evenArea ?: area else area
    /** [box] framed on the page at [index]: for all pages, or for the pages of its side when they are apart. */
    fun framed(index: Int, box: PartBox) = if (index % 2 == 1 && evenArea != null) copy(evenArea = box) else copy(area = box)
    /** Whether this is [preset], whatever was dragged in it. */
    fun isKind(preset: PageParts) = columns == preset.columns && rows == preset.rows && order == preset.order

    val columns get() = across.size + 1
    val rows get() = down.size + 1

    /** The parts of [frame], in the order they are read. */
    fun boxes(frame: PartBox = PartBox(0f, 0f, 1f, 1f)): List<PartBox> {
        val xs = listOf(0f) + across + 1f
        val ys = listOf(0f) + down + 1f
        fun box(column: Int, row: Int) = PartBox(frame.left + frame.width * xs[column], frame.top + frame.height * ys[row],
            frame.left + frame.width * xs[column + 1], frame.top + frame.height * ys[row + 1])
        val fromLeft = (0 until columns).toList()
        val sides = if (order == PartOrder.RowsFromRight || order == PartOrder.ColumnsFromRight) fromLeft.reversed() else fromLeft
        return if (order == PartOrder.Rows || order == PartOrder.RowsFromRight) (0 until rows).flatMap { row -> sides.map { box(it, row) } }
        else sides.flatMap { column -> (0 until rows).map { box(column, it) } }
    }

    /**
     * The screens the page is read in. A part fills the view's width; one that is then taller than the view (a column of
     * a paper, or any part in landscape) is read in several windows that overlap a little, so no line is cut in two for
     * good. A part only
     * a little taller is shown whole instead, a little smaller. Parts reach over the line to the next one ([BLEED]) for
     * the same reason. [pageAspect] and [viewAspect] are width over height.
     */
    fun steps(frame: PartBox, pageAspect: Float, viewAspect: Float): List<PartStep> = boxes(frame).flatMapIndexed { index, part ->
        val box = part.copy(top = max(frame.top, part.top - frame.height * BLEED), bottom = min(frame.bottom, part.bottom + frame.height * BLEED))
        val window = box.width * pageAspect / viewAspect.coerceAtLeast(.05f)
        if (box.height <= window * TALLER) return@flatMapIndexed listOf(PartStep(index, 0, box))
        val count = max(2, ceil((box.height - window * OVERLAP) / (window * (1f - OVERLAP))).toInt())
        val stride = (box.height - window) / (count - 1)
        (0 until count).map { PartStep(index, it, PartBox(box.left, box.top + stride * it, box.right, box.top + stride * it + window)) }
    }

    /** One line moved; it keeps clear of its neighbours and of the edges. */
    fun withAcross(index: Int, at: Float) = copy(across = moved(across, index, at))
    fun withDown(index: Int, at: Float) = copy(down = moved(down, index, at))

    /** As kept with the book, for example `0.5|0.333,0.667|Columns`, and then the areas that were framed (`left,top,right,bottom`). */
    fun stored(): String = (listOf(across.joinToString(",", transform = ::short), down.joinToString(",", transform = ::short), order.name) +
        listOfNotNull(area, evenArea.takeIf { area != null }).map { box -> listOf(box.left, box.top, box.right, box.bottom).joinToString(",", transform = ::short) }).joinToString("|")

    companion object {
        const val OVERLAP = .08f
        const val BLEED = .015f
        const val TALLER = 1.25f
        const val SMALLEST = .1f
        const val MOST = 3

        /** Papers: down the left column, then down the right one. */
        val Article = even(2, 2, PartOrder.Columns)
        /** Comics read from the right. */
        val Comic = even(2, 2, PartOrder.RowsFromRight)

        /** The divisions to choose from, columns by rows. */
        val Layouts = listOf(1 to 1, 2 to 1, 1 to 2, 1 to 3, 2 to 2, 2 to 3, 3 to 2, 3 to 3)

        fun even(columns: Int, rows: Int, order: PartOrder) = PageParts(lines(columns), lines(rows), order)

        /** Null for anything that is not a division of a page. */
        fun of(stored: String?): PageParts? {
            val pieces = stored?.split('|')?.takeIf { it.size in 3..5 } ?: return null
            fun read(text: String): List<Float>? {
                val lines = if (text.isEmpty()) emptyList() else text.split(',').map { it.toFloatOrNull() ?: return null }
                val all = listOf(0f) + lines + 1f
                return lines.takeIf { it.size < MOST && all.zipWithNext().all { (a, b) -> b - a >= SMALLEST - .002f } }
            }
            val order = PartOrder.entries.firstOrNull { it.name == pieces[2] } ?: return null
            val areas = pieces.drop(3).map { box(it) ?: return null }
            return PageParts(read(pieces[0]) ?: return null, read(pieces[1]) ?: return null, order, areas.getOrNull(0), areas.getOrNull(1))
        }

        private fun box(text: String): PartBox? {
            val edges = text.split(',').map { it.toFloatOrNull()?.takeIf { edge -> edge in 0f..1f } ?: return null }
            return edges.takeIf { it.size == 4 }?.let { (left, top, right, bottom) -> PartBox(left, top, right, bottom) }?.takeIf { it.width >= PartBox.LEAST - .002f && it.height >= PartBox.LEAST - .002f }
        }
        private fun lines(count: Int) = (1 until count).map { it / count.toFloat() }
        private fun short(value: Float) = (floor(value * 1000 + .5f) / 1000).toString()
        private fun moved(lines: List<Float>, index: Int, at: Float): List<Float> {
            val low = (lines.getOrNull(index - 1) ?: 0f) + SMALLEST
            val high = (lines.getOrNull(index + 1) ?: 1f) - SMALLEST
            return lines.mapIndexed { i, line -> if (i == index) at.coerceIn(low, max(low, high)) else line }
        }
    }
}

/** Where [place] is in the steps of its page: the last one at or before it, so a turned screen or [PartPlace.lastOf] still finds its part. */
fun List<PartStep>.indexOf(place: PartPlace): Int =
    indexOfLast { it.part < place.part || it.part == place.part && it.window <= place.window }.coerceAtLeast(0)
