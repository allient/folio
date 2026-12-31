package com.allient.folio.desktop

import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.pageHeightRatio
import com.allient.folio.worldContentBox
import com.allient.folio.InfinitePaper
import com.allient.folio.endlessPage
import com.allient.folio.endlessSheets
import com.allient.folio.home.DESK_ASPECT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.Picture
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.RTreeFactory
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.math.roundToInt

/** Every page is recorded this many units wide and scaled when shown. */
internal const val PAGE_UNITS = 1200f

/** Height / width of the pages of a notebook. */
internal val Notebook.pageRatio get() = if (infiniteCanvas) 1.6f else pageHeightRatio(pageAspect)

/** A page that does not stand upright in the card of a notebook. */
internal val Notebook.isWide get() = !infiniteCanvas && pageRatio < 1.2f

/** Height / width of the small picture of a note: its first page, or a canvas in its card with everything in view. */
internal val Notebook.thumbnailRatio get() = if (infiniteCanvas) 1f / DESK_ASPECT else pageRatio

/**
 * Recorded drawings of pages. Working out the ink's shapes happens once, on a worker; showing the page, at any zoom, is
 * the GPU replaying the recording. An R-tree in it skips what is off the screen.
 */
internal class PagePictures {
    private val images = PageImages()
    private val workers = Semaphore(maxOf(1, Runtime.getRuntime().availableProcessors() / 2))
    /** By page id, with the page they show: after a change on the tablet it is another object. */
    private val pictures = lru<String, Pair<NotebookPage, Picture>>(48)
    private val thumbnails = lru<String, Pair<NotebookPage, Image>>(400)

    private fun <K, V> lru(limit: Int) = object : LinkedHashMap<K, V>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<K, V>) = size > limit
    }

    fun ready(page: NotebookPage): Picture? = synchronized(pictures) { pictures[page.id] }?.takeIf { it.first === page }?.second

    suspend fun picture(page: NotebookPage, ratio: Float): Picture = ready(page) ?: withContext(Dispatchers.Default) {
        workers.withPermit { ready(page) ?: record(page, ratio).also { synchronized(pictures) { pictures[page.id] = page to it } } }
    }

    /** A page that is not kept, for something made once. */
    fun record(page: NotebookPage, ratio: Float): Picture {
        val recorder = PictureRecorder()
        val canvas = recorder.beginRecording(bounds(page, ratio), RTreeFactory())
        PagePainter(images).drawPage(canvas, page, PAGE_UNITS, PAGE_UNITS * ratio)
        return recorder.finishRecordingAsPicture()
    }

    /** Covers of the person's own, by the place of the file, which is named after its content. */
    private val covers = lru<String, Image>(100)
    fun coverReady(path: String): Image? = synchronized(covers) { covers[path] }

    /** The cover picture at [path], no larger than a card needs, or null when it is missing or not a picture. */
    suspend fun cover(path: String): Image? = coverReady(path) ?: withContext(Dispatchers.Default) {
        workers.withPermit {
            runCatching {
                val whole = Image.makeFromEncoded(File(path).readBytes())
                val scale = minOf(1f, COVER_EDGE / maxOf(whole.width, whole.height))
                val surface = Surface.makeRasterN32Premul((whole.width * scale).roundToInt().coerceAtLeast(1), (whole.height * scale).roundToInt().coerceAtLeast(1))
                surface.canvas.drawImageRect(whole, Rect.makeWH(whole.width.toFloat(), whole.height.toFloat()), Rect.makeWH(surface.width.toFloat(), surface.height.toFloat()), SamplingMode.MITCHELL, null, true)
                surface.makeImageSnapshot()
            }.getOrNull()?.also { synchronized(covers) { covers[path] = it } }
        }
    }

    private fun small(note: Notebook, width: Int) = "${note.pages.first().id}/$width"

    /** The small picture of [note] if it is made already, so that a card seen before never blinks. */
    fun thumbnailReady(note: Notebook, width: Int): Image? {
        val page = note.pages.firstOrNull() ?: return null
        return synchronized(thumbnails) { thumbnails[small(note, width)] }?.takeIf { it.first === page }?.second
    }

    /** The first page of [note] as a small picture, [width] pixels wide and as high as [thumbnailRatio] says. */
    suspend fun thumbnail(note: Notebook, width: Int): Image? {
        val page = note.pages.firstOrNull() ?: return null
        thumbnailReady(note, width)?.let { return it }
        return withContext(Dispatchers.Default) {
            workers.withPermit {
                val height = (width * note.thumbnailRatio).roundToInt()
                val surface = Surface.makeRasterN32Premul(width, height)
                val canvas = surface.canvas
                // Not kept as a page picture: a library shows many first pages and opens few.
                val picture = ready(page) ?: record(page, note.pageRatio)
                canvas.clear(com.allient.folio.PagePaper.argb(page.paperColor))
                if (note.endlessPage != null) {
                    // Its top, as wide as it is.
                    val scale = width / PAGE_UNITS
                    canvas.scale(scale, scale)
                    PagePainter(images).drawInfinitePaper(canvas, page.template, PAGE_UNITS, 0f, 0f, PAGE_UNITS, height / scale, scale)
                } else if (note.infiniteCanvas) {
                    val box = bounds(page, note.pageRatio)
                    val scale = minOf(width / box.width, height / box.height) * .92f
                    canvas.translate((width - box.width * scale) / 2f - box.left * scale, (height - box.height * scale) / 2f - box.top * scale)
                    canvas.scale(scale, scale)
                    PagePainter(images).drawInfinitePaper(canvas, page.template, PAGE_UNITS, box.left - width / scale, box.top - height / scale, box.right + width / scale, box.bottom + height / scale, scale)
                } else canvas.scale(width / PAGE_UNITS, width / PAGE_UNITS)
                canvas.drawPicture(picture)
                surface.makeImageSnapshot()
            }.also { synchronized(thumbnails) { thumbnails[small(note, width)] = page to it } }
        }
    }

    companion object {
        private const val COVER_EDGE = 720f
        /** What a page covers, in page units: the page itself, or everything on an infinite canvas. */
        fun bounds(page: NotebookPage, ratio: Float): Rect {
            if (!page.template.startsWith("inf-")) return Rect(0f, 0f, PAGE_UNITS, PAGE_UNITS * ratio)
            // An endless page has its two sides and its top.
            if (InfinitePaper.fixedWidth(page.template)) return Rect(0f, 0f, PAGE_UNITS, PAGE_UNITS * ratio * page.endlessSheets())
            val box = worldContentBox(page)
            val margin = PAGE_UNITS * .02f
            return Rect(box.left * PAGE_UNITS - margin, box.top * PAGE_UNITS * ratio - margin, box.right * PAGE_UNITS + margin, box.bottom * PAGE_UNITS * ratio + margin)
        }
    }
}
