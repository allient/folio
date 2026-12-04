package com.allient.folio

import kotlin.math.sqrt

/**
 * Thins a stroke for export: [points] is x, y, x, y… and the result keeps the ends and every point that sticks out more than
 * [tolerance] (in the same units) from the straight line between the points kept around it (Ramer–Douglas–Peucker).
 * A pen writes hundreds of samples along a curve that a few points describe just as well, and a PDF holds every one of them
 * as an object, so a book with many brush strokes could run the app out of memory when exported.
 *
 * Strokes of one or two points, and a [tolerance] of zero or less, come back unchanged. It loops instead of recursing, so any length works.
 */
fun simplifyInk(points: FloatArray, tolerance: Float): FloatArray {
    val count = points.size / 2
    if (count <= 2 || tolerance <= 0f) return points
    val keep = BooleanArray(count)
    keep[0] = true
    keep[count - 1] = true
    val spans = ArrayDeque<Int>()
    spans.addLast(0); spans.addLast(count - 1)
    while (spans.isNotEmpty()) {
        val end = spans.removeLast()
        val start = spans.removeLast()
        if (end - start < 2) continue
        var farthest = -1
        var farthestDistance = tolerance
        for (i in start + 1 until end) {
            val distance = distanceToSegment(points[i * 2], points[i * 2 + 1], points[start * 2], points[start * 2 + 1], points[end * 2], points[end * 2 + 1])
            if (distance > farthestDistance) { farthestDistance = distance; farthest = i }
        }
        if (farthest < 0) continue
        keep[farthest] = true
        spans.addLast(start); spans.addLast(farthest)
        spans.addLast(farthest); spans.addLast(end)
    }
    val kept = keep.count { it }
    val result = FloatArray(kept * 2)
    var next = 0
    for (i in 0 until count) if (keep[i]) { result[next++] = points[i * 2]; result[next++] = points[i * 2 + 1] }
    return result
}

private fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val lengthSquared = dx * dx + dy * dy
    // A closed stroke ends where it began: measure from that one point.
    val t = if (lengthSquared == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0f, 1f)
    val cx = ax + t * dx - px
    val cy = ay + t * dy - py
    return sqrt(cx * cx + cy * cy)
}
