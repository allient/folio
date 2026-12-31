package com.allient.folio

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/** Continuous PDF scroll in Read mode: one finger always scrolls the book, whatever happened before (GitHub issue 13). */
class ReaderReadScrollTest {
    @org.junit.Before fun longIdle() { FastScrollMetrics.idleMillis = 6_000 }
    @org.junit.After fun defaultIdle() { FastScrollMetrics.idleMillis = FastScrollMetrics.DEFAULT_IDLE_MILLIS }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val metrics get() = instrumentation.targetContext.resources.displayMetrics

    @Test fun oneFingerScrollsAfterOpeningTheBook() = inRead { scenario -> assertScrolls(scenario, "after opening") }

    @Test fun oneFingerScrollsAgainAfterAPenWasPickedAndReadModeCameBack() = inRead { scenario ->
        pickPen(); await { tool(scenario) == "Pen" }
        click("reader-read"); await { tool(scenario) == "Read" }
        Thread.sleep(600)
        assertScrolls(scenario, "after pen and back to Read")
    }

    @Test fun oneFingerScrollsAfterAPinchZoom() = inRead { scenario ->
        pinch(.4f, .6f, .25f, .75f)
        assertScrolls(scenario, "after a pinch")
    }

    @Test fun oneFingerScrollsAfterRecreation() = inRead { scenario ->
        scenario.recreate(); await { onScreen(scenario).size >= 2 }; Thread.sleep(600)
        assertScrolls(scenario, "after recreation")
    }

    @Test fun oneFingerScrollsAfterALongPress() = inRead { scenario ->
        hold(.5f, .6f, 900)
        // Below the word and its handles: the toolbar above it takes the touches it gets.
        assertScrolls(scenario, "after a long press", from = .85f, to = .55f)
    }

    @Test fun oneFingerScrollsAfterTwoScrollsInARow() = inRead { scenario ->
        assertScrolls(scenario, "first"); assertScrolls(scenario, "second", from = .25f, to = .55f)
    }

    @Test fun oneFingerScrollsAfterAPenStrokeAndBackToRead() = inRead { scenario ->
        pickPen(); await { tool(scenario) == "Pen" }
        drag(.4f, .6f, .5f, MotionEvent.TOOL_TYPE_STYLUS)
        click("reader-show-bar") // The bar hides at the first stroke.
        click("reader-read"); await { tool(scenario) == "Read" }
        Thread.sleep(1200)
        assertScrolls(scenario, "after a pen stroke and back to Read")
    }

    @Test fun oneFingerScrollsWhileTheControlsShow() = inRead { scenario ->
        // A tap in the middle shows or hides the controls; with them showing the book still scrolls.
        hold(.5f, .4f, 60)
        if (find("reader-read") == null) hold(.5f, .4f, 60)
        await { find("reader-read") != null }
        assertScrolls(scenario, "with the controls showing")
    }

    @Test fun oneFingerScrollsAfterAStylusDragInReadMode() = inRead { scenario ->
        drag(.4f, .6f, .5f, MotionEvent.TOOL_TYPE_STYLUS)
        Thread.sleep(1200)
        assertScrolls(scenario, "after a stylus drag in Read")
    }

    @Test fun oneFingerScrollsAfterASelectionThenATapElsewhere() = inRead { scenario ->
        hold(.5f, .35f, 900)
        hold(.8f, .8f, 60)
        assertScrolls(scenario, "after a selection and a tap")
    }

    private fun assertScrolls(scenario: ActivityScenario<ReaderActivity>, what: String, from: Float = .55f, to: Float = .25f) {
        val before = onScreen(scenario).map { it.first to it.second }
        drag(.5f, from, to)
        val after = onScreen(scenario).map { it.first to it.second }
        val moved = before.any { (page, top) -> after.firstOrNull { it.first == page }?.let { kotlin.math.abs(it.second - top) > 100 } == true }
        assertTrue("One finger scrolls the book $what ($before -> $after) tree: ${describe()}", moved)
    }

    private fun describe(node: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow, depth: Int = 0): String {
        if (node == null) return ""
        val r = android.graphics.Rect().also(node::getBoundsInScreen)
        val self = if (node.isScrollable) "[${node.className?.toString()?.substringAfterLast('.')} id=${node.viewIdResourceName?.substringAfterLast('/')} scr=${node.isScrollable} ${r.flattenToString()}]" else ""
        return self + (0 until node.childCount).joinToString("") { describe(node.getChild(it), depth + 1) }
    }

