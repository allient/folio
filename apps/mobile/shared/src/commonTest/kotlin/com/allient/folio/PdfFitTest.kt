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
}
