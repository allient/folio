package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InkSimplifyTest {
    /** [count] points on a nearly flat line: x = 0, 1, 2…, y = 0, .001, .002… */
    private fun line(count: Int) = FloatArray(count * 2) { if (it % 2 == 0) (it / 2).toFloat() else (it / 2) * .001f }

    @Test fun aStraightLineKeepsOnlyItsEnds() {
        val result = simplifyInk(line(1000), .25f)
        assertEquals(4, result.size)
        assertContentEquals(floatArrayOf(0f, 0f), result.copyOfRange(0, 2))
        assertEquals(999f, result[2])
    }

    @Test fun aCornerIsKept() {
        // right, then up: the corner at (10, 0) is far more than the tolerance from the straight line between the ends
        val points = floatArrayOf(0f, 0f, 5f, 0f, 10f, 0f, 10f, 5f, 10f, 10f)
        val result = simplifyInk(points, .25f)
        assertContentEquals(floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f), result)
    }

    @Test fun wigglesSmallerThanTheToleranceAreDropped() {
        val points = floatArrayOf(0f, 0f, 1f, .1f, 2f, -.1f, 3f, .1f, 4f, 0f)
        assertEquals(4, simplifyInk(points, .25f).size)
    }

    @Test fun aBumpLargerThanTheToleranceSurvives() {
        val points = floatArrayOf(0f, 0f, 1f, 0f, 2f, 1f, 3f, 0f, 4f, 0f)
        assertTrue(simplifyInk(points, .25f).size > 4)
    }

    @Test fun shortStrokesAndAZeroToleranceAreLeftAlone() {
        val dot = floatArrayOf(3f, 4f)
        val segment = floatArrayOf(0f, 0f, 9f, 9f)
        val many = line(50)
        assertContentEquals(dot, simplifyInk(dot, .25f))
        assertContentEquals(segment, simplifyInk(segment, .25f))
        assertContentEquals(many, simplifyInk(many, 0f))
    }

    @Test fun aClosedLoopKeepsItsShape() {
        // a square that returns to its start: the ends coincide, the far corners must still stay
        val points = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f, 0f, 0f)
        assertContentEquals(points, simplifyInk(points, .25f))
    }

    @Test fun anyLengthWorksWithoutDeepRecursion() {
        val zigzag = FloatArray(200_000 * 2) { if (it % 2 == 0) it / 2f else if ((it / 2) % 2 == 0) 0f else 5f }
        val result = simplifyInk(zigzag, .25f)
        assertEquals(zigzag.size, result.size)
    }
}
