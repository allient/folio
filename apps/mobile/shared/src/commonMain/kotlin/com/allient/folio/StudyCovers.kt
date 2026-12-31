package com.allient.folio

/**
 * Hide and reveal: covers are boxes laid over part of a page (a diagram's labels, a definition) to test yourself. A cover is
 * stored as a page block of kind [KIND]; while studying it hides what is under it until tapped. Which covers are revealed is
 * not stored: every study session starts with them all hidden. Coordinates are fractions of the page, as for other blocks.
 */
object StudyCovers {
    const val KIND = "cover"

    /** Smaller drags than this (on either side, as a fraction of the page) are taps, not covers. */
    const val MIN_SIDE = .015f

    /** A straight sideways drag over a word is a line of text: its box is this tall (a page fraction), centred on the drag. */
    const val LINE_HEIGHT = .03f

    /** A cover's place on the page. */
    data class Box(val id: String, val x: Float, val y: Float, val width: Float, val height: Float) {
        fun contains(px: Float, py: Float) = px >= x && px <= x + width && py >= y && py <= y + height
    }

    /**
     * The box dragged from ([x0], [y0]) to ([x1], [y1]), kept on the page, as left, top, width and height; null when it is too
     * small to be meant as a cover. [clampY] is false on the infinite canvas, which has no bottom.
     */
    fun dragged(x0: Float, y0: Float, x1: Float, y1: Float, clampY: Boolean = true): FloatArray? {
        fun cx(v: Float) = v.coerceIn(0f, 1f)
        fun cy(v: Float) = if (clampY) v.coerceIn(0f, 1f) else v
        val left = minOf(cx(x0), cx(x1)); val right = maxOf(cx(x0), cx(x1))
        var top = minOf(cy(y0), cy(y1)); var bottom = maxOf(cy(y0), cy(y1))
        if (right - left < MIN_SIDE) return null
        if (bottom - top < MIN_SIDE) {
            // A drag along a line of writing barely moves up or down: a long, flat drag covers one line, a tap covers nothing.
            if (right - left < 4 * MIN_SIDE) return null
            val middle = (top + bottom) / 2
            top = if (clampY) (middle - LINE_HEIGHT / 2).coerceIn(0f, 1f - LINE_HEIGHT) else middle - LINE_HEIGHT / 2
            bottom = top + LINE_HEIGHT
        }
        return floatArrayOf(left, top, right - left, bottom - top)
    }

    /**
     * What a tap at ([x], [y]) means among the [boxes] of a page's writing: the stroke under it and what stands beside it on
     * the same line, as one box (left, top, width, height), or null on bare paper. [ratio] is the page's height over its
     * width. Frames and other large shapes are no writing.
     */
    fun around(boxes: List<StrokeBounds>, x: Float, y: Float, ratio: Float): FloatArray? {
        val writing = boxes.filter { it.bottom - it.top < .09f && it.right - it.left < .7f }
        val reach = .012f
        val seed = writing.filter { x >= it.left - reach && x <= it.right + reach && y >= it.top - reach / ratio && y <= it.bottom + reach / ratio }
        if (seed.isEmpty()) return null
        var left = seed.minOf { it.left }; var top = seed.minOf { it.top }; var right = seed.maxOf { it.right }; var bottom = seed.maxOf { it.bottom }
        val rest = (writing - seed.toSet()).toMutableList()
        while (true) {
            // Words of one line stand closer than the line is high, twice over; a line of dots or dashes has no height to speak of.
            val tall = maxOf(bottom - top, .012f); val gap = minOf(1.8f * tall * ratio, .07f)
            val next = rest.filter { box ->
                val shared = minOf(bottom, box.bottom) - maxOf(top, box.top); val height = box.bottom - box.top
                val beside = shared >= .4f * minOf(height, tall) && box.left <= right + gap && box.right >= left - gap
                // Dots and accents stand over their letters.
                val over = height < .5f * tall && box.right >= left && box.left <= right && box.bottom >= top - .35f * tall && box.top <= bottom + .2f * tall
                beside || over
            }
            if (next.isEmpty()) break
            rest -= next.toSet()
            left = minOf(left, next.minOf { it.left }); right = maxOf(right, next.maxOf { it.right }); top = minOf(top, next.minOf { it.top }); bottom = maxOf(bottom, next.maxOf { it.bottom })
        }
        return padded(left, top, right, bottom, ratio)
    }

    /** A box a little larger than what it covers, kept on the page's sides. */
    fun padded(left: Float, top: Float, right: Float, bottom: Float, ratio: Float): FloatArray {
        val side = .012f; val l = (left - side).coerceAtLeast(0f); val r = (right + side).coerceAtMost(1f); val t = top - side / ratio; val b = bottom + side / ratio
        return floatArrayOf(l, t, maxOf(r - l, MIN_SIDE), maxOf(b - t, MIN_SIDE))
    }

    /** The cover a tap at ([x], [y]) lands on: the one drawn last (on top) when they overlap, or null. */
    fun hit(covers: List<Box>, x: Float, y: Float): String? = covers.lastOrNull { it.contains(x, y) }?.id

    /** [revealed] with [id] revealed or hidden again. */
    fun toggled(revealed: Set<String>, id: String): Set<String> = if (id in revealed) revealed - id else revealed + id

    /** How far a study session has got: revealed covers that still exist on the page, and how many there are. */
    fun progress(covers: List<Box>, revealed: Set<String>): Pair<Int, Int> = covers.count { it.id in revealed } to covers.size
}
