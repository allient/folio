package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import platform.Foundation.NSUserDefaults

/**
 * Joined shapes on the iPad: Android's `ConnectTool` without its touch code. Places go to and from Swift as page
 * fractions; `perPoint` is how many page units (600 across) one screen point is at the zoom.
 */

private const val BUTTON_AWAY = 40f
private const val RUN_MIN = 28f
private const val REACH = 16f
private const val SNAP = 28f
private const val WORDS_SIZE = 14f
private const val DEFAULT_INK = 0xFF252525.toInt()

/** Something to drag or tap: [part] is a side ("Up"…) of a shape, or "start", "end" or "run" number [run] of an arrow. */
class ConnectHandle(val part: String, val run: Int, val x: Float, val y: Float)

/** The shape an arrow would hold if it were let go now, with its four connection points. */
class ConnectTarget(val left: Float, val top: Float, val right: Float, val bottom: Float, val points: List<ConnectHandle>, val nearest: String)

class ConnectPreview(val stroke: InkStroke, val target: ConnectTarget?)

internal fun IosLibrary.connectPage(noteId: String, page: NotebookPage) =
    ConnectPage(page, 600f / pageAspect(noteId), notebook(noteId)?.infiniteCanvas == true, measureText, connectorDefault)

/** One page read once, in units: 600 across and [height] down. */
internal class ConnectPage(val page: NotebookPage, val height: Float, private val endless: Boolean, private val measure: (InkText, Float) -> FloatArray, private val usual: ConnectorStyle) {
    val width = 600f
    private val hidden = page.hiddenLayers()
    private val locked = page.lockedLayers()
    fun editable(layer: String) = layer !in hidden && layer !in locked

    fun box(text: InkText) = measure(text, height).let { Rect(it[0], it[1], it[2], it[3]) }
    fun links(ids: Set<String> = emptySet(), strokes: List<InkStroke> = page.strokes, texts: List<InkText> = page.texts, plain: Boolean = false) =
        ShapeLinks(strokes, ids, texts, width, height, 12f, endless, null, plain, { editable(it.layerId) }, { editable(it.layerId) }, ::box)

    fun stroke(id: String) = page.strokes.firstOrNull { it.id == id && it.points.isNotEmpty() && editable(it.layerId) }
    private fun fraction(part: String, at: Offset, run: Int = -1) = ConnectHandle(part, run, at.x / width, at.y / height)
    private fun start(c: InkStroke) = ShapeConnections.start(c, width, height)
    private fun end(c: InkStroke) = ShapeConnections.end(c, width, height)
    private fun bends(c: InkStroke) = ShapeConnections.bends(c, width, height)

    private fun draw(base: InkStroke, style: ConnectorStyle, from: ShapeConnections.End, to: ShapeConnections.End, bends: List<Offset> = emptyList()) =
        ShapeConnections.draw(base, style, from, to, width, height, endless, bends = bends)

    // ---- Handles ----

    fun handles(id: String, perPoint: Float): List<ConnectHandle> {
        val stroke = stroke(id) ?: return emptyList()
        if (ShapeConnections.isConnector(stroke)) return listOf(fraction("start", start(stroke)), fraction("end", end(stroke))) + runs(stroke, perPoint)
        if (!ShapeConnections.isShape(stroke, width, height)) return emptyList()
        val box = ShapeConnections.box(stroke, width, height).inflate(8f)
        val away = BUTTON_AWAY * perPoint
        return ShapeSide.entries.map { it to Offset(box.center.x + it.dx * (box.width / 2 + away), box.center.y + it.dy * (box.height / 2 + away)) }
            .filter { (_, p) -> endless || (p.x in 0f..width && p.y in 0f..height) }.map { (side, p) -> fraction(side.name, p) }
    }

    private fun corners(c: InkStroke, links: ShapeLinks) = ShapeConnections.corners(links.holding(start(c)).end, links.holding(end(c)).end, bends(c), 1f)

