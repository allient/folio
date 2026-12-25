package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardColoursTest {
    private val card = InkText(text = "Site", kind = "link-web", target = "https://example.com")

    @Test
    fun aCardWithoutColoursLooksAsItAlwaysDid() {
        assertEquals(0xFFFFFFFF.toInt(), CardColours.paper(card))
        assertEquals(0xFF696F74.toInt(), CardColours.ink(card))
    }

    @Test
    fun wordsFollowTheBackgroundUntilAColourIsPicked() {
        for (fill in listOf(0xFFFDDC8C, 0xFFA8D8FF, 0xFFFFA6D2, 0xFF1E2B28, 0xFF000000, 0xFF808080, 0xFFE53935)) {
            val filled = card.copy(fill = fill.toInt())
            assertTrue(PagePaper.contrast(CardColours.ink(filled), CardColours.paper(filled)) >= 3.8f, fill.toString(16))
        }
        assertEquals(0xFF1F4E8C.toInt(), CardColours.ink(card.copy(color = 0xFF1F4E8C.toInt(), fill = 0xFF000000.toInt())))
    }

    @Test
    fun theBackgroundIsWrittenOnlyWhenSet() {
        fun json(text: InkText) = NotebookJson.page(NotebookPage(texts = listOf(text)))
        assertTrue("\"fill\"" !in json(card))
        assertTrue("\"fill\":-12345" in json(card.copy(fill = -12345)))
    }
}
