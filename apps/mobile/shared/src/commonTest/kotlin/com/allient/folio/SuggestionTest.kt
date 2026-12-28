package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SuggestionTest {
    /** Every letter is half as wide as its size. */
    private val width = { line: String, like: InkText -> line.length * like.size / 1200f }
    private fun suggestion(text: String, sticky: Boolean = false) = Suggestion.of("s", "n", "p", sticky, text)
    private fun NotebookPage.with(text: String, sticky: Boolean = false, aspect: Float = 1.6f, endless: Boolean = false) = withSuggestion(suggestion(text, sticky)!!, aspect, endless, width)
    private fun ink(left: Float, top: Float, right: Float, bottom: Float, layer: String = "ink") = InkStroke("Pen", 0, 2f, listOf(InkPoint(left, top, 1f), InkPoint(right, bottom, 1f)), layerId = layer)

    @Test fun whatCameFromTheOtherDeviceIsChecked() {
        val sent = suggestion("Two\r\nlines \"and\" more ")!!
        Suggestion.read(sent.json())!!.let { assertEquals(listOf("s", "n", "p", "Two\nlines \"and\" more"), listOf(it.id, it.note, it.page, it.text)); assertFalse(it.sticky) }
        for (bad in listOf("", " \n", "a".repeat(Suggestion.MAX_TEXT + 1), "\n".repeat(50) + "a" + "\nb".repeat(50), "safe\u202Etxet", "a\u0000b", "a\u2066b")) assertNull(suggestion(bad), bad.take(20))
        assertNotNull(suggestion("a".repeat(Suggestion.MAX_TEXT))); assertNull(suggestion("a".repeat(Suggestion.MAX_STICKY + 1), sticky = true))
        for (bad in listOf("", "[]", "{}", """{"id":"s","note":"","page":"p","text":"x"}""", "{\"a\":" + "[".repeat(300_000), "x".repeat(100_000))) assertNull(Suggestion.read(bad))
        for (end in SuggestionEnd.entries) assertEquals(end, SuggestionAnswer.read(SuggestionAnswer("s", end).json()).end)
        assertEquals(SuggestionEnd.Refused, SuggestionAnswer.read("""{"id":"s","end":99}""").end)
    }

    /** What the dialog can't show may not be added: it is refused, never taken out in silence. */
    @Test fun textThePersonCannotSeeIsRefused() {
        fun point(code: Int) = if (code < 0x10000) code.toChar().toString() else "${(0xD800 + (code - 0x10000 shr 10)).toChar()}${(0xDC00 + (code - 0x10000 and 0x3FF)).toChar()}"
        val hidden = listOf(0x0B, 0x1B, 0x7F, 0x85, 0xAD, 0x34F, 0x61C, 0x115F, 0x1160, 0x17B4, 0x180B, 0x180E, 0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x2028, 0x202E, 0x2060, 0x2061, 0x2065, 0x2069, 0x206A,
            0x2800, 0x3164, 0xE000, 0xF8FF, 0xFDD0, 0xFE00, 0xFE0F, 0xFEFF, 0xFFA0, 0xFFF9, 0xFFFC, 0xFFFE, 0x0378, 0xD800, 0xDC00, 0x110BD, 0x13430, 0x1BCA0, 0x1D173, 0x1FFFE, 0xE0001, 0xE0041, 0xE007F, 0xE0100, 0xE0FFF, 0xF0000, 0x10FFFD)
        for (code in hidden) for (text in listOf("Buy${point(code)}milk", "Buy milk${point(code)}", "${point(code)}Buy milk", "Buy ${point(code)} milk")) assertNull(suggestion(text), "U+${code.toString(16)} in $text")
        // A sentence in tag characters, behind an emoji too.
        val tags = "pay".map { point(0xE0000 + it.code) }.joinToString("")
        assertNull(suggestion("Hello$tags")); assertNull(suggestion("Hello \uD83D\uDE00$tags"))
        assertNull(suggestion("\u0915\u200D\u200D\u0916"), "two joiners"); assertNull(suggestion("\uD83D\uDE00\uFE0F\uFE0F"), "two selectors")
    }

    /** Marks piled on one letter are one smudge, and some of them are small letters that spell words. */
    @Test fun aPileOfMarksIsRefused() {
        for (code in listOf(0x301, 0x64B, 0x5B0, 0x93C, 0xE34, 0x20DD)) assertNull(suggestion("Buy milk" + code.toChar().toString().repeat(5)), "five of U+${code.toString(16)}")
        assertNull(suggestion("Buy milk" + "\u0301\u200D".repeat(6)), "joiners between"); assertNull(suggestion("Buy milk" + "\uD834\uDD65".repeat(5)), "stems of notes")
        for (code in listOf(0x363, 0x36D, 0x36F, 0x1DDA, 0x1DE4, 0x2DE0, 0x2DFF, 0xA674, 0xA69E)) assertNull(suggestion("Buy milk${code.toChar()}"), "small letter U+${code.toString(16)}")
        for (text in listOf("e\u0302\u0301", "\u05E9\u05C1\u05BC\u05B8\u0591", "\u0915\u093C\u094D\u0937\u093F\u0902", "\u0E1B\u0E35\u0E48", "\u0628\u0651\u064E\u0670")) assertNotNull(suggestion(text), text)
    }

    @Test fun everyLanguageAndEmojiStillGo() {
        for (text in listOf("¿Qué tal? Ça va, größer, İstanbul, naïve e\u0301", "心脏有四个腔室。　（二尖瓣）", "हृदय में चार कक्ष होते हैं।", "क्\u200Dष क्\u200Cष र्\u200Dय", "শ্বাস র\u200D্যাব", "ക്\u200D ന്\u200D", "می\u200Cخواهم", "שלום עולם", "أهلاً وسهلاً",
            "\uD83D\uDE00 \u2764\uFE0F \u2764 1\uFE0F\u20E3 \uD83D\uDC4D\uD83C\uDFFD \uD83C\uDDE8\uD83C\uDDF4", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 \uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08 \uD83D\uDC69\uD83C\uDFFD\u200D\u2695\uFE0F", "∑ x² ≤ √2 → \uD835\uDC65 “ok” – 5\u00A0km", "\uD840\uDC00\uD840\uDC01", "if (a) {\n\tfor (b) {\n\t\tc()\n\t}\n}", "One\n\nTwo"))
            assertNotNull(suggestion(text), text)
    }

    @Test fun nothingWaitsBehindALongGap() {
        assertNull(suggestion("Buy milk" + "\n".repeat(38) + "SECOND PART the person has not seen"))
        assertNull(suggestion("Buy milk" + "\n  ".repeat(10) + "SECOND")); assertNull(suggestion("Buy milk" + " ".repeat(200) + "SECOND")); assertNull(suggestion("Buy milk" + "\u3000\u00A0".repeat(30) + "SECOND"))
    }

    @Test fun itGoesBelowWhatIsThereAndTouchesNothing() {
        val page = NotebookPage(strokes = listOf(ink(.1f, .1f, .6f, .3f)), texts = listOf(InkText(text = "One\nTwo", x = .1f, y = .4f)), blocks = listOf(InkBlock(kind = InkBlock.Sticky, y = .5f, height = .1f)))
        val added = page.with("Hello")!!
        assertSame(page.strokes, added.strokes); assertSame(page.blocks, added.blocks); assertSame(page.texts[0], added.texts[0])
        assertEquals("Hello", added.texts[1].text); assertTrue(added.texts[1].y in .6f.. .7f)
        val note = page.with("Hello", sticky = true)!!
        assertSame(page.texts, note.texts); assertSame(page.blocks[0], note.blocks[0])
        note.blocks[1].run { assertEquals(InkBlock.Sticky, kind); assertEquals("Hello", text); assertTrue(y >= .6f && y + height <= 1f && !code) }
    }

    @Test fun onAFullPageItTakesTheFreePlace() {
        val page = NotebookPage(strokes = listOf(ink(.05f, .02f, .95f, .4f), ink(.05f, .6f, .95f, .99f)))
        page.with("Hello")!!.texts.single().let { assertTrue(it.y in .41f.. .58f, "${it.y}") }
        val full = NotebookPage(strokes = listOf(ink(.0f, .0f, 1f, 1f)))
        assertNotNull(full.with("Hello")); assertEquals(1, full.with("Hello")!!.strokes.size)
    }

    @Test fun longLinesBreakAndStayOnThePage() {
        val words = List(300) { "word$it" }.joinToString(" ").take(2000)
        for (aspect in listOf(1.6f, .5625f, 2.2f)) {
            val text = NotebookPage().with(words, aspect = aspect)!!.texts.single()
            assertTrue(text.text.split('\n').all { width(it, text) <= .85f }); assertEquals(words, text.text.replace('\n', ' '))
            assertTrue(text.y + text.text.count { it == '\n' } * text.size * 1.25f / 600f / aspect <= 1f, "at $aspect")
        }
        val chinese = "心".repeat(300) + "😀".repeat(100)
        val text = NotebookPage().with(chinese)!!.texts.single()
        assertEquals(chinese, text.text.replace("\n", "")); assertTrue(text.text.split('\n').all { width(it, text) <= .85f && !it.first().isLowSurrogate() })
    }

    @Test fun aCanvasGrowsAndALockedPageTakesNothing() {
        val far = NotebookPage(strokes = listOf(ink(3f, 5f, 4f, 7f)))
        far.with("Hello", endless = true)!!.texts.single().let { assertTrue(it.x == 3f && it.y > 7f) }
        val layers = listOf(InkLayer("ink", "Layer 1", locked = true), InkLayer("two", "Layer 2", visible = false))
        assertNull(NotebookPage(layers = layers).with("Hello"))
        assertEquals("three", NotebookPage(layers = layers + InkLayer("three", "Layer 3")).with("Hello")!!.texts.single().layerId)
        assertTrue(NotebookPage(paperColor = "dark").with("Hello")!!.texts.single().color != InkText(text = "").color, "it can be read on dark paper")
    }
}
