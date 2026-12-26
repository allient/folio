package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class TextUtilsTest {
    @Test
    fun collapseWhitespaceJoinsLinesAndTrims() {
        assertEquals("Grant of Patent License.", "  Grant of\r\n Patent \tLicense.\n".collapseWhitespace())
    }

    @Test
    fun safeFileNameKeepsLettersAndReplacesSeparators() {
        assertEquals("Física (2026) notes", "Física (2026) notes".toSafeFileName("Book"))
        assertEquals("a_b_c", "a/b:c".toSafeFileName("Book"))
    }

    @Test
    fun safeFileNameFallsBackAndCaps() {
        assertEquals("Book", "   ".toSafeFileName("Book"))
        assertEquals(100, "x".repeat(300).toSafeFileName("Book").length)
    }

    @Test
    fun safeFileNameKeepsEveryScript() {
        // Vowel signs (combining marks) are part of the word in Indic scripts; they used to become "_".
        assertEquals("हिंदी नोट्स", "हिंदी नोट्स".toSafeFileName("Book"))
        assertEquals("বাংলা খাতা", "বাংলা খাতা".toSafeFileName("Book"))
        assertEquals("தமிழ்", "தமிழ்".toSafeFileName("Book"))
        assertEquals("ภาษาไทย", "ภาษาไทย".toSafeFileName("Book"))
        assertEquals("数学笔记", "数学笔记".toSafeFileName("Book"))
        assertEquals("ملاحظات", "ملاحظات".toSafeFileName("Book"))
        assertEquals("Cafe\u0301", "Cafe\u0301".toSafeFileName("Book"))
        // Joiners that shape conjuncts and emoji stay; emoji stay.
        assertEquals("ক্\u200Dষ", "ক্\u200Dষ".toSafeFileName("Book"))
        assertEquals("Notes 📚", "Notes 📚".toSafeFileName("Book"))
    }

    @Test
    fun safeFileNameRefusesSpoofingAndSeparators() {
        // A right-to-left override could disguise the extension (…\u202Etxt.exe): it is replaced.
        assertEquals("a_b", "a\u202Eb".toSafeFileName("Book"))
        assertEquals("a_b_c_d", "a\\b*c?d".toSafeFileName("Book"))
        assertEquals("_", "\u0000".toSafeFileName("Book"))
        assertEquals("a_b", "a\uD83Db".toSafeFileName("Book"))
    }

    @Test
    fun safeFileNameNeverCutsACharacterInHalf() {
        val name = "x".repeat(99) + "📚📚"
        val safe = name.toSafeFileName("Book")
        assertEquals("x".repeat(99), safe)
    }

    @Test fun webAddressesAreCompletedOrRefused() {
        assertEquals("https://example.com/a?u=http://b.c", webAddress(" example.com/a?u=http://b.c "))
        assertEquals("http://192.168.1.5:8080/x", webAddress("http://192.168.1.5:8080/x"))
        assertEquals("https://localhost:3000", webAddress("localhost:3000"))
        assertEquals("https://intranet/wiki", webAddress("https://intranet/wiki"))
        assertEquals("HTTPS://Example.com", webAddress("HTTPS://Example.com"))
        assertEquals("http://example.com/a", webAddress("https://https://http://example.com/a"))
        assertEquals("https://a.com/https://b.com", webAddress("https://a.com/https://b.com"))
        listOf("", "https://", "https://https://", "https:///path", "example", "two words.com", "javascript:alert(1)", "ftp://example.com", "file:///sdcard/a", "name@example.com", ".", "example.com:port")
            .forEach { assertEquals(null, webAddress(it), it) }
    }
}
