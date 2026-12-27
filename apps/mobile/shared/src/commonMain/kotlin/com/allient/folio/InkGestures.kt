package com.allient.folio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * What a pen stroke means besides ink: a rough shape to be drawn neatly (the pen held still at its end), or a scribble
 * that crosses writing out. All points are in one unit with equal horizontal and vertical scale (screen or page pixels).
 */

/** A stroke as x, y, x, y… */
private class Path(val xy: FloatArray) {
    val count = xy.size / 2
    fun x(i: Int) = xy[i * 2]
    fun y(i: Int) = xy[i * 2 + 1]
    val left = (0 until count).minOf(::x)
    val right = (0 until count).maxOf(::x)
    val top = (0 until count).minOf(::y)
    val bottom = (0 until count).maxOf(::y)
    val width = right - left
    val height = bottom - top
    val diagonal = hypot(width, height)
    val length = (1 until count).sumOf { hypot(x(it) - x(it - 1), y(it) - y(it - 1)).toDouble() }.toFloat()
}

/**
 * The neat outline a rough stroke stands for (x, y, x, y…), or null when it looks like no shape: a straight line (level or
 * upright when nearly so), an ellipse or circle, a triangle, or a four-sided figure (squared up when nearly level).
 * Strokes smaller than [minSize] are left alone, so holding the pen after a letter changes nothing.
 */
fun recognizeShape(points: FloatArray, minSize: Float): FloatArray? {
    if (points.size < 6) return null
    val path = Path(points)
    if (path.diagonal < minSize || !path.diagonal.isFinite()) return null
    val gap = hypot(path.x(path.count - 1) - path.x(0), path.y(path.count - 1) - path.y(0))
    return if (gap > path.diagonal * .25f) straightLine(path) else closedShape(path)
}

/**
 * The arrow a stroke drawn without lifting stands for (its tail and tip: x, y, x, y), or null: a nearly straight shaft and,
 * from its tip, a head that falls back on both sides of it (issue #45). Level or upright when nearly so, like a line.
 */
fun recognizeArrow(points: FloatArray, minSize: Float): FloatArray? {
    if (points.size < 8) return null
    val path = Path(points)
    val ax = path.x(0); val ay = path.y(0)
    val tip = (0 until path.count).maxBy { hypot(path.x(it) - ax, path.y(it) - ay) }
    val tx = path.x(tip); val ty = path.y(tip)
    val shaft = hypot(tx - ax, ty - ay)
    if (tip == 0 || shaft < minSize || !shaft.isFinite()) return null
    val line = straightLine(Path(points.copyOfRange(0, (tip + 1) * 2))) ?: return null
    val ux = (tx - ax) / shaft; val uy = (ty - ay) / shaft
    var left = 0f; var right = 0f
    for (i in tip + 1 until path.count) {
        val dx = path.x(i) - tx; val dy = path.y(i) - ty
        val back = -(dx * ux + dy * uy)
        val side = dy * ux - dx * uy
        // A head is short and lies behind the tip; anything else after the shaft is more drawing.
        if (hypot(dx, dy) > shaft * .5f || back < -shaft * .05f) return null
        if (back > abs(side) * .2f) { left = max(left, -side); right = max(right, side) }
    }
    val least = max(shaft * .05f, minSize * .12f)
    return if (left >= least && right >= least) line else null
}

private fun straightLine(path: Path): FloatArray? {
    val ax = path.x(0); val ay = path.y(0)
    var bx = path.x(path.count - 1); var by = path.y(path.count - 1)
    val chord = hypot(bx - ax, by - ay)
    if (path.length > chord * 1.15f) return null
    for (i in 0 until path.count) if (distanceToLine(path.x(i), path.y(i), ax, ay, bx, by) > chord * .06f) return null
    val slope = abs(atan2(by - ay, bx - ax)) * 180f / PI.toFloat()
    if (slope < LEVEL_DEGREES || slope > 180f - LEVEL_DEGREES) by = ay
    if (abs(slope - 90f) < LEVEL_DEGREES) bx = ax
    return floatArrayOf(ax, ay, bx, by)
}

private fun closedShape(path: Path): FloatArray? {
    if (min(path.width, path.height) < path.diagonal * .15f) return null
    val corners = corners(path)
    val polygonError = if (corners.size in 3..4) meanDistance(path, closed(corners)) / path.diagonal else Float.MAX_VALUE
    val ellipse = ellipse(path)
    val ellipseError = meanDistance(path, ellipse) / path.diagonal
    return when {
        polygonError < POLYGON_ERROR && polygonError < ellipseError ->
            if (corners.size == 4 && nearlyLevel(corners)) floatArrayOf(
                path.left, path.top, path.right, path.top, path.right, path.bottom, path.left, path.bottom, path.left, path.top,
            ) else closed(corners)
        ellipseError < ELLIPSE_ERROR -> ellipse
        else -> null
    }
}

