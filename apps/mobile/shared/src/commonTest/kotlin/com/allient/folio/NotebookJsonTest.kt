package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotebookJsonTest {
    private fun note() = Notebook(
        id = "n", title = "Tab\t\"q\" / \\ \u0001 ñ 日本", updatedAt = 1_700_000_000_123, tags = listOf("a", "b"), folderId = "f", favorite = true, openedAt = 3, lastViewedPageId = "p2",
        createdAt = 5, pageAspect = .5625f, pins = listOf(CanvasPin("c", "Pin", .25f, .5f, 2f)),
        attachments = listOf(NoteAttachment("a", "rec", "media/a.m4a", "audio/mp4", inkTimes = mapOf("s" to 1500L))),
        pages = listOf(
            NotebookPage(id = "p1", template = "lined", paperColor = "#102030", layers = listOf(InkLayer("ink", "Layer 1"), InkLayer("x", "Two", visible = false, locked = true)),
                strokes = listOf(InkStroke("Pen", 0xFF123456.toInt(), 2.5f, listOf(InkPoint(.1f, .2f, .5f, 0), InkPoint(.9f, 1f, 0f, 9_000L)), id = "s", tags = listOf("t"), filled = true, fillColor = 7, variant = "v")),
                texts = listOf(InkText(id = "t", text = "Hello\nWorld", fontFiles = listOf("media/f.ttf"))), images = listOf(InkImage(id = "i", path = "media/i.jpg", flipX = true)),
                blocks = listOf(InkBlock(id = "b", kind = InkBlock.Table, rows = listOf(.5f, .5f), columns = listOf(1f), merges = listOf(listOf(0, 0, 1, 0)), textColor = 9, review = "d=1", code = true))),
            NotebookPage(id = "p2"),
        ),
    )

    @Test fun aNotebookReadsBackWhatWasWritten() {
        val text = NotebookJson.notebook(note())
        val back = NotebookJsonReader().parse(text)
        assertEquals(note().copy(pages = note().pages), back)
        assertEquals(text, NotebookJson.notebook(back))
    }

    @Test fun numbersAreSpelledLikeOrgJson() {
        val page = NotebookPage(id = "p", strokes = listOf(InkStroke("Pen", 1, 3f, listOf(InkPoint(1f, .5f, 0f, 2), InkPoint(.123456789f, 1e-7f, 1f)), id = "s")))
        val text = NotebookJson.page(page)
        assertTrue(text.contains("\"width\":3,"), text)
        assertTrue(text.contains("\"x\":1,"), text)
        assertTrue(text.contains("\"y\":0.5,"), text)
        assertTrue(text.contains("\"x\":0.12346,"), text)
        assertTrue(text.contains("\"texture\":0.6499999761581421") || text.contains("\"texture\":0.65"), text)
    }

    @Test fun aBrokenNumberStopsTheWrite() {
        assertFailsWith<IllegalArgumentException> { NotebookJson.page(NotebookPage(strokes = listOf(InkStroke("Pen", 0, 2f, emptyList(), texture = Float.NaN)))) }
    }

    @Test fun theNoteRowHoldsNoPagesAndFieldsLeftAtDefaultStayOut() {
        val meta = NotebookJson.metadata(note())
        assertFalse(meta.contains("\"pages\""))
        assertTrue(meta.endsWith("}"))
        assertFalse(NotebookJson.notebook(Notebook(title = "x")).contains("pageAspect"))
    }

    @Test fun theReaderCountsEveryCharacterAndStopsOverTheLimit() {
        val text = NotebookJson.notebook(note())
        var refused = 0
        val failure = runCatching { NotebookJsonReader().read({ StringCharSource(text) }, 30, Long.MAX_VALUE, { refused++; throw IllegalStateException("over") }) {} }
        assertTrue(failure.exceptionOrNull() is IllegalStateException)
        assertEquals(1, refused)
        val ok = NotebookJsonReader().read({ StringCharSource("\uFEFF$text") }, Long.MAX_VALUE, Long.MAX_VALUE, { error("never") }) {}
        assertEquals(note().id, ok.id)
    }

    @Test fun theParserReadsEveryKindOfTokenAndEscape() {
        val reader = JsonPull(StringCharSource("""{"a":[1,-2.5e3,"x\u00e9\n\"/\\",true,false,null,{}],"b":{"c":[]}} trailing"""))
        reader.beginObject()
        assertEquals("a", reader.nextName()); reader.beginArray()
        assertEquals("1", reader.nextNumberText()); assertEquals(-2500.0, reader.nextDouble()); assertEquals("xé\n\"/\\", reader.nextString())
        assertTrue(reader.nextBoolean()); assertFalse(reader.nextBoolean()); reader.nextNull(); reader.skipValue(); assertFalse(reader.hasNext()); reader.endArray()
        assertEquals("b", reader.nextName()); reader.skipValue(); assertFalse(reader.hasNext()); reader.endObject()
    }

    @Test fun brokenTextIsRefused() {
        for (bad in listOf("", "{", """{"a"}""", """{"a":}""", """{"a":1,}""", """[1 2]""", """{"a":"x""", """{"a":tru}""", """{"a":1e}""", """{"a":"\q"}"""))
            assertFailsWith<IllegalArgumentException>(bad) { NotebookJsonReader().metadata(bad).also { it.keys() }.let { if (bad.isEmpty()) error("empty") } }
        assertFailsWith<IllegalArgumentException> { NotebookJsonReader().parse("""{"id":"n"}""") }
        assertFailsWith<IllegalArgumentException> { NotebookJsonReader().parse("""{"id":"n","pages":[1]}""") }
    }

    @Test fun oddStoredValuesFallBackAndClampAsBefore() {
        val text = """{"id":"n","title":5,"infiniteCanvas":"true","pages":[{"id":"p","strokes":[{"id":"s","width":"9999","points":[{"x":"2","y":-1,"pressure":7}],"color":"12","filled":"TRUE"}],"texts":[{"id":"t","size":0,"x":null}]}]}"""
        val note = NotebookJsonReader().parse(text)
        assertEquals("5", note.title)
        assertEquals(true, note.infiniteCanvas)
        val stroke = note.pages.single().strokes.single()
        assertEquals(256f, stroke.width); assertEquals(12, stroke.color); assertTrue(stroke.filled)
        assertEquals(1f, note.pages.single().texts.single().size)
    }
}
