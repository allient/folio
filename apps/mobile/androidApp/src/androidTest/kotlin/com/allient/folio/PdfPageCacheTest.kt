package com.allient.folio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Ignore
import org.junit.Test
import java.io.File
import java.util.UUID

/** Page cache, placeholders and preloading of the PDF reader (continuous scroll without blank pages). */
class PdfPageCacheTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun book(pages: Int): File {
        val file = File.createTempFile("page-cache-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            repeat(pages) { n ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, n + 1).create())
                val paint = Paint().apply { textSize = 24f; isAntiAlias = true }
                for (line in 0 until 30) page.canvas.drawText("Folio page cache test page ${n + 1} line $line words words", 30f, 60f + line * 28f, paint)
                pdf.finishPage(page)
            }
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        return file
    }
    private fun bitmap(side: Int) = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    private fun key(page: Int, width: Int = 100, signature: Int = 0, owner: Long = 1) = PdfPageCache.Key(owner, page, width, signature)

    @Test fun aCachedPageIsFoundAndAnotherIsNot() {
        val cache = PdfPageCache(4 * 1024 * 1024); val image = bitmap(100)
        assertNull(cache.get(key(1))); assertTrue(cache.put(key(1), image))
        assertSame(image, cache.get(key(1))); assertNull(cache.get(key(2))); assertNull(cache.get(key(1, width = 112)))
    }

    @Test fun theCacheNeverHoldsMoreBytesThanItsBudget() {
        val cache = PdfPageCache(2 * 1024 * 1024)  // a 400 x 400 page is 640 KB
        repeat(12) { assertTrue(cache.put(key(it), bitmap(400)) ); assertTrue("bytes ${cache.bytes()}", cache.bytes() <= cache.maxBytes) }
        assertEquals(3, cache.count()); assertNotNull(cache.get(key(11))); assertNull(cache.get(key(0)))
    }

    @Test fun aPageThatWouldTakeMoreThanHalfTheBudgetIsNotKept() {
        val cache = PdfPageCache(1024 * 1024)
        assertFalse(cache.put(key(1), bitmap(600))); assertEquals(0, cache.count())
    }

    @Test fun evictionNeverRecyclesABitmapAViewMayStillDraw() {
        val cache = PdfPageCache(1024 * 1024); val shown = bitmap(300)
        cache.put(key(1), shown); repeat(6) { cache.put(key(10 + it), bitmap(300)) }
        assertNull(cache.get(key(1))); assertFalse("evicted but still drawable", shown.isRecycled)
        cache.clear(); assertFalse(shown.isRecycled)
    }

    @Test fun changingTheImageAdjustmentsDropsTheOldPagesButOtherBooksStay() {
        val cache = PdfPageCache(8 * 1024 * 1024)
        cache.put(key(1, signature = 5), bitmap(100)); cache.put(key(2, signature = 6), bitmap(100)); cache.put(key(1, signature = 5, owner = 2), bitmap(100))
        cache.retainSignature(1, 6)
        assertNull(cache.get(key(1, signature = 5))); assertNotNull(cache.get(key(2, signature = 6))); assertNotNull(cache.get(key(1, signature = 5, owner = 2)))
    }

    @Test fun smoothingDoesNotChangeTheSignatureButThePixelSettingsDo() {
        assertEquals(ReaderImageAdjustments().pixelSignature(), ReaderImageAdjustments(smoothing = false).pixelSignature())
        assertNotEquals(ReaderImageAdjustments().pixelSignature(), ReaderImageAdjustments(embolden = 1).pixelSignature())
        assertNotEquals(ReaderImageAdjustments(sharpen = 1).pixelSignature(), ReaderImageAdjustments(bleach = 1).pixelSignature())
    }

    @Test fun preloadTargetsAreAtMostTwoAheadAndOneBehind() {
        assertEquals(listOf(7, 8, 4), PdfPagePreloader.sharpTargets(5, 6, 1, 100))
        assertEquals(listOf(4, 3, 7), PdfPagePreloader.sharpTargets(5, 6, -1, 100))
        assertEquals(listOf(1, 2), PdfPagePreloader.sharpTargets(0, 0, 1, 3).let { listOf(it[0], it[1]) })
        assertEquals(16, PdfPagePreloader.thumbTargets(20, 21, 100).size)
        assertTrue(PdfPagePreloader.thumbTargets(0, 1, 5).all { it in 0..4 })
    }

    @Test fun aSessionRendersEachPageOnceAndRendersAgainWhenAdjustmentsChange() {
        PdfPageCache.clearAll(); val file = book(3); val session = PdfReaderSession(file)
        try {
            val plain = ReaderImageAdjustments()
            val first = runBlocking { session.renderAdjusted(1, 400, plain) }
            assertSame(first, runBlocking { session.renderAdjusted(1, 400, plain) })
            assertSame(first, session.cachedSharp(1, 400, plain))
            assertSame("smoothing only filters the drawing", first, session.cachedSharp(1, 400, ReaderImageAdjustments(smoothing = false)))
            assertNull(session.cachedSharp(1, 400, ReaderImageAdjustments(embolden = 2)))
            assertNull(session.cachedSharp(1, 416, plain))
            session.close()
            assertNull("closing the book empties its pages", PdfPageCache.sharp.get(PdfPageCache.Key(0, 1, 400, 0)))
            assertEquals(0, PdfPageCache.sharp.count())
        } finally { session.close(); file.delete(); PdfPageCache.clearAll() }
    }

    @Test fun aPlaceholderIsSmallAndCheaperThanTheSharpPageAndNotBlank() {
        PdfPageCache.clearAll(); val file = book(2); val session = PdfReaderSession(file)
        try {
            val t0 = System.nanoTime(); val thumb = session.renderThumb(0); val thumbMs = (System.nanoTime() - t0) / 1e6
            val t1 = System.nanoTime(); val sharp = runBlocking { session.renderAdjusted(0, 1200, ReaderImageAdjustments()) }; val sharpMs = (System.nanoTime() - t1) / 1e6
            android.util.Log.i("PdfPageCache", "thumb ${thumb.width}x${thumb.height} ${thumb.config} ${thumb.allocationByteCount / 1024} KB in %.1f ms; sharp ${sharp.width}x${sharp.height} in %.1f ms".format(thumbMs, sharpMs))
            assertTrue(maxOf(thumb.width, thumb.height) <= PdfReaderSession.THUMB_SIDE)
            var dark = 0; for (x in 0 until thumb.width step 2) for (y in 0 until thumb.height step 2) if (Color.red(thumb.getPixel(x, y)) < 200) dark++
            assertTrue("the placeholder shows the page's text", dark > 20)
            assertSame(thumb, session.cachedThumb(0))
            assertTrue(PdfPageCache.thumbs.bytes() <= PdfPageCache.thumbs.maxBytes)
        } finally { session.close(); file.delete(); PdfPageCache.clearAll() }
    }

    @Test fun thumbnailsStayWithinTheirOwnSmallBudget() {
        PdfPageCache.clearAll(); val file = book(60); val session = PdfReaderSession(file)
        try {
            repeat(60) { session.renderThumb(it) }
            assertTrue("${PdfPageCache.thumbs.bytes()} > ${PdfPageCache.thumbs.maxBytes}", PdfPageCache.thumbs.bytes() <= PdfPageCache.thumbs.maxBytes)
            assertTrue(PdfPageCache.thumbs.maxBytes <= 8 * 1024 * 1024)
        } finally { session.close(); file.delete(); PdfPageCache.clearAll() }
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private fun field(view: PdfPageReaderView, name: String): Any? = PdfPageReaderView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(view)

    private fun withView(pages: Int, check: (PdfPageReaderView, PdfReaderSession) -> Unit) {
        PdfPageCache.clearAll(); val file = book(pages); val session = PdfReaderSession(file)
        lateinit var view: PdfPageReaderView
        try {
            onMain {
                view = PdfPageReaderView(context)
                view.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 1000, 1400)
            }
            check(view, session)
        } finally {
            onMain { PdfPageReaderView::class.java.getDeclaredMethod("onDetachedFromWindow").apply { isAccessible = true }.invoke(view) }
            session.close(); file.delete(); PdfPageCache.clearAll()
        }
    }
    private fun until(timeout: Long = 8000, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeout; var ok = false
        while (!ok && System.currentTimeMillis() < deadline) { onMain { ok = condition() }; if (!ok) Thread.sleep(20) }
        return ok
    }

    @Test fun thePlaceholderGivesWayToTheSharpPageAndDoesNotStick() = withView(3) { view, session ->
        onMain { view.show(session, 0, emptyList()) }
        assertTrue("sharp page arrives", until { field(view, "bitmap") != null })
        onMain { assertNull("the placeholder is gone once the sharp page shows", field(view, "thumbnail")) }
        // Zoom and crop changes render again; the placeholder must not come back over a sharp page nor stay afterwards.
        onMain { view.setDisplay(2f, 0f, 1f, 0f) }
        Thread.sleep(300); assertTrue(until { field(view, "bitmap") != null && field(view, "thumbnail") == null })
        onMain { view.setLayout(true, android.graphics.RectF(.1f, .1f, .9f, .9f), 0f, true, false) }
        Thread.sleep(300); assertTrue(until { field(view, "bitmap") != null && field(view, "thumbnail") == null })
    }

    @Test fun aPageScrolledBackIsDrawnAtOnceFromTheCache() = withView(4) { view, session ->
        onMain { view.show(session, 0, emptyList()) }
        assertTrue(until { field(view, "bitmap") != null })
        val first = field(view, "bitmap")
        onMain { view.show(session, 1, emptyList()) }
        assertTrue(until { field(view, "bitmap") != null && field(view, "bitmap") !== first })
        onMain { view.show(session, 0, emptyList()) }
        // Same call: the scope runs on the main thread immediately, so a cached page needs no waiting.
        onMain { assertSame("page 0 is the cached bitmap, not a new render", first, field(view, "bitmap")) }
    }

    @Test fun thePlaceholderAloneShowsAtOnceForAPageThatIsNotRenderedYet() = withView(4) { view, session ->
        session.aspect(2); session.renderThumb(2)
        onMain { view.show(session, 2, emptyList()); assertNotNull(field(view, "thumbnail")); assertNull(field(view, "bitmap")) }
        assertTrue(until { field(view, "bitmap") != null }); onMain { assertNull(field(view, "thumbnail")) }
    }

    // ---- measuring tool ------------------------------------------------------------------------------------------

    private fun send(down: Long, action: Int, x: Float, y: Float) {
        val m = context.resources.displayMetrics
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x * m.widthPixels, y * m.heightPixels, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }
    private fun swipe(from: Float, to: Float, steps: Int, stepMs: Long, settleMs: Long) {
        val down = SystemClock.uptimeMillis(); send(down, MotionEvent.ACTION_DOWN, .5f, from)
        for (i in 1..steps) { send(down, MotionEvent.ACTION_MOVE, .5f, from + (to - from) * i / steps); Thread.sleep(stepMs) }
        send(down, MotionEvent.ACTION_UP, .5f, to); Thread.sleep(settleMs)
    }
    private fun used() = (android.os.Debug.getNativeHeapAllocatedSize() + Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }) / (1024 * 1024)

    private fun measure(label: String, preload: Boolean, thumbs: Boolean, flings: Boolean, drags: Int) {
        PdfPagePreloader.enabled = preload; PdfPageCache.thumbnailsEnabled = thumbs; PdfPageCache.clearAll()
        val settings = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
        val saved = settings.all.filterKeys { it in listOf("pdfScroll", "pdfSpread", "pdfZoom", "pdfCrop", "pdfContentFit", "splitActive") }
        val id = "cache-${UUID.randomUUID()}"; val file = book(150); val store = ReaderStore(context)
        store.saveDocument(ReaderDocument(id = id, title = "Cache", format = "pdf", path = file.path, contentHash = id, pageCount = 150))
        System.gc(); val before = used()
        try {
            settings.edit().putBoolean("pdfScroll", true).putBoolean("pdfSpread", false).putFloat("pdfZoom", 1f).putString("pdfCrop", "").putBoolean("pdfContentFit", false).putBoolean("splitActive", false).commit()
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", id)).use {
                Thread.sleep(2500); val baseline = used(); var peak = baseline
                PdfPageStats.reset()
                repeat(drags) {
                    if (flings) swipe(.85f, .15f, 4, 8, 350) else swipe(.8f, .2f, 14, 12, 120)
                    peak = maxOf(peak, used())
                }
                Thread.sleep(400)
                System.gc(); System.runFinalization(); System.gc(); val retained = used()
                val seen = PdfPageStats.sharp.get() + PdfPageStats.placeholder.get() + PdfPageStats.blank.get()
                android.util.Log.i("PdfPageCache", "$label: pages shown=$seen sharp=${PdfPageStats.sharp.get()} placeholder=${PdfPageStats.placeholder.get()} blank=${PdfPageStats.blank.get()}; MB before=$before baseline=$baseline peak=$peak (+${peak - baseline}) after=${used()} retainedAfterGc=$retained; sharpCache=${PdfPageCache.sharp.bytes() / 1024}KB thumbs=${PdfPageCache.thumbs.bytes() / 1024}KB")
            }
        } finally {
            PdfPagePreloader.enabled = true; PdfPageCache.thumbnailsEnabled = true
            runBlocking { ReaderWrites.ordered { store.deleteDocument(id) } }; store.close(); file.delete()
            settings.edit().apply { listOf("pdfScroll", "pdfSpread", "pdfZoom", "pdfCrop", "pdfContentFit", "splitActive").forEach(::remove); saved.forEach { (k, v) -> when (v) { is String -> putString(k, v); is Float -> putFloat(k, v); is Boolean -> putBoolean(k, v) } } }.commit()
        }
    }

    @Ignore("measuring tool: remove to run")
    @Test fun scrollMeasurements() {
        measure("steady none     ", preload = false, thumbs = false, flings = false, drags = 110)
        measure("steady preload  ", preload = true, thumbs = false, flings = false, drags = 110)
        measure("steady pre+thumb", preload = true, thumbs = true, flings = false, drags = 110)
        measure("flings none     ", preload = false, thumbs = false, flings = true, drags = 25)
        measure("flings preload  ", preload = true, thumbs = false, flings = true, drags = 25)
        measure("flings pre+thumb", preload = true, thumbs = true, flings = true, drags = 25)
    }
}
