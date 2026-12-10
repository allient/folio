package com.allient.folio

import com.allient.folio.CodeHighlight.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodeHighlightTest {
    private fun kinds(code: String) = CodeHighlight.spans(code).map { code.substring(it.start, it.end) to it.kind }

    @Test fun keywordsStringsNumbers() {
        assertEquals(listOf("fun" to Kind.Keyword, "return" to Kind.Keyword, "\"hi\"" to Kind.Text, "42" to Kind.Number),
            kinds("fun greet() { return \"hi\" + 42 }"))
    }

    @Test fun comments() {
        assertEquals(listOf("def" to Kind.Keyword, "# note" to Kind.Comment), kinds("def f(): # note"))
        assertEquals(listOf("/* a\nb */" to Kind.Comment, "int" to Kind.Keyword), kinds("/* a\nb */ int x"))
        assertEquals(listOf("// x" to Kind.Comment), kinds("a = b // x"))
        assertEquals(listOf("-- all" to Kind.Comment, "SELECT" to Kind.Keyword), kinds("-- all\nSELECT *"))
        // i-- is code, not a comment.
        assertTrue(kinds("i--").isEmpty())
    }

    @Test fun identifiersAreNotKeywords() {
        assertTrue(kinds("format iffy value2 _for").isEmpty())
        assertEquals(listOf("'a\\'b'" to Kind.Text), kinds("x = 'a\\'b'"))
    }

    @Test fun unterminatedStringStopsAtLineEnd() {
        assertEquals(listOf("\"open" to Kind.Text, "let" to Kind.Keyword), kinds("\"open\nlet y"))
    }

    @Test fun tabs() = assertEquals("    x", CodeHighlight.expandTabs("\tx"))
}
