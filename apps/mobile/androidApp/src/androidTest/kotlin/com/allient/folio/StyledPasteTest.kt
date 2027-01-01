package com.allient.folio

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is pasted into a text box or a sticky note keeps its look, and Markdown becomes it (issue #60). */
class StyledPasteTest : WebPanelScreen() {
    private fun copy(clip: ClipData) = instrumentation.runOnMainSync { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip) }
    private fun paste() { instrumentation.sendKeySync(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)); instrumentation.sendKeySync(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)); Thread.sleep(600) }
    private fun words(styles: String, text: String) = TextStyles.runs(styles, text).map { text.substring(it.start, it.end) to it.flags }

    @Test fun aWebsitesWordsKeepTheirLookInATextBox() = notebook("Single Page", listOf(NotebookPage())) {
        copy(ClipData.newHtmlText("page", "Cells\nA cell has a nucleus.", "<h1>Cells</h1><p>A cell has a <b>nucleus</b>.</p>"))
        openTool("rail-text"); await("the field") { node("text-field-edit text") != null }; Thread.sleep(500)
        tap("text-field-edit text"); Thread.sleep(500); paste(); back()
        repeat(6) { if (words(context.getString(R.string.editor_apply_text)) == null) { val b = bounds(requireNotNull(node("text-symbols"))); drag(b.exactCenterX() to b.exactCenterY(), b.exactCenterX() to b.exactCenterY() - 300f) } }
        press(context.getString(R.string.editor_apply_text)); await("the text box") { pages().first().texts.size == 1 }
        val text = pages().first().texts.single(); assertEquals("Cells\n\nA cell has a nucleus.", text.text)
        assertEquals(listOf("Cells" to (TextStyles.BOLD or TextStyles.TITLE), "nucleus" to TextStyles.BOLD), words(text.styles, text.text))
    }

    @Test fun markdownBecomesStylesInAStickyNote() = notebook("Single Page", listOf(NotebookPage())) {
        copy(ClipData.newPlainText("text", "- buy **milk**\n- *call* home"))
        openTool("rail-sticky"); await("the two ways") { node("sticky-by-typing") != null }; Thread.sleep(500); tap("sticky-by-typing"); await("the panel") { node("sticky-text") != null }; Thread.sleep(700)
        paste(); back(); Thread.sleep(300); if (node("sticky-text") != null) back(); await("the note's words") { pages().first().blocks.single().text.isNotEmpty() }
        val note = pages().first().blocks.single(); assertEquals("• buy milk\n• call home", note.text)
        assertEquals(listOf("milk" to TextStyles.BOLD, "call" to TextStyles.ITALIC), words(note.styles, note.text))
    }

    private fun darkness(page: NotebookPage, from: Int, to: Int): Int {
        val picture = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888); NotebookRenderer.drawPage(Canvas(picture), page, 600, 960, context.filesDir, true)
        var sum = 0; for (x in from until to) for (y in 60 until 130) sum += 255 - Color.red(picture.getPixel(x, y)); return sum
    }

    @Test fun boldPartsAreDrawnBoldAndMeasuredSo() {
        val plain = InkText(text = "mmmm mmmm", x = .1f, y = .12f, size = 30f); val styled = plain.copy(styles = TextStyles.toggled("", plain.text, 0, 4, TextStyles.BOLD))
        assertTrue(darkness(NotebookPage(texts = listOf(styled)), 50, 200) > darkness(NotebookPage(texts = listOf(plain)), 50, 200) * 1.1)
        val paint = Paint().apply { textSize = 60f; typeface = InkTextTypefaces.typeface(plain) }
        val bold = Paint().apply { textSize = 60f; typeface = InkTextTypefaces.typeface(plain.copy(bold = true)) }
        assertEquals(bold.measureText("mmmm") + paint.measureText(" mmmm"), StyledWords.width(styled, 0, 9, paint), .5f); assertEquals(60f, paint.textSize, 0f)
        val right = plain.copy(styles = "9;0-4:32", alignment = "End", x = .9f); assertTrue(darkness(NotebookPage(texts = listOf(right)), 545, 600) == 0)
        val fitted = HandwritingLayout.fit(plain.copy(text = "- ".replace("- ", "• ") + "mmmm ".repeat(12).trim(), styles = "61;2-6:1"), .4f)
        assertTrue(fitted.text, fitted.text.lines().size > 2 && fitted.text.lines().drop(1).all { it.startsWith(" ") }); assertEquals("mmmm", words(fitted.styles, fitted.text).single().first)
    }
}
