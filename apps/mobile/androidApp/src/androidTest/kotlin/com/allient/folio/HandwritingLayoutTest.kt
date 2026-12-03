package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HandwritingLayoutTest {
    /** A stroke from [top] to [bottom] in page units. */
    private fun stroke(id: String, top: Float, bottom: Float) =
        InkStroke(brush = "Pen", id = id, color = 0, width = 2f, points = listOf(InkPoint(.1f, top / 960f, 1f), InkPoint(.2f, bottom / 960f, 1f)))

    @Test
    fun threeWrittenLinesStayThreeWithDotsOnTheirOwnLine() {
        val strokes = listOf(stroke("a", 100f, 130f), stroke("b", 105f, 128f), stroke("dot", 96f, 98f),
            stroke("c", 150f, 180f), stroke("d", 158f, 185f), stroke("e", 200f, 232f))
        assertEquals(listOf(listOf("a", "b", "dot"), listOf("c", "d"), listOf("e")), HandwritingLayout.lines(strokes).map { line -> line.map { it.id } })
    }

    @Test
    fun longTextBreaksBetweenWordsAndKeepsItsOwnBreaks() {
        val block = InkText(text = "This is a new movie for all\nmy friends", x = .1f, y = .1f)
        val fitted = HandwritingLayout.fit(block, .10f) { it.length * .01f }
        assertEquals("This is a\nnew movie\nfor all\nmy friends", fitted.text)
        assertEquals(.12f, fitted.boxWidth, .001f)
    }
}
