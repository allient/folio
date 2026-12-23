package com.allient.folio

import androidx.compose.ui.geometry.Offset

/**
 * Lines and arrows that stay attached: while lassoed shapes are dragged, a straight line or arrow from the Shapes tool
 * whose end touches one of them (within [tolerance] pixels of its outline box) moves that end along and is redrawn, head
 * included. Nothing is stored about the link: it is found from the drawing each time, so old notes behave the same.
 */
/** The page's spatial index, where the platform has one. */
interface ConnectorIndex {
    val ready: Boolean
    fun sync(strokes: List<InkStroke>)
    fun near(left: Float, top: Float, right: Float, bottom: Float): List<InkStroke>
    /** The same for [strokes], in page order, ready or not. */
    fun near(strokes: List<InkStroke>, left: Float, top: Float, right: Float, bottom: Float, padding: Float = 0f): List<InkStroke>
}

object StickyConnectors {
    enum class Kind { Line, Arrow, DoubleArrow }

    /** The connector kind of [stroke], read from the shape of its points, or null when it is not one. */
    fun kind(stroke: InkStroke): Kind? {
        if (stroke.engine != "shape-v1" || stroke.filled || SolidPen.isCoded(stroke)) return null
        val p = stroke.points
        fun same(a: Int, b: Int) = p[a].x == p[b].x && p[a].y == p[b].y
        return when {
            p.size == 2 -> Kind.Line
            p.size == 6 && same(1, 3) && same(1, 5) -> Kind.Arrow
            p.size == 10 && same(1, 3) && same(1, 5) && same(0, 6) && same(0, 8) -> Kind.DoubleArrow
            else -> null
        }
    }

    /**
     * The connectors attached to the selected shapes of [baseline] (sizes in pixels): neither changes while the shapes
     * are dragged, so this is worked out once per drag and each move only redraws them ([follow]). With an [index] only
     * strokes near the selected shapes are looked at.
     */
    fun attach(baseline: List<InkStroke>, selected: Set<String>, width: Float, height: Float, tolerance: Float,
               index: ConnectorIndex? = null, editable: (InkStroke) -> Boolean): Attachments {
        val boxes = baseline.filter { it.id in selected && it.points.isNotEmpty() && kind(it) == null && !ShapeConnections.isConnector(it) }.map { stroke ->
            val box = stroke.bounds
            floatArrayOf(box.left * width - tolerance, box.top * height - tolerance, box.right * width + tolerance, box.bottom * height + tolerance)
        }
        if (boxes.isEmpty()) return Attachments(emptyList())
        fun attached(at: InkPoint) = boxes.any { b -> at.x * width in b[0]..b[2] && at.y * height in b[1]..b[3] }
        // A connector's box holds its ends, so one attached to a shape has a box meeting that shape's (one pixel more for rounding).
        val near = index?.takeIf { it.ready }?.let {
            it.sync(baseline)
            val found = HashSet<String>()
            for (b in boxes) it.near((b[0] - 1f) / width, (b[1] - 1f) / height, (b[2] + 1f) / width, (b[3] + 1f) / height).forEach { s -> found += s.id }
            found
        }
        val links = ArrayList<Link>()
        baseline.forEachIndexed { position, stroke ->
            if (near != null && stroke.id !in near) return@forEachIndexed
            if (stroke.id in selected || !editable(stroke)) return@forEachIndexed
            val kind = kind(stroke) ?: return@forEachIndexed
            val moveStart = attached(stroke.points[0]); val moveEnd = attached(stroke.points[1])
            if (moveStart || moveEnd) links += Link(position, stroke, kind, moveStart, moveEnd)
        }
        return Attachments(links)
    }

    /** The connectors found by [attach]; each knows its place in the drag's baseline and which of its ends moves. */
    class Attachments internal constructor(internal val links: List<Link>)
    internal class Link(val position: Int, val original: InkStroke, val kind: Kind, val moveStart: Boolean, val moveEnd: Boolean)