    /** The runs of an arrow with corners that are long enough to be moved, each with a handle beside the words on it. */
    private fun runs(c: InkStroke, perPoint: Float): List<ConnectHandle> {
        if (ShapeConnections.style(c)?.path == ConnectorPath.Free) return bends(c).mapIndexed { i, p -> fraction("run", p, i) }
        if (ShapeConnections.style(c)?.path != ConnectorPath.Elbow) return emptyList()
        val links = links()
        val words = links.labelsOf(c).map { box(it).inflate(8f * perPoint) }
        return corners(c, links).zipWithNext().mapIndexedNotNull { i, (p, q) ->
            if ((q - p).getDistance() < RUN_MIN * perPoint) return@mapIndexedNotNull null
            val at = listOf(.5f, .25f, .75f).map { p + (q - p) * it }
            fraction("run", at.firstOrNull { h -> words.none { it.contains(h) } } ?: at[0], i)
        }
    }

    // ---- Dragging ----

    private fun target(at: Offset, without: String?, reach: Float) = ShapeConnections.shapeAt(
        page.strokes.filter { it.id != without && it.points.isNotEmpty() && it.layerId !in hidden }, at, reach, width, height)

    private fun endAt(at: Offset, target: InkStroke?) =
        if (target == null) ShapeConnections.End(if (endless) at else Offset(at.x.coerceIn(0f, width), at.y.coerceIn(0f, height)))
        else ShapeConnections.endAt(target, ShapeConnections.nearestSide(target, at, width, height), width, height)

    /** What dragging [part] of [id] to ([x], [y]) leaves, and the shape it would hold. */
    fun dragged(id: String, part: String, run: Int, x: Float, y: Float, perPoint: Float): Pair<InkStroke, InkStroke?>? {
        val stroke = stroke(id) ?: return null
        val at = Offset(x * width, y * height)
        val style = ShapeConnections.style(stroke)
        if (style == null) {
            val side = ShapeSide.entries.firstOrNull { it.name == part } ?: return null
            val target = target(at, id, REACH * perPoint)
            return draw(arrowFrom(stroke), usual, ShapeConnections.endAt(stroke, side, width, height), endAt(at, target)) to target
        }
        val links = links()
        if (part == "run") {
            val from = links.holding(start(stroke)).end; val to = links.holding(end(stroke)).end
            if (style.path == ConnectorPath.Free) return draw(stroke, style, from, to, bends(stroke).mapIndexed { i, p -> if (i == run) at else p }) to null
            return draw(stroke, style, from, to, ShapeConnections.bent(from, to, corners(stroke, links), run, at, 6f * perPoint, 1f)) to null
        }
        val still = links.holding(if (part == "start") end(stroke) else start(stroke))
        val target = target(at, still.shape?.id, REACH * perPoint)
        val moved = endAt(at, target)
        val (from, to) = if (part == "start") moved to still.end else still.end to moved
        return draw(stroke, style, from, to, ShapeConnections.bends(stroke, from.at, to.at, width, height)) to target
    }

    fun shown(target: InkStroke, x: Float, y: Float): ConnectTarget {
        val box = target.bounds
        return ConnectTarget(box.left, box.top, box.right, box.bottom,
            ShapeSide.entries.map { fraction(it.name, ShapeConnections.node(target, it, width, height)) },
            ShapeConnections.nearestSide(target, Offset(x * width, y * height), width, height).name)
    }

    /** A shape without a border gives its fill's colour, or the arrow would not be seen. */
    private fun arrowFrom(shape: InkStroke) = InkStroke("Fineliner", if (shape.color ushr 24 != 0) shape.color else shape.fillColor ?: DEFAULT_INK,
        shape.width.coerceIn(1f, 12f), emptyList(), layerId = shape.layerId, engine = "shape-v1")

    /** The page with [stroke] in place of [old]. Its words go to the middle of the new line, which leaves room for them. */
    fun replaced(old: InkStroke, stroke: InkStroke): NotebookPage {
        fun with(new: InkStroke) = page.strokes.map { if (it.id == old.id) new else it }
        val links = links()
        val words = links.labelsOf(old).map { it.id }
        val style = ShapeConnections.style(stroke)
        if (words.isEmpty() || style == null) return page.copy(strokes = with(stroke))
        val middle = middle(stroke, style, links)
        val moved = page.texts.map { if (it.id in words) it.centredAt(middle, box(it), width, height) else it }
        return page.copy(strokes = with(links(strokes = with(stroke), texts = moved).redraw(stroke, style)), texts = moved)
    }

    private fun middle(c: InkStroke, style: ConnectorStyle, links: ShapeLinks) =
        ShapeConnections.route(style, links.holding(start(c)).end, links.holding(end(c)).end, 1f, bends(c)).let { ShapeConnections.at(it, ShapeConnections.length(it) / 2) }

