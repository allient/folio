package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.sin

/** The way a connector goes from one end to the other. */
enum class ConnectorPath {
    Straight, Elbow, Curved,
    /** Through the points it was drawn or dragged by, smooth or, with sharp corners, straight from one to the next. Versions up to 1.0.66 show it as plain ink. */
    Free
}

/** What is drawn on a connector's tip. The names are stored in [InkStroke.variant]. */
enum class ConnectorEnd(val solid: Boolean = false) {
    None, Arrow, Triangle(true), TriangleOpen, Circle(true), CircleOpen, Diamond(true), DiamondOpen, Bar
}

data class ConnectorStyle(
    val path: ConnectorPath = ConnectorPath.Elbow,
    val start: ConnectorEnd = ConnectorEnd.None,
    val end: ConnectorEnd = ConnectorEnd.Triangle,
    val rounded: Boolean = true,
) {
    fun encode() = listOf(path.name, start.name, end.name, if (rounded) "Round" else "Sharp").joinToString(":").lowercase()

    companion object {
        /** The style [text] names, or null when it is not one ([encode]). */
        fun decode(text: String): ConnectorStyle? {
            val parts = text.split(':')
            if (parts.size < 4) return null
            return ConnectorStyle(
                ConnectorPath.entries.firstOrNull { it.name.equals(parts[0], true) } ?: return null,
                ConnectorEnd.entries.firstOrNull { it.name.equals(parts[1], true) } ?: return null,
                ConnectorEnd.entries.firstOrNull { it.name.equals(parts[2], true) } ?: return null,
                parts[3] != "sharp")
        }
    }
}

/** A side of a shape, with the direction that leaves it. */
enum class ShapeSide(val dx: Int, val dy: Int) {
    Up(0, -1), Right(1, 0), Down(0, 1), Left(-1, 0);

    val opposite get() = entries[(ordinal + 2) % 4]
}

/**
 * Connectors between shapes. A connector is one coded `shape-v1` stroke ([SolidPen]), so every version draws it: its
 * first two points are its two ends, never drawn, then come the line and the heads. [InkStroke.variant] keeps how it is
 * drawn and its number of points, so a piece left by the eraser is not taken for one. Which shapes it joins is not
 * stored: it is found from the drawing. A line with corners whose runs were moved by hand keeps its corners as points
 * after the ends, not drawn either, so they go along with whatever moves or turns the stroke; their number is in the variant.
 *
 * Geometry is in pixels of a page [width] by [height]; strokes keep page fractions.
 */
object ShapeConnections {
    private const val PREFIX = "connector:"

    /** Room a line keeps from a shape before it turns, in page units (600 across). */
    private const val STUB = 30f
    private const val CORNER = 12f
    private const val SMOOTH_STEPS = 14
    /** The least a line moved by hand keeps from a shape. */
    private const val LEAST = 14f

    /** The lines of the Shapes tool that can join shapes, and the connector each becomes. */
    val lines: Map<ShapeKind, ConnectorStyle> = mapOf(
        ShapeKind.Line to ConnectorStyle(ConnectorPath.Straight, end = ConnectorEnd.None),
        ShapeKind.Arrow to ConnectorStyle(ConnectorPath.Straight, end = ConnectorEnd.Arrow),
        ShapeKind.DoubleArrow to ConnectorStyle(ConnectorPath.Straight, ConnectorEnd.Arrow, ConnectorEnd.Arrow),
        ShapeKind.ElbowLine to ConnectorStyle(ConnectorPath.Elbow, end = ConnectorEnd.None),
        ShapeKind.ElbowArrow to ConnectorStyle(ConnectorPath.Elbow, end = ConnectorEnd.Arrow),
        ShapeKind.ElbowDouble to ConnectorStyle(ConnectorPath.Elbow, ConnectorEnd.Arrow, ConnectorEnd.Arrow),
        ShapeKind.SCurve to ConnectorStyle(ConnectorPath.Curved, end = ConnectorEnd.None),
        ShapeKind.SCurveArrow to ConnectorStyle(ConnectorPath.Curved, end = ConnectorEnd.Arrow),
        ShapeKind.SCurveDouble to ConnectorStyle(ConnectorPath.Curved, ConnectorEnd.Arrow, ConnectorEnd.Arrow),
    )

    fun style(stroke: InkStroke): ConnectorStyle? {
        if (!stroke.variant.startsWith(PREFIX) || stroke.engine != "shape-v1" || stroke.points.size < 4) return null
        if (stroke.variant.substringAfterLast(':').toIntOrNull() != stroke.points.size) return null
        return ConnectorStyle.decode(stroke.variant.removePrefix(PREFIX))
    }

