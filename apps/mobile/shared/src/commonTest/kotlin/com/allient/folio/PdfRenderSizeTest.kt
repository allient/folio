package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class PdfRenderSizeTest {
    @Test fun fitWidthFillsTheViewMinusTheInsetAndScalesWithZoom() {
        assertEquals(976f, pdfVisibleWidth(1000f, 500f, 24f, .7f, 1f, 1f, true, 1f))
        assertEquals(1952f, pdfVisibleWidth(1000f, 500f, 24f, .7f, 1f, 1f, true, 2f))
    }
    @Test fun withoutFitWidthThePageMustFitTheHeightToo() {
        // (800 - 24) * .5 = 388 is narrower than the 976 the width would allow.
        assertEquals(388f, pdfVisibleWidth(1000f, 800f, 24f, .5f, 1f, 1f, false, 1f))
    }
    @Test fun aCropTakesTheWholePageWiderThanWhatShows() {
        assertEquals(1952f, pdfPageWidth(976f, .5f))
        // cropped aspect: .5 * .5 / 1 = .25
        assertEquals(194f, pdfVisibleWidth(1000f, 800f, 24f, .5f, .5f, 1f, false, 1f))
    }
    @Test fun keyWidthsWithinEightPixelsShareAKey() {
        assertEquals(976, pdfRenderKeyWidth(976f)); assertEquals(976, pdfRenderKeyWidth(980f)); assertEquals(976, pdfRenderKeyWidth(971f))
        assertEquals(992, pdfRenderKeyWidth(985f)); assertEquals(16, pdfRenderKeyWidth(1f))
        assertEquals(PDF_PAGE_MAX_WIDTH, pdfRenderKeyWidth(9000f), "a zoomed page keeps the picture it has")
    }
}
