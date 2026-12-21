package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HandwritingLayoutTest {
    /** A stroke from [top] to [bottom] in page units. */
    private fun stroke(id: String, top: Float, bottom: Float, left: Float = .1f, right: Float = .2f) =
        InkStroke(brush = "Pen", id = id, color = 0, width = 2f, points = listOf(InkPoint(left, top / 960f, 1f), InkPoint(right, bottom / 960f, 1f)))

    @Test
    fun aDevanagariSignAboveTheHeadlineStaysWithItsWord() {
        // A word hanging from its headline at 100, then a vowel sign (े, the hook of ि) drawn over it and resting on the headline:
        // taller than a dot and further from the word's middle than a letter, it must not become a line of its own (issue #16).
        val strokes = listOf(stroke("k", 100f, 132f, .10f, .14f), stroke("m", 98f, 130f, .14f, .19f), stroke("headline", 97f, 103f, .09f, .21f),
            stroke("sign", 76f, 101f, .15f, .18f))
        assertEquals(listOf(listOf("k", "m", "headline", "sign")), HandwritingLayout.lines(strokes).map { line -> line.map { it.id } })
    }

    @Test
    fun aShortLineWrittenAboveAnotherStaysItsOwnLine() {
        // A word written above another, with ordinary line spacing, is not a sign of the word below.
        val strokes = listOf(stroke("up", 60f, 88f, .12f, .18f), stroke("a", 100f, 130f), stroke("b", 102f, 131f, .2f, .3f))
        assertEquals(listOf(listOf("up"), listOf("a", "b")), HandwritingLayout.lines(strokes).map { line -> line.map { it.id } })
    }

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

    @Test
    fun writingWithNothingToMeasureGetsAUsualSizeNotANumberThatCrashesTheTextEditor() {
        // A single dot: no height and no length, which made 0/0 and a NaN size (its Slider then closed the app).
        val dot = listOf(InkStroke(brush = "Pen", id = "dot", color = 0, width = 2f, points = listOf(InkPoint(.3f, .3f, 1f), InkPoint(.3f, .3f, 1f))))
        val size = HandwritingLayout.size(dot, "a", InkText(text = "a", x = 0f, y = 0f), 1.6f)
        org.junit.Assert.assertTrue("size $size", size.isFinite() && size in 12f..200f)
    }
}