    fun isConnector(stroke: InkStroke) = style(stroke) != null

    private fun bendCount(stroke: InkStroke): Int = stroke.variant.removePrefix(PREFIX).split(':')
        .let { if (it.size > 5) it[4].toIntOrNull() ?: 0 else 0 }.coerceIn(0, (stroke.points.size - 2).coerceAtLeast(0))

    /** The corners a person gave the line by moving its runs; empty when it finds its own way. */
    fun bends(stroke: InkStroke, width: Float, height: Float): List<Offset> =
        List(bendCount(stroke)) { stroke.points[2 + it].let { p -> Offset(p.x * width, p.y * height) } }

    /**
     * The points between the ends of [connector] for ends at [from] and [to]. Those of a free line go along with the end
     * that moves, the nearer the more, so it keeps its shape; the runs of a line with right angles stay where they are.
     */
    fun bends(connector: InkStroke, from: Offset, to: Offset, width: Float, height: Float): List<Offset> {
        val own = bends(connector, width, height)
        if (own.isEmpty() || style(connector)?.path != ConnectorPath.Free) return own
        val first = from - start(connector, width, height); val last = to - end(connector, width, height)
        return own.mapIndexed { i, p -> val t = (i + 1f) / (own.size + 1f); p + first * (1 - t) + last * t }
    }

    /** One end of a connector: where it is and, when it holds a shape, the side it leaves from and the shape's box. */
    data class End(val at: Offset, val side: ShapeSide? = null, val box: Rect? = null)

    /** [base] redrawn as a connector from [from] to [to], leaving out the parts inside [gaps] (the words written on it). */
    fun draw(base: InkStroke, style: ConnectorStyle, from: End, to: End, width: Float, height: Float, unbounded: Boolean,
             gaps: List<Rect> = emptyList(), bends: List<Offset> = emptyList()): InkStroke {
        val unit = width / 600f
        fun kept(p: Offset) = if (unbounded) p else Offset(p.x.coerceIn(0f, width), p.y.coerceIn(0f, height))
        val given = bends.map(::kept)
        val own = if (style.path == ConnectorPath.Elbow) through(from, to, given, unit)?.map(::kept) else null
        val line = route(style, from, to, unit, given).map(::kept)
        val length = length(line)
        val head = min((8f + base.width * 2.2f) * unit, length * .45f)
        val out = ArrayList<InkPoint>()
        fun add(p: Offset, code: Float) { val k = kept(p); out += InkPoint(k.x / width, k.y / height, code) }
        fun run(points: List<Offset>) = points.forEachIndexed { i, p -> add(p, if (i == 0) SolidPen.LIFT else SolidPen.EDGE) }
        add(line.first(), SolidPen.LIFT); add(line.last(), SolidPen.LIFT)
        val corners = if (style.path == ConnectorPath.Free) given else own?.let { it.subList(1, it.lastIndex) }.orEmpty()
        corners.forEach { add(it, SolidPen.LIFT) }
        val startHead = head(style.start, line, head, from.side == null)
        val endHead = head(style.end, line.asReversed(), head, to.side == null)
        val shown = cut(cut(line, startHead.covers).asReversed(), endHead.covers).asReversed()
        val pieces = visible(shown, gaps)
        // A line without tips that its words cover whole is drawn under them: with nothing drawn it would be lost.
        (if (pieces.isEmpty() && startHead.outline.isEmpty() && endHead.outline.isEmpty()) listOf(shown) else pieces).forEach(::run)
        run(startHead.outline); run(endHead.outline)
        // One filled outline for both tips: a tip joined to the other by a line of no width fills only itself.
        val solid = listOfNotNull(startHead.outline.takeIf { style.start.solid }, endHead.outline.takeIf { style.end.solid }).filter { it.size > 2 }
        val fill = if (solid.size == 2) solid[0] + solid[1] + solid[0].first() else solid.flatten()
        fill.forEach { add(it, SolidPen.SILHOUETTE) }
        return base.copy(points = out, engine = "shape-v1", brush = "Fineliner", filled = fill.isNotEmpty(), fillColor = null,
            variant = PREFIX + style.encode() + (if (corners.isEmpty()) ":" else ":${corners.size}:") + out.size)
    }

    private class Head(val outline: List<Offset>, val covers: Float)

