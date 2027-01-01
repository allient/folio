package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CardPaperTest {
    private fun ink(x: Float, y: Float) = InkStroke(brush = "Pen", points = listOf(InkPoint(x, y, .5f), InkPoint(x + .1f, y + .01f, .5f)), color = 0, width = 2f)
    private val first = CardPaper.rooms[0]
    private val second = CardPaper.rooms[1]
    private fun page(vararg strokes: InkStroke) = NotebookPage(template = CardPaper.ID, strokes = strokes.toList())

    @Test fun anAnswerWrittenByHandBecomesACardAndAQuestionAloneDoesNot() {
        val page = page(ink(.2f, first.top + .02f), ink(.2f, first.line + .03f), ink(.2f, second.top + .02f))
        assertEquals(1, CardPaper.ready(page))
        val cover = CardPaper.covered(page).blocks.single()
        assertEquals(InkBlock.Cover, cover.kind)
        assertTrue(cover.y > first.line && cover.y + cover.height < first.bottom && cover.x < .1f && cover.x + cover.width > .9f)
        assertEquals("", cover.review)
    }

    @Test fun aCardIsMadeOnceAndKeepsItsReview() {
        val made = CardPaper.covered(page(ink(.2f, first.line + .03f)))
        val reviewed = made.copy(blocks = made.blocks.map { it.copy(review = "d=1") }, strokes = made.strokes + ink(.3f, first.line + .06f))
        assertEquals(0, CardPaper.ready(reviewed)); assertSame(reviewed, CardPaper.covered(reviewed))
    }

    @Test fun otherPaperIsNeverCovered() {
        val note = Notebook(title = "Lectures", pages = listOf(page(ink(.2f, first.line + .03f)).copy(template = "ruled")))
        assertSame(note, CardPaper.covered(note))
    }

    @Test fun typedAnswersCountToo() =
        assertEquals(1, CardPaper.ready(page().copy(texts = listOf(InkText(text = "Paris", x = .1f, y = second.line + .05f)))))

    @Test fun theNextCardGoesOnTheSamePageUntilItIsFull() {
        val (note, page) = CardPaper.next(null, "My cards", "")
        assertEquals(page.id, note.pages.single().id)
        val some = note.copy(pages = listOf(page.copy(strokes = CardPaper.rooms.dropLast(1).map { ink(.2f, it.top + .02f) })))
        assertEquals(page.id, CardPaper.next(some, "My cards", "").second.id)
        val full = note.copy(pages = listOf(page.copy(strokes = CardPaper.rooms.map { ink(.2f, it.top + .02f) })))
        val (longer, added) = CardPaper.next(full.copy(pages = full.pages.map { it.copy(paperColor = "beige") }), "My cards", "dark")
        assertEquals("beige", added.paperColor)
        assertNotEquals(page.id, added.id); assertEquals(listOf(page.id, added.id), longer.pages.map { it.id })
    }

    @Test fun theCardsStayOnThePage() = assertTrue(CardPaper.rooms.last().bottom < .97f && CardPaper.rooms.zipWithNext().all { (a, b) -> a.bottom < b.top })
}
