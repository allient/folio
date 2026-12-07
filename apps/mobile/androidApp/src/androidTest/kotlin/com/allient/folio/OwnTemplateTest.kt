package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Your own page template: a picture on a locked layer. Files are isolated from real notes. */
@RunWith(AndroidJUnit4::class)
class OwnTemplateTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles

    @Before
    fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(target.cacheDir, "template-tests-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        files = NotebookFiles(context)
    }

    @After
    fun tearDown() { sandbox.deleteRecursively() }

    @Test
    fun aChosenPdfPageBecomesThePicture() {
        val picture = files.importTemplate(Uri.fromFile(pdf(Color.RED, Color.BLUE)), pdfPage = 1)
        val bitmap = BitmapFactory.decodeFile(picture.path)
        assertEquals(Color.BLUE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
        assertEquals(2, files.pdfPageCount(Uri.fromFile(pdf(Color.RED, Color.BLUE))))
    }

    @Test
    fun aFileThatIsNeitherPictureNorPdfIsRefusedAndLeavesNothing() {
        val text = File(sandbox, "notes.png").apply { writeText("not a picture") }
        assertTrue(runCatching { files.importTemplate(Uri.fromFile(text)) }.isFailure)
        val broken = File(sandbox, "broken.pdf").apply { writeText("%PDF-1.4 broken") }
        assertTrue(runCatching { files.importTemplate(Uri.fromFile(broken)) }.isFailure)
        assertTrue(File(context.filesDir, "media").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun theTemplateSitsOnALockedLayerUnderTheInk() {
        val own = InkImage(id = "own", path = "/own.png")
        val stroke = InkStroke("Pen", Color.BLACK, 2f, listOf(InkPoint(.1f, .1f, 1f)))
        val page = NotebookPage(template = "grid", strokes = listOf(stroke), images = listOf(own))
        val templated = page.withTemplatePicture(InkImage(path = "/a.png"))
        val layer = templated.layers.first()
        assertTrue(layer.locked)
        assertEquals("Page", layer.name)
        assertEquals(listOf("ink"), templated.layers.drop(1).map { it.id })
        assertEquals(listOf(stroke), templated.strokes)
        // Choosing another replaces it, never stacks a second one.
        val again = templated.withTemplatePicture(InkImage(path = "/b.png"))
        assertEquals(listOf("/b.png", "/own.png"), again.images.map { it.path }.sorted().let { it })
        assertEquals(2, again.layers.size)
        assertEquals(page.copy(), again.withoutTemplatePicture())
    }

    @Test
    fun aNewPageCopiesTheTemplateButNotWhatWasWritten() {
        val source = NotebookPage(template = "grid", strokes = listOf(InkStroke("Pen", Color.BLACK, 2f, listOf(InkPoint(.1f, .1f, 1f)))),
            images = listOf(InkImage(path = "/own.png"))).withTemplatePicture(InkImage(path = "/a.png"))
        val next = source.blankLike()
        assertNotEquals(source.id, next.id)
        assertEquals("grid", next.template)
        assertTrue(next.strokes.isEmpty())
        assertEquals(listOf("/a.png"), next.images.map { it.path })
        assertTrue(next.layers.first().locked)
        assertNotEquals(source.templatePictures().single().id, next.images.single().id)
        assertEquals("ink", next.layers.last().id)
    }

    /** An imported document's locked "Page" layer is that page's content, not a template to repeat. */
    @Test
    fun anOfficeImportPageIsNotRepeated() {
        val office = NotebookPage(layers = listOf(InkLayer("office-page", "Page", locked = true), InkLayer("ink", "Layer 1")),
            images = listOf(InkImage(path = "/slide.png", layerId = "office-page")))
        assertTrue(office.blankLike().images.isEmpty())
        assertEquals(1, office.blankLike().layers.size)
    }

    @Test
    fun templatedPagesSurviveBackupAndRestore() {
        val picture = files.importTemplate(Uri.fromFile(pdf(Color.RED)))
        val first = NotebookPage().withTemplatePicture(picture)
        val note = Notebook(title = "Template", pages = listOf(first, first.blankLike()))
        val restored = files.importBackup(Uri.fromFile(files.exportBackup(note)))
        assertEquals(2, restored.pages.size)
        restored.pages.forEach { page ->
            assertTrue(page.layers.first().locked)
            assertTrue(File(page.templatePictures().single().path).isFile)
            assertTrue(page.blankLike().images.isNotEmpty())
        }
    }

    @Test
    fun replacingOrRemovingATemplateKeepsOtherPicturesOnItsLayer() {
        val page = NotebookPage().withTemplatePicture(InkImage(path = "/a.png"))
        val layer = page.layers.first().id
        // The user unlocked the layer and added a picture of their own to it.
        val used = page.copy(images = page.images + InkImage(path = "/mine.png", layerId = layer))
        assertEquals(listOf("/a.png"), used.templatePictures().map { it.path })
        val replaced = used.withTemplatePicture(InkImage(path = "/b.png"))
        assertEquals(listOf("/b.png", "/mine.png"), replaced.images.map { it.path }.sorted())
        assertEquals(used.layers.size, replaced.layers.size)
        val removed = used.withoutTemplatePicture()
        assertEquals(listOf("/mine.png"), removed.images.map { it.path })
        assertTrue(removed.layers.any { it.id == removed.images.single().layerId })
        assertEquals(listOf("/a.png"), used.blankLike().images.map { it.path })
    }

    @Test
    fun aDuplicatedAndRestoredPageStillKnowsItsTemplatePicture() {
        val page = NotebookPage().withTemplatePicture(files.importTemplate(Uri.fromFile(pdf(Color.RED))))
        val restored = files.importBackup(Uri.fromFile(files.exportBackup(Notebook(title = "t", pages = listOf(page))))).pages.single()
        assertEquals(1, restored.templatePictures().size)
    }

    @Test
    fun noEleventhLayerIsMade() {
        val full = NotebookPage(layers = List(10) { InkLayer("l$it", "Layer $it") })
        assertEquals(full, full.withTemplatePicture(InkImage(path = "/a.png")))
    }

    @Test
    fun anImportedPagePictureTakesNoTemplate() {
        val office = NotebookPage(layers = listOf(InkLayer("office-page", "Page", locked = true), InkLayer("ink", "Layer 1")),
            images = listOf(InkImage(path = "/slide.png", layerId = "office-page", x = 0f, y = .2f, width = 1f, height = .6f)))
        assertEquals(office, office.withTemplatePicture(InkImage(path = "/a.png")))
        val pdfPage = files.importPdfPages(Uri.fromFile(pdf(Color.RED)), 0f).single()
        assertEquals(pdfPage, pdfPage.withTemplatePicture(InkImage(path = "/a.png")))
    }

    private fun pdf(vararg colors: Int): File {
        val document = PdfDocument()
        colors.forEachIndexed { index, color ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(300, 480, index + 1).create())
            page.canvas.drawRect(0f, 0f, 300f, 480f, Paint().apply { this.color = color })
            document.finishPage(page)
        }
        return File(sandbox, "${UUID.randomUUID()}.pdf").also { file -> file.outputStream().use(document::writeTo); document.close() }
    }
}
