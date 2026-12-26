package com.allient.folio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Library thumbnails kept in memory, so a tile scrolled back into view (a sideways section row, the grid) shows at once
 * instead of drawing its page again or decoding its cover again, which made tiles flicker. Bitmaps are never recycled
 * here: an evicted one may still be on screen, and the garbage collector frees it.
 */
internal object ThumbnailCache {
    private class Page(val page: NotebookPage, val bitmap: Bitmap)

    private val pages = object : LruCache<String, Page>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Page) = value.bitmap.byteCount
    }
    private val covers = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** The page drawn at [width]×[height], if this exact page (same object, so same content) was drawn before. */
    fun page(page: NotebookPage, width: Int, height: Int): Bitmap? = pages["${page.id}:$width:$height"]?.takeIf { it.page === page }?.bitmap

    fun putPage(page: NotebookPage, width: Int, height: Int, bitmap: Bitmap) { pages.put("${page.id}:$width:$height", Page(page, bitmap)) }

    fun cover(key: String): Bitmap? = covers[key]

    /** Decodes a cover image at most [maxSide] pixels on its longer side (covers are shown small) and keeps it. Call off the main thread. */
    fun decodeCover(key: String, path: String, maxSide: Int = 720): Bitmap? {
        covers[key]?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        covers.put(key, bitmap)
        return bitmap
    }

    /** Two at a time: a library full of heavy pages must not take every core, or the memory of many bitmaps and Ink meshes at once. */
    private val renderer: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(2)

    /** The thread the last [render] drew on (a test checks it is never the main one). */
    @Volatile internal var lastRenderThread: Thread? = null

    /**
     * Draws [page] at [width]×[height] off the main thread and keeps it. A page of thousands of strokes builds a native Ink
     * mesh for each, which drawn inside Compose's draw pass (as it was) held the main thread for seconds: ANRs in the library
     * and the page manager. Returns the cached picture when this exact page was drawn before.
     */
    suspend fun render(page: NotebookPage, width: Int, height: Int, filesDir: File?, images: Map<String, Bitmap>): Bitmap {
        page(page, width, height)?.let { return it }
        return withContext(renderer) {
            lastRenderThread = Thread.currentThread()
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            NotebookRenderer.drawPage(android.graphics.Canvas(bitmap), page, width, height, filesDir, allowImageDecode = false, imageBitmaps = images)
            putPage(page, width, height, bitmap)
            bitmap
        }
    }

    /** The part of [page] a study card shows ([view]), drawn off the main thread. Not kept: a card is asked once. */
    suspend fun renderCard(page: NotebookPage, view: CardView, width: Int, height: Int, filesDir: File?, images: Map<String, Bitmap>): Bitmap = withContext(renderer) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(PagePaper.argb(if (page.template.startsWith("inf-")) InfinitePaper.parse(page.template)?.color.orEmpty() else page.paperColor))
        canvas.translate(-view.left, -view.top)
        NotebookRenderer.drawPage(canvas, page, view.pageWidth.toInt(), view.pageHeight.toInt(), filesDir, allowImageDecode = false, imageBitmaps = images, covers = false)
        bitmap
    }
}
