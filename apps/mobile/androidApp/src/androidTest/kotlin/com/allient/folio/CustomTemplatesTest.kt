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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** The saved own templates of the New note sheet: kept in a folder of their own, copied (never shared) into a note. */
@RunWith(AndroidJUnit4::class)
class CustomTemplatesTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles
    private lateinit var templates: CustomTemplates

    @Before fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(target.cacheDir, "custom-template-tests-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        files = NotebookFiles(context)
        templates = CustomTemplates(context, files)
    }

    @After fun tearDown() { sandbox.deleteRecursively() }

    private fun image(width: Int = 300, height: Int = 480, color: Int = Color.RED): Uri {
        val file = File(sandbox, "${UUID.randomUUID()}.png")
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }.also { bitmap -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return Uri.fromFile(file)
    }

    private fun pdf(vararg colors: Int): Uri {
        val document = PdfDocument()
        colors.forEachIndexed { index, color ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(300, 480, index + 1).create())
            page.canvas.drawRect(0f, 0f, 300f, 480f, Paint().apply { this.color = color })
            document.finishPage(page)
        }
        return Uri.fromFile(File(sandbox, "${UUID.randomUUID()}.pdf").also { file -> file.outputStream().use(document::writeTo); document.close() })
    }

    @Test fun anImageIsKeptInTheTemplateFolderUnderMedia() {
        val saved = templates.add(image())
        assertEquals(listOf(saved), templates.list())
        assertEquals(File(context.filesDir, "media/custom-templates").canonicalPath, saved.parentFile!!.canonicalPath)
        assertTrue(saved.isFile)
    }

    @Test fun aChosenPdfPageIsKept() {
        val saved = templates.add(pdf(Color.RED, Color.BLUE), pdfPage = 1)
        val bitmap = BitmapFactory.decodeFile(saved.path)
        assertEquals(Color.BLUE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
    }

    @Test fun theNewestComesFirst() {
        val first = templates.add(image(color = Color.RED)); first.setLastModified(1_000)
        val second = templates.add(image(color = Color.GREEN)); second.setLastModified(5_000)
        assertEquals(listOf(second, first), templates.list())
    }

    @Test fun aNoteGetsItsOwnCopyAndKeepsItWhenTheTemplateIsDeleted() {
        val saved = templates.add(image())
        val copy = templates.copyFor(saved, 0f)
        assertNotEquals(saved.canonicalPath, File(copy.path).canonicalPath)
        assertEquals(File(context.filesDir, "media").canonicalPath, File(copy.path).parentFile!!.canonicalPath)
        templates.delete(saved.name)
        assertTrue(templates.list().isEmpty())
        assertTrue(File(copy.path).isFile)
    }

    @Test fun thePictureFitsInsideAPortraitAndAWidePage() {
        val saved = templates.add(image(width = 600, height = 300))
        listOf(0f, .7071f).forEach { aspect ->
            val fitted = templates.fit(saved, aspect)
            assertTrue(fitted.x >= 0f && fitted.y >= 0f && fitted.x + fitted.width <= 1.001f && fitted.y + fitted.height <= 1.001f)
            assertEquals(.5f, fitted.x + fitted.width / 2f, .001f); assertEquals(.5f, fitted.y + fitted.height / 2f, .001f)
            assertTrue("fills one side", fitted.width > .999f || fitted.height > .999f)
        }
    }

    @Test fun aNoteBuiltFromItHasTheLockedBackgroundLayer() {
        val saved = templates.add(image())
        val page = NotebookPage(template = "blank").withTemplatePicture(templates.copyFor(saved, 0f))
        assertTrue(page.layers.first().locked)
        assertEquals(1, page.templatePictures().size)
        assertEquals(page.layers.first().id, page.templatePictures().single().layerId)
    }

    @Test fun onlyTemplatesInTheFolderCanBeDeleted() {
        val outside = File(sandbox, "files/media/keep.png").apply { parentFile!!.mkdirs(); writeText("x") }
        val saved = templates.add(image())
        assertFalse(templates.delete("../keep.png"))
        assertFalse(templates.delete("nothing.png"))
        assertTrue(outside.isFile)
        assertTrue(templates.delete(saved.name))
    }

    @Test fun aFileThatIsNotAPictureIsRefusedAndLeavesNothing() {
        val text = File(sandbox, "notes.png").apply { writeText("not a picture") }
        assertTrue(runCatching { templates.add(Uri.fromFile(text)) }.isFailure)
        assertTrue(templates.list().isEmpty())
        assertTrue(File(context.filesDir, "media").listFiles().orEmpty().none { it.isFile })
    }

    @Test fun thereIsALimitAndTheMessageIsTranslatable() {
        repeat(CustomTemplates.MAX) { templates.add(image(10, 16)) }
        val error = runCatching { templates.add(image(10, 16)) }.exceptionOrNull()
        assertTrue(error is UserInputException)
        assertEquals(CustomTemplates.MAX, templates.list().size)
    }

    @Test fun aFailedSaveLeavesNothingInTheFolderOrInMedia() {
        // A file where the folder should be: the picture cannot be moved or copied in.
        File(context.filesDir, "media").mkdirs(); File(context.filesDir, "media/custom-templates").writeText("in the way")
        assertTrue(runCatching { templates.add(image()) }.isFailure)
        File(context.filesDir, "media/custom-templates").delete()
        assertTrue(templates.list().isEmpty())
        assertTrue(File(context.filesDir, "media").listFiles().orEmpty().none { it.isFile })
    }

    @Test fun addsAtTheSameTimeNeverPassTheLimit() {
        val uris = List(CustomTemplates.MAX + 8) { image(10, 16) }
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        try { uris.map { uri -> pool.submit { runCatching { CustomTemplates(context, files).add(uri) } } }.forEach { it.get() } } finally { pool.shutdown() }
        assertEquals(CustomTemplates.MAX, templates.list().size)
    }

    @Test fun aNotesCopyRemembersWhichTemplateItCameFrom() {
        val saved = templates.add(image())
        val copy = File(templates.copyFor(saved, 0f).path)
        assertTrue(CustomTemplates.isCopyOf(copy.path, saved.name))
        assertFalse(CustomTemplates.isCopyOf(copy.path, "${UUID.randomUUID()}.png"))
        assertFalse(CustomTemplates.isCopyOf("/media/${UUID.randomUUID()}.png", saved.name))
        // A template chosen in the editor is copied under its own name, which keeps the library name at the end.
        assertTrue(CustomTemplates.isCopyOf("/media/${UUID.randomUUID()}_${saved.name}", saved.name))
    }
}
