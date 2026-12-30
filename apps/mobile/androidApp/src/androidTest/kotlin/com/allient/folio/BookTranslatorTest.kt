package com.allient.folio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class BookTranslatorTest {
    @Test fun itKnowsLanguagesByAnyOfTheirTags() {
        assertEquals("es", BookTranslator.known("es-MX"))
        assertEquals("en", BookTranslator.known("en_US".replace('_', '-')))
        assertEquals("zh", BookTranslator.known("zh-Hans-CN"))
        assertNull(BookTranslator.known("")); assertNull(BookTranslator.known(null)); assertNull(BookTranslator.known("xx"))
        assertTrue("The app's languages", listOf("en", "es", "pt", "fr", "de", "hi", "zh", "tr").all { tag -> BookTranslator.languages.any { it.first == tag } })
    }

    @Test fun aPassageTellsItsLanguage() = runBlocking {
        assertEquals("en", BookTranslator.identify("It was the best of times, it was the worst of times, it was the age of wisdom."))
        assertEquals("fr", BookTranslator.identify("Longtemps, je me suis couché de bonne heure, et mes yeux se fermaient aussitôt."))
    }

    @Test fun englishNeedsNoDownload() = runBlocking { assertTrue(BookTranslator.missing("en", "en").isEmpty()) }

    /** Runs where the Spanish model has been downloaded; the test downloads nothing itself. */
    @Test fun aPassageIsTranslatedParagraphByParagraph() = runBlocking {
        assumeTrue("Spanish is on the device", BookTranslator.missing("en", "es").isEmpty())
        val lines = BookTranslator.translate("The house is big.\nThe water is cold.", "en", "es").lowercase().split("\n")
        assertEquals(2, lines.size)
        assertTrue(lines.toString(), "casa" in lines[0] && "agua" in lines[1])
    }
}
