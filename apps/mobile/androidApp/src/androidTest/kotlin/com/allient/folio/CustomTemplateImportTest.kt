package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Own templates from a cropped photo or picture, and from chosen pages of a PDF. */
@RunWith(AndroidJUnit4::class)
class CustomTemplateImportTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles
    private lateinit var templates: CustomTemplates

    @Before fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(target.cacheDir, "template-import-tests-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        files = NotebookFiles(context)
        templates = CustomTemplates(context, files)
    }

    @After fun tearDown() { sandbox.deleteRecursively() }

    /** A [width] x [height] picture, red on the left half and blue on the right half. */
    private fun halves(width: Int = 1000, height: Int = 600): Uri {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(Color.BLUE); drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED }) }
        val file = File(sandbox, "${UUID.randomUUID()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    private fun pdf(width: Int, height: Int, vararg colors: Int): Uri {
        val document = PdfDocument()
        colors.forEachIndexed { index, color ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
            page.canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { this.color = color })
            document.finishPage(page)
        }
        return Uri.fromFile(File(sandbox, "${UUID.randomUUID()}.pdf").also { file -> file.outputStream().use(document::writeTo); document.close() })
    }

    /** JPEG keeps colours to within a few levels. */
    private fun assertColour(expected: Int, actual: Int) {
        listOf(Color::red, Color::green, Color::blue).forEach { channel -> assertEquals(channel(expected).toFloat(), channel(actual).toFloat(), 6f) }
    }

    private fun centre(file: File): Int = BitmapFactory.decodeFile(file.path).let { it.getPixel(it.width / 2, it.height / 2) }

    @Test fun aVerticalCropFillsTheWholePageAndKeepsOnlyTheChosenPart() {
        val staged = templates.stage(halves())
        val saved = templates.addCropped(staged, 0f, 0f, .5f, 1f, landscape = false)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(saved.path, it) }
        assertEquals(1200, bounds.outWidth); assertEquals(1920, bounds.outHeight)
        assertColour(Color.RED, centre(saved))
        assertFalse(templates.isLandscape(saved))
        assertEquals(listOf(saved), templates.list())
        assertEquals(saved.parentFile!!.canonicalPath, File(context.filesDir, "media/custom-templates").canonicalPath)
    }

    @Test fun aHorizontalCropIsAWidePageOfTheChosenSize() {
        val saved = templates.addCropped(templates.stage(halves()), .5f, 0f, 1f, 1f, landscape = true, sizeId = "A4")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(saved.path, it) }
        assertEquals(1920, bounds.outWidth)
        assertEquals(1920 * 210 / 297f, bounds.outHeight.toFloat(), 2f)
        assertColour(Color.BLUE, centre(saved))
        assertTrue(templates.isLandscape(saved))
        // As a note's picture it fills the page it was made for.
        val fitted = templates.fit(saved, NewNotePage.pageAspect("A4", true))
        assertTrue(fitted.width > .995f && fitted.height > .995f)
    }

    @Test fun aNonPictureIsRefusedWhenStagedAndLeavesNothing() {
        val text = File(sandbox, "notes.png").apply { writeText("not a picture") }
        assertTrue(runCatching { templates.stage(Uri.fromFile(text)) }.isFailure)
        assertTrue(File(context.filesDir, "media").listFiles().orEmpty().none { it.isFile })
    }

    @Test fun aCropAtTheLimitIsRefusedAndAddsNothing() {
        repeat(CustomTemplates.MAX) { templates.add(halves(10, 16)) }
        val error = runCatching { templates.addCropped(templates.stage(halves()), 0f, 0f, 1f, 1f, landscape = false) }.exceptionOrNull()
        assertTrue(error is UserInputException)
        assertEquals(CustomTemplates.MAX, templates.list().size)
    }

    @Test fun aPdfSessionListsThePagesAndDrawsThumbnails() {
        files.openPdfSession(pdf(300, 480, Color.RED, Color.GREEN, Color.BLUE)).use { session ->
            assertEquals(3, session.pageCount)
            val thumbnail = session.thumbnail(1, 120)
            assertEquals(120, thumbnail.width); assertEquals(192, thumbnail.height)
            assertEquals(Color.GREEN, thumbnail.getPixel(60, 96))
            assertFalse(session.isLandscape(0))
        }
    }

    @Test fun chosenPdfPagesBecomeOneTemplateEachInPageOrder() {
        files.openPdfSession(pdf(300, 480, Color.RED, Color.GREEN, Color.BLUE)).use { session ->
            val saved = templates.addPdfPages(session, listOf(2, 0))
            assertEquals(2, saved.size)
            // Newest first, and the pages of one import stay in page order: page 1, then page 3.
            assertEquals(listOf(Color.RED, Color.BLUE), templates.list().map { centre(it) })
            assertEquals(2, templates.list().size)
        }
    }

    @Test fun aLandscapePdfPageMakesAHorizontalTemplate() {
        files.openPdfSession(pdf(480, 300, Color.GREEN)).use { session ->
            assertTrue(session.isLandscape(0))
            val saved = templates.addPdfPages(session, listOf(0)).single()
            assertTrue(templates.isLandscape(saved))
            assertEquals(Color.GREEN, centre(saved))
        }
    }

    @Test fun morePagesThanTheLibraryHasRoomForAreRefusedWithoutAddingAny() {
        repeat(CustomTemplates.MAX - 1) { templates.add(halves(10, 16)) }
        files.openPdfSession(pdf(300, 480, Color.RED, Color.GREEN)).use { session ->
            val error = runCatching { templates.addPdfPages(session, listOf(0, 1)) }.exceptionOrNull()
            assertTrue(error is UserInputException)
        }
        assertEquals(CustomTemplates.MAX - 1, templates.list().size)
    }

    @Test fun aBrokenPdfIsRefusedAndLeavesNothing() {
        val broken = File(sandbox, "broken.pdf").apply { writeText("%PDF-1.4 broken") }
        assertTrue(runCatching { files.openPdfSession(Uri.fromFile(broken)) }.isFailure)
        assertTrue(templates.list().isEmpty())
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("pdf-import-") })
    }

    private fun png(argb: Int): Uri {
        val bitmap = Bitmap.createBitmap(400, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }
        val file = File(sandbox, "${UUID.randomUUID()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    @Test fun aTransparentPictureBecomesAWhitePageNotABlackOne() {
        val saved = templates.addCropped(templates.stage(png(Color.TRANSPARENT)), 0f, 0f, 1f, 1f, landscape = false)
        assertColour(Color.WHITE, centre(saved))
    }

    @Test fun aHalfTransparentWhitePictureStaysWhite() {
        val saved = templates.addCropped(templates.stage(png(Color.argb(128, 255, 255, 255))), 0f, 0f, 1f, 1f, landscape = false)
        assertColour(Color.WHITE, centre(saved))
    }

    private fun leftovers() = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("pdf-import-") }

    @Test fun aPdfOpenedAfterTheScreenWentIsClosedAtOnceAndItsCopyDeleted() {
        val holder = PdfSessionHolder()
        holder.dispose { it.run() }
        val session = files.openPdfSession(pdf(300, 480, Color.RED))
        assertFalse(holder.offer(session))
        assertTrue(leftovers().isEmpty())
    }

    @Test fun aPdfOfferedBeforeTheScreenWentIsClosedWhenItGoes() {
        val holder = PdfSessionHolder()
        val session = files.openPdfSession(pdf(300, 480, Color.RED))
        assertTrue(holder.offer(session))
        assertEquals(1, leftovers().size)
        holder.dispose { it.run() }
        assertTrue(leftovers().isEmpty())
    }
}
