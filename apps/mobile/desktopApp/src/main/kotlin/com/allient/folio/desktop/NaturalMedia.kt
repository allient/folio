package com.allient.folio.desktop

import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.SamplingMode
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pencil, chalk, spray and paint brush, drawn as Android's `NaturalMediaRenderer` draws them: same grain, same random
 * seeds, same formulas, over the same engine (Skia). A change there has to be made here too.
 */
internal class NaturalMedia {
    private val paint = Paint().apply { isAntiAlias = true; strokeCap = PaintStrokeCap.ROUND; mode = PaintMode.STROKE }
    private val filters = arrayOfNulls<ColorFilter>(33)
    private var filterKey = Long.MIN_VALUE

    private fun grainFilter(color: Int, strength: Float, pressure: Float): ColorFilter {
        val key = color.toLong() shl 8 or (strength * 100).roundToInt().toLong()
        if (key != filterKey) { filters.fill(null); filterKey = key }
        val level = (pressure.coerceIn(0f, 1f) * 32f).roundToInt()
        filters[level]?.let { return it }
        val p = level / 32f
        val heavy = 170f * strength / (1f + 2f * strength)
        val cutoff = heavy + (1f - p) * (180f * strength - heavy).coerceAtLeast(0f)
        val slope = color.alpha * (.45f + .55f * p) / (255f - cutoff)
        // Skia's offsets go from 0 to 1, Android's from 0 to 255.
        return ColorFilter.makeMatrix(ColorMatrix(
            0f, 0f, 0f, 0f, color.red / 255f,
            0f, 0f, 0f, 0f, color.green / 255f,
            0f, 0f, 0f, 0f, color.blue / 255f,
            0f, 0f, 0f, slope, -slope * cutoff / 255f)).also { filters[level] = it }
    }

    /** Draws [stroke] in ink units on a page [height] units high. */
    fun draw(canvas: Canvas, stroke: InkStroke, height: Float) {
        val points = stroke.points
        if (points.isEmpty()) return
        when (stroke.brush) {
            "Paint brush" -> bristles(canvas, stroke, height)
            "Spray" -> spray(canvas, stroke, height)
            else -> grain(canvas, stroke, height)
        }
        paint.shader = null; paint.colorFilter = null; paint.mode = PaintMode.STROKE; paint.strokeCap = PaintStrokeCap.ROUND
    }

