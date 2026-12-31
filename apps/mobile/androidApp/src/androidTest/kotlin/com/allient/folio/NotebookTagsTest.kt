package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NotebookTagsTest {
    private fun stroke(vararg tags: String) = InkStroke(brush = "Gel Pen", color = -16777216, width = 2f, points = listOf(InkPoint(.1f, .1f, 1f), InkPoint(.2f, .2f, 1f)), tags = tags.toList())

    @Test fun tagsOnTheWritingAreFoundPageByPageAndTakenOff() {
        val plain = NotebookPage(strokes = listOf(stroke()))
        val first = NotebookPage(strokes = listOf(stroke("exam"), stroke("exam", "formula"), stroke()))
        val second = NotebookPage(strokes = listOf(stroke("exam")))
        val reader = WritingTags()
        val found = reader.of(listOf(plain, first, second))
        assertEquals(mapOf("exam" to listOf(first.id, second.id), "formula" to listOf(first.id)), found.mapValues { (_, pages) -> pages.map { it.id } })
        assertSame(plain, plain.untagged("exam"))
        val pages = listOf(plain, first, second).map { it.untagged("exam") }
        assertEquals(first.strokes.map { it.id }, pages[1].strokes.map { it.id })
        assertEquals(setOf("formula"), reader.of(pages).keys)
    }

    @Test fun aTagIsTypedWithOrWithoutItsSign() {
        assertEquals("exam", tagTyped("  # exam "))
        assertEquals("", tagTyped(" # "))
    }
}
