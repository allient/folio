package com.allient.folio

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

/** An infinite canvas that has been used a lot still opens: the app answers while it does (issue 22). */
class HeavyInfiniteCanvasTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** [count] strokes of [points] points each, scattered over [spread] page widths around the origin. */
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

    @Test fun manyStrokesOverAWideAreaOpenWithoutFreezingTheApp() = opened(scribbles(3000, 60, 40f)) { longest, _ -> assertTrue("The app stopped answering for $longest ms", longest < 4000) }

    @Test fun manyStrokesInASmallAreaOpenWithoutFreezingTheApp() = opened(scribbles(3000, 60, 3f)) { longest, _ -> assertTrue("The app stopped answering for $longest ms", longest < 4000) }

    @Test fun aCanvasFarFromTheOriginOpensWithoutFreezingTheApp() = opened(scribbles(1500, 60, 2f).map { stroke -> stroke.copy(points = stroke.points.map { it.copy(x = it.x + 900f, y = it.y - 700f) }) }) { longest, _ ->
        assertTrue("The app stopped answering for $longest ms", longest < 4000)
    }

    /** Not pass/fail: real frame times (hardware drawing) while the canvas is panned and zoomed, in the log as "FRAMES". */
    @org.junit.Ignore("A measuring tool: remove this line to run it and read FRAMES in the log")
    @Test fun frameTimesWhilePanningAHeavyCanvas() {
        for (count in listOf(1000, 3000, 10000)) opened(scribbles(count, 60, 6f), settle = 6000) { _, scenario ->
            fun views(view: android.view.View): List<InkCanvasView> = listOfNotNull(view as? InkCanvasView) + ((view as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
            var canvas: InkCanvasView? = null
            scenario.onActivity { canvas = views(it.window.decorView).firstOrNull() }
            val view = requireNotNull(canvas) { "No canvas view" }
            val durations = java.util.concurrent.CopyOnWriteArrayList<Double>()
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            lateinit var activityWindow: android.view.Window
            val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                durations += metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000.0
            }
            scenario.onActivity { activityWindow = it.window; it.window.addOnFrameMetricsAvailableListener(listener, handler) }
            fun phase(label: String, steps: Int, move: (Int) -> Unit) {
                durations.clear()
                repeat(steps) { step -> instrumentation.runOnMainSync { move(step) }; Thread.sleep(40) }
                Thread.sleep(300)
                val d = durations.sorted()
                if (d.isEmpty()) println("FRAMES $count strokes, $label: no frames") else
                    println("FRAMES $count strokes, $label: ${d.size} frames, median ${"%.0f".format(d[d.size / 2])} ms, p90 ${"%.0f".format(d[(d.size * .9).toInt().coerceAtMost(d.size - 1)])} ms, max ${"%.0f".format(d.last())} ms, over 32 ms: ${d.count { it > 32 }}")
            }
            phase("panning", 40) { view.jumpTo(.5f + it * .03f, .5f + it * .02f) }
            val samples = java.util.concurrent.CopyOnWriteArrayList<String>()
            val watcher = Thread { while (!Thread.interrupted()) {
                val stack = android.os.Looper.getMainLooper().thread.stackTrace.take(9)
                samples += stack.joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
                try { Thread.sleep(150) } catch (_: InterruptedException) { break }
            } }.apply { start() }
            phase("zooming out and in", 40) { view.setZoom(if (it < 20) 1f - it * .045f else .1f + (it - 20) * .05f) }
            watcher.interrupt()
            println("FRAMES samples: " + samples.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5).joinToString(" || ") { "${it.value}x ${it.key}" })
            scenario.onActivity { activityWindow.removeOnFrameMetricsAvailableListener(listener) }
        }
    }

    private fun opened(strokes: List<InkStroke>, settle: Long = 0, check: (Long, ActivityScenario<MainActivity>) -> Unit) {
        val context = instrumentation.targetContext
        val storage = NotebookStorage(context)
        val id = "heavy-canvas-${UUID.randomUUID()}"
        val book = Notebook(id = id, title = "Heavy canvas probe", infiniteCanvas = true, updatedAt = System.currentTimeMillis() + 100_000,
            pages = listOf(NotebookPage(strokes = strokes)))
        storage.save(storage.load().filterNot { it.title == book.title } + book)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                fun card(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
                    node == null -> null
                    node.viewIdResourceName?.endsWith("notebook-$id") == true -> node
                    else -> (0 until node.childCount).firstNotNullOfOrNull { card(node.getChild(it)) }
                }
                var found: AccessibilityNodeInfo? = null
                val deadline = SystemClock.uptimeMillis() + 30_000
                while (found == null && SystemClock.uptimeMillis() < deadline) { found = card(instrumentation.uiAutomation.rootInActiveWindow); Thread.sleep(300) }
                val bounds = Rect().also { requireNotNull(found) { "No canvas card" }.getBoundsInScreen(it) }
                val now = SystemClock.uptimeMillis()
                listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                    val tap = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                    tap.source = InputDevice.SOURCE_TOUCHSCREEN
                    instrumentation.uiAutomation.injectInputEvent(tap, true)
                    tap.recycle()
                }
                // Where the main thread is while it does not answer: a sample of its stack twice a second.
                val samples = java.util.concurrent.CopyOnWriteArrayList<String>()
                val watcher = Thread { while (!Thread.interrupted()) {
                    val stack = android.os.Looper.getMainLooper().thread.stackTrace.filter { it.className.startsWith("com.allient") || it.className.startsWith("androidx.ink") }.take(4)
                    if (stack.isNotEmpty()) samples += stack.joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    try { Thread.sleep(500) } catch (_: InterruptedException) { break }
                } }.apply { start() }
                // The longest the main thread took to answer, over the next 12 seconds.
                var longest = 0L
                val end = SystemClock.uptimeMillis() + 12_000
                while (SystemClock.uptimeMillis() < end) {
                    val before = SystemClock.uptimeMillis()
                    scenario.onActivity { }
                    longest = maxOf(longest, SystemClock.uptimeMillis() - before)
                    Thread.sleep(100)
                }
                watcher.interrupt()
                // The most frequent places, so the cause shows in the failure message.
                println("HEAVY samples: " + samples.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).joinToString(" || ") { "${it.value}x ${it.key}" })
                if (settle > 0) Thread.sleep(settle); check(longest, scenario)
            }
        } finally { storage.save(storage.load().filterNot { it.id == id }) }
    }
}
