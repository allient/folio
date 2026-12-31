package com.allient.folio

import com.allient.folio.SpacedRepetition.Grade
import com.allient.folio.SpacedRepetition.Review
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpacedRepetitionTest {
    private val today = 20_000

    @Test fun newCardIntervals() {
        assertEquals(listOf(0, 1, 2, 8), Grade.entries.map { SpacedRepetition.interval(null, it, today) })
        assertEquals(Review(today + 2, 2, 2500, 1, 0, 231, 2118), SpacedRepetition.next(null, Grade.Good, today))
    }

    /** The first reviews of a card always answered Good on its day, as py-fsrs 6 gives them without its learning steps. */
    @Test fun goodReviewsGrowMoreEachTime() {
        var card: Review? = null; var day = today
        val days = mutableListOf<Int>()
        repeat(5) { card = SpacedRepetition.next(card, Grade.Good, day); day = card!!.due; days += card!!.interval }
        assertEquals(listOf(2, 11, 46, 163, 497), days)
    }

    @Test fun aCardIsRememberedNineTimesInTenOnItsDay() {
        for (s in listOf(1.0, 7.0, 120.0)) assertEquals(.9, SpacedRepetition.retrievability(s.toInt(), s), 1e-9)
    }

    @Test fun buttonsAreOrdered() {
        val cards = listOf(null, Review(today, 1, 2500, 1), Review(today, 10, 2300, 4), Review(today, 3, 1300, 2), Review(today - 30, 10, 2300, 4, 1, 900, 9000), Review(today, 0, 2300, 0, 2, 40, 8000))
        for (card in cards) {
            val hard = SpacedRepetition.interval(card, Grade.Hard, today); val good = SpacedRepetition.interval(card, Grade.Good, today)
            val easy = SpacedRepetition.interval(card, Grade.Easy, today)
            assertTrue(hard in 1..good && good < easy, "$card: $hard $good $easy")
        }
    }

    @Test fun againIsALapseAndStaysDue() {
        val learned = Review(today - 5, 10, 2500, 4, 0)
        val again = SpacedRepetition.next(learned, Grade.Again, today)
        assertEquals(today, again.due); assertEquals(0, again.reps); assertEquals(1, again.lapses); assertEquals(2300, again.ease)
        assertTrue(SpacedRepetition.isDue(again, today))
        // A new card answered Again is not a lapse.
        assertEquals(0, SpacedRepetition.next(null, Grade.Again, today).lapses)
        // Known right after, it comes back tomorrow or a few days on, not when it would have before.
        assertTrue(SpacedRepetition.next(again, Grade.Good, today).interval in 1..4)
    }

    @Test fun aCardFromBeforeKeepsWhatItHadLearned() {
        // Ten days between reviews: remembered on its day, the next wait is longer than that.
        val before = SpacedRepetition.decode("d=20000;i=10;e=2500;r=4;l=0")
        val after = SpacedRepetition.next(before, Grade.Good, today)
        assertTrue(after.interval in 20..60, "$after")
        assertEquals(5, after.reps)
        // A hard card (low ease) waits less than an easy one.
        assertTrue(SpacedRepetition.interval(Review(today, 10, 1300, 4), Grade.Good, today) < SpacedRepetition.interval(Review(today, 10, 2800, 4), Grade.Good, today))
    }

    @Test fun easeHasAFloor() {
        var card: Review? = Review(today, 5, 1400, 3)
        repeat(4) { card = SpacedRepetition.next(card, Grade.Hard, today) }
        assertEquals(SpacedRepetition.MIN_EASE, card!!.ease)
    }

    @Test fun theCardsOfAnExamAreSpreadOverItsLastWeek() {
        // Two hundred well-known cards, each answered Good whenever it comes, day by day until the exam.
        for (left in listOf(40, 7, 5)) {
            val exam = today + left
            val cards = (0 until 200).associate { id -> "card-$id" to SpacedRepetition.broughtForward(Review(today + 90, 95, 2500, 5, 0, 20_000, 4000), SpacedRepetition.forNewExam(exam, today, "card-$id")!!) }.toMutableMap()
            val asked = mutableMapOf<String, Int>(); val perDay = mutableMapOf<Int, Int>()
            for (day in today + 1 until exam) for ((id, card) in cards.toMap()) if (card.due <= day) {
                cards[id] = SpacedRepetition.next(card, Grade.Good, day, SpacedRepetition.beforeExam(listOf(exam), day, id)); asked[id] = (asked[id] ?: 0) + 1; perDay[day] = (perDay[day] ?: 0) + 1
            }
            assertEquals(200, asked.size); assertTrue(asked.values.all { it == 1 }, "$left: $asked")
            assertTrue(perDay.values.max() < 200 * 2 / minOf(7, left - 1), "$left: $perDay")
        }
    }

    @Test fun aNearExamDoesNotHideALaterOne() {
        val known = Review(today, 200, 2500, 5, 0, 20_000, 4000)
        for (near in listOf(today, today + 1)) {
            val latest = SpacedRepetition.beforeExam(listOf(near, today + 20), today, "a")!!
            assertTrue(latest in today + 13..today + 19); assertEquals(latest, SpacedRepetition.next(known, Grade.Good, today, latest).due)
        }
        assertNull(SpacedRepetition.beforeExam(emptyList(), today, "a")); assertNull(SpacedRepetition.forNewExam(today + 1, today, "a"))
        assertEquals(today + 1, SpacedRepetition.forNewExam(today + 2, today, "a"))
    }

    @Test fun aNewExamBringsCardsForwardAndTheyKeepWhatTheyHadLearned() {
        // Rated before FSRS, a year between reviews: after the exam it goes on from a year, not from two weeks.
        val far = SpacedRepetition.decode("d=${today + 360};i=365;e=2500;r=8;l=0")!!
        val moved = SpacedRepetition.decode(SpacedRepetition.encode(SpacedRepetition.broughtForward(far, today + 9)))!!
        assertEquals(today + 9, moved.due); assertEquals(today - 5, moved.due - moved.interval, "the day of the last review")
        assertTrue(SpacedRepetition.interval(moved, Grade.Good, today + 9) > 365)
        val near = Review(today + 5, 6, 2500, 2); assertEquals(near, SpacedRepetition.broughtForward(near, today + 30))
    }

    @Test fun dueAndQueue() {
        assertTrue(SpacedRepetition.isDue(null, today))
        assertFalse(SpacedRepetition.isDue(Review(today + 1), today))
        val cards = listOf("new" to null, "later" to Review(today + 3), "old" to Review(today - 4), "now" to Review(today))
        assertEquals(listOf("old", "now", "new"), SpacedRepetition.queue(cards, { it.second }, today).map { it.first })
    }

    @Test fun encodeRoundTrip() {
        val review = Review(20123, 17, 2350, 6, 2)
        assertEquals("d=20123;i=17;e=2350;r=6;l=2", SpacedRepetition.encode(review))
        assertEquals(review, SpacedRepetition.decode(SpacedRepetition.encode(review)))
        val rated = Review(20123, 17, 2350, 6, 2, 1834, 5120)
        assertEquals("d=20123;i=17;e=2350;r=6;l=2;s=1834;f=5120", SpacedRepetition.encode(rated))
        assertEquals(rated, SpacedRepetition.decode(SpacedRepetition.encode(rated)))
        assertNull(SpacedRepetition.decode(""))
        assertNull(SpacedRepetition.decode("hello"))
        assertEquals(Review(5, 0, SpacedRepetition.MIN_EASE, 0, 0), SpacedRepetition.decode("d=5;i=-3;e=12;r=-1"))
    }
}
