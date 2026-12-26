package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Names and colours of link, file and recording cards (issue #40). */
@RunWith(AndroidJUnit4::class)
class CardEditorTest {
    private val card = InkText(text = "afetbilinci1", x = .1f, y = .1f, kind = "link-web", target = "https://www.example.com/a/long/path?x=1", boxWidth = .6f)

    private fun draw(card: InkText) = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888).also {
        NotebookRenderer.drawPage(Canvas(it), NotebookPage(template = "blank", texts = listOf(card)), 600, 960)
    }

    /** A spot of the card's background, away from its icon, words and frame, and the colours of the whole card. */
    private fun Bitmap.background() = getPixel(66 + 330, 96 + 6)
    private fun Bitmap.colours() = (98 until 146).flatMap { y -> (62 until 418).map { x -> getPixel(x, y) } }.toSet()

    @Test fun aCardIsDrawnInItsColours() {
        val plain = draw(card)
        assertEquals(0xFFFFFFFF.toInt(), plain.background())
        assertTrue(0xFF696F74.toInt() in plain.colours())
        val yellow = draw(card.copy(fill = 0xFFFDDC8C.toInt(), color = 0xFF1F4E8C.toInt()))
        assertEquals(0xFFFDDC8C.toInt(), yellow.background())
        assertTrue(0xFF1F4E8C.toInt() in yellow.colours())
        val dark = draw(card.copy(fill = 0xFF1E2B28.toInt()))
        assertEquals(0xFF1E2B28.toInt(), dark.background())
        assertTrue("light words on a dark card", 0xFFFFFFFF.toInt() in dark.colours())
    }

    @Test fun anEmptyNameGoesBackToWhatTheCardOpens() {
        assertEquals("www.example.com", cardDefaultName(card, emptyList(), emptyList()))
        val note = Notebook(title = "Biology")
        assertEquals("Biology", cardDefaultName(card.copy(kind = "link-note", target = note.id), listOf(note), emptyList()))
        val file = NoteAttachment(name = "report.pdf", path = "x", mimeType = "application/pdf")
        assertEquals("report.pdf", cardDefaultName(card.copy(kind = "link-file", target = file.id), emptyList(), listOf(file)))
        assertEquals("what it opened is gone: the name stays", "afetbilinci1", cardDefaultName(card.copy(kind = "link-note", target = "gone"), emptyList(), emptyList()))
    }

    @Test fun aCardCanOpenAnotherNotebookOrFile() {
        val here = Notebook(title = "Here"); val biology = Notebook(title = "Biology"); val chemistry = Notebook(title = "Chemistry")
        val gone = Notebook(title = "Gone", deletedAt = 5L)
        val note = card.copy(kind = "link-note", target = chemistry.id)
        assertEquals(listOf(chemistry.id to "Chemistry", biology.id to "Biology"), cardTargets(note, here, listOf(here, biology, gone, chemistry)))
        val pdf = NoteAttachment(name = "report.pdf", path = "x", mimeType = "application/pdf")
        val sound = NoteAttachment(name = "talk.m4a", path = "y", mimeType = "audio/mp4")
        assertEquals(listOf(pdf.id to "report.pdf"), cardTargets(card.copy(kind = "link-file", target = pdf.id), here.copy(attachments = listOf(sound, pdf)), emptyList()))
        assertEquals("a website has an address, not a list", emptyList<Pair<String, String>>(), cardTargets(card, here, listOf(biology)))
    }
}
