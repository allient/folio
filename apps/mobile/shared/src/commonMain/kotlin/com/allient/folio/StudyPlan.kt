package com.allient.folio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What a step of a study session is about. The names are saved with a running session: never rename them. */
enum class StudyStepKind { Review, Read, Map, Write }

/**
 * One step of a session. [target] is what it opens: the first notebook with due cards, a book, an infinite canvas or a notebook.
 * [detail] is the number a step shows: the cards to review, or the page to go on from (0 for none).
 */
data class StudyStep(val kind: StudyStepKind, val target: String, val title: String, val minutes: Int, val detail: Int = 0)

/** A notebook's cards on a given day. [remembered] ones were answered and are not due yet; the first of them comes back on [next] (a day since 1970-01-01, 0 for none). */
data class CardCount(val notebookId: String, val title: String, val folderId: String?, val due: Int, val remembered: Int, val total: Int, val next: Int = 0)

/** A book, canvas or notebook the person could go on with; [kind] says which when it is on their own list. */
data class StudyMaterial(val id: String, val title: String, val openedAt: Long, val page: Int = 0, val kind: StudyStepKind = StudyStepKind.Read)

/**
 * What the person changed about Study. [items] is their own list, the ids of books and notes and [CARDS] for the review,
 * or null while Folio suggests what to study. The cards of the notebooks in [leftOut] are never asked.
 */
data class StudyChoice(val items: List<String>? = null, val leftOut: Set<String> = emptySet()) {
    /** The list with [id] put on it or taken off, starting from what [shown] is on the screen now. */
    fun toggled(id: String, shown: List<String>): StudyChoice = (items ?: shown).let { copy(items = if (id in it) it - id else it + id) }
    fun withCards(notebook: String, asked: Boolean): StudyChoice = copy(leftOut = if (asked) leftOut - notebook else leftOut + notebook)

    fun encode(): String = listOf("1", leftOut.joinToString("\t"), items?.joinToString("\t") ?: "", if (items == null) "suggested" else "own").joinToString("\n")

    companion object {
        const val CARDS = "cards"
        fun decode(text: String): StudyChoice {
            val lines = text.split('\n')
            if (lines.size != 4 || lines[0] != "1") return StudyChoice()
            fun ids(line: String) = line.split('\t').filter { it.isNotEmpty() }.distinct()
            return StudyChoice(if (lines[3] == "own") ids(lines[2]) else null, ids(lines[1]).toSet())
        }
    }
}

/**
 * The next study session, built from what is already in the library: cards that are due, the book being read and the
 * canvas worked on last. A suggestion, never a duty: any step can be skipped, and nothing is counted against anyone.
 */
object StudyPlan {
    /** Session lengths the person can choose, in minutes. */
    val lengths = listOf(25, 50, 80)
    const val DEFAULT_LENGTH = 50
    /** Every step is a whole number of these, so it ends on a mark of the ruler. */
    const val TICK_MINUTES = 5
    private const val CARDS_PER_MINUTE = 2.5f
    private const val MAP_MINUTES = 15

    /**
     * Splits [length] minutes. Cards come first, because they are what is forgotten if skipped, for at most 40 % of the
     * time; a map closes sessions of 50 minutes and more; reading takes the rest. With nothing to read or map the
     * others grow, and with nothing at all the plan is empty.
     */
    fun build(length: Int, cards: List<CardCount>, book: StudyMaterial?, canvas: StudyMaterial?): List<StudyStep> {
        val total = max(TICK_MINUTES, length / TICK_MINUTES * TICK_MINUTES)
        val due = cards.sumOf { it.due }
        val review = reviewMinutes(due, total, alone = book == null && canvas == null)
        val rest = total - review
        val map = when {
            canvas == null || rest <= 0 -> 0
            book == null -> rest
            total >= 50 && rest >= MAP_MINUTES * 2 -> MAP_MINUTES
            else -> 0
        }
        val read = if (book == null) 0 else rest - map
        return buildList {
            if (review > 0) add(StudyStep(StudyStepKind.Review, order(cards).first().notebookId, "", review, due))
            if (read > 0) add(StudyStep(StudyStepKind.Read, book!!.id, book.title, read, book.page))
            if (map > 0) add(StudyStep(StudyStepKind.Map, canvas!!.id, canvas.title, map))
        }
    }

    /**
     * [length] minutes for the person's own list: cards first when [review] is on it, the rest shared by the [materials]
     * in their order. Each gets at least [TICK_MINUTES], so a long list makes a longer session instead of losing something.
     */
    fun own(length: Int, cards: List<CardCount>, materials: List<StudyMaterial>, review: Boolean): List<StudyStep> {
        val total = max(TICK_MINUTES, length / TICK_MINUTES * TICK_MINUTES)
        val due = if (review) cards.sumOf { it.due } else 0
        val first = reviewMinutes(due, total, alone = materials.isEmpty())
        val marks = max(materials.size, (total - first) / TICK_MINUTES)
        return buildList {
            if (first > 0) add(StudyStep(StudyStepKind.Review, order(cards).first().notebookId, "", first, due))
            materials.forEachIndexed { i, it -> add(StudyStep(it.kind, it.id, it.title, (marks / materials.size + if (i < marks % materials.size) 1 else 0) * TICK_MINUTES, it.page)) }
        }
    }

