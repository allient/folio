package com.allient.folio

import kotlin.math.roundToInt

/** The item a fast-scroll handle at [fraction] of its track points at, in a list of [total]. */
fun fastScrollIndex(fraction: Float, total: Int): Int =
    if (total <= 0) 0 else (fraction.coerceIn(0f, 1f) * (total - 1)).roundToInt()

/**
 * Where the handle rests on its track: [first] is the first item on screen, [within] the part of it already scrolled
 * past and [visible] how many items fit, so the handle reaches the bottom when the last one does.
 */
fun fastScrollFraction(first: Int, within: Float, visible: Float, total: Int): Float {
    val travel = total - visible
    return if (travel <= 0f) 0f else ((first + within) / travel).coerceIn(0f, 1f)
}
