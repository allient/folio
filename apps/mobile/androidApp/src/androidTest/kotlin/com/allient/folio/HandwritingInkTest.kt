package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lasso → Convert to text with Keep letters as ink (issue #45). */
class HandwritingInkTest {
    private val written = InkStroke("Pen", 0xFF2244AA.toInt(), 3f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.4f, .12f, .5f)), layerId = "notes")
    private val other = InkStroke("Pen", 0xFF000000.toInt(), 3f, listOf(InkPoint(.1f, .5f, .5f), InkPoint(.4f, .5f, .5f)))
    private val page = NotebookPage(strokes = listOf(other, written))
    private val box = InkText(text = "ab c", x = .1f, y = .12f, size = 24f)

    @Test fun eachLetterIsInkOfItsOwn() {
        val (changed, letters) = replaceHandwriting(page, listOf(written), box, asInk = true, shape = 1.6f)
        assertEquals("One shape per letter", 3, letters.size)
        assertTrue("No text box", changed.texts.isEmpty())
        assertEquals("Only the selected writing went", listOf(other.id), changed.strokes.map { it.id }.filterNot { it in letters })
        val ink = changed.strokes.filter { it.id in letters }
        assertTrue("In the writing's colour and layer", ink.all { it.color == written.color && it.layerId == written.layerId })
    }

    @Test fun withoutItTheWritingIsATextBox() {
        val (changed, letters) = replaceHandwriting(page, listOf(written), box, asInk = false, shape = 1.6f)
        assertTrue(letters.isEmpty())
        assertEquals(listOf(box), changed.texts)
        assertEquals(listOf(other), changed.strokes)
    }
}
