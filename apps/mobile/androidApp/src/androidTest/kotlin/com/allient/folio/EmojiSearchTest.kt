package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The bundled CLDR keyword files find stickers by English and translated words. */
@RunWith(AndroidJUnit4::class)
class EmojiSearchTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun search(vararg languages: String) = StickerSearch(runBlocking { languages.map { EmojiKeywords.load(context, it) } }) { null }

    @Test fun findsByEnglishWord() {
        val s = search("en")
        assertTrue(s.matches("happy", "😀"))
        assertTrue(s.matches("hap", "😀"))
        assertFalse(s.matches("happy", "🐶"))
        assertTrue(s.matches("red heart", "❤️"))
    }

    @Test fun findsBySpanishWordIgnoringAccents() {
        val s = search("es", "en")
        assertTrue(s.matches("feliz", "😀"))
        assertTrue(s.matches("corazon", "❤️"))
        assertTrue(s.matches("happy", "😀"))
    }

    @Test fun everyLanguageFileHasTheEmoji() {
        listOf("en", "es", "pt", "fr", "de", "hi", "zh", "tr").forEach { assertTrue(it, runBlocking { EmojiKeywords.load(context, it) }.size > 250) }
        assertTrue(search("zh").matches("笑", "😀"))
        assertTrue(search("tr").matches("kalp", "❤️"))
    }

    @Test fun filterKeepsListOrderWithoutDuplicates() {
        val found = search("en").filter("grin", listOf("a" to listOf("😀", "😃"), "b" to listOf("😃", "🐶")))
        assertEquals(listOf("😀", "😃"), found)
    }

    @Test fun parseIgnoresBomAndVariationSelector() {
        val map = EmojiKeywords.parse("${0xFEFF.toChar()}❤\tred heart|love")
        assertEquals("red heart love", map[EmojiKeywords.key("❤️")])
    }
}
