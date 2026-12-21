package com.allient.folio

import android.graphics.RectF
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.contentstream.operator.state.SetMatrix
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSBoolean
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Where a PDF page draws its pictures, as 0..1 fractions of the page as Pdfium renders it (crop box, page rotation).
 * Dark pages draw these parts without the inversion, so photos and figures keep their colours (issue #31).
 *
 * Left out, so they still turn dark with the page: a picture covering most of the page (a scanned page), 1-bit pictures
 * (scanned text and line art) and stencil masks (drawn in the text colour, like glyphs).
 */
internal class PdfImageRegions(private val file: File, private val password: String?) : Closeable {
    private val lock = Any()
    private var document: PDDocument? = null
    private var unavailable = false
    private var closed = false
    private val pages = linkedMapOf<Int, List<RectF>>()
    private val seen = java.util.concurrent.ConcurrentHashMap<Int, List<RectF>>()

    /** The regions of a page if they were worked out before, readable from the main thread. */
    fun known(page: Int): List<RectF>? = seen[page]

    /** Reads the page's content with PDFBox; empty when the file cannot be read. Call off the main thread. */
    fun regions(page: Int): List<RectF> = synchronized(lock) {
        pages[page]?.let { return it }
        if (closed) return emptyList()
        val result = try {
            open()?.takeIf { page in 0 until it.numberOfPages }?.let { find(it.getPage(page)) } ?: emptyList()
        } catch (error: Exception) { emptyList() } catch (error: StackOverflowError) { emptyList() } catch (error: OutOfMemoryError) { emptyList() }
        pages[page] = result; seen[page] = result
        while (pages.size > 64) pages.keys.first().let { pages.remove(it); seen.remove(it) }
        result
    }

    private fun open(): PDDocument? {
        if (unavailable) return null
        document?.let { return it }
        return try {
            PDDocument.load(file, password.orEmpty(), MemoryUsageSetting.setupMixed(8L * 1024 * 1024)).also { document = it }
        } catch (error: Exception) { unavailable = true; null } catch (error: OutOfMemoryError) { unavailable = true; null }
    }

    override fun close() = synchronized(lock) {
        closed = true; pages.clear(); seen.clear()
        try { document?.close() } catch (_: Exception) {}
        document = null
    }

    companion object {
        /** A picture covering this much of the page is the page itself (a scan): it turns dark with the page. */
        const val PAGE_COVER = .7f
        private const val MIN_AREA = .0001f
        private const val MAX_REGIONS = 200

        fun find(page: PDPage): List<RectF> {
            val finder = Finder()
            finder.processPage(page)
            val box = page.cropBox
            return pageFractions(finder.boxes, box.lowerLeftX, box.lowerLeftY, box.width, box.height, page.rotation)
        }

        /** User-space boxes (left, bottom, right, top) to top-down 0..1 page fractions after the page's rotation, filtered. */
        fun pageFractions(boxes: List<FloatArray>, originX: Float, originY: Float, width: Float, height: Float, rotation: Int): List<RectF> {
            if (width <= 0f || height <= 0f) return emptyList()
            val turn = ((rotation % 360) + 360) % 360
            return boxes.mapNotNull { (left, bottom, right, top) ->
                val u0 = ((left - originX) / width).coerceIn(0f, 1f); val u1 = ((right - originX) / width).coerceIn(0f, 1f)
                val v0 = (1f - (top - originY) / height).coerceIn(0f, 1f); val v1 = (1f - (bottom - originY) / height).coerceIn(0f, 1f)
                val rect = when (turn) {
                    90 -> RectF(1f - v1, u0, 1f - v0, u1)
                    180 -> RectF(1f - u1, 1f - v1, 1f - u0, 1f - v0)
                    270 -> RectF(v0, 1f - u1, v1, 1f - u0)
                    else -> RectF(u0, v0, u1, v1)
                }
                val area = rect.width() * rect.height()
                rect.takeIf { area >= MIN_AREA && area < PAGE_COVER }
            }.take(MAX_REGIONS)
        }
    }

    /** Walks the content stream (forms included) and records the box of every picture drawn. */
    private class Finder : PDFStreamEngine() {
        val boxes = ArrayList<FloatArray>()
        init {
            addOperator(Concatenate()); addOperator(DrawObject()); addOperator(SetGraphicsStateParameters())
            addOperator(Save()); addOperator(Restore()); addOperator(SetMatrix())
        }

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            when (operator.name) {
                "Do" -> {
                    val name = operands.firstOrNull() as? COSName
                    val image = name?.let { try { resources?.getXObject(it) } catch (error: Exception) { null } } as? PDImageXObject
                    if (image != null) { if (!image.isStencil && image.bitsPerComponent > 1) record(); return }
                }
                "BI" -> {
                    val parameters = operator.imageParameters
                    val mask = (parameters?.getDictionaryObject(COSName.IM) ?: parameters?.getDictionaryObject(COSName.IMAGE_MASK)) == COSBoolean.TRUE
                    val bits = parameters?.getInt(COSName.BPC, parameters.getInt(COSName.BITS_PER_COMPONENT, 8)) ?: 8
                    if (!mask && bits > 1) record()
                    return
                }
            }
            super.processOperator(operator, operands)
        }

        /** The current transformation maps the unit square onto the picture. */
        private fun record() {
            if (boxes.size >= MAX_REGIONS * 4) return
            val m = graphicsState.currentTransformationMatrix
            val a = m.getValue(0, 0); val b = m.getValue(0, 1); val c = m.getValue(1, 0); val d = m.getValue(1, 1)
            val e = m.getValue(2, 0); val f = m.getValue(2, 1)
            val xs = floatArrayOf(e, a + e, c + e, a + c + e); val ys = floatArrayOf(f, b + f, d + f, b + d + f)
            boxes += floatArrayOf(xs.reduce(::min), ys.reduce(::min), xs.reduce(::max), ys.reduce(::max))
        }
    }
}
