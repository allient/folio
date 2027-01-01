package com.allient.folio

/** [recent] with [choice] moved to the front, without duplicates, at most [limit] long (most recent first). */
fun withRecentChoice(recent: List<String>, choice: String, limit: Int = 4): List<String> =
    (listOf(choice) + recent.filter { it != choice }).take(limit)

/** True when the trimmed [query] is empty or appears in any of [fields], ignoring case. */
fun matchesSearch(query: String, vararg fields: String): Boolean {
    val needle = query.trim()
    return needle.isEmpty() || fields.any { it.contains(needle, ignoreCase = true) }
}

/** Where [query] stands in [text], as [matchesSearch] finds it; nothing for an empty one. */
fun searchPlaces(text: String, query: String): List<IntRange> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return generateSequence(text.indexOf(needle, ignoreCase = true)) { text.indexOf(needle, it + needle.length, ignoreCase = true) }
        .takeWhile { it >= 0 }.map { it until it + needle.length }.toList()
}
