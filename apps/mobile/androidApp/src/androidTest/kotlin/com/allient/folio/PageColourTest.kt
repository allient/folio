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
        assertFalse(PageJson.write(NotebookPage()).contains("paperColor"))
        assertFalse(NotebookStorage.serializeNotebook(Notebook(title = "t")).contains("paperColor"))
    }

    @Test fun bothWritersSpellAColouredPageTheSame() {
        val text = NotebookStorage.serializeNotebook(note.copy(pages = listOf(dark)))
        assertTrue(text.contains("\"paperColor\":\"dark\""))
        assertTrue(text.contains(PageJson.write(dark)))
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
}
