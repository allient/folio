package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PassageTextTest {
    @Test fun aLinkIsReadBackAsItWasKept() {
        listOf(PassageLink.Page(4), PassageLink.Web("https://example.com/a?b=c"), PassageLink.Book("b1"), PassageLink.Note("n1")).forEach { assertEquals(it, PassageLink.of(it.stored())) }
    }

    @Test fun aLinkThatOpensAnythingElseIsNone() {
        listOf("", "page:-1", "page:x", "book:", "note:", "file:///etc/hosts", "javascript:alert(1)", "intent://x", "http://").forEach { assertNull(PassageLink.of(it), it) }
    }

    @Test fun oneWordIsToldFromAPhrase() {
        assertEquals("garden", singleWord(" “garden,” "))
        assertEquals("don't", singleWord("don't"))
        assertNull(singleWord("the garden"))
        assertNull(singleWord("—"))
    }

    @Test fun readingGoesOnWhereThePassageEnds() {
        val page = listOf("One is here.", "Two is there.", "Three is gone.")
        assertEquals(1, afterPassage(page, "is here."))
        assertEquals(1, afterPassage(page, "here. Two"))
        assertEquals(2, afterPassage(page, "One is here. Two is there."))
        assertEquals(3, afterPassage(page, "Three is gone."))
        assertEquals(3, afterPassage(page, "nowhere"))
        assertEquals(3, afterPassage(page, "…"))
    }

    @Test fun endingsLeadToTheWordInTheDictionary() {
        mapOf("Gardens" to "garden", "studies" to "study", "running" to "run", "making" to "make", "stopped" to "stop", "boxes" to "box", "man’s" to "man")
            .forEach { (written, word) -> assertEquals(written.lowercase().replace('’', '\''), dictionaryForms(written).first()); assertEquals(true, word in dictionaryForms(written), written) }
        assertEquals(listOf("is"), dictionaryForms("is"))
    }

    @Test fun anArticleIsReadWithAndWithoutAFixedOrder() {
        assertEquals(listOf('t' to "gɑː", 'm' to "A place."), starDictFields("gɑː\u0000A place.".encodeToByteArray(), "tm"))
        assertEquals(listOf('m' to "One", 'h' to "<b>Two</b>"), starDictFields("mOne\u0000h<b>Two</b>\u0000".encodeToByteArray(), ""))
        assertEquals(listOf('m' to "After"), starDictFields(byteArrayOf('W'.code.toByte(), 0, 0, 0, 2, 9, 9) + "mAfter".encodeToByteArray(), ""))
        assertEquals(emptyList(), starDictFields(byteArrayOf('W'.code.toByte(), 127, 0, 0, 2, 9), ""))
    }
}
