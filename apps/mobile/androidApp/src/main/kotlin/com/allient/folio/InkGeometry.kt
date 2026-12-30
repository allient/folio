package com.allient.folio

import androidx.compose.ui.geometry.Offset
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Vector hit testing in page pixels. A swept eraser also cuts between input samples. */
internal object InkGeometry {
    private const val EPSILON = .000001f
    private const val INSIDE_SAMPLES = 16
    private data class Interval(val start: Float, val end: Float)
    fun contains(point: Offset, polygon: List<Offset>): Boolean {
        if (polygon.size < 3) return false
        var result = false
        var previous = polygon.last()
        for (current in polygon) {
            if (distanceSquared(point, previous, current) < EPSILON * EPSILON) return true
            if ((current.y > point.y) != (previous.y > point.y) &&
                point.x < (previous.x - current.x) * (point.y - current.y) / (previous.y - current.y) + current.x) result = !result
            previous = current
        }
        return result
    }

    /** Whether [point] lies within the stroke's bounds grown by [padding] (normalized units). */
    fun nearBounds(stroke: InkStroke, point: Offset, padding: Float = 0f): Boolean {
        if (stroke.points.isEmpty()) return false
        val box = stroke.bounds
        return point.x >= box.left - padding && point.x <= box.right + padding &&
            point.y >= box.top - padding && point.y <= box.bottom + padding
    }

    // Runs for every stroke on the page when a lasso closes, on the main thread: reject by bounds
    // first and walk the points in place, or dense pages time out input dispatching (ANR).
    fun intersects(stroke: InkStroke, polygon: List<Offset>): Boolean {
        if (polygon.size < 3 || stroke.points.isEmpty()) return false
        var left = Float.MAX_VALUE; var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (p in polygon) { left = min(left, p.x); top = min(top, p.y); right = max(right, p.x); bottom = max(bottom, p.y) }
        val box = stroke.bounds
        if (box.right + EPSILON < left || box.left - EPSILON > right ||
            box.bottom + EPSILON < top || box.top - EPSILON > bottom) return false
        if (ShapeConnections.isConnector(stroke)) return ShapeConnections.parts(stroke).any { intersects(it, polygon) }
        if (stroke.filled && SolidPen.isCoded(stroke)) {
            // The painted parts, then the lines below: a stamp also has open ones.
            if (SolidPen.fills(stroke.points).any { FilledInkEraser.intersectsPolygon(stroke.copy(points = it), polygon) }) return true
        } else if (stroke.filled) return FilledInkEraser.intersectsPolygon(stroke, polygon)
        val points = stroke.points
        for (p in points) if (contains(Offset(p.x, p.y), polygon)) return true
        for (index in 0 until points.lastIndex) {
            val a = Offset(points[index].x, points[index].y)
            val b = Offset(points[index + 1].x, points[index + 1].y)
            if (max(a.x, b.x) + EPSILON < left || min(a.x, b.x) - EPSILON > right ||
                max(a.y, b.y) + EPSILON < top || min(a.y, b.y) - EPSILON > bottom) continue
            for (i in polygon.indices) if (segmentsIntersect(a, b, polygon[i], polygon[(i + 1) % polygon.size])) return true
        }
        return false
    }

    /** Whether [polygon] lies wholly in the paint of a filled [stroke], away from its line: the stroke is only around it. */
    fun surrounds(stroke: InkStroke, polygon: List<Offset>) = stroke.filled && !intersects(stroke.copy(filled = false), polygon)

    /**
     * What a loop picks of the strokes it [touched]: those that lie mostly inside it. Dots circled inside a big box leave
     * the box alone, filled or not, and a line that only runs through the loop stays (issue #36). When nothing lies
     * mostly inside, everything it touched is meant, so a piece of one long line is enough to pick the line.
     */
    fun lassoed(touched: List<InkStroke>, polygon: List<Offset>): List<InkStroke> =
        if (touched.size < 2) touched else touched.filter { mostlyInside(it, polygon) }.ifEmpty { touched }

    /** Whether [cut] can part [stroke]: a line of ink. Fills, stamps and arrows are taken whole or not at all. */
    fun cuttable(stroke: InkStroke) = !stroke.filled && !ShapeConnections.isConnector(stroke) && !SolidPen.isCoded(stroke)