/** The stroke's corners: the points a loose simplification keeps, without those that barely turn or sit on each other. */
private fun corners(path: Path): List<Pair<Float, Float>> {
    // Simplified in two halves from the point farthest from the start, since a closed stroke has no chord of its own.
    val far = (0 until path.count).maxBy { hypot(path.x(it) - path.x(0), path.y(it) - path.y(0)) }
    if (far == 0) return emptyList()
    val tolerance = path.diagonal * .07f
    val first = simplifyInk(path.xy.copyOfRange(0, (far + 1) * 2), tolerance)
    val second = simplifyInk(path.xy.copyOfRange(far * 2, path.count * 2), tolerance)
    val found = (first.toPoints() + second.toPoints().drop(1)).toMutableList()
    var changed = true
    while (changed && found.size > 2) {
        changed = false
        for (i in found.indices) {
            val before = found[(i + found.size - 1) % found.size]
            val here = found[i]
            val after = found[(i + 1) % found.size]
            val close = hypot(after.first - here.first, after.second - here.second) < path.diagonal * .12f
            if (close || turnDegrees(before, here, after) < 28f) { found.removeAt(i); changed = true; break }
        }
    }
    return found
}

private fun FloatArray.toPoints() = List(size / 2) { this[it * 2] to this[it * 2 + 1] }

private fun turnDegrees(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>): Float {
    val turn = abs(atan2(c.second - b.second, c.first - b.first) - atan2(b.second - a.second, b.first - a.first)) * 180f / PI.toFloat()
    return if (turn > 180f) 360f - turn else turn
}

private fun closed(corners: List<Pair<Float, Float>>): FloatArray {
    val result = FloatArray((corners.size + 1) * 2)
    for (i in 0..corners.size) {
        val corner = corners[i % corners.size]
        result[i * 2] = corner.first; result[i * 2 + 1] = corner.second
    }
    return result
}

private fun nearlyLevel(corners: List<Pair<Float, Float>>) = corners.indices.all { i ->
    val a = corners[i]; val b = corners[(i + 1) % corners.size]
    val slope = abs(atan2(b.second - a.second, b.first - a.first)) * 180f / PI.toFloat()
    min(min(slope, 180f - slope), abs(slope - 90f)) < 12f
}

/** The ellipse in the stroke's box, a circle when the box is nearly square. */
private fun ellipse(path: Path): FloatArray {
    val cx = (path.left + path.right) / 2f
    val cy = (path.top + path.bottom) / 2f
    var rx = path.width / 2f
    var ry = path.height / 2f
    if (min(rx, ry) > max(rx, ry) * .85f) { rx = (rx + ry) / 2f; ry = rx }
    val result = FloatArray((ELLIPSE_STEPS + 1) * 2)
    for (i in 0..ELLIPSE_STEPS) {
        val angle = i * 2.0 * PI / ELLIPSE_STEPS
        result[i * 2] = cx + rx * cos(angle).toFloat()
        result[i * 2 + 1] = cy + ry * sin(angle).toFloat()
    }
    return result
}

private fun meanDistance(path: Path, outline: FloatArray): Float {
    var total = 0f
    for (i in 0 until path.count) {
        var nearest = Float.MAX_VALUE
        for (s in 0 until outline.size / 2 - 1) nearest = min(nearest, distanceToLine(path.x(i), path.y(i), outline[s * 2], outline[s * 2 + 1], outline[s * 2 + 2], outline[s * 2 + 3]))
        total += nearest
    }
    return total / path.count
}

private fun distanceToLine(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val lengthSquared = dx * dx + dy * dy
    val t = if (lengthSquared == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0f, 1f)
    return hypot(ax + t * dx - px, ay + t * dy - py)
}

/**
 * Whether a stroke is a scribble: it goes back and forth at least [SCRIBBLE_TURNS] times, level or upright, and is far
 * longer than the room it takes. Being a scribble is not enough to erase: see [crossesOut].
 */
fun isScribble(points: FloatArray, minSize: Float): Boolean {
    if (points.size < 12) return false
    val path = Path(points)
    if (path.diagonal < minSize || path.length < path.diagonal * 3f) return false
    return reversals(path, 0, path.width) >= SCRIBBLE_TURNS || reversals(path, 1, path.height) >= SCRIBBLE_TURNS
}

