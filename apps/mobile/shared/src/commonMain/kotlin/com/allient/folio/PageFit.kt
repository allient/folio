package com.allient.folio

/**
 * How a notebook page fills its view when it has another shape than the view: landscape, split screen, beside a book.
 * The ids are stored in the `editor` preferences (`page-fit`).
 */
object PageFit {
    /** Nothing chosen: landscape keeps the page's portrait width, a smaller window fills its width. */
    const val USUAL = ""
    const val SCREEN = "screen"
    const val WIDTH = "width"
    const val HEIGHT = "height"

    /**
     * The width in pixels a page is drawn at in a [viewWidth] × [viewHeight] view, 0 = the view's whole width.
     * [aspect] is the page's height over its width (0 = the view's own shape), [usual] the width with nothing chosen.
     * The page is never wider than the view here: see [heightZoom].
     */
    fun pageWidth(fit: String, viewWidth: Int, viewHeight: Int, aspect: Float, usual: Int): Int = when {
        viewWidth <= 0 || viewHeight <= 0 || aspect <= 0f -> usual
        fit == WIDTH -> 0
        fit == SCREEN || fit == HEIGHT -> (viewHeight / aspect).toInt().coerceAtLeast(1).let { if (it < viewWidth) it else 0 }
        else -> usual
    }

    /** The zoom at which a page as tall as the view is wider than it (a wide page in a tall view), else 1. */
    fun heightZoom(viewWidth: Int, viewHeight: Int, aspect: Float): Float =
        if (viewWidth <= 0 || viewHeight <= 0 || aspect <= 0f) 1f else (viewHeight / (viewWidth * aspect)).coerceAtLeast(1f)

    /**
     * Whether a saved full-screen page ([aspect], [width] pixels) can be one on a [shortSide] × [longSide] display.
     * Up to 1.0.58 a notebook beside a book in portrait saved its pane's shape as the full page's.
     */
    fun plausible(aspect: Float, width: Int, shortSide: Int, longSide: Int): Boolean {
        if (shortSide <= 0 || longSide <= 0) return false
        val display = longSide.toFloat() / shortSide
        return width >= shortSide * .75f && aspect in display * .7f..display * 1.3f
    }
}
