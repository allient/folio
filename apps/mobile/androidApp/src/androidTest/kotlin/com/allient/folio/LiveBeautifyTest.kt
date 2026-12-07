package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBeautifyTest {
    private fun stroke(top: Float, bottom: Float, brush: String = "Pen", engine: String = "legacy") =
        InkStroke(brush, 0, 2f, listOf(InkPoint(.1f, top, .5f), InkPoint(.2f, bottom, .5f)), engine = engine)

    @Test fun writtenLinesAreOfferedTopToBottom() {
        val second = stroke(.30f, .33f); val first = stroke(.10f, .13f)
        assertEquals(listOf(listOf(first), listOf(second)), beautifyLines(listOf(second, first)))
    }

    @Test fun drawingsShapesAndHighlightingStayInk() {
        assertTrue(beautifyLines(listOf(stroke(.1f, .5f))).isEmpty())
        assertTrue(beautifyLines(listOf(stroke(.1f, .13f, brush = "Highlighter"))).isEmpty())
        assertTrue(beautifyLines(listOf(stroke(.1f, .13f, engine = "shape-v1"))).isEmpty())
    }

    private fun text(x: Float, y: Float, width: Float = .4f) = InkText(text = "word", x = x, y = y, size = 30f, boxWidth = width)

    @Test fun newTextDoesNotLandOnTextOfTheSameLine() {
        val placed = HandwritingLayout.clear(text(.3f, .2f, .2f), listOf(text(.05f, .2f)), shape = 1.6f, edge = .99f)
        assertTrue(placed.x >= .44f)
        assertEquals(.2f, placed.y, .001f)
    }

    @Test fun newTextWithNoRoomOnTheLineStaysWhereItWasWritten() {
        val block = text(.5f, .2f)
        assertEquals(block, HandwritingLayout.clear(block, listOf(text(.3f, .2f)), shape = 1.6f, edge = .99f))
    }

    @Test fun textOnAnotherLineStaysWhereWritten() {
        val block = text(.1f, .3f)
        assertEquals(block, HandwritingLayout.clear(block, listOf(text(.1f, .2f)), shape = 1.6f, edge = .99f))
    }

    @Test fun textWrittenRightUnderEarlierTextStaysWhereWritten() {
        // One line of 30-unit text sits at .30; the next line is written where a line break would put it, a little tight.
        val unit = 30f / (600f * 1.6f)
        for (gap in listOf(1.35f, 1.15f, 1.0f)) {
            val block = text(.05f, .30f + gap * unit)
            assertEquals("gap $gap", block, HandwritingLayout.clear(block, listOf(text(.05f, .30f, .2f)), shape = 1.6f, edge = .99f))
        }
    }

    @Test fun textStartingFurtherRightThanEarlierTextStaysWhereWritten() {
        val block = text(.30f, .31f, .6f)
        assertEquals(block, HandwritingLayout.clear(block, listOf(text(.05f, .30f, .2f)), shape = 1.6f, edge = .99f))
    }

    @Test fun textCoveringEarlierTextOnTheLineMovesAside() {
        val placed = HandwritingLayout.clear(text(.10f, .30f, .2f), listOf(text(.05f, .30f, .2f)), shape = 1.6f, edge = .99f)
        assertTrue(placed.x >= .24f)
        assertEquals(.30f, placed.y, .001f)
    }
}
