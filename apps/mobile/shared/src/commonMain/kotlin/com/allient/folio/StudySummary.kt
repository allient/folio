package com.allient.folio

/** What was open last, for the home screen widget. [kind] is "note" or "book". */
data class LastOpened(val kind: String, val id: String, val title: String)

/**
 * The few facts the daily reminder and the home screen widget need, kept apart from the library so neither has to load it:
 * how many cards come due on which day, and what was open last. A day is counted from 1970-01-01; day 0 holds the cards
 * that were never asked, which are due on any day.
 */
data class StudySummary(val dueByDay: Map<Int, Int> = emptyMap(), val last: LastOpened? = null) {
    /** Cards to review on [today]: the ones whose day has come and the ones never asked. */
    fun due(today: Int): Int = dueByDay.entries.sumOf { (day, count) -> if (day <= today) count else 0 }

    /** Three lines: a version, `day:count` pairs, and what was open last (a title keeps to its line). */
    fun encode(): String = listOf("1", dueByDay.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" },
        last?.let { "${it.kind}\t${it.id}\t${it.title.replace(Regex("\\s+"), " ").trim()}" }.orEmpty()).joinToString("\n")

    companion object {
        /** Built from the live notebooks' covers ([reviews]: each card's saved schedule, empty when never asked). */
        fun of(reviews: Sequence<String>, last: LastOpened?): StudySummary {
            val days = HashMap<Int, Int>()
            for (text in reviews) { val day = SpacedRepetition.decode(text)?.due?.coerceAtLeast(0) ?: 0; days[day] = (days[day] ?: 0) + 1 }
            return StudySummary(days, last)
        }

        /** [text] read back; anything unreadable counts as nothing due. */
        fun decode(text: String): StudySummary {
            val lines = text.split('\n')
            if (lines.size < 3 || lines[0] != "1") return StudySummary()
            val days = lines[1].split(',').mapNotNull { pair ->
                val day = pair.substringBefore(':').toIntOrNull(); val count = pair.substringAfter(':', "").toIntOrNull()
                if (day == null || count == null || day < 0 || count <= 0) null else day to count
            }.toMap()
            val last = lines[2].split('\t', limit = 3).takeIf { it.size == 3 && it[0] in setOf("note", "book") && it[1].isNotEmpty() }
            return StudySummary(days, last?.let { LastOpened(it[0], it[1], it[2]) })
        }
    }
}

/** The clock time a daily reminder rings at, as minutes since midnight. */
object DailyTime {
    const val DEFAULT = 19 * 60
    private const val DAY = 24 * 60

    /** Minutes from [now] to the next [at] (both since midnight); a full day when it is exactly now, so it never rings twice. */
    fun minutesUntil(at: Int, now: Int): Int { val wait = ((at - now) % DAY + DAY) % DAY; return if (wait == 0) DAY else wait }
}
