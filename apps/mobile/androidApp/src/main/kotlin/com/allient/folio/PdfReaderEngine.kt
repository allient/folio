package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import android.content.Context
import android.graphics.*
import android.os.Build
import android.os.ParcelFileDescriptor
import android.view.*
import com.allient.folio.reader.*
import io.legere.pdfiumandroid.PdfiumCore
import kotlinx.coroutines.*
import org.json.JSONArray
import com.allient.folio.reader.LineSpan
import com.allient.folio.reader.ScreenSteps
import com.allient.folio.reader.linesOfInk
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import kotlin.math.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Chinese, Japanese, Thai, Lao, Khmer and Burmese put no space between words, so a range there ends where the finger is. */
private fun writtenWithoutSpaces(c: Char) = c in '\u0E00'..'\u0EFF' || c in '\u1000'..'\u109F' || c in '\u1780'..'\u17FF' || c in '\u3000'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uF900'..'\uFAFF'
internal data class PdfSelection(val anchor: String, val text: String)
/** Anchors share original PDF page coordinates, including OCR and cropped viewports. */
internal fun overlappingPdfMarks(selection: PdfSelection, marks: List<ReaderAnnotation>): List<ReaderAnnotation> {
    val anchor = JSONObject(selection.anchor)
    val boxes = anchor.optJSONArray("rects") ?: return emptyList()
    fun rectangles(json: JSONObject): List<RectF> {
        val rects = json.optJSONArray("rects") ?: return emptyList()
        return (0 until rects.length()).map { index ->
            val r = rects.getJSONArray(index)
            val x1 = r.getDouble(0).toFloat(); val y1 = r.getDouble(1).toFloat()
            val x2 = r.getDouble(2).toFloat(); val y2 = r.getDouble(3).toFloat()
            RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
        }
    }
    if (boxes.length() == 0) return emptyList()
    val selected = rectangles(anchor)
    return marks.filter { mark ->
        if (mark.kind != AnnotationKind.HIGHLIGHT && mark.kind != AnnotationKind.UNDERLINE) false
        else {
            // The page is known without parsing; only marks on the selected page have their rectangles read.
            mark.page == anchor.optInt("page", -2) && rectangles(JSONObject(mark.anchor)).any { r -> selected.any { RectF.intersects(r, it) } }
        }
    }
}

/** One band per printed line from the boxes of its words or letters (some PDFs give one per letter), in page units, where up is more. */
internal fun joinLineRects(boxes: List<RectF>): List<RectF> {
    val lines = mutableListOf<RectF>()
    boxes.forEach { box ->
        val line = lines.lastOrNull(); val height = box.top - box.bottom
        val shared = if (line == null) 0f else min(line.top, box.top) - max(line.bottom, box.bottom)
        if (line != null && shared > min(height, line.top - line.bottom) * .4f && box.left < line.right + max(height, line.top - line.bottom) * 2f && box.right > line.left) {
            line.left = min(line.left, box.left); line.right = max(line.right, box.right); line.top = max(line.top, box.top); line.bottom = min(line.bottom, box.bottom)
        } else lines += RectF(box)
    }
    return lines
}
internal data class PdfTextLine(val selection: PdfSelection, val bounds: RectF)

/** Native pages/text handles are scoped to one operation; no full-document bitmap conversion. */
/** Thrown by a [PdfReaderSession] used after [PdfReaderSession.close]; coroutines treat it as cancellation. */
internal class PdfSessionClosedException : CancellationException("The PDF was closed")

internal class PdfReaderSession(file: File, password: String? = null) : Closeable {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val document = try { PdfiumCore().newDocument(descriptor, password) } catch (error: Throwable) {
        descriptor.close()
        if (error is io.legere.pdfiumandroid.api.PdfPasswordException) throw UserInputException(R.string.error_pdf_password, "This PDF is password protected. Remove the password in another app, then import it again.", cause = error)
        throw error
    }
    val pageCount = document.getPageCount().also { if (it <= 0) { document.close(); descriptor.close(); throw UserInputException(R.string.error_pdf_no_pages, "This PDF has no pages.") } }
    /** The order the person put the pages in; everything else about a session names pages of the file. */
    var order by androidx.compose.runtime.mutableStateOf(com.allient.folio.reader.ReadingOrder(pageCount))
    private var closed = false
    /**
     * A closed session ends the work that asked for it as a cancellation, not a crash: the reader or split pane can close
     * the book while a page's shape or picture is still being read on a worker (Lenovo Idea Tab Plus, "Check failed" in aspect).
     */
    private fun ensureOpen() { if (closed) throw PdfSessionClosedException() }
    /** Where the pages draw their pictures, for dark pages that keep picture colours; own lock, so reading never waits on rendering. */
    private val images = PdfImageRegions(file, password)
    fun knownImageRegions(page: Int): List<RectF>? = images.known(page)
    fun imageRegions(page: Int): List<RectF> = images.regions(page)
    @Synchronized fun contents(pageName: (Int) -> String = { "$it" }, section: String = ""): List<ReaderContentsEntry> {
        ensureOpen()
        var count = 0
        fun convert(items: List<io.legere.pdfiumandroid.api.Bookmark>, parent: String = "pdf", depth: Int = 0): List<ReaderContentsEntry> {
            if (depth > 32) return emptyList()
            return items.take((10_000 - count).coerceAtLeast(0)).mapIndexed { index, bookmark ->
                count++
                val id = "$parent-$index"
                val target = bookmark.pageIdx.takeIf { it >= 0 && it < pageCount }?.toInt()
                ReaderContentsEntry(id, bookmark.title.orEmpty().trim().ifBlank { target?.let { pageName(it + 1) } ?: section }, target,
                    convert(bookmark.children, id, depth + 1))
            }
        }
        return convert(document.getTableOfContents())
    }
    private data class OcrWord(val text: String, val box: RectF)
    private val ocrPages = linkedMapOf<Int, List<OcrWord>>()
    suspend fun recognize(page: Int): Int = withContext(Dispatchers.IO) {
        val bitmap = render(page, 2000)
        val recognizer = com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = suspendCoroutine<com.google.mlkit.vision.text.Text> { continuation ->
                recognizer.process(com.google.mlkit.vision.common.InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener { continuation.resume(it) }.addOnFailureListener { continuation.resumeWithException(it) }
            }
            val words = result.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { element ->
                element.boundingBox?.let { box -> OcrWord(element.text, RectF(box.left.toFloat()/bitmap.width,box.top.toFloat()/bitmap.height,box.right.toFloat()/bitmap.width,box.bottom.toFloat()/bitmap.height)) }
            }
            synchronized(this@PdfReaderSession) {
                if (!closed) { ocrPages[page] = words; while (ocrPages.size > 3) ocrPages.remove(ocrPages.keys.first()) }
            }
            words.size
        } finally { recognizer.close(); bitmap.recycle() }
    }
    @Synchronized fun pageText(page: Int): String {
        if (closed) return ""
        return document.openPage(page)!!.use { p -> p.openTextPage().use { text -> text.textPageGetText(0,text.textPageCountChars().coerceAtMost(50000)).orEmpty() } }
    }
    @Synchronized fun textLines(page: Int): List<PdfTextLine> {
        if (closed) return emptyList()
        return document.openPage(page)!!.use { p -> p.openTextPage().use { text ->
            val result = mutableListOf<PdfTextLine>()
            val chars = text.textPageCountChars().coerceAtMost(50000)
            // Split on the line breaks Pdfium generates, so each line's quote holds exactly its own
            // characters. Reading text by rectangle instead picked up glyphs of neighbouring lines.
            fun addLine(from: Int, to: Int) {
                if (to < from || result.size >= 1000) return
                val quote = text.textPageGetText(from, to - from + 1).orEmpty().collapseWhitespace()
                if (quote.isEmpty()) return
                var left = Float.MAX_VALUE; var top = -Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = Float.MAX_VALUE
                val rects = JSONArray()
                for (i in 0 until text.textPageCountRects(from, to - from + 1)) text.textPageGetRect(i)?.let { r ->
                    rects.put(JSONArray(listOf(r.left, r.top, r.right, r.bottom)))
                    left = min(left, r.left); right = max(right, r.right); top = max(top, r.top); bottom = min(bottom, r.bottom)
                }
                if (rects.length() == 0) return
                val a = p.mapPageCoordsToDevice(0,0,10000,10000,0,left.toDouble(),top.toDouble())
                val b = p.mapPageCoordsToDevice(0,0,10000,10000,0,right.toDouble(),bottom.toDouble())
                val anchor = JSONObject().put("page", page).put("rects", rects).toString()
                result += PdfTextLine(PdfSelection(anchor,quote),RectF(min(a.x,b.x)/10000f,min(a.y,b.y)/10000f,max(a.x,b.x)/10000f,max(a.y,b.y)/10000f))
            }
            var lineStart = 0
            for (i in 0 until chars) {
                val c = text.textPageGetUnicode(i)
                if (c == '\n' || c == '\r') { addLine(lineStart, i - 1); lineStart = i + 1 }
            }
            addLine(lineStart, chars - 1)
            result
        } }
    }
    /** The sentences of a page as they are read aloud, each with the anchor that marks it. Empty for a scanned page nobody recognized yet. */
    @Synchronized fun sentences(page: Int): List<SpokenLine> {
        if (closed) return emptyList()
        return document.openPage(page)!!.use { p ->
            ocrPages[page]?.takeIf { it.isNotEmpty() }?.let { words ->
                val raw = StringBuilder(); val places = words.map { word -> val from = raw.length; raw.append(word.text).append(' '); from until raw.length - 1 }
                return@use SpokenText.sentences(raw.toString()).map { sentence ->
                    val found = words.filterIndexed { index, _ -> places[index].first < sentence.end && places[index].last >= sentence.start }
                        .map { word -> pageRect(p, word.box).let { RectF(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) } }
                    val rects = JSONArray(joinLineRects(found).map { JSONArray(listOf(it.left, it.top, it.right, it.bottom)) })
                    SpokenLine(sentence.text, page, JSONObject().put("page", page).put("rects", rects).toString())
                }
            }
            p.openTextPage().use { text ->
                // One character per index of the page's text, so a sentence's place finds its rectangles.
                val raw = StringBuilder()
                for (i in 0 until text.textPageCountChars().coerceAtMost(50_000)) raw.append(text.textPageGetUnicode(i))
                SpokenText.sentences(raw.toString()).map { sentence ->
                    val found = (0 until text.textPageCountRects(sentence.start, sentence.end - sentence.start)).mapNotNull { text.textPageGetRect(it) }
                    val rects = JSONArray(joinLineRects(found).map { JSONArray(listOf(it.left, it.top, it.right, it.bottom)) })
                    SpokenLine(sentence.text, page, JSONObject().put("page", page).put("rects", rects).toString())
                }
            }
        }
    }
    private fun pageRect(p: io.legere.pdfiumandroid.PdfPage, r: RectF): JSONArray {
        val a = p.mapDeviceCoordsToPage(0, 0, 10000, 10000, 0, (r.left * 10000).toInt(), (r.top * 10000).toInt())
        val b = p.mapDeviceCoordsToPage(0, 0, 10000, 10000, 0, (r.right * 10000).toInt(), (r.bottom * 10000).toInt())
        return JSONArray(listOf(minOf(a.x, b.x), maxOf(a.y, b.y), maxOf(a.x, b.x), minOf(a.y, b.y)))
    }
    private fun selectOcr(page: Int, start: PointF, end: PointF): PdfSelection? {
        val words = ocrPages[page]?.takeIf { it.isNotEmpty() } ?: return null
        fun nearest(point: PointF) = words.indices.minByOrNull { i -> val b=words[i].box; val dx=maxOf(b.left-point.x,0f,point.x-b.right);val dy=maxOf(b.top-point.y,0f,point.y-b.bottom);dx*dx+dy*dy }!!
        val from=nearest(start); val to=nearest(end); val selected=words.subList(minOf(from,to),maxOf(from,to)+1)
        return document.openPage(page)!!.use { p ->
            val rects=JSONArray()
            selected.forEach { word -> rects.put(pageRect(p, word.box)) }
            PdfSelection(JSONObject().put("page",page).put("rects",rects).put("ocr",true).toString(),selected.joinToString(" ") { it.text })
        }
    }
    private val aspects = java.util.concurrent.ConcurrentHashMap<Int, Float>()
    /** A page's aspect if it was read before; lets a view that scrolled back in look the page up without leaving the main thread. */
    fun knownAspect(page: Int): Float? = aspects[page]
    @Synchronized fun aspect(page: Int): Float { ensureOpen(); return aspects.getOrPut(page) { document.openPage(page)!!.use { it.getPageWidthPoint().toFloat() / it.getPageHeightPoint().coerceAtLeast(1) } } }
    /** Cache identity: entries of this session in the shared page caches. */
    private val cacheOwner = nextCacheOwner.incrementAndGet()
    private fun sharpKey(page: Int, width: Int, adjustments: ReaderImageAdjustments) = PdfPageCache.Key(cacheOwner, page, width, adjustments.pixelSignature())
    fun cachedSharp(page: Int, width: Int, adjustments: ReaderImageAdjustments): Bitmap? = PdfPageCache.sharp.get(sharpKey(page, width, adjustments))
    fun retainAdjustments(adjustments: ReaderImageAdjustments) = PdfPageCache.sharp.retainSignature(cacheOwner, adjustments.pixelSignature())
    /** A page at [width] with the image adjustments applied: from the cache, or rendered and cached. The caller must not recycle it. */
    suspend fun renderAdjusted(page: Int, width: Int, adjustments: ReaderImageAdjustments): Bitmap {
        cachedSharp(page, width, adjustments)?.let { return it }
        val image = render(page, width)
        try { adjustReaderImage(image, adjustments) } catch (error: Throwable) { image.recycle(); throw error }
        PdfPageCache.sharp.put(sharpKey(page, width, adjustments), image)
        return image
    }
    private val contentBoxes = linkedMapOf<Int, RectF>()
    private val contentSeen = java.util.concurrent.ConcurrentHashMap<Int, RectF>()
    /** The trimmed content box of a page if it was worked out before, readable from the main thread (Fit Screen / Fit Width). */
    fun knownContentBounds(page: Int): RectF? = contentSeen[page]?.let { RectF(it) }
    /** Low-resolution raster analysis also handles scanned pages and illustrations. */
    @Synchronized fun contentBounds(page: Int): RectF {
        contentBoxes[page]?.let { return RectF(it) }
        val image = render(page, 640)
        val result = try {
            val row = IntArray(image.width)
            var left = image.width; var top = image.height; var right = -1; var bottom = -1
            for (y in 0 until image.height) {
                image.getPixels(row, 0, image.width, 0, y, image.width, 1)
                for (x in row.indices) {
                    val pixel = row[x]
                    if ((pixel ushr 24) > 32 && minOf((pixel shr 16) and 255, (pixel shr 8) and 255, pixel and 255) < 235) {
                        left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
                    }
                }
            }
            if (right < left || bottom < top) RectF(0f, 0f, 1f, 1f)
            else RectF((left - 6).coerceAtLeast(0).toFloat() / image.width, (top - 6).coerceAtLeast(0).toFloat() / image.height,
                (right + 7).coerceAtMost(image.width).toFloat() / image.width, (bottom + 7).coerceAtMost(image.height).toFloat() / image.height)
        } finally { image.recycle() }
        contentBoxes[page] = result; contentSeen[page] = RectF(result)
        while (contentBoxes.size > 16) contentBoxes.keys.first().let { contentBoxes.remove(it); contentSeen.remove(it) }
        return RectF(result)
    }
    @Synchronized fun render(page: Int, width: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap {
        ensureOpen()
        return document.openPage(page)!!.use { p ->
            val aspect = p.getPageWidthPoint().toDouble() / p.getPageHeightPoint().coerceAtLeast(1)
            val w = min(width.coerceIn(if (config == Bitmap.Config.ARGB_8888) 64 else 16, PDF_PAGE_MAX_WIDTH), (4096 * aspect).toInt().coerceAtLeast(64))
            val h = (w / aspect).toInt().coerceIn(1, 4096)
            val bitmap = Bitmap.createBitmap(w, h, config)
            try { p.renderPageBitmap(bitmap, 0, 0, w, h, renderAnnot = true); bitmap } catch (error: Throwable) { bitmap.recycle(); throw error }
        }
    }
    /** The part of a page that shows on screen, when the whole page would be [pageWidth] by [pageHeight] px: [area] is in those pixels. */
    suspend fun renderPart(page: Int, pageWidth: Int, pageHeight: Int, area: Rect, adjustments: ReaderImageAdjustments): Bitmap {
        val part = synchronized(this) {
            ensureOpen()
            document.openPage(page)!!.use { p ->
                val bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
                try { p.renderPageBitmap(bitmap, -area.left, -area.top, pageWidth, pageHeight, renderAnnot = true); bitmap } catch (error: Throwable) { bitmap.recycle(); throw error }
            }
        }
        try { adjustReaderImage(part, adjustments) } catch (error: Throwable) { part.recycle(); throw error }
        return part
    }
    @Synchronized fun select(page: Int, start: PointF, end: PointF): PdfSelection? {
        ensureOpen()
        if (ocrPages.containsKey(page)) return selectOcr(page,start,end)
        return document.openPage(page)!!.use { p -> p.openTextPage().use { text ->
            fun position(point: PointF) = p.mapDeviceCoordsToPage(0, 0, 10000, 10000, 0, (point.x * 10000).toInt(), (point.y * 10000).toInt())
            val first = position(start); val last = position(end)
            val tolerance = max(p.getPageWidthPoint(), p.getPageHeightPoint()) * .025
            fun at(point: PointF, reach: Double) = text.textPageGetCharIndexAtPos(point.x.toDouble(), point.y.toDouble(), reach, reach)
            var from = at(first, tolerance)
            var to = at(last, tolerance)
            if (from < 0 && to < 0) return@use null
            // One end on the words and the other in a margin or between two lines: the words nearest to it.
            val anywhere = 2.0 * max(p.getPageWidthPoint(), p.getPageHeightPoint())
            if (from < 0) from = at(first, anywhere)
            if (to < 0) to = at(last, anywhere)
            if (from < 0) from = to
            if (to < 0) to = from
            if (from > to) { val swap = from; from = to; to = swap }
            val count = text.textPageCountChars()
            if (from == to) {
                // Held on the space between two words: the one before it, never both.
                while (from > 0 && text.textPageGetUnicode(from).isWhitespace()) from--
                to = from
                while (from > 0 && !text.textPageGetUnicode(from - 1).isWhitespace()) from--
                while (to + 1 < count && !text.textPageGetUnicode(to + 1).isWhitespace()) to++
            } else {
                // Whole words, except in the scripts written without spaces.
                fun inWord(index: Int) = text.textPageGetUnicode(index).let { !it.isWhitespace() && !writtenWithoutSpaces(it) }
                if (inWord(from)) while (from > 0 && inWord(from - 1)) from--
                if (inWord(to)) while (to + 1 < count && inWord(to + 1)) to++
            }
            val length = (to - from + 1).coerceAtMost(50000)
            val boxes = (0 until text.textPageCountRects(from, length)).mapNotNull { text.textPageGetRect(it) }
            val rects = JSONArray(joinLineRects(boxes).map { JSONArray(listOf(it.left, it.top, it.right, it.bottom)) })
            if (rects.length() == 0) return@use null
            PdfSelection(JSONObject().put("page", page).put("rects", rects).toString(), text.textPageGetText(from, length).orEmpty())
        } }
    }
    @Synchronized fun project(page: Int, anchor: String): List<List<PointF>> = projectAll(page, listOf(anchor)).first()

    /**
     * Where each anchor sits on the page, as 0..1 fractions of it. The page is opened once and its coordinate mapping
     * worked out once (it is a plain affine transform), instead of one native call per point of every stroke, which
     * made a page of ink slow to show.
     */
    @Synchronized fun projectAll(page: Int, anchors: List<String>): List<List<List<PointF>>> {
        if (closed || anchors.isEmpty()) return anchors.map { emptyList() }
        return document.openPage(page)!!.use { p ->
            // Page units to 0..1 page fractions: one affine map from three probes, checked on a fourth; native
            // per-point mapping if the page is not affine.
            fun device(x: Double, y: Double) = p.mapPageCoordsToDevice(0, 0, 10000, 10000, 0, x, y)
            val w = p.getPageWidthPoint().toDouble().coerceAtLeast(1.0); val h = p.getPageHeightPoint().toDouble().coerceAtLeast(1.0)
            val origin = device(0.0, 0.0); val alongX = device(w, 0.0); val alongY = device(0.0, h); val far = device(w, h)
            val ax = (alongX.x - origin.x) / w; val ay = (alongX.y - origin.y) / w
            val cx = (alongY.x - origin.x) / h; val cy = (alongY.y - origin.y) / h
            val affine = abs(origin.x + ax * w + cx * h - far.x) <= 3.0 && abs(origin.y + ay * w + cy * h - far.y) <= 3.0
            val map: (Double, Double) -> PointF =
                if (affine) { x, y -> PointF(((origin.x + ax * x + cx * y) / 10000.0).toFloat(), ((origin.y + ay * x + cy * y) / 10000.0).toFloat()) }
                else { x, y -> val pt = device(x, y); PointF(pt.x / 10000f, pt.y / 10000f) }
            anchors.map { anchor ->
                val json = JSONObject(anchor)
                if (json.has("rects")) {
                    val rects = json.getJSONArray("rects")
                    // One even band per line: PDFs that place their letters one by one gave a box for each, with gaps between them.
                    joinLineRects((0 until rects.length()).map { index -> rects.getJSONArray(index).let { r ->
                        RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(), r.getDouble(2).toFloat(), r.getDouble(3).toFloat()) } })
                        .map { r -> listOf(map(r.left.toDouble(), r.top.toDouble()), map(r.right.toDouble(), r.bottom.toDouble())) }
                } else if (json.has("points")) {
                    val points = json.getJSONArray("points")
                    listOf((0 until points.length()).map { index -> val pt = points.getJSONArray(index); map(pt.getDouble(0), pt.getDouble(1)) })
                } else emptyList()
            }
        }
    }

