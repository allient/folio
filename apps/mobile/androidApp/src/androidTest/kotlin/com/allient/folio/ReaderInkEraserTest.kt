package com.allient.folio

import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Erasing a part of a stroke in a book, whole strokes and what a loop holds, and taking it back. */
class ReaderInkEraserTest {
    private fun interface Touch { operator fun invoke(vararg points: Pair<Float, Float>) }
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun anchor(vararg points: Pair<Double, Double>, brush: Boolean = true) = JSONObject().put("page", 0).put("points", JSONArray().apply { points.forEach { put(JSONArray().put(it.first).put(it.second)) } })
        .put("width", 2.0).put("normalizedWidth", .004).also { json -> if (brush) ReaderInk.withBrush(json, BrushStyle("Fineliner", 2f, -0x1000000), points.map { .5f }, points.indices.map { it * 10L }) }.toString()
    private fun mark(id: String, anchor: String, at: Long = 1) = ReaderAnnotation(id, "book", AnnotationKind.INK, anchor, color = -0x1000000, createdAt = at)
    /** Across the page from left to right, at [y] points from the bottom of a 600 x 800 page. */
    private fun line(id: String, y: Double, brush: Boolean = true) = mark(id, anchor(60.0 to y, 180.0 to y, 300.0 to y, 420.0 to y, 540.0 to y, brush = brush))
    private fun xs(mark: ReaderAnnotation) = JSONObject(mark.anchor).getJSONArray("points").let { points -> (0 until points.length()).map { points.getJSONArray(it).getDouble(0) } }

    @Test fun aPieceKeepsItsPlaceItsPressureAndItsTimes() {
        val whole = InkStroke("Fineliner", 0, 2f, List(5) { InkPoint(.1f + it * .2f, .5f, .5f, it * 10L) })
        val eraser = ReaderInkEraser(); val saved = line("a", 400.0)
        assertTrue(eraser.sweep(saved, Offset(.5f, .5f), 60f, 600f, 960f, wholeStroke = false) { whole })
        val pieces = eraser.cuts.getValue("a").pieces.map { JSONObject(ReaderInkEraser.anchor(saved.anchor, it)) }
        assertEquals(2, pieces.size)
        val first = pieces[0].getJSONArray("points")
        assertEquals(60.0, first.getJSONArray(0).getDouble(0), 0.0)
        assertEquals("cut where the eraser's edge was", 238.0, first.getJSONArray(first.length() - 1).getDouble(0), 3.0)
        for (piece in pieces) {
            assertEquals("Fineliner", piece.getString("brush")); assertEquals(0, piece.getInt("page"))
            assertEquals(piece.getJSONArray("points").length(), piece.getJSONArray("pressures").length())
            assertEquals(piece.getJSONArray("points").length(), piece.getJSONArray("times").length())
        }
        assertEquals(40L, pieces[1].getJSONArray("times").let { it.getLong(it.length() - 1) })
    }

    @Test fun thePartUnderTheEraserGoes() = erasing(EraserMode.Pixel, listOf(line("a", 400.0), line("b", 200.0))) { touch, steps ->
        touch(.5f to .45f, .5f to .55f)
        val (removed, left) = steps.single()
        assertEquals(listOf("a"), removed.map { it.id }); assertEquals(2, left.size)
        assertEquals(60.0, xs(left[0]).first(), .5); assertEquals(540.0, xs(left[1]).last(), .5)
        assertTrue("a gap in the middle", xs(left[0]).last() < 300 && xs(left[1]).first() > 300)
        // The pieces can be erased again before the change is back from the database.
        touch(.2f to .45f, .2f to .55f)
        assertEquals(2, steps.size); assertEquals(listOf(left[0].id), steps[1].first.map { it.id })
    }

    @Test fun inkFromBeforeThePensIsCutToo() = erasing(EraserMode.Pixel, listOf(line("a", 400.0, brush = false))) { touch, steps ->
        touch(.5f to .45f, .5f to .55f)
        assertEquals(2, steps.single().second.size); assertFalse(JSONObject(steps.single().second[0].anchor).has("brush"))
    }

