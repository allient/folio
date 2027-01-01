package com.allient.folio

/** A time of day written among the words of an event or a to-do: "Dentist 15:00", "Call Ana at 3pm", "Class 10:00-11:30". */
class TypedTime(val title: String, val minute: Int, val length: Int) {
    companion object {
        private const val GAP = "[ \\u00A0\\u202F]?"
        private const val HALF = "(am|pm|a\\.m\\.|p\\.m\\.)"
        /** Hours, with minutes after ":" or "h", or a sign that they are hours: am, pm, Uhr. */
        private const val TIME = "(\\d{1,2})(?:[:\uFF1Ah](\\d{2}))?(?:$GAP(?:$HALF|(uhr)))?"
        private val PATTERN = Regex("(?:$TIME$GAP[-\u2013\u2014]$GAP)?$TIME", RegexOption.IGNORE_CASE)
        /** What leads to a time, in the languages of the app, and goes with it. */
        private val LEADS = Regex("(?:^|\\s)(?:@|at|a las|a la|\u00E0s|\u00E0|um|saat)\\s*$", RegexOption.IGNORE_CASE)

        /** The first time in [words], or null. With [clock24] off, "3:30" without am or pm is in the afternoon: nobody plans it at night. */
        fun read(words: String, clock24: Boolean): TypedTime? {
            for (match in PATTERN.findAll(words)) {
                val before = words.getOrNull(match.range.first - 1); val after = words.getOrNull(match.range.last + 1)
                // Part of something longer: a date, a price, a score, a name.
                if (before != null && !before.isWhitespace() && before !in "(@" || after != null && !after.isWhitespace() && after !in "),.;!?") continue
                val part = match.groupValues
                val said = part[7].ifEmpty { "" }
                fun known(at: Int) = part[at + 1].isNotEmpty() || part[at + 2].isNotEmpty() || part[at + 3].isNotEmpty()
                if (!known(5)) continue
                if (isGerman(words, match, part, clock24) || part[1].isEmpty() && !isMeant(words, match, part, clock24)) continue
                val end = minute(part[5], part[6], said, clock24) ?: continue
                if (part[1].isEmpty()) return TypedTime(without(words, match.range), end, 0)
                // "3-4pm": the first has the half of the day of the second, unless it would end before it begins.
                val from = (if (part[3].isEmpty() && said.isNotEmpty()) minute(part[1], part[2], said, clock24)?.takeIf { it < end } else null) ?: minute(part[1], part[2], part[3].ifEmpty { if (said.isEmpty()) "" else "am" }, clock24) ?: continue
                if (from < end) return TypedTime(without(words, match.range), from, end - from)
            }
            return null
        }

        /** "4 am Freitag", "3-4 am 12.1.": the German "on", where the clock has 24 hours and nobody needs am. */
        private fun isGerman(words: String, match: MatchResult, part: List<String>, clock24: Boolean): Boolean =
            clock24 && part[7].equals("am", ignoreCase = true) && match.value.dropLast(2).last().isWhitespace() && words.substring(match.range.last + 1).trimStart().firstOrNull()?.isLetterOrDigit() == true

        /** Whether a single time is one: not a verse ("John 3:16"), a scale ("1:50"), or a duration ("2h30"). */
        private fun isMeant(words: String, match: MatchResult, part: List<String>, clock24: Boolean): Boolean {
            if (part[7].isNotEmpty() || part[8].isNotEmpty() || LEADS.containsMatchIn(words.substring(0, match.range.first))) return true
            val hour = part[5].toInt()
            return when {
                match.value.contains('h', ignoreCase = true) -> hour > 6
                hour < 13 && part[6].toInt() % 5 != 0 -> false
                else -> !(clock24 && part[5].length == 1 && hour in 1..5)
            }
        }

        private fun minute(hours: String, minutes: String, half: String, clock24: Boolean): Int? {
            val hour = hours.toInt(); val minute = if (minutes.isEmpty()) 0 else minutes.toInt()
            if (minute > 59) return null
            val pm = half.startsWith("p", ignoreCase = true)
            return when {
                half.isNotEmpty() -> if (hour in 1..12) (hour % 12 + if (pm) 12 else 0) * 60 + minute else null
                hour > 23 -> null
                !clock24 && hour in 1..6 && hours.length == 1 -> (hour + 12) * 60 + minute
                else -> hour * 60 + minute
            }
        }

        /** [words] without the time; the time alone stays as it is, or the event would have no name. */
        private fun without(words: String, range: IntRange): String {
            val before = words.substring(0, range.first).replace(LEADS, " ").trim(); val after = words.substring(range.last + 1).trim().trimStart(',', '.', ';')
            return listOf(before, after.trim()).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { words.trim() }
        }
    }
}
