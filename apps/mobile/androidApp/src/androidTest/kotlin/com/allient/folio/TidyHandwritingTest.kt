package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TidyHandwritingTest {
    private val shape = 1.6f
    /** A letter drawn as a box, in page units 600 wide: [left] and [bottom] place it. */
    private fun letter(left: Float, bottom: Float, height: Float = 20f, width: Float = 12f) = InkStroke("Pen", 5, 2f,
        listOf(left to bottom - height, left to bottom, left + width / 2 to bottom, left + width to bottom, left + width to bottom - height)
            .map { InkPoint(it.first / 600f, it.second / (600f * shape), .5f) })
    private fun InkStroke.left() = points.minOf { it.x } * 600f
    private fun InkStroke.right() = points.maxOf { it.x } * 600f
    private fun InkStroke.bottom() = points.maxOf { it.y } * 600f * shape
    private fun InkStroke.height() = (points.maxOf { it.y } - points.minOf { it.y }) * 600f * shape

    @Test fun aClimbingLineIsLevelled() {
        val written = List(10) { letter(50f + it * 15f, 300f - it * 2f) }
        val tidy = tidyHandwriting(written, shape)
        assertTrue(tidy.maxOf { it.bottom() } - tidy.minOf { it.bottom() } < 4f)
    }

    @Test fun wordGapsAreEvened() {
        // Four words of two letters, with gaps of 24, 40 and 30.
        val starts = listOf(50f, 63f, 99f, 112f, 164f, 177f, 219f, 232f)
        val tidy = tidyHandwriting(starts.map { letter(it, 300f) }, shape)
        val gaps = listOf(2, 4, 6).map { tidy[it].left() - tidy[it - 1].right() }
        assertTrue(gaps.toString(), gaps.max() - gaps.min() < 2f)
    }

    @Test fun linesOfDifferentSizeComeCloser() {
        val written = List(6) { letter(50f + it * 15f, 200f, height = 20f) } + List(6) { letter(50f + it * 15f, 300f, height = 28f) }
        val tidy = tidyHandwriting(written, shape)
        assertTrue(tidy[6].height() - tidy[0].height() < 5f)
    }

    @Test fun inkKeepsItsOrderAndLookUnderNewIds() {
        val written = List(5) { letter(50f + it * 15f, 300f) }
        val tidy = tidyHandwriting(written, shape)
        assertEquals(written.size, tidy.size)
        written.zip(tidy).forEach { (before, after) ->
            assertTrue(before.id != after.id)
            assertEquals(before.copy(id = after.id, points = after.points), after)
            before.points.zip(after.points).forEach { (a, b) -> assertTrue(abs(a.x - b.x) < .01f && abs(a.y - b.y) < .01f) }
        }
    }

    @Test fun aWordOffTheBaselineComesBackToIt() {
        // Three level words of three letters; the middle one sits 8 higher.
        val written = listOf(0 to 300f, 1 to 292f, 2 to 300f).flatMap { (word, bottom) -> List(3) { letter(50f + word * 70f + it * 13f, bottom) } }
        val tidy = tidyHandwriting(written, shape)
        assertTrue(abs(tidy[4].bottom() - tidy[1].bottom()) < 2f)
    }

    @Test fun shakyStrokesAreSmoothed() {
        val shaky = InkStroke("Pen", 5, 2f, List(40) { InkPoint((50f + it * 3f) / 600f, (300f + if (it % 2 == 0) 2f else -2f) / (600f * shape), .5f) })
        val ys = tidyHandwriting(listOf(shaky), shape).single().points.drop(3).dropLast(3).map { it.y * 600f * shape }
        assertTrue(ys.max() - ys.min() < 1f)
    }
}
