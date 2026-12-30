package com.allient.folio

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min

/**
 * An arrow drawn by hand (issues #45 and #56), neat: its two ends, the points its line goes through between them and what
 * stands on each end. [path] is Straight (no points between), Elbow (level and upright runs, [via] their corners) or Free.
 */
class DrawnArrow(val from: Offset, val to: Offset, val via: List<Offset>, val path: ConnectorPath, val rounded: Boolean, val start: ConnectorEnd, val end: ConnectorEnd)

/**
 * The arrow [points] (x, y, x, y…, one unit both ways) stand for, or null when they are other drawing. The head may be at
 * either end or both, open, closed or a flat bar, and the line may be straight, bent or curved. [before] is the stroke
 * drawn just before, for an arrow whose line and head are two strokes: then only an arrow of both counts.
 */
fun recognizeArrow(points: FloatArray, minSize: Float, before: FloatArray? = null): DrawnArrow? {
    val drawn = offsets(points)
    if (drawn.size < 2) return null
    if (before == null) return arrowOf(drawn, minSize)
    val earlier = offsets(before)
    if (earlier.size < 2) return null
    // Line first or head first: the line's nearer end meets the head.
    return joinedArrow(earlier, drawn, minSize) ?: joinedArrow(drawn, earlier, minSize)
}

private fun offsets(xy: FloatArray): List<Offset> = buildList {
    for (i in 0 until xy.size / 2) Offset(xy[i * 2], xy[i * 2 + 1]).let { if (it.x.isFinite() && it.y.isFinite() && it != lastOrNull()) add(it) }
}

private fun joinedArrow(line: List<Offset>, head: List<Offset>, minSize: Float): DrawnArrow? {
    fun away(p: Offset) = head.minOf { (it - p).getDistance() }
    // The head has to begin where the line ends, not somewhere along it. A line that comes back to its start may end at either.
    val ways = if (away(line.last()) <= away(line.first())) listOf(line, line.asReversed()) else listOf(line.asReversed(), line)
    return ways.firstNotNullOfOrNull { arrowOf(it + head, minSize, seam = it.lastIndex) }
}

private class Tip(val at: Int, val point: Offset, val kind: ConnectorEnd)

private fun arrowOf(drawn: List<Offset>, minSize: Float, seam: Int? = null): DrawnArrow? {
    val endTip = tipOf(drawn, minSize, seam)
    if (seam != null && endTip == null) return null
    val front = if (endTip == null) drawn else drawn.subList(0, endTip.at + 1)
    val startTip = tipOf(front.asReversed(), minSize, null)
    if (endTip == null && startTip == null) return null
    val body = if (startTip == null) front else front.subList(front.lastIndex - startTip.at, front.size)
    val line = ArrayList(body)
    // A line that stops inside its head goes on to the point; one that reached it ends there.
    fun reach(tip: Tip?, first: Boolean) {
        tip ?: return
        val i = if (first) 0 else line.lastIndex
        if (line.size > 2 && (line[i] - tip.point).getDistance() < minSize * .25f) line[i] = tip.point else line.add(if (first) 0 else line.size, tip.point)
    }
    reach(endTip, false); reach(startTip, true)
    val length = ShapeConnections.length(line)
    if (line.size < 2 || length < minSize) return null
    val start = startTip?.kind ?: ConnectorEnd.None; val end = endTip?.kind ?: ConnectorEnd.None
    straight(line, minSize)?.let { (a, b) -> return DrawnArrow(a, b, emptyList(), ConnectorPath.Straight, true, start, end) }
    corners(line, length)?.let { (via, square) ->
        return DrawnArrow(line.first(), line.last(), via, if (square && via.size > 1) ConnectorPath.Elbow else ConnectorPath.Free, false, start, end)
    }
    return curve(line, length, minSize)?.let { DrawnArrow(line.first(), line.last(), it, ConnectorPath.Free, true, start, end) }
}

