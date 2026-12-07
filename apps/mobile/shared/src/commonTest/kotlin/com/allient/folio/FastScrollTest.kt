package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class FastScrollTest {
    @Test fun theEndsOfTheTrackAreTheFirstAndLastPage() {
        assertEquals(0, fastScrollIndex(0f, 200))
        assertEquals(199, fastScrollIndex(1f, 200))
        assertEquals(100, fastScrollIndex(.5f, 200))
    }

    @Test fun draggingPastTheTrackStaysInTheBook() {
        assertEquals(0, fastScrollIndex(-.4f, 10))
        assertEquals(9, fastScrollIndex(1.7f, 10))
        assertEquals(0, fastScrollIndex(.5f, 0))
    }

    @Test fun theHandleFollowsHowFarTheListHasScrolled() {
        assertEquals(0f, fastScrollFraction(first = 0, within = 0f, visible = 2f, total = 12))
        assertEquals(.5f, fastScrollFraction(first = 5, within = 0f, visible = 2f, total = 12))
        assertEquals(.55f, fastScrollFraction(first = 5, within = .5f, visible = 2f, total = 12))
        assertEquals(1f, fastScrollFraction(first = 11, within = 0f, visible = 2f, total = 12))
        assertEquals(0f, fastScrollFraction(first = 0, within = 0f, visible = 3f, total = 3))
    }
}