    private fun tool(scenario: ActivityScenario<ReaderActivity>): String { var t = ""; scenario.onActivity { t = pages(it.window.decorView).firstOrNull()?.tool.orEmpty() }; return t }

    private fun pickPen() {
        val now = SystemClock.uptimeMillis()
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
            instrumentation.sendKeySync(KeyEvent(now, now, action, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS))
        }
    }

    /** Looks through every window: the reader's controls are a window of their own above the book. */
    private fun find(id: String): AccessibilityNodeInfo? {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        return find(id, automation.rootInActiveWindow) ?: automation.windows.firstNotNullOfOrNull { window -> window.root?.let { find(id, it) } }
    }

    private fun find(id: String, node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
        node == null -> null
        node.viewIdResourceName?.endsWith(id) == true -> node
        else -> (0 until node.childCount).firstNotNullOfOrNull { find(id, node.getChild(it)) }
    }

    private fun handleBounds() = find("fast-scroll")?.let { node -> android.graphics.Rect().also(node::getBoundsInScreen) }
    private fun dp(value: Float) = value * metrics.density

    /**
     * Moves the book so the handle shows; true when it was found. It is there only for a moment after the book moves,
     * so a try that finds it gone (a cold start is slow) moves the book again.
     */
    private fun bringUpHandle(scenario: ActivityScenario<ReaderActivity>): Boolean {
        repeat(3) {
            drag(.5f, .55f, .45f)
            val deadline = SystemClock.uptimeMillis() + 3_000
            while (SystemClock.uptimeMillis() < deadline) { if (handleBounds() != null) return true; Thread.sleep(50) }
        }
        return false
    }

    @Test fun theHandleIsAWideTallTarget() = inRead { scenario ->
        bringUpHandle(scenario)
        val b = requireNotNull(handleBounds())
        assertTrue("Wide enough to grip: ${b.width() / metrics.density} dp", b.width() >= dp(56f))
        assertTrue("Tall enough to grip: ${b.height() / metrics.density} dp", b.height() >= dp(72f))
    }

    @Test fun theHandleShowsOnlyWhileTheBookMovesAndFadesSoonAfter() = inRead { scenario ->
        // The real time is 1.5 s; this leaves room for the test to look in between.
        FastScrollMetrics.idleMillis = 3_000
        assertTrue("There while the book was moving", bringUpHandle(scenario))
        await(6000) { handleBounds() == null }
        assertTrue("Gone soon after the book stopped", handleBounds() == null)
    }

    @Test fun theHandleIsNotOnScreenWhenTheBookOpens() = inRead { scenario ->
        FastScrollMetrics.idleMillis = FastScrollMetrics.DEFAULT_IDLE_MILLIS
        // Nothing has moved yet: the handle is for scrolling, so it is not shown just because a book is open.
        Thread.sleep(2500)
        assertTrue("The handle showed with nothing moving", handleBounds() == null)
    }

    @Test fun aTouchAtTheRightEdgeBringsTheHandleUp() = inRead { scenario ->
        FastScrollMetrics.idleMillis = 2_000
        bringUpHandle(scenario)
        await(8000) { handleBounds() == null }
        hold(.985f, .5f, 80)
        await { handleBounds() != null }
    }

    @Test fun theHandleStaysWhileAFingerRestsOnIt() = inRead { scenario ->
        FastScrollMetrics.idleMillis = 4_000
        bringUpHandle(scenario)
        val b = requireNotNull(handleBounds())
        val x = b.exactCenterX() / metrics.widthPixels; val y = b.exactCenterY() / metrics.heightPixels
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, listOf(x to y))
        // Longer than the time it stays after the book stops.
        Thread.sleep(6_000)
        val still = handleBounds() != null
        send(down, MotionEvent.ACTION_UP, listOf(x to y))
        assertTrue("A finger on the handle keeps it", still)
    }

    @Test fun aGripBesideTheVisibleThumbStillDragsTheBook() = inRead { scenario ->
        bringUpHandle(scenario)
        val b = requireNotNull(handleBounds())
        // Left part of the target: well away from the slim thumb that is drawn at its right end.
        val x = (b.left + dp(8f)) / metrics.widthPixels; val y = b.exactCenterY() / metrics.heightPixels
        drag(x, y, .93f)
        assertTrue("The last page is on screen", onScreen(scenario).any { it.first == 5 })
    }

    @Test fun theHandleDragsTheBookWhileTheControlsShow() = inRead { scenario ->
        hold(.5f, .4f, 60)
        await { find("reader-read") != null }
        drag(.5f, .55f, .45f)
        // The handle is in the window under the controls, so it is found by where it sits near the top of its track.
        drag((metrics.widthPixels - dp(32f)) / metrics.widthPixels, 150f / metrics.heightPixels, .93f)
        assertTrue("The last page is on screen", onScreen(scenario).any { it.first == 5 })
    }

    @Test fun aShortBookStillGetsAHandle() = inRead(pageCount = 3) { scenario ->
        bringUpHandle(scenario)
    }


    // Issue #49: on a wide screen the scrolling view always filled the width, so a page could never be seen whole.

    @Test fun onAWideScreenThePageShowsWholeAndCanBeZoomedOutAgain() = wide { inRead(shown = 1) { scenario ->
        assertWhole(scenario, "when the book opens")
        pinch(.4f, .6f, .25f, .75f)
        assertTrue("Zoomed in: ${height(scenario)} of ${metrics.heightPixels}", height(scenario) > metrics.heightPixels * 1.3f)
        pinch(.2f, .8f, .45f, .55f)
        assertWhole(scenario, "after pinching out")
    } }

    @Test fun theScrollingViewKeepsItsZoom() = wide { inRead(shown = 1) { scenario ->
        pinch(.4f, .6f, .3f, .7f)
        val chosen = height(scenario)
        assertTrue("Zoomed in: $chosen", chosen > metrics.heightPixels * 1.2f)
        // To single page and back to scrolling: the zoom used to start over.
        if (find("reader-format") == null) hold(.5f, .5f, 60)
        click("reader-format"); click("reader-single-page"); click("reader-scrolling-view")
        await { kotlin.math.abs(height(scenario) - chosen) <= 4 }
        // The next book, or the same one opened again, reads the saved zoom.
        val settings = instrumentation.targetContext.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
        assertTrue("Saved: ${settings.all}", settings.getFloat("pdfScrollZoom", 0f) > 0f)
        scenario.recreate(); await { onScreen(scenario).isNotEmpty() }
        await { kotlin.math.abs(height(scenario) - chosen) <= 4 }
    } }

    private fun height(scenario: ActivityScenario<ReaderActivity>) = onScreen(scenario).maxOf { it.third - it.second }

    private fun assertWhole(scenario: ActivityScenario<ReaderActivity>, what: String) {
        val height = height(scenario)
        var window = 0
        scenario.onActivity { window = it.window.decorView.height }
        assertTrue("The whole page fits the window $what: page $height, window $window", height in 1..window)
        assertTrue("It is as big as fits $what: page $height, window $window", height > window * .85f)
    }

    /** Runs [block] with the screen wider than tall, whatever the device's own shape is. */
    private fun wide(block: () -> Unit) {
        val automation = instrumentation.uiAutomation
        val resolver = instrumentation.targetContext.contentResolver
        fun setting(name: String) = android.provider.Settings.System.getInt(resolver, name, 0)
        val before = if (setting("accelerometer_rotation") == 1) android.app.UiAutomation.ROTATION_UNFREEZE else setting("user_rotation")
        try {
            for (rotation in listOf(android.app.UiAutomation.ROTATION_FREEZE_0, android.app.UiAutomation.ROTATION_FREEZE_90)) {
                automation.setRotation(rotation); Thread.sleep(1500)
                if (metrics.widthPixels > metrics.heightPixels) break
            }
            assertTrue("A wide screen", metrics.widthPixels > metrics.heightPixels)
            block()
        } finally { automation.setRotation(before); Thread.sleep(1000) }
    }

    private fun click(id: String) {
        await { find(id) != null }
        val bounds = android.graphics.Rect().also { requireNotNull(find(id)) { "No $id" }.getBoundsInScreen(it) }
        val now = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        Thread.sleep(500)
    }

    private fun send(down: Long, action: Int, points: List<Pair<Float, Float>>, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = tool } }
        val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].first * metrics.widthPixels; y = points[i].second * metrics.heightPixels; pressure = .6f; size = 1f } }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_TOUCHSCREEN, 0)
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }

    private fun drag(x: Float, from: Float, to: Float, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, listOf(x to from), tool)
        for (step in 1..20) { send(down, MotionEvent.ACTION_MOVE, listOf(x to from + (to - from) * step / 20f), tool); Thread.sleep(12) }
        repeat(8) { send(down, MotionEvent.ACTION_MOVE, listOf(x to to), tool); Thread.sleep(20) }
        send(down, MotionEvent.ACTION_UP, listOf(x to to), tool)
        Thread.sleep(700); instrumentation.waitForIdleSync()
    }

    private fun hold(x: Float, y: Float, ms: Long) {
        val down = SystemClock.uptimeMillis()
        send(down, MotionEvent.ACTION_DOWN, listOf(x to y)); Thread.sleep(ms)
        send(down, MotionEvent.ACTION_UP, listOf(x to y))
        Thread.sleep(700); instrumentation.waitForIdleSync()
    }

    /** Two fingers on the same row at [a] and [b] width fractions move to [c] and [d]. */
    private fun pinch(a: Float, b: Float, c: Float, d: Float) {
        val down = SystemClock.uptimeMillis(); val y = .6f
        send(down, MotionEvent.ACTION_DOWN, listOf(a to y))
        send(down, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(a to y, b to y))
        for (step in 1..15) { val t = step / 15f; send(down, MotionEvent.ACTION_MOVE, listOf((a + (c - a) * t) to y, (b + (d - b) * t) to y)); Thread.sleep(16) }
        send(down, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(c to y, d to y))
        send(down, MotionEvent.ACTION_UP, listOf(c to y))
        Thread.sleep(900); instrumentation.waitForIdleSync()
    }

    private fun pages(view: View): List<PdfPageReaderView> = listOfNotNull(view as? PdfPageReaderView) +
        ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { pages(group.getChildAt(it)) } }.orEmpty())

    private fun onScreen(scenario: ActivityScenario<ReaderActivity>): List<Triple<Int, Int, Int>> {
        var found = emptyList<Triple<Int, Int, Int>>()
        scenario.onActivity { activity -> found = pages(activity.window.decorView).map { view -> val at = IntArray(2).also(view::getLocationOnScreen); Triple(view.page, at[1], at[1] + view.height) } }
        return found
    }

    private fun await(timeout: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (!condition() && SystemClock.uptimeMillis() < deadline) Thread.sleep(100)
        assertTrue(condition())
    }

    private fun inRead(pageCount: Int = 6, shown: Int = 2, block: (ActivityScenario<ReaderActivity>) -> Unit) {
        val prefs = instrumentation.targetContext.getSharedPreferences("editor", Context.MODE_PRIVATE)
        val savedAway = prefs.all["penAwayPrimary"]
        prefs.edit().putString("penAwayPrimary", PenAwayAction.SwitchEraser.key).commit()
        try { inReadRun(pageCount, shown, block) } finally { prefs.edit().apply { if (savedAway is String) putString("penAwayPrimary", savedAway) else remove("penAwayPrimary") }.commit() }
    }

    private fun inReadRun(pageCount: Int, shown: Int, block: (ActivityScenario<ReaderActivity>) -> Unit) {
        val context = instrumentation.targetContext
        val settings = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
        val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
        val readerKeys = listOf("pdfScroll", "pdfSpread", "pdfZoom", "pdfScrollZoom", "pdfCrop", "pdfContentFit", "splitActive")
        val savedReader = settings.all.filterKeys { it in readerKeys }
        val savedFinger = editor.all[FingerDrawing.KEY]
        val id = "read-scroll-${UUID.randomUUID()}"
        val file = File.createTempFile("read-scroll-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            repeat(pageCount) { n ->
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, n + 1).create())
                val paint = android.graphics.Paint().apply { textSize = 28f }
                // Lines of text across the page, so a long press finds a word to select.
                for (line in 0 until 30) page.canvas.drawText("Folio reader scroll test page ${n + 1} line $line words words", 30f, 60f + line * 28f, paint)
                pdf.finishPage(page)
            }
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        val store = ReaderStore(context)
        store.saveDocument(ReaderDocument(id = id, title = "Read scroll", format = "pdf", path = file.path, contentHash = id, pageCount = pageCount))
        try {
            editor.edit().putBoolean(FingerDrawing.KEY, false).commit()
            settings.edit().remove("pdfScrollZoom").putBoolean("pdfScroll", true).putBoolean("pdfSpread", false).putFloat("pdfZoom", 1f).putString("pdfCrop", "").putBoolean("pdfContentFit", false).putBoolean("splitActive", false).commit()
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", id)).use { scenario ->
                await { onScreen(scenario).size >= shown }
                Thread.sleep(900)
                block(scenario)
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(id) } }
            store.close(); file.delete()
            settings.edit().apply { readerKeys.forEach(::remove); savedReader.forEach { (k, v) -> when (v) { is String -> putString(k, v); is Float -> putFloat(k, v); is Boolean -> putBoolean(k, v); is Int -> putInt(k, v) } } }.commit()
            editor.edit().apply { if (savedFinger is Boolean) putBoolean(FingerDrawing.KEY, savedFinger) else remove(FingerDrawing.KEY) }.commit()
        }
    }
}