    /** The tip drawn at the first point of [line], [size] pixels long, and how much of the line it covers. A bar at a [loose] end closes the line; at a shape it stands before the border, to be seen. */
    private fun head(kind: ConnectorEnd, line: List<Offset>, size: Float, loose: Boolean): Head {
        if (kind == ConnectorEnd.None || size < .01f) return Head(emptyList(), 0f)
        val tip = line.first()
        val back = at(line, size) - tip
        val reach = back.getDistance().coerceAtLeast(.001f)
        val u = back / reach
        fun p(along: Float, side: Float) = Offset(tip.x + (u.x * along - u.y * side) * size, tip.y + (u.y * along + u.x * side) * size)
        return when (kind) {
            ConnectorEnd.None -> Head(emptyList(), 0f)
            ConnectorEnd.Arrow -> Head(listOf(p(1f, .5f), tip, p(1f, -.5f)), 0f)
            ConnectorEnd.Triangle, ConnectorEnd.TriangleOpen -> Head(listOf(tip, p(1f, .45f), p(1f, -.45f), tip), size)
            ConnectorEnd.Diamond, ConnectorEnd.DiamondOpen -> Head(listOf(tip, p(.6f, .36f), p(1.2f, 0f), p(.6f, -.36f), tip), size * 1.2f)
            ConnectorEnd.Circle, ConnectorEnd.CircleOpen -> Head((0..20).map { i ->
                val a = (i * 2 * PI / 20).toFloat(); p(.38f - .38f * cos(a), .38f * sin(a))
            }, size * .76f)
            ConnectorEnd.Bar -> (if (loose) 0f else .35f).let { Head(listOf(p(it, .5f), p(it, -.5f)), 0f) }
        }
    }

    // ---- Routes ----

    fun route(style: ConnectorStyle, from: End, to: End, unit: Float, bends: List<Offset> = emptyList()): List<Offset> {
        val a = from.at; val b = to.at
        return when (style.path) {
            ConnectorPath.Straight -> listOf(a, b)
            ConnectorPath.Free -> (listOf(a) + bends + b).let { if (style.rounded) smooth(it) else it }
            ConnectorPath.Elbow -> corners(from, to, bends, unit).let { if (style.rounded) rounded(it, CORNER * unit) else it }
            ConnectorPath.Curved -> {
                val (sa, sb) = sides(from, to)
                val pull = max((b - a).getDistance() * .4f, STUB * unit)
                val c = Offset(a.x + sa.dx * pull, a.y + sa.dy * pull); val d = Offset(b.x + sb.dx * pull, b.y + sb.dy * pull)
                (0..32).map { i ->
                    val t = i / 32f; val s = 1 - t
                    a * (s * s * s) + c * (3 * s * s * t) + d * (3 * s * t * t) + b * (t * t * t)
                }
            }
        }
    }

    /** The direction each end leaves in: the shape's side, else towards the other end. */
    internal fun sides(from: End, to: End): Pair<ShapeSide, ShapeSide> {
        fun towards(a: Offset, b: Offset): ShapeSide {
            val dx = b.x - a.x; val dy = b.y - a.y
            return if (abs(dx) >= abs(dy)) { if (dx >= 0) ShapeSide.Right else ShapeSide.Left } else if (dy >= 0) ShapeSide.Down else ShapeSide.Up
        }
        return (from.side ?: towards(from.at, to.at)) to (to.side ?: towards(to.at, from.at))
    }

    /** A smooth line through [points] (centripetal Catmull-Rom, which makes no loops of its own). */
    fun smooth(points: List<Offset>): List<Offset> {
        if (points.size < 3) return points
        // Past each end it goes on bending as it did, or the first and last stretch would be straight.
        fun beyond(a: Offset, b: Offset, c: Offset) = a * 2f - b + (a - b * 2f + c) * .5f
        val all = listOf(beyond(points[0], points[1], points[2])) + points + beyond(points[points.lastIndex], points[points.lastIndex - 1], points[points.lastIndex - 2])
        val out = ArrayList<Offset>(); out += points[0]
        for (i in 1 until all.size - 2) {
            fun gap(p: Offset, q: Offset) = sqrt((q - p).getDistance()).coerceAtLeast(.01f)
            val a = gap(all[i - 1], all[i]); val b = gap(all[i], all[i + 1]); val c = gap(all[i + 1], all[i + 2])
            // The same curve as a cubic with its two handles.
            val p = all[i]; val q = all[i + 1]
            val leave = ((p - all[i - 1]) / a - (q - all[i - 1]) / (a + b) + (q - p) / b) * b
            val arrive = ((q - p) / b - (all[i + 2] - p) / (b + c) + (all[i + 2] - q) / c) * b
            for (step in 1..SMOOTH_STEPS) {
                val t = step / SMOOTH_STEPS.toFloat(); val t2 = t * t; val t3 = t2 * t
                out += p * (2 * t3 - 3 * t2 + 1) + leave * (t3 - 2 * t2 + t) + q * (3 * t2 - 2 * t3) + arrive * (t3 - t2)
            }
        }
        return out
    }