    @Synchronized fun inkAnchor(page: Int, points: List<PointF>, width: Float): String {
        ensureOpen()
        return document.openPage(page)!!.use { p ->
            val coordinates = JSONArray()
            points.forEach { point -> val pt = p.mapDeviceCoordsToPage(0, 0, 10000, 10000, 0, (point.x * 10000).toInt(), (point.y * 10000).toInt()); coordinates.put(JSONArray(listOf(pt.x, pt.y))) }
            JSONObject().put("page", page).put("points", coordinates).put("width", width * p.getPageWidthPoint()).toString()
        }
    }
    @Synchronized fun searchPage(page: Int, query: String): List<ReaderSearchResult> {
        ensureOpen()
        return document.openPage(page)!!.use { p -> p.openTextPage().use { text ->
            val results = mutableListOf<ReaderSearchResult>()
            text.findStart(query, emptySet(), 0)?.use { find ->
                while (results.size < 50 && find.findNext()) {
                    val index = find.getSchResultIndex(); val count = find.getSchCount()
                    val rects = JSONArray()
                    for (r in 0 until text.textPageCountRects(index, count)) text.textPageGetRect(r)?.let { rects.put(JSONArray(listOf(it.left, it.top, it.right, it.bottom))) }
                    val start = (index - 50).coerceAtLeast(0)
                    val end = index + count; val rest = (text.textPageCountChars() - end).coerceAtLeast(0)
                    fun words(from: Int, length: Int) = if (length > 0) text.textPageGetText(from, length).orEmpty() else ""
                    results += searchLine(words(start, index - start), words(index, count), words(end, min(70, rest)), JSONObject().put("page", page).put("rects", rects).toString(), page,
                        cutBefore = start > 0, cutAfter = rest > 70)
                }
            }
            results
        } }
    }
    @Synchronized override fun close() { if (!closed) { closed = true; PdfPageCache.sharp.clearOwner(cacheOwner); images.close(); try { document.close() } finally { descriptor.close() } } }
    companion object { private val nextCacheOwner = java.util.concurrent.atomic.AtomicLong() }
}

/** How long a zoomed page must stand still before the part on screen is drawn at its real size. */
private const val DETAIL_WAIT_MS = 90L