    private fun grain(canvas: Canvas, stroke: InkStroke, height: Float) {
        val pencil = stroke.brush == "Pencil"
        val scale = (if (stroke.grain.isFinite()) stroke.grain.coerceIn(.4f, 4f) else 1f) * .65f
        val turn = Math.toRadians((if (stroke.angle.isFinite()) stroke.angle else 0f).toDouble())
        val c = cos(turn).toFloat() * scale; val s = sin(turn).toFloat() * scale
        paint.shader = tooth.makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT, SamplingMode.LINEAR, Matrix33(c, -s, 0f, s, c, 0f, 0f, 0f, 1f))
        val strength = if (stroke.texture.isFinite()) stroke.texture.coerceIn(0f, 1f) else 0f
        fun segment(a: InkPoint, b: InkPoint) {
            val p = ((a.pressure + b.pressure) * .5f).coerceIn(0f, 1f)
            paint.strokeWidth = stroke.width * if (pencil) (.68f + .32f * p) else (.5f + .5f * p)
            paint.color = stroke.color or (0xFF shl 24)
            paint.colorFilter = grainFilter(stroke.color, strength, p)
            canvas.drawLine(a.x * INK_WIDTH, a.y * height, b.x * INK_WIDTH, b.y * height, paint)
        }
        if (stroke.points.size == 1) segment(stroke.points[0], stroke.points[0])
        else for (i in 1 until stroke.points.size) segment(stroke.points[i - 1], stroke.points[i])
    }

    private fun spray(canvas: Canvas, stroke: InkStroke, height: Float) {
        val points = stroke.points
        paint.mode = PaintMode.FILL
        val spacing = max(.7f, stroke.width * .08f)
        val dot = max(.7f, stroke.width * .03f) * stroke.grain.coerceIn(.4f, 4f)
        val half = stroke.width * .5f
        val random = Random()
        var dab = 0
        fun dab(x: Float, y: Float, pressure: Float) {
            random.setSeed(81281L + dab++ * 8191L)
            repeat(12) {
                val angle = random.nextFloat() * PI * 2; val radius = sqrt(random.nextFloat()) * half
                val size = dot * (.6f + random.nextFloat() * .8f)
                val alpha = (stroke.color.alpha * (.5f + pressure * .5f) * (1f - radius / stroke.width)).toInt().coerceIn(0, 255)
                if (alpha == 0) return@repeat
                paint.color = stroke.color.withAlpha(alpha)
                canvas.drawCircle(x + cos(angle).toFloat() * radius, y + sin(angle).toFloat() * radius, size, paint)
            }
        }
        if (points.size == 1) dab(points[0].x * INK_WIDTH, points[0].y * height, points[0].pressure)
        var distance = 0f; var next = 0f
        points.zipWithNext().forEach { (a, b) ->
            val ax = a.x * INK_WIDTH; val ay = a.y * height; val dx = (b.x - a.x) * INK_WIDTH; val dy = (b.y - a.y) * height
            val length = hypot(dx, dy).coerceIn(.0001f, 10000f)
            while (next <= distance + length && length > .0001f && distance < 10000f) {
                val t = ((next - distance) / length).coerceIn(0f, 1f)
                dab(ax + dx * t, ay + dy * t, a.pressure + (b.pressure - a.pressure) * t)
                next += spacing
            }
            distance = (distance + length).coerceIn(0f, 10000f); next = next.coerceIn(0f, 10000f)
        }
    }

    private fun bristles(canvas: Canvas, stroke: InkStroke, height: Float) {
        val points = stroke.points
        val width = stroke.width.coerceIn(.5f, 200f)
        val count = (width * 1.4f / stroke.grain.coerceIn(.4f, 4f)).roundToInt().coerceIn(5, 40)
        val random = Random(4271L + count)
        val offsets = FloatArray(count) { (it + .5f) / count - .5f + (random.nextFloat() - .5f) * .6f / count }
        val thickness = FloatArray(count) { width / count * (1.2f + random.nextFloat() * 1.2f) }
        val load = FloatArray(count) { .55f + random.nextFloat() * .45f }
        val dryness = (if (stroke.texture.isFinite()) stroke.texture else 0f).coerceIn(0f, 1f)
        val alpha = stroke.color.alpha
        if (points.size == 1) {
            val p = points[0]; paint.mode = PaintMode.FILL
            paint.color = stroke.color.withAlpha((alpha * (.5f + .5f * p.pressure)).toInt())
            canvas.drawCircle(p.x * INK_WIDTH, p.y * height, width * (.25f + .25f * p.pressure), paint); return
        }
        val n = points.size
        val xs = FloatArray(n) { points[it].x * INK_WIDTH }; val ys = FloatArray(n) { points[it].y * height }
        val nxs = FloatArray(n); val nys = FloatArray(n); val dist = FloatArray(n)
        for (i in 0 until n) {
            val dx = xs[minOf(i + 1, n - 1)] - xs[maxOf(i - 1, 0)]; val dy = ys[minOf(i + 1, n - 1)] - ys[maxOf(i - 1, 0)]
            val len = hypot(dx, dy)
            if (len > .001f && len.isFinite()) { nxs[i] = -dy / len; nys[i] = dx / len } else if (i > 0) { nxs[i] = nxs[i - 1]; nys[i] = nys[i - 1] } else nys[i] = 1f
            if (i > 0) dist[i] = dist[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]).let { if (it.isFinite()) it else 0f }
        }
        paint.strokeCap = PaintStrokeCap.BUTT; paint.strokeJoin = PaintStrokeJoin.ROUND
        val chunk = max(4f, width * 1.5f)
        for (k in 0 until count) {
            var start = 0
            while (start < n - 1) {
                var end = start + 1
                while (end < n - 1 && dist[end] - dist[start] < chunk) end++
                var pressure = 0f
                val path = PathBuilder()
                for (i in start..end) {
                    val p = points[i].pressure.coerceIn(0f, 1f); pressure += p
                    val spread = width * (.35f + .65f * p) * offsets[k]
                    if (i == start) path.moveTo(xs[i] + nxs[i] * spread, ys[i] + nys[i] * spread) else path.lineTo(xs[i] + nxs[i] * spread, ys[i] + nys[i] * spread)
                }
                pressure /= (end - start + 1)
                val remaining = (1f - dryness * dist[end] / (width * 45f)).coerceIn(.2f, 1f)
                val deposit = load[k] * remaining - dryness * .35f * (1f - load[k])
                if (deposit > .05f) {
                    paint.strokeWidth = thickness[k] * (.6f + .4f * pressure)
                    paint.color = stroke.color.withAlpha((alpha * deposit * (.45f + .55f * pressure)).toInt())
                    canvas.drawPath(path.detach(), paint)
                }
                start = end
            }
        }
    }

    companion object {
        fun supports(stroke: InkStroke) = stroke.brush in setOf("Pencil", "Chalk", "Spray", "Paint brush") && (stroke.engine == "jetpack-ink-v5" || stroke.engine == "jetpack-ink-v4")

        /** The paper's tooth: white with random opacity, the same 128 × 128 values as on Android. */
        private val tooth: Image by lazy {
            val random = Random(57421)
            val bytes = ByteArray(128 * 128 * 4)
            for (i in 0 until 128 * 128) { val value = random.nextInt(256).toByte(); for (k in 0..3) bytes[i * 4 + k] = value }
            val bitmap = Bitmap()
            bitmap.allocPixels(ImageInfo(128, 128, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            bitmap.installPixels(bytes)
            Image.makeFromBitmap(bitmap.setImmutable())
        }
    }
}

internal val Int.alpha get() = this ushr 24
internal val Int.red get() = (this shr 16) and 0xFF
internal val Int.green get() = (this shr 8) and 0xFF
internal val Int.blue get() = this and 0xFF
internal fun Int.withAlpha(alpha: Int) = (this and 0xFFFFFF) or (alpha.coerceIn(0, 255) shl 24)
