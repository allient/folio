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
}
