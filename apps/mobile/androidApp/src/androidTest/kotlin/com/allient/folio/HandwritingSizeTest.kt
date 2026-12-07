package com.allient.folio

import android.graphics.Paint
import android.graphics.Rect
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Converted text has to take up about the room the handwriting did, in height and in length. */
class HandwritingSizeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Writing [inkWidth] × [inkHeight] pixels on a 1200 px wide page that is [shape] times as tall. */
    private fun check(text: String, choice: FontChoice, inkWidth: Float, inkHeight: Float, shape: Float) {
        val tall = 1200f * shape
        val ink = InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, 200f / tall, .5f), InkPoint(.1f + inkWidth / 1200f, (200f + inkHeight) / tall, .5f)))
        val box = handwritingTextBox(context, listOf(ink), text, below = false, choice, infinite = false, shape = shape)
        val bounds = Rect()
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = box.size * 2f; typeface = InkTextTypefaces.typeface(box) }.getTextBounds(text, 0, text.length, bounds)
        // Where the writing ended, the text ends: what is written next to it is never covered.
        assertTrue("$text is no wider than the writing", bounds.width() <= inkWidth * 1.04f)
        // Not much smaller than the writing either, whatever the face.
        assertTrue("$text keeps most of the writing's room", bounds.width() * bounds.height() / (inkWidth * inkHeight) in .6f..1.12f)
        assertEquals("$text starts where the writing did", 200f, box.y * tall + bounds.top, 4f)
    }

    @Test fun textTakesTheRoomTheWritingDidInAnyFontAndPageShape() {
        for (shape in listOf(1.6f, 2f, 1.3f)) {
            check("Hola", FontChoice("Sans"), 260f, 120f, shape)
            check("Hola mundo", FontChoice(hand = HandFont.Caveat), 520f, 110f, shape)
            check("mano", FontChoice(hand = HandFont.DancingScript), 300f, 80f, shape)
        }
    }

    private fun inkAt(left: Float) = InkStroke("Pen", 0, 2f, listOf(InkPoint(left, .3f, .5f), InkPoint(left + .03f, .33f, .5f)))

    @Test fun aShortWordWrittenFarRightStartsWhereItWasWritten() {
        val box = handwritingTextBox(context, listOf(inkAt(.85f)), "e", below = false, FontChoice("Sans"), infinite = false, shape = 1.6f)
        assertEquals(.85f, box.x, .001f)
    }

    @Test fun aLongWordNearTheEdgeMovesLeftJustEnoughToFit() {
        val box = handwritingTextBox(context, listOf(inkAt(.85f)), "extraordinariamente", below = false, FontChoice("Sans"), infinite = false, shape = 1.6f)
        assertTrue(box.x < .85f)
        assertTrue(box.x + box.boxWidth <= .99f)
    }

    @Test fun lettersCanStayInkWhereTheTextWouldBe() {
        val ink = InkStroke("Pen", 0xFF123456.toInt(), 2f, listOf(InkPoint(.1f, .2f, .5f), InkPoint(.5f, .25f, .5f)), layerId = "layer-2")
        val box = handwritingTextBox(context, listOf(ink), "Hola mundo", below = false, FontChoice("Sans"), infinite = false, shape = 1.6f)
        val glyphs = HandwritingLayout.glyphs(box, ink, 1.6f)
        assertEquals("one shape per letter, none for the space", 9, glyphs.size)
        assertTrue(glyphs.all { it.engine == FilledInkEraser.FORMAT && it.filled && it.color == ink.color && it.layerId == "layer-2" })
        assertEquals(9, glyphs.map { it.id }.toSet().size)
        val left = glyphs.minOf { g -> g.points.minOf { it.x } }; val right = glyphs.maxOf { g -> g.points.maxOf { it.x } }
        assertEquals("starts where the text does", box.x, left, .01f)
        assertEquals("ends where the text does", box.x + HandwritingLayout.width("Hola mundo", box), right, .012f)
        // Letters follow each other from left to right.
        assertTrue(glyphs.zipWithNext().all { (a, b) -> a.points.minOf { it.x } <= b.points.minOf { it.x } })
    }
}
