package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudyPlanTest {
    private fun cards(vararg due: Int) = due.mapIndexed { i, n -> CardCount("n$i", "Notebook $i", null, n, 0, n) }
    private val book = StudyMaterial("book", "Lecture 6", 10, page = 4)
    private val canvas = StudyMaterial("map", "PV loop", 9)

    @Test
    fun aFullSessionReviewsThenReadsThenMaps() {
        val plan = StudyPlan.build(50, cards(6, 14, 4), book, canvas)
        assertEquals(listOf(StudyStepKind.Review, StudyStepKind.Read, StudyStepKind.Map), plan.map { it.kind })
        assertEquals(listOf(10, 25, 15), plan.map { it.minutes })
        assertEquals(24, plan[0].detail)
        assertEquals("n1", plan[0].target, "the notebook with the most cards comes first")
        assertEquals(4, plan[1].detail)
    }

    @Test
    fun stepsAlwaysFillTheTimeInWholeTicks() {
        for (length in StudyPlan.lengths) for (due in listOf(0, 1, 30, 900)) for (b in listOf(null, book)) for (c in listOf(null, canvas)) {
            val plan = StudyPlan.build(length, cards(due), b, c)
            if (due == 0 && b == null && c == null) { assertTrue(plan.isEmpty()); continue }
            assertTrue(plan.all { it.minutes > 0 && it.minutes % StudyPlan.TICK_MINUTES == 0 }, "$length $due $plan")
            if (b != null || c != null) assertEquals(length, plan.sumOf { it.minutes }, "$length $due $plan")
            else assertTrue(plan.sumOf { it.minutes } <= length)
        }
    }

    @Test
    fun aPileOfCardsNeverTakesTheWholeSession() {
        val plan = StudyPlan.build(50, cards(900), book, canvas)
        assertEquals(20, plan.first().minutes)
        assertTrue(plan.any { it.kind == StudyStepKind.Read })
    }

    @Test
    fun theClockStopsWhilePausedAndAStepStartsFull() {
        val run = StudyRun(StudyPlan.build(50, cards(24), book, canvas), startedAt = 1_000)
        assertEquals(600, run.secondsLeft(1_000))
        val paused = run.pause(61_000)
        assertEquals(540, paused.secondsLeft(9_000_000))
        val resumed = paused.resume(9_000_000)
        assertEquals(539, resumed.secondsLeft(9_001_000))
        val next = assertNotNull(resumed.next(9_100_000))
        assertEquals(StudyStepKind.Read, next.current?.kind)
        assertEquals(1500, next.secondsLeft(9_100_000))
        assertEquals(10f / 50, next.position(9_100_000), .0001f)
        assertNull(next.next(0)!!.next(0), "the last step has no next")
    }

    @Test
    fun theMarkerWaitsAtTheEndOfAStep() {
        val run = StudyRun(StudyPlan.build(50, cards(24), book, canvas), startedAt = 0)
        assertEquals(0, run.secondsLeft(99_000_000))
        assertEquals(10f / 50, run.position(99_000_000), .0001f)
    }

    @Test
    fun aSessionIsReadBackAsItWasSaved() {
        val odd = StudyRun(listOf(StudyStep(StudyStepKind.Read, "b", "Tabs\tand\nlines \\ too", 25, 3), StudyStep(StudyStepKind.Map, "c", "", 25)), 1, 5, 7, true)
        assertEquals(odd, StudyRun.decode(odd.encode()))
        for (broken in listOf("", "2\n0\n0\n0\n0\nRead\tb\t25\t3\tx", "1\n9\n0\n0\n0\nRead\tb\t25\t3\tx", "1\n0\n0\n0\n0\nNap\tb\t25\t3\tx")) assertNull(StudyRun.decode(broken))
    }

    @Test
    fun examsCountDownAndThenGoQuiet() {
        assertEquals(9, StudyPlan.daysLeft(109, 100))
        assertEquals(0, StudyPlan.daysLeft(100, 100))
        assertNull(StudyPlan.daysLeft(99, 100))
        assertNull(StudyPlan.daysLeft(0, 100))
    }

    @Test
    fun theirOwnListKeepsEverythingAndSharesTheTime() {
        val note = StudyMaterial("n", "Notes", 1, kind = StudyStepKind.Write)
        val plan = StudyPlan.own(50, cards(24), listOf(book, note), review = true)
        assertEquals(listOf(StudyStepKind.Review to 10, StudyStepKind.Read to 20, StudyStepKind.Write to 20), plan.map { it.kind to it.minutes })
        assertEquals(listOf(StudyStepKind.Read, StudyStepKind.Write), StudyPlan.own(50, cards(24), listOf(book, note), review = false).map { it.kind })
        val many = List(8) { note.copy(id = "n$it") }
        assertEquals(List(8) { 5 }, StudyPlan.own(25, emptyList(), many, review = true).map { it.minutes })
        assertEquals(emptyList(), StudyPlan.own(25, emptyList(), emptyList(), review = true))
    }

    @Test
    fun theFirstChangeTakesOverWhatWasSuggested() {
        val start = StudyChoice()
        val less = start.toggled("map", listOf(StudyChoice.CARDS, "book", "map"))
        assertEquals(listOf(StudyChoice.CARDS, "book"), less.items)
        assertEquals(listOf(StudyChoice.CARDS, "book", "note"), less.toggled("note", emptyList()).items)
        val out = less.withCards("n1", false)
        assertEquals(setOf("n1"), out.leftOut)
        assertEquals(emptySet(), out.withCards("n1", true).leftOut)
        for (choice in listOf(start, less, out, StudyChoice(items = emptyList()), start.withCards("a", false))) assertEquals(choice, StudyChoice.decode(choice.encode()))
        for (broken in listOf("", "2\n\n\nown", "x")) assertEquals(StudyChoice(), StudyChoice.decode(broken))
    }

    @Test
    fun theNextCardsComeOnTheFirstDayAnyOfThemWaitsFor() {
        assertNull(StudyPlan.nextDue(cards(3)), "a card never answered waits for no day")
        assertEquals(20_004, StudyPlan.nextDue(listOf(CardCount("a", "A", null, 0, 2, 2, next = 20_009), CardCount("b", "B", null, 0, 1, 1, next = 20_004), CardCount("c", "C", null, 1, 0, 1))))
    }

    @Test
    fun aReviewTakesWholeMinutesAndNoneWithoutCards() {
        assertEquals(0, StudyPlan.reviewTime(0))
        assertEquals(1, StudyPlan.reviewTime(1))
        assertEquals(10, StudyPlan.reviewTime(24))
    }
}
