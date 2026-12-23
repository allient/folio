package com.allient.folio

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

/** Strokes written one right after another all stay on the page (issue #33). */
class QuickStrokesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /**
     * The second stroke ends while the frame that shows the first one is being drawn: the editor used to put the
     * page of that frame back afterwards, so the second stroke vanished until the next change.
     */
    @Test fun aStrokeEndingDuringTheFrameOfTheOneBeforeStays() = quickStrokes(infinite = false)
    @Test fun aStrokeEndingDuringTheFrameOfTheOneBeforeStaysOnAnInfiniteCanvas() = quickStrokes(infinite = true)

    private fun quickStrokes(infinite: Boolean) = editor(infinite) { canvas ->
        val counts = mutableListOf<Int>()
        instrumentation.runOnMainSync {
            canvas.line(.3f)
            var frames = 0
            canvas.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (frames++ < 5) canvas.line(.3f + frames * .05f)
                    counts += canvas.strokes.size
                    if (frames < 12) canvas.postInvalidateOnAnimation() else canvas.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            })
        }
        Thread.sleep(1500)
        instrumentation.runOnMainSync { counts += canvas.strokes.size }
        assertEquals("Strokes on the page, frame by frame: $counts", counts.sorted(), counts)
        assertEquals("Strokes on the page, frame by frame: $counts", 6, counts.last())
    }

    private fun InkCanvasView.line(y: Float) {
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN to .3f, MotionEvent.ACTION_MOVE to .4f, MotionEvent.ACTION_MOVE to .5f, MotionEvent.ACTION_UP to .5f).forEachIndexed { i, (action, x) ->
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { this.x = x * width; this.y = y * height; pressure = .5f; size = 1f }
            val event = MotionEvent.obtain(start, start + i * 8L, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            onTouchEvent(event); event.recycle()
        }
    }

    private fun editor(infinite: Boolean, check: (InkCanvasView) -> Unit) {
        val context = instrumentation.targetContext
        val storage = NotebookStorage(context)
        val id = "quick-strokes-${UUID.randomUUID()}"
        storage.save(storage.load() + Notebook(id = id, title = "Quick strokes", infiniteCanvas = infinite, updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(NotebookPage())))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                fun card(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
                    node == null -> null
                    node.viewIdResourceName?.endsWith("notebook-$id") == true -> node
                    else -> (0 until node.childCount).firstNotNullOfOrNull { card(node.getChild(it)) }
                }
                fun <T> await(what: String, find: () -> T?): T {
                    val deadline = SystemClock.uptimeMillis() + 30_000
                    while (SystemClock.uptimeMillis() < deadline) { find()?.let { return it }; Thread.sleep(200) }
                    error("No $what")
                }
                val bounds = Rect().also { await("card") { card(instrumentation.uiAutomation.rootInActiveWindow) }.getBoundsInScreen(it) }
                Thread.sleep(500)
                val now = SystemClock.uptimeMillis()
                listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                    val tap = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                    tap.source = InputDevice.SOURCE_TOUCHSCREEN
                    instrumentation.uiAutomation.injectInputEvent(tap, true); tap.recycle()
                }
                fun canvasIn(view: View): InkCanvasView? = view as? InkCanvasView
                    ?: (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { canvasIn(g.getChildAt(it)) } }
                val canvas = await("canvas") {
                    var found: InkCanvasView? = null
                    scenario.onActivity { found = canvasIn(it.window.decorView)?.takeIf { c -> c.width > 0 } }; found
                }
                Thread.sleep(1000)
                check(canvas)
            }
        } finally { storage.save(storage.load().filterNot { it.id == id }) }
    }
}