    fun straightened(c: InkStroke): NotebookPage {
        val links = links()
        return replaced(c, draw(c, ShapeConnections.style(c) ?: return page, links.holding(start(c)).end, links.holding(end(c)).end))
    }

    /** A line of the Shape menu from [a] to [b] (page fractions) as a connector; null for a [kind] that is no line. */
    fun line(kind: ShapeKind, a: Offset, b: Offset, colour: Int): InkStroke? {
        val style = ShapeConnections.lines[kind] ?: return null
        fun end(at: Offset): ShapeConnections.End {
            val shape = target(at, null, REACH) ?: return ShapeConnections.End(at)
            return ShapeConnections.endAt(shape, ShapeConnections.nearestSide(shape, at, width, height), width, height).takeIf { (it.at - at).getDistance() <= SNAP } ?: ShapeConnections.End(at)
        }
        return draw(InkStroke("Fineliner", colour, 2.5f, emptyList(), engine = "shape-v1"), style, end(Offset(a.x * width, a.y * height)), end(Offset(b.x * width, b.y * height)))
    }

    // ---- What comes next ----

    /** A shape beside [source] and the arrow that joins them; null when the page has no room there. */
    fun next(source: InkStroke, side: ShapeSide, kind: ShapeKind?): Pair<InkStroke, InkStroke>? {
        val box = ShapeConnections.box(source, width, height)
        val others = page.strokes.filter { it.id != source.id && it.layerId !in hidden && ShapeConnections.isShape(it, width, height) }.map { ShapeConnections.box(it, width, height) }
            // A frame drawn around the source is no obstacle.
            .filterNot { it.contains(box.topLeft) && it.contains(Offset(box.right - .1f, box.bottom - .1f)) }
        val place = ShapeConnections.nextBox(box, side, others, width, height, endless) ?: return null
        val points = if (kind == null) source.points.map { it.copy(x = it.x + (place.left - box.left) / width, y = it.y + (place.top - box.top) / height) }
            else centredShape(kind, place, width, height)
        val next = source.copy(id = newId(), points = points, tags = emptyList(), filled = source.filled && (kind == null || kind.closed))
        return draw(arrowFrom(source), usual, ShapeConnections.endAt(source, side, width, height), ShapeConnections.endAt(next, side.opposite, width, height)) to next
    }

    // ---- Words ----

    fun wordsOf(stroke: InkStroke): InkText? = links().let { if (ShapeConnections.isConnector(stroke)) it.labelsOf(stroke) else it.wordsIn(stroke) }.lastOrNull()

    /** The page with [words] on the arrow or centred in the shape, in place of what it said; empty takes them off. */
    fun written(on: InkStroke, words: String, size: Float): NotebookPage {
        val old = wordsOf(on)
        val style = ShapeConnections.style(on)
        val rest = page.texts.filterNot { it.id == old?.id }
        val text = words.trim().takeIf { it.isNotEmpty() }?.let { said ->
            val shape = ShapeConnections.box(on, width, height)
            val centre = if (style == null) shape.center else old?.let { box(it).center } ?: middle(on, style, links())
            val plain = (old ?: InkText(text = said, layerId = on.layerId, alignment = "Center", color = inkOn(on))).copy(size = size)
            val lines = wrappedLines(said, if (style == null) (shape.width * .84f).coerceAtLeast(18f) else 180f) { box(plain.copy(text = it)).width }
            plain.copy(text = lines.joinToString("\n")).let { it.centredAt(centre, box(it), width, height) }
        }
        val texts = rest + listOfNotNull(text)
        val strokes = if (style == null) page.strokes else links(texts = texts).redraw(on, style).let { drawn -> page.strokes.map { if (it.id == on.id) drawn else it } }
        return page.copy(strokes = strokes, texts = texts)
    }

    /** Words take the border's colour, or on a filled shape black or white, whichever is read best. */
    private fun inkOn(stroke: InkStroke): Int {
        if (!stroke.filled || ShapeConnections.isConnector(stroke)) return stroke.color or (0xFF shl 24)
        return if (Color((stroke.fillColor ?: stroke.color) or (0xFF shl 24)).luminance() > .4f) DEFAULT_INK else 0xFFFFFFFF.toInt()
    }
}

// ---- What other edits keep joined ----

