package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingStatisticsTest {
    @Test fun timeIsCountedWhileSomebodyReads() {
        val clock = ReadingClock(idle = 100)
        assertEquals(0, clock.take(50), "nothing is open")
        clock.start(1000)
        assertEquals(30, clock.take(1030)); assertEquals(0, clock.take(1030))
        clock.touch(1080)
        assertEquals(70, clock.stop(1100)); assertEquals(0, clock.take(1200))
    }

    @Test fun aForgottenBookStopsCounting() {
        val clock = ReadingClock(idle = 100)
        clock.start(0)
        assertEquals(100, clock.take(5000)); assertEquals(0, clock.take(9000))
        clock.touch(10_000)
        assertEquals(20, clock.take(10_020))
    }

    @Test fun whatWasReadBeforeTheBreakIsKept() {
        val clock = ReadingClock(idle = 100)
        clock.start(0); clock.touch(50); clock.touch(1000)
        assertEquals(150 + 10, clock.take(1010))
    }

    @Test fun aWeekIsAveragedOverTheDaysThatHaveCome() {
        val summary = ReadingSummary(today = 12, days = mapOf(3 to 7L, 10 to 30L, 12 to 60L), books = emptyList(), annotations = 0)
        assertEquals(97, summary.total); assertEquals(60, summary.todayMillis)
        assertEquals(listOf(30L, 0L, 60L, 0L, 0L, 0L, 0L), summary.week(10))
        assertEquals(30, summary.weekAverage(10)); assertEquals(1, summary.weekAverage(3)); assertEquals(0, summary.weekAverage(20))
    }
}
