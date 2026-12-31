package com.allient.folio.desktop

import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.PagePaper
import com.allient.folio.endlessPage
import com.allient.folio.endlessSheets
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.math.roundToInt

internal class Jpeg(val bytes: ByteArray, val width: Int, val height: Int)

/** Draws the part [box] of a page of [note], [scale] times its size in page units. */
internal fun drawJpeg(note: Notebook, page: NotebookPage, box: Rect, scale: Float, pictures: PagePictures, quality: Int): Jpeg {
    val width = (box.width * scale).roundToInt().coerceAtLeast(1); val height = (box.height * scale).roundToInt().coerceAtLeast(1)
    return Surface.makeRasterN32Premul(width, height).use { surface ->
        val canvas = surface.canvas
        canvas.clear(PagePaper.argb(page.paperColor)); canvas.scale(scale, scale); canvas.translate(-box.left, -box.top)
        if (note.infiniteCanvas) PagePainter(PageImages()).drawInfinitePaper(canvas, page.template, PAGE_UNITS, box.left, box.top, box.right, box.bottom, scale)
        pictures.record(page, note.pageRatio).use(canvas::drawPicture)
        Jpeg(surface.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.JPEG, quality) ?: throw IOException("The page could not be drawn") }.use { it.bytes }, width, height)
    }
}

/**
 * A PDF with one picture for each page: Skiko has no PDF support, so its pages are drawn as on the screen and stored as JPEG.
 * The text of such a PDF can't be selected.
 */
internal object NotePdf {
    private const val PIXELS = 2400f
    private const val LONGEST = 6000f
    /** Points of a page's width: A4. */
    private const val POINTS = 595f
    /** The longest side a PDF page may have. */
    private const val LONGEST_POINTS = 14_000f

    /** Writes [note], or only the pages at [only], to [target]. An infinite canvas is one page around everything on it, an endless page a sheet for each page height. */
    fun write(note: Notebook, only: List<Int>?, target: OutputStream, checkActive: () -> Unit = {}, onPage: (Int) -> Unit = {}) {
        val pages = if (only == null) note.pages else only.map(note.pages::get)
        val pdf = Pdf(target)
        // Its own pictures: a whole book would push the ones on the screen out.
        val pictures = PagePictures()
        pages.forEachIndexed { index, page ->
            val tall = PAGE_UNITS * note.pageRatio
            val boxes = note.endlessPage?.let { endless -> List(endless.endlessSheets()) { Rect(0f, it * tall, PAGE_UNITS, (it + 1) * tall) } } ?: listOf(PagePictures.bounds(page, note.pageRatio))
            for (box in boxes) {
                checkActive()
                val jpeg = drawJpeg(note, page, box, minOf(PIXELS / PAGE_UNITS, LONGEST / maxOf(box.width, box.height)), pictures, 93)
                val points = minOf(POINTS / PAGE_UNITS, LONGEST_POINTS / maxOf(box.width, box.height))
                pdf.page(jpeg.bytes, jpeg.width, jpeg.height, box.width * points, box.height * points)
            }
            onPage(index + 1)
        }
        pdf.end()
    }

    /** Puts the PDF at [target] once all of it is written beside it, so after a failure what was there still is. */
    fun save(note: Notebook, only: List<Int>?, target: File, checkActive: () -> Unit, onPage: (Int) -> Unit) {
        val part = File.createTempFile(".folio", ".part", target.absoluteFile.parentFile)
        try {
            part.outputStream().buffered().use { write(note, only, it, checkActive, onPage) }
            // Made for this person only, as temporary files are; the PDF gets the usual permissions.
            runCatching { Files.setPosixFilePermissions(part.toPath(), PosixFilePermissions.fromString("rw-r--r--")) }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { part.delete() }
    }

    /** The few parts of the format that pictures on pages need. */
    private class Pdf(private val out: OutputStream) {
        private var at = 0L
        private val offsets = mutableListOf<Long>()
        private val pages = mutableListOf<Int>()

        // 1 and 2 are the catalogue and the list of pages, which come last.
        init { text("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n"); offsets += 0; offsets += 0 }

        private fun bytes(bytes: ByteArray) { out.write(bytes); at += bytes.size }
        private fun text(text: String) = bytes(text.toByteArray(Charsets.ISO_8859_1))
        private fun thing(head: String, stream: ByteArray? = null): Int {
            offsets += at
            text("${offsets.size} 0 obj\n$head\n")
            if (stream != null) { text("stream\n"); bytes(stream); text("\nendstream\n") }
            text("endobj\n")
            return offsets.size
        }

        fun page(jpeg: ByteArray, width: Int, height: Int, w: Float, h: Float) {
            val picture = thing("<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>", jpeg)
            val draw = "$w 0 0 $h 0 0 cm /P Do".toByteArray()
            val content = thing("<< /Length ${draw.size} >>", draw)
            pages += thing("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] /Resources << /XObject << /P $picture 0 R >> >> /Contents $content 0 R >>")
        }

        fun end() {
            offsets[0] = at; text("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
            offsets[1] = at; text("2 0 obj\n<< /Type /Pages /Count ${pages.size} /Kids [${pages.joinToString(" ") { "$it 0 R" }}] >>\nendobj\n")
            val table = at
            text("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n" + offsets.joinToString("") { "%010d 00000 n \n".format(java.util.Locale.ROOT, it) })
            text("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n")
        }
    }
}
