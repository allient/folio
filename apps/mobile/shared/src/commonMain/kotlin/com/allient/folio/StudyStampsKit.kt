package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Small drawing helpers shared by the study stamps (StudyStamps*.kt).

/** The corners of a rectangle as x, y pairs. */
internal fun rectPoints(x: Float, y: Float, w: Float, h: Float) = floatArrayOf(x, y, x + w, y, x + w, y + h, x, y + h)

/** [steps] points around an ellipse turned [rotation] degrees (clockwise) about its centre, as x, y pairs. */
internal fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, rotation: Float = 0f, steps: Int = 32): FloatArray {
    val out = FloatArray(steps * 2)
    val r = rotation * PI / 180.0
    for (i in 0 until steps) {
        val a = 2.0 * PI * i / steps
        val x = rx * cos(a); val y = ry * sin(a)
        out[i * 2] = (cx + x * cos(r) - y * sin(r)).toFloat(); out[i * 2 + 1] = (cy + x * sin(r) + y * cos(r)).toFloat()
    }
    return out
}

/** Points along a parametric line: [f] gets t from 0 to 1 and returns x, y. */
internal fun traced(steps: Int, f: (Float) -> Pair<Float, Float>): FloatArray {
    val out = FloatArray((steps + 1) * 2)
    for (i in 0..steps) { val (x, y) = f(i / steps.toFloat()); out[i * 2] = x; out[i * 2 + 1] = y }
    return out
}

/** A closed outline with corners through the points of [p]. */
internal fun StampBuilder.polygon(p: FloatArray) { paths += Stamps.Path(p, closed = true) }

/** An open line with corners through the points of [p]. */
internal fun StampBuilder.polyline(p: FloatArray) { paths += Stamps.Path(p) }

/** An ellipse turned [rotation] degrees. */
internal fun StampBuilder.tiltedEllipse(cx: Float, cy: Float, rx: Float, ry: Float, rotation: Float) = polygon(ellipsePoints(cx, cy, rx, ry, rotation))

/**
 * Shading: parallel lines [gap] apart at [angle] degrees across the closed outline [poly] (x, y pairs), each its own short
 * line, spread evenly so the first and last sit as far from the edge.
 */
internal fun StampBuilder.hatch(poly: FloatArray, gap: Float = 4f, angle: Float = 45f) {
    val a = angle * PI / 180.0
    val c = cos(a).toFloat(); val s = sin(a).toFloat()
    val n = poly.size / 2
    // Turn the outline so the hatch runs along u: u = x c + y s, v = -x s + y c.
    val u = FloatArray(n) { poly[it * 2] * c + poly[it * 2 + 1] * s }
    val v = FloatArray(n) { -poly[it * 2] * s + poly[it * 2 + 1] * c }
    var low = Float.MAX_VALUE; var high = -Float.MAX_VALUE
    for (value in v) { low = min(low, value); high = max(high, value) }
    val span = high - low
    val count = max(1, (span / gap).toInt())
    val first = low + (span - (count - 1) * gap) / 2f
    for (k in 0 until count) {
        val y = first + k * gap
        val xs = ArrayList<Float>()
        for (i in 0 until n) {
            val j = (i + 1) % n
            if ((v[i] <= y && v[j] > y) || (v[j] <= y && v[i] > y)) xs += u[i] + (y - v[i]) / (v[j] - v[i]) * (u[j] - u[i])
        }
        xs.sort()
        for (m in 0 until xs.size / 2) {
            val u1 = xs[m * 2]; val u2 = xs[m * 2 + 1]
            if (u2 - u1 < .4f) continue
            line(u1 * c - y * s, u1 * s + y * c, u2 * c - y * s, u2 * s + y * c)
        }
    }
}

/** A solid-looking shape: its outline and close hatching. */
internal fun StampBuilder.filled(poly: FloatArray, gap: Float = 2.2f, angle: Float = 45f) { polygon(poly); hatch(poly, gap, angle) }

/** A solid-looking dot: a circle shaded with close lines. */
internal fun StampBuilder.solidDot(cx: Float, cy: Float, r: Float) = filled(ellipsePoints(cx, cy, r, r, steps = 16), gap = max(.9f, r * .42f))

/** Lines added in [block], turned [degrees] clockwise about [cx], [cy]. */
internal fun StampBuilder.turned(degrees: Float, cx: Float = 50f, cy: Float = 50f, block: StampBuilder.() -> Unit) =
    mapped({ x, y ->
        val r = degrees * PI / 180.0; val dx = x - cx; val dy = y - cy
        (cx + dx * cos(r) - dy * sin(r)).toFloat() to (cy + dx * sin(r) + dy * cos(r)).toFloat()
    }, block)

/** Lines added in [block], scaled by [scale] about [cx], [cy] and moved by [dx], [dy]. */
internal fun StampBuilder.scaled(scale: Float, cx: Float = 50f, cy: Float = 50f, dx: Float = 0f, dy: Float = 0f, block: StampBuilder.() -> Unit) =
    mapped({ x, y -> cx + (x - cx) * scale + dx to cy + (y - cy) * scale + dy }, block)

/** Lines added in [block], each point moved by [f]. */
internal fun StampBuilder.mapped(f: (Float, Float) -> Pair<Float, Float>, block: StampBuilder.() -> Unit) {
    val start = paths.size
    block()
    for (i in start until paths.size) {
        val p = paths[i]; val q = p.points.copyOf()
        for (k in 0 until q.size / 2) { val (x, y) = f(q[k * 2], q[k * 2 + 1]); q[k * 2] = x; q[k * 2 + 1] = y }
        paths[i] = Stamps.Path(q, p.closed, p.dashed, p.smooth)
    }
}

/** [p] mirrored left to right about x = 50. */
internal fun mirrored(p: FloatArray) = FloatArray(p.size) { if (it % 2 == 0) 100f - p[it] else p[it] }

/** A scalloped ring: [count] outward bumps on a circle of radius [r], each [depth] deep. */
internal fun scallops(cx: Float, cy: Float, r: Float, count: Int, depth: Float, steps: Int = 8): FloatArray {
    val n = count * steps
    return traced(n - 1) { t ->
        val a = 2.0 * PI * t * (n - 1) / n
        val bump = depth * kotlin.math.abs(sin(a * count / 2.0))
        (cx + (r + bump) * cos(a - PI / 2)).toFloat() to (cy + (r + bump) * sin(a - PI / 2)).toFloat()
    }
}

/** The corners of a regular [n]-sided polygon of radius [r], the first at [start] degrees. */
internal fun regularPoints(cx: Float, cy: Float, r: Float, n: Int, start: Float = -90f) = FloatArray(n * 2) {
    val a = (start + 360f * (it / 2) / n) * PI / 180.0
    if (it % 2 == 0) (cx + r * cos(a)).toFloat() else (cy + r * sin(a)).toFloat()
}

/** A star's outline: [n] points of radius [outer] with the notches at [inner]. */
internal fun starPoints(cx: Float, cy: Float, outer: Float, inner: Float, n: Int = 5) = FloatArray(n * 4) {
    val k = it / 2
    val a = (-90f + 180f * k / n) * PI / 180.0
    val r = if (k % 2 == 0) outer else inner
    if (it % 2 == 0) (cx + r * cos(a)).toFloat() else (cy + r * sin(a)).toFloat()
}
