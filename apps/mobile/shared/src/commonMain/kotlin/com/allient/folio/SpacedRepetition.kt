package com.allient.folio

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Spaced repetition for study covers: every cover is a flashcard (the page with that part hidden is the question, the part
 * itself the answer). A review is rated Again, Hard, Good or Easy and the next review date follows, as in SM-2: the
 * interval grows by the card's ease, which falls when the card is hard and rises when it is easy. Days are counted from
 * 1970-01-01 in the person's time zone, passed in by the host, so this stays free of clocks.
 */
object SpacedRepetition {
    enum class Grade { Again, Hard, Good, Easy }

    /** A card's state. [ease] is in thousandths (2500 = 2.5); [interval] in days; [due] the day it is next asked. */
    data class Review(val due: Int, val interval: Int = 0, val ease: Int = START_EASE, val reps: Int = 0, val lapses: Int = 0)

    const val START_EASE = 2500
    const val MIN_EASE = 1300
    private const val MAX_INTERVAL = 36500

    /** The state after answering [grade] on [today]. Again keeps the card due today, so the session asks it again. */
    fun next(review: Review?, grade: Grade, today: Int): Review {
        val card = review ?: Review(today)
        val fresh = card.reps == 0
        return when (grade) {
            Grade.Again -> card.copy(due = today, interval = 0, reps = 0, ease = if (fresh) card.ease else max(MIN_EASE, card.ease - 200),
                lapses = card.lapses + if (fresh) 0 else 1)
            else -> {
                val interval = interval(card, grade)
                val ease = when (grade) { Grade.Hard -> max(MIN_EASE, card.ease - 150); Grade.Easy -> card.ease + 150; else -> card.ease }
                card.copy(due = today + interval, interval = interval, ease = ease, reps = card.reps + 1)
            }
        }
    }

    /** Days until the next review if [grade] is chosen now (0 for Again): shown on the rating buttons. */
    fun interval(review: Review?, grade: Grade): Int {
        val card = review ?: Review(0)
        if (grade == Grade.Again) return 0
        val good = when {
            card.reps == 0 -> 1
            card.reps == 1 -> 3
            else -> (max(card.interval, 1) * card.ease / 1000f).roundToInt()
        }.coerceAtLeast(1)
        val days = when (grade) {
            Grade.Hard -> if (card.reps == 0) 1 else (max(card.interval, 1) * 1.2f).roundToInt().coerceIn(1, max(1, good - 1))
            Grade.Good -> good
            else -> if (card.reps == 0) 4 else max(good + 1, (good * 1.3f).roundToInt())
        }
        return days.coerceIn(if (grade == Grade.Hard) 1 else 1, MAX_INTERVAL)
    }

    /** A card is due when it was never reviewed or its day has come. */
    fun isDue(review: Review?, today: Int): Boolean = review == null || review.due <= today

    /** Cards in the order a session asks them: overdue first, then never-reviewed ones, keeping [order] within each. */
    fun <T> queue(cards: List<T>, review: (T) -> Review?, today: Int): List<T> =
        cards.filter { isDue(review(it), today) }.sortedWith(compareBy({ review(it) == null }, { review(it)?.due ?: Int.MAX_VALUE }))

    /** The compact form kept on the cover (`d=…;i=…;e=…;r=…;l=…`). */
    fun encode(review: Review): String = "d=${review.due};i=${review.interval};e=${review.ease};r=${review.reps};l=${review.lapses}"

    /** [text] read back, or null when it is empty or not a review. Values out of range are clamped. */
    fun decode(text: String): Review? {
        if (text.isBlank()) return null
        val fields = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim().toIntOrNull() } }.toMap()
        val due = fields["d"] ?: return null
        return Review(due, (fields["i"] ?: 0).coerceIn(0, MAX_INTERVAL), (fields["e"] ?: START_EASE).coerceIn(MIN_EASE, 5000),
            (fields["r"] ?: 0).coerceAtLeast(0), (fields["l"] ?: 0).coerceAtLeast(0))
    }
}
