package com.allient.folio

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Issue #56 as a person meets it: a pen draws an arrow, waits, and the drawing becomes a neat one. */
class HeldArrowTest : WebPanelScreen() {
    /** Draws through [at] (screen pixels) at a writing speed and holds the pen still for [hold] ms before it lifts. */
    private fun pen(at: List<Pair<Float, Float>>, hold: Long) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val pen = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val place = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = .1f })
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, pen, place, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, at[0].first, at[0].second)
        for ((p, q) in at.zipWithNext()) { val steps = (hypot(q.first - p.first, q.second - p.second) / 14f).toInt().coerceAtLeast(1); for (i in 1..steps) { Thread.sleep(5); send(MotionEvent.ACTION_MOVE, p.first + (q.first - p.first) * i / steps, p.second + (q.second - p.second) * i / steps) } }
        Thread.sleep(hold); send(MotionEvent.ACTION_UP, at.last().first, at.last().second); Thread.sleep(300)
    }
    private fun arc(cx: Float, cy: Float, r: Float, from: Double, to: Double) = List(41) { val a = (from + (to - from) * it / 40) * PI / 180; (cx + r * cos(a).toFloat()) to (cy + r * sin(a).toFloat()) }

    @Test fun everyKindOfArrowOnAnInfiniteCanvas() {
        editor.edit().putBoolean("holdForShapes", true).putBoolean("holdErases", false).putLong("holdMillis", 600L).commit()
        notebook("Single Page", listOf(NotebookPage()), infinite = true) {
            fun strokes() = pages().first().strokes
            val drawings = listOf(
                "curve" to arc(400f, 560f, 160f, 180.0, 350.0) + listOf(505f to 490f, 558f to 535f, 590f to 470f),
                "elbow" to listOf(700f to 420f, 1000f to 420f, 1000f to 620f, 955f to 565f, 1000f to 620f, 1045f to 565f),
                "zigzag" to listOf(200f to 800f, 300f to 700f, 400f to 800f, 500f to 700f, 510f to 765f, 500f to 700f, 435f to 710f),
                "head first" to listOf(760f to 700f, 700f to 750f, 760f to 800f, 700f to 750f, 1040f to 750f),
                "both ends" to listOf(260f to 900f, 200f to 950f, 260f to 1000f, 200f to 950f, 540f to 950f, 480f to 900f, 540f to 950f, 480f to 1000f),
                "bar" to listOf(700f to 950f, 1000f to 950f, 1000f to 900f, 1000f to 1000f),
                "cycle" to arc(350f, 1230f, 130f, -170.0, 110.0) + listOf(345f to 1310f, 306f to 1352f, 350f to 1405f),
            )
            drawings.forEachIndexed { i, (name, at) -> pen(at, 900); assertEquals("$name is one arrow", i + 1, strokes().size); assertEquals(name, "shape-v1", strokes().last().engine) }
            // The line and then its head, in two strokes.
            pen(listOf(700f to 1150f, 1000f to 1150f), 0); pen(listOf(945f to 1105f, 1000f to 1150f, 945f to 1195f), 900)
            assertEquals("Two strokes are one arrow", drawings.size + 1, strokes().size)
            val styles = strokes().map(ShapeConnections::style)
            assertEquals(ConnectorPath.Free, styles[0]!!.path); assertEquals(ConnectorPath.Free, styles[2]!!.path); assertEquals(ConnectorEnd.Bar, styles[5]!!.end); assertEquals(ConnectorPath.Free, styles[6]!!.path)
            instrumentation.uiAutomation.takeScreenshot().let { shot -> File(context.filesDir, "held-arrows.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
    }

    @Test fun aPenHeldOnACanvasErasesAndDoesNotAskForAPin() {
        editor.edit().putBoolean("holdErases", true).putLong("holdMillis", 600L).commit()
        val ink = InkStroke("Pen", android.graphics.Color.BLACK, 3f, List(10) { InkPoint(.3f + it * .04f, .5f, .6f) }, engine = "jetpack-ink-v5")
        notebook("Single Page", listOf(NotebookPage(strokes = listOf(ink))), infinite = true) {
            val canvas = pages().first(); val at = IntArray(2); instrumentation.runOnMainSync { canvas.getLocationOnScreen(at) }
            val line = canvas.strokes.single(); val y = at[1] + line.points[0].y * canvas.documentHeight; val x = at[0] + line.points[5].x * canvas.width
            pen(listOf(x to y - 150f), 1000)
            assertNotNull("The editor is in front, not the pin window", node("action-focus-mode")); assertEquals("Bare paper: nothing erased", listOf(line), pages().first().strokes)
            // Held, and then moved over the line without lifting.
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, py: Float) { val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }), arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = py; pressure = .6f; size = .1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0); instrumentation.uiAutomation.injectInputEvent(e, true); e.recycle() }
            send(MotionEvent.ACTION_DOWN, y - 150f); Thread.sleep(900); for (i in 1..20) { send(MotionEvent.ACTION_MOVE, y - 150f + i * 15f); Thread.sleep(8) }; send(MotionEvent.ACTION_UP, y + 150f); Thread.sleep(400)
            assertTrue("It erased", pages().first().strokes != listOf(line)); assertTrue("and wrote nothing", pages().first().strokes.none { stroke -> stroke.points.any { it.y < line.points[0].y - .02f } })
        }
    }
}
