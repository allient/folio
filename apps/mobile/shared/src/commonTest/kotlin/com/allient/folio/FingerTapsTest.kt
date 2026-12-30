package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class FingerTapsTest {
    private val taps = FingerTaps(20f)

    private fun tap(fingers: Int, at: Long, lasts: Long = 80, slide: Float = 0f): Int {
        for (finger in 1L..fingers) taps.down(finger, finger * 100f, 0f, at + finger * 10)
        taps.moved(1, 100f + slide, 0f)
        return (1L..fingers).map { taps.up(it, at + lasts + it) }.last()
    }

    @Test fun twoTapsWithTwoFingersCount() { assertEquals(0, tap(2, 0)); assertEquals(2, tap(2, 250)) }
    @Test fun twoTapsWithThreeFingersCount() { assertEquals(0, tap(3, 0)); assertEquals(3, tap(3, 250)) }
    @Test fun fourQuickTapsAreTwoDoubleTaps() { assertEquals(listOf(0, 2, 0, 2), (0L..3).map { tap(2, it * 250) }) }
    @Test fun oneFingerNeverCounts() { tap(1, 0); assertEquals(0, tap(1, 250)) }
    @Test fun fourFingersNeverCount() { tap(4, 0); assertEquals(0, tap(4, 250)) }
    @Test fun differentTapsDoNotMix() { tap(2, 0); assertEquals(0, tap(3, 250)); assertEquals(3, tap(3, 500)) }
    @Test fun slowTapsDoNotCount() { tap(2, 0); assertEquals(0, tap(2, 900)) }
    @Test fun aRestingHandDoesNotCount() { tap(2, 0, lasts = 600); assertEquals(0, tap(2, 800)) }
    @Test fun aPinchDoesNotCount() { tap(2, 0, slide = 60f); assertEquals(0, tap(2, 250)) }
    @Test fun thePenSpoilsIt() { tap(2, 0); taps.spoil(); assertEquals(0, tap(2, 250)) }
}
