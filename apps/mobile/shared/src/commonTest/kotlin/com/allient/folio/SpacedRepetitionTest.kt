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
        assertEquals(0, SpacedRepetition.interval(null, Grade.Again))
        assertEquals(1, SpacedRepetition.interval(null, Grade.Hard))
        assertEquals(1, SpacedRepetition.interval(null, Grade.Good))
        assertEquals(4, SpacedRepetition.interval(null, Grade.Easy))
        val good = SpacedRepetition.next(null, Grade.Good, today)
        assertEquals(Review(today + 1, 1, 2500, 1, 0), good)
    }

    @Test fun goodReviewsGrowByEase() {
        var card: Review? = null
        val days = mutableListOf<Int>()
        repeat(5) { card = SpacedRepetition.next(card, Grade.Good, today); days += card!!.interval }
        assertEquals(listOf(1, 3, 8, 20, 50), days)
    }

    @Test fun buttonsAreOrdered() {
        val cards = listOf(null, Review(today, 1, 2500, 1), Review(today, 10, 2300, 4), Review(today, 3, 1300, 2))
        for (card in cards) {
            val hard = SpacedRepetition.interval(card, Grade.Hard); val good = SpacedRepetition.interval(card, Grade.Good)
            val easy = SpacedRepetition.interval(card, Grade.Easy)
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
    }

    @Test fun easeHasAFloor() {
        var card: Review? = Review(today, 5, 1400, 3)
        repeat(4) { card = SpacedRepetition.next(card, Grade.Hard, today) }
        assertEquals(SpacedRepetition.MIN_EASE, card!!.ease)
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
        assertNull(SpacedRepetition.decode(""))
        assertNull(SpacedRepetition.decode("hello"))
        assertEquals(Review(5, 0, SpacedRepetition.MIN_EASE, 0, 0), SpacedRepetition.decode("d=5;i=-3;e=12;r=-1"))
    }
}
