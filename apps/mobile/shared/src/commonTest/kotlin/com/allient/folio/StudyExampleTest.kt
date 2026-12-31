package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudyExampleTest {
    private val words = StudyExample.Words("The universe", "The universe", List(5) { "Question $it" to "Answer $it" }, "Which one", "Earth", "Your turn", "Hint", List(3) { "More $it" to "Answer $it" },
        "Gone wrong", "Hint", "Exercise", "2", "4")

    @Test fun itsAnswersAreCardsAndTheSecondPageWaitsForThePerson() {
        val note = StudyExample.notebook(words, dark = false)
        val covers = note.pages[0].blocks
        assertEquals(6, covers.size); assertTrue(covers.all { it.kind == InkBlock.Cover && it.review.isEmpty() })
        // Every answer lies under a cover, and no question does.
        fun covered(text: InkText) = covers.any { text.x >= it.x && text.x <= it.x + it.width && text.y >= it.y && text.y <= it.y + it.height }
        note.pages[0].texts.forEach { assertEquals(it.text.startsWith("Answer") || it.text == "Earth", covered(it), it.text) }
        assertTrue(covers.all { it.x >= 0f && it.x + it.width <= 1f && it.y + it.height <= 1f })
        assertEquals(note.pages[1], StudyExample.turn(note))
        assertNull(StudyExample.turn(note.copy(pages = note.pages.mapIndexed { i, page -> if (i == 1) page.copy(blocks = covers.take(1)) else page })))
        assertEquals("", note.pages[0].paperColor); assertEquals("#1E2B28", StudyExample.notebook(words, dark = true).pages[0].paperColor)
    }

    @Test fun goingThroughItAgainMakesItsOwnCardsNew() {
        val note = StudyExample.notebook(words, dark = false)
        val done = note.copy(pages = note.pages.map { page -> page.copy(blocks = (page.blocks.ifEmpty { note.pages[0].blocks.take(1) }).map { it.copy(review = "d=1;i=1;e=2500;r=1;l=0") }) })
        val again = StudyExample.again(done)
        assertTrue(again.pages[0].blocks.all { it.review.isEmpty() }); assertEquals(done.pages[1], assertNotNull(again.pages[1]))
    }

    @Test fun aHintIsBrokenIntoLinesThatFit() {
        assertEquals("one two\nthree", StudyExample.wrapped("one two three", 8))
        assertEquals("短い\n文章。", StudyExample.wrapped("短い文章。", 4))
        assertTrue(StudyExample.wrapped("Drag over each answer to cover it. Then tap Try it, and see whether you know it.").lines().all { StudyExample.units(it) <= StudyExample.LINE + 6 })
    }
}
