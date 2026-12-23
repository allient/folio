package com.allient.folio

import android.graphics.Rect
import android.graphics.RectF

/**
 * What a big infinite canvas draws (issue 22). Excalidraw and tldraw do the same: a box per element, kept with it, and
 * only what meets the view is drawn; here the work is also done once for a window around the view and reused while the
 * view moves inside it.
 */

/** A canvas with at least this many strokes draws only the ink near the view. */
internal const val CULL_MIN_STROKES = 1500

/** How far outside the view the window reaches on each side, as a share of the view. */
private const val WINDOW_MARGIN = .5f

/**
 * Ink that measures less than this on the screen is not drawn, and less than [SIMPLE_PIXELS] is drawn as a plain line
 * ([SimpleInk]). A full stop of a thin pen is about half a pixel at 25 %.
 */
internal const val INVISIBLE_PIXELS = .4f
internal const val SIMPLE_PIXELS = 24f

/** Whether any of [stroke] (with its line width) falls in [clip], in page pixels of a page [w] × [h]. */
internal fun strokeInView(stroke: InkStroke, clip: Rect, w: Float, h: Float): Boolean {
    val b = stroke.bounds
    // Half the line width, and a little room for rounded ends.
    val pad = stroke.width * w / 600f + 2f
    return b.right * w + pad >= clip.left && b.left * w - pad <= clip.right && b.bottom * h + pad >= clip.top && b.top * h - pad <= clip.bottom
}

/** How big [stroke] looks at [scale]: its longest side and line width, in screen pixels. */
internal fun strokeScreenSize(stroke: InkStroke, w: Float, h: Float, scale: Float): Float {
    val b = stroke.bounds
    return (maxOf((b.right - b.left) * w, (b.bottom - b.top) * h) + stroke.width * w / 600f) * scale
}

/** The most strokes drawn with their full shape in one recording; more than this and the smaller ones are drawn simply. */
internal const val FULL_DETAIL_MAX = 1500

/**
 * The on-screen size below which strokes are drawn simply: [SIMPLE_PIXELS], or, when more than [max] strokes would get their
 * full shape, the size of the [max]-th biggest, so the cost of a recording stays about the same however much is in view.
 */
internal fun detailCutoff(sizes: List<Float>, max: Int): Float {
    val full = sizes.filter { it >= SIMPLE_PIXELS }
    if (full.size <= max) return SIMPLE_PIXELS
    return full.sortedDescending()[max - 1]
}

/** The window to record for [view]: [current] while the view stays inside it, else a new one with room all round. */
internal fun recordingWindow(view: RectF, current: RectF?): RectF =
    if (current != null && current.contains(view)) current else RectF(view).apply { inset(-view.width() * WINDOW_MARGIN, -view.height() * WINDOW_MARGIN) }