    /**
     * [moved] (the drag's baseline after the selection moved by [dx], [dy] page fractions, same order) with every
     * connector in [attachments] following it. Sizes are the page's, in pixels.
     */
    fun follow(moved: List<InkStroke>, attachments: Attachments, dx: Float, dy: Float, width: Float, height: Float,
               unbounded: Boolean): List<InkStroke> {
        if ((dx == 0f && dy == 0f) || attachments.links.isEmpty()) return moved
        val result = ArrayList(moved)
        for (link in attachments.links) {
            val stroke = moved.getOrNull(link.position)?.takeIf { it.id == link.original.id } ?: continue
            val start = link.original.points[0]; val end = link.original.points[1]
            val a = Offset(start.x + if (link.moveStart) dx else 0f, start.y + if (link.moveStart) dy else 0f)
            val b = Offset(end.x + if (link.moveEnd) dx else 0f, end.y + if (link.moveEnd) dy else 0f)
            result[link.position] = stroke.copy(points = outline(link.kind, a, b, width, height, unbounded).map { InkPoint(it.x, it.y, SolidPen.EDGE) })
        }
        return result
    }

    /** [attach] and [follow] in one call, for a single move. */
    fun follow(baseline: List<InkStroke>, moved: List<InkStroke>, selected: Set<String>, dx: Float, dy: Float,
               width: Float, height: Float, tolerance: Float, unbounded: Boolean, editable: (InkStroke) -> Boolean): List<InkStroke> {
        if (dx == 0f && dy == 0f) return moved
        return follow(moved, attach(baseline, selected, width, height, tolerance, editable = editable), dx, dy, width, height, unbounded)
    }

    /** [stroke] with its ends at [from] and [to] (pixels), for changes other than a plain move ([ShapeLinks]). */
    fun redraw(stroke: InkStroke, kind: Kind, from: Offset, to: Offset, width: Float, height: Float, unbounded: Boolean): InkStroke =
        stroke.copy(points = outline(kind, Offset(from.x / width, from.y / height), Offset(to.x / width, to.y / height), width, height, unbounded)
            .map { InkPoint(it.x, it.y, SolidPen.EDGE) })

    private fun outline(kind: Kind, a: Offset, b: Offset, width: Float, height: Float, unbounded: Boolean): List<Offset> = when (kind) {
        Kind.Line -> listOf(a, b)
        Kind.Arrow -> ShapeGeometry.coded(ShapeKind.Arrow, a, b, width, height, unbounded = unbounded).map { it.first }
        Kind.DoubleArrow -> ShapeGeometry.coded(ShapeKind.DoubleArrow, a, b, width, height, unbounded = unbounded).map { it.first }
    }
}

/**
 * Snapping while lassoed shapes are dragged: the moving box's left, centre or right edge (and top, middle or bottom)
 * meets the nearest matching edge of another shape within the tolerance, and the lines it meets on are shown as guides.
 * Boxes are left, top, right, bottom in pixels.
 */
object ShapeSnap {
    class Result(val dx: Float, val dy: Float, val guidesX: List<Float>, val guidesY: List<Float>)

    fun snap(moving: FloatArray, others: List<FloatArray>, tolerance: Float): Result {
        fun lines(box: FloatArray, horizontal: Boolean) =
            if (horizontal) floatArrayOf(box[0], (box[0] + box[2]) / 2f, box[2]) else floatArrayOf(box[1], (box[1] + box[3]) / 2f, box[3])
        fun best(horizontal: Boolean): Pair<Float, Float>? {
            var shift = 0f; var at = 0f; var distance = tolerance + 1f
            for (mine in lines(moving, horizontal)) for (other in others) for (theirs in lines(other, horizontal)) {
                val d = theirs - mine
                if (kotlin.math.abs(d) < distance) { distance = kotlin.math.abs(d); shift = d; at = theirs }
            }
            return if (distance <= tolerance) shift to at else null
        }
        val x = best(true); val y = best(false)
        return Result(x?.first ?: 0f, y?.first ?: 0f, listOfNotNull(x?.second), listOfNotNull(y?.second))
    }
}
