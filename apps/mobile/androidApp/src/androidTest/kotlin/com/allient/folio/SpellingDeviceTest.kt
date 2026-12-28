package com.allient.folio

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Check spelling in the editor, with the real handwriting model and the device's own checker. */
class SpellingDeviceTest : WebPanelScreen() {
    private val handwriting = context.getSharedPreferences("handwriting", 0)
    private val savedHandwriting = handwriting.all.toMap()

    @Before fun english() { handwriting.edit().clear().commit(); HandwritingRecognizer.setLanguage(context, "en-US") }
    @After fun restoreHandwriting() { restore(handwriting, savedHandwriting) }

    @Test fun aWordIsReplacedInItsPlaceWhileZoomedInTheScrollLayout() {
        val wrong = WrittenInk.write("goverment", 130f, 300f)
        val ink = WrittenInk.write("the", 40f, 300f) + wrong + WrittenInk.write("is big", 440f, 300f)
        notebook("Scroll", listOf(NotebookPage(strokes = ink), NotebookPage())) {
            fun page() = pages().first { it.strokes.isNotEmpty() }
            val width = page().width
            pinch(); assertTrue("zoomed in", page().width > width || page().zoomLevel() > 1.2f)
            tap("action-more"); Thread.sleep(700); tapText(context.getString(R.string.spelling_check))
            await("the words") { node("spelling-next") != null }; Thread.sleep(500)
            val mark = page().spelling.marks.minBy { kotlin.math.abs(it.box.left - wrong.minOf { s -> s.bounds.left }) }
            val at = IntArray(2); var box = android.graphics.RectF()
            instrumentation.runOnMainSync { box = page().onScreen(mark.box); page().rootView.getLocationOnScreen(at) }
            val visible = android.graphics.Rect().also { r -> instrumentation.runOnMainSync { page().getGlobalVisibleRect(r) } }
            val x = box.centerX().coerceIn(visible.left + 30f, visible.right - 30f); val y = box.centerY()
            assertTrue("$box in $visible", y > visible.top && y < visible.bottom && x in box.left..box.right)
            val down = SystemClock.uptimeMillis(); touch(down, MotionEvent.ACTION_DOWN, x, y); touch(down, MotionEvent.ACTION_UP, x, y)
            await("the suggestions") { node("spelling-menu") != null }; Thread.sleep(400)
            tap("spelling-suggestion-0")
            await("the new word") { page().strokes.none { it.id == wrong.first().id } }; Thread.sleep(800)
            val left = page().strokes.map { it.id }.toSet()
            assertTrue("the other words stay", (ink - wrong.toSet()).all { it.id in left })
            val new = page().strokes.filter { stroke -> ink.none { it.id == stroke.id } }
            assertEquals("in its place", wrong.minOf { it.bounds.left }, new.minOf { it.bounds.left }, .03f)
            assertEquals(wrong.minOf { it.bounds.top }, new.minOf { it.bounds.top }, .03f)
            tap("action-undo"); Thread.sleep(800)
            assertEquals("one step takes it back", ink.map { it.id }.toSet(), page().strokes.map { it.id }.toSet())
            assertEquals("and there is no other", false, node("action-undo")!!.isEnabled)
        }
    }

    private fun InkCanvasView.zoomLevel(): Float { var level = 1f; instrumentation.runOnMainSync { level = onScreen(android.graphics.RectF(0f, 0f, 1f, 1f)).width() / width }; return level }

    private fun tapText(text: String) {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            n == null -> null
            n.text?.toString() == text -> n
            else -> (0 until n.childCount).firstNotNullOfOrNull { find(n.getChild(it)) }
        }
        fun seen() = instrumentation.uiAutomation.run { if (android.os.Build.VERSION.SDK_INT >= 34) clearCache(); find(rootInActiveWindow) }
        await(text) { seen() != null }
        val at = bounds(seen()!!); val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
    }

    /** Two fingers move apart around the word. */
    private fun pinch() {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, reach: Float, count: Int) {
            val properties = Array(count) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val points = Array(count) { i -> MotionEvent.PointerCoords().apply { x = 500f + if (i == 0) -reach else reach; y = 800f; pressure = 1f; size = 1f } }
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count, properties, points, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        send(MotionEvent.ACTION_DOWN, 120f, 1); send(MotionEvent.ACTION_POINTER_DOWN or second, 120f, 2)
        for (step in 1..14) { Thread.sleep(16); send(MotionEvent.ACTION_MOVE, 120f + step * 8f, 2) }
        send(MotionEvent.ACTION_POINTER_UP or second, 232f, 2); send(MotionEvent.ACTION_UP, 232f, 1); Thread.sleep(1200)
    }
}
