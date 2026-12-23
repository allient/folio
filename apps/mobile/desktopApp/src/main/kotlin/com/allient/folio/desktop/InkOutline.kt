package com.allient.folio.desktop

import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.Rect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Ink is laid out on a page 600 units wide, as on Android (`JetpackInkEngine.DOCUMENT_WIDTH`). */
internal const val INK_WIDTH = 600f
private const val PORTRAIT_HEIGHT = 960f

/** Ink units of a page drawn [width] × [height]: 960 high for every portrait page, its own shape for a wide one. */
internal fun inkHeight(width: Float, height: Float) = if (height < width) INK_WIDTH * height / width else PORTRAIT_HEIGHT

/**
 * The tip of a Jetpack Ink pen: an ellipse (or a flat edge, [chisel]) of [scaleX] × [scaleY] pen widths turned by
 * [degrees], [thin] to [wide] times as big from no pressure to full pressure. Ink has no Windows build, so the desktop
 * draws these pens itself, from the numbers in Android's `JetpackInkEngine`.
 */
internal class Nib(val scaleX: Float = 1f, val scaleY: Float = 1f, val degrees: Float = 0f, val thin: Float = 1f, val wide: Float = 1f, val chisel: Boolean = false) {
    fun size(pressure: Float) = thin + (wide - thin) * pressure.coerceIn(0f, 1f)
}

internal fun nibOf(stroke: InkStroke): Nib {
    val current = stroke.engine == "jetpack-ink-v5" || stroke.engine == "jetpack-ink-v4"
    val natural = current || stroke.engine == "jetpack-ink-v3"
    val pressurePen = Nib(thin = .35f)
    return when (stroke.brush) {
        "Fineliner", "Marker" -> Nib()
        "Highlighter" -> if (stroke.variant == "straight" || stroke.variant == "round") Nib() else Nib(.05f, 1f, -30f, chisel = true)
        "Gel pen" -> if (current) Nib() else pressurePen
        "Calligraphy" -> if (current) Nib(.2f, 1f, -35f, .8f, 1.1f) else pressurePen
        "Fountain pen" -> when {
            current -> Nib(.5f, 1f, -35f, .8f, 1.1f)
            natural -> Nib(.55f, 1.35f, -35f, .3f, 1.65f)
            stroke.engine == "jetpack-ink-v2" -> Nib(thin = .15f, wide = 2.1f)
            else -> pressurePen
        }
        "Brush pen" -> when {
            natural -> Nib(1.12f, .86f, thin = .12f, wide = 2.2f)
            stroke.engine == "jetpack-ink-v2" -> Nib(thin = .08f, wide = 2.6f)
            else -> pressurePen
        }
        "Pencil" -> when { // v4 and later pencils are drawn by NaturalMedia
            natural -> Nib(1.1f, .72f, -22f, .24f, 1.25f)
            stroke.engine == "jetpack-ink-v2" -> Nib(thin = .15f, wide = 1.45f)
            else -> pressurePen
        }
        "Pen" -> when {
            natural -> Nib(thin = .28f, wide = 1.45f)
            stroke.engine == "jetpack-ink-v2" -> Nib(thin = .2f, wide = 1.8f)
            else -> pressurePen
        }
        else -> pressurePen
    }
}

/**
 * The area a [nib] of [width] covers along [points], in ink units, as one shape filled by winding: every piece turns the
 * same way, so a translucent stroke does not darken where its own pieces meet.
 */
internal fun inkOutline(points: List<InkPoint>, nib: Nib, width: Float, height: Float, pressure: (InkPoint) -> Float = { it.pressure }): Path {
    val turn = Math.toRadians(nib.degrees.toDouble())
    val c = cos(turn).toFloat(); val s = sin(turn).toFloat()
    val n = points.size
    // In the nib's own axes, stretched so an ellipse is a circle, a stroke is only circles joined by their tangents.
    val scaleX = if (nib.chisel) 1f else nib.scaleX
    val scaleY = if (nib.chisel) 1f else nib.scaleY
    val xs = FloatArray(n); val ys = FloatArray(n); val radius = FloatArray(n)
    for (i in 0 until n) {
        val x = points[i].x * INK_WIDTH; val y = points[i].y * height
        xs[i] = (x * c + y * s) / scaleX; ys[i] = (-x * s + y * c) / scaleY
        radius[i] = (width * nib.size(pressure(points[i])) / 2f).coerceAtLeast(.05f)
    }
    val builder = PathBuilder()
    if (nib.chisel) {
        val hw = nib.scaleX; val hh = nib.scaleY
        for (i in 0 until maxOf(1, n - 1)) builder.sweptEdge(xs[i], ys[i], radius[i], xs[minOf(i + 1, n - 1)], ys[minOf(i + 1, n - 1)], radius[minOf(i + 1, n - 1)], hw, hh)
    } else {
        for (i in 0 until n) {
            val r = radius[i]
            if (i > 0) builder.tangents(xs[i - 1], ys[i - 1], radius[i - 1], xs[i], ys[i], r)
            builder.addOval(Rect(xs[i] - r, ys[i] - r, xs[i] + r, ys[i] + r), PathDirection.CLOCKWISE)
        }
    }
    return builder.transform(Matrix33(c * scaleX, -s * scaleY, 0f, s * scaleX, c * scaleY, 0f, 0f, 0f, 1f)).detach()
}

/** The four-sided piece between two circles, along the lines that touch both. Clockwise on screen, like the circles. */
private fun PathBuilder.tangents(x0: Float, y0: Float, r0: Float, x1: Float, y1: Float, r1: Float) {
    val dx = x1 - x0; val dy = y1 - y0
    val length = hypot(dx, dy)
    if (length <= abs(r0 - r1) || length < 1e-4f) return // one circle holds the other
    val ux = dx / length; val uy = dy / length
    val along = (r0 - r1) / length
    val across = sqrt(1f - along * along)
    val ax = ux * along + uy * across; val ay = uy * along - ux * across
    val bx = ux * along - uy * across; val by = uy * along + ux * across
    moveTo(x0 + ax * r0, y0 + ay * r0)
    lineTo(x1 + ax * r1, y1 + ay * r1)
    lineTo(x1 + bx * r1, y1 + by * r1)
    lineTo(x0 + bx * r0, y0 + by * r0)
    closePath()
}

/** What a flat edge covers between two places: the convex hull of both. */
private fun PathBuilder.sweptEdge(x0: Float, y0: Float, r0: Float, x1: Float, y1: Float, r1: Float, hw: Float, hh: Float) {
    val corners = ArrayList<Pair<Float, Float>>(8)
    for ((x, y, r) in listOf(Triple(x0, y0, r0), Triple(x1, y1, r1))) for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) corners += (x + sx * r * hw) to (y + sy * r * hh)
    corners.sortWith(compareBy({ it.first }, { it.second }))
    fun half(from: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val hull = ArrayList<Pair<Float, Float>>()
        for (p in from) {
            while (hull.size >= 2) {
                val a = hull[hull.size - 2]; val b = hull.last()
                if ((b.first - a.first) * (p.second - a.second) - (b.second - a.second) * (p.first - a.first) > 0f) break
                hull.removeAt(hull.size - 1)
            }
            hull += p
        }
        return hull.dropLast(1)
    }
    (half(corners) + half(corners.asReversed())).forEachIndexed { i, p -> if (i == 0) moveTo(p.first, p.second) else lineTo(p.first, p.second) }
    closePath()
}
