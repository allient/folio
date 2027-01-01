package com.allient.folio

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Spaced repetition for study covers: every cover is a flashcard (the page with that part hidden is the question, the part
 * itself the answer). A review is rated Again, Hard, Good or Easy and the next day follows from FSRS-6 with its published
 * default weights: a card has a stability (the days after which it is remembered nine times in ten) and a difficulty, and
 * comes back when that chance is reached. Cards answered before Folio used FSRS start from their interval and ease. Days
 * are counted from 1970-01-01 in the person's time zone, passed in by the host, so this stays free of clocks.
 */
object SpacedRepetition {
    enum class Grade { Again, Hard, Good, Easy }

    /**
     * A card's state. [interval] in days; [due] the day it is next asked. [stability] is in hundredths of a day and
     * [difficulty] in thousandths (1000 to 10000), both 0 until the card is rated with FSRS. [ease], in thousandths, is
     * kept as before for versions of Folio that schedule by it.
     */
    data class Review(val due: Int, val interval: Int = 0, val ease: Int = START_EASE, val reps: Int = 0, val lapses: Int = 0, val stability: Int = 0, val difficulty: Int = 0)

    const val START_EASE = 2500
    const val MIN_EASE = 1300
    private const val MAX_INTERVAL = 36500
    private const val MAX_STABILITY = MAX_INTERVAL * 100

    /** The default weights of FSRS-6 (Open Spaced Repetition, fitted on the reviews of many people). */
    private val W = doubleArrayOf(.212, 1.2931, 2.3065, 8.2956, 6.4133, .8334, 3.0194, .001, 1.8722, .1666, .796, 1.4835, .0614, .2629, 1.6483, .6014, 1.8729, .5425, .0912, .0658, .1542)
    private val FACTOR = .9.pow(-1 / W[20]) - 1

    /** The chance of remembering after [days] with [stability] (in days): .9 when they are equal. */
    internal fun retrievability(days: Int, stability: Double): Double = (1 + FACTOR * days / stability).pow(-W[20])

    private fun startDifficulty(grade: Int) = W[4] - exp(W[5] * (grade - 1)) + 1

    /** Stability (days) and difficulty of a card. Before FSRS the interval said how long it lasted and the ease how hard it was. */
    private fun known(card: Review): Pair<Double, Double> = (if (card.stability > 0) card.stability / 100.0 else max(card.interval, 1).toDouble()) to
        (if (card.difficulty > 0) card.difficulty / 1000.0 else (5 + (START_EASE - card.ease) / 240.0).coerceIn(1.0, 10.0))

    /** Stability (days) and difficulty after answering [grade] on [today]. */
    private fun memory(card: Review?, grade: Grade, today: Int): Pair<Double, Double> {
        val g = grade.ordinal + 1
        val new = card == null || (card.stability == 0 && card.reps == 0 && card.lapses == 0)
        if (new) return W[g - 1] to startDifficulty(g).coerceIn(1.0, 10.0)
        card!!
        val (s, d) = known(card)
        val days = (today - (card.due - card.interval)).coerceAtLeast(0)
        val stability = if (days == 0) {
            val growth = exp(W[17] * (g - 3 + W[18])) * s.pow(-W[19])
            s * if (grade == Grade.Again) growth else max(growth, 1.0)
        } else {
            val r = retrievability(days, s)
            if (grade == Grade.Again) min(W[11] * d.pow(-W[12]) * ((s + 1).pow(W[13]) - 1) * exp((1 - r) * W[14]), s / exp(W[17] * W[18]))
            else s * (1 + exp(W[8]) * (11 - d) * s.pow(-W[9]) * (exp((1 - r) * W[10]) - 1) *
                (if (grade == Grade.Hard) W[15] else 1.0) * (if (grade == Grade.Easy) W[16] else 1.0))
        }
        val moved = d - W[6] * (g - 3) * (10 - d) / 9
        return stability to (W[7] * startDifficulty(4) + (1 - W[7]) * moved).coerceIn(1.0, 10.0)
    }

    /** The state after answering [grade] on [today]. Again keeps the card due today, so the session asks it again. [latest] as in [interval]. */
    fun next(review: Review?, grade: Grade, today: Int, latest: Int? = null): Review {
        val card = review ?: Review(today)
        val fresh = card.reps == 0
        val (s, d) = memory(review, grade, today)
        val stability = (s * 100).roundToInt().coerceIn(1, MAX_STABILITY); val difficulty = (d * 1000).roundToInt()
        if (grade == Grade.Again) return card.copy(due = today, interval = 0, reps = 0, ease = if (fresh) card.ease else max(MIN_EASE, card.ease - 200),
            lapses = card.lapses + if (fresh) 0 else 1, stability = stability, difficulty = difficulty)
        val interval = interval(review, grade, today, latest)
        val ease = when (grade) { Grade.Hard -> max(MIN_EASE, card.ease - 150); Grade.Easy -> min(5000, card.ease + 150); else -> card.ease }
        return card.copy(due = today + interval, interval = interval, ease = ease, reps = card.reps + 1, stability = stability, difficulty = difficulty)
    }

