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
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookStorageTest {
    private lateinit var directory: File
    private lateinit var isolated: Context
    private val stores = mutableListOf<NotebookStorage>()

    @Before fun setup() {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(real.cacheDir, "storage-test-${UUID.randomUUID()}").apply { mkdirs() }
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

    @After fun cleanup() {
        stores.forEach { it.close() }
        directory.deleteRecursively()
    }

    private fun storage() = NotebookStorage(isolated).also { stores.add(it) }

    /** A page far larger than one 256K-character read chunk, with text that looks like stroke JSON and non-Latin-1 characters. */
    private fun bigNotebook(infinite: Boolean = false): Notebook {
        fun points(count: Int, offset: Int) = List(count) { i ->
            val v = ((i * 37 + offset) % 100_000) / 100_000f
            InkPoint(if (infinite) v * 4 - 2 else v, if (infinite) -v * 3 else 1 - v, (i % 97) / 100f, i * 4L)
        }
        val big = NotebookPage(strokes = List(40) { s -> InkStroke("Pen", 0xFF123456.toInt() - s, 2.5f, points(3_000, s), engine = JetpackInkEngine.FORMAT) },
            texts = listOf(InkText(text = "\"points\":[{\"x\":1}] — ñandú 🖊️", layerId = "ink")))
        val small = NotebookPage(strokes = listOf(InkStroke("Highlighter", 0x5AF7D33B, 16f, points(5, 1))), template = "grid")
        return Notebook(title = "Huge ✍️", pages = if (infinite) listOf(big) else listOf(small, big, NotebookPage()), infiniteCanvas = infinite, canvasVersion = 1)
    }

    /** Writing done on a canvas zoomed far out becomes text hundreds of times the usual size; it used to come back at 512. */
    @Test fun textWrittenZoomedOutKeepsItsSize() {
        val writing = listOf(InkStroke("Pen", 0, 2f, listOf(InkPoint(0f, 0f, .5f), InkPoint(60f, 12f, .5f))))
        val size = HandwritingLayout.size(writing, "Hello", InkText(text = "Hello"), 1.6f)
        assertTrue("$size", size > 5_000f)
        val note = Notebook(title = "Far", pages = listOf(NotebookPage(texts = listOf(InkText(text = "Hello", x = -3f, y = .9f, size = size, layerId = "ink")))), infiniteCanvas = true, canvasVersion = 1)
        storage().save(listOf(note))
        assertEquals(size, storage().load().single().pages.single().texts.single().size, .01f)
    }

    @Test fun aRecordingsInkTimesSurviveSavingAndExport() {
        val stroke = InkStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .2f, .5f, 0L)))
        val recording = NoteAttachment(name = "Lecture", path = "x.m4a", mimeType = "audio/mp4", inkTimes = mapOf(stroke.id to 4_200L))
        val note = Notebook(title = "Recorded", pages = listOf(NotebookPage(strokes = listOf(stroke))), attachments = listOf(recording))
        storage().save(listOf(note))
        assertEquals(recording.inkTimes, storage().load().single { it.id == note.id }.attachments.single().inkTimes)
        assertTrue(NotebookStorage.serializeNotebook(note).contains("\"inkTimes\""))
        assertFalse("Left out when empty", NotebookStorage.serializeNotebook(note.copy(attachments = listOf(recording.copy(inkTimes = emptyMap())))).contains("inkTimes"))
    }

    @Test fun onlyAStrokeThePenJustAddedCountsAsWritten() {
        val a = InkStroke("Pen", -1, 2f, emptyList()); val b = a.copy(id = "b"); val c = a.copy(id = "c")
        assertEquals(a, appendedStroke(emptyList(), listOf(a)))
        assertEquals(b, appendedStroke(listOf(a), listOf(a, b)))
        assertNull("Erasing", appendedStroke(listOf(a, b), listOf(a)))
        assertNull("An eraser splitting a stroke", appendedStroke(listOf(a), listOf(b, c)))
        assertNull("A paste of two", appendedStroke(listOf(a), listOf(a, b, c)))
    }

    /** Issue #17: reordering and inserting pages never loses or duplicates one, also after a reload. */
    @Test fun reorderedAndInsertedPagesAreAllThereAfterReload() {
        val pages = List(5) { i -> NotebookPage(outline = "page $i", strokes = listOf(InkStroke("Pen", -1 - i, 2f, listOf(InkPoint(i / 10f, .5f, .5f, 0L))))) }
        var note = Notebook(title = "Order", pages = pages)
        val ids = pages.map { it.id }
        for (from in ids.indices) for (to in -1..ids.size) {
            val moved = note.withPageMoved(ids[from], to).pages.map { it.id }
            assertEquals("$from to $to", ids.sorted(), moved.sorted())
            assertEquals(to.coerceIn(0, ids.lastIndex), moved.indexOf(ids[from]))
            assertEquals("the others keep their order", ids - ids[from], moved - ids[from])
        }
        assertSame("an unknown page changes nothing", note, note.withPageMoved("gone", 0))
        assertSame("moving a page onto itself changes nothing", note, note.withPageMoved(ids[2], 2))

        val store = storage().apply { load(); save(listOf(note)) }
        fun saveAndReload(): Notebook { store.save(listOf(note)); return storage().load().single() }
        note = note.withPageMoved(ids[4], 0)
        assertEquals(listOf(ids[4], ids[0], ids[1], ids[2], ids[3]), saveAndReload().pages.map { it.id })
        note = note.withPageMoved(ids[4], 3).withPageMoved(ids[0], 4)
        assertEquals(listOf(ids[1], ids[2], ids[4], ids[3], ids[0]), saveAndReload().pages.map { it.id })

        val added = NotebookPage(template = "grid")
        note = note.withPageInserted(2, added)
        val reloaded = saveAndReload()
        assertEquals(listOf(ids[1], ids[2], added.id, ids[4], ids[3], ids[0]), reloaded.pages.map { it.id })
        pages.forEach { original -> assertEquals(original, reloaded.pages.single { it.id == original.id }) }
    }

    @Test fun widePageShapeIsSavedAndPortraitNotebooksWriteNone() {
        val wide = Notebook(title = "Slides", pageAspect = .5625f)
        val portrait = Notebook(title = "Notes")
        storage().apply { load(); save(listOf(wide, portrait)); close() }
        val loaded = storage().load()
        assertEquals(.5625f, loaded.single { it.id == wide.id }.pageAspect, .0001f)
        assertEquals(0f, loaded.single { it.id == portrait.id }.pageAspect)
        assertFalse(serializeNotebook(portrait).contains("pageAspect"))
        // A shape outside the supported range (a damaged or hand-edited file) reads as a normal portrait notebook.
        assertEquals(0f, deserializeNotebook(serializeNotebook(wide).replace("0.5625", "3")).pageAspect)
    }

    @Test fun largePagesLoadByStreamingExactlyLikeTheJsonReader() {
        for (infinite in listOf(false, true)) {
            val note = bigNotebook(infinite)
            val store = storage(); store.load(); store.save(listOf(note)); store.close()
            val loaded = storage().load().single()
            // deserializeNotebook reads the same JSON with org.json objects, the path the streamed reader replaces.
            assertEquals(deserializeNotebook(serializeNotebook(note)), loaded)
            assertEquals(120_000, loaded.pages.sumOf { page -> page.strokes.sumOf { it.points.size } } - (if (infinite) 0 else 5))
        }
    }

    @Test fun editsAfterReopeningAreSavedAndUnchangedPagesKeepTheirContent() {
        val note = bigNotebook()
        storage().apply { load(); save(listOf(note)); close() }
        val reopened = storage()
        val loaded = reopened.load().single()
        val edited = loaded.copy(pages = loaded.pages.mapIndexed { index, page ->
            if (index == 0) page.copy(strokes = page.strokes + InkStroke("Pen", 0xFF000000.toInt(), 3f, listOf(InkPoint(.5f, .5f, 1f), InkPoint(.6f, .6f, 1f)))) else page
        })
        reopened.save(listOf(edited)); reopened.close()
        assertEquals(edited, storage().load().single())
    }

    private fun rawPages(update: (SQLiteDatabase) -> Unit) {
        val db = SQLiteDatabase.openDatabase(isolated.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE)
        try { update(db) } finally { db.close() }
    }

    @Test fun textAfterAPageIsIgnoredLikeBefore() {
        val note = Notebook(title = "Tail", pages = listOf(NotebookPage(strokes = listOf(InkStroke("Pen", 0xFF000000.toInt(), 2f, listOf(InkPoint(.1f, .2f, .5f), InkPoint(.3f, .4f, .6f)))))))
        storage().apply { load(); save(listOf(note)); close() }
        rawPages { it.execSQL("UPDATE pages SET payload = payload || '  trailing'") }
        val store = storage()
        assertEquals(listOf(note), store.load())
        assertNull(store.loadError)
    }

    @Test fun pointsThatAreNotObjectsAreSkippedInsteadOfBlockingTheLibrary() {
        val note = Notebook(title = "Bad point", pages = listOf(NotebookPage(strokes = listOf(InkStroke("Pen", 0xFF000000.toInt(), 2f, listOf(InkPoint(.1f, .2f, .5f), InkPoint(.3f, .4f, .6f)))))))
        storage().apply { load(); save(listOf(note)); close() }
        rawPages { it.execSQL("UPDATE pages SET payload = replace(payload, '\"points\":[', '\"points\":[7,')") }
        val loaded = storage().load().single()
        assertEquals(note.pages.single().strokes.single().points, loaded.pages.single().strokes.single().points)
    }

    @Test fun generatedIdsAreSavedOnTheFirstSaveAndStayTheSame() {
        val note = Notebook(title = "Ids", pages = listOf(NotebookPage(strokes = listOf(InkStroke("Pen", 0xFF000000.toInt(), 2f, listOf(InkPoint(.1f, .2f, .5f), InkPoint(.3f, .4f, .6f)))))))
        storage().apply { load(); save(listOf(note)); close() }
        rawPages { it.execSQL("UPDATE pages SET payload = replace(payload, '\"id\":\"${note.pages.single().strokes.single().id}\"', '\"id\":\"\"')") }
        val first = storage().let { store -> store.load().also { store.save(it) } }
        val strokeId = first.single().pages.single().strokes.single().id
        assertNotEquals(note.pages.single().strokes.single().id, strokeId)
        assertEquals(strokeId, storage().load().single().pages.single().strokes.single().id)
    }

    @Test fun canvasModeCannotChangeAfterCreationAndRejectedSaveKeepsOriginal() {
        val note = Notebook(title = "Paged")
        val store = storage(); store.load(); store.save(listOf(note))
        try { store.save(listOf(note.copy(infiniteCanvas = true))); fail("Mode conversion must be rejected") }
        catch (_: IllegalArgumentException) { }
        assertEquals(listOf(note), store.load())
    }

    @Test fun folderAppearanceSurvivesDatabaseReopenAndAffectsBackupSignature() {
        val settings = com.allient.folio.home.LibrarySettings(folders = listOf(
            com.allient.folio.home.NoteFolder("creative", "Creative projects", "lavender", "papers")))
        val store = storage()
        store.load()
        store.save(emptyList(), settings)
        store.close()
        assertEquals(settings, storage().loadLibrary())
        val original = ImportedLibrary(emptyList(), settings)
        val recolored = original.copy(settings = settings.copy(folders = settings.folders.map { it.copy(color = "blue") }))
        assertNotEquals(LocalBackupWorker.signature(original), LocalBackupWorker.signature(recolored))
    }

    @Test fun legacyMigrationPreservesSourceAndRunsOnlyOnce() {
        val legacy = File(isolated.filesDir, "knotes-notebooks.json")
        val source = """{"notes":[{"id":"legacy","title":"Old note","updatedAt":42,"pages":[{"id":"page-old","strokes":[{"brush":"Pen","color":-16777216,"width":3,"points":[{"x":0.2,"y":0.3,"pressure":0.5}]}]}]}]}"""
        legacy.writeText(source)
        val first = storage()
        val note = first.load().single()
        assertNull(first.loadError)
        assertEquals("legacy", note.id)
        assertEquals("ink", note.pages.single().strokes.single().layerId)
        assertEquals("Layer 1", note.pages.single().layers.single().name)
        assertEquals(source, legacy.readText())
        first.save(listOf(note.copy(title = "Updated in SQLite")))
        first.close()
        assertEquals("Updated in SQLite", storage().load().single().title)
        assertEquals(source, legacy.readText())
    }

    @Test fun extendedModelRoundTripsThroughJsonAndDatabase() {
        val layer = InkLayer(id = "details", name = "Details", visible = false, locked = true)
        val page = NotebookPage(
            id = "page", template = "dots", outline = "Chapter one", layers = listOf(layer),
            strokes = listOf(InkStroke("Rectangle", 0xFF123456.toInt(), 5f,
                listOf(InkPoint(.2f, .3f, .6f)), id = "stroke", layerId = layer.id, tags = listOf("diagram"), filled = true)),
            texts = listOf(InkText(id = "text", text = "Label", layerId = layer.id)),
            images = listOf(InkImage(id = "image", path = "/local/image.png", layerId = layer.id)),
        )
        val note = Notebook(id = "note", title = "Extended", updatedAt = 123, pages = listOf(page),
            tags = listOf("work"), attachments = listOf(NoteAttachment("attachment", "Recording", "/local/audio.m4a", "audio/mp4")))
        assertEquals(note, deserializeNotebook(serializeNotebook(note)))
        val store = storage()
        assertTrue(store.load().isEmpty())
        store.save(listOf(note))
        assertEquals(listOf(note), store.load())
        store.close()
        assertEquals(listOf(note), storage().load())
    }

    /** A real font file in the isolated media folder, where Office imports put a document's faces. */
    private fun fontFile(): File {
        val media = File(isolated.filesDir, "media").apply { mkdirs() }
        return File(media, "font-${UUID.randomUUID()}.ttf").apply {
            InstrumentationRegistry.getInstrumentation().targetContext.assets.open("fonts/NotoSansDevanagari-Regular.ttf").use { input -> outputStream().use { input.copyTo(it) } }
        }
    }
    private fun firstTextJson(note: Notebook) = org.json.JSONObject(serializeNotebook(note)).getJSONArray("pages").getJSONObject(0).getJSONArray("texts").getJSONObject(0)

    @Test fun textFontFilesRoundTripThroughJsonAndDatabase() {
        val primary = fontFile(); val fallback = fontFile()
        val note = Notebook(id = "fonts", title = "Fonts", updatedAt = 1, pages = listOf(NotebookPage(id = "page",
            texts = listOf(InkText(id = "text", text = "Hello नमस्ते", font = "Serif", fontFiles = listOf(primary.absolutePath, fallback.absolutePath))))))
        val fonts = firstTextJson(note).getJSONArray("fonts")
        assertEquals(listOf(primary.absolutePath, fallback.absolutePath), List(fonts.length()) { fonts.getJSONObject(it).getString("path") })
        assertEquals("Serif", firstTextJson(note).getString("font"))
        assertEquals(note, deserializeNotebook(serializeNotebook(note)))
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        assertEquals(listOf(note), storage().load())
    }

    @Test fun missingOrOutsideFontFilesAreDroppedAndTheBuiltInFontStays() {
        val kept = fontFile()
        val missing = File(kept.parentFile, "font-missing.ttf")
        val outside = File(directory, "outside.ttf").apply { writeBytes(kept.readBytes()) }
        val note = Notebook(title = "Fonts", pages = listOf(NotebookPage(texts = listOf(
            InkText(text = "Kept", font = "Mono", fontFiles = listOf(missing.absolutePath, outside.absolutePath, kept.absolutePath)),
            InkText(text = "Gone", font = "Serif", fontFiles = listOf(missing.absolutePath))))))
        val texts = deserializeNotebook(serializeNotebook(note)).pages.single().texts
        assertEquals(listOf(kept.absolutePath), texts[0].fontFiles)
        assertEquals("Mono", texts[0].font)
        assertEquals(emptyList<String>(), texts[1].fontFiles)
        assertEquals("Serif", texts[1].font)
    }

    @Test fun textsWithoutFontFilesAreWrittenAndReadAsBefore() {
        val note = Notebook(id = "plain", title = "Plain", updatedAt = 1, pages = listOf(NotebookPage(id = "page",
            texts = listOf(InkText(id = "text", text = "Plain", font = "Serif")))))
        assertFalse(firstTextJson(note).has("fonts"))
        val read = deserializeNotebook(serializeNotebook(note))
        assertEquals(note, read)
        assertEquals(emptyList<String>(), read.pages.single().texts.single().fontFiles)
    }

    @Test fun shapeFillAndBorderColorsRoundTripIndependently() {
        val shape = InkStroke("Fineliner", 0xFF123456.toInt(), 8f,
            listOf(InkPoint(.2f,.2f,1f), InkPoint(.6f,.2f,1f), InkPoint(.6f,.6f,1f), InkPoint(.2f,.2f,1f)),
            engine = "shape-v1", filled = true, fillColor = 0xFFFFCC22.toInt(), lineStyle = "dashed")
        val note = Notebook(title = "Separate styles", pages = listOf(NotebookPage(strokes = listOf(shape))))
        val store = storage(); store.load(); store.save(listOf(note))
        val saved = store.load().single().pages.single().strokes.single()
        assertEquals(shape, saved)
        assertEquals(0xFF123456.toInt(), saved.color)
        assertEquals(0xFFFFCC22.toInt(), saved.fillColor)
    }

    @Test fun savesUpdateDeleteAndReorderPagesAndKeepIndependentCopies() {
        val first = NotebookPage(id = "first", outline = "First")
        val second = NotebookPage(id = "second", outline = "Second")
        val original = Notebook(id = "original", title = "Original", updatedAt = 1, pages = listOf(first, second))
        val store = storage()
        store.load()
        store.save(listOf(original))
        val reordered = original.copy(pages = listOf(second.copy(outline = "Edited"), first))
        store.save(listOf(reordered))
        assertEquals(listOf("second", "first"), store.load().single().pages.map { it.id })
        assertEquals("Edited", store.load().single().pages.first().outline)
        val copy = reordered.copy(id = "copy", title = "Copy", updatedAt = 2,
            pages = reordered.pages.map { it.copy(id = "copy-${it.id}") })
        store.save(listOf(reordered.copy(pages = listOf(first)), copy))
        val saved = store.load().associateBy { it.id }
        assertEquals(listOf(first), saved.getValue("original").pages)
        assertEquals(2, saved.getValue("copy").pages.size)
        store.save(listOf(copy))
        assertEquals(listOf(copy), storage().load())
        store.save(emptyList())
        assertTrue(storage().load().isEmpty())
    }

    @Test fun corruptLegacySourceBlocksSaveWithoutOverwritingOriginal() {
        val legacy = File(isolated.filesDir, "knotes-notebooks.json")
        val corrupt = "{broken-notebook-data"
        legacy.writeText(corrupt)
        val store = storage()
        assertTrue(store.load().isEmpty())
        assertNotNull(store.loadError)
        try {
            store.save(listOf(Notebook(title = "Must not replace damaged data")))
            fail("Saving after a corrupt load must be blocked")
        } catch (_: IllegalStateException) {
            assertEquals(corrupt, legacy.readText())
        }
        // Repairing the migration source allows retry, without clearing the database.
        legacy.writeText("""{"notes":[]}""")
        assertTrue(store.load().isEmpty())
        assertNull(store.loadError)
        store.save(listOf(Notebook(title = "Recovered")))
        assertEquals("Recovered", store.load().single().title)
    }

    @Test fun interruptedLegacyAtomicWriteRecoversBackup() {
        val legacy = File(isolated.filesDir, "knotes-notebooks.json")
        val valid = """{"notes":[{"id":"recovered","title":"Recovered backup","pages":[]}]}"""
        File(legacy.path + ".bak").writeText(valid)
        legacy.writeText("interrupted write")
        assertEquals("Recovered backup", storage().load().single().title)
        assertEquals(valid, legacy.readText())
    }

    @Test fun invalidNumbersAreFiniteAndUnknownLayersRemainVisibleInModel() {
        val json = """{"title":"Malformed numbers","pages":[{"strokes":[{"width":-3,"layerId":"orphan","points":[{"x":5,"y":-2,"pressure":100}]}]}]}"""
        val page = deserializeNotebook(json).pages.single()
        val stroke = page.strokes.single()
        assertEquals(.01f, stroke.width, 0f)
        assertEquals(InkPoint(1f, 0f, 1f), stroke.points.single())
        assertTrue(page.layers.any { it.id == "orphan" && it.visible })
    }
}
