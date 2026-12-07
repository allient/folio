package com.allient.folio

import kotlin.math.abs
import kotlin.math.roundToInt

/** What the New canvas sheet offers, as the paper settings and opening zoom an infinite canvas already stores. */
object NewCanvas {
    /** The editor's quick zoom levels for the infinite canvas (1 % to 500 %): where a new canvas can open. */
    val zoomLevels = listOf(.01f, .12f, .5f, 1f, 2f, 5f)

    /** Spacing levels of the paper pattern (`InfinitePaper.spacing` is kept between 1 and 8). */
    val spacings = (1..8).toList()

    fun nearestZoom(level: Float): Float = zoomLevels.minBy { abs(it - level) }

    fun zoomLabel(level: Float): String = "${(level * 100).roundToInt()}%"
}
