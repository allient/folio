package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The canvas map draws a small version of the ink, however much there is (issue 22). */
class CanvasMapTest {
    private fun stroke(points: Int, color: Int = 0xFF112233.toInt(), startX: Float = 0f) =
        InkStroke("Pen", color, 2f, List(points) { InkPoint(startX + it, it * 2f, .5f) })

    @Test fun aLongStrokeKeepsItsEndsAndColourWithFewPoints() {
        val map = mapStrokes(listOf(stroke(500)))
        assertEquals(1, map.size)
        assertEquals(0xFF112233.toInt(), map[0].color)
        assertEquals(MAP_POINTS * 2, map[0].xy.size)
        assertEquals(0f, map[0].xy[0], 0f); assertEquals(0f, map[0].xy[1], 0f)
        assertEquals(499f, map[0].xy[MAP_POINTS * 2 - 2], 0f); assertEquals(998f, map[0].xy[MAP_POINTS * 2 - 1], 0f)
    }

    @Test fun aShortStrokeKeepsAllItsPoints() {
        assertEquals(3 * 2, mapStrokes(listOf(stroke(3))).single().xy.size)
        assertEquals("A dot stays a dot", 2, mapStrokes(listOf(stroke(1))).single().xy.size)
    }

    @Test fun manyStrokesAreThinnedToTheMostTheMapDraws() {
        val map = mapStrokes(List(MAP_MAX_STROKES * 4 + 7) { stroke(10, startX = it.toFloat()) })
        assertTrue("${map.size} strokes", map.size <= MAP_MAX_STROKES)
        assertTrue("It still shows ink from across the page", map.size > MAP_MAX_STROKES / 2)
        // Thinned evenly, so the first and the later ones are both there.
        assertEquals(0f, map.first().xy[0], 0f)
        assertTrue(map.last().xy[0] > MAP_MAX_STROKES * 3)
    }

    @Test fun strokesWithoutPointsAreLeftOut() {
        assertTrue(mapStrokes(listOf(stroke(0), stroke(0))).isEmpty())
        assertEquals(1, mapStrokes(listOf(stroke(0), stroke(4))).size)
    }
}
