package com.allient.folio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StraightWritingTest {
    private val shape = 1.6f
    /** Words of joined letters like "nnn", every third with a tail, written from ([x], [y]) in square units at [degrees]. */
    private fun line(x: Float, y: Float, degrees: Float, words: Int = 4, off: (Int) -> Float = { 0f }): List<InkStroke> {
        val a = degrees * PI.toFloat() / 180f
        return (0 until words).map { word ->
            val points = (0..36).map { i -> val at = word * 90f + i * 1.8f; var h = -9f + 9f * cos(i * 2 * PI.toFloat() / 12f) * -1f; if (word % 3 == 2 && i in 28..33) h += 14f; at to h + off(word) }
            InkStroke("Pen", 0, 2f, points.map { (px, py) -> InkPoint((x + px * cos(a) - py * sin(a)) / 600f, (y + px * sin(a) + py * cos(a)) / 600f / shape, .5f) })
        }
    }
    /** The height each word stands at, its tail left out, in square units. */
    private fun feet(strokes: List<InkStroke>) = strokes.map { s -> s.points.take(28).maxOf { it.y * 600f * shape } }

    @Test fun linesThatSlantUpOrDownBecomeLevelWhereTheyStart() {
        for (degrees in listOf(-20f, -8f, -2f, 3f, 12f, 25f)) {
            val slanted = line(60f, 400f, degrees); val straight = StraightWriting.straightened(slanted, shape)
            val feet = feet(straight); assertTrue(feet.all { abs(it - feet.first()) < 2.5f }, "$degrees: $feet")
            val from = slanted.first().points.first(); val to = straight.first().points.first()
            assertTrue(abs(from.x - to.x) < .02f && abs(from.y - to.y) < .02f, "$degrees: starts at $to, not $from")
            fun long(s: InkStroke) = s.points.zipWithNext { p, q -> kotlin.math.hypot((p.x - q.x) * 600f, (p.y - q.y) * 600f * shape) }.sum()
            assertEquals(long(slanted[1]), long(straight[1]), .1f, "the letters keep their size")
        }
    }

    @Test fun eachLineHasItsOwnSlope() {
        val lines = listOf(line(60f, 200f, -6f), line(60f, 260f, -3f), line(60f, 320f, 2f), line(60f, 380f, 5f))
        val straight = StraightWriting.straightened(lines.flatten(), shape).chunked(4).map(::feet)
        straight.forEach { feet -> assertTrue(feet.all { abs(it - feet.first()) < 3f }, "$feet") }
        straight.map { it.average() }.zipWithNext { a, b -> assertTrue(b - a in 45.0..75.0, "the lines keep apart: ${b - a}") }
    }

    @Test fun wordsComeToTheirLine() {
        val feet = feet(StraightWriting.straightened(line(60f, 300f, 4f) { if (it == 1) -7f else 0f }, shape))
        assertTrue(feet.all { abs(it - feet.first()) < 2.5f }, "$feet")
    }

    @Test fun whatIsStraightStaysAsItIs() {
        val level = line(60f, 300f, 0f); assertSame(level, StraightWriting.straightened(level, shape))
        val once = StraightWriting.straightened(line(60f, 300f, 9f), shape); val feet = feet(once); val twice = feet(StraightWriting.straightened(once, shape))
        feet.zip(twice) { a, b -> assertEquals(a, b, .6f) }
        val dot = listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(.5f, .5f, .5f)))); assertSame(dot, StraightWriting.straightened(dot, shape)); assertEquals(emptyList(), StraightWriting.straightened(emptyList(), shape))
    }

    @Test fun nothingLeavesThePage() {
        val straight = StraightWriting.straightened(line(240f, 500f, 30f), shape)
        assertTrue(straight.flatMap { it.points }.all { it.x in 0f..1.0001f })
    }
}
