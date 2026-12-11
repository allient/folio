package com.allient.folio

import com.allient.folio.FocusTimer.State
import kotlin.test.Test
import kotlin.test.assertEquals

class FocusTimerTest {
    private val eights = FocusTimer.byId("crazy-8s")!!

    @Test fun roundsCountDown() {
        assertEquals(State(1, 60, false), FocusTimer.state(eights, 0))
        assertEquals(State(1, 59, false), FocusTimer.state(eights, 1_000))
        assertEquals(State(1, 1, false), FocusTimer.state(eights, 59_500))
        assertEquals(State(2, 60, false), FocusTimer.state(eights, 60_000))
        assertEquals(State(8, 1, false), FocusTimer.state(eights, 479_001))
        assertEquals(State(8, 0, true), FocusTimer.state(eights, 480_000))
        assertEquals(State(8, 0, true), FocusTimer.state(eights, 900_000))
    }

    @Test fun singleRound() {
        val focus = FocusTimer.byId("focus-25")!!
        assertEquals(State(1, 1500, false), FocusTimer.state(focus, 0))
        assertEquals(1_500_000L, focus.totalMillis)
    }

    @Test fun clock() {
        assertEquals("0:05", FocusTimer.clock(5)); assertEquals("25:00", FocusTimer.clock(1500)); assertEquals("1:00", FocusTimer.clock(60))
    }
}
