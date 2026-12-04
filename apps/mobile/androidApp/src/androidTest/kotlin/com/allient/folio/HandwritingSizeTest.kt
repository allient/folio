package com.allient.folio

import android.graphics.Paint
import android.graphics.Rect
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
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
        assertEquals("$text takes the same area", 1f, bounds.width() * bounds.height() / (inkWidth * inkHeight), .12f)
        assertEquals("$text starts where the writing did", 200f, box.y * tall + bounds.top, 4f)
    }

    @Test fun textTakesTheRoomTheWritingDidInAnyFontAndPageShape() {
        for (shape in listOf(1.6f, 2f, 1.3f)) {
            check("Hola", FontChoice("Sans"), 260f, 120f, shape)
            check("Hola mundo", FontChoice(hand = HandFont.Caveat), 520f, 110f, shape)
            check("mano", FontChoice(hand = HandFont.DancingScript), 300f, 80f, shape)
        }
    }
}