    /**
     * [stroke] parted where it crosses the line of [polygon]: what lies inside, then what lies outside, each piece in the
     * order it was written. A stroke that does not cross comes back whole on its side.
     */
    fun cut(stroke: InkStroke, polygon: List<Offset>): Pair<List<InkStroke>, List<InkStroke>> {
        val points = stroke.points
        val inside = mutableListOf<List<InkPoint>>(); val outside = mutableListOf<List<InkPoint>>()
        if (points.size < 2) return if (points.isNotEmpty() && contains(Offset(points[0].x, points[0].y), polygon)) listOf(stroke) to emptyList() else emptyList<InkStroke>() to listOf(stroke)
        val left = polygon.minOf { it.x }; val right = polygon.maxOf { it.x }; val top = polygon.minOf { it.y }; val bottom = polygon.maxOf { it.y }
        // Plain numbers: a big loop over a full page tests every point of the ink against every point of the loop.
        val count = polygon.size
        val xs = FloatArray(count + 1) { polygon[it % count].x }; val ys = FloatArray(count + 1) { polygon[it % count].y }
        // The side stays the same until the line is met, so it is worked out only there.
        var met = true
        var piece = mutableListOf<InkPoint>(); var within: Boolean? = null
        fun finish() { if (piece.size > 1) (if (within == true) inside else outside) += piece; piece = mutableListOf() }
        val at = ArrayList<Float>()
        for (index in 0 until points.lastIndex) {
            val a = points[index]; val b = points[index + 1]
            at.clear(); at += 0f
            var check = met; met = false
            val lowX = min(a.x, b.x); val highX = max(a.x, b.x); val lowY = min(a.y, b.y); val highY = max(a.y, b.y)
            if (highX >= left && lowX <= right && highY >= top && lowY <= bottom) for (i in 0 until count) {
                val px = xs[i]; val py = ys[i]; val qx = xs[i + 1]; val qy = ys[i + 1]
                if (max(px, qx) < lowX || min(px, qx) > highX || max(py, qy) < lowY || min(py, qy) > highY) continue
                check = true; met = true
                val dx = b.x - a.x; val dy = b.y - a.y; val ex = qx - px; val ey = qy - py
                val cross = dx * ey - dy * ex
                if (cross == 0f) continue
                val t = ((px - a.x) * ey - (py - a.y) * ex) / cross
                val u = ((px - a.x) * dy - (py - a.y) * dx) / cross
                if (t > 0f && t < 1f && u in 0f..1f) at += t
            }
            at += 1f; at.sort()
            fun point(t: Float) = when (t) { 0f -> a; 1f -> b; else -> InkPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.pressure + (b.pressure - a.pressure) * t,
                a.elapsedMillis + ((b.elapsedMillis - a.elapsedMillis) * t).toLong()) }
            for (i in 0 until at.lastIndex) {
                val from = at[i]; val to = at[i + 1]
                if (to <= from) continue
                val middle = (from + to) / 2f
                val side = if (!check && within != null) within == true else contains(Offset(a.x + (b.x - a.x) * middle, a.y + (b.y - a.y) * middle), polygon)
                if (side != within) { finish(); within = side; piece += point(from) } else if (piece.isEmpty()) piece += point(from)
                piece += point(to)
            }
        }
        finish()
        if (inside.isEmpty()) return emptyList<InkStroke>() to listOf(stroke)
        if (outside.isEmpty()) return listOf(stroke) to emptyList()
        fun made(pieces: List<List<InkPoint>>) = pieces.map { stroke.copy(id = UUID.randomUUID().toString(), points = it) }
        return made(inside) to made(outside)
    }

    /** Whether more than half of the stroke's length lies inside [polygon], told by [INSIDE_SAMPLES] places along it. */
    fun mostlyInside(stroke: InkStroke, polygon: List<Offset>): Boolean {
        val points = stroke.points
        if (points.isEmpty()) return false
        var length = 0f
        for (i in 0 until points.lastIndex) length += (Offset(points[i + 1].x, points[i + 1].y) - Offset(points[i].x, points[i].y)).getDistance()
        if (length < EPSILON) return contains(Offset(points[0].x, points[0].y), polygon)
        val step = length / INSIDE_SAMPLES
        var inside = 0; var next = step / 2; var walked = 0f
        for (i in 0 until points.lastIndex) {
            val a = Offset(points[i].x, points[i].y); val b = Offset(points[i + 1].x, points[i + 1].y)
            val part = (b - a).getDistance()
            while (part > 0f && next <= walked + part) { if (contains(a + (b - a) * ((next - walked) / part), polygon)) inside++; next += step }
            walked += part
        }
        return inside * 2 > INSIDE_SAMPLES
    }

    private fun segmentsIntersect(a: Offset, b: Offset, c: Offset, d: Offset): Boolean {
        fun cross(p: Offset, q: Offset, r: Offset) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        if (max(a.x, b.x) + EPSILON < min(c.x, d.x) || max(c.x, d.x) + EPSILON < min(a.x, b.x) ||
            max(a.y, b.y) + EPSILON < min(c.y, d.y) || max(c.y, d.y) + EPSILON < min(a.y, b.y)) return false
        return cross(a, b, c) * cross(a, b, d) <= 0f && cross(c, d, a) * cross(c, d, b) <= 0f
    }

    private fun distanceSquared(p: Offset, a: Offset, b: Offset): Float {
        val v = b - a
        val length = v.x * v.x + v.y * v.y
        val t = if (length < EPSILON) 0f else (((p - a).x * v.x + (p - a).y * v.y) / length).coerceIn(0f, 1f)
        val delta = p - (a + v * t)
        return delta.x * delta.x + delta.y * delta.y
    }

    /**
     * The page after the eraser swept from [from] to [to] (page fractions; [radius] and sizes in pixels): strokes it
     * touched are removed ([wholeStroke]) or cut into the pieces left. With a [ready][StrokeIndex.ready] [index] only the
     * strokes it holds near the sweep are looked at instead of every stroke on the page; the result is the same.
     */
    fun erase(strokes: List<InkStroke>, from: Offset, to: Offset, radius: Float, width: Float, height: Float,
              wholeStroke: Boolean, index: StrokeIndex? = null, editable: (InkStroke) -> Boolean): List<InkStroke> {
        val start = Offset(from.x * width, from.y * height)
        val end = Offset(to.x * width, to.y * height)
        // Until the tree is built (on a worker, see StrokeIndex.prepare) every stroke is looked at.
        if (index == null || !index.ready) {
            var changed = false
            val result = strokes.flatMap { stroke ->
                eraseStroke(stroke, start, end, radius, width, height, wholeStroke, editable)?.also { changed = true } ?: listOf(stroke)
            }
            return if (changed) result else strokes
        }
        index.sync(strokes)
        // Reach of the widest stroke: no stroke whose box lies beyond it can be touched (one pixel more for rounding).
        val reach = radius + index.maxWidth * width / 600f * 1.3f + 1f
        val near = index.near((min(start.x, end.x) - reach) / width, (min(start.y, end.y) - reach) / height,
            (max(start.x, end.x) + reach) / width, (max(start.y, end.y) + reach) / height)
        val replaced = IdentityHashMap<InkStroke, List<InkStroke>>()
        for (stroke in near) eraseStroke(stroke, start, end, radius, width, height, wholeStroke, editable)?.let { replaced[stroke] = it }
        if (replaced.isEmpty()) return strokes
        // A move touches a few strokes: comparing references to those few is cheaper than hashing every stroke on the page.
        val touched = replaced.keys.toTypedArray()
        val result = ArrayList<InkStroke>(strokes.size)
        if (touched.size > 16) for (stroke in strokes) replaced[stroke]?.let(result::addAll) ?: result.add(stroke)
        else for (stroke in strokes) {
            var match: InkStroke? = null
            for (key in touched) if (key === stroke) { match = key; break }
            if (match == null) result.add(stroke) else result.addAll(replaced.getValue(match))
        }
        index.replaced(result, replaced.keys, replaced.values.flatten())
        return result
    }

    /** What the sweep leaves of [stroke] (pixels), or null when it does not touch it. */
    private fun eraseStroke(stroke: InkStroke, start: Offset, end: Offset, radius: Float, width: Float, height: Float,
                            wholeStroke: Boolean, editable: (InkStroke) -> Boolean): List<InkStroke>? {
        if (!editable(stroke) || stroke.points.isEmpty()) return null
        val box = stroke.bounds
        val padding = radius + stroke.width * width / 600f * 1.3f
        if (box.right * width + padding < min(start.x, end.x) || box.left * width - padding > max(start.x, end.x) ||
            box.bottom * height + padding < min(start.y, end.y) || box.top * height - padding > max(start.y, end.y)) return null
        // A connector is several lines and tips in one stroke, with moves between them that are not ink.
        if (ShapeConnections.isConnector(stroke)) {
            var touched = false
            val left = ShapeConnections.parts(stroke).flatMap { part ->
                eraseStroke(part, start, end, radius, width, height, wholeStroke, editable)?.also { touched = true } ?: listOf(part)
            }
            return if (!touched) null else if (wholeStroke) emptyList() else left
        }
        if (stroke.filled) {
            val cut = FilledInkEraser.cut(stroke, start, end, radius, width, height, wholeStroke)
            return if (cut.singleOrNull() === stroke) null else cut
        }
        // Include the ink's width so a thick nib is erased when its visible edge is touched.
        val pressure = stroke.points.maxOf { it.pressure }.coerceIn(0f, 1f)
        val factor = if (JetpackInkEngine.current(stroke.engine)) when (stroke.brush) {
            "Pen" -> .2f + 1.6f * pressure
            "Pencil" -> .15f + 1.3f * pressure
            "Fountain pen" -> .15f + 1.95f * pressure
            "Brush pen" -> .08f + 2.52f * pressure
            else -> 1f
        } else 1f
        val effectiveRadius = radius + stroke.width * width / 600f * factor / 2f
        fun screen(p: InkPoint) = Offset(p.x * width, p.y * height)
        if (stroke.points.size == 1) {
            if (distanceSquared(screen(stroke.points.first()), start, end) <= effectiveRadius * effectiveRadius) {
                return emptyList()
            }
            return null
        }
        val cuts = stroke.points.zipWithNext().map { (a, b) -> capsuleIntervals(screen(a), screen(b), start, end, effectiveRadius) }
        if (cuts.all { it.isEmpty() }) return null
        if (wholeStroke) return emptyList()
        val pieces = mutableListOf<List<InkPoint>>()
        var piece = mutableListOf<InkPoint>()
        fun finish() { if (piece.isNotEmpty()) pieces += piece; piece = mutableListOf() }
        stroke.points.zipWithNext().forEachIndexed { index, (a, b) ->
            fun at(t: Float) = InkPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t,
                a.pressure + (b.pressure - a.pressure) * t,
                a.elapsedMillis + ((b.elapsedMillis - a.elapsedMillis) * t).toLong())
            fun append(t: Float) { val p = at(t); if (piece.lastOrNull() != p) piece += p }
            var cursor = 0f
            for (cut in cuts[index]) {
                if (cut.start > cursor + EPSILON) { append(cursor); append(cut.start) }
                finish(); cursor = cut.end
            }
            if (cursor < 1f - EPSILON) { append(cursor); append(1f) }
        }
        finish()
        return pieces.map { stroke.copy(id = UUID.randomUUID().toString(), points = it, filled = false) }
    }

    /** Exact segment/capsule intersections, avoiding gaps and thousands of interpolated points. */
    private fun capsuleIntervals(a: Offset, b: Offset, start: Offset, end: Offset, radius: Float): List<Interval> {
        val intervals = mutableListOf<Interval>()
        val v = b - a
        fun circle(center: Offset) {
            val delta = a - center
            val aa = v.x * v.x + v.y * v.y
            val cc = delta.x * delta.x + delta.y * delta.y - radius * radius
            if (aa < EPSILON) { if (cc <= 0) intervals += Interval(0f, 1f); return }
            val bb = 2f * (delta.x * v.x + delta.y * v.y)
            val discriminant = bb * bb - 4f * aa * cc
            if (discriminant < 0f) return
            val root = sqrt(discriminant)
            val low = max(0f, (-bb - root) / (2f * aa))
            val high = min(1f, (-bb + root) / (2f * aa))
            if (low <= high) intervals += Interval(low, high)
        }
        circle(start)
        val axis = end - start
        val length = axis.getDistance()
        if (length > EPSILON) {
            circle(end)
            val u = axis / length
            val relative = a - start
            var low = 0f; var high = 1f
            fun slab(origin: Float, delta: Float, minimum: Float, maximum: Float): Boolean {
                if (abs(delta) < EPSILON) return origin in minimum..maximum
                val t1 = (minimum - origin) / delta; val t2 = (maximum - origin) / delta
                low = max(low, min(t1, t2)); high = min(high, max(t1, t2))
                return low <= high
            }
            if (slab(relative.x * u.x + relative.y * u.y, v.x * u.x + v.y * u.y, 0f, length) &&
                slab(relative.x * -u.y + relative.y * u.x, v.x * -u.y + v.y * u.x, -radius, radius)) intervals += Interval(low, high)
        }
        val merged = mutableListOf<Interval>()
        for (interval in intervals.sortedBy { it.start }) {
            val last = merged.lastOrNull()
            if (last != null && interval.start <= last.end + EPSILON) merged[merged.lastIndex] = Interval(last.start, max(last.end, interval.end))
            else merged += interval
        }
        return merged
    }
}