    private fun reviewMinutes(due: Int, total: Int, alone: Boolean): Int =
        if (due == 0) 0 else min(ticks(due / CARDS_PER_MINUTE), if (alone) total else max(TICK_MINUTES, floorTicks(total * .4f)))

    /** About how many minutes [due] cards take. */
    fun reviewTime(due: Int): Int = if (due <= 0) 0 else kotlin.math.ceil(due / CARDS_PER_MINUTE).toInt()

    /** The first day a card that was answered comes back, or null when none waits. */
    fun nextDue(cards: List<CardCount>): Int? = cards.map { it.next }.filter { it > 0 }.minOrNull()

    /** Notebooks in the order a review visits them: the most cards due first. */
    fun order(cards: List<CardCount>): List<CardCount> = cards.filter { it.due > 0 }.sortedWith(compareByDescending<CardCount> { it.due }.thenBy { it.title.lowercase() })

    private fun ticks(minutes: Float) = max(1, kotlin.math.ceil(minutes / TICK_MINUTES).toInt()) * TICK_MINUTES
    private fun floorTicks(minutes: Float) = (minutes / TICK_MINUTES).toInt() * TICK_MINUTES

    /** Whole days from [today] to [exam] (both days since 1970-01-01), or null when it is over or not set (0). */
    fun daysLeft(exam: Int, today: Int): Int? = if (exam <= 0 || exam < today) null else exam - today

    /** The part of [total] cards that is [remembered], 0 to 1. */
    fun progress(remembered: Int, total: Int): Float = if (total <= 0) 0f else (remembered.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * A session under way: its steps, and a clock that only runs while it is not paused. All times are milliseconds from the
 * host's clock, passed in, so this is plain arithmetic and a running session can be saved and picked up again.
 */
data class StudyRun(val steps: List<StudyStep>, val step: Int = 0, val startedAt: Long, val elapsedBefore: Long = 0, val paused: Boolean = false) {
    val current: StudyStep? get() = steps.getOrNull(step)
    val totalMinutes: Int get() = steps.sumOf { it.minutes }

    /** Time spent in the current step. */
    fun elapsed(now: Long): Long = elapsedBefore + if (paused) 0 else max(0L, now - startedAt)
    /** Seconds left in the current step, rounded up so a step starts at its full length; 0 when its time is over. */
    fun secondsLeft(now: Long): Int = current?.let { max(0L, it.minutes * 60_000L - elapsed(now) + 999).div(1000).toInt() } ?: 0
    /** Where the marker is on the whole session's ruler, 0 to 1. It waits at the end of a step until the next one is started. */
    fun position(now: Long): Float {
        val total = totalMinutes.takeIf { it > 0 } ?: return 0f
        val before = steps.take(step).sumOf { it.minutes }
        val here = min((current?.minutes ?: 0) * 60_000L, elapsed(now)) / 60_000f
        return ((before + here) / total).coerceIn(0f, 1f)
    }

    fun pause(now: Long): StudyRun = if (paused) this else copy(elapsedBefore = elapsed(now), paused = true)
    fun resume(now: Long): StudyRun = if (paused) copy(startedAt = now, paused = false) else this
    /** The next step from its start, or null when this was the last. */
    fun next(now: Long): StudyRun? = if (step + 1 >= steps.size) null else copy(step = step + 1, startedAt = now, elapsedBefore = 0, paused = false)

    /** One line per value; titles are escaped, so any title survives. */
    fun encode(): String = (listOf("1", "$step", "$startedAt", "$elapsedBefore", if (paused) "1" else "0") +
        steps.map { listOf(it.kind.name, it.target, it.minutes, it.detail, escape(it.title)).joinToString("\t") }).joinToString("\n")

    companion object {
        /** [text] read back, or null when it is not a session this version knows. */
        fun decode(text: String): StudyRun? {
            val lines = text.split('\n')
            if (lines.size < 6 || lines[0] != "1") return null
            val steps = lines.drop(5).map { line ->
                val parts = line.split('\t', limit = 5)
                if (parts.size < 5) return null
                StudyStep(StudyStepKind.entries.firstOrNull { it.name == parts[0] } ?: return null, parts[1], unescape(parts[4]),
                    parts[2].toIntOrNull()?.takeIf { it in 1..600 } ?: return null, parts[3].toIntOrNull() ?: 0)
            }
            val step = lines[1].toIntOrNull()?.takeIf { it in steps.indices } ?: return null
            return StudyRun(steps, step, lines[2].toLongOrNull() ?: return null, lines[3].toLongOrNull()?.coerceAtLeast(0) ?: return null, lines[4] == "1")
        }
        private fun escape(text: String) = text.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")
        private fun unescape(text: String): String = buildString {
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\\' && i + 1 < text.length) { append(when (text[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> text[i + 1] }); i += 2 } else { append(c); i++ }
            }
        }
    }
}

/** A share as a whole percentage. */
fun percent(part: Float): Int = (part.coerceIn(0f, 1f) * 100).roundToInt()