/** [editPage] for a change of [chosen] other than a plain move: arrows that hold a changed shape and the words on both go along. */
internal fun IosLibrary.editLinked(noteId: String, pageId: String, chosen: Set<String>, change: (NotebookPage) -> NotebookPage) = editPage(noteId, pageId) { page ->
    val after = change(page)
    if (page.strokes.none { it.id in chosen }) return@editPage after
    val (strokes, words) = connectPage(noteId, page).links(chosen, plain = true).follow(after.strokes)
    after.copy(strokes = strokes, texts = after.texts.mapIndexed { i, text -> if (text.id in chosen) text else words[i] })
}

internal fun IosLibrary.relabelled(noteId: String, before: NotebookPage, after: NotebookPage): NotebookPage {
    val page = connectPage(noteId, after)
    return ShapeLinks.relabelled(before, after, page.width, page.height, page::box) { page.links() }
}

internal fun IosLibrary.wordsOnArrows(noteId: String, page: NotebookPage, ids: List<String>): Set<String> {
    val arrows = page.strokes.filter { it.id in ids && ShapeConnections.isConnector(it) }
    if (arrows.isEmpty() || page.texts.isEmpty()) return emptySet()
    val links = connectPage(noteId, page).links()
    return arrows.flatMap { links.labelsOf(it) }.map { it.id }.toSet()
}

// ---- For Swift ----

private const val DEFAULT_KEY = "connector-style"
/** How new arrows look; the person's own default once they set one. */
var IosLibrary.connectorDefault: ConnectorStyle
    get() = NSUserDefaults.standardUserDefaults.stringForKey(DEFAULT_KEY)?.let(ConnectorStyle::decode) ?: ConnectorStyle()
    set(value) = NSUserDefaults.standardUserDefaults.setObject(value.encode(), DEFAULT_KEY)

fun isArrow(stroke: InkStroke): Boolean = ShapeConnections.isConnector(stroke)
/** Whether a fill would show: a stamp needs a line that closes. */
fun canFill(stroke: InkStroke): Boolean = !ShapeConnections.isConnector(stroke) && (!SolidPen.isCoded(stroke) || SolidPen.fills(stroke.points).isNotEmpty())

/** Whether words can be written on the arrow or in the shape [id]. */
fun IosLibrary.takesWords(noteId: String, pageId: String, id: String): Boolean {
    val page = connectPage(noteId, pageOf(noteId, pageId) ?: return false)
    val stroke = page.stroke(id) ?: return false
    return ShapeConnections.isConnector(stroke) || ShapeConnections.isShape(stroke, page.width, page.height)
}

fun IosLibrary.connectHandles(noteId: String, pageId: String, id: String, perPoint: Float): List<ConnectHandle> =
    pageOf(noteId, pageId)?.let { connectPage(noteId, it).handles(id, perPoint) }.orEmpty()

fun IosLibrary.previewConnector(noteId: String, pageId: String, id: String, part: String, run: Int, x: Float, y: Float, perPoint: Float): ConnectPreview? {
    val page = connectPage(noteId, pageOf(noteId, pageId) ?: return null)
    val (stroke, target) = page.dragged(id, part, run, x, y, perPoint) ?: return null
    return ConnectPreview(stroke, target?.let { page.shown(it, x, y) })
}

/** Leaves the arrow as [previewConnector] shows it; its id. */
fun IosLibrary.placeConnector(noteId: String, pageId: String, id: String, part: String, run: Int, x: Float, y: Float, perPoint: Float): String {
    var placed = ""
    editPage(noteId, pageId, asIs = true) { now ->
        val page = connectPage(noteId, now)
        val (stroke, _) = page.dragged(id, part, run, x, y, perPoint) ?: return@editPage now
        placed = stroke.id
        val old = now.strokes.firstOrNull { it.id == stroke.id }
        if (old == null) now.copy(strokes = now.strokes + stroke) else page.replaced(old, stroke)
    }
    return placed
}

/** Adds a shape joined to [id] on [side]; an empty [kind] repeats the same shape. The new shape's id, or "" when the page has no room. */
fun IosLibrary.addNextShape(noteId: String, pageId: String, id: String, side: String, kind: String): String {
    var added = ""
    editPage(noteId, pageId, asIs = true) { now ->
        val page = connectPage(noteId, now)
        val source = page.stroke(id) ?: return@editPage now
        val (arrow, next) = page.next(source, ShapeSide.valueOf(side), ShapeKind.entries.firstOrNull { it.name == kind }) ?: return@editPage now
        added = next.id
        now.copy(strokes = now.strokes + arrow + next)
    }
    return added
}