    /** The ends and corners of a line with right angles: by [bends] when they still make sense, else its own way. */
    fun corners(from: End, to: End, bends: List<Offset>, unit: Float): List<Offset> = through(from, to, bends, unit) ?: elbow(from, to, STUB * unit)

    /** A run between two corners: a vertical one at x = [at], or a horizontal one at y = [at]. */
    private class Run(val vertical: Boolean, val at: Float)

    private fun runs(corners: List<Offset>): List<Run> = corners.zipWithNext { p, q ->
        val vertical = abs(q.y - p.y) > abs(q.x - p.x)
        Run(vertical, if (vertical) (p.x + q.x) / 2f else (p.y + q.y) / 2f)
    }

    private fun through(from: End, to: End, bends: List<Offset>, unit: Float) = if (bends.size < 2) null else along(from, to, runs(bends), unit)

    /**
     * The line from [from] to [to] by the inner runs [given], which keep their place while the ends move. Each end leaves
     * by its shape's side: a run too close to the shape gives way, and one is added where the line would leave by another
     * side. Null when that cannot be done without turning back on itself.
     */
    private fun along(from: End, to: End, given: List<Run>, unit: Float): List<Offset>? {
        if (given.isEmpty()) return null
        val between = if (from.box == null || to.box == null) Float.MAX_VALUE else max(
            max(to.box.left - from.box.right, from.box.left - to.box.right), max(to.box.top - from.box.bottom, from.box.top - to.box.bottom))
        val least = if (between > 0f) min(LEAST * unit, between / 2f) else LEAST * unit
        val room = if (between > 0f) min(STUB * unit, between / 2f) else STUB * unit
        fun edge(end: End, side: ShapeSide, away: Float): Float {
            val b = end.box ?: Rect(end.at, end.at)
            return when (side) { ShapeSide.Up -> b.top - away; ShapeSide.Down -> b.bottom + away; ShapeSide.Left -> b.left - away; ShapeSide.Right -> b.right + away }
        }
        val inner = ArrayList(given)
        fun leave(end: End, first: Boolean) {
            val side = end.side ?: return
            val sideways = side.dx != 0
            val run = if (first) inner.first() else inner.last()
            if (run.vertical != sideways) { inner.add(if (first) 0 else inner.size, Run(sideways, edge(end, side, room))); return }
            val limit = edge(end, side, least)
            val at = if (side.dx + side.dy > 0) max(run.at, limit) else min(run.at, limit)
            inner[if (first) 0 else inner.lastIndex] = Run(run.vertical, at)
        }
        leave(from, true); leave(to, false)
        val points = ArrayList<Offset>(); points += from.at
        val runs = listOf(Run(!inner.first().vertical, if (inner.first().vertical) from.at.y else from.at.x)) + inner +
            Run(!inner.last().vertical, if (inner.last().vertical) to.at.y else to.at.x)
        for (i in 1 until runs.size) {
            val p = runs[i - 1]; val q = runs[i]
            points += if (p.vertical) Offset(p.at, q.at) else Offset(q.at, p.at)
        }
        points += to.at
        // The one run between two shapes may be asked for by both sides at once.
        for ((end, next) in listOf(from to points[1], to to points[points.lastIndex - 1])) {
            val side = end.side ?: continue
            if ((next.x - end.at.x) * side.dx + (next.y - end.at.y) * side.dy < 0f) return null
        }
        var back = false
        return simplified(points) { back = true }.takeUnless { back }
    }

