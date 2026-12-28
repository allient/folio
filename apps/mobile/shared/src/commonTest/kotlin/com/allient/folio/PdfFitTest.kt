package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PdfFitTest {
    @Test fun aWholePageKeepsItsOwnHeight() {
        // 1000 px wide, 24 px inset, an A4 page (aspect .707): the page is drawn 976 px wide and 1380 px tall, plus the inset.
        assertEquals(976f / .707f + 24f, fitWidthSlotHeight(1000f, 24f, .707f, 1f, 1f), .01f)
    }

    @Test fun aTrimmedPageGetsTheTallerSlotItNeeds() {
        val whole = fitWidthSlotHeight(1000f, 24f, .707f, 1f, 1f)
        // Side margins trimmed to 78 % of the width and 90 % of the height kept: it is scaled up, so it is taller than the whole page was.
        val trimmed = fitWidthSlotHeight(1000f, 24f, .707f, .78f, .9f)
        assertTrue(trimmed > whole, "$trimmed should be taller than $whole")
        assertEquals((976f * .9f) / (.78f * .707f) + 24f, trimmed, .01f)
    }

    @Test fun theSlotNeverShrinksBelowWhatIsDrawn() {
        // The slot is the drawn height plus the inset, for any trim: nothing is cut.
        for ((w, h) in listOf(.5f to .5f, .9f to .3f, .3f to .9f, 1f to .2f)) {
            val drawn = 976f * h / (w * .707f)
            assertTrue(fitWidthSlotHeight(1000f, 24f, .707f, w, h) >= drawn, "trim $w x $h")
        }
    }

    @Test fun absurdTrimsDoNotBlowUpOrDivideByZero() {
        assertTrue(fitWidthSlotHeight(1000f, 24f, .707f, 0f, 0f).isFinite())
        assertTrue(fitWidthSlotHeight(1000f, 24f, 0f, 1f, 1f).isFinite())
        assertTrue(fitWidthSlotHeight(10f, 24f, .707f, 1f, 1f).isFinite())
    }

    // Issue #49.
    @Test fun aWideScreenCanShowTheWholePageWhileScrolling() {
        // 2944 x 1840 and an A4 page: at 1 the page would be 4164 px tall.
        val whole = PdfScrollZoom.wholePage(2944f, 1840f, .707f)
        assertEquals(1840f, 2944f / .707f * whole, .5f)
        assertEquals(1f, PdfScrollZoom.wholePage(1200f, 1900f, .707f), "A page that already fits is not enlarged")
        assertEquals(1f, PdfScrollZoom.wholePage(0f, 0f, .707f))
    }

    @Test fun theWholePageStaysWholeWhenTheScreenTurnsAndOtherZoomsAreKept() {
        val portrait = PdfScrollZoom.saved(1f, wholePage = 1f)
        assertEquals(.44f, PdfScrollZoom.shown(portrait, wholePage = .44f))
        assertEquals(PdfScrollZoom.WHOLE_PAGE, PdfScrollZoom.saved(.44f, wholePage = .44f))
        assertEquals(.8f, PdfScrollZoom.shown(PdfScrollZoom.saved(.8f, wholePage = .44f), wholePage = .44f))
        assertEquals(1f, PdfScrollZoom.shown(.8f, wholePage = 1f), "Never smaller than the whole page")
        assertEquals(4f, PdfScrollZoom.shown(9f, wholePage = .44f))
    }

    @Test fun anOldZoomIsKeptOnlyWhenItWasChosen() {
        assertEquals(PdfScrollZoom.WHOLE_PAGE, PdfScrollZoom.migrated(1f, scrolling = true, fitWidth = false))
        assertEquals(2f, PdfScrollZoom.migrated(2f, scrolling = true, fitWidth = false))
        assertEquals(1f, PdfScrollZoom.migrated(1f, scrolling = true, fitWidth = true))
        assertEquals(PdfScrollZoom.WHOLE_PAGE, PdfScrollZoom.migrated(2f, scrolling = false, fitWidth = false), "The zoom of the single page")
    }
}
