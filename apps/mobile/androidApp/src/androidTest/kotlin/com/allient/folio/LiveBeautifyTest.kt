package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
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

    private fun mark(id: String, top: Float, bottom: Float) = InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, top, .5f), InkPoint(.15f, bottom, .5f)), id = id)

    @Test fun anAccentReadAsALineOfItsOwnJoinsTheWordBelowIt() = runBlocking {
        val accent = mark("accent", .20f, .22f); val word = mark("word", .26f, .30f)
        val order = listOf("word", "accent").withIndex().associate { it.value to it.index }
        // The accent alone says nothing; with the word it reads "será".
        val read = readBeautifyLines(listOf(listOf(accent), listOf(word)), { order.getValue(it.id) }) { strokes -> if (strokes.size == 2) "será" else if (strokes.single().id == "word") "sera" else null }
        assertEquals("será", read!!.text)
        assertEquals(listOf("word", "accent"), read.strokes.map { it.id })
    }

    @Test fun aWordThatReadsAloneIsNotHeldBackByUnreadableInkBeforeIt() = runBlocking {
        val dot = mark("dot", .20f, .21f); val word = mark("word", .26f, .30f)
        val read = readBeautifyLines(listOf(listOf(dot), listOf(word)), { 0 }) { strokes -> if (strokes.map { it.id } == listOf("word")) "hola" else null }
        assertEquals("hola", read!!.text)
        assertEquals(listOf("word"), read.strokes.map { it.id })
    }

    @Test fun nothingReadableGivesNothing() = runBlocking {
        assertEquals(null, readBeautifyLines(listOf(listOf(mark("a", .2f, .21f)), listOf(mark("b", .3f, .31f))), { 0 }) { null })
    }

    @Test fun leftoversOfAnErasedWordDoNotJoinTheWordWrittenInItsPlace() = runBlocking {
        val bits = mark("bits", .20f, .21f); val word = mark("word", .26f, .30f)
        // With the bits the reading changes beyond accents, so they are not part of the word.
        val read = readBeautifyLines(listOf(listOf(bits), listOf(word)), { 0 }) { strokes -> if (strokes.size == 2) "será xy" else if (strokes.single().id == "word") "será" else null }
        assertEquals("será", read!!.text)
        assertEquals(listOf("word"), read.strokes.map { it.id })
    }

    @Test fun beautifyIsOnTheToolbarOnlyWhenTheUserTurnsItOn() {
        // A new bar, and bars saved before the tool existed, never get it by themselves.
        assertFalse("Beautify" in initialToolbarTools(null, blocksAdded = false, laserAdded = false, pagesAdded = false))
        val saved = setOf("Template", "Lasso", "Laser", "Pages")
        assertFalse("Beautify" in initialToolbarTools(saved, blocksAdded = true, laserAdded = true, pagesAdded = true))
        assertFalse("Beautify" in initialToolbarTools(saved, blocksAdded = false, laserAdded = false, pagesAdded = false))
        // Turned on in Customize Toolbar, it is kept.
        assertTrue("Beautify" in initialToolbarTools(saved + "Beautify", blocksAdded = true, laserAdded = true, pagesAdded = true))
    }

    @Test fun scriptsWrittenUnderAHeadlineWaitLongerBeforeBeingRead() {
        for (tag in listOf("hi", "mr", "ne", "bn", "pa", "hi-IN")) assertTrue(tag, beautifyPauseMs(tag) > beautifyPauseMs("en"))
        for (tag in listOf("en", "es", "ta", "hi-Latn", "zh-Hans", "ja")) assertEquals(tag, beautifyPauseMs("en"), beautifyPauseMs(tag))
    }

    private fun letters(text: String) = HandwritingLayout.glyphs(InkText(text = text, x = .1f, y = .2f, size = 24f), InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f))), 1.6f)

    @Test fun aLetterWithItsSignIsOneShapeNotOnePerCodePoint() {
        // Devanagari "हि" is two code points (ह + ि) and one letter: cut apart, the sign came out as a dotted circle.
        assertEquals(1, letters("\u0939\u093F").size)
        assertEquals("one shape per letter in Latin text", 2, letters("ab").size)
        assertEquals("spaces make no shape", 2, letters("a b").size)
    }

    @Test fun clustersCoverTheWholeLineWithoutGaps() {
        val line = "\u0939\u093F\u0928\u094D\u0926\u0940 ab"
        val ranges = HandwritingLayout.letterClusters(line)
        assertEquals(0, ranges.first().first); assertEquals(line.length, ranges.last().second)
        ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.second, b.first) }
    }
}
