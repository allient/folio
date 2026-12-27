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
