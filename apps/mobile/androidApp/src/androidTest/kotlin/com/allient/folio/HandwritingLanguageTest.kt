package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HandwritingLanguageTest {
    private fun better(text: String, current: String, recent: List<String> = emptyList()) =
        runBlocking { HandwritingRecognizer.betterLanguage(text, current, recent) }

    @Test
    fun spanishReadWithEnglishSwitchesToSpanish() =
        assertEquals("es", better("Hola cómo estás el día de hoy", "en-US", listOf("en-US", "es")))

    @Test
    fun englishReadWithSpanishSwitchesToTheRecentEnglish() =
        assertEquals("en-US", better("Hello how are you. I believe we can talk about the weather", "es", listOf("es", "en-US")))

    @Test
    fun sameLanguageAndShortNotesKeepTheChoice() {
        assertNull(better("Hello how are you doing today", "en-US"))
        assertNull(better("Hola", "en-US"))
        assertNull(better("HI", "es"))
    }

    @Test
    fun gestureModelsAreNeverOffered() = assertFalse(HandwritingRecognizer.languages.any { it.first.endsWith("-x-gesture") })
}
