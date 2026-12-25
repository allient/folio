package com.allient.folio

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** A long notebook in the page manager: the side handle jumps to its end without touching the pages. */
class PageManagerScrollTest {
    @org.junit.After fun defaultIdle() { FastScrollMetrics.idleMillis = FastScrollMetrics.DEFAULT_IDLE_MILLIS }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun theHandleJumpsThroughTheGridAndTheList() {
        val pages = List(120) { NotebookPage() }
        val notebook = Notebook(title = "Long", pages = pages, lastViewedPageId = pages.first().id)
        val changed = mutableListOf<String>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Box(Modifier.semantics { testTagsAsResourceId = true }) {
                        NotebookPageManager(notebook, pages.first().id, onSelect = { changed += "open" }, onClose = {}, onAdd = {},
                            onPageAction = { _, action -> changed += action }, onMovePage = { _, _ -> changed += "move" })
                    }
                }
            }
            jumpToEnd()
            assertNotNull("Grid: the last page is on screen", await("Page 120 actions"))
            tap("List")
            jumpToEnd()
            assertNotNull("List: the last page is on screen", await("Page 120 actions"))
            assertEquals(emptyList<String>(), changed)
        }
    }

    /** Issue #37: only some pages as a PDF, from the manager opened ready to tick them. */
    @Test fun theTickedPagesBecomeOnePdf() {
        val pages = List(4) { NotebookPage() }
        val asked = mutableListOf<Pair<List<Int>, Boolean>>()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Box(Modifier.semantics { testTagsAsResourceId = true }) {
                        NotebookPageManager(Notebook(title = "Some", pages = pages), pages.first().id, onSelect = {}, onClose = {}, onAdd = {}, onPageAction = { _, _ -> },
                            onPdf = { ids, share -> asked += pages.indices.filter { pages[it].id in ids } to share }, startSelecting = true)
                    }
                }
            }
            tap("Select all"); tap("Selected pages as PDF"); tap("Share PDF")
            // Done: the manager shows its pages again, and Select starts anew.
            tap("pages-select"); tap("Page 2"); tap("Selected pages as PDF"); tap("Save PDF")
            assertNotNull(await("pages-select"))
        }
        assertEquals(listOf(listOf(0, 1, 2, 3) to true, listOf(1) to false), asked)
    }

    private fun jumpToEnd() {
        // The handle shows when the list moves or the edge is touched: touch the right edge, with time to find it.
        FastScrollMetrics.idleMillis = 8_000
        val width = instrumentation.targetContext.resources.displayMetrics.widthPixels
        val middle = instrumentation.targetContext.resources.displayMetrics.heightPixels / 2f
        val edge = SystemClock.uptimeMillis()
        Thread.sleep(800)
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            // A finger: the edge strip only answers to touch.
            val touch = MotionEvent.obtain(edge, SystemClock.uptimeMillis(), action, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }),
                arrayOf(MotionEvent.PointerCoords().apply { x = width - 6f; y = middle; pressure = 1f; size = 1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            instrumentation.uiAutomation.injectInputEvent(touch, true)
            touch.recycle()
        }
        val handle = Rect().also { requireNotNull(await("fast-scroll")) { "No fast-scroll handle" }.getBoundsInScreen(it) }
        val height = instrumentation.targetContext.resources.displayMetrics.heightPixels
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, handle.exactCenterX(), y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, handle.exactCenterY())
        for (step in 1..20) { send(MotionEvent.ACTION_MOVE, handle.exactCenterY() + (height - handle.exactCenterY()) * step / 20f); Thread.sleep(15) }
        send(MotionEvent.ACTION_UP, height - 1f)
        Thread.sleep(600)
    }

    private fun find(node: AccessibilityNodeInfo?, name: String): AccessibilityNodeInfo? = when {
        node == null -> null
        node.isVisibleToUser && (node.viewIdResourceName?.endsWith(name) == true || node.contentDescription?.toString() == name || node.text?.toString() == name) -> node
        else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it), name) }
    }

    private fun await(name: String): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + 8_000
        var found = find(instrumentation.uiAutomation.rootInActiveWindow, name)
        while (found == null && SystemClock.uptimeMillis() < deadline) { Thread.sleep(100); found = find(instrumentation.uiAutomation.rootInActiveWindow, name) }
        return found
    }

    private fun tap(text: String) {
        val bounds = Rect().also { requireNotNull(await(text)) { "No $text" }.getBoundsInScreen(it) }
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        Thread.sleep(500)
    }
}
