package com.allient.folio

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Rendered PDF pages kept in a byte-bounded LRU so a page that scrolls back into view (or was preloaded) shows at once.
 *
 * Ownership: the cache and the views only ever share bitmaps for reading. Nobody recycles a bitmap that came from, or went
 * into, a cache: eviction just drops the reference and the garbage collector frees the pixels once no view still draws
 * them. That is what keeps a view from drawing a recycled bitmap, and the price is that a few evicted bitmaps (at most one
 * per live view) outlive their entry. A cached bitmap is finished (image adjustments already applied) and never mutated.
 */
internal class PdfPageCache(val maxBytes: Int) {
    data class Key(val owner: Long, val page: Int, val width: Int, val signature: Int)

    private val lru = object : LruCache<Key, Bitmap>(maxBytes.coerceAtLeast(1)) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }
    fun get(key: Key): Bitmap? = lru.get(key)
    /** Stores [bitmap] unless it alone would take more than half the budget (it would just push everything else out). */
    fun put(key: Key, bitmap: Bitmap): Boolean {
        if (bitmap.allocationByteCount > maxBytes / 2) return false
        lru.put(key, bitmap); return true
    }
    fun clear() = lru.evictAll()
    fun clearOwner(owner: Long) { lru.snapshot().keys.forEach { if (it.owner == owner) lru.remove(it) } }
    /** Drops what was rendered with other image adjustments, which can never hit again. */
    fun retainSignature(owner: Long, signature: Int) { lru.snapshot().keys.forEach { if (it.owner == owner && it.signature != signature) lru.remove(it) } }
    fun bytes(): Int = lru.size()
    fun count(): Int = lru.snapshot().size

    companion object {
        const val SHARP_CAP_BYTES = 64 * 1024 * 1024
        /** Pages at reading size: at most 64 MB (the four pages of the single-page window, which weigh about 12 MB each with Fit Width on a tablet, or the preload window of the list) and 1/8 of the heap limit: at 1/10 a tablet with 512 MB refused the pages with wide margins, whose trimmed picture weighs 27 MB. */
        val sharp: PdfPageCache by lazy { PdfPageCache(minOf(SHARP_CAP_BYTES.toLong(), Runtime.getRuntime().maxMemory() / 8).toInt()) }
        fun clearAll() { sharp.clear() }

        /** Every cached bitmap is dropped at once: used when memory is low, a page failed for lack of it, or a book closes. */
        const val MIN_FREE_HEAP_BYTES = 48L * 1024 * 1024

        /**
         * Whether background work may use memory now: never on a low-RAM device or while the system reports low memory,
         * and not when less than [MIN_FREE_HEAP_BYTES] of the app's heap limit is free.
         */
        fun memoryAllows(context: Context): Boolean {
            val activity = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            if (activity.isLowRamDevice) return false
            if (ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }.lowMemory) return false
            val runtime = Runtime.getRuntime()
            return runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory()) >= MIN_FREE_HEAP_BYTES
        }
    }
}

/** What a page that came into view had to show (measuring aid; costs three counters). */
internal object PdfPageStats {
    val sharp = AtomicInteger(); val blank = AtomicInteger()
    fun reset() { sharp.set(0); blank.set(0) }
}

/** Pages preloaded around the visible ones, one at a time, so a newer request can cancel the rest between pages. */
internal object PdfPagePreloader {
    const val AHEAD = 2
    const val BEHIND = 1
    /** Switch for measuring what preloading adds; always on in the app. */
    @Volatile var enabled = true

    /** At most [AHEAD] pages beyond the visible ones in the scroll [direction] (1 forward, -1 back) and [BEHIND] on the other side, nearest first. */
    fun sharpTargets(first: Int, last: Int, direction: Int, count: Int): List<Int> {
        val forward = (1..AHEAD).map { last + it }; val back = (1..BEHIND).map { first - it }
        val ahead = if (direction >= 0) forward else (1..AHEAD).map { first - it }
        val behind = if (direction >= 0) back else (1..BEHIND).map { last + it }
        return (ahead + behind).filter { it in 0 until count }
    }

    /** [first] and [last] are places in the list ([PdfReaderSession.order]). [widthFor] gives the exact width the page's view will ask for, or null when that is not known: then the page is skipped. */
    suspend fun run(
        session: PdfReaderSession, context: Context, first: Int, last: Int, direction: Int, adjustments: ReaderImageAdjustments,
        widthFor: suspend (Int) -> Int?,
    ) {
        if (!enabled) return
        session.retainAdjustments(adjustments)
        for (place in sharpTargets(first, last, direction, session.pageCount)) {
            val page = session.order.at(place)
            currentCoroutineContext().ensureActive()
            if (!PdfPageCache.memoryAllows(context)) return
            val width = widthFor(page) ?: continue
            if (session.cachedSharp(page, width, adjustments) != null) continue
            if (!guarded { withContext(Dispatchers.IO) { session.renderAdjusted(page, width, adjustments) } }) return
        }
    }

    /** False when memory ran out: the caches are emptied and no user message is shown (nothing visible failed). */
    private suspend inline fun guarded(block: () -> Unit): Boolean {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: OutOfMemoryError) { PdfPageCache.clearAll(); return false }
        catch (error: Exception) { /* a page that cannot render is reported by its own view when it shows */ }
        return true
    }
}
