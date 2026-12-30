package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InkGesturesTest {
    /** A hand-drawn path through [corners]: 20 samples a side, each a few units off. */
    private fun drawn(vararg corners: Pair<Float, Float>): FloatArray {
        val result = mutableListOf<Float>()
        for (side in 0 until corners.size - 1) for (step in 0..20) {
            val t = step / 20f
            val wobble = if (step % 2 == 0) 2f else -2f
            result += corners[side].first + (corners[side + 1].first - corners[side].first) * t + wobble
            result += corners[side].second + (corners[side + 1].second - corners[side].second) * t - wobble
        }
        return result.toFloatArray()
    }

    private fun oval(rx: Float, ry: Float): FloatArray = FloatArray(122) { i ->
        val angle = (i / 2) * 2.0 * PI / 60
        val wobble = if (i / 2 % 2 == 0) 3f else -3f
        if (i % 2 == 0) 300f + (rx + wobble) * cos(angle).toFloat() else 300f + (ry + wobble) * sin(angle).toFloat()
    }

    private fun cornerCount(shape: FloatArray?) = assertNotNull(shape).size / 2 - 1

    @Test fun aRoughLineIsStraightenedAndLevelled() {
        val line = assertNotNull(recognizeShape(drawn(100f to 100f, 500f to 108f), 40f))
        assertEquals(4, line.size)
        assertEquals(line[1], line[3])
        val slanted = assertNotNull(recognizeShape(drawn(100f to 100f, 500f to 300f), 40f))
        assertTrue(slanted[3] - slanted[1] > 150f)
    }

    @Test fun closedShapesAreRecognized() {
        val rectangle = recognizeShape(drawn(100f to 100f, 400f to 105f, 396f to 300f, 103f to 296f, 100f to 100f), 40f)
        assertEquals(4, cornerCount(rectangle))
        assertEquals(rectangle!![1], rectangle[3], "A nearly level rectangle is squared up")
        assertEquals(3, cornerCount(recognizeShape(drawn(250f to 100f, 400f to 350f, 90f to 330f, 250f to 100f), 40f)))
        assertEquals(4, cornerCount(recognizeShape(drawn(250f to 100f, 400f to 250f, 250f to 400f, 100f to 250f, 250f to 100f), 40f)))
        assertEquals(96, cornerCount(recognizeShape(oval(150f, 150f), 40f)))
        assertEquals(96, cornerCount(recognizeShape(oval(220f, 90f), 40f)))
        // Starting in the middle of a side must not add a corner there.
        assertEquals(4, cornerCount(recognizeShape(drawn(250f to 100f, 400f to 100f, 400f to 300f, 100f to 300f, 100f to 100f, 250f to 100f), 40f)))
    }

    @Test fun writingAndSmallMarksAreLeftAsInk() {
        assertNull(recognizeShape(drawn(100f to 100f, 140f to 200f, 180f to 110f, 220f to 200f, 260f to 100f), 40f), "A W is not a shape")
        assertNull(recognizeShape(drawn(100f to 100f, 110f to 105f), 40f), "Too small")
        assertNull(recognizeShape(floatArrayOf(1f, 1f), 40f))
    }

    private fun zigzag(left: Float, right: Float, top: Float, passes: Int): FloatArray {
        val corners = (0..passes).map { (if (it % 2 == 0) left else right) to top + it * 6f }
        return drawn(*corners.toTypedArray())
    }

    @Test fun backAndForthIsAScribbleAndALineOrALoopIsNot() {
        assertTrue(isScribble(zigzag(100f, 300f, 100f, 7), 30f))
        assertFalse(isScribble(drawn(100f to 100f, 300f to 105f), 30f))
        assertFalse(isScribble(oval(100f, 100f), 30f))
        assertFalse(isScribble(zigzag(100f, 300f, 100f, 2), 30f), "A Z is not a scribble")
    }

    @Test fun aScribbleCrossesOutTheWritingUnderItOnly() {
        val scribble = zigzag(100f, 300f, 100f, 7)
        assertTrue(crossesOut(scribble, drawn(150f to 90f, 200f to 150f), 8f))
        assertTrue(crossesOut(scribble, floatArrayOf(200f, 120f, 201f, 121f), 8f), "A dot")
        assertFalse(crossesOut(scribble, drawn(0f to 120f, 900f to 122f), 8f), "A long line mostly outside stays")
        assertFalse(crossesOut(scribble, drawn(600f to 600f, 700f to 700f), 8f))
        assertTrue(crossesOut(scribble, floatArrayOf(200f, 85f, 215f, 145f), 8f), "Two points, one just outside, most of the line inside")
        assertFalse(crossesOut(scribble, floatArrayOf(200f, 0f, 200f, 600f), 8f), "A long straight shape")
    }

    private fun zigzag(left: Float, right: Float, top: Float, bottom: Float, turns: Int = 6): FloatArray {
        val points = mutableListOf<Float>()
        for (turn in 0..turns) { points += if (turn % 2 == 0) left else right; points += if (turn % 2 == 0) top else bottom }
        return points.toFloatArray()
    }

    @Test fun aScribbleOverALineOfTextCrossesItOut() {
        assertTrue(scribbleCoversBox(zigzag(10f, 190f, 20f, 60f), 12f, 22f, 188f, 58f, slack = 6f))
        // A little wider or taller than the text still counts, within the slack.
        assertTrue(scribbleCoversBox(zigzag(8f, 192f, 18f, 62f), 12f, 22f, 188f, 58f, slack = 6f))
    }

    @Test fun aScribbleBesideOrOnACornerLeavesTheTextAlone() {
        assertFalse(scribbleCoversBox(zigzag(300f, 380f, 20f, 60f), 12f, 22f, 188f, 58f, slack = 6f), "Beside it")
        assertFalse(scribbleCoversBox(zigzag(150f, 190f, 20f, 60f), 12f, 22f, 188f, 58f, slack = 6f), "Only a corner")
        assertFalse(scribbleCoversBox(zigzag(10f, 190f, 90f, 130f), 12f, 22f, 188f, 58f, slack = 6f), "Below, on another line")
        assertFalse(scribbleCoversBox(zigzag(10f, 190f, 40f, 42f), 12f, 22f, 188f, 58f, slack = 2f), "Too thin to strike it out")
    }

    // Issue #45: an arrow drawn without lifting the pen.
    @Test fun aShaftWithAHeadIsAnArrow() {
        val arrow = assertNotNull(recognizeArrow(drawn(100f to 100f, 500f to 106f, 440f to 60f, 500f to 106f, 440f to 150f), 40f))
        assertEquals(ConnectorPath.Straight, arrow.path)
        assertEquals(arrow.from.y, arrow.to.y, "Levelled")
        assertTrue(arrow.to.x > arrow.from.x, "It points where it was drawn to")
        assertNotNull(recognizeArrow(drawn(500f to 500f, 200f to 200f, 215f to 260f, 200f to 200f, 260f to 215f), 40f), "Slanted, to the upper left")
        assertNotNull(recognizeArrow(drawn(100f to 100f, 500f to 100f, 440f to 60f, 440f to 140f, 500f to 100f), 40f), "A closed head")
    }

    @Test fun otherDrawingIsNoArrow() {
        assertNull(recognizeArrow(drawn(100f to 100f, 500f to 104f), 40f), "A line")
        assertNull(recognizeArrow(drawn(100f to 100f, 500f to 100f, 440f to 60f), 40f), "A head on one side only")
        assertNull(recognizeArrow(drawn(100f to 100f, 500f to 100f, 500f to 400f, 100f to 400f, 100f to 100f), 40f), "A box")
        assertNull(recognizeArrow(drawn(100f to 100f, 300f to 100f, 100f to 110f, 300f to 120f, 100f to 130f), 40f), "A scribble")
        assertNull(recognizeArrow(drawn(100f to 100f, 120f to 100f, 114f to 95f, 120f to 100f, 114f to 105f), 40f), "A small letter")
        assertNull(recognizeArrow(oval(150f, 90f), 40f))
    }
}