    @Test fun theStrokeEraserTakesAllItTouchesAsOneStep() = erasing(EraserMode.Stroke, listOf(line("a", 400.0), line("b", 200.0), line("c", 700.0))) { touch, steps ->
        touch(.5f to .4f, .5f to .6f, .5f to .8f)
        assertEquals(setOf("a", "b"), steps.single().first.map { it.id }.toSet()); assertTrue(steps.single().second.isEmpty())
    }

    @Test fun theLassoTakesWhatIsInTheLoop() = erasing(EraserMode.Lasso, listOf(line("a", 400.0), line("b", 200.0))) { touch, steps ->
        touch(.05f to .4f, .95f to .4f, .95f to .6f, .05f to .6f)
        assertEquals(listOf("a"), steps.single().first.map { it.id }); assertTrue(steps.single().second.isEmpty())
    }

    @Test fun nothingIsToldWhenNothingIsErased() = erasing(EraserMode.Pixel, listOf(line("a", 400.0))) { touch, steps ->
        touch(.5f to .1f, .5f to .2f); assertTrue(steps.isEmpty())
    }

    @Test fun undoTakesBackWritingAndErasingInTurn() {
        val history = ReaderInkHistory(); val old = line("old", 1.0); val new = line("new", 2.0); val piece = line("piece", 3.0)
        history.did(emptyList(), listOf(new)); history.did(listOf(old), listOf(piece))
        assertTrue(history.canUndo(listOf(0), listOf(new, piece))); assertFalse(history.canUndo(listOf(1), listOf(new, piece)))
        history.undo(listOf(0), listOf(new, piece))!!.let { assertEquals(listOf("old"), it.removed.map { m -> m.id }); assertEquals(listOf("piece"), it.added.map { m -> m.id }) }
        assertEquals(listOf("new"), history.undo(listOf(0), listOf(old, new))!!.added.map { it.id })
        assertEquals("then ink from before", listOf("old"), history.undo(listOf(0), listOf(old))!!.added.map { it.id })
        assertTrue(history.canRedo); assertEquals("old", history.redo()!!.added.single().id)
        history.did(emptyList(), listOf(piece)); assertFalse(history.canRedo)
    }

    private fun erasing(mode: EraserMode, marks: List<ReaderAnnotation>, block: (touch: Touch, steps: List<Pair<List<ReaderAnnotation>, List<ReaderAnnotation>>>) -> Unit) {
        val directory = File(instrumentation.targetContext.cacheDir, "ink-eraser").apply { mkdirs() }
        val file = File(directory, "page.pdf")
        PdfDocument().apply { finishPage(startPage(PdfDocument.PageInfo.Builder(600, 800, 1).create())); file.outputStream().use(::writeTo); close() }
        try {
            PdfReaderSession(file).use { session -> ActivityScenario.launch(PenButtonTestActivity::class.java).use { scenario ->
                lateinit var view: PdfPageReaderView
                val steps = mutableListOf<Pair<List<ReaderAnnotation>, List<ReaderAnnotation>>>()
                scenario.onActivity { host ->
                    view = PdfPageReaderView(host).apply { onInkErased = { removed, left -> steps += removed to left }; eraserMode = mode; tool = "Eraser" }
                    host.setContentView(view, android.view.ViewGroup.LayoutParams(600, 800)); view.show(session, 0, marks)
                }
                val until = SystemClock.uptimeMillis() + 10_000
                var ready = false
                while (!ready && SystemClock.uptimeMillis() < until) { SystemClock.sleep(50); scenario.onActivity { ready = view.showsMarks() } }
                assertTrue("the marks are on the page", ready)
                fun send(action: Int, at: Pair<Float, Float>, down: Long) = scenario.onActivity {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                        arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                        arrayOf(MotionEvent.PointerCoords().apply { x = at.first * view.width; y = at.second * view.height; pressure = 1f; size = 1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
                    view.dispatchTouchEvent(event); event.recycle()
                }
                block(Touch { points ->
                    val down = SystemClock.uptimeMillis()
                    send(MotionEvent.ACTION_DOWN, points.first(), down); points.drop(1).forEach { send(MotionEvent.ACTION_MOVE, it, down) }; send(MotionEvent.ACTION_UP, points.last(), down)
                }, steps)
            } }
        } finally { directory.deleteRecursively() }
    }
}
