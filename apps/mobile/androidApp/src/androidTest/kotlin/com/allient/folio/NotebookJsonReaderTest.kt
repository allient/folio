package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.StringReader
import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** [NotebookJsonReader] must read every stored value exactly as the org.json reader it replaced ([LegacyNotebookReader]) did. */
@RunWith(AndroidJUnit4::class)
class NotebookJsonReaderTest {
    private fun rich(): Notebook {
        val page = NotebookPage(
            id = "p1", template = "lined", outline = "Chapter",
            layers = listOf(InkLayer("ink", "Layer 1"), InkLayer("two", "Second", visible = false, locked = true)),
            strokes = listOf(
                InkStroke("Pen", 0xFF123456.toInt(), 2.5f, listOf(InkPoint(.1f, .2f, .5f, 0), InkPoint(.9f, 1f, 0f, 9_000_000L)), id = "s1", tags = listOf("a", "b"), filled = true, engine = JetpackInkEngine.FORMAT, fillColor = 0x5AF7D33B, variant = "v"),
                InkStroke("Marker", 0, 16f, listOf(InkPoint(0f, 0f, 1f)), id = "s2", fillColor = null),
            ),
            texts = listOf(InkText(id = "t1", text = "Hello \"x\" / \n ñ 🖊️", x = .1f, y = .5f, kind = "note", rotation = 12.5f, fontFiles = listOf("/data/x/files/media/a.ttf")),
                InkText(id = "t2", text = "Site", kind = "link-web", target = "https://example.com", fill = 0xFFFDDC8C.toInt())),
            images = listOf(InkImage(id = "i1", path = "media/p.jpg", rotation = -45f, flipY = true)),
            blocks = listOf(
                InkBlock(id = "b1", kind = InkBlock.Table, rows = listOf(.25f, .75f), columns = listOf(.5f, .5f), merges = listOf(listOf(0, 0, 1, 1)), textColor = 0xFF112233.toInt()),
                InkBlock(id = "b2", kind = InkBlock.Cover, review = "d=1;i=2", code = true),
            ),
            paperColor = "#102030", day = 20_819,
        )
        return Notebook(id = "n1", title = "Rich", updatedAt = 1_700_000_000_123, pages = listOf(page, NotebookPage(id = "p2")), tags = listOf("t1", "t2"),
            attachments = listOf(NoteAttachment("a1", "rec", "media/a.m4a", "audio/mp4", inkTimes = mapOf("s1" to 1200L))), folderId = "f1", favorite = true,
            openedAt = 5, lastViewedPageId = "p2", createdAt = 7, pageAspect = .5625f, cover = "rose", coverImage = "/media/cover.jpg",
            calendar = 2027, events = listOf(CalendarEvent("e1", 20_819, "Bill \"q\"", 600, 60, CalendarEvent.MONTH, 1_798_000_000_000), CalendarEvent("e2", 20_820, "Day off"), CalendarEvent("e3", 20_821, "Buy ink", todo = true, doneOn = 20_825), CalendarEvent("e4", 20_822, "Class", 540, length = 90)), pins = listOf(CanvasPin("c1", "Pin", .1f, .2f, 1.5f)))
    }

    private fun canvas() = Notebook(id = "c1", title = "Canvas", infiniteCanvas = true, canvasVersion = 1,
        pages = listOf(NotebookPage(id = "p", strokes = listOf(InkStroke("Pen", 1, 2f, listOf(InkPoint(-250f, 5000.5f, .5f, 10), InkPoint(90000f, -90000f, 1f, 20)), id = "s")))))

    /** The old streamed reader, the one every load and import used (its object path read a stored `-0` as 0.0 where this one reads -0.0). */
    private fun legacy(json: String): Result<Notebook> = runCatching { LegacyNotebookReader.readNotebook({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE) {} }
    private fun current(json: String): Result<Notebook> = runCatching { NotebookStorage.deserializeNotebook(json) }

    private fun same(json: String) {
        val old = legacy(json); val new = current(json)
        if (old.isSuccess != new.isSuccess) fail("old ${old.exceptionOrNull() ?: "read"} but new ${new.exceptionOrNull() ?: "read"} for $json")
        if (old.isSuccess) assertEquals(json, steady(old.getOrThrow()), steady(new.getOrThrow()))
    }

    /** A note without a stored time gets "now", and anything without an id gets a made-up one: both differ between two reads. */
    private fun steady(note: Notebook): String {
        val now = System.currentTimeMillis()
        fun fix(time: Long) = if (kotlin.math.abs(now - time) < 60_000) 0L else time
        return note.copy(updatedAt = fix(note.updatedAt), createdAt = fix(note.createdAt)).toString()
            .replace(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), "made-up")
    }

    @Test fun whatTheWriterMakesReadsTheSameAsBefore() {
        for (note in listOf(rich(), canvas(), Notebook(title = "Plain"))) {
            val json = serializeNotebook(note)
            same(json)
            assertEquals(legacy(json).getOrThrow(), current(json).getOrThrow())
        }
    }

