package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A page's own colour: stored only when set, kept everywhere a page goes, and drawn by the one renderer. */
@RunWith(AndroidJUnit4::class)
class PageColourTest {
    private lateinit var directory: File
    private lateinit var isolated: Context
    private val stores = mutableListOf<NotebookStorage>()

    @Before fun setup() {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        directory = File(real.cacheDir, "colour-test-${UUID.randomUUID()}").apply { mkdirs() }
        isolated = object : ContextWrapper(real) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(directory, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(directory, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(directory, "db/$name").apply { parentFile!!.mkdirs() }
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
        }
    }

    @After fun cleanup() { stores.forEach { it.close() }; directory.deleteRecursively() }

    private fun storage() = NotebookStorage(isolated).also { stores.add(it) }

    private val dark = NotebookPage(id = "dark", template = "lined", paperColor = "dark")
    private val note = Notebook(id = "n", title = "Colours", updatedAt = 1, pages = listOf(NotebookPage(id = "plain"), dark))

    @Test fun aWhitePageIsWrittenWithoutTheField() {
        assertFalse(NotebookJson.page(NotebookPage()).contains("paperColor"))
        assertFalse(NotebookStorage.serializeNotebook(Notebook(title = "t")).contains("paperColor"))
    }

    @Test fun bothWritersSpellAColouredPageTheSame() {
        val text = NotebookStorage.serializeNotebook(note.copy(pages = listOf(dark)))
        assertTrue(text.contains("\"paperColor\":\"dark\""))
        assertTrue(text.contains(NotebookJson.page(dark)))
    }

    @Test fun theColourSurvivesStorageAndBackups() {
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        assertEquals(listOf("", "dark"), storage().load().single().pages.map { it.paperColor })
        val files = NotebookFiles(isolated)
        assertEquals(listOf("", "dark"), files.importBackup(Uri.fromFile(files.exportBackup(note))).pages.map { it.paperColor })
        val library = files.importLibraryBackup(Uri.fromFile(files.exportLibraryBackup(listOf(note), LibrarySettings())))
        assertEquals(listOf("", "dark"), library.notebooks.single().pages.map { it.paperColor })
    }

    @Test fun changingOnlyTheColourIsSaved() {
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        val editing = storage()
        val stored = checkNotNull(editing.read())
        editing.adopt(stored)
        val loaded = stored.notebooks
        val library = stored.library
        editing.saveChanges(loaded.map { it.copy(pages = it.pages.map { page -> page.copy(paperColor = "beige") }) }, library, emptySet()) { it }
        assertEquals(listOf("beige", "beige"), storage().load().single().pages.map { it.paperColor })
    }

    @Test fun aNewNeighbourPageHasTheSameColour() {
        assertEquals("dark", dark.blankLike().paperColor)
        assertEquals("lined", dark.blankLike().template)
    }

    private fun render(page: NotebookPage) = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888).also { NotebookRenderer.drawPage(Canvas(it), page, 600, 960) }

    @Test fun darkPaperIsDrawnWithRulingThatShows() {
        for (template in listOf("blank", "lined", "grid", "dots")) {
            val bitmap = render(NotebookPage(template = template, paperColor = "dark"))
            assertEquals(template, PagePaper.argb("dark"), bitmap.getPixel(2, 2))
            val lightest = (0 until bitmap.height).maxOf { y -> (0 until bitmap.width step 5).maxOf { x -> Color.red(bitmap.getPixel(x, y)) } }
            val darkest = (0 until bitmap.height).minOf { y -> (0 until bitmap.width step 5).minOf { x -> Color.red(bitmap.getPixel(x, y)) } }
            if (template != "blank") assertTrue("$template: lightest $lightest", lightest >= Color.red(PagePaper.argb("dark")) + 30)
            assertTrue("$template has no white or darker patches: $darkest..$lightest", darkest >= Color.red(PagePaper.argb("dark")) - 4 && lightest < 200)
        }
        assertEquals(PagePaper.argb("beige"), render(NotebookPage(paperColor = "beige")).getPixel(2, 2))
    }

    @Test fun pngExportKeepsTheColour() {
        val file = NotebookFiles(isolated).exportPng(note, dark.copy(template = "blank"))
        assertEquals(PagePaper.argb("dark"), BitmapFactory.decodeFile(file.path).getPixel(10, 10))
    }

    // Custom colours: the same optional field holding a "#RRGGBB".
    private val teal = NotebookPage(id = "teal", template = "lined", paperColor = "#2F7A68")
    private val pink = NotebookPage(id = "pink", template = "grid", paperColor = "#FBE6EA")
    private val custom = note.copy(pages = listOf(NotebookPage(id = "plain"), teal, pink))

    @Test fun bothWritersSpellACustomColourTheSame() {
        val text = NotebookStorage.serializeNotebook(custom.copy(pages = listOf(teal)))
        assertTrue(text.contains("\"paperColor\":\"#2F7A68\""))
        assertTrue(text.contains(NotebookJson.page(teal)))
    }

    @Test fun aMalformedColourIsNeverWritten() {
        for (bad in listOf("#2F7", "red", "#GGGGGG", "dark2")) {
            val page = NotebookPage(paperColor = bad)
            assertFalse(bad, NotebookJson.page(page).contains("paperColor"))
            assertFalse(bad, NotebookStorage.serializeNotebook(note.copy(pages = listOf(page))).contains("paperColor"))
        }
        // Written in lower case, read back as the one spelling.
        assertEquals("#2F7A68", PagePaper.stored("#2f7a68"))
    }

