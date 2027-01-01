package com.allient.folio

/**
 * An event of a calendar that is not Folio's, on one of its dates. All day: [start] and [end] are days as [CalendarDays] counts
 * them, the end not included. Otherwise milliseconds since 1970. Folio only shows these and never changes them.
 */
data class OutsideEvent(val calendar: String, val title: String, val place: String, val allDay: Boolean, val start: Long, val end: Long)

/** An [event] on one day: from [minute] (-1: all day, or it began before) to [until] (-1: it has no end that day). */
data class OutsideLine(val event: OutsideEvent, val minute: Int, val until: Int)

/** A calendar that is not Folio's. */
data class OutsideCalendar(val id: String, val name: String, val colour: Int, val shown: Boolean = true)

/** Why the calendars of an account cannot be read. */
enum class CalendarProblem { Password, Offline, NotFound, Unsafe, Other }

data class CalendarAccount(val id: String, val name: String, val calendars: List<OutsideCalendar>, val updated: Long = 0, val problem: CalendarProblem? = null)

object OutsideDays {
    private const val LONGEST = 366

    /** What is on each day. [minuteOf] gives the minutes of local time since 1970 of an instant. */
    fun byDay(events: List<OutsideEvent>, minuteOf: (Long) -> Long): Map<Int, List<OutsideLine>> {
        val days = HashMap<Int, MutableList<OutsideLine>>()
        fun put(day: Int, line: OutsideLine) { if (day in CalendarDays.RANGE) days.getOrPut(day) { ArrayList() } += line }
        for (event in events) {
            if (event.allDay) { for (day in event.start until event.end.coerceIn(event.start + 1, event.start + LONGEST)) put(day.toInt(), OutsideLine(event, -1, -1)); continue }
            val from = minuteOf(event.start); val to = minuteOf(event.end).coerceAtLeast(from)
            val first = from.floorDiv(CalendarEvent.DAY_MINUTES)
            // What ends at midnight is not on the day that begins then.
            val last = (if (to > from) to - 1 else to).floorDiv(CalendarEvent.DAY_MINUTES).coerceAtMost(first + LONGEST)
            for (day in first..last) put(day.toInt(), OutsideLine(event, if (day == first) from.mod(CalendarEvent.DAY_MINUTES).toInt() else -1,
                if (day == last && to > from) (to - day * CalendarEvent.DAY_MINUTES).toInt().mod(CalendarEvent.DAY_MINUTES.toInt()) else -1))
        }
        return days.mapValues { (_, lines) -> lines.sortedWith(compareBy({ it.minute }, { it.event.title.lowercase() })) }
    }
}
