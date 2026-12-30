package com.allient.folio.reader

/** Where the next screen of a tall page starts, and where the reading goes on in it ([mark]). */
data class ScreenStep(val top: Float, val mark: Float)

/** One line of text: its top and its bottom, in the units of the page. */
data class LineSpan(val top: Float, val bottom: Float) { val height get() = bottom - top }

/**
 * The lines of a page that is a picture, found by how much [ink] each of its rows of pixels holds. A row with little of it
 * lies between two lines, also when the page was scanned a little askew.
 */
fun linesOfInk(ink: IntArray): List<LineSpan> {
    val written = ink.filter { it > 0 }.sorted()
    if (written.size < ink.size / 50 + 1) return emptyList()
    val least = maxOf(1, written[written.size / 2] / 4)
    val lines = mutableListOf<LineSpan>()
    var start = -1
    for (row in 0..ink.size) {
        val full = row < ink.size && ink[row] >= least
        if (full && start < 0) start = row
        if (!full && start >= 0) {
            if (row - start > ink.size / 400) lines += LineSpan(start.toFloat() / ink.size, row.toFloat() / ink.size)
            start = -1
        }
    }
    // The room between two lines is shared: letters reach into it above and below.
    return lines.mapIndexed { at, line ->
        val before = lines.getOrNull(at - 1)?.bottom ?: (line.top - line.height); val after = lines.getOrNull(at + 1)?.top ?: (line.bottom + line.height)
        LineSpan(line.top - minOf((line.top - before) * .4f, line.height * .3f), line.bottom + minOf((after - line.bottom) * .4f, line.height * .3f))
    }
}

/**
 * A page enlarged until it is taller than the screen, read one screen after another. The page is read from [start] to
 * [end] and [window] of it shows at a time; a screen never starts in the middle of a line, so nothing is cut in two for good.
 */
data class ScreenSteps(val start: Float, val end: Float, val window: Float, val lines: List<LineSpan>) {
    private val last get() = maxOf(start, end - window)

    /** The screen after the one that starts at [top]; null at the end of the page. */
    fun forward(top: Float): ScreenStep? {
        val bottom = top + window
        if (window <= 0f || end - bottom <= window * ENOUGH) return null
        // The first line that does not show whole. One taller than half a screen is no line: a drop cap's box or a heading in a scan.
        val cut = lines.filter { it.top > top + window * .5f && it.top < bottom && it.bottom > bottom + window * .002f }.minOfOrNull { it.top }?.let { above(it, top) }
        val from = cut ?: (bottom - window * OVERLAP).let { seam -> above(seam, top) }
        // The dashed line passes under the tails of the letters above it, which hang a little into the line it holds back.
        val end = cut ?: bottom
        val tails = lines.filter { it.bottom > end - window * .01f && it.top < end - window * .002f && it.bottom < end + window * .02f && it.bottom - it.height * .25f <= end }
            .maxOfOrNull { minOf(it.bottom + it.height * .15f, end + it.height * .15f) } ?: end
        return ScreenStep((from - window * GAP).coerceIn(top, last), maxOf(end, tails))
    }

    /** The highest place at or above [y] that goes through no line, as those of two columns seldom stand at the same height. */
    private fun above(y: Float, top: Float): Float {
        var place = y
        repeat(20) {
            place = lines.filter { it.top < place && it.top > top + window * .5f && it.bottom - it.height * .25f > place }.minOfOrNull { it.top } ?: return place
        }
        return place
    }

    /** The screen before the one that starts at [top], one of those going forward shows; null at the start of the page. */
    fun back(top: Float): ScreenStep? {
        if (window <= 0f || top - start <= window * ENOUGH) return null
        var screen = start
        repeat(MOST) {
            val next = forward(screen)?.top ?: return ScreenStep(screen, top)
            if (next >= top - window * ENOUGH || next <= screen) return ScreenStep(screen, top)
            screen = next
        }
        return ScreenStep(screen, top)
    }

    /** Where the first whole line of the screen that starts at [top] begins; null when no line is cut there. What lies above it was read before. */
    fun firstWhole(top: Float): Float? {
        val cut = lines.filter { it.top < top - window * .0005f && it.bottom > top - window * .03f && it.bottom < top + window * .5f }
            // Tails of letters hang a little below the line's box.
            .maxOfOrNull { it.bottom + (it.bottom - it.top) * .2f } ?: return null
        val whole = lines.filter { it.top >= top - window * .0005f }.minOfOrNull { it.top } ?: return null
        return minOf(cut, whole).takeIf { it > top - window * .03f }
    }

    private companion object {
        const val OVERLAP = .05f
        const val GAP = .008f
        /** Less than this left over is not worth a screen. */
        const val ENOUGH = .01f
        const val MOST = 200
    }
}
