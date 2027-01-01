package com.allient.folio

import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Straight highlighter in a PDF (issue #61): the same switch and the same result as in a notebook. */
class ReaderStraightHighlighterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val highlighter = BrushStyle("Highlighter", 14f, 0x66FFEB3B)
    private val wobbly = List(13) { (.2f + it * .05f) to (.5f + if (it % 2 == 0) .004f else -.004f) }

    @Test fun aNearlyStraightMarkBecomesStraight() {
        val ys = draw(true, highlighter, wobbly)
        assertTrue("level: $ys", ys.max() - ys.min() < .5)
    }
    @Test fun itStaysAsDrawnWithTheSwitchOff() { val ys = draw(false, highlighter, wobbly); assertTrue("as drawn: $ys", ys.max() - ys.min() > 4) }
    @Test fun otherPensStayAsDrawn() { val ys = draw(true, BrushStyle("Pen", 2f, -0x1000000), wobbly); assertTrue("as drawn: $ys", ys.max() - ys.min() > 4) }
    @Test fun aCurveStaysACurve() {
        val ys = draw(true, highlighter, List(13) { (.2f + it * .05f) to (.5f - .15f * kotlin.math.sin(it / 12f * Math.PI).toFloat()) })
        assertTrue("curved: $ys", ys.max() - ys.min() > 80)
    }
    @Test fun aMarkDrawnWhileZoomedIsStraightToo() { val ys = draw(true, highlighter, wobbly, zoom = 2f); assertTrue("level: $ys", ys.max() - ys.min() < .5) }

    /** Heights of the saved mark's points, in points of a 600 x 800 page. */
    private fun draw(straight: Boolean, pen: BrushStyle, points: List<Pair<Float, Float>>, zoom: Float = 1f): List<Double> {
        val directory = File(instrumentation.targetContext.cacheDir, "straight-mark").apply { mkdirs() }; val file = File(directory, "page.pdf")
        PdfDocument().apply { finishPage(startPage(PdfDocument.PageInfo.Builder(600, 800, 1).create())); file.outputStream().use(::writeTo); close() }
        try {
            return PdfReaderSession(file).use { session -> ActivityScenario.launch(PenButtonTestActivity::class.java).use { scenario ->
                lateinit var view: PdfPageReaderView; val saved = mutableListOf<String>()
                scenario.onActivity { host ->
                    view = PdfPageReaderView(host).apply { onInk = { saved += it }; brush = pen; tool = "Pen"; straightHighlighter = straight }
                    host.setContentView(view, android.view.ViewGroup.LayoutParams(600, 800)); view.show(session, 0, emptyList()); view.setDisplay(zoom, 0f, 1f, 0f)
                }
                SystemClock.sleep(1000)
                val down = SystemClock.uptimeMillis()
                fun send(action: Int, at: Pair<Float, Float>) = scenario.onActivity {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                        arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                        arrayOf(MotionEvent.PointerCoords().apply { x = at.first * view.width; y = at.second * view.height; pressure = .6f; size = 1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
                    view.dispatchTouchEvent(event); event.recycle()
                }
                send(MotionEvent.ACTION_DOWN, points.first()); points.drop(1).forEach { send(MotionEvent.ACTION_MOVE, it) }; send(MotionEvent.ACTION_UP, points.last())
                val until = SystemClock.uptimeMillis() + 8_000
                while (saved.isEmpty() && SystemClock.uptimeMillis() < until) SystemClock.sleep(50)
                assertEquals("one mark", 1, saved.size)
                JSONObject(saved.single()).getJSONArray("points").let { all -> List(all.length()) { all.getJSONArray(it).getDouble(1) } }
            } }
        } finally { directory.deleteRecursively() }
    }
}
