package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Zoomed out, ink looks like the same ink made smaller: no gaps, no lost shapes (issue #33). */
@SdkSuppress(minSdkVersion = 29)
class LowZoomInkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val w = 1080
    private val h = 1728

    /** Rows of handwriting-like loops, [size] of the page's width each. */
    private fun writing(rows: Int, columns: Int, size: Float, pen: Float) = List(rows * columns) { index ->
        val left = .05f + index % columns * .9f / columns; val top = .04f + index / columns * .92f / rows
        InkStroke("Pen", Color.BLACK, pen, List(40) {
            val t = it / 39f; val angle = t * 4f * PI.toFloat()
            InkPoint(left + size * (t + .3f * sin(angle)), top + size * .3f * (1f - cos(angle)), .5f, it * 8L)
        }, engine = JetpackInkEngine.FORMAT)
    }

    /** What the screen shows of [strokes] at [zoom], drawn by the GPU as in the app. */
    private fun shown(strokes: List<InkStroke>, zoom: Float, infinite: Boolean): Bitmap {
        lateinit var view: InkCanvasView
        instrumentation.runOnMainSync {
            view = InkCanvasView(instrumentation.targetContext) {}
            view.infiniteCanvas = infinite
            view.layout(0, 0, w, h)
            view.strokes = strokes
            view.setZoom(zoom); view.jumpTo(.5f, .5f)
        }
        return drawnByGpu(view)
    }

    /** The same ink drawn sharp at 4 times the size and averaged down: how it should look at [zoom]. */
    private fun ideal(strokes: List<InkStroke>, zoom: Float): Bitmap {
        val iw = (w * zoom).toInt(); val ih = (h * zoom).toInt()
        val big = Bitmap.createBitmap(iw * 4, ih * 4, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(big).apply { drawColor(Color.WHITE) }
        val ink = JetpackInkEngine()
        strokes.forEach { NotebookRenderer.drawStroke(canvas, it, w * zoom * 4f, h * zoom * 4f, ink) }
        return Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(big, iw * 2, ih * 2, true), iw, ih, true)
    }

    private fun Bitmap.ink(x: Int, y: Int) = 255 - Color.green(getPixel(x, y))

    /** How far the shown page is from the ideal one: 0 = the same, 1 = as different as leaving all ink out. Up to a pixel of shift is forgiven. */
    private fun difference(name: String, strokes: List<InkStroke>, zoom: Float, infinite: Boolean): Float {
        val got = shown(strokes, zoom, infinite); val want = ideal(strokes, zoom)
        java.io.File(instrumentation.targetContext.cacheDir, "low-zoom-$name.png").outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) }
        java.io.File(instrumentation.targetContext.cacheDir, "low-zoom-$name-ideal.png").outputStream().use { want.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var best = Float.MAX_VALUE
        val left = ((w - want.width) / 2f).toInt(); val top = ((h - want.height) / 2f).toInt()
        for (dx in -1..2) for (dy in -1..2) {
            var off = 0L; var total = 0L
            for (y in 4 until want.height - 4) for (x in 4 until want.width - 4) {
                val expected = want.ink(x, y); total += expected
                off += abs(expected - got.ink(left + dx + x, top + dy + y))
            }
            best = minOf(best, off.toFloat() / total)
        }
        println("LOWZOOM $name: $best")
        return best
    }

    @Test fun aZoomedOutPageKeepsItsLines() {
        val page = writing(rows = 24, columns = 16, size = .03f, pen = 1.2f)
        val results = listOf(.58f, .37f, .31f, .26f).associateWith { difference("page-$it", page, it, infinite = false) }
        assertTrue("Difference by zoom: $results", results.values.all { it < .35f })
    }

    @Test fun aZoomedOutBigCanvasKeepsItsLetters() {
        val canvas = writing(rows = 50, columns = 40, size = .015f, pen = 1.2f)
        val results = listOf(.58f, .37f, .31f, .26f).associateWith { difference("canvas-$it", canvas, it, infinite = true) }
        assertTrue("Difference by zoom: $results", results.values.all { it < .35f })
    }
}

/** [view] as the GPU draws it, which is how the app shows it: drawn in software, the page's paper covers the desk around it. */
@androidx.annotation.RequiresApi(29)
internal fun drawnByGpu(view: InkCanvasView): Bitmap {
    val reader = ImageReader.newInstance(view.width, view.height, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_CPU_READ_OFTEN)
    val renderer = HardwareRenderer()
    try {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val node = RenderNode("shown").apply { setPosition(0, 0, view.width, view.height) }
            view.draw(node.beginRecording()); node.endRecording()
            renderer.setSurface(reader.surface); renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        }
        return reader.acquireNextImage().use { image ->
            image.hardwareBuffer!!.use { Bitmap.wrapHardwareBuffer(it, null)!!.copy(Bitmap.Config.ARGB_8888, false) }
        }
    } finally { renderer.destroy(); reader.close() }
}
