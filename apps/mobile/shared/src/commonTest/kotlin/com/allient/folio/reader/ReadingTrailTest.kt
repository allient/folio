package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReadingTrailTest {
    @Test fun goingBackAndForwardWalksTheSamePlaces() {
        val trail = ReadingTrail().leaving("5").leaving("40")
        val (first, once) = trail.goBack("90")!!
        assertEquals("40", first)
        val (second, twice) = once.goBack(first)!!
        assertEquals("5", second)
        assertNull(twice.goBack(second))
        val (ahead, again) = twice.goForward(second)!!
        assertEquals("40", ahead)
        assertEquals("90", again.goForward(ahead)!!.first)
    }

    @Test fun aNewJumpForgetsWhatWasAhead() {
        val (_, trail) = ReadingTrail().leaving("5").goBack("40")!!
        assertEquals(listOf("40"), trail.ahead)
        assertEquals(ReadingTrail(listOf("5")), trail.leaving("5"))
    }

    @Test fun theTrailStaysShort() {
        var trail = ReadingTrail()
        repeat(100) { trail = trail.leaving("$it") }
        assertEquals(ReadingTrail.LONGEST, trail.back.size)
        assertEquals("99", trail.back.last())
    }
}
