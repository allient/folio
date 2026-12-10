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

    @Test fun theHandleScrollsByPartsOfAPageNotWholePages() {
        // 12 pages, 2 on screen: the handle's whole track moves the list through 10 pages.
        assertEquals(FastScrollPosition(0, 0f), fastScrollPosition(0f, 2f, 12))
        assertEquals(FastScrollPosition(5, 0f), fastScrollPosition(.5f, 2f, 12))
        assertEquals(FastScrollPosition(5, .5f), fastScrollPosition(.55f, 2f, 12))
        assertEquals(10, fastScrollPosition(1f, 2f, 12).index)
    }

    @Test fun theHandleAndTheListAgreeOnWhereTheyAre() {
        for (fraction in listOf(0f, .13f, .5f, .77f, 1f)) {
            val position = fastScrollPosition(fraction, 2f, 12)
            assertEquals(fraction, fastScrollFraction(position.index, position.within, 2f, 12), .002f)
        }
    }

    @Test fun aListThatFitsDoesNotMove() {
        assertEquals(FastScrollPosition(0, 0f), fastScrollPosition(.8f, 3f, 3))
        assertEquals(FastScrollPosition(0, 0f), fastScrollPosition(.5f, 2f, 0))
    }
}