    /**
     * The corners of a line after its run [index] (from the corner [index] to the next) is taken to [to]. The first and
     * last runs hold on to their shapes, so moving them adds a corner. Lines up with the runs beside it within [snap].
     * Empty when the line is back on its own way.
     */
    fun bent(from: End, to: End, corners: List<Offset>, index: Int, at: Offset, snap: Float, unit: Float): List<Offset> {
        val runs = runs(corners); val run = runs.getOrNull(index) ?: return emptyList()
        val wanted = if (run.vertical) at.x else at.y
        fun moved(value: Float): List<Offset>? {
            val inner = runs.mapIndexed { i, r -> if (i == index) Run(r.vertical, value) else r }
            return along(from, to, inner.subList(if (index == 0) 0 else 1, if (index == runs.lastIndex) inner.size else inner.lastIndex), unit)
        }
        val line = listOf(from.at, to.at).map { if (run.vertical) it.x else it.y } + runs.filterIndexed { i, r -> abs(i - index) == 2 && r.vertical == run.vertical }.map { it.at }
        val near = line.minBy { abs(it - wanted) }
        val points = (if (abs(near - wanted) <= snap) moved(near) else null) ?: moved(wanted) ?: return emptyList()
        return if (points.size < 4) emptyList() else points.subList(1, points.lastIndex)
    }

    /** The simplest line with right angles that leaves both shapes by their sides and goes around them. */
    internal fun elbow(from: End, to: End, room: Float): List<Offset> {
        val (sa, sb) = sides(from, to)
        val a = from.at; val b = to.at
        // Shapes close together share the room between them, or a line straight across would turn back on itself.
        val p1 = from.box ?: Rect(a, a); val p2 = to.box ?: Rect(b, b)
        val between = max(max(p2.left - p1.right, p1.left - p2.right), max(p2.top - p1.bottom, p1.top - p2.bottom))
        val stub = if (between > 0f) min(room, between / 2f) else room
        // From the edge of the shape's box, which a slanted outline does not reach.
        fun out(end: End, side: ShapeSide): Offset {
            val p = end.at; val box = end.box
            val start = if (box == null) p else when (side) {
                ShapeSide.Up -> Offset(p.x, min(p.y, box.top)); ShapeSide.Down -> Offset(p.x, max(p.y, box.bottom))
                ShapeSide.Left -> Offset(min(p.x, box.left), p.y); ShapeSide.Right -> Offset(max(p.x, box.right), p.y)
            }
            return Offset(start.x + side.dx * stub, start.y + side.dy * stub)
        }
        val a1 = out(from, sa); val b1 = out(to, sb)
        val boxes = listOfNotNull(from.box, to.box)
        val xs = FloatArray(3 + boxes.size * 2); val ys = FloatArray(xs.size)
        xs[0] = (a1.x + b1.x) / 2f; xs[1] = a1.x; xs[2] = b1.x; ys[0] = (a1.y + b1.y) / 2f; ys[1] = a1.y; ys[2] = b1.y
        boxes.forEachIndexed { i, box ->
            xs[3 + i * 2] = box.left - stub; xs[4 + i * 2] = box.right + stub; ys[3 + i * 2] = box.top - stub; ys[4 + i * 2] = box.bottom + stub
        }
        // Over a hundred ways are compared for each arrow on every move of a drag: in plain numbers, with no objects made.
        val ways = Ways(boxes, stub, a, a1, b1, b)
        for (x in xs) ways.compare(x, a1.y, x, b1.y)
        for (y in ys) ways.compare(a1.x, y, b1.x, y)
        for (x in xs) for (y in ys) { ways.compare(x, a1.y, x, y, b1.x, y); ways.compare(a1.x, y, x, y, x, b1.y) }
        return simplified(ways.best())
    }

    /** Finds the cheapest way from [a] by [a1] and [b1] to [b]: short, with few corners, not through [boxes] nor back over itself. */
    private class Ways(private val boxes: List<Rect>, private val stub: Float, private val a: Offset, private val a1: Offset, private val b1: Offset, private val b: Offset) {
        private val x = FloatArray(7); private val y = FloatArray(7); private var size = 0
        private val keptX = FloatArray(7); private val keptY = FloatArray(7)
        private val bestX = FloatArray(7); private val bestY = FloatArray(7); private var bestSize = 0
        private var least = Float.MAX_VALUE

        private fun put(px: Float, py: Float) { x[size] = px; y[size] = py; size++ }
        fun best(): List<Offset> = List(bestSize) { Offset(bestX[it], bestY[it]) }

        fun compare(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float = Float.NaN, y3: Float = Float.NaN) {
            size = 0; put(a.x, a.y); put(a1.x, a1.y); put(x1, y1); put(x2, y2); if (!x3.isNaN()) put(x3, y3)
            put(b1.x, b1.y); put(b.x, b.y)
            val total = cost()
            if (total < least) { least = total; bestSize = size; x.copyInto(bestX); y.copyInto(bestY) }
        }

        private fun distance(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)

