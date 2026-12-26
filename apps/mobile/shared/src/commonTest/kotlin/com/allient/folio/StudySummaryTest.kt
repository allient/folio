package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StudySummaryTest {
    private fun due(day: Int) = SpacedRepetition.encode(SpacedRepetition.Review(due = day, interval = 3, reps = 2))

    @Test
    fun countsWhatIsDueOnADayWithoutTheLibrary() {
        val summary = StudySummary.of(sequenceOf("", due(100), due(101), due(101), due(140), "not a review"), null)
        assertEquals(3, summary.due(100), "two never asked and the one of that day")
        assertEquals(5, summary.due(101))
        assertEquals(6, summary.due(200))
        assertEquals(2, summary.due(5))
    }

    @Test
    fun survivesBeingSaved() {
        val summary = StudySummary(mapOf(0 to 4, 20500 to 2), LastOpened("note", "id-1", "Cardiology"))
        assertEquals(summary, StudySummary.decode(summary.encode()))
        assertEquals(StudySummary(), StudySummary.decode(StudySummary().encode()))
    }

    @Test
    fun aTitleNeverBreaksTheFormat() {
        val read = StudySummary.decode(StudySummary(mapOf(3 to 1), LastOpened("book", "b", " Heart\n\tand  lungs ")).encode())
        assertEquals("Heart and lungs", read.last?.title)
        assertEquals(1, read.due(3))
    }

    @Test
    fun damagedTextCountsAsNothingDue() {
        for (text in listOf("", "2\n0:5\n", "1\nx:y,-3:4,7:-1\nweird\tid\tname")) {
            assertEquals(0, StudySummary.decode(text).due(99999))
            assertNull(StudySummary.decode(text).last)
        }
    }

    @Test
    fun theNextReminderIsAlwaysAhead() {
        assertEquals(60, DailyTime.minutesUntil(19 * 60, 18 * 60))
        assertEquals(23 * 60, DailyTime.minutesUntil(19 * 60, 20 * 60))
        assertEquals(24 * 60, DailyTime.minutesUntil(19 * 60, 19 * 60))
    }
}
