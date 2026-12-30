package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/**
 * What goes along when selected shapes change, found from the drawing once per gesture: the connectors that hold them
 * (their tips keep their place on the shape and the line is drawn again), the words written on those connectors and the
 * words centred in the shapes. With [plain] the straight lines and arrows of [StickyConnectors] follow too (a plain move
 * has its own path there). Sizes are the page's, in pixels; [boundsOf] measures a text the same way.
 */
class ShapeLinks(
    private val baseline: List<InkStroke>, selected: Set<String>, private val texts: List<InkText>,
    private val width: Float, private val height: Float, private val tolerance: Float, private val unbounded: Boolean,
    private val index: ConnectorIndex?, plain: Boolean,
    private val editable: (InkStroke) -> Boolean, private val textMoves: (InkText) -> Boolean, private val boundsOf: (InkText) -> Rect,
) {
    private class Label(val text: InkText, val share: Float, val aside: Offset)
    private class Link(val position: Int, val stroke: InkStroke, val style: ConnectorStyle?, val kind: StickyConnectors.Kind?,
                       val start: Int?, val end: Int?, val labels: List<Label>)

    private val shapes = baseline.indices.filter { baseline[it].id in selected && editable(baseline[it]) && ShapeConnections.isShape(baseline[it], width, height) }
    private val words: Map<Int, List<InkText>> = if (texts.isEmpty()) emptyMap() else shapes.associateWith { wordsIn(baseline[it]) }.filterValues { it.isNotEmpty() }
    private val links = ArrayList<Link>()
    /** Connectors selected by themselves carry their words. */
    private val carried = ArrayList<Pair<Int, List<InkText>>>()

    init {
        val found = LinkedHashSet<InkStroke>()
        for (i in shapes) baseline[i].bounds.let { found += near(it.left, it.top, it.right, it.bottom) }
        if (found.isNotEmpty() || texts.isNotEmpty()) baseline.forEachIndexed { position, stroke ->
            val style = ShapeConnections.style(stroke)
            if (stroke.id in selected) {
                if (style != null && editable(stroke)) labels(stroke, style).map { it.text }.takeIf { it.isNotEmpty() }?.let { carried += position to it }
                return@forEachIndexed
            }
            val kind = if (style == null && plain) StickyConnectors.kind(stroke) else null
            if ((style == null && kind == null) || stroke !in found || !editable(stroke)) return@forEachIndexed
            val start = holder(ShapeConnections.start(stroke, width, height)); val end = holder(ShapeConnections.end(stroke, width, height))
            if (start in shapes || end in shapes) links += Link(position, stroke, style, kind, start, end, style?.let { labels(stroke, it) }.orEmpty())
        }
    }

    private fun near(left: Float, top: Float, right: Float, bottom: Float): List<InkStroke> {
        val px = tolerance / width; val py = tolerance / height
        return index?.near(baseline, left - px, top - py, right + px, bottom + py)
            ?: baseline.filter { s -> s.points.isNotEmpty() && s.bounds.let { it.left <= right + px && it.right >= left - px && it.top <= bottom + py && it.bottom >= top - py } }
    }

    /** The place in the page of the shape whose edge [at] touches. */
    private fun holder(at: Offset): Int? {
        val shape = near(at.x / width, at.y / height, at.x / width, at.y / height)
            .filter { ShapeConnections.isShape(it, width, height) }
            .map { it to touch(it, at) }.filter { it.second <= tolerance }.minByOrNull { it.second }?.first ?: return null
        return baseline.indexOfFirst { it === shape }.takeIf { it >= 0 }
    }

    /** How far [at] is from the edge of [shape]'s box or from its nearest connection point. */
    private fun touch(shape: InkStroke, at: Offset): Float {
        val b = ShapeConnections.box(shape, width, height)
        val edge = if (b.contains(at)) minOf(at.x - b.left, b.right - at.x, at.y - b.top, b.bottom - at.y)
            else (at - Offset(at.x.coerceIn(b.left, b.right), at.y.coerceIn(b.top, b.bottom))).getDistance()
        return minOf(edge, ShapeSide.entries.minOf { (ShapeConnections.node(shape, it, width, height) - at).getDistance() })
    }

    private fun endOf(at: Offset, shape: InkStroke?): ShapeConnections.End {
        val box = shape?.let { ShapeConnections.box(it, width, height) } ?: return ShapeConnections.End(at)
        return ShapeConnections.End(at, ShapeConnections.sideOf(box, at), box)
    }

    class Holding(val shape: InkStroke?, val end: ShapeConnections.End)
    /** The shape a tip at [at] holds, if any. */
    fun holding(at: Offset): Holding { val shape = holder(at)?.let(baseline::get); return Holding(shape, endOf(at, shape)) }

    private fun bends(connector: InkStroke, from: ShapeConnections.End, to: ShapeConnections.End) = ShapeConnections.bends(connector, from.at, to.at, width, height)
    private fun line(connector: InkStroke, style: ConnectorStyle, from: ShapeConnections.End, to: ShapeConnections.End) =
        ShapeConnections.route(style, from, to, width / 600f, bends(connector, from, to))

    private fun labels(connector: InkStroke, style: ConnectorStyle): List<Label> {
        if (texts.isEmpty()) return emptyList()
        val a = ShapeConnections.start(connector, width, height); val b = ShapeConnections.end(connector, width, height)
        val line = line(connector, style, endOf(a, holder(a)?.let(baseline::get)), endOf(b, holder(b)?.let(baseline::get)))
        val length = ShapeConnections.length(line).coerceAtLeast(1f)
        return texts.filter { it.kind == "plain" && textMoves(it) }.mapNotNull { text ->
            val box = boundsOf(text)
            val (along, away) = ShapeConnections.nearest(line, box.center)
            if (away > box.height * .6f || along < length * .03f || along > length * .97f) return@mapNotNull null
            // Words centred in a shape are that shape's.
            Label(text, along / length, box.center - ShapeConnections.at(line, along))
        }
    }

    fun labelsOf(connector: InkStroke): List<InkText> = ShapeConnections.style(connector)?.let { labels(connector, it).map { l -> l.text } }.orEmpty()

    fun wordsIn(shape: InkStroke): List<InkText> {
        val box = ShapeConnections.box(shape, width, height)
        val middle = Rect(box.center.x - box.width * .15f, box.center.y - box.height * .15f, box.center.x + box.width * .15f, box.center.y + box.height * .15f)
        return texts.filter { it.kind == "plain" && textMoves(it) && boundsOf(it).let { b -> middle.contains(b.center) && b.width <= box.width * 1.1f && b.height <= box.height * 1.1f } }
    }

    /** [connector] drawn again with [style] between the same ends, with room for its words. */
    fun redraw(connector: InkStroke, style: ConnectorStyle): InkStroke {
        val before = ShapeConnections.style(connector) ?: return connector
        val labels = labels(connector, before)
        val a = ShapeConnections.start(connector, width, height); val b = ShapeConnections.end(connector, width, height)
        return ShapeConnections.draw(connector, style, endOf(a, holder(a)?.let(baseline::get)), endOf(b, holder(b)?.let(baseline::get)),
            width, height, unbounded, labels.map { gap(boundsOf(it.text)) },
            // Corners mean nothing to a line that goes another way.
            if (before.path == style.path) ShapeConnections.bends(connector, width, height) else emptyList())
    }

    private fun gap(box: Rect) = box.inflate(3f * width / 600f)

    val empty get() = links.isEmpty() && words.isEmpty() && carried.isEmpty()

    /** [moved] (the baseline with the selection changed, same order) and the page's texts, with everything linked following. */
    fun follow(moved: List<InkStroke>): Pair<List<InkStroke>, List<InkText>> {
        if (empty || moved.size != baseline.size) return moved to texts
        val strokes = if (links.isEmpty()) moved else ArrayList(moved)
        val placed = HashMap<String, Offset>()
        val maps = HashMap<Int, Affine>()
        fun change(position: Int) = maps.getOrPut(position) { Affine.between(baseline[position].points, moved[position].points, width, height) }
        for ((position, inside) in words) for (text in inside) placed[text.id] = change(position).map(boundsOf(text).center)
        for ((position, inside) in carried) for (text in inside) placed[text.id] = change(position).map(boundsOf(text).center)
        for (link in links) {
            fun end(at: Offset, holder: Int?): ShapeConnections.End {
                val shape = holder?.let(moved::get) ?: return ShapeConnections.End(at)
                return endOf(if (holder in shapes) change(holder).map(at) else at, shape)
            }
            val from = end(ShapeConnections.start(link.stroke, width, height), link.start)
            val to = end(ShapeConnections.end(link.stroke, width, height), link.end)
            val style = link.style
            (strokes as ArrayList)[link.position] = if (style == null) StickyConnectors.redraw(link.stroke, link.kind!!, from.at, to.at, width, height, unbounded) else {
                val line = line(link.stroke, style, from, to); val length = ShapeConnections.length(line)
                val gaps = link.labels.map { label ->
                    val box = boundsOf(label.text); val center = ShapeConnections.at(line, length * label.share) + label.aside
                    placed[label.text.id] = center
                    gap(box.translate(center - box.center))
                }
                ShapeConnections.draw(link.stroke, style, from, to, width, height, unbounded, gaps, bends(link.stroke, from, to))
            }
        }
        return strokes to if (placed.isEmpty()) texts else texts.map { text ->
            val center = placed[text.id] ?: return@map text
            text.centredAt(center, boundsOf(text), width, height)
        }
    }

    /** The flat change (move, scale, stretch, turn, mirror) that took a shape's points to where they are now. */
    private class Affine(private val a: Offset, private val u: Offset, private val v: Offset, private val a2: Offset, private val u2: Offset, private val v2: Offset) {
        fun map(p: Offset): Offset {
            val d = p - a; val det = u.x * v.y - u.y * v.x
            val s = (d.x * v.y - d.y * v.x) / det; val t = (u.x * d.y - u.y * d.x) / det
            return a2 + u2 * s + v2 * t
        }
        companion object {
            fun between(from: List<InkPoint>, to: List<InkPoint>, width: Float, height: Float): Affine {
                fun p(i: Int) = Offset(from[i].x * width, from[i].y * height)
                fun q(i: Int) = Offset(to[i].x * width, to[i].y * height)
                val far = from.indices.maxBy { (p(it) - p(0)).getDistanceSquared() }
                val u = p(far) - p(0)
                fun area(i: Int) = (p(i) - p(0)).let { kotlin.math.abs(u.x * it.y - u.y * it.x) }
                val side = from.indices.maxBy(::area)
                // A flat line has no width to measure: it only moves.
                return if (area(side) < 1f) Affine(p(0), Offset(1f, 0f), Offset(0f, 1f), q(0), Offset(1f, 0f), Offset(0f, 1f))
                    else Affine(p(0), u, p(side) - p(0), q(0), q(far) - q(0), q(side) - q(0))
            }
        }
    }

    companion object {
        /** [after] with the lines under the words changed since [before] redrawn; [links] reads the page as it is after. */
        fun relabelled(before: NotebookPage, after: NotebookPage, width: Float, height: Float, boundsOf: (InkText) -> Rect, links: () -> ShapeLinks): NotebookPage {
            if (before.texts === after.texts || after.strokes.none { it.variant.startsWith("connector:") }) return after
            val old = before.texts.toSet(); val new = after.texts.toSet()
            val changed = (before.texts.filter { it !in new } + after.texts.filter { it !in old }).filter { it.kind == "plain" }.map { boundsOf(it).inflate(8f * width / 600f) }
            if (changed.isEmpty()) return after
            val found by lazy(LazyThreadSafetyMode.NONE, links)
            var any = false
            val strokes = after.strokes.map { s ->
                val style = ShapeConnections.style(s) ?: return@map s
                if (changed.none { it.overlaps(ShapeConnections.box(s, width, height).inflate(1f)) }) return@map s
                found.redraw(s, style).let { if (it == s) s else { any = true; it } }
            }
            return if (any) after.copy(strokes = strokes) else after
        }
    }
}

/** This text moved so the centre of its box ([bounds], pixels) is at [center]. */
fun InkText.centredAt(center: Offset, bounds: Rect, width: Float, height: Float) =
    copy(x = x + (center.x - bounds.center.x) / width, y = y + (center.y - bounds.center.y) / height)

/** The points of [kind] inside [place] (pixels). Those with a fixed proportion (square, circle) go to its middle, not its corner. */
fun centredShape(kind: ShapeKind, place: Rect, width: Float, height: Float): List<InkPoint> {
    val points = ShapeGeometry.coded(kind, Offset(place.left / width, place.top / height), Offset(place.right / width, place.bottom / height), width, height, unbounded = true)
    if (points.isEmpty()) return emptyList()
    val dx = place.center.x / width - (points.minOf { it.first.x } + points.maxOf { it.first.x }) / 2f
    val dy = place.center.y / height - (points.minOf { it.first.y } + points.maxOf { it.first.y }) / 2f
    return points.map { (p, code) -> InkPoint(p.x + dx, p.y + dy, code) }
}
