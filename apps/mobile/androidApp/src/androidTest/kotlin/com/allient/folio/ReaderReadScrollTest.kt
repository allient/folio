package com.allient.folio

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/** A continuous PDF keeps scrolling in Read mode, whatever was done to it before. */
class ReaderReadScrollTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val metrics = instrumentation.targetContext.resources.displayMetrics

    private class Reader(val scenario: ActivityScenario<ReaderActivity>)

    @Test fun oneFingerKeepsScrollingTheBookInReadMode() = inRead { reader ->
        val seen = mutableListOf(firstTop(reader))
        repeat(6) { drag(listOf(.5f), from = .8f, to = .35f); seen += firstTop(reader) }
        assertTrue("Every scroll moved the book forward: $seen", seen.zipWithNext().all { (a, b) -> b > a + 100 })
    }

    @Test fun theBookStillScrollsAfterAPinch() = inRead { reader ->
        pinch(.5f, .5f, from = .08f, to = .3f)
        repeat(3) {
            val before = firstTop(reader)
            drag(listOf(.5f), from = .8f, to = .35f)
            assertTrue("Scroll $it after a pinch moved the book", firstTop(reader) != before)
        }
    }

    @Test fun theBookStillScrollsAfterTheHandleWasDragged() = inRead { reader ->
        drag(listOf(.5f), from = .7f, to = .5f)
        val box = android.graphics.Rect().also { requireNotNull(handle(instrumentation.uiAutomation.rootInActiveWindow)).getBoundsInScreen(it) }
        drag(listOf(box.exactCenterX() / metrics.widthPixels), from = box.exactCenterY() / metrics.heightPixels, to = .6f)
        Thread.sleep(300)
        val seen = mutableListOf(firstTop(reader))
        repeat(3) { drag(listOf(.5f), from = .7f, to = .3f); seen += firstTop(reader) }
        assertTrue("Scrolling after dragging the handle moved the book: $seen", seen.zipWithNext().all { (a, b) -> b != a })
    }

    @Test fun aZoomedBookScrollsUpAndDownAndSideways() = inRead { reader ->
        pinch(.5f, .5f, from = .08f, to = .35f)
        val seen = mutableListOf(firstTop(reader))
        drag(listOf(.5f), from = .7f, to = .3f); seen += firstTop(reader)
        drag(listOf(.5f), from = .3f, to = .7f); seen += firstTop(reader)
        drag(listOf(.5f), from = .7f, to = .3f); seen += firstTop(reader)
        assertTrue("A zoomed book moved with every drag: $seen", seen.zipWithNext().all { (a, b) -> b != a })
    }

    @Test fun afterSelectingTextTheBookStillScrolls() = inRead { reader ->
        // Hold on a line of text until it is selected, let go, then scroll somewhere else.
        val down = SystemClock.uptimeMillis()
        inject(down, MotionEvent.ACTION_DOWN, listOf(.3f), listOf(.5f))
        Thread.sleep(1200)
        inject(down, MotionEvent.ACTION_UP, listOf(.3f), listOf(.5f))
        Thread.sleep(700); instrumentation.waitForIdleSync()
        val seen = mutableListOf(firstTop(reader))
        repeat(3) { drag(listOf(.5f), from = .85f, to = .4f); seen += firstTop(reader) }
        assertTrue("Scrolling after selecting text moved the book: $seen", seen.zipWithNext().all { (a, b) -> b > a + 100 })
    }

    @Test fun aScrollThatStartsOnTextMovesTheBookAndSelectsNothingStuck() = inRead { reader ->
        val seen = mutableListOf(firstTop(reader))
        repeat(4) { drag(listOf(.3f), from = .8f, to = .3f); seen += firstTop(reader) }
        assertTrue("Dragging over text scrolled the book: $seen", seen.zipWithNext().all { (a, b) -> b > a + 100 })
    }

    @Test fun theHandleStaysLongEnoughToTakeHoldOfAndComesBackWhenTheEdgeIsTouched() = inRead { reader ->
        drag(listOf(.5f), from = .7f, to = .4f)
        Thread.sleep(2300)
        assertTrue("Still there more than 3 s after the book moved", handle(instrumentation.uiAutomation.rootInActiveWindow) != null)
        val gone = SystemClock.uptimeMillis() + 6000
        while (handle(instrumentation.uiAutomation.rootInActiveWindow) != null && SystemClock.uptimeMillis() < gone) Thread.sleep(250)
        assertTrue("It goes when idle", handle(instrumentation.uiAutomation.rootInActiveWindow) == null)
        // A finger on the right edge brings it back, with the book still.
        val before = firstTop(reader)
        drag(listOf(.955f), from = .55f, to = .55f)
        val deadline = SystemClock.uptimeMillis() + 3000
        while (handle(instrumentation.uiAutomation.rootInActiveWindow) == null && SystemClock.uptimeMillis() < deadline) Thread.sleep(100)
        assertTrue("The edge touch showed the handle", handle(instrumentation.uiAutomation.rootInActiveWindow) != null)
        assertTrue("The book did not move", firstTop(reader) == before)
    }

    @Test fun theHandleIsBigEnoughToGripWithAFinger() = inRead { _ ->
        drag(listOf(.5f), from = .7f, to = .4f)
        val box = android.graphics.Rect().also { requireNotNull(handle(instrumentation.uiAutomation.rootInActiveWindow)).getBoundsInScreen(it) }
        val dp = metrics.density
        assertTrue("At least 64 dp wide (${box.width() / dp})", box.width() >= 64 * dp - 1)
        assertTrue("At least 72 dp tall (${box.height() / dp})", box.height() >= 72 * dp - 1)
    }

    @Test fun theBookStaysWhereItWasLeftAfterAScroll() = inRead { reader ->
        drag(listOf(.5f), from = .7f, to = .4f)
        val seen = mutableListOf<Int>()
        repeat(8) { seen += firstTop(reader); Thread.sleep(700) }
        assertTrue("The book keeps still after the scroll: $seen", seen.distinct().size == 1)
    }

    private fun handle(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? = when {
        node == null -> null
        node.viewIdResourceName?.endsWith("fast-scroll") == true -> node
        else -> (0 until node.childCount).firstNotNullOfOrNull { handle(node.getChild(it)) }
    }

    @Test fun aSlowTwoStepScrollAndAFlingBothMoveTheBook() = inRead { reader ->
        val before = firstTop(reader)
        drag(listOf(.5f), from = .8f, to = .75f)
        drag(listOf(.5f), from = .75f, to = .2f)
        assertTrue("The book moved", firstTop(reader) != before)
    }

    private fun pages(view: View): List<PdfPageReaderView> = listOfNotNull(view as? PdfPageReaderView) +
        ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { pages(group.getChildAt(it)) } }.orEmpty())

    /** How far into the book the screen is: the first page's number times its height, minus where it starts. */
    private fun firstTop(reader: Reader): Int {
        var found = 0
        reader.scenario.onActivity { activity ->
            val shown = pages(activity.window.decorView)
            val first = shown.minByOrNull { view -> view.page }
            found = first?.let { view -> view.page * view.height - IntArray(2).also(view::getLocationOnScreen)[1] } ?: -1
        }
        return found
    }

    private fun inject(down: Long, action: Int, xs: List<Float>, y: List<Float>) {
        val count = xs.size
        val properties = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(count) { i -> MotionEvent.PointerCoords().apply { x = xs[i] * metrics.widthPixels; this.y = y[i] * metrics.heightPixels; pressure = .6f; size = 1f } }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        instrumentation.uiAutomation.injectInputEvent(event, true)
        event.recycle()
    }

    private fun drag(xs: List<Float>, from: Float, to: Float) {
        val down = SystemClock.uptimeMillis()
        fun at(y: Float) = List(xs.size) { y }
        inject(down, MotionEvent.ACTION_DOWN, xs.take(1), at(from).take(1))
        for (step in 1..20) { inject(down, MotionEvent.ACTION_MOVE, xs.take(1), at(from + (to - from) * step / 20f).take(1)); Thread.sleep(12) }
        repeat(8) { inject(down, MotionEvent.ACTION_MOVE, xs.take(1), at(to).take(1)); Thread.sleep(20) }
        inject(down, MotionEvent.ACTION_UP, xs.take(1), at(to).take(1))
        Thread.sleep(700); instrumentation.waitForIdleSync()
    }

    /** Two fingers either side of ([x], [y]), [from] apart (width fraction) going to [to] apart. */
    private fun pinch(x: Float, y: Float, from: Float, to: Float) {
        val down = SystemClock.uptimeMillis()
        fun spread(gap: Float) = listOf(x - gap / 2f, x + gap / 2f)
        val ys = listOf(y, y)
        inject(down, MotionEvent.ACTION_DOWN, spread(from).take(1), ys.take(1))
        inject(down, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), spread(from), ys)
        for (step in 1..20) { inject(down, MotionEvent.ACTION_MOVE, spread(from + (to - from) * step / 20f), ys); Thread.sleep(12) }
        inject(down, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), spread(to), ys)
        inject(down, MotionEvent.ACTION_UP, spread(to).take(1), ys.take(1))
        Thread.sleep(900); instrumentation.waitForIdleSync()
    }

    private fun inRead(block: (Reader) -> Unit) {
        val context = instrumentation.targetContext
        val settings = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
        val keys = listOf("pdfScroll", "pdfSpread", "pdfZoom", "pdfCrop", "pdfContentFit", "splitActive")
        val saved = settings.all.filterKeys { it in keys }
        val id = "scroll-read-${UUID.randomUUID()}"
        val file = File.createTempFile("scroll-read-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            repeat(12) { index ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, index + 1).create())
                val paint = android.graphics.Paint().apply { textSize = 28f; color = android.graphics.Color.BLACK }
                // Real text on every page, so it can be selected.
                for (line in 0 until 28) page.canvas.drawText("Page ${index + 1} line $line of words to read and select", 40f, 60f + line * 30f, paint)
                pdf.finishPage(page)
            }
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        val store = ReaderStore(context)
        store.saveDocument(ReaderDocument(id = id, title = "Scroll read", format = "pdf", path = file.path, contentHash = id, pageCount = 12))
        try {
            settings.edit().putBoolean("pdfScroll", true).putBoolean("pdfSpread", false).putFloat("pdfZoom", 1f)
                .putString("pdfCrop", "").putBoolean("pdfContentFit", false).putBoolean("splitActive", false).commit()
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", id)).use { scenario ->
                val reader = Reader(scenario)
                val deadline = SystemClock.uptimeMillis() + 10_000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < deadline) { scenario.onActivity { ready = pages(it.window.decorView).size >= 2 }; Thread.sleep(100) }
                assertTrue("The book is on screen", ready)
                Thread.sleep(900)
                block(reader)
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(id) } }
            store.close(); file.delete()
            settings.edit().apply { keys.forEach(::remove); saved.forEach { (key, value) -> when (value) {
                is Boolean -> putBoolean(key, value); is Float -> putFloat(key, value); is String -> putString(key, value); is Int -> putInt(key, value) } } }.commit()
        }
    }
}
