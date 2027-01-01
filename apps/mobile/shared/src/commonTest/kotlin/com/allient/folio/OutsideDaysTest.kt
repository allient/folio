package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class OutsideDaysTest {
    private val minute = 60_000L
    private fun at(day: Int, hour: Int, minutes: Int = 0) = ((day * 24L + hour) * 60 + minutes) * minute
    private fun event(title: String, start: Long, end: Long, allDay: Boolean = false) = OutsideEvent("c", title, "", allDay, start, end)
    private fun days(vararg events: OutsideEvent) = OutsideDays.byDay(events.toList()) { it / minute }.mapValues { (_, lines) -> lines.map { Triple(it.event.title, it.minute, it.until) } }

    @Test fun aDayHasWhatIsAllDayFirstAndThenByTime() = assertEquals(
        mapOf(10 to listOf(Triple("Holiday", -1, -1), Triple("Class", 9 * 60, 10 * 60 + 30), Triple("Exam", 14 * 60, 15 * 60))),
        days(event("Exam", at(10, 14), at(10, 15)), event("Class", at(10, 9), at(10, 10, 30)), event("Holiday", 10, 11, allDay = true)))

    @Test fun whatLastsLongerIsOnEachOfItsDays() {
        assertEquals(setOf(10, 11, 12), days(event("Trip", 10, 13, allDay = true)).keys)
        assertEquals(mapOf(10 to listOf(Triple("Night", 22 * 60, -1)), 11 to listOf(Triple("Night", -1, 6 * 60))), days(event("Night", at(10, 22), at(11, 6))))
        assertEquals(mapOf(10 to listOf(Triple("Party", 20 * 60, 0))), days(event("Party", at(10, 20), at(11, 0))), "midnight is not the next day")
        assertEquals(mapOf(10 to listOf(Triple("Call", 9 * 60, -1))), days(event("Call", at(10, 9), at(10, 9))), "no length")
        assertEquals(366, days(event("Endless", 10, 100_000, allDay = true)).size)
    }
}