    @Test fun aCustomColourSurvivesStorageAndBackups() {
        val store = storage(); store.load(); store.save(listOf(custom)); store.close()
        assertEquals(listOf("", "#2F7A68", "#FBE6EA"), storage().load().single().pages.map { it.paperColor })
        val files = NotebookFiles(isolated)
        assertEquals(listOf("", "#2F7A68", "#FBE6EA"), files.importBackup(Uri.fromFile(files.exportBackup(custom))).pages.map { it.paperColor })
        val library = files.importLibraryBackup(Uri.fromFile(files.exportLibraryBackup(listOf(custom), LibrarySettings())))
        assertEquals(listOf("", "#2F7A68", "#FBE6EA"), library.notebooks.single().pages.map { it.paperColor })
    }

    @Test fun changingOnlyTheColourToACustomOneIsSaved() {
        val store = storage(); store.load(); store.save(listOf(note)); store.close()
        val editing = storage()
        val stored = checkNotNull(editing.read())
        editing.adopt(stored)
        editing.saveChanges(stored.notebooks.map { it.copy(pages = it.pages.map { page -> page.copy(paperColor = "#C0FFEE") }) }, stored.library, emptySet()) { it }
        assertEquals(listOf("#C0FFEE", "#C0FFEE"), storage().load().single().pages.map { it.paperColor })
    }

    @Test fun neighbourPagesKeepACustomColour() {
        assertEquals("#2F7A68", teal.blankLike().paperColor)
    }

    @Test fun aCustomColourIsDrawnWithRulingThatShowsOnLightAndDarkPaper() {
        for (page in listOf(teal, pink)) for (template in listOf("lined", "grid", "dots", "cornell")) {
            val bitmap = render(page.copy(template = template))
            val paper = PagePaper.argb(page.paperColor)
            assertEquals("${page.paperColor} $template", paper, bitmap.getPixel(2, 2))
            val contrast = (0 until bitmap.height step 3).maxOf { y -> (0 until bitmap.width step 5).maxOf { x -> PagePaper.contrast(bitmap.getPixel(x, y), paper) } }
            assertTrue("${page.paperColor} $template: ruling contrast $contrast", contrast >= 1.2f)
        }
    }

    @Test fun pngExportKeepsACustomColour() {
        val file = NotebookFiles(isolated).exportPng(custom, teal.copy(template = "blank"))
        assertEquals(PagePaper.argb("#2F7A68"), BitmapFactory.decodeFile(file.path).getPixel(10, 10))
    }

    @Test fun theLastChoicesAndRecentColoursAreRemembered() {
        val real = PaperColourStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = real.read()
        try {
            assertEquals(before, real.read())
            real.write(NewNoteMemory("#2F7A68", "B5", true, listOf("#2F7A68")))
            assertEquals(NewNoteMemory("#2F7A68", "B5", true, listOf("#2F7A68")), PaperColourStore(InstrumentationRegistry.getInstrumentation().targetContext).read())
            assertEquals(listOf("#C0FFEE", "#2F7A68"), real.pushRecent("#c0ffee").recents)
            assertEquals("B5", real.read().sizeId)
        } finally { real.write(before) }
    }

    @Test fun everyPlaceSeesTheSameRecentColoursAndNoChangeIsLost() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val home = PaperColourStore(context); val editor = PaperColourStore(context)
        val before = home.read()
        try {
            home.write(NewNoteMemory())
            editor.pushRecent("#111AAA")
            // The home screen changes its own fields from what is there now, not from what it read earlier.
            home.update { it.copy(colour = "#222BBB", sizeId = "A5") }
            assertEquals(listOf("#111AAA"), home.read().recents)
            assertEquals(NewNoteMemory("#222BBB", "A5", false, listOf("#111AAA"), picked = false), editor.read())
            editor.pushRecent("#333CCC")
            assertEquals(listOf("#333CCC", "#111AAA"), PaperColourStore(context).read().recents)
            assertEquals("A5", PaperColourStore(context).read().sizeId)
        } finally { home.write(before) }
    }

    @Test fun namesAreSharedByEveryPlaceAndDeletingNeverTouchesANote() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val home = PaperColourStore(context); val editor = PaperColourStore(context)
        val before = home.read()
        try {
            home.write(NewNoteMemory())
            editor.update { it.withRecent("#C22323").withRecent("#0A7B83") }
            home.update { it.rename("#C22323", "Brick") }
            assertEquals("Brick", editor.read().nameOf("#C22323"))
            assertEquals(listOf("#C22323", "#0A7B83"), editor.read().saved)
            // Survives a restart of the preferences read.
            assertEquals("Brick", NewNoteMemory.decode(NewNoteMemory.encode(home.read())).nameOf("#C22323"))
            val page = NotebookPage(id = "p", paperColor = "#C22323")
            editor.update { it.delete("#C22323") }
            assertEquals(listOf("#0A7B83"), home.read().saved); assertEquals("#C22323", page.paperColor)
            assertEquals("#C22323", home.read().nameOf("#C22323"))
        } finally { home.write(before) }
    }
}
