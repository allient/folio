package com.allient.folio

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.UUID

/** A Bluetooth pen's button (Page Down from a stylus) in the PDF reader, injected so Android routes it to the focused window. */
class ReaderPenKeyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var documentId = ""

    @Test fun penButtonSwitchesToThePenInReadModeWithTheControlsShown() = withReader(controls = true) { scenario ->
        press()
        awaitTool(scenario, "Pen")
        press()
        awaitTool(scenario, "Eraser")
    }

    @Test fun penButtonSwitchesToThePenInReadModeWithTheControlsHidden() = withReader(controls = false) { scenario ->
        press()
        awaitTool(scenario, "Pen")
    }

    @Test fun penButtonSwitchesFromTheLaserToThePen() = withReader(controls = true) { scenario ->
        tap("reader-laser-pointer")
        // Turning the laser on opens its options; a tap outside them (low on the page) closes them.
        val metrics = instrumentation.targetContext.resources.displayMetrics
        tapAt(metrics.widthPixels * .5f, metrics.heightPixels * .8f)
        press()
        awaitTool(scenario, "Pen")
    }

    /**
     * The pen writes (which puts the window in touch mode, where Android swallows a page key's press), then its button is
     * held while it draws over the line: the line is erased and the button's click (switch to the eraser) does not run.
     */
    @Test fun holdingThePenButtonWhileWritingErases() = withReader(controls = true) { scenario ->
        press()
        awaitTool(scenario, "Pen")
        stroke()
        awaitMarks(1)
        val down = android.os.SystemClock.uptimeMillis()
        send(KeyEvent.ACTION_DOWN, down, down)
        stroke()
        // A short press by its own clock, so only the stroke can have stopped the click.
        send(KeyEvent.ACTION_UP, down, down + 100)
        instrumentation.waitForIdleSync()
        awaitMarks(0)
        awaitTool(scenario, "Pen")
    }

    private fun stroke() {
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val y = metrics.heightPixels * .5f
        val start = android.os.SystemClock.uptimeMillis()
        fun inject(action: Int, x: Float) {
            val event = android.view.MotionEvent.obtain(start, android.os.SystemClock.uptimeMillis(), action, 1,
                arrayOf(android.view.MotionEvent.PointerProperties().apply { id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS }),
                arrayOf(android.view.MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        inject(android.view.MotionEvent.ACTION_DOWN, metrics.widthPixels * .3f)
        for (step in 1..10) inject(android.view.MotionEvent.ACTION_MOVE, metrics.widthPixels * (.3f + .04f * step))
        inject(android.view.MotionEvent.ACTION_UP, metrics.widthPixels * .7f)
        instrumentation.waitForIdleSync()
        Thread.sleep(500)
    }

    private fun awaitMarks(expected: Int) {
        val store = ReaderStore(instrumentation.targetContext)
        try {
            val deadline = android.os.SystemClock.uptimeMillis() + 10_000
            while (store.annotations(documentId).size != expected && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(50)
            assertEquals(expected, store.annotations(documentId).size)
        } finally { store.close() }
    }

    /** A real tap (it puts the window back in touch mode) on the control tagged [tag]. */
    private fun tap(tag: String) {
        fun search(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? = when {
            node == null -> null
            node.viewIdResourceName?.contains(tag) == true || node.contentDescription?.toString() == tag -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { search(node.getChild(it)) }
        }
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        var found = search(instrumentation.uiAutomation.rootInActiveWindow)
        while (found == null && android.os.SystemClock.uptimeMillis() < deadline) { Thread.sleep(100); found = search(instrumentation.uiAutomation.rootInActiveWindow) }
        val bounds = android.graphics.Rect().also { requireNotNull(found) { "No control $tag" }.getBoundsInScreen(it) }
        tapAt(bounds.exactCenterX(), bounds.exactCenterY())
    }

    private fun tapAt(x: Float, y: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
            val event = android.view.MotionEvent.obtain(now, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        Thread.sleep(800)
    }

    /** Android drops the press of a page key when it leaves touch mode: only the release arrives. It must act once. */
    @Test fun aPressWhoseDownAndroidDroppedActsOnReleaseAndAFullPressActsOnce() {
        val keys = mutableListOf<PenKey>()
        fun send(action: Int, downTime: Long) = handlePenAwayKey(KeyEvent(downTime, downTime, action, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS)) { keys += it; true }
        send(KeyEvent.ACTION_UP, 10)
        assertEquals(listOf(PenKey.Primary), keys)
        send(KeyEvent.ACTION_DOWN, 20); send(KeyEvent.ACTION_UP, 20)
        assertEquals(listOf(PenKey.Primary, PenKey.Primary), keys)
    }

    private fun press() {
        val now = android.os.SystemClock.uptimeMillis()
        listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { send(it, now, now) }
        instrumentation.waitForIdleSync()
    }

    private fun send(action: Int, downTime: Long, eventTime: Long) = instrumentation.sendKeySync(KeyEvent(downTime, eventTime, action,
        KeyEvent.KEYCODE_PAGE_DOWN, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS))

    private fun find(view: View): PdfPageReaderView? = view as? PdfPageReaderView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }

    private fun awaitTool(scenario: ActivityScenario<ReaderActivity>, expected: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        var tool: String? = null
        while (tool != expected && android.os.SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { tool = find(it.window.decorView)?.tool }
            if (tool != expected) Thread.sleep(50)
        }
        assertEquals(expected, tool)
        // Lets the window that holds key focus change before the next press.
        Thread.sleep(600)
        instrumentation.waitForIdleSync()
    }

    private fun withReader(controls: Boolean, block: (ActivityScenario<ReaderActivity>) -> Unit) {
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
        val previous = preferences.getString("penAwayPrimary", null)
        val id = "pen-key-${UUID.randomUUID()}"
        documentId = id
        val file = File.createTempFile("pen-key-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        try {
            pdf.finishPage(pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create()))
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
        val store = ReaderStore(context)
        store.saveDocument(ReaderDocument(id = id, title = "Pen key", format = "pdf", path = file.path, contentHash = id, pageCount = 1))
        try {
            preferences.edit().putString("penAwayPrimary", PenAwayAction.SwitchEraser.key).commit()
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", id)
                .putExtra("showReaderControls", controls)).use { scenario ->
                awaitTool(scenario, "Read")
                block(scenario)
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(id) } }
            store.close()
            file.delete()
            preferences.edit().apply { if (previous == null) remove("penAwayPrimary") else putString("penAwayPrimary", previous) }.commit()
        }
    }
}