        private fun cost(): Float {
            var total = 0f
            for (i in 0 until size - 1) {
                total += distance(x[i + 1] - x[i], y[i + 1] - y[i])
                if (i in 1 until size - 2) for (k in boxes.indices) if (crosses(x[i], y[i], x[i + 1], y[i + 1], boxes[k])) total += 100_000f
                if (total >= least) return total
            }
            // The corners left, as in [simplified].
            var kept = 0
            for (i in 0 until size) {
                val px = x[i]; val py = y[i]
                if (kept > 0 && distance(px - keptX[kept - 1], py - keptY[kept - 1]) < .5f) continue
                if (kept >= 2) {
                    val ux = keptX[kept - 1] - keptX[kept - 2]; val uy = keptY[kept - 1] - keptY[kept - 2]
                    val vx = px - keptX[kept - 1]; val vy = py - keptY[kept - 1]
                    if (abs(ux * vy - uy * vx) < .5f * max(distance(ux, uy), distance(vx, vy))) {
                        if (ux * vx + uy * vy < 0f) total += 100_000f
                        kept--
                    }
                }
                keptX[kept] = px; keptY[kept] = py; kept++
            }
            return total + (max(kept, 2) - 2) * stub * 1.5f
        }
    }

    private fun crosses(px: Float, py: Float, qx: Float, qy: Float, box: Rect): Boolean =
        max(px, qx) > box.left + 1f && min(px, qx) < box.right - 1f && max(py, qy) > box.top + 1f && min(py, qy) < box.bottom - 1f

    /** [points] without repeats and without points in the middle of a straight run. */
    internal fun simplified(points: List<Offset>, turnsBack: () -> Unit = {}): List<Offset> {
        val out = ArrayList<Offset>()
        for (p in points) {
            if (out.isNotEmpty() && (p - out.last()).getDistance() < .5f) continue
            if (out.size >= 2) {
                val u = out.last() - out[out.size - 2]; val v = p - out.last()
                if (abs(u.x * v.y - u.y * v.x) < .5f * max(u.getDistance(), v.getDistance())) {
                    if (u.x * v.x + u.y * v.y < 0f) turnsBack()
                    out.removeAt(out.lastIndex)
                }
            }
            out += p
        }
        // The two ends are kept exactly, whatever was dropped near them.
        if (out.size < 2) return listOf(points.first(), points.last())
        out[0] = points.first(); out[out.lastIndex] = points.last()
        return out
    }

    private fun rounded(points: List<Offset>, radius: Float): List<Offset> = buildList {
        add(points.first())
        for (i in 1 until points.lastIndex) {
            val corner = points[i]
            val before = points[i - 1] - corner; val after = points[i + 1] - corner
            val r = min(radius, min(before.getDistance(), after.getDistance()) / 2f)
            val p = corner + before / before.getDistance().coerceAtLeast(.001f) * r
            val q = corner + after / after.getDistance().coerceAtLeast(.001f) * r
            for (step in 0..6) { val t = step / 6f; val s = 1 - t; add(p * (s * s) + corner * (2 * s * t) + q * (t * t)) }
        }
        add(points.last())
    }

    // ---- Measuring a line ----

    fun length(line: List<Offset>): Float { var sum = 0f; for (i in 1 until line.size) sum += (line[i] - line[i - 1]).getDistance(); return sum }

    /** The point [distance] pixels along [line]. */
    fun at(line: List<Offset>, distance: Float): Offset {
        var left = distance.coerceAtLeast(0f)
        for (i in 1 until line.size) {
            val step = line[i] - line[i - 1]; val size = step.getDistance()
            if (left <= size && size > 0f) return line[i - 1] + step * (left / size)
            left -= size
        }
        return line.last()
    }

    /** How far along [line] its point nearest to [p] is, and how far [p] is from it. */
    fun nearest(line: List<Offset>, p: Offset): Pair<Float, Float> {
        var walked = 0f; var bestAlong = 0f; var best = Float.MAX_VALUE
        for (i in 1 until line.size) {
            val a = line[i - 1]; val v = line[i] - a; val size = v.getDistance()
            val t = if (size == 0f) 0f else (((p.x - a.x) * v.x + (p.y - a.y) * v.y) / (size * size)).coerceIn(0f, 1f)
            val d = hypot(p.x - a.x - v.x * t, p.y - a.y - v.y * t)
            if (d < best) { best = d; bestAlong = walked + size * t }
            walked += size
        }
        return bestAlong to best
    }

