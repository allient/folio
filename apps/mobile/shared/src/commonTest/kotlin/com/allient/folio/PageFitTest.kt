package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageFitTest {
    private val tall = 1.58f
    private val wide = .625f

    @Test fun nothingChosenKeepsTheUsualWidth() {
        assertEquals(1124, PageFit.pageWidth(PageFit.USUAL, 1844, 1057, tall, 1124))
        assertEquals(1124, PageFit.pageWidth("unknown", 1844, 1057, tall, 1124))
    }

    @Test fun fitToScreenShowsTheWholePageInLandscapeAndBesideABook() {
        listOf(1844 to 1057, 886 to 982, 1844 to 380).forEach { (width, height) ->
            listOf(PageFit.SCREEN, PageFit.HEIGHT).forEach { fit ->
                val page = PageFit.pageWidth(fit, width, height, tall, 1124)
                assertTrue(page in 1..width, "$fit $width x $height: $page")
                assertTrue(page * tall <= height && (page + 1) * tall > height - 1, "$fit $width x $height: $page")
            }
        }
    }

    @Test fun fitToWidthFillsTheView() = assertEquals(0, PageFit.pageWidth(PageFit.WIDTH, 1844, 1057, tall, 1124))

    @Test fun aPageAlreadyShownWholeFillsTheView() {
        assertEquals(0, PageFit.pageWidth(PageFit.SCREEN, 1124, 1777, wide, 0))
        // Full screen in portrait the page has the view's own shape (aspect 0).
        assertEquals(0, PageFit.pageWidth(PageFit.SCREEN, 1124, 1777, 0f, 0))
    }

    @Test fun nothingIsMeasuredBeforeTheFirstLayout() = assertEquals(7, PageFit.pageWidth(PageFit.SCREEN, 0, 0, tall, 7))

    @Test fun onlyAWidePageInATallViewHasToZoomInToFillTheHeight() {
        assertEquals(1777 / (1124 * wide), PageFit.heightZoom(1124, 1777, wide), .001f)
        assertEquals(1f, PageFit.heightZoom(1844, 1057, tall))
        assertEquals(1f, PageFit.heightZoom(1124, 1777, 0f))
        assertEquals(1f, PageFit.heightZoom(0, 0, wide))
    }

    @Test fun aShapeSavedByASplitPaneIsNotTheFullPage() {
        assertTrue(PageFit.plausible(1.581f, 1124, 1200, 1920))
        assertTrue(PageFit.plausible(1.95f, 990, 1080, 2400)) // a phone, with its bars and rail
        assertFalse(PageFit.plausible(3.256f, 523, 1200, 1920)) // side by side
        assertFalse(PageFit.plausible(.68f, 1124, 1200, 1920)) // stacked
        assertFalse(PageFit.plausible(0f, 0, 1200, 1920))
    }
}
