package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenStepsTest {
    /** Forty lines of .015 every .025 of the page. */
    private val lines = List(40) { LineSpan(it * .025f, it * .025f + .015f) }

    @Test fun everyLineShowsWholeOnSomeScreen() {
        for (window in listOf(.2f, .33f, .47f, .61f, .9f)) {
            val steps = ScreenSteps(0f, .99f, window, lines)
            val tops = generateSequence(0f) { steps.forward(it)?.top }.take(50).toList()
            for (line in lines) assertTrue(tops.any { line.top >= it && line.bottom <= it + window + .001f }, "$line with $window")
            assertTrue(tops.last() + window >= .99f - .02f)
        }
    }

    @Test fun theNextScreenStartsAtTheLineThatWasCut() {
        val step = assertNotNull(ScreenSteps(0f, 1f, .385f, lines).forward(0f))
        assertEquals(.375f, step.mark, .0001f); assertTrue(step.top in .37f..0.375f)
    }

    @Test fun theLastScreenEndsWithThePageAndMarksWhereReadingGoesOn() {
        val step = assertNotNull(ScreenSteps(0f, 1f, .8f, lines).forward(0f))
        assertEquals(.2f, step.top, .0001f); assertTrue(step.mark in .77f..0.8f)
        assertNull(ScreenSteps(0f, 1f, .8f, lines).forward(step.top))
    }

    @Test fun backShowsTheSameScreens() {
        val steps = ScreenSteps(.05f, .97f, .3f, lines)
        val tops = generateSequence(.05f) { steps.forward(it)?.top }.toList()
        assertTrue(tops.size > 3)
        for (i in tops.indices.drop(1)) { val back = assertNotNull(steps.back(tops[i])); assertEquals(tops[i - 1], back.top, .0001f); assertEquals(tops[i], back.mark) }
        assertNull(steps.back(.05f))
    }

    @Test fun noLineIsLostWhenTwoColumnsStandAtDifferentHeights() {
        for (shift in listOf(.004f, .009f, .013f, .019f)) for (window in listOf(.2f, .33f, .47f, .61f)) {
            val page = lines + lines.map { LineSpan(it.top + shift, it.bottom + shift) }
            val steps = ScreenSteps(0f, 1.02f, window, page)
            val shown = generateSequence(0f) { steps.forward(it)?.top }.take(60).map { it to (steps.forward(it)?.mark ?: (it + window)) }.toList()
            // A quarter of the last line's box may be held back: it is the room under the letters.
            for (line in page) assertTrue(shown.any { (top, end) -> line.top >= top - .0001f && line.bottom - line.height * .25f <= end + .0001f }, "$line, shift $shift, window $window")
        }
    }

    @Test fun theLinesOfAScanAreFoundInItsPicture() {
        // Forty rows a line: twenty of letters, some of their tails, and a little dirt all over.
        val ink = IntArray(2_000) { row -> if (row !in 200 until 1_800) 0 else when (row % 40) { in 0..19 -> 300; in 20..25 -> 40; else -> 5 } }
        val found = linesOfInk(ink)
        assertEquals(40, found.size); assertTrue(found.first().top in .096f..0.1f); assertTrue(found.first().bottom in .11f..0.114f)
        found.zipWithNext { line, next -> assertTrue(line.bottom < next.top) }
        assertEquals(emptyList(), linesOfInk(IntArray(500))); assertEquals(emptyList(), linesOfInk(IntArray(0)))
    }

    @Test fun aLineCutAtTheTopIsLeftOut() {
        val steps = ScreenSteps(0f, 1f, .4f, lines)
        assertEquals(.518f, assertNotNull(steps.firstWhole(.51f)), .0001f)
        assertNull(steps.firstWhole(0f)); assertNull(ScreenSteps(0f, 1f, .4f, emptyList()).firstWhole(.5f))
        // Lines set so close that their boxes overlap: the next one is never touched.
        assertEquals(.52f, assertNotNull(ScreenSteps(0f, 1f, .4f, listOf(LineSpan(.49f, .53f), LineSpan(.52f, .56f))).firstWhole(.51f)), .0001f)
    }

    @Test fun aScanOverlapsALittleAndAPageThatFitsHasNoSteps() {
        val step = assertNotNull(ScreenSteps(0f, 1f, .4f, emptyList()).forward(0f))
        assertTrue(step.top in .36f..0.38f); assertEquals(.4f, step.mark)
        assertNull(ScreenSteps(0f, 1f, 1f, lines).forward(0f)); assertNull(ScreenSteps(0f, 1f, 0f, lines).forward(0f)); assertNull(ScreenSteps(0f, 1f, .995f, lines).forward(0f))
    }
}