    /**
     * Days until the next review if [grade] is chosen on [today] (0 for Again): shown on the rating buttons. With [latest],
     * the last day the card should be asked before an exam ([beforeExam]), it never comes later than that.
     */
    fun interval(review: Review?, grade: Grade, today: Int, latest: Int? = null): Int {
        if (grade == Grade.Again) return 0
        fun days(of: Grade) = memory(review, of, today).first.coerceAtMost(MAX_INTERVAL.toDouble()).roundToInt().coerceAtLeast(1)
        val good = days(Grade.Good)
        val free = when (grade) { Grade.Hard -> min(days(Grade.Hard), good); Grade.Good -> good; else -> max(days(Grade.Easy), good + 1) }.coerceAtMost(MAX_INTERVAL)
        return if (latest != null && latest > today) min(free, latest - today) else free
    }

    /** The day of its last review before [exam] that card [id] has: one of the seven days before it, always the same one, so the cards are spread over the week. */
    private fun lastReview(exam: Int, id: String) = exam - 1 - (id.hashCode() and Int.MAX_VALUE) % 7

    /**
     * The day by which card [id], rated on [today], has to be asked again for the next of the [exams], or null. From its
     * last review on, an exam asks nothing more of a card, or all of them would come back together the evening before.
     */
    fun beforeExam(exams: List<Int>, today: Int, id: String): Int? = exams.map { lastReview(it, id) }.filter { it > today }.minOrNull()

    /** The day to ask card [id] for a newly set [exam]: its last review, or when that day is over one of those left. Null without a day left. */
    fun forNewExam(exam: Int, today: Int, id: String): Int? =
        if (exam - today < 2) null else lastReview(exam, id).takeIf { it > today } ?: (today + 1 + (id.hashCode() and Int.MAX_VALUE) % (exam - 1 - today))

    /** [review] moved to come back on [latest] when it would come after that, or as it is. What is known of the card stays, also of one rated before FSRS. */
    fun broughtForward(review: Review, latest: Int): Review {
        if (review.due <= latest || review.reps == 0) return review
        val (s, d) = known(review)
        return review.copy(due = latest, interval = (review.interval - (review.due - latest)).coerceAtLeast(0),
            stability = (s * 100).roundToInt().coerceIn(1, MAX_STABILITY), difficulty = (d * 1000).roundToInt())
    }

    /** A card is due when it was never reviewed or its day has come. */
    fun isDue(review: Review?, today: Int): Boolean = review == null || review.due <= today

    /** Cards in the order a session asks them: overdue first, then never-reviewed ones, keeping [order] within each. */
    fun <T> queue(cards: List<T>, review: (T) -> Review?, today: Int): List<T> =
        cards.filter { isDue(review(it), today) }.sortedWith(compareBy({ review(it) == null }, { review(it)?.due ?: Int.MAX_VALUE }))

    /** The compact form kept on the cover (`d=…;i=…;e=…;r=…;l=…`, and `s`, `f` for FSRS once rated with it). Older versions skip what they don't know. */
    fun encode(review: Review): String = "d=${review.due};i=${review.interval};e=${review.ease};r=${review.reps};l=${review.lapses}" +
        if (review.stability > 0) ";s=${review.stability};f=${review.difficulty}" else ""

    /** [text] read back, or null when it is empty or not a review. Values out of range are clamped. */
    fun decode(text: String): Review? {
        if (text.isBlank()) return null
        val fields = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim().toIntOrNull() } }.toMap()
        val due = fields["d"] ?: return null
        return Review(due, (fields["i"] ?: 0).coerceIn(0, MAX_INTERVAL), (fields["e"] ?: START_EASE).coerceIn(MIN_EASE, 5000),
            (fields["r"] ?: 0).coerceAtLeast(0), (fields["l"] ?: 0).coerceAtLeast(0),
            (fields["s"] ?: 0).coerceIn(0, MAX_STABILITY), (fields["f"] ?: 0).let { if (it <= 0) 0 else it.coerceIn(1000, 10_000) })
    }
}
