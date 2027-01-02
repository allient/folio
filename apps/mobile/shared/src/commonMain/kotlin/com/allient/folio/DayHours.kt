package com.allient.folio

import kotlin.math.roundToInt

/** Something on a day from minute [from] to minute [to] of it, which stands in [column] of the [columns] side by side there. */
data class HourBlock<T>(val item: T, val from: Int, val to: Int, val column: Int, val columns: Int)

/** The hours of a day as the calendar draws them. */
object DayHours {
    const val MINUTES = 1_440
    private const val STEP = 15

    /** [items] with the minutes they begin and end at. Each takes at least [least] minutes of room, so its name can be read; those that would lie over each other share the width. */
    fun <T> lay(items: List<Triple<T, Int, Int>>, least: Int): List<HourBlock<T>> {
        val placed = ArrayList<HourBlock<T>>()
        // The ends of the columns of the things that touch, one after another.
        val ends = ArrayList<Int>(); var first = 0
        fun close() { for (at in first until placed.size) placed[at] = placed[at].copy(columns = ends.size); first = placed.size; ends.clear() }
        val inside = items.map { (item, from, to) -> val start = from.coerceIn(0, MINUTES - least); Triple(item, start, to.coerceIn(start + least, MINUTES)) }
        for ((item, from, to) in inside.sortedWith(compareBy({ it.second }, { -it.third }))) {
            if (ends.isNotEmpty() && ends.all { it <= from }) close()
            val column = ends.indexOfFirst { it <= from }.let { if (it < 0) ends.size.also { ends += 0 } else it }
            ends[column] = to
            placed += HourBlock(item, from, to, column, 1)
        }
        close()
        return placed
    }

    /** Things done close together, as one from minute [from] to minute [to], in the order they were begun. */
    class Group<T>(val items: List<Triple<T, Int, Int>>, val from: Int, val to: Int)

    /** [items] with those put together that would lie over each other when each takes at least [least] minutes, and the [same] thing again after a short pause. */
    fun <T> gather(items: List<Triple<T, Int, Int>>, least: Int, same: (T, T) -> Boolean): List<Group<T>> = buildList {
        for (item in items.sortedBy { it.second }) {
            val from = item.second.coerceIn(0, MINUTES - least); val to = item.third.coerceIn(from + least, MINUTES)
            val last = lastOrNull()
            if (last != null && (from < last.to || from <= last.to + least && last.items.all { same(it.first, item.first) })) set(lastIndex, Group(last.items + item, last.from, maxOf(last.to, to)))
            else add(Group(listOf(item), from, to))
        }
    }

    /** [stretch] in minutes of [day], or null when it is on other days. [minuteOf] gives the minutes of local time since 1970 of an instant. */
    fun on(day: Int, stretch: Stretch, minuteOf: (Long) -> Long): IntRange? {
        val start = day * CalendarEvent.DAY_MINUTES
        val from = minuteOf(stretch.from) - start; val to = minuteOf(stretch.to) - start
        return if (to < 0 || from >= MINUTES) null else from.coerceAtLeast(0).toInt()..to.coerceAtMost(MINUTES.toLong()).toInt()
    }

    /** Where something from minute [from] that lasts [length] begins when it is dragged [by] minutes: at a quarter of an hour, and all of it on its day. */
    fun moved(from: Int, length: Int, by: Float): Int {
        if (kotlin.math.abs(by) < STEP / 2f) return from
        return (((from + by) / STEP).roundToInt() * STEP).coerceIn(0, (MINUTES - maxOf(length, STEP)) / STEP * STEP)
    }

    /** The hour a day opens at: one before [now] on today, else one before the first thing there, else the morning. */
    fun opening(first: Int?, now: Int?): Int = ((now ?: first ?: (8 * 60)) / 60 - 1).coerceIn(0, 23)
}
