package com.allient.folio.desktop

import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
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
 * One coat of a Jetpack Ink pen. Its tip is a bar with round ends, [scaleX] × [scaleY] pen widths turned by [degrees],
 * [thin] to [wide] times as big from no pressure to full pressure; its paint goes from [faint] to [full] opacity. Ink has
 * no Windows build, so the desktop draws these pens itself, from the numbers in Android's `JetpackInkEngine`.
 */
internal class Nib(val scaleX: Float = 1f, val scaleY: Float = 1f, val degrees: Float = 0f, val thin: Float = 1f, val wide: Float = 1f, private val faint: Float = 1f, private val full: Float = 1f) {
    fun size(pressure: Float) = thin + (wide - thin) * pressure.coerceIn(0f, 1f)
    fun opacity(pressure: Float) = faint + (full - faint) * pressure.coerceIn(0f, 1f)
}

/** The coats of a pen, in the order they are drawn. */
internal fun nibsOf(stroke: InkStroke): List<Nib> {
    val current = stroke.engine == "jetpack-ink-v5" || stroke.engine == "jetpack-ink-v4"
    val natural = current || stroke.engine == "jetpack-ink-v3"
    val v2 = stroke.engine == "jetpack-ink-v2"
    val plain = Nib(thin = .35f)
    val slant = if (stroke.variant.isBlank()) -35f else stroke.angle
    return when (stroke.brush) {
        "Fineliner", "Marker" -> listOf(Nib())
        // Ink's flat tip is one pen width long with nearly square corners; measured against Android, a round-ended bar this long covers the same.
        "Highlighter" -> listOf(if (stroke.variant == "straight" || stroke.variant == "round") Nib() else Nib(.05f, 1.06f, -30f))
        "Gel pen" -> listOf(if (current) Nib() else plain)
        "Calligraphy" -> listOf(if (current) Nib(.2f, 1f, slant, .8f, 1.1f) else plain)
        "Fountain pen" -> listOf(when {
            current -> Nib(.5f, 1f, slant, .8f, 1.1f)
            natural -> Nib(.55f, 1.35f, -35f, .3f, 1.65f)
            v2 -> Nib(thin = .15f, wide = 2.1f)
            else -> plain
        })
        "Brush pen" -> when {
            natural -> listOf(Nib(.28f, 1.05f, -12f, .15f, 2.1f, .24f, .24f), Nib(1.12f, .86f, thin = .12f, wide = 2.2f))
            v2 -> listOf(Nib(thin = .08f, wide = 2.6f))
            else -> listOf(plain)
        }
        "Pencil" -> when { // v4 and later pencils are drawn by NaturalMedia
            natural -> listOf(Nib(1.1f, .72f, -22f, .24f, 1.25f, .55f * .35f, .55f * .9f), Nib(.53f, .42f, -22f, .32f, 1.45f, .42f * .3f, .42f))
            v2 -> listOf(Nib(thin = .15f, wide = 1.45f, faint = .35f))
            else -> listOf(plain)
        }
        "Pen" -> listOf(when {
            natural -> Nib(thin = .28f, wide = 1.45f)
            v2 -> Nib(thin = .2f, wide = 1.8f)
            else -> plain
        })
        else -> listOf(plain)
    }
}

/**
 * The area a [nib] of [width] covers along [points], in ink units, as one shape filled by winding: every piece turns the
 * same way, so a translucent stroke does not darken where its own pieces meet.
 */
internal fun inkOutline(points: List<InkPoint>, nib: Nib, width: Float, height: Float, pressure: (InkPoint) -> Float = { it.pressure }): Path {
    val path = PathBuilder()
    // The tip is what lies between two circles: one at each end of the bar.
    val turn = Math.toRadians(nib.degrees.toDouble() + if (nib.scaleX > nib.scaleY) 0.0 else 90.0)
    val short = minOf(nib.scaleX, nib.scaleY) / 2f; val reach = maxOf(nib.scaleX, nib.scaleY) / 2f - short
    val ux = cos(turn).toFloat() * reach; val uy = sin(turn).toFloat() * reach
    val bar = reach > 1e-3f
    var x0 = 0f; var y0 = 0f; var r0 = 0f; var dx0 = 0f; var dy0 = 0f
    points.forEachIndexed { i, point ->
        val size = width * nib.size(pressure(point))
        val x = point.x * INK_WIDTH; val y = point.y * height
        val r = (size * short).coerceAtLeast(.05f); val dx = ux * size; val dy = uy * size
        path.circle(x + dx, y + dy, r)
        if (bar) { path.circle(x - dx, y - dy, r); path.tangents(x - dx, y - dy, r, x + dx, y + dy, r) }
        if (i > 0) {
            path.tangents(x0 + dx0, y0 + dy0, r0, x + dx, y + dy, r)
            if (bar) {
                path.tangents(x0 - dx0, y0 - dy0, r0, x - dx, y - dy, r)
                path.quad(x0 - dx0, y0 - dy0, x0 + dx0, y0 + dy0, x + dx, y + dy, x - dx, y - dy)
            }
        }
        x0 = x; y0 = y; r0 = r; dx0 = dx; dy0 = dy
    }
    return path.detach()
}

private fun PathBuilder.circle(x: Float, y: Float, r: Float) = addOval(Rect(x - r, y - r, x + r, y + r), PathDirection.CLOCKWISE)

/** Four corners as a shape that turns clockwise on screen, like the circles, whichever way they are given. */
private fun PathBuilder.quad(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float) {
    moveTo(ax, ay)
    if ((cx - ax) * (dy - by) - (cy - ay) * (dx - bx) >= 0f) { lineTo(bx, by); lineTo(cx, cy); lineTo(dx, dy) }
    else { lineTo(dx, dy); lineTo(cx, cy); lineTo(bx, by) }
    closePath()
}

/** The piece between two circles, along the lines that touch both. */
private fun PathBuilder.tangents(x0: Float, y0: Float, r0: Float, x1: Float, y1: Float, r1: Float) {
    val dx = x1 - x0; val dy = y1 - y0
    val length = hypot(dx, dy)
    if (length <= abs(r0 - r1) || length < 1e-4f) return // one circle holds the other
    val ux = dx / length; val uy = dy / length
    val along = (r0 - r1) / length
    val across = sqrt(1f - along * along)
    val ax = ux * along + uy * across; val ay = uy * along - ux * across
    val bx = ux * along - uy * across; val by = uy * along + ux * across
    quad(x0 + ax * r0, y0 + ay * r0, x1 + ax * r1, y1 + ay * r1, x1 + bx * r1, y1 + by * r1, x0 + bx * r0, y0 + by * r0)
}
