package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import kotlin.math.min

/** The first, slow way of choosing an arrow's corners, kept to check that the fast one in [ShapeConnections] chooses the same. */
internal object LegacyElbow {
    private fun simplified(points: List<Offset>, turnsBack: () -> Unit = {}) = ShapeConnections.simplified(points, turnsBack)

    fun route(from: ShapeConnections.End, to: ShapeConnections.End, room: Float): List<Offset> {
        val (sa, sb) = ShapeConnections.sides(from, to)
        val a = from.at; val b = to.at
        // Shapes close together share the room between them, or a line straight across would turn back on itself.
        val p1 = from.box ?: Rect(a, a); val p2 = to.box ?: Rect(b, b)
        val between = max(max(p2.left - p1.right, p1.left - p2.right), max(p2.top - p1.bottom, p1.top - p2.bottom))
        val stub = if (between > 0f) min(room, between / 2f) else room
        // From the edge of the shape's box, which a slanted outline does not reach.
        fun out(end: ShapeConnections.End, side: ShapeSide): Offset {
            val p = end.at; val box = end.box
            val start = if (box == null) p else when (side) {
                ShapeSide.Up -> Offset(p.x, min(p.y, box.top)); ShapeSide.Down -> Offset(p.x, max(p.y, box.bottom))
                ShapeSide.Left -> Offset(min(p.x, box.left), p.y); ShapeSide.Right -> Offset(max(p.x, box.right), p.y)
            }
            return Offset(start.x + side.dx * stub, start.y + side.dy * stub)
        }
        val a1 = out(from, sa); val b1 = out(to, sb)
        val boxes = listOfNotNull(from.box, to.box)
        val xs = buildList { add((a1.x + b1.x) / 2f); add(a1.x); add(b1.x); boxes.forEach { add(it.left - stub); add(it.right + stub) } }
        val ys = buildList { add((a1.y + b1.y) / 2f); add(a1.y); add(b1.y); boxes.forEach { add(it.top - stub); add(it.bottom + stub) } }
        val middles = xs.map { x -> listOf(Offset(x, a1.y), Offset(x, b1.y)) } + ys.map { y -> listOf(Offset(a1.x, y), Offset(b1.x, y)) } +
            xs.flatMap { x -> ys.flatMap { y -> listOf(
                listOf(Offset(x, a1.y), Offset(x, y), Offset(b1.x, y)), listOf(Offset(a1.x, y), Offset(x, y), Offset(x, b1.y))) } }
        fun cost(middle: List<Offset>): Float {
            val full = listOf(a, a1) + middle + listOf(b1, b)
            var total = 0f
            for (i in 0 until full.lastIndex) {
                val p = full[i]; val q = full[i + 1]
                total += (q - p).getDistance()
                if (i in 1 until full.lastIndex - 1) boxes.forEach { if (crosses(p, q, it)) total += 100_000f }
            }
            val corners = simplified(full, turnsBack = { total += 100_000f })
            return total + (corners.size - 2) * stub * 1.5f
        }
        val best = middles.minBy(::cost)
        return simplified(listOf(a, a1) + best + listOf(b1, b))
    }

    private fun crosses(p: Offset, q: Offset, box: Rect): Boolean =
        max(p.x, q.x) > box.left + 1f && min(p.x, q.x) < box.right - 1f && max(p.y, q.y) > box.top + 1f && min(p.y, q.y) < box.bottom - 1f
}