    /** [line] without its first [distance] pixels. */
    private fun cut(line: List<Offset>, distance: Float): List<Offset> {
        if (distance <= 0f || line.size < 2) return line
        var left = distance
        for (i in 1 until line.size) {
            val step = line[i] - line[i - 1]; val size = step.getDistance()
            if (left < size) return listOf(line[i - 1] + step * (left / size)) + line.subList(i, line.size)
            left -= size
        }
        return listOf(line.last())
    }

    /** The pieces of [line] outside every box of [gaps]. */
    private fun visible(line: List<Offset>, gaps: List<Rect>): List<List<Offset>> {
        if (gaps.isEmpty()) return listOf(line)
        val pieces = ArrayList<List<Offset>>(); var piece = ArrayList<Offset>()
        fun close() { if (piece.size > 1) pieces += piece; piece = ArrayList() }
        for (i in 1 until line.size) {
            val a = line[i - 1]; val v = line[i] - a
            val hidden = gaps.mapNotNull { inside(a, v, it) }.sortedBy { it.first }
            var cursor = 0f
            for ((from, to) in hidden) {
                if (from > cursor) { if (piece.isEmpty()) piece += a + v * cursor; piece += a + v * from }
                if (to > cursor) { close(); cursor = to }
            }
            if (cursor < 1f) { if (piece.isEmpty()) piece += a + v * cursor; piece += line[i] }
        }
        close()
        return pieces
    }

    /** The part (0..1) of the segment from [a] along [v] inside [box]. */
    private fun inside(a: Offset, v: Offset, box: Rect): Pair<Float, Float>? {
        var from = 0f; var to = 1f
        fun slab(origin: Float, delta: Float, low: Float, high: Float): Boolean {
            if (abs(delta) < 1e-6f) return origin in low..high
            val t1 = (low - origin) / delta; val t2 = (high - origin) / delta
            from = max(from, min(t1, t2)); to = min(to, max(t1, t2))
            return from < to
        }
        return if (slab(a.x, v.x, box.left, box.right) && slab(a.y, v.y, box.top, box.bottom)) from to to else null
    }

    // ---- Reading strokes ----

    fun start(connector: InkStroke, width: Float, height: Float) = connector.points[0].let { Offset(it.x * width, it.y * height) }
    fun end(connector: InkStroke, width: Float, height: Float) = connector.points[1].let { Offset(it.x * width, it.y * height) }

    /** What of [connector] is ink: its lines and heads as plain strokes, without the moves between them (eraser, lasso, taps). */
    fun parts(connector: InkStroke): List<InkStroke> {
        val runs = ArrayList<ArrayList<InkPoint>>()
        val fill = ArrayList<InkPoint>()
        for (i in 2 + bendCount(connector) until connector.points.size) {
            val p = connector.points[i]
            when {
                p.pressure == SolidPen.SILHOUETTE -> fill += p.copy(pressure = SolidPen.EDGE)
                p.pressure == SolidPen.LIFT -> runs += arrayListOf(p.copy(pressure = SolidPen.EDGE))
                else -> runs.lastOrNull()?.add(p)
            }
        }
        val plain = connector.copy(variant = "", filled = false)
        return runs.filter { it.size > 1 }.map { plain.copy(points = it, id = newId()) } +
            listOfNotNull(fill.takeIf { it.size > 2 }?.let { plain.copy(points = it, id = newId(), filled = true, lineStyle = "solid") })
    }

    fun box(stroke: InkStroke, width: Float, height: Float) =
        stroke.bounds.let { Rect(it.left * width, it.top * height, it.right * width, it.bottom * height) }

    /** Whether [stroke] is a shape a connector can hold: a closed outline, a solid, or one that reaches the middle of its four sides. */
    fun isShape(stroke: InkStroke, width: Float, height: Float): Boolean {
        if (stroke.engine != "shape-v1" || stroke.points.size < 4 || stroke.variant.startsWith(PREFIX)) return false
        val box = box(stroke, width, height); val unit = width / 600f
        if (box.width < 6f * unit || box.height < 6f * unit) return false
        if (stroke.filled || SolidPen.isCoded(stroke)) return true
        val a = stroke.points.first(); val b = stroke.points.last()
        if (hypot((a.x - b.x) * width, (a.y - b.y) * height) < 3f * unit) return true
        return ShapeSide.entries.all { side -> node(stroke, side, width, height).let { p ->
            when (side) {
                ShapeSide.Up -> abs(p.y - box.top); ShapeSide.Down -> abs(p.y - box.bottom)
                ShapeSide.Left -> abs(p.x - box.left); ShapeSide.Right -> abs(p.x - box.right)
            } < unit
        } } && crossings(stroke, true, width, height).size > 1 && crossings(stroke, false, width, height).size > 1
    }

