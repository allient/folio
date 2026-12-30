package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranslationTextTest {
    @Test fun theLinesOfAPageAreOneSentence() = assertEquals("The quick brown fox jumps over it.", translationText("The quick\n brown fox\njumps  over it. "))

    @Test fun aWordCutAtTheEndOfALineIsWhole() {
        assertEquals("an understanding of it", translationText("an under-\nstanding of it"))
        assertEquals("soft hyphen", translationText("soft hy\u00ADphen"))
        // A hyphen inside a line, or before a capital, belongs to the word.
        assertEquals("a well-known Anglo- Saxon", translationText("a well-known Anglo-\nSaxon"))
    }

    @Test fun paragraphsStayApart() = assertEquals("One two.\nThree.", translationText("One\ntwo.\n \nThree."))

    @Test fun aChapterIsCutAtAWord() {
        val cut = translationText("word ".repeat(2000))
        assertTrue(cut.length <= LONGEST_TRANSLATION + 1 && cut.endsWith("word\u2026"), cut.takeLast(20))
        assertEquals("", translationText(" \n "))
    }

    @Test fun aWordAloneDoesNotTellItsLanguage() {
        assertFalse(tellsItsLanguage("actual"))
        assertTrue(tellsItsLanguage("It was the best of times, it was the worst of times, it was the age."))
    }

    @Test fun theTextGoesToALanguageOfThePerson() {
        assertEquals("es", translationTarget("en", null, listOf("en", "es")))
        assertEquals("fr", translationTarget("en", "fr", listOf("en", "es")))
        assertEquals("es", translationTarget("fr", "fr", listOf("es", "en")))
        assertEquals("en", translationTarget("es", "es", listOf("es")))
        assertNull(translationTarget("en", null, listOf("en", "en")))
    }

    @Test fun theFirstNoteIsOnThePaperOfTheTheme() {
        assertEquals("", firstNote("First", dark = false).pages.single().paperColor)
        assertEquals("#1E2B28", firstNote("First", dark = true).pages.single().paperColor)
    }
}
