package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class InkWordTest {
    private fun letter(id: String, x: Float, y: Float = .2f, high: Float = .02f) = InkStroke("Pen", 0, 2f, listOf(InkPoint(x, y, .5f), InkPoint(x + .02f, y + high, .5f)), id = id)
    private val page = listOf(letter("a", .10f), letter("b", .125f), letter("c", .15f), letter("d", .22f), letter("e", .245f), letter("under", .125f, .26f), letter("frame", .05f, .1f, .4f))

    @Test fun theLettersOfOneWord() {
        for (id in listOf("a", "b", "c")) assertEquals(setOf("a", "b", "c"), InkWord.around(page.first { it.id == id }, page, 1.6f))
        assertEquals(setOf("d", "e"), InkWord.around(page.first { it.id == "e" }, page, 1.6f))
    }
    @Test fun aDotTakesTheWordUnderIt() {
        val dot = letter("dot", .127f, .192f, .002f)
        assertEquals(setOf("dot", "a", "b", "c"), InkWord.around(dot, page + dot, 1.6f))
    }
    @Test fun alone() = assertEquals(setOf("x"), InkWord.around(letter("x", .8f, .8f), page, 1.6f))
}
