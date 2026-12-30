package com.allient.folio.reader

import kotlin.math.max
import kotlin.math.min

/**
 * Counts the time somebody really reads. A book left open counts for [idle] after the last touch, page turn or spoken
 * word and then stops, so a tablet forgotten on the table adds minutes, not hours. Times are of a clock that never jumps.
 */
class ReadingClock(private val idle: Long = 5 * 60_000L) {
    private var counted = -1L
    private var touched = -1L
    private var waiting = 0L
    val running get() = counted >= 0

    fun start(now: Long) { counted = now; touched = now; waiting = 0 }

    /** Somebody is there. What passed since the reading was given up is left out. */
    fun touch(now: Long) {
        if (!running) return
        if (now - touched > idle) { waiting += max(0L, touched + idle - counted); counted = now }
        touched = now
    }

    /** The reading time since the last call. */
    fun take(now: Long): Long {
        if (!running) return 0
        val end = min(now, touched + idle)
        val time = waiting + max(0L, end - counted)
        waiting = 0; counted = max(counted, end)
        return time
    }

    fun stop(now: Long): Long = take(now).also { counted = -1 }
}

/** A stretch of reading to add to the statistics. [day] is the local date as days since 1970. */
class ReadingTime(val book: ReaderDocument, val day: Int, val at: Long, val millis: Long, val progress: Double, val atEnd: Boolean)

data class ReadBook(val hash: String, val title: String, val author: String, val format: String, val millis: Long,
                    val progress: Double, val firstRead: Long, val lastRead: Long, /** 0 until the end was reached. */ val finishedAt: Long)

/** Everything a statistics page needs. [days]: reading time by day (days since 1970); a day without reading is not in it. */
data class ReadingSummary(val today: Int, val days: Map<Int, Long>, val books: List<ReadBook>, val annotations: Int) {
    val total get() = days.values.sum()
    val todayMillis get() = days[today] ?: 0L
    /** Newest first. */
    val finished get() = books.filter { it.finishedAt > 0 }.sortedByDescending { it.finishedAt }
    /** The seven days that start with [firstDay], in order. */
    fun week(firstDay: Int): List<Long> = List(7) { days[firstDay + it] ?: 0L }
    /** The average of the days of that week that have come. */
    fun weekAverage(firstDay: Int): Long = (min(today, firstDay + 6) - firstDay + 1).let { if (it <= 0) 0L else week(firstDay).sum() / it }
}
