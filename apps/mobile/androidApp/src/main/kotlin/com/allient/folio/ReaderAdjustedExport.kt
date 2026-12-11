package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import java.io.File

/**
 * Exports a PDF as pictures of its pages with the reader's display adjustments (contrast, brightness, text enhancement,
 * embolden, sharpen, watermark bleaching, dark colour enhancement) baked in (GitHub issue 16). The pages lose their text and
 * the file is larger, so this is an extra export next to the annotated PDF. The source is the annotated PDF, so marks are in.
 * One page is rendered, filtered and added as a JPEG at a time to a temp-file-backed PDFBox document: PDFBox is the right tool for pictures (the out-of-memory trouble was one object per number in ink annotations), and nothing but the current page stays in memory.
 */
internal object ReaderAdjustedExport {
    /** Longest side in pixels; well under the reader's 2560 x 4096 cap, so a long book stays within memory. */
    const val MAX_SIDE = 2000
    private const val JPEG_QUALITY = 0.85f

    fun isActive(images: ReaderImageAdjustments, contrast: Float, brightness: Float, enhancement: Float): Boolean =
        images.embolden != 0 || images.sharpen != 0 || images.bleach != 0 || images.darken != 0 ||
            contrast != 1f || brightness != 0f || enhancement != 0f

    suspend fun render(
        source: File, images: ReaderImageAdjustments, contrast: Float, brightness: Float, enhancement: Float,
        output: File, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.Default) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = readerPageColorFilter(contrast, brightness, enhancement) }
        // Temp files only: PDFBox keeps nothing but the page being built in memory; the JPEGs go to disk as they are added.
        val result = PDDocument(MemoryUsageSetting.setupTempFileOnly())
        try {
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val total = renderer.pageCount
                    for (index in 0 until total) {
                        currentCoroutineContext().ensureActive()
                        renderer.openPage(index).use { page ->
                            // Page points scaled so the longest side is MAX_SIDE pixels.
                            val pixelScale = MAX_SIDE.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                            val w = (page.width * pixelScale).toInt().coerceIn(1, 2560)
                            val h = (page.height * pixelScale).toInt().coerceIn(1, 4096)
                            val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            var bitmap = raw
                            try {
                                raw.eraseColor(Color.WHITE)
                                page.render(raw, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                adjustReaderImage(raw, images)
                                // The reader's colour filter is a draw-time filter, so it is applied by drawing the page once.
                                val filtered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bitmap = filtered
                                Canvas(filtered).drawBitmap(raw, 0f, 0f, paint)
                                raw.recycle()
                                val image = JPEGFactory.createFromImage(result, filtered, JPEG_QUALITY)
                                val pdfPage = PDPage(PDRectangle(page.width.toFloat(), page.height.toFloat()))
                                result.addPage(pdfPage)
                                PDPageContentStream(result, pdfPage).use { it.drawImage(image, 0f, 0f, page.width.toFloat(), page.height.toFloat()) }
                            } finally { bitmap.recycle(); raw.recycle() }
                        }
                        onProgress(index + 1, total)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            result.save(output)
        } catch (error: Throwable) { output.delete(); throw error }
        finally { result.close() }
        output
    }
}
