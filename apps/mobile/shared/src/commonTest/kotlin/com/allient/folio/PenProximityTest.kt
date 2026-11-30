package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PenProximityTest {
    @Test
    fun fingersWorkWhenThePenWasNeverSeen() {
        assertFalse(PenProximity().near(1_000L))
    }

    @Test
    fun penWithoutHoverKeepsTheLongGraceAfterContact() {
        val pen = PenProximity().apply { touched(1_000L) }
        assertTrue(pen.near(1_000L + PenProximity.CONTACT_GRACE_MS - 1))
        assertFalse(pen.near(1_000L + PenProximity.CONTACT_GRACE_MS))
    }

    @Test
    fun hoveringPenBlocksFingersOnlyShortlyAfterItsLastHover() {
        val pen = PenProximity().apply { touched(1_000L); hovered(1_050L); hovered(1_100L) }
        assertTrue(pen.near(1_100L + PenProximity.HOVER_GRACE_MS - 1))
        // A finger swipe 400 ms after the pen left range works: the 700 ms contact grace is for pens that never hover.
        assertFalse(pen.near(1_500L))
    }

    @Test
    fun contactAfterHoverStillProtectsTheLandingPalm() {
        val pen = PenProximity().apply { hovered(900L); touched(1_000L) }
        assertTrue(pen.near(1_000L + PenProximity.CONTACT_GRACE_WITH_HOVER_MS - 1))
        assertFalse(pen.near(1_000L + PenProximity.CONTACT_GRACE_WITH_HOVER_MS))
    }
}
