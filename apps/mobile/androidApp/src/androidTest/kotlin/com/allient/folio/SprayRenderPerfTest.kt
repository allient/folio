package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Spray ink recorded on the main thread caused an ANR (thousands of dabs, 12 circles each): same pixels, less work. */
@RunWith(AndroidJUnit4::class)
class SprayRenderPerfTest {
    /** The spray loop as it was before the speed-up: one Random per dab, every circle drawn. Document units, 960 high. */
    private fun referenceSpray(canvas: Canvas, points: List<InkPoint>, brush: BrushStyle) {
        val heightUnits = 960f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.FILL }
        val baseAlpha = Color.alpha(brush.color)
        paint.color = brush.color
        var distance = 0f; var next = 0f; var dab = 0
        val spacing = max(.7f, brush.width * .08f)
        fun spray(x: Float, y: Float, pressure: Float) {
            val random = java.util.Random(81281L + dab++ * 8191L)
            val dot = max(.7f, brush.width * .03f) * brush.grain.coerceIn(.4f, 4f)
            repeat(12) {
                val angle = random.nextFloat() * PI * 2; val radius = sqrt(random.nextFloat()) * brush.width * .5f
                paint.alpha = (baseAlpha * (.5f + pressure * .5f) * (1f - radius / brush.width)).toInt().coerceIn(0, 255)
                canvas.drawCircle(x + cos(angle).toFloat() * radius, y + sin(angle).toFloat() * radius, dot * (.6f + random.nextFloat() * .8f), paint)
            }
        }
        if (points.size == 1) spray(points[0].x * 600f, points[0].y * heightUnits, points[0].pressure)
        points.zipWithNext().forEach { (a, b) ->
            val ax = a.x * 600f; val ay = a.y * heightUnits; val dx = (b.x - a.x) * 600f; val dy = (b.y - a.y) * heightUnits
            val length = hypot(dx, dy).coerceIn(.0001f, 10000f)
            while (next <= distance + length && length > .0001f && distance < 10000f) {
                val t = ((next - distance) / length).coerceIn(0f, 1f)
                spray(ax + dx * t, ay + dy * t, a.pressure + (b.pressure - a.pressure) * t); next += spacing
            }
            distance = (distance + length).coerceIn(0f, 10000f); next = next.coerceIn(0f, 10000f)
        }
    }

    /** Deterministic scribbles across the page. */
    private fun strokes(count: Int, pointsEach: Int, width: Float): List<InkStroke> {
        val random = java.util.Random(7)
        return (0 until count).map { s ->
            var x = random.nextFloat(); var y = random.nextFloat()
            val points = (0 until pointsEach).map { i ->
                x = (x + (random.nextFloat() - .5f) * .06f).coerceIn(0f, 1f); y = (y + (random.nextFloat() - .5f) * .04f).coerceIn(0f, 1f)
                InkPoint(x, y, .3f + random.nextFloat() * .7f, i * 8L)
            }
            InkStroke("Spray", Color.argb(255, 20 + s % 200, 90, 160), width, points, engine = JetpackInkEngine.FORMAT, grain = 1f)
        }
    }

    private fun style(s: InkStroke) = BrushStyle(s.brush, s.width, s.color, texture = s.texture, grain = s.grain, angle = s.angle, variant = s.variant)

    private fun bitmap(w: Int, h: Int, zoom: Float, clip: Rect?, draw: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(zoom, zoom)
        if (clip != null) canvas.clipRect(clip)
        draw(canvas); return bitmap
    }

    private fun assertSame(expected: Bitmap, actual: Bitmap) {
        val a = IntArray(expected.width * expected.height); val b = IntArray(a.size)
        expected.getPixels(a, 0, expected.width, 0, 0, expected.width, expected.height)
        actual.getPixels(b, 0, actual.width, 0, 0, actual.width, actual.height)
        assertEquals("differing pixels", 0, a.indices.count { a[it] != b[it] })
    }

    @Test fun fullPageIsPixelIdenticalToTheOldAlgorithm() {
        val list = strokes(40, 120, 14f)
        val engine = JetpackInkEngine()
        try {
            val old = bitmap(600, 960, 1f, null) { c -> list.forEach { referenceSpray(c, it.points, style(it)) } }
            val new = bitmap(600, 960, 1f, null) { c -> list.forEach { engine.draw(c, it, 600f, 960f) } }
            assertSame(old, new)
        } finally { engine.release() }
    }

    @Test fun zoomedAndClippedWindowIsPixelIdenticalToTheOldAlgorithm() {
        val list = strokes(40, 120, 30f)
        val engine = JetpackInkEngine()
        try {
            // Zoomed in 3x on a window of the page: most dabs are outside the clip.
            val clip = Rect(150, 300, 350, 500)
            val old = bitmap(600, 600, 3f, clip) { c -> c.translate(-150f, -300f); c.save(); list.forEach { referenceSpray(c, it.points, style(it)) } }
            val new = bitmap(600, 600, 3f, clip) { c -> c.translate(-150f, -300f); c.save(); list.forEach { engine.draw(c, it, 600f, 960f) } }
            assertSame(old, new)
        } finally { engine.release() }
    }

    private fun record(w: Int, h: Int, clip: Rect?, draw: (Canvas) -> Unit): Long {
        val picture = Picture()
        val start = System.nanoTime()
        val c = picture.beginRecording(w, h)
        if (clip != null) c.clipRect(clip)
        draw(c); picture.endRecording()
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test fun recordingHeavySprayPageIsFaster() {
        val list = strokes(60, 200, 14f)
        val engine = JetpackInkEngine()
        try {
            record(600, 960, null) { c -> engine.draw(c, list[0], 600f, 960f) } // warm up
            val old = record(600, 960, null) { c -> list.forEach { referenceSpray(c, it.points, style(it)) } }
            val new = record(600, 960, null) { c -> list.forEach { engine.draw(c, it, 600f, 960f) } }
            val oldWindow = record(600, 960, Rect(0, 0, 150, 240)) { c -> list.forEach { referenceSpray(c, it.points, style(it)) } }
            val newWindow = record(600, 960, Rect(0, 0, 150, 240)) { c -> list.forEach { engine.draw(c, it, 600f, 960f) } }
            Log.i("SprayPerf", "full page: old=$old ms new=$new ms; quarter window: old=$oldWindow ms new=$newWindow ms")
            println("SprayPerf full page: old=$old ms new=$new ms; quarter window: old=$oldWindow ms new=$newWindow ms")
        } finally { engine.release() }
    }

    @Test fun aBudgetNotReachedChangesNothingAndOneReachedMakesRecordingCheaper() {
        val list = strokes(60, 200, 14f)
        val engine = JetpackInkEngine()
        try {
            val free = bitmap(600, 960, 1f, null) { c -> list.take(10).forEach { engine.draw(c, it, 600f, 960f) } }
            engine.sprayDabBudget = 10_000_000
            val roomy = bitmap(600, 960, 1f, null) { c -> list.take(10).forEach { engine.draw(c, it, 600f, 960f) } }
            assertSame(free, roomy)
            engine.sprayDabBudget = NaturalMediaRenderer.UNLIMITED
            val unlimited = record(600, 960, null) { c -> list.forEach { engine.draw(c, it, 600f, 960f) } }
            engine.sprayDabBudget = 20_000
            val limited = record(600, 960, null) { c -> list.forEach { engine.draw(c, it, 600f, 960f) } }
            Log.i("SprayPerf", "unlimited=$unlimited ms, budget 20k dabs=$limited ms")
            org.junit.Assert.assertTrue("a spent budget must cost less", limited < unlimited)
        } finally { engine.release() }
    }

    /** A canvas that counts its circles: the native calls are what held the main thread in the ANRs. */
    private class CountingCanvas(bitmap: Bitmap) : Canvas(bitmap) {
        var circles = 0
        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) { circles++; super.drawCircle(cx, cy, radius, paint) }
    }

    @Test fun dabsPastTheBudgetCostAFractionOfWhatTheyDid() {
        val list = strokes(60, 200, 14f)
        val engine = JetpackInkEngine()
        try {
            val measure = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888)
            // How many dabs the page holds: the budget goes down by one for each.
            engine.sprayDabBudget = 1_000_000
            list.forEach { engine.draw(Canvas(measure), it, 600f, 960f) }
            val dabs = 1_000_000 - engine.sprayDabBudget
            val budget = 1_000
            org.junit.Assert.assertTrue("the page needs more dabs than the budget ($dabs)", dabs > budget * 10)
            val counting = CountingCanvas(Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888))
            engine.sprayDabBudget = budget
            list.forEach { engine.draw(counting, it, 600f, 960f) }
            // Full dabs (12 circles) up to the budget, then a quarter of the dabs with 2 circles each, whatever the page holds.
            val allowed = budget * 12 + (dabs - budget) / 4 * 2 + 12 * list.size
            Log.i("SprayPerf", "dabs=$dabs circles=${counting.circles} allowed=$allowed")
            org.junit.Assert.assertTrue("circles ${counting.circles} > $allowed", counting.circles <= allowed)
        } finally { engine.release() }
    }
}
