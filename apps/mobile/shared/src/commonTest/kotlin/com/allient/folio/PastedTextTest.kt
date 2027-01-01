package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PastedTextTest {
    /** [it] with its styles in sight: {b:words}. */
    private fun seen(it: StyledText?): String? {
        if (it == null) return null
        val out = StringBuilder(); var at = 0
        for (run in TextStyles.runs(it.styles, it.text)) {
            out.append(it.text, at, run.start).append('{')
            if (run.scale > 1.3f) out.append('T') else if (run.scale > 1f) out.append('H')
            if (run.bold) out.append('b'); if (run.italic) out.append('i'); if (run.underline) out.append('u'); if (run.strike) out.append('s'); if (run.code) out.append('c')
            out.append(':').append(it.text, run.start, run.end).append('}'); at = run.end
        }
        return out.append(it.text.substring(at)).toString()
    }
    private fun md(text: String) = seen(PastedText.markdown(text))
    private fun web(html: String) = seen(PastedText.html(html))

    @Test fun marksBecomeStyles() {
        assertEquals("a {b:bold} and {i:slanted} word, {bi:both} and {s:gone}", md("a **bold** and *slanted* word, ***both*** and ~~gone~~"))
        assertEquals("{b:bold} {i:slanted}", md("__bold__ _slanted_"))
        assertEquals("{b:all of }{bi:it}{b: here}", md("**all of *it* here**"))
        assertEquals("run {c:a * b}", md("run `a * b`")); assertEquals("{u:Folio} (https://folio.allient.io)", md("[Folio](https://folio.allient.io)")); assertEquals("*as it is*", md("\\*as it is\\*"))
    }

    @Test fun headingsAndLists() {
        assertEquals("{Tb:Cells}\n{Hb:Parts}\n{b:Small}", md("# Cells\n## Parts ##\n#### Small"))
        assertEquals("• one\n    ◦ inside\n• {b:two}", md("- one\n  - inside\n* **two**")); assertEquals("1. first\n2. {i:second}", md("1. first\n2. *second*"))
        assertEquals("☐ to do\n☑ done", md("- [ ] to do\n- [x] done")); assertEquals("before\n{c:x = **1**}\nafter", md("before\n```kotlin\nx = **1**\n```\nafter"))
    }

    @Test fun plainWordsStayPlain() {
        for (text in listOf("2 * 3 * 4 = 24", "def f(*args, **kwargs)", "snake_case_name and other_name_too", "1. only\n2. numbers", "a - b", "#hashtag", "C:\\temp", "**", "a ** b", "```\nno end", "it's 5*3*2", "", "\n"))
            assertNull(md(text), text)
        assertNull(PastedText.read("just words", "<meta charset='utf-8'><span>just words</span>"))
    }

    @Test fun websitesKeepTheirLook() {
        assertEquals("A {b:bold} word & {i:more}", web("<p>A <b>bold</b> word &amp; <em>more</em></p>"))
        assertEquals("{Tb:Cells}\n\nText\n\n• one\n• two\n    1. a\n    2. b\n\nEnd", web("<h1>Cells</h1>\n<p>Text</p><ul>\n<li>one</li>\n<li>two<ol><li>a</li><li>b</li></ol></li></ul><p>End</p>"))
        assertEquals("plain {bi:both}", web("""<b style="font-weight:normal;" id="docs-x"><span style="font-weight:400">plain </span><span style="font-weight:700;font-style:italic">both</span></b>"""))
        assertEquals("one\ntwo", web("<div>one</div><div>two</div>")); assertEquals("a {b:b} c", web("a&nbsp;<strong>b</strong>&nbsp;c")); assertEquals("3. x\n4. y", web("<ol start=\"3\"><li><p>x</p></li><li>y</li></ol>"))
    }

    @Test fun nothingButWordsIsTaken() {
        assertEquals("seen", web("<head><title>t</title><style>p{}</style></head><script>alert(1)</script><!-- no -->seen<iframe src=x>in</iframe><img src=x onerror=y>"))
        assertEquals("1 < 2", web("1 < 2")); assertEquals("😀", web("&#128512;")); assertEquals("{b:x}", web("<b".repeat(3) + ">x"))
        assertTrue(PastedText.html("<div>".repeat(20_000) + "x").text.isNotEmpty()); assertTrue(PastedText.markdown("*a ".repeat(3_000) + "**b**")!!.styles.isNotEmpty())
    }

    @Test fun whatTheWebsiteSaysWinsOverTheMarks() {
        assertEquals("{b:x} *y*", seen(PastedText.read("x *y*", "<b>x</b> *y*"))); assertEquals("{b:x}", seen(PastedText.read("**x**", "<pre>**x**</pre>".replace("pre", "span"))))
    }

    @Test fun stylesFollowTheWords() {
        val text = "a bold word"; val styles = TextStyles.toggled("", text, 2, 6, TextStyles.BOLD)
        fun after(new: String) = seen(StyledText(new, TextStyles.adjusted(styles, text, new)))
        assertEquals("a {b:bolder} word", after("a bolder word")); assertEquals("so a {b:bold} word", after("so a bold word")); assertEquals("a {b:bo} word", after("a bo word")); assertEquals("a  word", after("a  word")); assertEquals("", after(""))
        assertEquals("", TextStyles.toggled(styles, text, 2, 6, TextStyles.BOLD)); assertEquals("a {b:b}{bi:ol}{b:d} word", seen(StyledText(text, TextStyles.toggled(styles, text, 3, 5, TextStyles.ITALIC))))
        assertEquals("a {b:bold} {i:new} word", seen(TextStyles.inserted(StyledText(text, styles), 7, 7, PastedText.markdown("*new*")!!.let { StyledText(it.text + " ", TextStyles.encode(IntArray(4) { i -> if (i < 3) TextStyles.ITALIC else 0 })) })))
    }

    @Test fun damagedStylesAreNone() {
        for (bad in listOf("x", "5", "4;0-2:1", "5;3-2:1", "5;0-9:1", "5;0-3:1;2-4:1", "5;a-b:c", "5;;", "5;-1-2:1")) assertEquals(emptyList(), TextStyles.runs(bad, "words"), bad)
    }

    @Test fun longLinesBreakAndListsGoOnUnderTheirWords() {
        fun wrap(text: StyledText, room: Float) = TextStyles.wrapped(text, room) { a, b -> (b - a).toFloat() }
        for ((text, room) in listOf("one two three four" to 9f, "a\n\nlonger words here" to 8f, "unbreakable" to 3f)) assertEquals(wrappedLines(text, room) { it.length.toFloat() }.joinToString("\n"), wrap(StyledText(text), room).text, text)
        assertEquals("• one two\n  {b:three}\n  {b:four}", seen(wrap(PastedText.markdown("- one two **three four**")!!, 9f)))
    }
}