/** Bounded bitmap rendering off the main thread, with page-space selection and stylus strokes. */
internal class PdfPageReaderView(context: Context) : View(context), PenPage {
    var session: PdfReaderSession? = null
    var page = 0
    var tool = "Read"
    var chromeVisible = false
    var inkColor: Int = 0xFF303030.toInt()
    var inkWidth: Float = .003f
    /** Active notebook brush for new strokes; null keeps the plain [inkColor]/[inkWidth] polyline pen. Eraser styles are ignored. */
    var brush: BrushStyle? = null
    var onSelection: (PdfSelection?) -> Unit = {}
    /** A handle was let go: the same passage, longer or shorter. */
    var onSelectionMoved: (PdfSelection) -> Unit = { onSelection(it) }
    /** A tap on a marked passage while reading; false leaves the tap to the page. */
    /** A tap on a mark, or on the bubble of its note. */
    var onMarkTap: (ReaderAnnotation, note: Boolean) -> Boolean = { _, _ -> false }
    /** Covered passages that are being shown. */
    var openCovers: Set<String> = emptySet()
        set(value) { if (field != value) { field = value; highlightLayer.forget(); markLayer.forget(); invalidate() } }
    var onSelectionBounds: (anchor: String, boundsInWindow: RectF) -> Unit = { _, _ -> }
    var onInk: (String) -> Unit = {}
    var onPageTurn: (forward: Boolean) -> Unit = {}
    /** The crop a page will have once shown (the manual crop, or its trimmed content with Fit Screen / Fit Width; null: the whole page). */
    var cropFor: suspend (Int) -> RectF? = { null }
    private var neighboursJob: Job? = null
    private var lastPrerendered = -1
    private var turnDirection = 1
    /**
     * Single-page reading: two pages ahead and one behind (in the direction of the last turn) are rendered ahead, at the width their view will ask for, so a
     * swipe finds them in the cache and shows them at once instead of a white page. One at a time (a new page cancels the rest),
     * nearest first, and only while memory allows.
     */
    private fun prerenderNeighbours() {
        val current = session ?: return
        neighboursJob?.cancel()
        if (documentZoom || scrolling || width <= 0 || height <= 0) return
        val index = page
        if (lastPrerendered >= 0 && index != lastPrerendered) turnDirection = if (current.order.of(index) > current.order.of(lastPrerendered)) 1 else -1
        lastPrerendered = index
        val adjustments = imageAdjustments
        // Two pages ahead and one behind, in the direction of the last turn (as the scrolling list does).
        val order = listOf(turnDirection, 2 * turnDirection, -turnDirection).mapNotNull { current.order.next(index, it) }
        neighboursJob = scope.launch {
            current.retainAdjustments(adjustments)
            // Only as many pages as the cache holds together with this one: a page wider than usual (Fit Width) weighs about 12 MB,
            // and preloading more would push out the pages being preloaded, so they would be lost after a turn or two.
            val own = bitmap?.allocationByteCount?.toLong() ?: 0L
            var budget = PdfPageCache.sharp.maxBytes - own
            for (next in order) {
                ensureActive()
                if (!PdfPageCache.memoryAllows(context)) return@launch
                try {
                    val ratio = current.knownAspect(next) ?: withContext(Dispatchers.IO) { current.aspect(next) }
                    val box = cropFor(next) ?: RectF(0f, 0f, 1f, 1f)
                    val visible = pdfVisibleWidth(width.toFloat(), roomFor(box), inset, ratio, box.width(), box.height(), fitWidth, zoom)
                    val key = pdfRenderKeyWidth(pdfPageWidth(visible, box.width()))
                    val cost = key.toLong() * (key / ratio).toLong() * 4
                    if (cost > budget) return@launch
                    budget -= cost
                    if (current.cachedSharp(next, key, adjustments) == null) withContext(Dispatchers.IO) { current.renderAdjusted(next, key, adjustments) }
                    // A dark page also waits for where its pictures are.
                    if (darkImages && current.knownImageRegions(next) == null) withContext(Dispatchers.IO) { current.imageRegions(next) }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: OutOfMemoryError) { PdfPageCache.clearAll(); return@launch }
                catch (error: Exception) { /* the page reports its own failure when it shows */ }
            }
        }
    }
    var onPageTap: (x: Float, y: Float, width: Float, height: Float) -> Boolean = { _, _, _, _ -> false }
    var gestures = ReaderGesturePreferences()
    /** Off: only a pen writes or erases; a finger (or a resting palm) scrolls and zooms instead. Shared with notebooks. */
    var fingerDrawing = true
    /** A pen touched the page (see [FingerDrawing.penUsed]). */
    var onPenDown: () -> Unit = {}
    /** What the pen's buttons do: holding to erase is applied to the stroke here, clicks go to [onPenButton]. */
    var penButtons = PenButtonSettings()
    var onPenButton: (PenClickAction) -> Unit = {}
    /** The chosen eraser (not a held pen button) was lifted after erasing over the page. */
    var onEraseFinished: () -> Unit = {}
    private val penButtonTracker = PenButtonTracker()
    /**
     * Moves the pages by a pen pan (a button held for Pan): set by the continuous list, whose own scrolling is off while a pen
     * is picked. Null on a single page, which pans itself.
     */
    var onPenPan: ((dx: Float, dy: Float) -> Unit)? = null
    private var penPanning = false
    private var penPanLast = PointF()
    private var hoverErasing = false
    private fun penPanTo(x: Float, y: Float) {
        val dx = x - penPanLast.x; val dy = y - penPanLast.y
        penPanLast.set(x, y)
        onPenPan?.invoke(dx, dy) ?: run { panX += dx; panY += dy; clampPan(); invalidate() }
    }
    var onShowControls: () -> Unit = {}
    /** A short finger tap in the middle of the page while a pen or the eraser is active: shows or hides the drawing bar. */
    var onDrawingTap: () -> Unit = {}
    /** A stroke is under way: more than a dot or the start of a tap. */
    var onWriting: () -> Unit = {}
    private var writingTold = false
    /** When the last stroke ended: a tap right after one is the dot of an "i", written with a finger. */
    private var strokeEndedAt = 0L
    /** When false, a short finger tap while writing stays ink (a dot) instead of toggling the drawing bar. */
    var drawingTapToggles = false
    var onError: (String) -> Unit = {}
    var annotations: List<ReaderAnnotation> = emptyList()
    /** [stroke] is set for notebook-brush ink and drawn by [NotebookRenderer]; legacy ink keeps the polyline. */
    private data class Projection(val annotation: ReaderAnnotation, val groups: List<List<PointF>>, val inkWidth: Float, val stroke: InkStroke? = null)
    private var projections: List<Projection> = emptyList()
    /**
     * A finished stroke stays on screen from the moment the pen lifts until its saved copy has been projected, so the
     * ink never disappears and reappears (the "re-render" flash) while it is written to the database.
     */
    private class PendingInk(val projection: Projection) { var anchor: String? = null }
    private val pendingInk = mutableListOf<PendingInk>()
    /** Marks already projected on this page, so a new stroke projects only itself instead of every mark again. */
    private var projectionCache: Map<ReaderAnnotation, Projection> = emptyMap()
    /**
     * The finished marks flattened into one image while a stroke is written. Redrawing every brush stroke on each pen
     * move made a page slower with every stroke, until writing lagged and strokes broke into dots.
     */
    private val highlightLayer = MarksLayer { canvas, b -> projections.forEach { if (it.highlights) drawMark(canvas, it, b) } }
    private val markLayer = MarksLayer { canvas, b -> projections.forEach { if (!it.highlights) drawMark(canvas, it, b) }; projections.forEach { drawNote(canvas, it, b) } }
    /** False while Fit Screen/Fit Width trims blank margins: the trim only places the page, ink still shows anywhere on it. */
    private var clipToCrop = true
    private val pageBounds = RectF()
    private val annotationBounds = RectF()
    private val drawPath = Path()
    private var textLines: List<PdfTextLine> = emptyList()
    private val accessibility = object : androidx.customview.widget.ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = textLines.indices.firstOrNull { lineBounds(it).contains(x.toInt(),y.toInt()) } ?: INVALID_ID
        override fun getVisibleVirtualViews(ids: MutableList<Int>) { textLines.indices.filterTo(ids) { Rect.intersects(lineBounds(it),Rect(0,0,width,height)) } }
        override fun onPopulateNodeForVirtualView(id: Int,node: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) {
            val line = textLines.getOrNull(id)
            node.text = line?.selection?.text ?: "PDF text"
            node.className = "android.widget.TextView"
            node.setBoundsInParent(if(line != null)lineBounds(id) else Rect(0,0,1,1))
            node.isClickable = true
            node.addAction(androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,"Select passage"))
        }
        override fun onPerformActionForVirtualView(id: Int,action: Int,args: android.os.Bundle?): Boolean {
            if(action != android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)return false
            val line = textLines.getOrNull(id) ?: return false
            onSelection(line.selection);return true
        }
    }
    private fun lineBounds(index: Int): Rect {
        val page = bounds();val r = textLines[index].bounds
        return Rect((page.left+r.left*page.width()).toInt(),(page.top+r.top*page.height()).toInt(),(page.left+r.right*page.width()).toInt().coerceAtLeast(1),(page.top+r.bottom*page.height()).toInt().coerceAtLeast(1))
    }
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var renderJob: Job? = null
    private var projectionJob: Job? = null
    private var bitmap: Bitmap? = null
    private var aspect = .707f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var zoom = 1f
    private var displayZoom = 1f
    private var displayMargin = 0f
    private var displayContrast = 1f
    private var displayBrightness = 0f
    private var imageAdjustments = ReaderImageAdjustments()
    fun setImageAdjustments(value: ReaderImageAdjustments) {
        if (imageAdjustments == value) return
        val pixelsChanged = imageAdjustments.copy(smoothing = value.smoothing) != value
        imageAdjustments = value
        paint.isFilterBitmap = value.smoothing
        if (pixelsChanged) { dropDetail(); scheduleRender(100) }
        invalidate()
    }
    /**
     * The part of the page on screen at its real size, drawn over the page's picture when that has fewer pixels than the
     * screen shows (issue #54). [detailPlace] is where it lies, in parts of the page, so it follows a pan or a pinch until
     * the next one is ready.
     */
    private var detail: Bitmap? = null
    private val detailPlace = RectF()
    private var detailJob: Job? = null
    private val detailBounds = RectF()
    private val detailArea = Rect()
    private val shownArea = Rect()
    // Before each frame, because a page also moves with the list around it, which tells the view nothing.
    private val watchDetail = android.view.ViewTreeObserver.OnPreDrawListener { followDetail(); true }
    private fun dropDetail() { detailJob?.cancel(); detail = null; detailBounds.setEmpty() }
    private fun followDetail() {
        val current = session ?: return
        val whole = bitmap ?: return
        if (width <= 0 || height <= 0) return
        val b = bounds()
        if (b.width() <= whole.width * 1.05f) { if (!detailBounds.isEmpty) dropDetail(); return }
        if (!getLocalVisibleRect(shownArea)) { if (!detailBounds.isEmpty) dropDetail(); return }
        if (b == detailBounds && shownArea == detailArea) return
        detailBounds.set(b); detailArea.set(shownArea)
        detailJob?.cancel()
        val index = page; val adjustments = imageAdjustments
        val pageWidth = b.width().roundToInt(); val pageHeight = b.height().roundToInt()
        val area = Rect(shownArea).apply { offset(-b.left.roundToInt(), -b.top.roundToInt()) }
        if (!area.intersect(0, 0, pageWidth, pageHeight)) return
        detailJob = scope.launch {
            try {
                delay(DETAIL_WAIT_MS)
                val part = withContext(Dispatchers.IO) { current.renderPart(index, pageWidth, pageHeight, area, adjustments) }
                ensureActive()
                detail = part
                detailPlace.set(area.left / pageWidth.toFloat(), area.top / pageHeight.toFloat(), area.right / pageWidth.toFloat(), area.bottom / pageHeight.toFloat())
                invalidate()
            } catch (cancelled: CancellationException) { throw cancelled }
            // The page's own picture still shows, only softer.
            catch (error: Exception) { AppAnalytics.recordError(error, "reader-detail") }
            catch (_: OutOfMemoryError) { detail = null }
        }
    }
    private fun drawPage(canvas: Canvas, whole: Bitmap, b: RectF) {
        canvas.drawBitmap(whole, null, b, paint)
        detail?.let { part ->
            imageRect.set(b.left + detailPlace.left * b.width(), b.top + detailPlace.top * b.height(), b.left + detailPlace.right * b.width(), b.top + detailPlace.bottom * b.height())
            canvas.drawBitmap(part, null, imageRect, paint)
        }
    }
    var onZoomChange: (Float) -> Unit = {}
    var onCrop: (RectF) -> Unit = {}
    /** The zoom that fills the screen with the chosen area, and the same area as a place in the continuous list. */
    var onMarqueeZoom: (Float, ListSpot) -> Unit = { _, _ -> }
    private var cropSelection: RectF? = null
    private var cropHandle = -1
    fun setCropSelection(rect: RectF?) { if (cropSelection != rect) { cropSelection = rect; invalidate() } }
    /** The place the page still has to be moved to once its shape is known. */
    private var landing: Landing? = null
    /** Where this page opened, for when its measured content arrives after it; null once the person has moved it. */
    private var arrival: Landing? = Landing.Top
    var landingFor: (Int) -> Landing = { Landing.Top }
    val shownPage: Int get() = page
    /** The room at the foot of the view under the line with the time and the page. */
    var foot = 0f
        set(value) { if (field != value) { field = value; clampPan(); scheduleRender(); invalidate() } }
    /** Where the reading goes on in the screen shown, as a fraction of the page; and whether a step put the page there. */
    private var readingMark = Float.NaN
    private var settled = true
    /** The page is enlarged and may be taller than the screen, so it is read screen by screen. */
    private val enlarged get() = !documentZoom && !scrolling && (fitWidth || zoom > 1.01f)
    private val inset get() = 24f + dp(displayMargin)
    /** The gap over the first line of a trimmed page; a page with its margins needs none. */
    private val edge get() = if (crop.width() < 1f || crop.height() < 1f) inset / 2 else 0f
    /** The height a page is fitted into: a trimmed page ends in text, so it stays clear of the line at the foot. */
    private fun roomFor(box: RectF?) = if (!documentZoom && box != null && (box.width() < 1f || box.height() < 1f)) height - foot else height.toFloat()
    /** The lines of the page: those of its text, or of its picture when it is a scan. */
    private suspend fun findLines(shown: Bitmap) {
        lineSpans = if (textLines.isNotEmpty()) textLines.map { LineSpan(it.bounds.top, it.bounds.bottom) } else {
            val paper = matte; val box = RectF(crop)
            withContext(Dispatchers.Default) { linesOfInk(inkRows(shown, paper, box)) }
        }
    }
    private fun screens(b: RectF) = ScreenSteps(crop.top, crop.bottom, (height - foot - 2 * edge) / b.height(), lineSpans)
    private var lineSpans = emptyList<LineSpan>()
    /** The part of the page at the top of the screen when it was last drawn. */
    private var shownTop = Float.NaN

    /** Shows the next screen of this page, or the one before; false when there is none. */
    fun step(forward: Boolean): Boolean {
        // The shape is enough: a quick tap on a page still being drawn must not skip the rest of it.
        if (!enlarged || session?.knownAspect(page) == null || height <= 0) return false
        val b = bounds(); val h = b.height()
        val top = ((edge - b.top) / h).coerceIn(crop.top, crop.bottom)
        val next = screens(b).let { if (forward) it.forward(top) else it.back(top) } ?: return false
        arrival = null
        moveTo(Landing(next.top)); readingMark = next.mark; settled = true
        invalidate(); accessibility.invalidateRoot()
        return true
    }
    /** Brings the line at [y] in sight, if it is not. */
    fun reveal(y: Float) {
        // Kept until the page has its final shape: its measured content may arrive after this.
        val place = Landing.show(y); arrival = place
        if (!enlarged || height <= 0) return
        if (landing != null || bitmap == null) { landing = place; moveTo(place); return }
        val b = bounds(); val at = b.top + y * b.height()
        val end = screens(b).forward((edge - b.top) / b.height())?.mark ?: 1f
        if (at >= edge && at <= height - foot - dp(12f) && y < end - .002f) return
        moveTo(place); readingMark = Float.NaN; settled = true; invalidate()
    }
    private fun moveTo(place: Landing) {
        panY = 0f
        val b = bounds()
        panY = edge + place.inset * (height - foot) - place.at * b.height() - b.top
        clampPan()
    }
    /** The person moved the page by hand: nothing is covered or marked until the next step. */
    private fun unsettle() { arrival = null; if (settled || !readingMark.isNaN()) { settled = false; readingMark = Float.NaN; invalidate() } }
    /**
     * A line that shows only in part waits for the next screen: the page ends above it with a dashed line. On the last
     * screen of a page the dashed line stands where the reading goes on.
     */
    private fun drawScreenEnd(canvas: Canvas, b: RectF) {
        if (tool != "Read" || !enlarged || !settled || bitmap == null || selecting || draggingHandle >= 0 || selectionHandles().isNotEmpty()) return
        val top = (edge - b.top) / b.height(); val foot = height - foot
        val steps = screens(b); val end = steps.forward(top)?.let { (b.top + it.mark * b.height()).coerceAtMost(foot + minOf(dp(8f), this.foot)) }
        val start = steps.firstWhole(top)?.let { b.top + it * b.height() }
        partPaint.strokeWidth = dp(1f)
        if (partPaint.pathEffect == null) partPaint.pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
        paint.style = Paint.Style.FILL; paint.color = matte; paint.colorFilter = pageFilter
        if (start != null) canvas.drawRect(0f, 0f, width.toFloat(), start, paint)
        if (end != null) {
            canvas.drawRect(0f, end, width.toFloat(), height.toFloat(), paint)
            canvas.drawLine(0f, end, width.toFloat(), end, partPaint)
        }
        paint.colorFilter = null
        if (!readingMark.isNaN()) {
            val y = b.top + readingMark * b.height()
            if (y > edge + foot * .06f && y < (end ?: foot) - dp(8f)) canvas.drawLine(0f, y, width.toFloat(), y, partPaint)
        }
    }
    private var topAligned = false
    private var fitWidth = false
    private var crop = RectF(0f, 0f, 1f, 1f)
    private var enhancement = 0f
    private var scrolling = false
    private var rtl = false
    /**
     * Continuous scroll: one zoom for the whole book (issue #13). The reader makes this view [documentBaseHeight] × zoom
     * tall, so the page never moves vertically inside it: a pinch reports the vertical shift through [onDocumentZoom]
     * and the page list scrolls by it, and vertical drags are left to the list.
     */
    var documentZoom = false
    /** With Straight highlighter on (shared with notebooks), a nearly straight highlighter mark becomes a straight line with round ends. */
    var straightHighlighter = false
    private var documentBaseHeight = 0f
    /** (zoom, horizontal pan, vertical shift in px: negative moves the content up) while a pinch runs. */
    var onDocumentZoom: (Float, Float, Float) -> Unit = { _, _, _ -> }
    /** Applies the book's shared zoom and horizontal pan; [baseHeight] is this page's height at 100 %. */
    fun applyDocumentViewport(zoom: Float, x: Float, baseHeight: Float) {
        if (scaleDetector.isInProgress) return
        if (zoom == this.zoom && x == panX && baseHeight == documentBaseHeight && panY == 0f) return
        this.zoom = zoom; panX = x; panY = 0f; documentBaseHeight = baseHeight
        clampPan(); invalidate()
    }
    fun setLayout(widthFit: Boolean, rect: RectF?, textEnhancement: Float, continuous: Boolean, rightToLeft: Boolean, alignTop: Boolean = false, clipCrop: Boolean = true) {
        val next = rect ?: RectF(0f, 0f, 1f, 1f)
        val changed = fitWidth != widthFit || crop != next || topAligned != alignTop
        if (clipToCrop != clipCrop) { clipToCrop = clipCrop; invalidate() }
        topAligned = alignTop; fitWidth = widthFit; crop.set(next); scrolling = continuous; rtl = rightToLeft
        if (enhancement != textEnhancement) { enhancement = textEnhancement; updateFilter() }
        if (changed) {
            // A page zoomed in keeps its sideways place when it turns; a change of layout starts over.
            if (arrival == null) { arrival = Landing.Top; panX = 0f }
            landing = arrival; panY = 0f; settled = true; readingMark = Float.NaN; scheduleRender(); invalidate()
        }
    }
    private fun updateFilter() {
        pageFilter = readerPageColorFilter(displayContrast, displayBrightness, enhancement, nightPages, sepiaPages)
        imageFilter = if (darkImages) readerPageColorFilter(displayContrast, displayBrightness, enhancement) else null
        invalidate()
    }
    /** Dark pages: the page is drawn inverted with its hues kept (display only); see [readerPageColorFilter]. */
    var nightPages = false
        set(value) { if (field != value) { field = value; updateFilter(); loadImageRegions() } }
    /** White paper shown as sepia. */
    var sepiaPages = false
        set(value) { if (field != value) { field = value; updateFilter() } }
    /** The page is read by parts: a dashed line stands around the one being read ([crop]), whose neighbours show beside it. */
    var partOutline = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private val partPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.GRAY }
    private var pageFilter: ColorMatrixColorFilter? = null
    /** Dark pages with picture colours kept (issue #31): pictures are drawn again over the page through this filter, without the inversion. */
    private var imageFilter: ColorMatrixColorFilter? = null
    var keepImageColours = false
        set(value) {
            if (field == value) return
            field = value
            if (value) com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context.applicationContext)
            updateFilter(); loadImageRegions()
        }
    private val darkImages get() = nightPages && keepImageColours
    private var imageRegions: List<RectF> = emptyList()
    private var imageRegionsJob: Job? = null
    private val imagePath = Path()
    private val imageRect = RectF()
    private fun loadImageRegions() {
        val current = session ?: return
        if (!darkImages) return
        val index = page
        current.knownImageRegions(index)?.let { if (imageRegions !== it) { imageRegions = it; invalidate() }; return }
        imageRegionsJob?.cancel()
        imageRegionsJob = scope.launch {
            val found = withContext(Dispatchers.IO) { current.imageRegions(index) }
            if (session === current && page == index) { imageRegions = found; invalidate() }
        }
    }
    /** The colour at the page's corners, when they agree: the paper of a page that is not pure white. */
    private var matte = Color.WHITE
    private fun pageMatte(page: Bitmap): Int {
        val inset = 2.coerceAtMost(page.width / 4).coerceAtMost(page.height / 4)
        val corners = intArrayOf(page.getPixel(inset, inset), page.getPixel(page.width - 1 - inset, inset), page.getPixel(inset, page.height - 1 - inset), page.getPixel(page.width - 1 - inset, page.height - 1 - inset))
        val first = corners[0]
        val agree = corners.all { c -> (0..2).all { shift -> kotlin.math.abs(((c shr (shift * 8)) and 255) - ((first shr (shift * 8)) and 255)) <= 6 } }
        return if (agree && (first ushr 24) == 255) first else Color.WHITE
    }
    fun setDisplay(scale: Float, margin: Float, contrast: Float, brightness: Float) {
        if (documentZoom) { if (displayZoom != scale) { displayZoom = scale; scheduleRender() } }
        else if (displayZoom != scale) {
            // The buttons enlarge the page around the line at the top of the screen, so the reading place stays.
            if (width > 0 && bitmap != null) landing = Landing((edge - bounds().top) / bounds().height()) else landing = arrival
            displayZoom = scale; zoom = scale; panX = 0f; panY = 0f; settled = true; readingMark = Float.NaN; scheduleRender(); invalidate()
        }
        if (displayMargin != margin) { displayMargin = margin; invalidate() }
        if (displayContrast != contrast || displayBrightness != brightness) {
            displayContrast = contrast; displayBrightness = brightness
            updateFilter()
        }
    }
    /** The kind of eraser, and how wide it is on the screen in pixels. */
    var eraserMode = EraserMode.Stroke
    var eraserWidth = 0f
    /** The ink a gesture of the eraser took, and the pieces it left. */
    var onInkErased: (removed: List<ReaderAnnotation>, left: List<ReaderAnnotation>) -> Unit = { _, _ -> }
    private val eraser = ReaderInkEraser()
    /** The marks as they are saved; [projections] shows them as the eraser leaves them. */
    private var placed: List<Projection> = emptyList()
    /** Erased but still among [annotations] until the change is written, and pieces that are not there yet. */
    private val erasedMarks = HashSet<String>()
    private var newPieces: List<Projection> = emptyList()
    private fun inkOf(mark: Projection) = mark.stroke ?: ReaderInkEraser.plain(mark.annotation, mark.groups.firstOrNull().orEmpty(), mark.inkWidth, aspect)
    private fun pieceOf(mark: Projection, piece: InkStroke, whole: InkStroke, anchor: String = ""): Projection = Projection(
        mark.annotation.copy(id = piece.id, anchor = anchor), listOf(piece.points.map { PointF(it.x, it.y / ReaderInk.strokeY(1f, aspect)) }), mark.inkWidth,
        if (mark.stroke == null) null else ReaderInkEraser.timed(piece, whole))
    @androidx.annotation.VisibleForTesting internal fun showsMarks() = bitmap != null && placed.isNotEmpty()
    private fun showErased() {
        projections = placed.flatMap { mark -> eraser.cuts[mark.annotation.id]?.let { cut -> cut.pieces.map { pieceOf(mark, it, cut.whole) } } ?: listOf(mark) }
        invalidate()
    }
    private fun eraseAt(x: Float, y: Float) {
        val b = bounds()
        if (b.isEmpty) return
        val height = ReaderInk.strokeHeight(b.width())
        val to = Offset((x - b.left) / b.width(), (y - b.top) / height)
        if (eraserMode == EraserMode.Lasso) { eraser.loop += to; invalidate(); return }
        val radius = if (eraserWidth > 0f) eraserWidth / 2f else dp(16f)
        var changed = false
        for (mark in placed) if (mark.annotation.kind == AnnotationKind.INK && mark.groups.firstOrNull().orEmpty().size > 1)
            if (eraser.sweep(mark.annotation, to, radius, b.width(), height, eraserMode == EraserMode.Stroke) { inkOf(mark) }) changed = true
        eraser.moved(to)
        if (changed) showErased() else invalidate()
    }
    /** The gesture ended: what it changed is told once, so Undo takes it back as one step. */
    private fun finishErasing(cancelled: Boolean = false) {
        if (eraser.last == null && eraser.loop.isEmpty() && eraser.cuts.isEmpty()) return
        if (cancelled || eraser.loop.isEmpty()) eraser.loop.clear() else eraser.closeLoop(placed.filter { it.annotation.kind == AnnotationKind.INK && it.groups.firstOrNull().orEmpty().size > 1 }.map { it.annotation to inkOf(it) })
        val cuts = eraser.cuts.toMap()
        eraser.clear(); invalidate()
        if (cuts.isEmpty()) return
        val left = mutableListOf<Projection>()
        placed = placed.flatMap { mark -> cuts[mark.annotation.id]?.let { cut ->
            cut.pieces.map { pieceOf(mark, it, cut.whole, ReaderInkEraser.anchor(mark.annotation.anchor, it)) }.also { left += it } } ?: listOf(mark) }
        projections = placed
        // Known already, so their saved copies show without being read again.
        projectionCache = projectionCache + left.associateBy { it.annotation }
        erasedMarks += cuts.keys
        newPieces = newPieces.filter { it.annotation.id !in cuts } + left
        onInkErased(cuts.values.map { it.mark }, left.map { it.annotation })
    }
    private var panX = 0f
    private var panY = 0f
    private var previous = PointF()
    private var start = PointF()
    private var gestureStartX = 0f
    private var gestureStartY = 0f
    private var downAt = 0L
    private var selecting = false
    private var selectionJob: Job? = null
    private var preview: PdfSelection? = null
    private var previewGroups: List<List<PointF>> = emptyList()
    private var selectionFrom = PointF()
    private var selectionTo = PointF()
    private var draggingHandle = -1
    /** Set when a gesture must run as another tool for its whole length (for example a stylus grabbing a selection handle). */
    private var gestureToolOverride: String? = null
    // While a pen or the eraser is active, one finger writes, so two fingers swiping sideways turn the page.
    private var twoFingerTurn = false
    private var twoFingerX = 0f
    private var twoFingerY = 0f
    private val longPress = Runnable {
        if (drawing && tool == "Read") {
            selecting = true; preview = null; previewGroups = emptyList()
            parent?.requestDisallowInterceptTouchEvent(true)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            updateSelection(start, start)
        }
    }
    private fun updateSelection(from: PointF, to: PointF, publish: Boolean = false, moved: Boolean = false) {
        val current = session ?: return
        val index = page
        selectionAsked = SelectionAsk(from, to, publish, moved)
        // A drag asks faster than the page answers. The answer being worked out is always shown and then only the newest
        // question is taken: starting over at each move showed nothing until the finger stood still.
        if (selectionJob?.isActive == true) return
        selectionJob = scope.launch {
            while (true) {
                val ask = selectionAsked ?: break
                selectionAsked = null
                try {
                    val result = withContext(Dispatchers.IO) {
                        val selection = current.select(index, ask.from, ask.to)
                        selection to selection?.let { current.project(index, it.anchor) }.orEmpty()
                    }
                    // Over a part without words the selection stays as it was.
                    if (result.first != null && result.first != preview) { preview = result.first; previewGroups = result.second; invalidate() }
                    selectionFrom = ask.from; selectionTo = ask.to
                    if (ask.publish) { val now = preview; if (!ask.moved) onSelection(now) else if (now != null) onSelectionMoved(now) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    onError(error.userMessage(resources, R.string.error_reader_select_text))
                }
            }
        }
    }
    private class SelectionAsk(val from: PointF, val to: PointF, val publish: Boolean, val moved: Boolean)
    private var selectionAsked: SelectionAsk? = null
    private fun dropSelectionJob() { selectionAsked = null; selectionJob?.cancel(); selectionJob = null }
    /** Selection handles are a stem plus a large dot below the text, so they are easy to see and grab with a finger or stylus. */
    private val handleDrop get() = dp(16f)
    private val handleRadius get() = dp(10f)
    private fun selectionHandles(): List<PointF> {
        val groups = if (selecting || draggingHandle >= 0) previewGroups else projections.firstOrNull { it.annotation.id == "selection" }?.groups.orEmpty()
        if (groups.isEmpty()) return emptyList()
        val b = bounds()
        val first = groups.first(); val last = groups.last()
        return listOf(PointF(b.left + first.minOf { it.x } * b.width(), b.top + first.maxOf { it.y } * b.height()),
            PointF(b.left + last.maxOf { it.x } * b.width(), b.top + last.maxOf { it.y } * b.height()))
    }
    private val windowLocation = IntArray(2)
    private val reportedSelectionBounds = RectF()
    private var reportedSelectionAnchor: String? = null
    private fun reportSelectionBounds() {
        val selection = projections.firstOrNull { it.annotation.id == "selection" } ?: return
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        for (group in selection.groups) for (point in group) {
            minX = minOf(minX, point.x); minY = minOf(minY, point.y)
            maxX = maxOf(maxX, point.x); maxY = maxOf(maxY, point.y)
        }
        if (!minX.isFinite()) return
        val page = bounds()
        val left = (page.left + minX * page.width()).coerceIn(0f, width.toFloat())
        val top = (page.top + minY * page.height()).coerceIn(0f, height.toFloat())
        val right = (page.left + maxX * page.width()).coerceIn(0f, width.toFloat())
        val bottom = (page.top + maxY * page.height()).coerceIn(0f, height.toFloat())
        if (right <= left || bottom <= top) return
        getLocationInWindow(windowLocation)
        val windowLeft = left + windowLocation[0]; val windowTop = top + windowLocation[1]
        val windowRight = right + windowLocation[0]; val windowBottom = bottom + windowLocation[1]
        if (reportedSelectionAnchor == selection.annotation.anchor && reportedSelectionBounds.left == windowLeft && reportedSelectionBounds.top == windowTop && reportedSelectionBounds.right == windowRight && reportedSelectionBounds.bottom == windowBottom) return
        reportedSelectionAnchor = selection.annotation.anchor
        reportedSelectionBounds.set(windowLeft, windowTop, windowRight, windowBottom)
        onSelectionBounds(selection.annotation.anchor, RectF(reportedSelectionBounds))
    }
    private var drawing = false
    private var eraseWaiting = false
    /** Set at a touch-down whose position is wrong ([DocumentPenState.displacedDown]); the gesture starts at the next one. */
    private var restartAtMove = false
    private val visible = Rect()
    /** The middle of what is on screen: a page in continuous scroll can be much taller than the screen. */
    /** What shows on screen of this view: all of it, except a page of the continuous scroll, which can be far taller than the screen. */
    private fun shownPart(): Rect {
        if (!documentZoom || !getLocalVisibleRect(visible)) visible.set(0, 0, width, height)
        return visible
    }
    private val origin = IntArray(2)
    /**
     * The tap as [onPageTap] reads it. In the continuous scroll the middle zone belongs to the window, not to each page: measured on a
     * page's own visible part, two neighbours leave a dead band around the join where a middle tap shows nothing.
     */
    private fun pageTap(x: Float, y: Float, shown: Rect): Boolean {
        if (!documentZoom) return onPageTap(x - shown.left, y - shown.top, shown.width().toFloat(), shown.height().toFloat())
        getLocationInWindow(origin)
        return onPageTap(x + origin[0], y + origin[1], rootView.width.toFloat(), rootView.height.toFloat())
    }
    /** A nearly straight highlighter mark as a straight one, points every few pixels so Ink draws it evenly (null when it is not one). */
    private fun straightHighlight(points: List<PointF>, pressures: List<Float>, brush: BrushStyle?): StraightMark? {
        if (!straightHighlighter || brush?.name != "Highlighter" || points.size < 3) return null
        // Points are fractions of the page; straightness and length are judged in pixels, as in a notebook (issue #61).
        val page = bounds(); val wide = page.width(); val tall = page.height()
        if (wide <= 0f || tall <= 0f) return null
        val line = recognizeShape(FloatArray(points.size * 2) { if (it % 2 == 0) points[it / 2].x * wide else points[it / 2].y * tall }, dp(16f))?.takeIf { it.size == 4 } ?: return null
        val steps = (hypot(line[2] - line[0], line[3] - line[1]) / dp(4f)).toInt().coerceIn(1, 400)
        val pressure = pressures.average().toFloat()
        return StraightMark(List(steps + 1) { i -> val f = i / steps.toFloat(); PointF((line[0] + (line[2] - line[0]) * f) / wide, (line[1] + (line[3] - line[1]) * f) / tall) },
            List(steps + 1) { pressure }, List(steps + 1) { it * 4L }, brush)
    }
    private data class StraightMark(val points: List<PointF>, val pressures: List<Float>, val times: List<Long>, val brush: BrushStyle)
    private fun inMiddle(x: Float, y: Float): Boolean {
        shownPart()
        return x in visible.left + visible.width() * .28f..visible.left + visible.width() * .72f &&
            y in visible.top + visible.height() * .28f..visible.top + visible.height() * .72f
    }
    private val stroke = mutableListOf<PointF>()
    private val strokePressures = mutableListOf<Float>()
    private val strokeTimes = mutableListOf<Long>()
    private var strokeBrush: BrushStyle? = null
    private val ink = JetpackInkEngine()
    private fun startStroke(event: MotionEvent) {
        stroke.clear(); strokePressures.clear(); strokeTimes.clear(); ink.clearLive()
        strokeBrush = brush?.takeUnless { it.eraser }
        addStrokePoint(event.x, event.y, event.getPressure(0), 0L, event)
    }
    private fun addStrokePoint(x: Float, y: Float, raw: Float, elapsed: Long, event: MotionEvent) {
        // Ink begins on the page: what the pen touches beside it, on the desk, is no dot on its edge (issue #59).
        if (stroke.isEmpty() && !bounds().contains(x, y)) return
        val point = normalize(x, y)
        val stylus = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS || event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        val active = strokeBrush
        val pressure = if (!stylus || !raw.isFinite()) 1f else active?.mapPressure(raw.coerceIn(0f, 1f)) ?: raw.coerceIn(0f, 1f)
        stroke += point; strokePressures += pressure; strokeTimes += elapsed
        if (active != null) ink.append(InkPoint(point.x, ReaderInk.strokeY(point.y, aspect), pressure, elapsed), active)
    }
    private fun clearStroke() { stroke.clear(); strokePressures.clear(); strokeTimes.clear(); ink.clearLive(); strokeBrush = null }
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            // Shared book zoom: the page list scales itself as one picture (Modifier.documentPinch).
            if (documentZoom) return true
            // Zoom around the fingers: the page point under the focus stays under it.
            val next = (zoom * detector.scaleFactor).coerceIn(1f, 4f)
            val ratio = next / zoom
            val fx = detector.focusX - width / 2f; val fy = detector.focusY - height / 2f
            panX = fx - (fx - panX) * ratio
            panY = fy - (fy - panY) * ratio
            zoom = next; clampPan(); unsettle(); invalidate(); return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) { if (!documentZoom) { displayZoom = zoom; onZoomChange(zoom); scheduleRender() } }
    })
    init {
        contentDescription = "PDF page. Use Select to highlight text, Pen to write, or pinch to zoom."; isFocusable = true
        androidx.core.view.ViewCompat.setAccessibilityDelegate(this,accessibility)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    override fun dispatchHoverEvent(event: MotionEvent): Boolean = accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)
    /** The page just turned away from and where it lay: it stays in sight until the next one is ready, never a blank page. */
    private var leaving: Pair<Bitmap, RectF>? = null
    fun show(session: PdfReaderSession, page: Int, annotations: List<ReaderAnnotation>) {
        val pageChanged = this.session !== session || this.page != page
        if (pageChanged) {
            removeCallbacks(longPress); dropSelectionJob(); selecting = false; draggingHandle = -1; preview = null; previewGroups = emptyList()
            leaving = if (documentZoom || this.session !== session) null else bitmap?.let { it to RectF(bounds()) } ?: leaving
            this.session = session; this.page = page; bitmap = null; dropDetail(); imageRegionsJob?.cancel(); imageRegions = session.knownImageRegions(page) ?: emptyList(); projections = emptyList(); placed = emptyList(); eraser.clear(); erasedMarks.clear(); newPieces = emptyList(); projectionCache = emptyMap(); pendingInk.clear(); textLines = emptyList(); accessibility.invalidateRoot(); clearStroke(); zoom = displayZoom; panY = 0f; lineSpans = emptyList()
            if (zoom <= 1.01f) panX = 0f
            arrival = landingFor(page); landing = arrival; settled = true; readingMark = Float.NaN
            // Where the marks and ink go is worked out at the same time as the page renders, not after it, so they
            // appear together with the page instead of a moment later.
            this.annotations = annotations; updateProjections(); scheduleRender()
        } else if (this.annotations != annotations) { this.annotations = annotations; updateProjections() }
    }
    private fun bounds(): RectF {
        val room = roomFor(crop)
        val fitHeight = if (documentZoom && documentBaseHeight > 0f) documentBaseHeight else room
        // The same function sizes the pages the list preloads (PdfRenderSize.kt), so they are rendered at the width asked for here.
        val visibleWidth = pdfVisibleWidth(width.toFloat(), fitHeight, inset, aspect, crop.width(), crop.height(), fitWidth, zoom)
        val w = pdfPageWidth(visibleWidth, crop.width())
        val h = w / aspect
        val left = (width - visibleWidth) / 2 + panX - crop.left * w
        // In document zoom the page sits where it will once the list has resized this view, so a pinch frame never jumps.
        val boxHeight = if (documentZoom && documentBaseHeight > 0f) documentBaseHeight * zoom else room
        val top = (if (topAligned && h * crop.height() < boxHeight - inset) inset / 2 else (boxHeight - h * crop.height()) / 2) + panY - crop.top * h
        return pageBounds.apply { set(left, top, left + w, top + h) }
    }
    /** Where [area] of this page fills the screen in the continuous list, whose pages are measured from the width. */
    private fun listSpot(area: RectF): ListSpot {
        val base = if (fitWidth) fitWidthSlotHeight(width.toFloat(), inset, aspect, crop.width(), crop.height()) else width / aspect
        fun visible(zoom: Float) = pdfVisibleWidth(width.toFloat(), base, inset, aspect, crop.width(), crop.height(), fitWidth, zoom)
        val whole = pdfPageWidth(visible(1f), crop.width())
        val zoom = min(width / (area.width() * whole), height / (area.height() * whole / aspect)).coerceIn(.1f, PdfScrollZoom.LARGEST)
        val shown = visible(zoom); val w = pdfPageWidth(shown, crop.width()); val h = w / aspect; val slot = base * zoom
        val top = (if (topAligned && h * crop.height() < slot - inset) inset / 2 else (slot - h * crop.height()) / 2) - crop.top * h
        return ListSpot(zoom, shown / 2 + (crop.left - area.centerX()) * w, (top + area.centerY() * h - height / 2f).toInt())
    }
    /** Keeps a zoomed page covering the view: it can be panned to its edges, never off screen. */
    private fun clampPan() {
        val saved = zoom; val pannedX = panX; val pannedY = panY
        panX = 0f; panY = 0f
        val b = bounds()
        val limitX = ((b.width() * crop.width() - width) / 2f).coerceAtLeast(0f)
        zoom = saved; panX = pannedX.coerceIn(-limitX, limitX)
        // The page's first line stops at the top of the screen and its last one above the line at the foot.
        val content = b.height() * crop.height(); val rest = b.top + crop.top * b.height()
        val highest = height - foot - edge - content
        panY = if (documentZoom || !enlarged || highest >= edge) 0f else pannedY.coerceIn(highest - rest, edge - rest)
    }
    private fun normalize(x: Float, y: Float): PointF { val b = bounds(); return PointF(((x - b.left) / b.width()).coerceIn(0f, 1f), ((y - b.top) / b.height()).coerceIn(0f, 1f)) }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // In document zoom the size follows every pinch frame: render once it settles.
        if (documentZoom) { clampPan(); scheduleRender(debounceMillis = 150); return }
        // The reading place stays when the room changes (a bar over the page, split screen, a turned device).
        if (oldh > 0 && bitmap != null && !shownTop.isNaN() && enlarged && arrival == null) landing = Landing(shownTop) else landing = arrival ?: Landing.Top
        settled = true; readingMark = Float.NaN
        clampPan(); scheduleRender()
    }
    private var arranging = false
    private var renderAsked = false
    /** The place of the page is not known yet (its content is being measured): nothing is rendered for a size that is wrong. */
    private var unmeasured = false
    /**
     * Shows a page together with its layout: [block] sets all of it and the picture is asked for once, at the end. Asking after
     * each step looked for the new page at the size of the last one, so a page prepared ahead was not found, a blank one
     * showed, and a picture nobody needed was rendered and pushed the prepared ones out of the cache.
     */
    fun arrange(block: () -> Unit, measured: () -> Boolean) {
        arranging = true
        try { block() } finally { arranging = false }
        val waited = unmeasured; unmeasured = !measured()
        if (!unmeasured && (renderAsked || waited)) scheduleRender()
    }
    private fun scheduleRender(debounceMillis: Long = 0) {
        if (arranging || unmeasured) { renderJob?.cancel(); renderAsked = true; return }
        renderAsked = false
        val current = session ?: return
        if (width <= 0 || height <= 0) return
        val index = page
        val adjustments = imageAdjustments
        renderJob?.cancel()
        // The scope is Main.immediate: everything up to the first real suspension runs now, so a page the caches already hold is set before this returns.
        renderJob = scope.launch {
            try {
                if (debounceMillis > 0) delay(debounceMillis)
                val ratio = current.knownAspect(index) ?: withContext(Dispatchers.IO) { current.aspect(index) }
                aspect = ratio
                landing?.let { landing = null; if (!documentZoom) moveTo(it) }
                val target = pdfRenderKeyWidth(bounds().width())
                var rendered = current.cachedSharp(index, target, adjustments)
                if (rendered == null) {
                    (if (bitmap != null) PdfPageStats.sharp else PdfPageStats.blank).incrementAndGet()
                    rendered = withContext(Dispatchers.IO) { current.renderAdjusted(index, target, adjustments) }
                } else if (bitmap == null) PdfPageStats.sharp.incrementAndGet()
                // The page and its marks appear together: wait for this page's marks (usually ready by now) before showing it.
                // Only a page with marks waits for them; one without shows the moment its bitmap is known.
                if (annotations.any { it.page == index }) projectionJob?.join()
                // With picture colours kept, the page waits for where its pictures are, so they never flash inverted.
                if (darkImages) imageRegions = current.knownImageRegions(index) ?: withContext(Dispatchers.IO) { current.imageRegions(index) }
                ensureActive(); bitmap = rendered; leaving = null; matte = pageMatte(rendered); invalidate()
                prerenderNeighbours()
                textLines = withContext(Dispatchers.IO) { current.textLines(index) }
                if (enlarged) { findLines(rendered); invalidate() }
                contentDescription = "PDF page ${current.order.of(index)+1}. ${if(textLines.isEmpty()) "Scanned page. Use Recognize text to enable highlighting." else "${textLines.size} text passages. Select a passage to annotate."}"
                accessibility.invalidateRoot()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { leaving = null; invalidate(); onError(error.userMessage(resources, R.string.error_reader_render_page)) }
            catch (error: OutOfMemoryError) {
                // A page too big for this device's memory must not close the reader (and, with a saved zoom, every reopen).
                bitmap = null; leaving = null; invalidate(); PdfPageCache.clearAll()
                AppAnalytics.recordError(error, "reader-page")
                onError(resources.getString(R.string.error_reader_page_memory))
            }
        }
    }
    private fun updateProjections() {
        val current = session ?: return
        val index = page; val records = annotations.filter { it.page == index }
        val known = projectionCache
        projectionJob?.cancel()
        projectionJob = scope.launch {
            try {
                val next = withContext(Dispatchers.IO) {
                    // Only marks not projected yet are parsed and projected: a new stroke no longer re-reads every stroke's anchor.
                    val missing = records.filter { it !in known }
                    val ratio by lazy { current.aspect(index) }
                    val placed = current.projectAll(index, missing.map { it.anchor })
                    val fresh = missing.mapIndexed { at, record ->
                        val json = JSONObject(record.anchor); val groups = placed[at]
                        val brushStroke = if (record.kind == AnnotationKind.INK && ReaderInk.isBrush(json)) ReaderInk.toInkStroke(record.id, json, record.color, groups.firstOrNull().orEmpty(), ratio) else null
                        brushStroke?.let { ink.prepare(it) }
                        record to Projection(record, groups, ReaderInk.normalizedWidth(json), brushStroke)
                    }.toMap()
                    records.associateWith { known[it] ?: fresh.getValue(it) }
                }
                projectionCache = next
                val ids = records.mapTo(HashSet()) { it.id }
                placed = records.mapNotNull { if (it.id in erasedMarks) null else next.getValue(it) } + newPieces.filter { it.annotation.id !in ids }
                // Once a change is written nothing has to be remembered of it.
                erasedMarks.retainAll(ids); newPieces = newPieces.filter { it.annotation.id !in ids }
                showErased()
                pendingInk.removeAll { pending -> pending.anchor?.let { saved -> records.any { it.anchor == saved } } == true }
                invalidate() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { onError(error.userMessage(resources, R.string.error_reader_annotations)) }
        }
    }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.rgb(47, 122, 104) }
    /** The loop of the lasso eraser, or how much of the page the others take. */
    private fun drawEraser(canvas: Canvas, b: RectF) {
        if (eraser.loop.isEmpty() && eraser.last == null) return
        val height = ReaderInk.strokeHeight(b.width())
        eraserPaint.strokeWidth = dp(1.5f)
        if (eraser.loop.isNotEmpty()) {
            eraserPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(6f), dp(4f)), 0f)
            val path = android.graphics.Path()
            eraser.loop.forEachIndexed { index, p -> val x = b.left + p.x * b.width(); val y = b.top + p.y * height; if (index == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            canvas.drawPath(path, eraserPaint)
        } else eraser.last?.let {
            eraserPaint.pathEffect = null
            canvas.drawCircle(b.left + it.x * b.width(), b.top + it.y * height, if (eraserWidth > 0f) eraserWidth / 2f else dp(16f), eraserPaint)
        }
    }
    private fun clipPage(canvas: Canvas, b: RectF) {
        if (clipToCrop) canvas.clipRect(b.left + crop.left * b.width(), b.top + crop.top * b.height(), b.left + crop.right * b.width(), b.top + crop.bottom * b.height())
        else canvas.clipRect(b)
    }
    /**
     * Some of the finished marks as one image of the part of the page on screen, rebuilt only when the marks, the page position
     * or that part change. In continuous scroll a zoomed page is far taller than the screen, so never the whole view.
     */
    private inner class MarksLayer(private val marks: (Canvas, RectF) -> Unit) {
        private var image: Bitmap? = null
        private var shown: List<Projection>? = null
        private val place = RectF()
        private val area = Rect()
        fun forget() { shown = null }
        fun release() { image?.recycle(); image = null; shown = null }
        fun draw(canvas: Canvas, b: RectF) { image(b)?.let { canvas.drawBitmap(it, area.left.toFloat(), area.top.toFloat(), null) } ?: marks(canvas, b) }
        private fun image(b: RectF): Bitmap? {
            if (!getLocalVisibleRect(visible)) visible.set(0, 0, width, height)
            val cached = image
            if (cached != null && shown === projections && place == b && area == visible) return cached
            val layer = cached?.takeIf { it.width == visible.width() && it.height == visible.height() } ?: try {
                release()
                Bitmap.createBitmap(visible.width(), visible.height(), Bitmap.Config.ARGB_8888)
            } catch (_: OutOfMemoryError) { return null }
            layer.eraseColor(Color.TRANSPARENT)
            val target = Canvas(layer); target.translate(-visible.left.toFloat(), -visible.top.toFloat()); clipPage(target, b)
            marks(target, b)
            image = layer; shown = projections; place.set(b); area.set(visible)
            return layer
        }
    }
    /** Highlighter ink and highlighted passages, which tint the page and leave its words as they are. */
    private val Projection.highlights get() = if (stroke != null) stroke.brush == "Highlighter"
        else annotation.kind == AnnotationKind.HIGHLIGHT && annotation.markStyle != MarkStyle.Cover && annotation.markStyle != MarkStyle.Inverse
    private val multiply = if (Build.VERSION.SDK_INT >= 29) Paint().apply { blendMode = android.graphics.BlendMode.MULTIPLY } else null
    /**
     * All highlights, the one being drawn too, under the other marks. They are multiplied with the page, so black words stay
     * black; painted over them, they turned them brown. On a page that shows dark they are painted: multiplied, they would be gone.
     */
    private fun drawHighlights(canvas: Canvas, b: RectF, live: Boolean) {
        val saved = projections.any { it.highlights }; val pending = pendingInk.any { it.projection.highlights }
        if (!saved && !pending && !live) return
        val dark = (androidx.core.graphics.ColorUtils.calculateLuminance(matte or Color.BLACK) < .2) != nightPages
        val layer = if (multiply != null && !dark) canvas.saveLayer(null, multiply) else canvas.save()
        if (saved) { if (stroke.isNotEmpty()) highlightLayer.draw(canvas, b) else projections.forEach { if (it.highlights) drawMark(canvas, it, b) } }
        pendingInk.forEach { if (it.projection.highlights) drawMark(canvas, it.projection, b) }
        if (live) drawLive(canvas, b)
        canvas.restoreToCount(layer)
    }
    /** Same engine as the saved stroke, so the live line already looks final. */
    private fun drawLive(canvas: Canvas, b: RectF) {
        val live = canvas.save(); canvas.translate(b.left, b.top)
        ink.drawLive(canvas, b.width().toInt(), ReaderInk.strokeHeight(b.width()).toInt(), 1f)
        canvas.restoreToCount(live)
    }
    private val recolours = HashMap<Int, android.graphics.ColorMatrixColorFilter>()
    private fun recoloured(paper: Int) = recolours.getOrPut(paper) {
        val words = wordsOn(paper)
        fun row(shift: Int): List<Float> { val from = (words shr shift and 255).toFloat(); val by = ((paper shr shift and 255) - from) / 255f; return listOf(.2126f * by, .7152f * by, .0722f * by, 0f, from) }
        android.graphics.ColorMatrixColorFilter((row(16) + row(8) + row(0) + listOf(0f, 0f, 0f, 1f, 0f)).toFloatArray())
    }
    /** The marked passage at a point of the view or a finger's breadth from it, the nearest first and then the newest. */
    /** Where the bubble of a passage with a note stands: at the end of its last line, never off the page. */
    private fun noteSpot(mark: Projection, b: RectF): PointF? {
        if (mark.annotation.note.isBlank() || mark.annotation.kind != AnnotationKind.HIGHLIGHT && mark.annotation.kind != AnnotationKind.UNDERLINE) return null
        val last = mark.groups.filter { it.isNotEmpty() }.maxByOrNull { points -> points.maxOf { it.y } } ?: return null
        val edge = dp(NOTE_RADIUS + 1)
        return PointF(min(b.left + last.maxOf { it.x } * b.width() + dp(2f), b.right - edge), max(b.top + last.minOf { it.y } * b.height(), b.top + edge))
    }
    private fun noteAt(x: Float, y: Float): ReaderAnnotation? {
        val b = bounds()
        return projections.mapNotNull { mark -> noteSpot(mark, b)?.let { mark.annotation to hypot(it.x - x, it.y - y) } }.minByOrNull { it.second }?.takeIf { it.second <= dp(18f) }?.first
    }
    private fun drawNote(canvas: Canvas, mark: Projection, b: RectF) {
        val spot = noteSpot(mark, b) ?: return
        val words = wordsOn(mark.annotation.color)
        paint.style = Paint.Style.FILL; paint.color = mark.annotation.color or 0xFF000000.toInt(); canvas.drawCircle(spot.x, spot.y, dp(NOTE_RADIUS), paint)
        paint.color = words; for (dot in -1..1) canvas.drawCircle(spot.x + dot * dp(3.6f), spot.y, dp(1.2f), paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1f); canvas.drawCircle(spot.x, spot.y, dp(NOTE_RADIUS), paint); paint.style = Paint.Style.FILL
    }
    private fun markAt(x: Float, y: Float): ReaderAnnotation? {
        val b = bounds()
        return projections.filter { it.annotation.id != "selection" && it.annotation.id != "read-aloud" && (it.annotation.kind == AnnotationKind.HIGHLIGHT || it.annotation.kind == AnnotationKind.UNDERLINE) }.asReversed()
            .map { mark -> mark to (mark.groups.minOfOrNull { points ->
                val dx = maxOf(b.left + points.minOf { it.x } * b.width() - x, 0f, x - b.left - points.maxOf { it.x } * b.width())
                val dy = maxOf(b.top + points.minOf { it.y } * b.height() - y, 0f, y - b.top - points.maxOf { it.y } * b.height())
                hypot(dx, dy)
            } ?: Float.MAX_VALUE) }.minByOrNull { it.second }?.takeIf { it.second <= dp(10f) }?.first?.annotation
    }
    private fun drawMark(canvas: Canvas, projection: Projection, b: RectF) {
        val (annotation, groups, inkWidth, brushStroke) = projection
        if (annotation.id == "selection" && (selecting || draggingHandle >= 0 || annotation.color == 0)) return
        paint.color = annotation.color
        if (brushStroke != null) {
            val inkClip = canvas.save(); canvas.translate(b.left, b.top)
            NotebookRenderer.drawStroke(canvas, brushStroke, b.width(), ReaderInk.strokeHeight(b.width()), ink)
            canvas.restoreToCount(inkClip)
        } else if (annotation.kind == AnnotationKind.INK) groups.forEach { points ->
            drawPath.rewind()
            points.forEachIndexed { i, p -> val x=b.left+p.x*b.width();val y=b.top+p.y*b.height();if(i==0)drawPath.moveTo(x,y)else drawPath.lineTo(x,y) }
            paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = inkWidth * b.width(); canvas.drawPath(drawPath, paint); paint.style = Paint.Style.FILL
        } else if (annotation.kind == AnnotationKind.HIGHLIGHT || annotation.kind == AnnotationKind.UNDERLINE) groups.forEach { points ->
            val a=points[0];val z=points[1]
            annotationBounds.set(b.left+min(a.x,z.x)*b.width(), b.top+min(a.y,z.y)*b.height(), b.left+max(a.x,z.x)*b.width(), b.top+max(a.y,z.y)*b.height())
            if (annotation.kind == AnnotationKind.UNDERLINE) {
                paint.strokeWidth = dp(2f)
                when (JSONObject(annotation.anchor).optString("underlineStyle", "solid")) {
                    "wavy" -> {
                        drawPath.rewind(); drawPath.moveTo(annotationBounds.left, annotationBounds.bottom)
                        var x = annotationBounds.left
                        while (x < annotationBounds.right) {
                            val next = min(x + dp(2f), annotationBounds.right)
                            drawPath.lineTo(next, annotationBounds.bottom + sin((next - annotationBounds.left) / dp(8f) * (2 * PI)).toFloat() * dp(2f))
                            x = next
                        }
                        paint.style = Paint.Style.STROKE; canvas.drawPath(drawPath, paint); paint.style = Paint.Style.FILL
                    }
                    // A word of the vocabulary: two thin lines.
                    "double" -> {
                        paint.strokeWidth = dp(1.2f)
                        for (y in floatArrayOf(annotationBounds.bottom, annotationBounds.bottom + dp(3f))) canvas.drawLine(annotationBounds.left, y, annotationBounds.right, y, paint)
                    }
                    else -> {
                        if (JSONObject(annotation.anchor).optString("underlineStyle") == "dashed") paint.pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(3f)), 0f)
                        canvas.drawLine(annotationBounds.left,annotationBounds.bottom,annotationBounds.right,annotationBounds.bottom,paint)
                        paint.pathEffect = null
                    }
                }
            }
            else when (annotation.markStyle) {
                MarkStyle.Cover -> {
                    val round = dp(3f); annotationBounds.inset(-dp(2f), -dp(2f))
                    if (annotation.id in openCovers) { paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1.5f) }
                    canvas.drawRoundRect(annotationBounds, round, round, paint); paint.style = Paint.Style.FILL
                }
                MarkStyle.Inverse -> bitmap?.let { shown ->
                    // The page once more, with its white turned to the colour and its black to the words' colour, whatever the page theme.
                    annotationBounds.inset(-dp(2f), -dp(1.5f))
                    val clip = canvas.save(); canvas.clipRect(annotationBounds)
                    paint.colorFilter = recoloured(annotation.color); paint.color = Color.BLACK; drawPage(canvas, shown, b); paint.colorFilter = null
                    canvas.restoreToCount(clip)
                }
                else -> { paint.alpha = 90; canvas.drawRect(annotationBounds, paint); paint.alpha = 255 }
            }
        }
    }
    override fun onDraw(canvas: Canvas) {
        reportSelectionBounds()
        super.onDraw(canvas)
        val checkpoint = canvas.save()
        canvas.clipRect(0, 0, width, height)
        // Keep the page edge visually seamless in immersive reading mode. The former
        // warm-gray matte looked like a second page/background on tablet-sized screens.
        // What shows around a page that does not fill the view is the page's own edge colour, through the same filter as the page
        // (a book page on #F8F8F8 would otherwise end in a white band, and dark pages would end in white).
        paint.style = Paint.Style.FILL; paint.color = matte; paint.colorFilter = pageFilter; canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint); paint.colorFilter = null
        leaving?.takeIf { bitmap == null }?.let { (picture, place) -> paint.alpha = 255; paint.colorFilter = pageFilter; canvas.drawBitmap(picture, null, place, paint); paint.colorFilter = null; canvas.restoreToCount(checkpoint); return }
        // The blank page shown while the next one renders goes through the page filter too: in dark pages it is dark, never a white flash.
        val b = bounds(); paint.color = Color.WHITE; paint.colorFilter = pageFilter; canvas.drawRect(b, paint); paint.colorFilter = null
        val pageClip = canvas.save()
        clipPage(canvas, b)
        bitmap?.let { paint.alpha = 255; paint.colorFilter = pageFilter; drawPage(canvas, it, b); paint.colorFilter = null }
        bitmap?.takeIf { darkImages && imageRegions.isNotEmpty() }?.let { shown ->
            imagePath.rewind()
            imageRegions.forEach { r -> imageRect.set(b.left + r.left * b.width(), b.top + r.top * b.height(), b.left + r.right * b.width(), b.top + r.bottom * b.height()); imagePath.addRect(imageRect, Path.Direction.CW) }
            val pictures = canvas.save()
            canvas.clipPath(imagePath)
            paint.colorFilter = imageFilter; drawPage(canvas, shown, b); paint.colorFilter = null
            canvas.restoreToCount(pictures)
        }
        // Marks wait for the page image, so they never show on a blank page ahead of it. While a stroke is written they
        // come from one cached image, so each pen move costs the same however many marks the page holds.
        if (bitmap != null) {
            drawHighlights(canvas, b, live = stroke.isNotEmpty() && strokeBrush?.name == "Highlighter")
            if (stroke.isNotEmpty()) markLayer.draw(canvas, b)
            else { projections.forEach { if (!it.highlights) drawMark(canvas, it, b) }; projections.forEach { drawNote(canvas, it, b) } }
        }
        pendingInk.forEach { if (!it.projection.highlights) drawMark(canvas, it.projection, b) }
        drawEraser(canvas, b)
        shownTop = (edge - b.top) / b.height()
        drawScreenEnd(canvas, b)
        if (partOutline) {
            partPaint.strokeWidth = dp(1f)
            if (partPaint.pathEffect == null) partPaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(4f), dp(4f)), 0f)
            canvas.drawRect(b.left + crop.left * b.width(), b.top + crop.top * b.height(), b.left + crop.right * b.width(), b.top + crop.bottom * b.height(), partPaint)
        }
        if (selecting || draggingHandle >= 0) {
            paint.color = 0x5576B9EF
            previewGroups.forEach { points ->
                if (points.size >= 2) canvas.drawRect(b.left + points.minOf { it.x } * b.width(), b.top + points.minOf { it.y } * b.height(), b.left + points.maxOf { it.x } * b.width(), b.top + points.maxOf { it.y } * b.height(), paint)
            }
        }
        paint.color = Color.rgb(47, 122, 104)
        selectionHandles().forEach { handle ->
            val centerY = handle.y + handleDrop
            paint.color = Color.rgb(47, 122, 104); paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2.5f); paint.strokeCap = Paint.Cap.ROUND
            canvas.drawLine(handle.x, handle.y, handle.x, centerY, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(handle.x, centerY, handleRadius + dp(2f), paint.apply { color = Color.WHITE })
            canvas.drawCircle(handle.x, centerY, handleRadius, paint.apply { color = Color.rgb(47, 122, 104) })
            paint.color = Color.WHITE; canvas.drawCircle(handle.x, centerY, handleRadius * .38f, paint)
            paint.color = Color.rgb(47, 122, 104)
        }
        if (stroke.isNotEmpty() && strokeBrush != null) {
            if (bitmap == null || strokeBrush?.name != "Highlighter") drawLive(canvas, b)
        } else if (stroke.isNotEmpty()) {
            drawPath.rewind()
            stroke.forEachIndexed { i,p -> val x=b.left+p.x*b.width();val y=b.top+p.y*b.height();if(i==0)drawPath.moveTo(x,y)else drawPath.lineTo(x,y) }
            paint.color = inkColor; paint.style = Paint.Style.STROKE; paint.strokeWidth = b.width() * inkWidth.coerceIn(.0008f,.02f); paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND; canvas.drawPath(drawPath,paint); paint.style = Paint.Style.FILL
        }
        canvas.restoreToCount(pageClip)
        if (tool == "MarqueeCrop") cropSelection?.let { rect ->
            val left = b.left + rect.left * b.width(); val right = b.left + rect.right * b.width()
            val top = b.top + rect.top * b.height(); val bottom = b.top + rect.bottom * b.height()
            paint.color = 0x88000000.toInt(); paint.style = Paint.Style.FILL
            canvas.drawRect(0f, 0f, width.toFloat(), top, paint)
            canvas.drawRect(0f, bottom, width.toFloat(), height.toFloat(), paint)
            canvas.drawRect(0f, top, left, bottom, paint); canvas.drawRect(right, top, width.toFloat(), bottom, paint)
            paint.color = Color.rgb(47, 122, 104); paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2f)
            canvas.drawRect(left, top, right, bottom, paint); paint.style = Paint.Style.FILL
            listOf(PointF(left, top), PointF(right, top), PointF(right, bottom), PointF(left, bottom)).forEach { canvas.drawCircle(it.x, it.y, dp(7f), paint) }
        }
        if (drawing && cropHandle < 0 && tool in listOf("MarqueeCrop", "MarqueeZoom")) {
            paint.color = Color.DKGRAY; paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2f)
            canvas.drawRect(min(gestureStartX, previous.x), min(gestureStartY, previous.y), max(gestureStartX, previous.x), max(gestureStartY, previous.y), paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restoreToCount(checkpoint)
    }

    // Palm rejection while a pen or the eraser is picked: the page sees the pen as a single-pointer gesture, and a finger
    // gesture only when no pen is touching or was just near (with finger writing on, that finger still writes). Same rules
    // as PressureFilteringWebView. A finger stroke cut short by the pen is cancelled, so it is never saved.
    private var penInContact = false
    private var penDownTime = 0L
    /** Shared by the pages of a continuous scroll, so the hand beside the pen is rejected on every one of them. */
    var penState = DocumentPenState()
    private var fingerGesture: MotionEvent? = null
    private var fingerBlocked = false
    private val penOnly get() = tool == "Pen" || tool == "Eraser"

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.pointerCount > 0 && FingerDrawing.isPen(event, 0)) {
            penState.proximity.hovered(event.eventTime) // the hand is about to rest on the glass
            if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) keepPenKeys()
            penButtonTracker.update(event, penButtons)?.let(onPenButton)
            // "Work while hovering": a held button set to erase or pan works without the nib on the screen (pen tools only).
            val hover = if (penOnly && !penInContact) penButtonTracker.hoverHoldAt(event, penButtons) else PenHoldAction.None
            if (hover != PenHoldAction.Pan) penPanning = false
            if (hover != PenHoldAction.Erase && hoverErasing) { hoverErasing = false; finishErasing() }
            when (hover) {
                PenHoldAction.Pan -> { if (penPanning) penPanTo(event.rawX, event.rawY) else { penPanning = true; penPanLast.set(event.rawX, event.rawY) }; return true }
                PenHoldAction.Erase -> { if (!hoverErasing) { hoverErasing = true; eraser.clear() }; eraseAt(event.x, event.y); return true }
                else -> {}
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) && FingerDrawing.isPen(event, event.actionIndex)) onPenDown()
        // A gesture already being filtered finishes filtered, even if the tool or the switch changed meanwhile.
        if (!penOnly && !penInContact && fingerGesture == null && !fingerBlocked) return super.dispatchTouchEvent(event)
        val pen = (0 until event.pointerCount).firstOrNull { FingerDrawing.isPen(event, it) } ?: return dispatchFinger(event)
        penState.proximity.touched(event.eventTime)
        penState.fingers.toList().forEach { it.cancelFingerGesture() }
        cancelFingerGesture()
        val penAction = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP ||
            ((action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) && event.actionIndex == pen)
        when {
            action == MotionEvent.ACTION_CANCEL -> if (penInContact) sendPen(event, pen, MotionEvent.ACTION_CANCEL)
            penAction && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) -> {
                if (penInContact) sendPen(event, pen, MotionEvent.ACTION_CANCEL)
                penInContact = true; penState.contact = this; penDownTime = event.eventTime
                sendPen(event, pen, MotionEvent.ACTION_DOWN)
            }
            penAction -> if (penInContact) sendPen(event, pen, MotionEvent.ACTION_UP) // the pen lifted
            action == MotionEvent.ACTION_MOVE -> if (penInContact) sendPen(event, pen, MotionEvent.ACTION_MOVE)
            // Another pointer (a palm) going down or up while the pen is on the glass: not for the page.
        }
        return true
    }

    /** A finger gesture that starts while the pen touches or was just near is dropped as a whole; so are its orphan events. */
    private fun dispatchFinger(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) fingerBlocked = penState.blocks(event.eventTime)
        else if (fingerGesture == null) fingerBlocked = true
        val ending = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (fingerBlocked) {
            if (ending) fingerBlocked = false
            return true
        }
        fingerGesture?.recycle()
        fingerGesture = if (ending) null else MotionEvent.obtain(event)
        if (ending) penState.fingers -= this else penState.fingers += this
        return super.dispatchTouchEvent(event)
    }

    /** The pen arrived, or the list took the fingers: end the finger gesture for the page. */
    override fun cancelFingerGesture() {
        val gesture = fingerGesture ?: return
        fingerGesture = null
        penState.fingers -= this
        fingerBlocked = true
        gesture.action = MotionEvent.ACTION_CANCEL
        try { super.dispatchTouchEvent(gesture) } finally { gesture.recycle() }
    }

    /** Re-emits pointer [pen] of [event] as a single-pointer event with [action], keeping batched samples on moves. */
    private fun sendPen(event: MotionEvent, pen: Int, action: Int) {
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { penInContact = false; if (penState.contact === this) penState.contact = null }
        val properties = arrayOf(MotionEvent.PointerProperties().also { event.getPointerProperties(pen, it); it.id = 0 })
        val coords = arrayOf(MotionEvent.PointerCoords())
        fun sample(history: Int) = coords.also { if (history < 0) event.getPointerCoords(pen, it[0]) else event.getHistoricalPointerCoords(pen, history, it[0]) }
        val history = if (action == MotionEvent.ACTION_MOVE) event.historySize else 0
        val out = MotionEvent.obtain(
            penDownTime, if (history > 0) event.getHistoricalEventTime(0) else event.eventTime, action,
            1, properties, if (history > 0) sample(0) else sample(-1), event.metaState, event.buttonState, event.xPrecision, event.yPrecision,
            event.deviceId, event.edgeFlags, event.source, event.flags,
        )
        for (i in 1 until history) out.addBatch(event.getHistoricalEventTime(i), sample(i), event.metaState)
        if (history > 0) out.addBatch(event.eventTime, sample(-1), event.metaState)
        try { super.dispatchTouchEvent(out) } finally { out.recycle() }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // With finger writing off, a finger in a pen or eraser tool scrolls and zooms like reading ("Pan"), never inks or selects.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) gestureToolOverride =
            if (!fingerDrawing && (tool == "Pen" || tool == "Eraser") && !FingerDrawing.isPen(event, 0)) "Pan" else null
        // Pen buttons: a click runs its action; a button held as the pen touches down erases with this stroke (pen tool only).
        if (FingerDrawing.isPen(event, 0)) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) { keepPenKeys(); if (hoverErasing) { hoverErasing = false; finishErasing() }; penPanning = false }
            penButtonTracker.update(event, penButtons)?.let(onPenButton)
            if (event.actionMasked == MotionEvent.ACTION_DOWN && (tool == "Pen" || tool == "Eraser")) when (penButtonTracker.holdAt(event, penButtons)) {
                PenHoldAction.Erase -> if (tool == "Pen") gestureToolOverride = "Eraser"
                // Held for Pan: the pen moves the pages until it lifts, and never writes.
                PenHoldAction.Pan -> { penPanning = true; penPanLast.set(event.rawX, event.rawY); parent?.requestDisallowInterceptTouchEvent(true); return true }
                else -> {}
            }
            if (penPanning) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> penPanTo(event.rawX, event.rawY)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> penPanning = false
                }
                return true
            }
        }
        // Nothing is drawn unless a pen was picked: reading mode never inks, whatever touches the page.
        val tool = gestureToolOverride ?: this.tool
        // Compose draws the reader controls over this full-screen native view. Yield
        // those edge bands on ACTION_DOWN so the controls receive the gesture instead
        // of the page reader consuming it underneath.
        if (event.actionMasked == MotionEvent.ACTION_DOWN && chromeVisible) {
            val topControls = dp(ReaderChromeBands.TOP_DP)
            val bottomControls = dp(ReaderChromeBands.BOTTOM_DP)
            if (event.y < topControls || event.y > height - bottomControls) return false
        }
        if ((tool == "Read" || tool == "Pan") && gestures.pinch) scaleDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) writingTold = false
        else if (event.actionMasked == MotionEvent.ACTION_MOVE && !writingTold && drawing && tool == "Pen" && hypot(event.x - gestureStartX, event.y - gestureStartY) > dp(12f)) { writingTold = true; onWriting() }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(longPress)
                selecting = false
                restartAtMove = penState.displacedDown && FingerDrawing.isPen(event, 0)
                if (restartAtMove) penState.displacedDown = false
                draggingHandle = selectionHandles().withIndex().filter { (_, it) -> hypot(event.x - it.x, event.y - it.y - handleDrop) < dp(40f) }
                    .minByOrNull { (_, it) -> hypot(event.x - it.x, event.y - it.y - handleDrop) }?.index ?: -1
                if (draggingHandle >= 0) {
                    // Grabbing a selection handle only moves the handle, even for a stylus that would otherwise write.
                    gestureToolOverride = "Read"; clearStroke()
                    val groups = projections.firstOrNull { it.annotation.id == "selection" }?.groups.orEmpty()
                    preview = null; previewGroups = groups // What is selected stays in sight until the first move.
                    if (groups.isNotEmpty()) {
                        selectionFrom = PointF(groups.first().minOf { it.x }, groups.first().map { it.y }.average().toFloat())
                        selectionTo = PointF(groups.last().maxOf { it.x }, groups.last().map { it.y }.average().toFloat())
                    }
                }
                if (tool == "Read" && gestures.clickLongPress && draggingHandle < 0) postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout().toLong())
                cropHandle = -1
                if (tool == "MarqueeCrop") cropSelection?.let { rect ->
                    val b = bounds()
                    val corners = listOf(PointF(rect.left, rect.top), PointF(rect.right, rect.top), PointF(rect.right, rect.bottom), PointF(rect.left, rect.bottom))
                    cropHandle = corners.indexOfFirst { hypot(event.x - b.left - it.x * b.width(), event.y - b.top - it.y * b.height()) < dp(28f) }
                }
                parent?.requestDisallowInterceptTouchEvent(!scrolling || (tool != "Read" && tool != "Pan") || (zoom > 1f && !documentZoom)); previous = PointF(event.x,event.y); gestureStartX = event.x; gestureStartY = event.y; downAt = event.eventTime; start = normalize(event.x,event.y); drawing = true; if (tool == "Pen" && draggingHandle < 0) startStroke(event); if (tool == "Eraser") { eraser.clear(); eraseWaiting = documentZoom && !FingerDrawing.isPen(event, 0); if (!eraseWaiting && !restartAtMove) eraseAt(event.x, event.y) }; return true }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPress); selecting = false; draggingHandle = -1; dropSelectionJob(); drawing = false; clearStroke(); finishErasing(cancelled = true)
                // In a scrolling book the list handles two fingers (penDocumentScroll).
                twoFingerTurn = !documentZoom && event.pointerCount == 2 && (tool == "Pen" || tool == "Eraser")
                if (twoFingerTurn) { twoFingerX = (event.getX(0) + event.getX(1)) / 2f; twoFingerY = (event.getY(0) + event.getY(1)) / 2f }
            }
            MotionEvent.ACTION_MOVE -> {
                if (restartAtMove) {
                    restartAtMove = false
                    gestureStartX = event.x; gestureStartY = event.y; start = normalize(event.x, event.y); previous = PointF(event.x, event.y)
                    if (tool == "Pen" && drawing) startStroke(event)
                    if (tool == "Eraser" && drawing) eraseAt(event.x, event.y)
                    return true
                }
                if (twoFingerTurn && event.pointerCount == 2) {
                    val dx = (event.getX(0) + event.getX(1)) / 2f - twoFingerX
                    val dy = (event.getY(0) + event.getY(1)) / 2f - twoFingerY
                    if (abs(dx) >= max(dp(48f), width * .12f) && abs(dx) > abs(dy) * 1.25f) { twoFingerTurn = false; onPageTurn((dx < 0f) != rtl) }
                }
                if (!selecting && draggingHandle < 0 && hypot(event.x - gestureStartX, event.y - gestureStartY) > android.view.ViewConfiguration.get(context).scaledTouchSlop) removeCallbacks(longPress)
                if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    if (draggingHandle >= 0) {
                        val point = normalize(event.x, event.y - handleDrop)
                        updateSelection(if (draggingHandle == 0) point else selectionFrom, if (draggingHandle == 1) point else selectionTo)
                    } else if (selecting || tool == "Select") updateSelection(start, normalize(event.x, event.y))
                    if (tool == "Eraser" && drawing) {
                        if (eraseWaiting && hypot(event.x - gestureStartX, event.y - gestureStartY) > android.view.ViewConfiguration.get(context).scaledTouchSlop) { eraseWaiting = false; eraseAt(gestureStartX, gestureStartY) }
                        if (!eraseWaiting) eraseAt(event.x, event.y)
                    }
                    if ((tool == "Read" || tool == "Pan") && gestures.slide && !selecting && draggingHandle < 0 && (zoom > 1f || fitWidth)) {
                        panX += event.x - previous.x
                        if (hypot(event.x - gestureStartX, event.y - gestureStartY) > android.view.ViewConfiguration.get(context).scaledTouchSlop) unsettle()
                        if (documentZoom) { clampPan(); invalidate(); onDocumentZoom(zoom, panX, 0f) } else { panY += event.y - previous.y; clampPan() }
                    }
                    if (tool == "Pen" && drawing && stroke.size < 10000) {
                        for (i in 0 until event.historySize) addStrokePoint(event.getHistoricalX(i), event.getHistoricalY(i), event.getHistoricalPressure(i), event.getHistoricalEventTime(i) - downAt, event)
                        addStrokePoint(event.x, event.y, event.pressure, event.eventTime - downAt, event)
                    }
                }
                if (tool == "MarqueeCrop" && cropHandle >= 0) cropSelection?.let { rect ->
                    val point = normalize(event.x, event.y)
                    when (cropHandle) {
                        0 -> { rect.left = point.x.coerceAtMost(rect.right - .025f); rect.top = point.y.coerceAtMost(rect.bottom - .025f) }
                        1 -> { rect.right = point.x.coerceAtLeast(rect.left + .025f); rect.top = point.y.coerceAtMost(rect.bottom - .025f) }
                        2 -> { rect.right = point.x.coerceAtLeast(rect.left + .025f); rect.bottom = point.y.coerceAtLeast(rect.top + .025f) }
                        3 -> { rect.left = point.x.coerceAtMost(rect.right - .025f); rect.bottom = point.y.coerceAtLeast(rect.top + .025f) }
                    }
                    onCrop(RectF(rect))
                }
                previous = PointF(event.x,event.y); invalidate()
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress); twoFingerTurn = false
                if ((selecting && hypot(event.x - gestureStartX, event.y - gestureStartY) > dp(18f)) || draggingHandle >= 0) {
                    val point = normalize(event.x, event.y - if (draggingHandle >= 0) handleDrop else 0f)
                    updateSelection(if (draggingHandle == 0) point else if (draggingHandle == 1) selectionFrom else start,
                        if (draggingHandle == 0) selectionTo else point, publish = true, moved = draggingHandle >= 0)
                    selecting = false; draggingHandle = -1; drawing = false
                    return true
                }
                val current = session ?: return true; val index = page
                val dx = event.x - gestureStartX
                val dy = event.y - gestureStartY
                if (gestures.bottom && tool == "Read" && gestureStartY > height - dp(48f) && dy < -dp(48f) && abs(dy) > abs(dx)) {
                    drawing = false; onShowControls(); return true
                }
                if (drawing && tool == "Eraser" && eraseWaiting) { eraseWaiting = false; eraseAt(event.x, event.y) }
                // A page that scrolled under the finger barely moved in its own coordinates: that was no tap.
                val isTap = drawing && !penState.scrolled && abs(dx) < dp(18f) && abs(dy) < dp(18f)
                val held = event.eventTime - downAt >= android.view.ViewConfiguration.getLongPressTimeout()
                val point = normalize(event.x,event.y)
                // While writing or erasing, a short touch (the dot of an "i", a full stop) is ink, never a page tap that opens the menu or turns the page.
                val markTapped = isTap && !held && tool == "Read" && !twoFingerTurn && (noteAt(event.x, event.y)?.let { onMarkTap(it, true) } ?: markAt(event.x, event.y)?.let { onMarkTap(it, false) }) == true
                val pageTapHandled = markTapped || isTap && !held && tool != "Pen" && tool != "Eraser" && tool != "Pan" && shownPart().let { shown -> pageTap(event.x, event.y, shown) }
                if (!pageTapHandled && drawing && (tool == "Select" || (gestures.clickLongPress && tool == "Read" && held && isTap))) {
                    val end = normalize(event.x,event.y); val beginning = start
                    val longPressSelect = tool == "Read" && held && isTap
                    scope.launch { try { onSelection(withContext(Dispatchers.IO) {
                        if (longPressSelect) {
                            // A long press selects the pressed word (the range handles extend it). Only when no word is
                            // under the finger does the nearest line stand in, as before.
                            current.select(index, beginning, beginning) ?: run {
                                val lines = current.textLines(index)
                                val nearest = lines.minByOrNull { line ->
                                    val dx = maxOf(line.bounds.left - beginning.x, 0f, beginning.x - line.bounds.right)
                                    val dy = maxOf(line.bounds.top - beginning.y, 0f, beginning.y - line.bounds.bottom)
                                    dx * dx + dy * dy
                                }
                                nearest?.takeIf { it.bounds.contains(beginning.x, beginning.y) || kotlin.math.sqrt(
                                    maxOf(it.bounds.left - beginning.x, 0f, beginning.x - it.bounds.right).let { dx -> dx * dx } +
                                        maxOf(it.bounds.top - beginning.y, 0f, beginning.y - it.bounds.bottom).let { dy -> dy * dy }
                                ) < .06f }?.selection ?: current.select(index, beginning, end)
                            }
                        } else current.select(index, beginning, end)
                    }) } catch (error: Exception) { if (error is CancellationException) throw error; onError(error.userMessage(resources, R.string.error_reader_select_text)) } }
                }
                if (drawing && cropHandle < 0 && tool in listOf("MarqueeCrop", "MarqueeZoom") && abs(dx) > dp(16f) && abs(dy) > dp(16f)) {
                    val end = normalize(event.x, event.y)
                    val rect = RectF(min(start.x, end.x), min(start.y, end.y), max(start.x, end.x), max(start.y, end.y))
                    if (rect.width() > .02f && rect.height() > .02f) {
                        if (tool == "MarqueeCrop") onCrop(rect)
                        else {
                            val b = bounds()
                            val next = (zoom * min(width / (rect.width() * b.width()), height / (rect.height() * b.height()))).coerceIn(1f, 4f)
                            val focusX = b.left + rect.centerX() * b.width() - width / 2f
                            val focusY = b.top + rect.centerY() * b.height() - height / 2f
                            panX = (panX - focusX) * next / zoom
                            panY = (panY - focusY) * next / zoom
                            zoom = next; displayZoom = next; clampPan(); scheduleRender()
                            onMarqueeZoom(next, listSpot(rect))
                        }
                    }
                }
                if (gestures.slide && !pageTapHandled && drawing && (tool == "Read" || tool == "Pan") && !scrolling && zoom <= 1.01f) {
                    val threshold = max(dp(48f), width * .12f)
                    if (abs(dx) >= threshold && abs(dx) > abs(dy) * 1.25f) onPageTurn((dx < 0f) != rtl)
                }
                // While writing, a short finger tap in the middle toggles the drawing bar instead of leaving a dot. A stylus tap
                // stays ink, so the dot of an "i" still works.
                if (drawingTapToggles && drawing && (tool == "Pen" || tool == "Eraser" || tool == "Pan") && isTap && !held && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER &&
                    event.eventTime - strokeEndedAt > 1200L && inMiddle(event.x, event.y)) {
                    clearStroke(); selecting = false; draggingHandle = -1; drawing = false; invalidate(); performClick()
                    onDrawingTap(); return true
                }
                // A single touch point becomes a dot: the brush engine and the saved anchor both need at least two points.
                if (drawing && tool == "Pen" && stroke.size == 1) { stroke += stroke[0]; strokePressures += strokePressures[0]; strokeTimes += strokeTimes[0] + 8L }
                if (!pageTapHandled && drawing && tool == "Pen" && stroke.size > 1) {
                    var points = stroke.toList(); var pressures = strokePressures.toList(); var times = strokeTimes.toList(); var used = strokeBrush
                    straightHighlight(points, pressures, used)?.let { (line, linePressures, lineTimes, lineBrush) -> points = line; pressures = linePressures; times = lineTimes; used = lineBrush }
                    val width = if (used != null) ReaderInk.normalizedWidth(used) else inkWidth.coerceIn(.0008f,.02f)
                    // Show the finished stroke at once (same engine, same points) and keep it until the saved copy is projected.
                    val previewId = "pending-${System.nanoTime()}"
                    val previewStroke = used?.let { ReaderInk.toInkStroke(previewId, ReaderInk.withBrush(JSONObject().put("normalizedWidth", width.toDouble()), it, pressures, times), inkColor, points, aspect) }
                    val pending = PendingInk(Projection(ReaderAnnotation(previewId, "", AnnotationKind.INK, "", color = inkColor, createdAt = 0L), listOf(points), width, previewStroke))
                    pendingInk += pending; strokeEndedAt = event.eventTime
                    clearStroke(); invalidate()
                    scope.launch { try { val anchor = withContext(Dispatchers.IO) { current.inkAnchor(index,points,width) }
                        val json = JSONObject(anchor).put("normalizedWidth", width)
                        val saved = (if (used != null) ReaderInk.withBrush(json, used, pressures, times) else json).toString()
                        pending.anchor = saved
                        // Safety net: the saved copy normally replaces the preview within a frame or two.
                        postDelayed({ if (pendingInk.remove(pending)) invalidate() }, 4000)
                        onInk(saved) } catch (error: Exception) { pendingInk.remove(pending); invalidate(); if (error is CancellationException) throw error; onError(error.userMessage(resources, R.string.error_reader_save_ink)) } }
                }
                val erased = drawing && this.tool == "Eraser" && tool == "Eraser"
                selecting = false; draggingHandle = -1; drawing = false; finishErasing(); invalidate(); performClick()
                if (erased) onEraseFinished()
            }
            MotionEvent.ACTION_CANCEL -> { twoFingerTurn = false; gestureToolOverride = null; removeCallbacks(longPress); dropSelectionJob(); selecting = false; draggingHandle = -1; drawing = false; clearStroke(); finishErasing(cancelled = true); invalidate() }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(watchDetail)
        // Compose can detach and re-attach the same view; a cancelled scope would leave the page blank.
        if (!scope.isActive) { scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); scheduleRender(); updateProjections() }
    }
    override fun onDetachedFromWindow() { removeCallbacks(longPress); fingerGesture?.recycle(); fingerGesture = null; penInContact = false; penState.fingers -= this; if (penState.contact === this) penState.contact = null; fingerBlocked = false; viewTreeObserver.removeOnPreDrawListener(watchDetail); scope.cancel(); bitmap = null; leaving = null; dropDetail(); clearStroke(); ink.release()
        projectionCache = emptyMap(); highlightLayer.release(); markLayer.release(); super.onDetachedFromWindow() }
}

/** The bubble of a note, in dp. */
private const val NOTE_RADIUS = 8f
