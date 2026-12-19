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
}
