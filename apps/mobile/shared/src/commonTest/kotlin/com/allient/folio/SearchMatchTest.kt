package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchMatchTest {
    @Test fun foldsCaseAndAccents() {
        assertEquals("cafe nino", normalizeForSearch("CAFÉ Niño"))
        assertEquals("strasse", normalizeForSearch("Straße"))
        assertEquals("istanbul isik", normalizeForSearch("İstanbul IŞIK"))
        assertEquals("isik", normalizeForSearch("ışık"))
    }

    @Test fun prefixOfAnyWord() {
        val words = listOf("grinning face", "happy", "smile")
        assertTrue(matchesAll("hap", words))
        assertTrue(matchesAll("FACE gri", words))
        assertFalse(matchesAll("appy", words))
        assertFalse(matchesAll("happy sad", words))
    }

    @Test fun ignoresAccentsBothWays() {
        assertTrue(matchesAll("corazon", listOf("corazón rojo")))
        assertTrue(matchesAll("corazón", listOf("corazon")))
    }

    @Test fun emptyQueryMatchesEverything() {
        assertTrue(matchesAll("  ", listOf("x")))
        assertTrue(matchesAll("", emptyList()))
    }

    @Test fun chineseMatchesInsideAWord() {
        assertTrue(matchesAll("笑", listOf("笑脸")))
        assertTrue(matchesAll("脸", listOf("笑脸", "高兴")))
        assertFalse(matchesAll("哭", listOf("笑脸")))
    }

    @Test fun punctuationSplitsWords() {
        assertTrue(matchesAll("bed", listOf("hospital-bed")))
    }
}
