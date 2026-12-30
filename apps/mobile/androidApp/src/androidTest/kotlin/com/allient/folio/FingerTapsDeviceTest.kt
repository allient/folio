package com.allient.folio

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

/** A double tap with two fingers undoes and with three redoes, on a page and on a canvas, without leaving a mark. */
class FingerTapsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val preferences = instrumentation.targetContext.getSharedPreferences("editor", Context.MODE_PRIVATE)

    @Test fun onAPage() = undoAndRedo(infinite = false)
    @Test fun onAnInfiniteCanvas() = undoAndRedo(infinite = true)

    private fun undoAndRedo(infinite: Boolean) = editor(infinite) { canvas ->
        instrumentation.runOnMainSync { canvas.line(.3f) }; Thread.sleep(400)
        instrumentation.runOnMainSync { canvas.line(.4f) }
        // Fingers beside a pen that has just written are a hand.
        Thread.sleep(1200)
        fun strokes(): Int { var count = 0; instrumentation.runOnMainSync { count = canvas.strokes.size }; return count }
        assertEquals(2, strokes())
        doubleTap(canvas, 2); assertEquals("Two fingers undo", 1, strokes())
        doubleTap(canvas, 3); assertEquals("Three fingers redo", 2, strokes())
        doubleTap(canvas, 2, times = 1); assertEquals("One tap does nothing", 2, strokes())
    }

    private fun doubleTap(canvas: View, fingers: Int, times: Int = 2) {
        val at = IntArray(2); instrumentation.runOnMainSync { canvas.getLocationOnScreen(at) }
        repeat(times) {
            val start = SystemClock.uptimeMillis()
            fun send(action: Int, count: Int) {
                val properties = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
                val coords = Array(count) { i -> MotionEvent.PointerCoords().apply { x = at[0] + canvas.width * (.35f + i * .12f); y = at[1] + 700f; pressure = .5f; size = .1f } }
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, count, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, 1)
            for (i in 1 until fingers) send(MotionEvent.ACTION_POINTER_DOWN or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), i + 1)
            for (i in fingers - 1 downTo 1) send(MotionEvent.ACTION_POINTER_UP or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), i + 1)
            send(MotionEvent.ACTION_UP, 1)
            Thread.sleep(80)
        }
        Thread.sleep(700)
    }

    private fun InkCanvasView.line(y: Float) {
        val start = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN to .3f, MotionEvent.ACTION_MOVE to .5f, MotionEvent.ACTION_UP to .5f).forEachIndexed { i, (action, x) ->
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { this.x = x * width; this.y = y * height; pressure = .5f; size = 1f }
            val event = MotionEvent.obtain(start, start + i * 8L, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            onTouchEvent(event); event.recycle()
        }
    }

    private fun editor(infinite: Boolean, check: (InkCanvasView) -> Unit) {
        val storage = NotebookStorage(instrumentation.targetContext)
        val id = "finger-taps-${UUID.randomUUID()}"
        val kept = listOf("twoFingerDoubleTap", "threeFingerDoubleTap").associateWith { preferences.getString(it, null) }
        val fingers = preferences.all[FingerDrawing.KEY] as? Boolean
        preferences.edit().remove("twoFingerDoubleTap").remove("threeFingerDoubleTap").putBoolean(FingerDrawing.KEY, true).commit()
        storage.save(storage.load() + Notebook(id = id, title = "Finger taps", infiniteCanvas = infinite, updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(NotebookPage())))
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
                val card = await("card") { card(instrumentation.uiAutomation.rootInActiveWindow) }
                Thread.sleep(500)
                generateSequence(card) { it.parent }.first { it.isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                fun canvasIn(view: View): InkCanvasView? = view as? InkCanvasView
                    ?: (view as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { canvasIn(g.getChildAt(it)) } }
                val canvas = await("canvas") {
                    var found: InkCanvasView? = null
                    scenario.onActivity { found = canvasIn(it.window.decorView)?.takeIf { c -> c.width > 0 } }; found
                }
                Thread.sleep(1000)
                check(canvas)
            }
        } finally {
            preferences.edit().apply { kept.forEach { (key, value) -> if (value == null) remove(key) else putString(key, value) }; if (fingers == null) remove(FingerDrawing.KEY) else putBoolean(FingerDrawing.KEY, fingers) }.commit()
            storage.save(storage.load().filterNot { it.id == id })
        }
    }
}
