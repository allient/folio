package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import kotlin.math.roundToInt

/**
 * The PDF page a picture was made from, kept inside the picture's own PNG file (issue #54), so a page imported into a
 * notebook can be drawn again at any size. It is a chunk of the PNG that programs which don't know it skip: older versions,
 * backups, the sync folder, the computer and the iPad see the picture as always, and nothing about it is in the notebook.
 */
internal object PagePdf {
    /** Above this a page keeps only its picture; image decoders refuse chunks of 8 MB. */
    const val MAX_BYTES = 4 * 1024 * 1024
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val TYPE = "foPd".toByteArray(Charsets.US_ASCII)
    private const val END = 12L

    /** Puts [pdf] into the finished picture [png]. */
    fun attach(png: File, pdf: ByteArray) {
        require(pdf.size in 1..MAX_BYTES)
        RandomAccessFile(png, "rw").use { file ->
            val end = ByteArray(END.toInt()); file.seek(file.length() - END); file.readFully(end)
            check(String(end, 4, 4, Charsets.US_ASCII) == "IEND") { "Not a finished PNG." }
            file.seek(file.length() - END)
            file.writeInt(pdf.size); file.write(TYPE); file.write(pdf)
            file.writeInt(CRC32().apply { update(TYPE); update(pdf) }.value.toInt()); file.write(end)
        }
    }

    /** The PDF page in [picture], or null for any other picture. */
    fun read(picture: File): ByteArray? = try {
        RandomAccessFile(picture, "r").use { file ->
            val head = ByteArray(SIGNATURE.size); val type = ByteArray(4)
            if (file.length() < head.size + END) return null
            file.readFully(head); if (!head.contentEquals(SIGNATURE)) return null
            while (file.filePointer + END <= file.length()) {
                val size = file.readInt(); file.readFully(type)
                if (size < 0 || file.filePointer + size + 4 > file.length()) return null
                if (type.contentEquals(TYPE)) {
                    if (size !in 1..MAX_BYTES) return null
                    val pdf = ByteArray(size).also(file::readFully)
                    return pdf.takeIf { CRC32().apply { update(TYPE); update(pdf) }.value.toInt() == file.readInt() }
                }
                file.seek(file.filePointer + size + 4)
            }
            null
        }
    } catch (_: IOException) { null }

    /** [area] of the page in [pdf] as it looks when the whole page is [width] x [height] pixels. Call on a worker thread. */
    fun render(context: Context, pdf: ByteArray, width: Float, height: Float, area: Rect): Bitmap {
        // PdfRenderer reads only from a file. Its name goes at once: the open file lives until it is closed, also if Folio dies.
        val file = File(context.cacheDir, "page-${UUID.randomUUID()}.pdf")
        val descriptor = try { file.writeBytes(pdf); ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) } finally { file.delete() }
        return descriptor.use { PdfRenderer(it).use { renderer -> renderer.openPage(0).use { page ->
            val bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                val place = Matrix().apply { setScale(width / page.width, height / page.height); postTranslate(-area.left.toFloat(), -area.top.toFloat()) }
                page.render(bitmap, null, place, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (error: Throwable) { bitmap.recycle(); throw error }
        } } }
    }
}

/** Takes single pages out of a PDF, each as a PDF of its own. A page that cannot be taken out is null: it keeps its picture. */
internal class PdfPages private constructor(private val source: PDDocument) : Closeable {
    fun page(index: Int): ByteArray? = try {
        PDDocument().use { single ->
            val page = single.importPage(source.getPage(index))
            val entries = page.cosObject
            // Links and the like lead to other pages, and with them the whole book would come along.
            for (key in listOf("B", "AA", "StructParents", "PieceInfo", "Metadata", "Thumb")) entries.removeItem(COSName.getPDFName(key))
            val kept = page.annotations.filter { it.subtype != "Link" && it.subtype != "Popup" }
            entries.removeItem(COSName.ANNOTS)
            if (kept.isNotEmpty()) page.annotations = kept.map { annotation ->
                val copy = COSDictionary(annotation.cosObject)
                for (key in listOf("P", "Parent", "Popup", "IRT", "A", "AA", "Dest", "StructParent")) copy.removeItem(COSName.getPDFName(key))
                com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation.createAnnotation(copy)
            }
            // Which layers of a drawing show is said once for the whole book.
            val layers = COSName.getPDFName("OCProperties")
            source.documentCatalog.cosObject.getItem(layers)?.let { single.documentCatalog.cosObject.setItem(layers, it) }
            Bounded(PagePdf.MAX_BYTES).also(single::save).toByteArray()
        }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } catch (_: StackOverflowError) { null }

    override fun close() = try { source.close() } catch (_: IOException) { }

