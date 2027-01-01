package com.allient.folio

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A PDF imported as a notebook is as sharp as the PDF at any zoom (issue #54). */
class PagePdfTest : WebPanelScreen() {
    private val written = mutableListOf<File>()

    /** Pages of black lines .3 pt wide and as far apart: grey in a picture 1200 px wide, black and white when drawn larger. */
    private fun imported(pages: Int = 2, edit: (PDDocument) -> Unit = {}): List<NotebookPage> {
        PDFBoxResourceLoader.init(context)
        val pdf = File(context.cacheDir, "lines-test.pdf")
        PDDocument().use { document ->
            repeat(pages) {
                val page = PDPage(PDRectangle(600f, 960f)).also(document::addPage)
                PDPageContentStream(document, page).use { out -> repeat(1000) { line -> out.addRect(line * .6f, 0f, .3f, 960f) }; out.fill() }
            }
            edit(document); document.save(pdf)
        }
        try { return NotebookFiles(context).importPdfPages(Uri.fromFile(pdf)).pages.also { made -> written += made.map { File(it.images.single().path) } } } finally { pdf.delete() }
    }
    private fun clean() { written.forEach(File::delete); written.clear() }
    private fun pageCount(pdf: ByteArray): Int {
        val file = File(context.cacheDir, "one-test.pdf").apply { writeBytes(pdf) }
        try { return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use { one -> one.pageCount } } } finally { file.delete() }
    }

    @Test fun aPictureHoldsItsOwnPageAndStaysAPicture() = try {
        // Links between pages would bring the whole book into each picture.
        val pages = imported(3) { document -> document.pages.forEach { page -> page.annotations = listOf(PDAnnotationLink().apply {
            rectangle = PDRectangle(10f, 10f, 50f, 20f); destination = PDPageFitDestination().also { it.page = document.getPage(2) } }) } }
        pages.forEach { page ->
            val file = File(page.images.single().path); val pdf = PagePdf.read(file)
            assertNotNull("No page in the picture", pdf); assertEquals(1, pageCount(pdf!!)); assertTrue("${pdf.size} bytes", pdf.size < 40_000)
            val picture = BitmapFactory.decodeFile(file.path); assertEquals(1200, picture.width); assertEquals(1920, picture.height)
            val part = PagePdf.render(context, pdf, 6000f, 9600f, Rect(3000, 3000, 3060, 3001))
            assertEquals(60, part.width)
            val row = List(60) { Color.red(part.getPixel(it, 0)) }
            assertTrue("$row", row.count { it < 40 } >= 15 && row.count { it > 215 } >= 15)
        }
    } finally { clean() }

    @Test fun otherPicturesHoldNothingAndADamagedPageIsNotRead() = try {
        val file = File(imported(1).single().images.single().path); val pdf = PagePdf.read(file)!!
        val plain = File(file.parentFile, "plain-test.png").also(written::add)
        BitmapFactory.decodeFile(file.path).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, plain.outputStream())
        assertNull(PagePdf.read(plain))
        PagePdf.attach(plain, pdf); assertArrayEquals(pdf, PagePdf.read(plain))
        val bytes = plain.readBytes(); bytes[bytes.size - 12 - 4 - 20] = (bytes[bytes.size - 36] + 1).toByte(); plain.writeBytes(bytes)
        assertNull("Damaged", PagePdf.read(plain))
        plain.writeBytes(bytes.copyOf(bytes.size / 2)); assertNull("Cut", PagePdf.read(plain))
        plain.writeText("x"); assertNull(PagePdf.read(plain))
    } finally { clean() }

    /** How much of the middle of the screen is black: the lines only when they are drawn apart. */
    private fun black(): Float {
        val page = pages().maxBy { view -> Rect().also(view::getGlobalVisibleRect).height() }; val shown = Rect(); val at = IntArray(2)
        instrumentation.runOnMainSync { page.getGlobalVisibleRect(shown); page.rootView.getLocationOnScreen(at) }
        val screen = instrumentation.uiAutomation.takeScreenshot()
        val row = (at[1] + shown.centerY()); val from = at[0] + shown.centerX() - 150
        return (0 until 300).count { Color.red(screen.getPixel(from + it, row)) < 60 } / 300f
    }
    private fun zoomedIn(layout: String) = try {
        notebook(layout, imported()) {
            assertTrue("Black before zooming: ${black()}", black() < .1f)
            pages().first().let { page -> instrumentation.runOnMainSync { page.setZoom(4f) } }; Thread.sleep(2000)
            assertTrue("Still soft: ${black()}", black() > .3f)
            // The part follows the page to another place, and ink can be written on it.
            val b = Rect(); pages().first().let { page -> instrumentation.runOnMainSync { page.getGlobalVisibleRect(b) } }
            val strokes = { pages().sumOf { it.strokes.size } }; val before = strokes()
            write(b.centerX() - 200f to b.centerY() - 200f, b.centerX() + 200f to b.centerY() - 200f); await("the stroke") { strokes() == before + 1 }
            assertTrue("Soft after writing: ${black()}", black() > .3f)
        }
    } finally { clean() }
    @Test fun aZoomedPageIsDrawnSharpAlone() = zoomedIn("Single Page")
    @Test fun aZoomedPageIsDrawnSharpInTheScroll() = zoomedIn("Scroll")
}