    @Test fun theStreamedReadersAgreeWithTheOldOnes() {
        val json = serializeNotebook(rich())
        val old = LegacyNotebookReader.readNotebook({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE) {}
        assertEquals(old, NotebookStorage.readNotebook({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE) {})
        val pages = mutableListOf<NotebookPage>()
        val shell = NotebookStorage.readNotebookStream({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE, {}) { pages += it }
        assertEquals(old.copy(pages = emptyList()).copy(pages = shell.pages), shell)
        assertEquals(old.pages, pages)
    }

    @Test fun aBomAndWhitespaceAreAccepted() {
        val json = "\uFEFF  \n" + serializeNotebook(rich()).replace(",", " ,\n ").replace(":", " : ")
        val old = LegacyNotebookReader.readNotebook({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE) {}
        assertEquals(old, NotebookStorage.readNotebook({ StringReader(json) }, Long.MAX_VALUE, Long.MAX_VALUE) {})
        assertEquals(rich().title, old.title)
    }

    @Test fun textWithTooManyCharactersIsRefusedLikeBefore() {
        // Big enough to span several reads, since the limit is counted as the text is read.
        val big = Notebook(id = "n", title = "Big", pages = listOf(NotebookPage(id = "p", strokes = List(40) { s -> InkStroke("Pen", 1, 2f, List(200) { InkPoint(.1f, .2f, .3f, it.toLong()) }, id = "s$s") })))
        val json = serializeNotebook(big)
        assertTrue(json.length > 100_000)
        val failure = runCatching { NotebookStorage.readNotebookStream({ StringReader(json) }, 40, Long.MAX_VALUE, {}) {} }.exceptionOrNull()
        assertTrue("$failure", failure is IllegalArgumentException && failure.findUserMessage() != null)
        val pageFailure = runCatching { NotebookStorage.readNotebookStream({ StringReader(json) }, Long.MAX_VALUE, 30_000, {}) {} }.exceptionOrNull()
        assertTrue("$pageFailure", pageFailure is IllegalArgumentException && pageFailure.findUserMessage() != null)
        val fine = NotebookStorage.readNotebookStream({ StringReader(json) }, 40_000, json.length + 10_000L, {}) {}
        assertEquals("n", fine.id)
    }

    @Test fun brokenTextIsRefusedByBothReaders() {
        val json = serializeNotebook(rich())
        for (cut in listOf(0, 1, 10, json.length / 3, json.length / 2, json.length - 20, json.length - 1)) same(json.substring(0, cut))
        same("[]"); same("""{"id":"n"}"""); same("""{"id":"n","pages":{}}"""); same("""{"id":"n","pages":[1]}""")
        same("""{"id":"n","pages":[{"id":"p","strokes":[{"id":"s","points":[1]}]}]}""")
        same("""{"id":"n","pages":[{"id":"p","strokes":[{"id":"s","points":[{"x":"0.5","y":null,"pressure":true}]}]}]}""")
    }

    @Test fun manyDamagedNotebooksReadTheSameAsBefore() {
        val random = Random(2024)
        val pool: List<() -> Any> = listOf({ "5" }, { "abc" }, { "1.5e3" }, { " 7 " }, { true }, { JSONObject.NULL }, { 1e30 }, { -3 }, { 4294967296L }, { .5 }, { JSONObject() },
            { JSONArray() }, { "true" }, { "FALSE" }, { "NaN" }, { "" }, { 2147483648L }, { -0.0 }, { 1e-9 }, { "#FF0000" }, { JSONArray().put(1).put("x") }, { JSONObject().put("a", 1) })
        fun mutate(node: Any?, depth: Int): Any? = when (node) {
            is JSONObject -> {
                val out = JSONObject()
                for (key in node.keys().asSequence().toList()) {
                    if (key == "id" || depth == 0 && key == "pages" && random.nextInt(20) != 0) { out.put(key, mutate(node.get(key), depth + 1)); continue }
                    when (random.nextInt(14)) {
                        0 -> Unit
                        1, 2 -> out.put(key, pool[random.nextInt(pool.size)]())
                        else -> out.put(key, mutate(node.get(key), depth + 1))
                    }
                }
                out
            }
            is JSONArray -> {
                val out = JSONArray()
                for (index in 0 until node.length()) when (random.nextInt(30)) {
                    0 -> Unit
                    1 -> out.put(pool[random.nextInt(pool.size)]())
                    else -> out.put(mutate(node.get(index), depth + 1))
                }
                out
            }
            else -> node
        }
        val bases = listOf(serializeNotebook(rich()), serializeNotebook(canvas()))
        var read = 0; var refused = 0
        repeat(3000) { n ->
            val json = mutate(JSONObject(bases[n % bases.size]), 0).toString()
            same(json)
            if (legacy(json).isSuccess) read++ else refused++
        }
        assertTrue("Most damaged notes should still read ($read read, $refused refused)", read > 300 && refused > 100)
    }
}
