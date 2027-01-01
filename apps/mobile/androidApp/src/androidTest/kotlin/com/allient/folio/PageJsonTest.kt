package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** [NotebookJson] writes straight to text; it must write exactly what the org.json writer it replaced did ([LegacyNotebookJson]). */
@RunWith(AndroidJUnit4::class)
class PageJsonTest {
    private lateinit var directory: File
    private lateinit var isolated: Context
    private val stores = mutableListOf<NotebookStorage>()

    @Before fun setup() {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(real.cacheDir, "pagejson-test-${UUID.randomUUID()}").apply { mkdirs() }
        isolated = object : ContextWrapper(real) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(directory, "files").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(directory, "db/$name").apply { parentFile!!.mkdirs() }
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
        }
    }

    @After fun cleanup() { stores.forEach { it.close() }; directory.deleteRecursively() }

    private fun storage() = NotebookStorage(isolated).also { stores.add(it) }

    private fun oldPayload(page: NotebookPage) = LegacyNotebookJson.page(page)

    /** Every kind of element, every field set to something that exercises number and string writing. */
    private fun richPage() = NotebookPage(
        template = "lined",
        outline = "Chapter 1/2 — \"intro\"",
        layers = listOf(InkLayer("ink", "Layer 1"), InkLayer("two", "Second \\ layer", visible = false, locked = true)),
        strokes = listOf(
            InkStroke("Pen", 0xFF123456.toInt(), 2.5f, listOf(InkPoint(.1f, .2f, .5f, 0), InkPoint(.123456789f, 1f, 0f, 9_000_000_000L), InkPoint(-2.5f, 12345.678f, .3333333f, 7)),
                id = "s1", layerId = "ink", tags = listOf("a", "b/c", "quote\"d"), filled = true, engine = JetpackInkEngine.FORMAT, lineStyle = "dashed",
                fillColor = 0x5AF7D33B, texture = .65f, grain = 1f, angle = -.1f, variant = "v/2"),
            InkStroke("Marker", 0x00000000, 16f, listOf(InkPoint(0f, 0f, 1f)), id = "s2", fillColor = null, texture = 1e-7f, grain = 3.4e10f, angle = 0f),
            InkStroke("Pencil", -1, Float.MIN_VALUE, emptyList(), id = "s3"),
        ),
        texts = listOf(
            InkText(id = "t1", text = "Tab\there\nnew line \u0001 control </script> / \\ \" ñandú 🖊️ — 日本語", x = .1f, y = 1f, size = 22f, color = 0xFF252525.toInt(), alignment = "Center",
                lineSpacing = 1.15f, kind = "note", target = "x/y", boxWidth = .5f, rotation = 12.5f, flipX = true, z = 3.25f, fontFiles = listOf("media/hand-fonts/a.ttf", "b\"c.otf")),
            InkText(id = "t2", text = "", fontFiles = emptyList()),
            InkText(id = "t4", text = "a bold word", styles = "11;2-6:1"),
            InkText(id = "t3", text = "Course site", kind = "link-web", target = "https://example.com", color = 0xFF1F4E8C.toInt(), fill = 0xFFFDDC8C.toInt()),
        ),
        images = listOf(InkImage(id = "i1", path = "media/images/p/q.jpg", x = .25f, y = .3333f, width = .6f, height = .4f, rotation = -45f, flipY = true, z = 2f), InkImage(id = "i2", path = "a.jpg", video = "media/v.mp4"), InkImage(id = "i3", path = "b.jpg", link = "https://www.youtube.com/watch?v=aBcDeFgH-_1")),
        blocks = listOf(
            InkBlock(id = "b1", kind = InkBlock.Table, rows = listOf(.25f, .75f), columns = listOf(.5f, .5f), merges = listOf(listOf(0, 0, 1, 1), listOf(1, 0, 1, 1)), textColor = 0xFF112233.toInt(), fill = 0x11223344),
            InkBlock(id = "b2", kind = InkBlock.Sticky, text = "sticky \"note\"", textColor = 0),
            InkBlock(id = "b4", kind = InkBlock.Sticky, folded = "0.1 0.2 0.5 0.3 folded-a"),
            InkBlock(id = "b5", kind = InkBlock.Sticky, text = "a bold word", styles = "11;2-6:3"),
            InkBlock(id = "b3", kind = InkBlock.Cover, headerRow = false, headerColumn = false, review = "d=20123;i=3;e=2500;r=2;l=0"),
        ),
    )

    @Test fun aPageIsWrittenExactlyAsTheJsonObjectWriterDid() {
        val page = richPage()
        assertEquals(oldPayload(page), NotebookJson.page(page))
    }

    @Test fun anEmptyPageAndTheDefaultPageAreWrittenTheSameToo() {
        for (page in listOf(NotebookPage(), NotebookPage(strokes = emptyList(), layers = emptyList()))) assertEquals(oldPayload(page), NotebookJson.page(page))
    }


    private fun richNotebook() = Notebook(
        id = "n1", title = "Title \"q\" / \\", updatedAt = 1_700_000_000_123, pages = listOf(richPage(), NotebookPage()), tags = listOf("a", "b/c"),
        attachments = listOf(NoteAttachment("a1", "rec", "media/a.m4a", "audio/mp4", inkTimes = mapOf("s1" to 1200L, "s/2" to 0L)), NoteAttachment("a2", "x", "p", "m", transcript = "said \"so\"\nthen")),
        folderId = "f1", favorite = true, openedAt = 55, lastViewedPageId = "p9", createdAt = 7, deletedAt = 9, pageAspect = .5625f, cover = "art:waves", coverImage = "/media/cover.jpg",
        calendar = 2027, events = listOf(CalendarEvent("e1", 20_819, "Bill \"q\"", 600, 60, CalendarEvent.MONTH, 1_798_000_000_000), CalendarEvent("e2", 20_820, "Day off"), CalendarEvent("e3", 20_821, "Buy ink", todo = true, doneOn = 20_825), CalendarEvent("e4", 20_822, "Class", 540, length = 90)),
        pins = listOf(CanvasPin("c1", "Pin", .1f, -0f, 1.5f), CanvasPin("c2", "P\u0002", 3f, 123456.79f, .1f)),
    )

    @Test fun aWholeNotebookItsMetadataAndAFolderAreWrittenExactlyAsBefore() {
        val note = richNotebook()
        assertEquals(LegacyNotebookJson.notebook(note), NotebookJson.notebook(note))
        assertEquals(LegacyNotebookJson.metadata(note), NotebookJson.metadata(note))
        val pieces = StringBuilder(); NotebookJson.notebook(note, { pieces.append(it) })
        assertEquals(LegacyNotebookJson.notebook(note), pieces.toString())
        val plain = Notebook(title = "Plain")
        assertEquals(LegacyNotebookJson.notebook(plain), NotebookJson.notebook(plain))
        assertEquals(LegacyNotebookJson.metadata(plain), NotebookJson.metadata(plain))
        for (folder in listOf(com.allient.folio.home.NoteFolder("f", "Name \"x\""), com.allient.folio.home.NoteFolder("g", "G", "rose", "mosaic", 55, "f")))
            assertEquals(LegacyNotebookJson.folder(folder), NotebookJson.folder(folder))
    }

    @Test fun manyRandomNumbersAreSpelledExactlyAsBefore() {
        val random = java.util.Random(11)
        val specials = listOf(0f, -0f, 1f, -1f, .5f, 1e-7f, 1e7f, 1.0E10f, 3.4e38f, Float.MIN_VALUE, 123456.79f, 16777216f, .000005f, .000015f, .000025f, -.000005f, 99999.999995f)
        val values = specials + List(3000) { (random.nextGaussian() * Math.pow(10.0, random.nextInt(14) - 7.0)).toFloat() }
        val points = values.chunked(4).map { InkPoint(it[0], it.getOrElse(1) { 0f }, it.getOrElse(2) { 0f }, 3) }
        val page = NotebookPage(strokes = listOf(InkStroke("Pen", 1, 2f, points, id = "s")), texts = values.take(50).map { InkText(id = "t", text = "", x = it, size = Math.abs(it) + 1f, z = it) })
        assertEquals(oldPayload(page), NotebookJson.page(page))
        val pins = values.chunked(3).take(300).map { CanvasPin("p", "n", it[0], it.getOrElse(1) { 0f }, it.getOrElse(2) { 1f }) }
        val note = Notebook(id = "i", title = "t", updatedAt = 1, pins = pins, pages = emptyList())
        assertEquals(LegacyNotebookJson.notebook(note), NotebookJson.notebook(note))
    }

    @Test fun theTextIsValidJsonThatLoadsBackToTheSamePage() {
        val note = Notebook(title = "Rich", pages = listOf(richPage()))
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        assertEquals(deserializeNotebook(serializeNotebook(note)), storage().load().single())
    }

    @Test fun nonFiniteNumbersStillFailTheSaveInsteadOfWritingBrokenJson() {
        val bad = NotebookPage(strokes = listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(0f, 0f, 1f)), texture = Float.NaN)))
        val failure = runCatching { NotebookJson.page(bad) }.exceptionOrNull()
        assertTrue("A NaN must be refused like before, got $failure", failure != null)
    }

    @Test fun aPageWithMillionsOfPointsSavesWithoutRunningOutOfMemory() {
        // 1.2 million points on ONE page: the old writer built a JSONObject per point and ran the app out of its 512 MB.
        val random = java.util.Random(7)
        val strokes = List(300) { s -> InkStroke("Pen", 0xFF123456.toInt() - s, 2f, List(4_000) { i -> InkPoint((i % 1000) / 1000f, random.nextFloat(), random.nextFloat(), i * 4L) }, engine = JetpackInkEngine.FORMAT) }
        val note = Notebook(title = "Heavy", pages = listOf(NotebookPage(strokes = strokes)))
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        val loaded = storage().load().single()
        assertEquals(1_200_000, loaded.pages.single().strokes.sumOf { it.points.size })
    }
}
