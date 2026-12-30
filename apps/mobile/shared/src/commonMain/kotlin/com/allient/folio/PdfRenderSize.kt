package com.allient.folio

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Width in pixels of the part of a PDF page that shows in its view (before the crop is scaled up): the reader's page box
 * and the page preloader both call this, so a page preloaded for the list is rendered at the width its view will ask for.
 * [fitHeight] is the height the page must fit when Fit Width is off; [inset] is the space kept around the page.
 */
fun pdfVisibleWidth(viewWidth: Float, fitHeight: Float, inset: Float, aspect: Float, cropWidth: Float, cropHeight: Float, fitWidth: Boolean, zoom: Float): Float {
    val croppedAspect = aspect * cropWidth / cropHeight
    return (if (fitWidth) viewWidth - inset else min(viewWidth - inset, (fitHeight - inset) * croppedAspect)).coerceAtLeast(1f) * zoom
}

/** Full-page width in pixels once the crop (a fraction of the page) fills [visibleWidth]. */
fun pdfPageWidth(visibleWidth: Float, cropWidth: Float): Float = visibleWidth / cropWidth

/**
 * The width a page is rendered at and cached under: rounded to a multiple of 16 so a one-pixel difference in layout
 * still finds the cached bitmap. Never more than [PDF_PAGE_MAX_WIDTH]: past it a zoomed page keeps the same picture, and the
 * reader draws the part on screen again at its real size (issue #54).
 */
fun pdfRenderKeyWidth(pageWidth: Float): Int = (((pageWidth / 16f).roundToInt()) * 16).coerceIn(16, PDF_PAGE_MAX_WIDTH)

/** The widest picture kept of a whole PDF page. */
const val PDF_PAGE_MAX_WIDTH = 2560
