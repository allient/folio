package com.allient.folio

/**
 * Finds a double tap with two or three fingers in the touches it is told about; it takes none of them away from the page.
 * A tap is short, its fingers hardly move, and both taps have the same number of fingers. [slop] is how far, in pixels, a
 * finger may slide.
 */
class FingerTaps(private val slop: Float) {
    private val fingers = mutableMapOf<Long, Pair<Float, Float>>()
    private var began = 0L
    private var most = 0
    private var spoiled = false
    private var lastCount = 0
    private var lastEnd = 0L

    fun down(id: Long, x: Float, y: Float, time: Long) {
        if (fingers.isEmpty()) { began = time; most = 0; spoiled = false }
        fingers[id] = x to y
        most = maxOf(most, fingers.size)
    }

    fun moved(id: Long, x: Float, y: Float) {
        val (fromX, fromY) = fingers[id] ?: return
        if ((x - fromX) * (x - fromX) + (y - fromY) * (y - fromY) > slop * slop) spoil()
    }

    /** These touches are something else: a pen is writing, or the system or a control took them. */
    fun spoil() { spoiled = true; lastCount = 0 }

    /** A finger lifts at [time]. Returns 2 or 3 when that ends a double tap of as many fingers, else 0. */
    fun up(id: Long, time: Long): Int {
        if (fingers.remove(id) == null || fingers.isNotEmpty()) return 0
        if (spoiled || most !in 2..3 || time - began > TAP_MS) { lastCount = 0; return 0 }
        val double = lastCount == most && began - lastEnd <= BETWEEN_MS
        lastCount = if (double) 0 else most
        lastEnd = time
        return if (double) most else 0
    }

    companion object {
        /** From the first finger down to the last one up. */
        const val TAP_MS = 300L
        /** From the end of the first tap to the start of the second. */
        const val BETWEEN_MS = 350L
    }
}