private fun IosLibrary.editStroke(noteId: String, pageId: String, id: String, change: ConnectPage.(InkStroke) -> NotebookPage) = editPage(noteId, pageId, asIs = true) { now ->
    val page = connectPage(noteId, now)
    page.stroke(id)?.let { page.change(it) } ?: now
}

fun IosLibrary.styleConnector(noteId: String, pageId: String, id: String, style: ConnectorStyle, color: Int, width: Float, lineStyle: String) = editStroke(noteId, pageId, id) { old ->
    val drawn = links().redraw(old.copy(color = color, width = width.coerceIn(.5f, 16f), lineStyle = lineStyle), style)
    page.copy(strokes = page.strokes.map { if (it.id == id) drawn else it })
}

fun IosLibrary.connectorIsBent(noteId: String, pageId: String, id: String): Boolean =
    pageOf(noteId, pageId)?.strokes?.firstOrNull { it.id == id }?.let { ShapeConnections.bends(it, 600f, 600f).isNotEmpty() } == true

/** Lets an arrow whose runs were moved find its own way again. */
fun IosLibrary.straightenConnector(noteId: String, pageId: String, id: String) = editStroke(noteId, pageId, id) { straightened(it) }

fun IosLibrary.wordsOn(noteId: String, pageId: String, id: String): InkText? {
    val page = connectPage(noteId, pageOf(noteId, pageId) ?: return null)
    return page.stroke(id)?.let(page::wordsOf)
}

fun IosLibrary.writeOn(noteId: String, pageId: String, id: String, words: String, size: Float) = editStroke(noteId, pageId, id) { written(it, words, size) }

val usualWordsSize: Float get() = WORDS_SIZE

/** The shapes an arrow can hold, by section: no lines, axes or braces. */
fun holdableShapes(): List<ShapeSection> {
    val open = setOf(ShapeKind.PredefinedProcess, ShapeKind.InternalStorage, ShapeKind.SummingJunction, ShapeKind.OrJunction)
    return ShapeLibrary.groups.filter { it.first in setOf("Basic", "Flowchart", "Arrows & callouts", "3D & math") }
        .map { (title, kinds) -> ShapeSection(title, kinds.filter { it.closed || it in open }) }
}
class ShapeSection(val title: String, val kinds: List<ShapeKind>)

/** [width] is a tile's; lines keep a thickness of about 1.7 points on it. */
private fun tileLine(width: Float) = 1.7f * 600f / width

/** A shape's outline inside a [width] by [height] box, for its button. */
fun shapeSample(kind: ShapeKind, width: Float, height: Float, color: Int) = InkStroke("Pen", color, tileLine(width),
    centredShape(kind, Rect(width * .08f, height * .1f, width * .92f, height * .9f), width, height), engine = "shape-v1")

/** [shape] fitted to its button, unfilled. */
fun sampleOf(shape: InkStroke, color: Int): InkStroke {
    val box = shape.bounds
    val wide = (box.right - box.left).coerceAtLeast(.0001f); val tall = (box.bottom - box.top).coerceAtLeast(.0001f)
    return shape.copy(color = color, width = tileLine(48f), filled = false, lineStyle = "solid",
        points = shape.points.map { it.copy(x = .08f + .84f * (it.x - box.left) / wide, y = .1f + .8f * (it.y - box.top) / tall) })
}

/** A small arrow drawn by the page's own code, so a choice looks like its result; places are fractions of the box. */
fun arrowSample(style: ConnectorStyle, x0: Float, y0: Float, x1: Float, y1: Float, width: Float, height: Float, color: Int): InkStroke {
    // Drawn as on a page 300 points wide, then scaled to fractions of the box.
    val drawn = ShapeConnections.draw(InkStroke("Fineliner", color, 3f, emptyList()), style, ShapeConnections.End(Offset(x0 * width, y0 * height), ShapeSide.Right),
        ShapeConnections.End(Offset(x1 * width, y1 * height), ShapeSide.Left), 300f, 300f, true)
    return drawn.copy(points = drawn.points.map { it.copy(x = it.x * 300f / width, y = it.y * 300f / height) }, width = tileLine(width))
}
