package com.allient.folio

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue

/** "Write with finger" in the PDF reader and palm rejection while writing with a pen. */
class ReaderPalmRejectionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun firstPenTouchTurnsFingerWritingOffOnlyOnce() {
        val name = "finger-drawing-${UUID.randomUUID()}"
        val preferences = instrumentation.targetContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertTrue(FingerDrawing.read(preferences))
            assertTrue(FingerDrawing.penUsed(preferences))
            assertFalse(FingerDrawing.read(preferences))
            // Turned back on by the person: later pen touches leave it on.
            preferences.edit().putBoolean(FingerDrawing.KEY, true).commit()
            assertFalse(FingerDrawing.penUsed(preferences))
            assertTrue(FingerDrawing.read(preferences))
        } finally { instrumentation.targetContext.deleteSharedPreferences(name) }
    }

    @Test fun fingerWritesWhileFingerWritingIsOn() = onPenTool(fingerDrawing = true) { touch, saved ->
        touch(finger(MotionEvent.ACTION_DOWN, .3f to .4f)); touch(finger(MotionEvent.ACTION_MOVE, .4f to .5f)); touch(finger(MotionEvent.ACTION_UP, .4f to .5f))
        assertEquals("With the switch on, a finger still writes as before", 1, saved())
    }

    @Test fun fingerScrollsInsteadOfWritingWhenFingerWritingIsOff() = onPenTool(fingerDrawing = false) { touch, saved ->
        touch(finger(MotionEvent.ACTION_DOWN, .3f to .4f)); touch(finger(MotionEvent.ACTION_MOVE, .4f to .5f)); touch(finger(MotionEvent.ACTION_UP, .4f to .5f))
        assertEquals("A finger must not write", 0, saved())
        touch(pen(MotionEvent.ACTION_DOWN, .3f to .4f)); touch(pen(MotionEvent.ACTION_MOVE, .4f to .5f)); touch(pen(MotionEvent.ACTION_UP, .4f to .5f))
        assertEquals("The pen writes", 1, saved())
    }

    @Test fun palmLandingDuringAStrokeNeitherWritesNorCancelsIt() = onPenTool(fingerDrawing = false) { touch, saved ->
        val stroke = .3f to .4f; val palm = .7f to .7f
        touch(pen(MotionEvent.ACTION_DOWN, stroke))
        touch(two(MotionEvent.ACTION_POINTER_DOWN, 1, stroke, palm))
        touch(two(MotionEvent.ACTION_MOVE, 0, .4f to .5f, palm))
        touch(two(MotionEvent.ACTION_POINTER_UP, 0, .4f to .5f, palm)) // the pen lifts, the palm stays
        touch(palmOnly(MotionEvent.ACTION_MOVE, .72f to .72f))
        touch(palmOnly(MotionEvent.ACTION_UP, .72f to .72f))
        assertEquals("The stroke is kept and the palm adds nothing", 1, saved())
    }

    @Test fun penWritesWhenThePalmRestedFirst() = onPenTool(fingerDrawing = false) { touch, saved ->
        val palm = .7f to .7f
        touch(finger(MotionEvent.ACTION_DOWN, palm)) // the hand rests before the pen touches
        touch(two(MotionEvent.ACTION_POINTER_DOWN, 1, palm, .3f to .4f, penIndex = 1))
        touch(two(MotionEvent.ACTION_MOVE, 1, palm, .4f to .5f, penIndex = 1))
        touch(two(MotionEvent.ACTION_POINTER_UP, 1, palm, .4f to .5f, penIndex = 1))
        touch(finger(MotionEvent.ACTION_UP, palm))
        assertEquals("Only the pen's stroke is saved", 1, saved())
    }

    @Test fun penWithItsButtonHeldErasesInsteadOfWriting() = onPenTool(fingerDrawing = false) { touch, saved ->
        val held = MotionEvent.BUTTON_STYLUS_PRIMARY
        touch(event(MotionEvent.ACTION_DOWN, listOf(.3f to .4f), listOf(MotionEvent.TOOL_TYPE_STYLUS), buttons = held))
        touch(event(MotionEvent.ACTION_MOVE, listOf(.4f to .5f), listOf(MotionEvent.TOOL_TYPE_STYLUS), buttons = held))
        touch(event(MotionEvent.ACTION_UP, listOf(.4f to .5f), listOf(MotionEvent.TOOL_TYPE_STYLUS)))
        assertEquals("A held button makes the stroke an eraser, so no ink is saved", 0, saved())
        touch(pen(MotionEvent.ACTION_DOWN, .3f to .4f)); touch(pen(MotionEvent.ACTION_MOVE, .4f to .5f)); touch(pen(MotionEvent.ACTION_UP, .4f to .5f))
        assertEquals("Without the button the pen writes again", 1, saved())
    }

    private val down = SystemClock.uptimeMillis()
    private var width = 1f; private var height = 1f

    private fun event(action: Int, points: List<Pair<Float, Float>>, tools: List<Int>, actionIndex: Int = 0, buttons: Int = 0): MotionEvent {
        val properties = Array(points.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = tools[i] } }
        val coords = Array(points.size) { i -> MotionEvent.PointerCoords().apply { x = points[i].first * width; y = points[i].second * height; pressure = .6f; size = 1f } }
        return MotionEvent.obtain(down, SystemClock.uptimeMillis(), action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            points.size, properties, coords, 0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, 0)
    }
    private fun finger(action: Int, at: Pair<Float, Float>) = event(action, listOf(at), listOf(MotionEvent.TOOL_TYPE_FINGER))
    private fun palmOnly(action: Int, at: Pair<Float, Float>) = finger(action, at)
    private fun pen(action: Int, at: Pair<Float, Float>) = event(action, listOf(at), listOf(MotionEvent.TOOL_TYPE_STYLUS))
    /** Two pointers: [penIndex] is the pen, the other is a palm. */
    private fun two(action: Int, actionIndex: Int, first: Pair<Float, Float>, second: Pair<Float, Float>, penIndex: Int = 0) =
        event(action, listOf(first, second), List(2) { if (it == penIndex) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER }, actionIndex)

    private fun onPenTool(fingerDrawing: Boolean, block: (touch: (MotionEvent) -> Unit, saved: () -> Int) -> Unit) {
        val file = File.createTempFile("palm-", ".pdf", instrumentation.targetContext.cacheDir)
        val document = PdfDocument()
        try {
            document.finishPage(document.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create()))
            file.outputStream().use(document::writeTo)
        } finally { document.close() }
        try {
            PdfReaderSession(file).use { session ->
                ActivityScenario.launch(MainActivity::class.java).use { activity ->
                    lateinit var view: PdfPageReaderView
                    val inks = LinkedBlockingQueue<String>()
                    activity.onActivity { host ->
                        view = PdfPageReaderView(host).apply {
                            tool = "Pen"; this.fingerDrawing = fingerDrawing
                            onInk = { inks.offer(it) }
                            show(session, 0, emptyList())
                        }
                        host.setContentView(view)
                    }
                    instrumentation.waitForIdleSync()
                    activity.onActivity { width = view.width.toFloat(); height = view.height.toFloat() }
                    val touch: (MotionEvent) -> Unit = { event -> activity.onActivity { view.dispatchTouchEvent(event) }; event.recycle() }
                    // Saving an ink anchor runs on a worker: wait for it before counting.
                    block(touch) { Thread.sleep(1200); instrumentation.waitForIdleSync(); inks.size }
                }
            }
        } finally { file.delete() }
    }
}
