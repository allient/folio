package com.allient.folio

import kotlin.math.roundToInt

/** The item a fast-scroll handle at [fraction] of its track points at, in a list of [total]. */
fun fastScrollIndex(fraction: Float, total: Int): Int =
    if (total <= 0) 0 else (fraction.coerceIn(0f, 1f) * (total - 1)).roundToInt()

/** Where a list scrolled by a handle at [fraction] starts: the item at the top and how far into it, as a part of its size. */
data class FastScrollPosition(val index: Int, val within: Float)

/**
 * The inverse of [fastScrollFraction]: the handle at the bottom shows the last items, so the list moves through
 * `total - visible` items, not whole pages, and a drag scrolls smoothly instead of jumping from page to page.
 */
fun fastScrollPosition(fraction: Float, visible: Float, total: Int): FastScrollPosition {
    if (total <= 0) return FastScrollPosition(0, 0f)
    val position = fraction.coerceIn(0f, 1f) * (total - visible).coerceAtLeast(0f)
    val index = position.toInt().coerceIn(0, total - 1)
    return FastScrollPosition(index, (position - index).coerceIn(0f, .999f))
}

/**
 * Where the handle rests on its track: [first] is the first item on screen, [within] the part of it already scrolled
 * past and [visible] how many items fit, so the handle reaches the bottom when the last one does.
 */
fun fastScrollFraction(first: Int, within: Float, visible: Float, total: Int): Float {
    val travel = total - visible
    return if (travel <= 0f) 0f else ((first + within) / travel).coerceIn(0f, 1f)
}