/** How often the stroke turns back along one axis, ignoring wobbles smaller than a third of its extent. */
private fun reversals(path: Path, axis: Int, extent: Float): Int {
    val swing = extent / 3f
    if (swing <= 0f) return 0
    var turns = 0
    var direction = 0
    var extreme = path.xy[axis]
    for (i in 1 until path.count) {
        val value = path.xy[i * 2 + axis]
        if (direction == 0) {
            if (abs(value - extreme) >= swing) { direction = if (value > extreme) 1 else -1; extreme = value }
        } else if ((value - extreme) * direction > 0) extreme = value
        else if ((extreme - value) * direction >= swing) { turns++; direction = -direction; extreme = value }
    }
    return turns
}

/**
 * Whether [scribble] crosses out a box (a line of text): most of it lies on the box, and it spans most of the box both
 * ways, like a line struck through. A scribble beside the box, or a short one on a corner of it, leaves it alone.
 */
fun scribbleCoversBox(scribble: FloatArray, left: Float, top: Float, right: Float, bottom: Float, slack: Float): Boolean {
    val count = scribble.size / 2
    if (count < 2 || right <= left || bottom <= top) return false
    // A scribble overshoots the ends of what it strikes out, and wanders a little above and below it.
    val sideSlack = slack + (right - left) * .15f
    val verticalSlack = slack + (bottom - top) * .35f
    var inside = 0
    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    for (i in 0 until count) {
        val x = scribble[i * 2]; val y = scribble[i * 2 + 1]
        if (x < left - sideSlack || x > right + sideSlack || y < top - verticalSlack || y > bottom + verticalSlack) continue
        inside++
        minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
    }
    if (inside < count * .7f) return false
    val across = min(maxX, right) - max(minX, left)
    val down = min(maxY, bottom) - max(minY, top)
    return across >= (right - left) * .6f && down >= (bottom - top) * .5f
}

/**
 * Whether [scribble] crosses out [stroke]: it cuts through it (or covers a dot) and most of the stroke lies under the
 * scribble, so shading over a long line, a frame or a ruled margin leaves it alone.
 */
fun crossesOut(scribble: FloatArray, stroke: FloatArray, tolerance: Float): Boolean {
    if (scribble.size < 4 || stroke.size < 2) return false
    val over = Path(scribble)
    val under = Path(stroke)
    if (under.left > over.right + tolerance || under.right < over.left - tolerance ||
        under.top > over.bottom + tolerance || under.bottom < over.top - tolerance) return false
    // Measured along the stroke, not by its points: a straight shape has only two of them, far apart.
    var inside = 0
    var samples = 0
    for (i in 0 until max(under.count - 1, 1)) {
        val next = min(i + 1, under.count - 1)
        val dx = under.x(next) - under.x(i)
        val dy = under.y(next) - under.y(i)
        val steps = (hypot(dx, dy) / tolerance.coerceAtLeast(1f)).toInt().coerceIn(1, 256)
        for (step in 0 until steps) {
            val x = under.x(i) + dx * (step + .5f) / steps
            val y = under.y(i) + dy * (step + .5f) / steps
            samples++
            if (x in over.left - tolerance..over.right + tolerance && y in over.top - tolerance..over.bottom + tolerance) inside++
        }
    }
    if (inside * 10 < samples * 6) return false
    // A dot or a tiny mark has nothing to cut: passing close over it is enough.
    if (under.diagonal <= tolerance * 2f) return (0 until over.count - 1).any {
        distanceToLine(under.x(0), under.y(0), over.x(it), over.y(it), over.x(it + 1), over.y(it + 1)) <= tolerance
    }
    return (0 until under.count - 1).any { u ->
        (0 until over.count - 1).any { o ->
            segmentsCross(under.x(u), under.y(u), under.x(u + 1), under.y(u + 1), over.x(o), over.y(o), over.x(o + 1), over.y(o + 1))
        }
    }
}

private fun segmentsCross(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float): Boolean {
    fun side(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) = (qx - px) * (ry - py) - (qy - py) * (rx - px)
    val first = side(ax, ay, bx, by, cx, cy)
    val second = side(ax, ay, bx, by, dx, dy)
    val third = side(cx, cy, dx, dy, ax, ay)
    val fourth = side(cx, cy, dx, dy, bx, by)
    return (first > 0) != (second > 0) && (third > 0) != (fourth > 0)
}

private const val LEVEL_DEGREES = 4f
private const val POLYGON_ERROR = .035f
private const val ELLIPSE_ERROR = .045f
private const val ELLIPSE_STEPS = 96
private const val SCRIBBLE_TURNS = 4
