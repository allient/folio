package com.allient.folio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Drawing helpers for the work stamps: point lists for arcs and curves, hatching and a few shared figures. */
internal object WorkDraw {
    /** Points on an ellipse from [from] to [to] degrees (clockwise from the right, y down). */
    fun arcPts(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float, steps: Int = 0): FloatArray {
        val n = if (steps > 0) steps else (max(rx, ry) * abs(to - from) / 200f).toInt().coerceIn(3, 48)
        val out = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val a = (from + (to - from) * i / n) * PI / 180.0
            out[i * 2] = cx + rx * cos(a).toFloat(); out[i * 2 + 1] = cy + ry * sin(a).toFloat()
        }
        return out
    }

    /** A circle as a closed polygon (no repeated first point). */
    fun circlePts(cx: Float, cy: Float, r: Float): FloatArray =
        arcPts(cx, cy, r, r, 0f, 360f, (r * 1.6f).toInt().coerceIn(16, 48)).let { it.copyOf(it.size - 2) }

    fun rectPts(x: Float, y: Float, w: Float, h: Float) = floatArrayOf(x, y, x + w, y, x + w, y + h, x, y + h)

    /** The point lists one after another. */
    fun join(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.sumOf { it.size }); var i = 0
        for (p in parts) { p.copyInto(out, i); i += p.size }
        return out
    }

    /** A quadratic curve from x0, y0 to x1, y1 bending towards cx, cy. */
    fun quadPts(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, steps: Int = 12): FloatArray {
        val out = FloatArray((steps + 1) * 2)
        for (s in 0..steps) {
            val t = s / steps.toFloat(); val u = 1f - t
            out[s * 2] = u * u * x0 + 2f * u * t * cx + t * t * x1
            out[s * 2 + 1] = u * u * y0 + 2f * u * t * cy + t * t * y1
        }
        return out
    }

    /** Points of [points] moved by dx, dy. */
    fun moved(points: FloatArray, dx: Float, dy: Float) = FloatArray(points.size) { if (it % 2 == 0) points[it] + dx else points[it] + dy }

    /**
     * Parallel lines [gap] apart at [angle] degrees filling the polygons (even-odd, so a polygon inside another is a hole):
     * the line-art way to show a filled or cut area.
     */
    fun StampBuilder.hatch(vararg polygons: FloatArray, angle: Float = 45f, gap: Float = 3f) {
        val a = angle * PI / 180.0; val c = cos(a).toFloat(); val s = sin(a).toFloat()
        val turned = polygons.map { p -> FloatArray(p.size) { i -> val x = p[i - i % 2]; val y = p[i - i % 2 + 1]; if (i % 2 == 0) x * c + y * s else -x * s + y * c } }
        var low = Float.MAX_VALUE; var high = -Float.MAX_VALUE
        turned.forEach { p -> for (i in 0 until p.size / 2) { low = minOf(low, p[i * 2 + 1]); high = max(high, p[i * 2 + 1]) } }
        val count = ((high - low) / gap).toInt()
        if (count < 1) return
        val start = low + (high - low - (count - 1) * gap) / 2f
        for (k in 0 until count) {
            val v = start + k * gap
            val xs = ArrayList<Float>()
            for (p in turned) {
                val n = p.size / 2
                for (i in 0 until n) {
                    val u1 = p[i * 2]; val v1 = p[i * 2 + 1]; val j = (i + 1) % n; val u2 = p[j * 2]; val v2 = p[j * 2 + 1]
                    if ((v1 <= v && v2 > v) || (v2 <= v && v1 > v)) xs += u1 + (v - v1) / (v2 - v1) * (u2 - u1)
                }
            }
            xs.sort()
            for (j in 0 until xs.size / 2) {
                val u0 = xs[j * 2]; val u1 = xs[j * 2 + 1]
                if (u1 - u0 < .4f) continue
                line(u0 * c - v * s, u0 * s + v * c, u1 * c - v * s, u1 * s + v * c)
            }
        }
    }

    fun StampBuilder.plus(cx: Float, cy: Float, half: Float) { line(cx - half, cy, cx + half, cy); line(cx, cy - half, cx, cy + half) }

    fun StampBuilder.minus(cx: Float, cy: Float, half: Float) = line(cx - half, cy, cx + half, cy)

    /** An open arrowhead with its tip at x, y, pointing away from fromX, fromY. */
    fun StampBuilder.head(x: Float, y: Float, fromX: Float, fromY: Float, size: Float = 5f) {
        val length = hypot(x - fromX, y - fromY).coerceAtLeast(1e-3f)
        val ux = (x - fromX) / length; val uy = (y - fromY) / length
        line(x - ux * size - uy * size * .55f, y - uy * size + ux * size * .55f, x, y, x - ux * size + uy * size * .55f, y - uy * size - ux * size * .55f)
    }

    /** A line with an arrowhead at both ends. */
    fun StampBuilder.twoWay(x1: Float, y1: Float, x2: Float, y2: Float, size: Float = 5f) {
        line(x1, y1, x2, y2); head(x2, y2, x1, y1, size); head(x1, y1, x2, y2, size)
    }

    /** A line from the edge of one circle to the edge of another. */
    fun StampBuilder.link(x1: Float, y1: Float, r1: Float, x2: Float, y2: Float, r2: Float) {
        val length = hypot(x2 - x1, y2 - y1); val ux = (x2 - x1) / length; val uy = (y2 - y1) / length
        line(x1 + ux * r1, y1 + uy * r1, x2 - ux * r2, y2 - uy * r2)
    }

    /**
     * The outline of overlapping circles (cx, cy, r) listed clockwise round their middle: a cloud or a tree crown. With [ring]
     * the last circle joins the first; without, the line starts at the bottom of the first circle and ends at the bottom of
     * the last, so a closed shape gets a flat base.
     */
    fun cloudPts(circles: List<FloatArray>, ring: Boolean): FloatArray {
        val mx = circles.map { it[0] }.average().toFloat(); val my = circles.map { it[1] }.average().toFloat()
        fun meet(a: FloatArray, b: FloatArray): FloatArray {
            val d = hypot(b[0] - a[0], b[1] - a[1])
            val along = (a[2] * a[2] - b[2] * b[2] + d * d) / (2f * d)
            val h = sqrt(max(a[2] * a[2] - along * along, 0f))
            val px = a[0] + along * (b[0] - a[0]) / d; val py = a[1] + along * (b[1] - a[1]) / d
            val p1 = floatArrayOf(px + h * (b[1] - a[1]) / d, py - h * (b[0] - a[0]) / d)
            val p2 = floatArrayOf(px - h * (b[1] - a[1]) / d, py + h * (b[0] - a[0]) / d)
            return if (hypot(p1[0] - mx, p1[1] - my) >= hypot(p2[0] - mx, p2[1] - my)) p1 else p2
        }
        fun angle(p: FloatArray, c: FloatArray) = (atan2(p[1] - c[1], p[0] - c[0]) * 180.0 / PI).toFloat()
        val n = circles.size
        val parts = ArrayList<FloatArray>()
        for (i in 0 until n) {
            val c = circles[i]
            val a0 = if (i == 0 && !ring) 90f else angle(meet(circles[(i + n - 1) % n], c), c)
            var a1 = if (i == n - 1 && !ring) 90f else angle(meet(c, circles[(i + 1) % n]), c)
            while (a1 <= a0) a1 += 360f
            parts += arcPts(c[0], c[1], c[2], c[2], a0, a1)
        }
        return join(*parts.toTypedArray())
    }

    /** A heart centred on cx, cy, about 32 x 29 units times [scale]. */
    fun heartPts(cx: Float, cy: Float, scale: Float, steps: Int = 48): FloatArray {
        val out = FloatArray(steps * 2)
        for (i in 0 until steps) {
            val t = 2.0 * PI * i / steps
            val x = 16.0 * sin(t) * sin(t) * sin(t)
            val y = -(13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t)) - 2.5
            out[i * 2] = cx + (x * scale).toFloat(); out[i * 2 + 1] = cy + (y * scale).toFloat()
        }
        return out
    }

    /** Only the parts of a polyline inside a circle, cut exactly at its edge. */
    fun StampBuilder.clipped(points: FloatArray, cx: Float, cy: Float, r: Float) {
        fun inside(i: Int) = hypot(points[i * 2] - cx, points[i * 2 + 1] - cy) <= r
        fun edge(i: Int, j: Int): FloatArray {
            var a = 0f; var b = 1f
            val inA = inside(i)
            repeat(24) {
                val m = (a + b) / 2f
                val x = points[i * 2] + (points[j * 2] - points[i * 2]) * m; val y = points[i * 2 + 1] + (points[j * 2 + 1] - points[i * 2 + 1]) * m
                if ((hypot(x - cx, y - cy) <= r) == inA) a = m else b = m
            }
            val m = (a + b) / 2f
            return floatArrayOf(points[i * 2] + (points[j * 2] - points[i * 2]) * m, points[i * 2 + 1] + (points[j * 2 + 1] - points[i * 2 + 1]) * m)
        }
        val run = ArrayList<Float>()
        val n = points.size / 2
        for (i in 0 until n) {
            if (i > 0 && inside(i) != inside(i - 1)) { val e = edge(i - 1, i); run += e[0]; run += e[1] }
            if (inside(i)) { run += points[i * 2]; run += points[i * 2 + 1] }
            if (!inside(i) || i == n - 1) { if (run.size >= 4) line(*run.toFloatArray()); run.clear() }
        }
    }

    /** A hand with the index finger raised, its tip at about 48, 34; the wrist is open at the bottom. */
    fun StampBuilder.hand() {
        line(*join(
            floatArrayOf(40f, 96f, 40f, 86f, 27.5f, 70.9f),
            arcPts(31f, 68f, 4.5f, 4.5f, 140f, 320f, 8),
            floatArrayOf(42f, 70f, 42f, 40f),
            arcPts(48f, 40f, 6f, 6f, 180f, 360f, 10),
            floatArrayOf(54f, 60f),
            arcPts(59f, 60f, 5f, 5f, 180f, 360f, 8),
            floatArrayOf(64f, 62f),
            arcPts(69f, 62f, 5f, 5f, 180f, 360f, 8),
            floatArrayOf(74f, 65f),
            arcPts(78.5f, 65f, 4.5f, 4.5f, 180f, 360f, 8),
            quadPts(83f, 65f, 84f, 84f, 74f, 96f, 8),
        ))
        line(64f, 62f, 64f, 68f); line(74f, 65f, 74f, 70f)
    }
}