    private class Bounded(private val limit: Int) : OutputStream() {
        private val out = ByteArrayOutputStream()
        private fun room(more: Int) { if (out.size() + more > limit) throw IOException("The page is too large to keep.") }
        override fun write(value: Int) { room(1); out.write(value) }
        override fun write(bytes: ByteArray, from: Int, count: Int) { room(count); out.write(bytes, from, count) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    companion object {
        /** Reading a PDF takes as much room again; above this the pages keep only their pictures. */
        private const val MAX_SOURCE = 256L * 1024 * 1024

        fun open(context: Context, pdf: File): PdfPages? {
            if (pdf.length() > MAX_SOURCE || context.cacheDir.usableSpace < pdf.length() * 2 + ReaderStore.FREE_SPACE_MARGIN) return null
            return try {
                PDFBoxResourceLoader.init(context.applicationContext)
                PdfPages(PDDocument.load(pdf, MemoryUsageSetting.setupMixed(24L * 1024 * 1024).setTempDir(context.cacheDir)))
            } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } catch (_: StackOverflowError) { null }
        }
    }
}

/** A part of a picture at the size the screen shows it; [place] is where it lies, in parts of the picture. */
internal class PicturePart(val bitmap: Bitmap, val place: RectF)

/**
 * Keeps the PDF pages among the pictures of [view] sharp: when one shows larger than its picture is, the part on screen is
 * drawn again from the page itself once the page stands still. Until then the last part, or the picture, shows.
 */
internal class SharpPictures(private val view: View, private val onChange: () -> Unit) {
    /** By the id of the picture. */
    var parts: Map<String, PicturePart> = emptyMap(); private set
    private val visible = Rect()
    private var state = State()
    private var job: Job? = null
    /** Pictures with no PDF page in them: looked at once. */
    private val plain = mutableSetOf<String>()

    private data class State(val images: List<InkImage> = emptyList(), val bitmaps: Map<String, Bitmap> = emptyMap(), val visible: Rect = Rect(),
        val panX: Float = 0f, val panY: Float = 0f, val width: Float = 0f, val height: Float = 0f)
    private class Wanted(val image: InkImage, val width: Float, val height: Float, val area: Rect)
    private class Job(val wanted: List<Wanted>) { @Volatile var cancelled = false }

    /** Call before each frame: the page is [width] x [height] pixels on the screen now, at [panX], [panY] in the view. */
    fun follow(images: List<InkImage>, bitmaps: Map<String, Bitmap>, panX: Float, panY: Float, width: Float, height: Float, moving: Boolean) {
        if (images.isEmpty() && state.images.isEmpty()) return
        if (moving) { stop(); state = State(images); return }
        if (!view.getLocalVisibleRect(visible)) visible.setEmpty()
        val now = state
        if (now.images === images && now.bitmaps === bitmaps && now.visible == visible && now.panX == panX && now.panY == panY && now.width == width && now.height == height) return
        state = State(images, bitmaps, Rect(visible), panX, panY, width, height)
        stop()
        val wanted = images.mapNotNull { image ->
            val shown = bitmaps[image.path] ?: return@mapNotNull null
            if (image.path in plain || image.rotation != 0f || image.flipX || image.flipY) return@mapNotNull null
            val w = image.width * width; val h = image.height * height
            if (w <= shown.width * 1.05f) return@mapNotNull null
            val left = (panX + image.x * width).roundToInt(); val top = (panY + image.y * height).roundToInt()
            val area = Rect(visible).apply { offset(-left, -top) }
            if (!area.intersect(0, 0, w.roundToInt(), h.roundToInt())) null else Wanted(image, w, h, area)
        }.take(MOST)
        val ids = wanted.mapTo(mutableSetOf()) { it.image.id }
        if (parts.keys.any { it !in ids }) { parts = parts.filterKeys { it in ids }; onChange() }
        if (wanted.isNotEmpty()) job = Job(wanted).also { view.postDelayed({ start(it) }, WAIT_MILLIS) }
    }

    fun release() { stop(); state = State(); parts = emptyMap() }

    private fun stop() { job?.cancelled = true; job = null }

    private fun start(job: Job) {
        if (job.cancelled) return
        val context = view.context.applicationContext
        worker.execute {
            val without = mutableSetOf<String>(); val made = mutableMapOf<String, PicturePart>()
            for (one in job.wanted) {
                if (job.cancelled) return@execute
                // The picture still shows, only softer.
                try {
                    val pdf = NotebookImageStore.owned(one.image.path, context.filesDir)?.let(PagePdf::read)
                    if (pdf == null) { without += one.image.path; continue }
                    made[one.image.id] = PicturePart(PagePdf.render(context, pdf, one.width, one.height, one.area),
                        RectF(one.area.left / one.width, one.area.top / one.height, one.area.right / one.width, one.area.bottom / one.height))
                } catch (error: Exception) { without += one.image.path; AppAnalytics.recordFailure(error, "page-pdf") }
                catch (_: OutOfMemoryError) { break }
            }
            main.post { plain += without; if (!job.cancelled && made.isNotEmpty()) { parts = made; onChange() } }
        }
    }

    private companion object {
        const val WAIT_MILLIS = 90L
        const val MOST = 4
        val main = Handler(Looper.getMainLooper())
        val worker = ThreadPoolExecutor(1, 1, 5L, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "folio-page-pdf") }.apply { allowCoreThreadTimeOut(true) }
    }
}