/** The head at the end of [drawn]: where the line stops, its point and whether it is an arrow or a flat bar. */
private fun tipOf(drawn: List<Offset>, minSize: Float, seam: Int?): Tip? {
    if (drawn.size < 4) return null
    val along = FloatArray(drawn.size)
    for (i in 1 until drawn.size) along[i] = along[i - 1] + (drawn[i] - drawn[i - 1]).getDistance()
    val total = along.last()
    val turns = simplified(drawn, max(total * .008f, minSize * .04f), seam)
    // Measured past the points beside it: a hand turns a corner in two or three small steps.
    val apart = max(total * .04f, minSize * .2f)
    val sharp = FloatArray(turns.size) { k ->
        val here = drawn[turns[k]]
        val from = (k - 1 downTo 0).firstOrNull { (drawn[turns[it]] - here).getDistance() >= apart }
        val to = (k + 1..turns.lastIndex).firstOrNull { (drawn[turns[it]] - here).getDistance() >= apart }
        if (from == null || to == null) return@FloatArray 0f
        angle(here - drawn[turns[from]], drawn[turns[to]] - here)
    }
    // How far round the pen went, one way less the other: a closed head goes round once, a spiral more.
    val round = FloatArray(turns.size)
    for (k in turns.lastIndex - 1 downTo 1) {
        val p = drawn[turns[k]] - drawn[turns[k - 1]]; val q = drawn[turns[k + 1]] - drawn[turns[k]]
        round[k] = round[k + 1] + if (p.x * q.y < p.y * q.x) -angle(p, q) else angle(p, q)
    }
    fun at(distance: Float): Offset {
        var i = along.asList().binarySearch(distance.coerceIn(0f, total)).let { if (it < 0) -it - 1 else it }.coerceIn(1, drawn.lastIndex)
        while (i > 1 && along[i] == along[i - 1]) i--
        val step = along[i] - along[i - 1]
        return if (step <= 0f) drawn[i] else drawn[i - 1] + (drawn[i] - drawn[i - 1]) * ((distance - along[i - 1]) / step).coerceIn(0f, 1f)
    }
    // The last place that works: earlier ones would take the end of the line into the head.
    for (k in turns.lastIndex - 1 downTo 1) {
        val s = turns[k]
        // A head turns sharply, at its point and at a side. An arc only bends round.
        val bends = (k until turns.lastIndex).filter { sharp[it] > 55f }
        if (bends.size < 2 || bends.none { sharp[it] > 120f } || abs(round[k]) > 415f) continue
        if (seam != null && (s > seam || along[seam] - along[s] > along[seam] * .15f)) continue
        val tail = drawn.subList(s, drawn.size)
        val reach = tail.maxOf { (it - drawn[s]).getDistance() }
        if (reach <= 0f || total - along[s] > reach * 7f) continue
        // A side of the head follows its sharpest turn, not the last curl of a spiral.
        if (bends.none { sharp[it] > 120f && total - along[turns[it]] > reach * .5f }) continue
        val before = (k - 1 downTo 1).firstOrNull { sharp[it] > 75f && along[s] - along[turns[it]] > max(apart * .9f, reach * .4f) }?.let { along[turns[it]] } ?: 0f
        val leg = along[s] - before
        // A head is small beside the stretch of line it ends.
        if (reach > leg * .75f || reach < max(minSize * .35f, leg * .025f)) continue
        // The way the line arrives, measured a little before its end, where the hand already turns.
        val back = min(reach, leg * .5f)
        val way = at(along[s] - back * .15f) - at(along[s] - back * 1.15f)
        if (way.getDistance() <= 0f) continue
        val u = way / way.getDistance()
        fun forward(p: Offset) = p.x * u.x + p.y * u.y
        fun side(p: Offset) = p.y * u.x - p.x * u.y
        val least = max(minSize * .1f, max(leg * .012f, reach * .15f))
        val right = tail.maxBy { side(it - drawn[s]) }; val left = tail.minBy { side(it - drawn[s]) }
        val r = side(right - drawn[s]); val l = -side(left - drawn[s])
        if (r >= least && l >= least && min(r, l) >= max(r, l) * .3f && tail.all { abs(forward(it - drawn[s])) <= max(r, l) * .3f })
            return Tip(s, drawn[s], ConnectorEnd.Bar)
        val point = tail.maxBy { forward(it - drawn[s]) }
        val far = tail.maxOf { (it - point).getDistance() }
        if (far > leg * .75f || abs(side(drawn[s] - point)) > far * .45f) continue
        val a = side(right - point); val b = -side(left - point)
        if (a < least || b < least || min(a, b) < max(a, b) * (if (seam == null) .25f else .12f) || max(a, b) < far * .2f) continue
        // Both sides fall back from the point.
        if (forward(point - right) < a * .25f || forward(point - left) < b * .25f) continue
        return Tip(s, point, ConnectorEnd.Arrow)
    }
    return null
}

/** The ends of [line] when it is nearly straight, level or upright when nearly so. */
private fun straight(line: List<Offset>, minSize: Float): Pair<Offset, Offset>? {
    val all = if (line.size > 2) line else listOf(line[0], (line[0] + line[1]) / 2f, line[1])
    val neat = recognizeShape(FloatArray(all.size * 2) { if (it % 2 == 0) all[it / 2].x else all[it / 2].y }, minSize)?.takeIf { it.size == 4 } ?: return null
    return Offset(neat[0], neat[1]) to Offset(neat[2], neat[3])
}

