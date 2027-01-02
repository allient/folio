package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DayHoursTest {
    @Test fun whatIsDraggedBeginsAtAQuarterAndStaysOnItsDay() {
        assertEquals(10 * 60 + 15, DayHours.moved(9 * 60, 60, 78f)); assertEquals(9 * 60 + 7, DayHours.moved(9 * 60 + 7, 60, 6f), "hardly moved")
        assertEquals(0, DayHours.moved(60, 30, -500f)); assertEquals(23 * 60, DayHours.moved(22 * 60, 60, 900f)); assertEquals(23 * 60 + 45, DayHours.moved(22 * 60, 0, 900f))
    }

    private fun places(vararg items: Triple<String, Int, Int>) = DayHours.lay(items.toList(), 30).associate { it.item to listOf(it.from, it.to, it.column, it.columns) }

    @Test fun whatOverlapsSharesTheWidthAndTheRestHasItAll() {
        val placed = places(Triple("class", 540, 630), Triple("call", 600, 660), Triple("lunch", 720, 780), Triple("walk", 630, 660))
        assertEquals(mapOf("class" to listOf(540, 630, 0, 2), "call" to listOf(600, 660, 1, 2), "walk" to listOf(630, 660, 0, 2), "lunch" to listOf(720, 780, 0, 1)), placed)
    }

    @Test fun whatWasDoneCloseTogetherIsOneThing() {
        fun groups(vararg items: Triple<String, Int, Int>) = DayHours.gather(items.toList(), 45) { a, b -> a == b }.map { group -> Triple(group.items.map { it.first }, group.from, group.to) }
        assertEquals(listOf(Triple(listOf("a", "b", "c"), 600, 675), Triple(listOf("d"), 675, 720)), groups(Triple("b", 615, 620), Triple("a", 600, 605), Triple("c", 630, 640), Triple("d", 675, 680)))
        // The same note again after a pause, but not another one, and not after a long time.
        assertEquals(listOf(Triple(listOf("a", "a"), 600, 715), Triple(listOf("a"), 800, 845)), groups(Triple("a", 600, 610), Triple("a", 670, 675), Triple("a", 800, 801)))
        assertEquals(listOf(Triple(listOf("z"), 1_395, 1_440)), groups(Triple("z", 1_438, 1_440)))
    }

    @Test fun aMomentTakesALineAlsoAtTheEndOfTheDay() {
        assertEquals(mapOf("a" to listOf(100, 130, 0, 1), "z" to listOf(1_410, 1_440, 0, 1)), places(Triple("a", 100, 100), Triple("z", 1_438, 1_440)))
    }

    @Test fun aStretchIsCutAtTheEndsOfItsDay() {
        val minute = 60_000L; val day = 1_440 * minute
        fun on(at: Int, from: Long, to: Long) = DayHours.on(at, Stretch(from, to)) { it / minute }
        assertEquals(60..90, on(2, 2 * day + 60 * minute, 2 * day + 90 * minute))
        assertEquals(0..10, on(2, 2 * day - 5 * minute, 2 * day + 10 * minute)); assertEquals(1_435..1_440, on(1, 2 * day - 5 * minute, 2 * day + 10 * minute))
        assertNull(on(3, 2 * day, 2 * day + 10 * minute))
    }

    @Test fun workWithShortPausesIsOneStretch() {
        val minute = 60_000L
        assertEquals(listOf(Stretch(0, 20 * minute), Stretch(60 * minute, 60 * minute)), Stretch.joined(listOf(Stretch(60 * minute, 60 * minute), Stretch(10 * minute, 20 * minute), Stretch(0, 5 * minute))))
    }

    @Test fun anEventEndsOnItsDay() {
        assertEquals(630, CalendarEvent("e", 10, "", 540, length = 90).until); assertEquals(1_440, CalendarEvent("e", 10, "", 1_400, length = 90).until)
        assertEquals(-1, CalendarEvent("e", 10, "", 540).until); assertEquals(-1, CalendarEvent("e", 10, "", length = 90).until)
    }

    @Test fun theDayOpensALittleBeforeNowOrTheFirstThing() {
        assertEquals(13, DayHours.opening(540, 14 * 60 + 20)); assertEquals(8, DayHours.opening(540, null)); assertEquals(7, DayHours.opening(null, null)); assertEquals(0, DayHours.opening(10, null))
    }
}
