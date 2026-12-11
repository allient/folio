package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Export with the reader's display adjustments (GitHub issue 16): the pages are rendered with them into a new PDF. */
class ReaderAdjustedExportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun source(pages: Int): File {
        val file = File.createTempFile("adjusted-source-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            repeat(pages) { n ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(300, 450, n + 1).create())
                page.canvas.drawColor(Color.WHITE)
                val pen = Paint().apply { textSize = 14f; isAntiAlias = true }
                for (line in 0 until 20) page.canvas.drawText("Page ${n + 1} line $line the quick brown fox jumps over", 20f, 30f + line * 12f, pen)
                for (k in 0 until 60) page.canvas.drawLine(20f + k * 4f, 280f, 280f - k * 3f, 330f + (k % 7) * 9f, pen)
                pdf.finishPage(page)
            }
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        return file
    }

    private fun export(from: File, brightness: Float, contrast: Float = 1f): File {
        val out = File.createTempFile("adjusted-out-", ".pdf", context.cacheDir)
        runBlocking { ReaderAdjustedExport.render(from, ReaderImageAdjustments(), contrast, brightness, 0f, out) }
        return out
    }

    private fun pages(file: File) = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { it.pageCount } }

    /** The mean grey of the middle of the page's top-left corner, which is blank paper. */
    private fun paper(file: File, index: Int): Int = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { renderer ->
            renderer.openPage(index).use { page ->
                val bitmap = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val value = Color.green(bitmap.getPixel(150, 250)); bitmap.recycle(); value
            }
        }
    }

    @Test fun darkerBrightnessGivesADarkerPdfWithTheSamePages() {
        val from = source(3); val plain = export(from, 0f); val dark = export(from, -80f)
        try {
            android.util.Log.i("AdjustedExport", "bytes plain=${plain.length()} dark=${dark.length()} source=${from.length()}")
            assertEquals(3, pages(plain)); assertEquals(3, pages(dark))
            assertTrue("plain ${paper(plain, 1)} dark ${paper(dark, 1)}", paper(dark, 1) < paper(plain, 1) - 40)
            assertTrue(paper(plain, 0) > 230)
        } finally { from.delete(); plain.delete(); dark.delete() }
    }

    @Test fun adjustmentsAreOnlyOfferedWhenSomethingChanged() {
        assertTrue(!ReaderAdjustedExport.isActive(ReaderImageAdjustments(), 1f, 0f, 0f))
        assertTrue(ReaderAdjustedExport.isActive(ReaderImageAdjustments(), 1f, -5f, 0f))
        assertTrue(ReaderAdjustedExport.isActive(ReaderImageAdjustments(embolden = 1), 1f, 0f, 0f))
        assertTrue(ReaderAdjustedExport.isActive(ReaderImageAdjustments(), 1.2f, 0f, 0f))
        assertTrue(ReaderAdjustedExport.isActive(ReaderImageAdjustments(), 1f, 0f, 3f))
    }

    /** A 150-page book exports without running out of memory; logs the heap before, during and after. */
    @Test fun aLongBookExportsWithinMemory() {
        val from = source(150)
        fun used() = (android.os.Debug.getNativeHeapAllocatedSize() + Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }) / (1024 * 1024)
        val before = used(); var peak = before
        val out = File.createTempFile("adjusted-long-", ".pdf", context.cacheDir)
        val started = System.currentTimeMillis()
        try {
            runBlocking { ReaderAdjustedExport.render(from, ReaderImageAdjustments(embolden = 1), 1.2f, -20f, 0f, out) { _, _ -> peak = maxOf(peak, used()) } }
            android.util.Log.i("AdjustedExport", "150 pages: ${System.currentTimeMillis() - started} ms, ${out.length() / 1024} KB, MB before=$before peak=$peak after=${used()}")
            assertEquals(150, pages(out))
        } finally { from.delete(); out.delete() }
    }
}
