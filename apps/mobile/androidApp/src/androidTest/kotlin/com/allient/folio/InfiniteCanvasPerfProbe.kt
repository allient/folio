package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import kotlin.random.Random

/** Not a pass/fail test: it prints what an infinite canvas costs as it grows (look for "PERF" in the log). */
class InfiniteCanvasPerfProbe {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun scribbles(count: Int, points: Int, spread: Float): List<InkStroke> {
        val random = Random(7)
        return List(count) {
            var x = (random.nextFloat() - .5f) * spread; var y = (random.nextFloat() - .5f) * spread
            InkStroke("Pen", android.graphics.Color.BLACK, 2f, List(points) {
                x += (random.nextFloat() - .5f) * .02f; y += (random.nextFloat() - .5f) * .02f
                InkPoint(x, y, .5f, it * 8L)
            }, engine = JetpackInkEngine.FORMAT)
        }
    }

    private fun <T> timed(label: String, block: () -> T): T {
        val start = SystemClock.uptimeMillis(); val result = block()
        println("PERF $label: ${SystemClock.uptimeMillis() - start} ms"); return result
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float, pressure: Float = .5f) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event); event.recycle()
    }

    @org.junit.Ignore("A measuring tool: remove this line to run it and read PERF in the log")
    @Test fun probe() {
        val context = instrumentation.targetContext
        for (count in listOf(1000, 3000, 10000)) {
            println("PERF ===== $count strokes x 60 points =====")
            val strokes = scribbles(count, 60, 6f)
            // Storage: what saving and opening the file costs.
            val storage = NotebookStorage(context)
            val id = "perf-$count"
            val book = Notebook(id = id, title = "Perf probe $count", infiniteCanvas = true, pages = listOf(NotebookPage(strokes = strokes)))
            timed("storage.save") { storage.save(storage.load().filterNot { it.title.startsWith("Perf probe") } + book) }
            timed("storage.load") { storage.load() }
            storage.save(storage.load().filterNot { it.title.startsWith("Perf probe") })
            instrumentation.runOnMainSync {
                val canvas = InkCanvasView(context) {}
                canvas.layout(0, 0, 1200, 1920)
                canvas.infiniteCanvas = true
                timed("set strokes") { canvas.strokes = strokes }
                val bitmap = Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888)
                val target = Canvas(bitmap)
                fun draw(label: String) { val times = List(3) { val s = SystemClock.uptimeMillis(); canvas.draw(target); SystemClock.uptimeMillis() - s }; println("PERF draw $label: first ${times[0]} ms, then ${times.drop(1).joinToString("/")} ms") }
                draw("zoom 1")
                canvas.setZoom(.1f); draw("zoom 10%")
                canvas.setZoom(.01f); draw("zoom 1%")
                canvas.setZoom(2f); draw("zoom 200%")
                canvas.setZoom(1f)
                canvas.jumpTo(2f, 2f); draw("after a jump")
                // A new stroke on the heavy canvas.
                var committed = 0L
                canvas.onStrokesChanged = { committed = SystemClock.uptimeMillis() }
                canvas.mode = CanvasMode.Write
                canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f); canvas.send(MotionEvent.ACTION_MOVE, 500f, 400f)
                val up = SystemClock.uptimeMillis()
                canvas.send(MotionEvent.ACTION_UP, 700f, 500f, 0f)
                println("PERF new stroke committed in ${if (committed > 0) committed - up else -1} ms (pen up to onStrokesChanged)")
                // Selecting everything with a rectangle lasso.
                canvas.mode = CanvasMode.Lasso; canvas.lassoKind = LassoKind.Rectangle
                val lasso = SystemClock.uptimeMillis()
                canvas.send(MotionEvent.ACTION_DOWN, 20f, 20f); canvas.send(MotionEvent.ACTION_MOVE, 1180f, 1900f)
                canvas.send(MotionEvent.ACTION_UP, 1180f, 1900f, 0f)
                println("PERF lasso over the screen: ${SystemClock.uptimeMillis() - lasso} ms, selected ${canvas.selectedStrokeIds.size}")
            }
            System.gc()
            println("PERF heap used: ${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1_000_000} MB of ${Runtime.getRuntime().maxMemory() / 1_000_000} MB")
        }
    }
}
