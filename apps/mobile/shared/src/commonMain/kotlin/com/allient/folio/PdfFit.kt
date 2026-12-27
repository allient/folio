package com.allient.folio

/**
 * Height in pixels of one page's slot in the continuous list when Fit Width is on. Fit Width trims the page to the box
 * that holds its content ([cropWidth] and [cropHeight], fractions of the page) and scales that box up to the view's
 * width minus [inset]; the slot must be as tall as what is then drawn, or the page's top and bottom are cut off (the
 * list has no room to pan inside a slot). [aspect] is the page's width over its height.
 */
fun fitWidthSlotHeight(viewWidth: Float, inset: Float, aspect: Float, cropWidth: Float, cropHeight: Float): Float {
    val width = cropWidth.coerceIn(.05f, 1f)
    val height = cropHeight.coerceIn(.02f, 1f)
    return (viewWidth - inset).coerceAtLeast(1f) * height / (width * aspect.coerceAtLeast(.05f)) + inset
}

/**
 * The zoom of the PDF reader's continuous scroll (issue #49). 1 fills the view's width, so on a wide screen a page is
 * seen whole only below 1. [WHOLE_PAGE] is what is saved for "the whole page", whatever the screen: the same book then
 * shows whole pages in portrait, in landscape and beside a note.
 */
object PdfScrollZoom {
    const val WHOLE_PAGE = 0f
    const val LARGEST = 4f

    /** The zoom at which a page ([aspect]: width over height) fits the view whole: the smallest one, at most 1. */
    fun wholePage(viewWidth: Float, viewHeight: Float, aspect: Float): Float =
        if (viewWidth <= 0f || viewHeight <= 0f || aspect <= 0f) 1f else (viewHeight * aspect / viewWidth).coerceIn(.1f, 1f)

    /** The zoom to draw at for a [saved] one, when [wholePage] is the smallest. */
    fun shown(saved: Float, wholePage: Float): Float = if (saved <= WHOLE_PAGE) wholePage else saved.coerceIn(wholePage, LARGEST)

    /** What to save for a zoom of [shown]: zoomed all the way out means the whole page, also after the screen turns. */
    fun saved(shown: Float, wholePage: Float): Float = if (shown <= wholePage * 1.02f) WHOLE_PAGE else shown.coerceAtMost(LARGEST)

    /**
     * The first scroll zoom of an install that had one zoom for every view. Choosing the scrolling view always set 1, so
     * 1 was nobody's choice unless Fit Width was on.
     */
    fun migrated(oldZoom: Float, scrolling: Boolean, fitWidth: Boolean): Float =
        if (scrolling && oldZoom > 1f) oldZoom.coerceAtMost(LARGEST) else if (fitWidth) 1f else WHOLE_PAGE
}