    /** Where the outline of [stroke] crosses the vertical (or horizontal) line through its middle. */
    private fun crossings(stroke: InkStroke, vertical: Boolean, width: Float, height: Float): List<Float> {
        val box = box(stroke, width, height); val at = if (vertical) box.center.x else box.center.y
        val found = ArrayList<Float>()
        for (i in 1 until stroke.points.size) {
            val p = stroke.points[i - 1]; val q = stroke.points[i]
            if (q.pressure == SolidPen.LIFT || p.pressure == SolidPen.SILHOUETTE && q.pressure != SolidPen.SILHOUETTE) continue
            val a = if (vertical) p.x * width else p.y * height; val b = if (vertical) q.x * width else q.y * height
            if ((a < at && b < at) || (a > at && b > at)) continue
            val c = if (vertical) p.y * height else p.x * width; val d = if (vertical) q.y * height else q.x * width
            if (abs(b - a) < 1e-4f) { found += c; found += d } else found += c + (d - c) * (at - a) / (b - a)
        }
        return found
    }

    /** The connection point of [shape] on [side]: where its outline crosses the middle of that side. */
    fun node(shape: InkStroke, side: ShapeSide, width: Float, height: Float): Offset {
        val box = box(shape, width, height); val c = box.center
        val vertical = side == ShapeSide.Up || side == ShapeSide.Down
        val hits = crossings(shape, vertical, width, height)
        return when (side) {
            ShapeSide.Up -> Offset(c.x, hits.minOrNull() ?: box.top)
            ShapeSide.Down -> Offset(c.x, hits.maxOrNull() ?: box.bottom)
            ShapeSide.Left -> Offset(hits.minOrNull() ?: box.left, c.y)
            ShapeSide.Right -> Offset(hits.maxOrNull() ?: box.right, c.y)
        }
    }

    /** The side of [box] a point on or near its outline belongs to. */
    fun sideOf(box: Rect, at: Offset): ShapeSide {
        val fx = (at.x - box.center.x) / (box.width / 2f).coerceAtLeast(1f); val fy = (at.y - box.center.y) / (box.height / 2f).coerceAtLeast(1f)
        return if (abs(fx) >= abs(fy)) { if (fx >= 0) ShapeSide.Right else ShapeSide.Left } else if (fy >= 0) ShapeSide.Down else ShapeSide.Up
    }

    fun endAt(shape: InkStroke, side: ShapeSide, width: Float, height: Float) =
        End(node(shape, side, width, height), side, box(shape, width, height))

    /** The side of [shape] whose connection point is nearest to [at]. */
    fun nearestSide(shape: InkStroke, at: Offset, width: Float, height: Float): ShapeSide =
        ShapeSide.entries.minBy { (node(shape, it, width, height) - at).getDistance() }

    /** The shape of [candidates] (page order) a connector let go at [at] holds: the smallest one under or within [reach] of the point. */
    fun shapeAt(candidates: List<InkStroke>, at: Offset, reach: Float, width: Float, height: Float): InkStroke? =
        candidates.filter { isShape(it, width, height) && box(it, width, height).inflate(reach).contains(at) }
            .minByOrNull { box(it, width, height).let { b -> b.width * b.height } }

    // ---- The next shape ----

    /**
     * Where a shape of the same size as [source] goes on its [side]: in line with it, or beside the first free place
     * when something is there. Pages keep it inside; null when no place is left.
     */
    fun nextBox(source: Rect, side: ShapeSide, others: List<Rect>, width: Float, height: Float, unbounded: Boolean): Rect? {
        val unit = width / 600f
        val along = if (side.dx != 0) source.width else source.height
        val across = if (side.dx != 0) source.height else source.width
        fun fits(r: Rect) = unbounded || (r.left >= 0f && r.top >= 0f && r.right <= width && r.bottom <= height)
        for (gap in listOf(70f, 45f)) for (row in listOf(0, 1, -1, 2, -2, 3, -3, 4, -4)) {
            val main = along + gap * unit; val shift = row * (across + 30f * unit)
            val r = source.translate(Offset(side.dx * main + abs(side.dy) * shift, side.dy * main + abs(side.dx) * shift))
            if (fits(r) && others.none { it.overlaps(r) }) return r
        }
        return null
    }
}
