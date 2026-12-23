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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

    /** On lift the page draws the stroke while the wet layer still shows it: a gap between the two was seen as a blink. */
    @Test fun theSavedStrokeOverlapsItsWetCopy() = listOf(false, true).forEach { infinite -> editor(infinite) { canvas ->
        pickSolidPen(canvas)
        instrumentation.runOnMainSync {
            val wet = canvas.frontInk
            assumeTrue("Ink's low-latency layer is not used on this device", wet != null)
            canvas.line(.4f)
            assertTrue("The wet copy is still there", wet!!.hasPending)
            assertFalse("The page already draws the stroke", wet.isPending(canvas.strokes.single().id))
        }
        Thread.sleep(50)
        instrumentation.runOnMainSync { assertTrue("The wet copy outlives the page's next frames", canvas.frontInk!!.hasPending) }
        Thread.sleep(1500)
        instrumentation.runOnMainSync {
            assertFalse("The wet copy goes afterwards", canvas.frontInk!!.hasPending)
            assertEquals(1, canvas.strokes.size)
        }
    } }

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

    /** Picks a pen that has a wet copy on the bar: the first pen of the device's owner may be a pencil, which has none. Picking is not saved. */
    private fun pickSolidPen(canvas: InkCanvasView) {
        val solid = setOf("Pen", "Gel pen", "Fineliner", "Fountain pen")
        fun pens(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else
            listOfNotNull(node.takeIf { it.viewIdResourceName?.contains("preset-") == true }) + (0 until node.childCount).flatMap { pens(node.getChild(it)) }
        fun picked() = canvas.brush.name in solid && canvas.brush.color ushr 24 == 0xFF
        if (picked()) return
        // The first pen is the one in use: a click on it would open its settings over the bar.
        val bar = pens(instrumentation.uiAutomation.rootInActiveWindow).drop(1)
        for (pen in bar) {
            pen.performAction(AccessibilityNodeInfo.ACTION_CLICK); Thread.sleep(400)
            if (picked()) return
        }
        assumeTrue("No solid pen on the bar: ${bar.map { it.viewIdResourceName }}, ${canvas.brush}", false)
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