/** The corners of a line of straight stretches, and whether they are all level or upright; null when it bends smoothly. */
private fun corners(line: List<Offset>, length: Float): Pair<List<Offset>, Boolean>? {
    val size = line.maxOf { p -> (p - line[0]).getDistance() }
    val points = simplified(line, size * .035f).map(line::get).toMutableList()
    // A corner turned in two small steps is one.
    var i = 1
    while (i < points.lastIndex - 1) {
        if ((points[i + 1] - points[i]).getDistance() < length * .08f) { points[i] = (points[i] + points[i + 1]) / 2f; points.removeAt(i + 1) } else i++
    }
    if (points.size < 3 || points.size > MOST_POINTS + 2) return null
    if ((1 until points.lastIndex).any { angle(points[it] - points[it - 1], points[it + 1] - points[it]) < 55f }) return null
    val runs = points.zipWithNext { p, q -> q - p }
    val upright = runs.map { abs(it.y) > abs(it.x) }
    val square = runs.all { min(abs(it.x), abs(it.y)) <= max(abs(it.x), abs(it.y)) * .33f } && upright.zipWithNext().all { (p, q) -> p != q }
    if (!square) return points.subList(1, points.lastIndex).toList() to false
    val places = runs.indices.map { r ->
        val p = if (r == 0) points[0] else if (r == runs.lastIndex) points.last() else (points[r] + points[r + 1]) / 2f
        if (upright[r]) p.x else p.y
    }
    return List(runs.size - 1) { r -> if (upright[r]) Offset(places[r], places[r + 1]) else Offset(places[r + 1], places[r]) } to true
}

/** The fewest points that give the smooth line of [ShapeConnections.smooth] the shape of [line]; null when it is too wild. */
private fun curve(line: List<Offset>, length: Float, minSize: Float): List<Offset>? {
    val size = max(line.maxOf { it.x } - line.minOf { it.x }, line.maxOf { it.y } - line.minOf { it.y })
    // The hand's small shakes are not part of the curve.
    val even = List(65) { ShapeConnections.at(line, length * it / 64f) }
    val calm = List(even.size) { i ->
        val w = min(2, min(i, even.lastIndex - i))
        var sum = Offset.Zero; for (j in i - w..i + w) sum += even[j]
        sum / (w * 2 + 1f)
    }
    val steps = ShapeConnections.length(calm)
    // Close to the hand first; a small shaky line that has no close fit gets a looser one, never none.
    for (loose in 1..3) for (count in 1..MOST_POINTS) {
        val via = List(count) { ShapeConnections.at(calm, steps * (it + 1) / (count + 1f)) }
        val neat = ShapeConnections.smooth(listOf(calm.first()) + via + calm.last())
        if (calm.all { ShapeConnections.nearest(neat, it).second <= max(size * .02f, minSize * .08f) * loose }) return via
    }
    return null
}

private const val MOST_POINTS = 16

private fun angle(a: Offset, b: Offset): Float {
    val size = a.getDistance() * b.getDistance()
    return if (size <= 0f) 0f else acos(((a.x * b.x + a.y * b.y) / size).coerceIn(-1f, 1f)) * 57.29578f
}

/** The places in [line] of the points that give its shape within [tolerance] (Ramer, Douglas and Peucker). */
private fun simplified(line: List<Offset>, tolerance: Float, always: Int? = null): List<Int> {
    val kept = BooleanArray(line.size); kept[0] = true; kept[line.lastIndex] = true
    val open = ArrayDeque(listOf(0 to line.lastIndex))
    if (always != null) { kept[always] = true; open.clear(); open += 0 to always; open += always to line.lastIndex }
    while (open.isNotEmpty()) {
        val (first, last) = open.removeLast()
        var far = 0f; var at = -1
        for (i in first + 1 until last) {
            val v = line[last] - line[first]; val square = v.getDistanceSquared()
            // From the stretch between them, not the endless line: a stroke that goes past its end and back has a corner there.
            val t = if (square <= 0f) 0f else (((line[i] - line[first]).let { it.x * v.x + it.y * v.y }) / square).coerceIn(0f, 1f)
            val d = (line[i] - (line[first] + v * t)).getDistance()
            if (d > far) { far = d; at = i }
        }
        if (at >= 0 && far > tolerance) { kept[at] = true; open += first to at; open += at to last }
    }
    return line.indices.filter { kept[it] }
}
