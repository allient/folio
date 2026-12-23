package com.allient.folio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.hypot

/** Joining shapes on [InkCanvasView]: the arrow buttons around a selected shape, dragging a connector's ends, and what is added next. */
internal class ConnectTool(private val view: InkCanvasView) {
    /** What is being dragged: a new connector out of a shape, one end of a connector or one of its runs. [at] is in page pixels. */
    private class Drag(val pointer: Int, val shape: InkStroke?, val side: ShapeSide?, val connector: InkStroke?, val movesStart: Boolean, val from: Offset,
                       /** The run of the connector being moved and where its handle was; -1 for an end. */
                       val run: Int = -1, val handle: Offset = from) {
        var at = from
        var started = false
        /** The page before the gesture: a connector that is there already moves on the page itself. */
        var before: Pair<List<InkStroke>, List<InkText>>? = null
    }

    private var drag: Drag? = null
    val dragging get() = drag != null
    /** Whether the page shows a change that is not published yet. */
    val pending get() = drag?.before != null

    /** A button was tapped: the editor asks what comes next on that side of the shape. */
    var onNext: (String, ShapeSide) -> Unit = { _, _ -> }

    private val width get() = view.width.toFloat().coerceAtLeast(1f)
    private val height get() = view.pageHeight.toFloat()
    private val unit get() = width / 600f
    /** One dp of the screen in page pixels, at the zoom. */
    private val d get() = view.resources.displayMetrics.density / view.zoom
    private val preferences get() = view.context.getSharedPreferences("editor", Context.MODE_PRIVATE)

    /** How new connectors look; the person's own default once they set one. */
    var defaultStyle: ConnectorStyle
        get() = preferences.getString(DEFAULT_STYLE, null)?.let(ConnectorStyle::decode) ?: ConnectorStyle()
        set(value) { preferences.edit().putString(DEFAULT_STYLE, value.encode()).apply() }

    // ---- What is selected ----

    private var seenStrokes: List<InkStroke>? = null
    private var seenIds: Set<String>? = null
    private var single: InkStroke? = null
    private fun selected(): InkStroke? {
        if (seenStrokes !== view.strokes || seenIds !== view.selectedStrokeIds) {
            seenStrokes = view.strokes; seenIds = view.selectedStrokeIds
            single = view.selectedStrokeIds.singleOrNull()?.let { id -> view.strokes.firstOrNull { it.id == id && view.editable(it.layerId) } }
        }
        return single
    }

    /** The one selected shape a connector can hold. */
    fun shape() = selected()?.takeIf { ShapeConnections.isShape(it, width, height) }
    /** The one selected connector. */
    fun connector() = selected()?.takeIf { ShapeConnections.isConnector(it) }

    /** The four buttons' centres, those on the page. Clear of the side grips, which reach 24 dp. */
    fun buttons(): List<Pair<ShapeSide, Offset>> {
        val shape = shape() ?: return emptyList()
        val box = ShapeConnections.box(shape, width, height).inflate(8f)
        val away = BUTTON_AWAY * d
        return ShapeSide.entries.map { it to Offset(box.center.x + it.dx * (box.width / 2f + away), box.center.y + it.dy * (box.height / 2f + away)) }
            .filter { (_, p) -> view.infiniteCanvas || (p.x in 0f..width && p.y in 0f..height) }
    }

    /** The runs of the selected connector with corners that can be moved, by index, with the place of their handle. */
    private fun runHandles(c: InkStroke): List<Pair<Int, Offset>> {
        if (ShapeConnections.style(c)?.path != ConnectorPath.Elbow) return emptyList()
        val links = view.links(emptySet()); val corners = corners(c, links)
        val words = if (view.texts.isEmpty()) emptyList() else links.labelsOf(c).map { view.textBox(it).inflate(8f * d) }
        return corners.zipWithNext().mapIndexedNotNull { i, (p, q) ->
            if ((q - p).getDistance() < RUN_MIN * d) return@mapIndexedNotNull null
            // Beside the words written on the line, not over them.
            val at = listOf(.5f, .25f, .75f).map { p + (q - p) * it }
            i to (at.firstOrNull { h -> words.none { it.contains(h) } } ?: at[0])
        }
    }
    /** The places of [runHandles], for tests. */
    fun runs(): List<Offset> = connector()?.let { c -> runHandles(c).map { it.second } }.orEmpty()

    private fun corners(c: InkStroke, links: ShapeLinks = view.links(emptySet())) = ShapeConnections.corners(
        links.holding(ShapeConnections.start(c, width, height)).end, links.holding(ShapeConnections.end(c, width, height)).end, ShapeConnections.bends(c, width, height), unit)

    // ---- Touch ----

    /** Takes the gestures that start on a button or on an end or a run of the selected connector. */
    fun touch(event: MotionEvent, enabled: Boolean): Boolean {
        val action = event.actionMasked; val index = event.actionIndex
        val stylus = event.getToolType(index).let { it == MotionEvent.TOOL_TYPE_STYLUS || it == MotionEvent.TOOL_TYPE_ERASER }
        val current = drag
        if (action == MotionEvent.ACTION_DOWN || (action == MotionEvent.ACTION_POINTER_DOWN && (stylus || current != null))) {
            if (current != null) {
                // The hand resting beside the pen that drags changes nothing.
                val held = event.findPointerIndex(current.pointer)
                if (action == MotionEvent.ACTION_POINTER_DOWN && !stylus && held >= 0 && event.getToolType(held) == MotionEvent.TOOL_TYPE_STYLUS) return true
                // Anything else ends the drag, with the page as it was before it.
                cancel()
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN && !stylus) return false
            if (!enabled || event.getToolType(index) == MotionEvent.TOOL_TYPE_ERASER) return false
            val at = point(event, index)
            val grabbed = grab(at, event.getPointerId(index)) ?: return false
            // Whatever was being written is finished first; that also ends a connector in progress.
            view.flushInput()
            drag = grabbed
            if (!stylus) view.penState?.grabbed = true
            view.parent?.requestDisallowInterceptTouchEvent(true)
            view.postInvalidateOnAnimation()
            return true
        }
        if (current == null) return false
        // Android may take back only the resting hand: then the drag goes on.
        if (action == MotionEvent.ACTION_CANCEL || (event.flags and MotionEvent.FLAG_CANCELED != 0 && event.getPointerId(index) == current.pointer)) { cancel(); return true }
        val pointer = event.findPointerIndex(current.pointer)
        if (pointer < 0) { cancel(); return false }
        if (action == MotionEvent.ACTION_MOVE) {
            current.at = point(event, pointer)
            if ((current.at - current.from).getDistance() > DRAG_SLOP * d) current.started = true
            if (current.started && current.connector != null) show(current)
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) && event.getPointerId(index) == current.pointer) {
            // The lift's own position may jump as a pen leaves the screen: the last move counts.
            drag = null
            if (current.started) finish(current)
            else if (current.shape != null && current.side != null) onNext(current.shape.id, current.side)
        }
        view.postInvalidateOnAnimation()
        return true
    }

    fun cancel() {
        val current = drag ?: return
        drag = null
        current.before?.let { (strokes, texts) -> view.changePage(strokes, texts, view.selectedStrokeIds) }
        view.postInvalidateOnAnimation()
    }

    /** Puts the connector being dragged on the page as it is now, unpublished. */
    private fun show(current: Drag) {
        val old = current.connector ?: return
        val (strokes, texts) = current.before ?: (view.strokes to view.texts).also { current.before = it }
        val (stroke, _) = outcome(current) ?: return
        val (all, words) = replaced(old, stroke, strokes, texts)
        view.changePage(all, words, setOf(old.id))
    }

    private fun point(event: MotionEvent, index: Int) = view.pagePoint(event.getX(index), event.getY(index)).let { Offset(it.x * width, it.y * height) }

    private fun grab(at: Offset, pointer: Int): Drag? {
        connector()?.let { c ->
            val ends = listOf(true to ShapeConnections.start(c, width, height), false to ShapeConnections.end(c, width, height))
            // On a short connector each end takes its own half, less the middle that moves it.
            val reach = minOf(24f * d, (ends[0].second - ends[1].second).getDistance() * .4f)
            val (start, end) = ends.minBy { (it.second - at).getDistance() }
            if ((end - at).getDistance() <= reach) return Drag(pointer, null, null, c, start, end)
            val (run, handle) = runHandles(c).minByOrNull { (it.second - at).getDistance() } ?: return null
            return if ((handle - at).getDistance() <= 24f * d) Drag(pointer, null, null, c, false, at, run, handle) else null
        }
        val shape = shape() ?: return null
        val (side, button) = buttons().minByOrNull { (it.second - at).getDistance() } ?: return null
        val box = ShapeConnections.box(shape, width, height).inflate(8f + 12f * d)
        return if ((button - at).getDistance() <= 24f * d && !box.contains(at)) Drag(pointer, shape, side, null, false, at) else null
    }

    private fun near(at: Offset, reach: Float) = view.strokeIndex.near(view.strokes, (at.x - reach) / width, (at.y - reach) / height, (at.x + reach) / width, (at.y + reach) / height)
        .filter { view.visibleLayer(it.layerId) }

    private fun target(at: Offset, without: InkStroke?) = ShapeConnections.shapeAt(near(at, REACH * d).filter { it.id != without?.id }, at, REACH * d, width, height)

    /** The connector [current] would leave now, and the shape it would hold. */
    private fun outcome(current: Drag): Pair<InkStroke, InkStroke?>? {
        val c = current.connector
        if (c != null) {
            val style = ShapeConnections.style(c) ?: return null
            if (current.run >= 0) {
                val links = view.links(emptySet())
                val from = links.holding(ShapeConnections.start(c, width, height)).end; val to = links.holding(ShapeConnections.end(c, width, height)).end
                val bends = ShapeConnections.bent(from, to, corners(c, links), current.run, current.handle + (current.at - current.from), 6f * d, unit)
                return draw(c, style, from, to, bends) to null
            }
            val still = if (current.movesStart) ShapeConnections.end(c, width, height) else ShapeConnections.start(c, width, height)
            val holder = view.links(emptySet()).holding(still)
            val target = target(current.at, holder.shape)
            val moved = endAt(current.at, target)
            val (from, to) = if (current.movesStart) moved to holder.end else holder.end to moved
            return draw(c, style, from, to, ShapeConnections.bends(c, width, height)) to target
        }
        val shape = current.shape ?: return null
        val target = target(current.at, shape)
        return draw(newConnector(shape), defaultStyle, ShapeConnections.endAt(shape, current.side ?: return null, width, height), endAt(current.at, target)) to target
    }

    private fun endAt(at: Offset, target: InkStroke?) =
        if (target == null) ShapeConnections.End(if (view.infiniteCanvas) at else Offset(at.x.coerceIn(0f, width), at.y.coerceIn(0f, height)))
        else ShapeConnections.endAt(target, ShapeConnections.nearestSide(target, at, width, height), width, height)

    private fun draw(base: InkStroke, style: ConnectorStyle, from: ShapeConnections.End, to: ShapeConnections.End, bends: List<Offset> = emptyList()) =
        ShapeConnections.draw(base, style, from, to, width, height, view.infiniteCanvas, bends = bends)

    private fun newConnector(shape: InkStroke): InkStroke {
        // A shape without a border gives its fill's colour, or the arrow would not be seen.
        val colour = if (shape.color ushr 24 != 0) shape.color else shape.fillColor ?: DEFAULT_INK
        return InkStroke("Fineliner", colour, shape.width.coerceIn(1f, 12f), emptyList(), layerId = shape.layerId, engine = "shape-v1")
    }

    private fun finish(current: Drag) {
        if (current.connector != null) {
            val before = current.before ?: return
            show(current); view.publishPage(view.texts !== before.second)
            return
        }
        val (stroke, _) = outcome(current) ?: return
        view.changePage(view.strokes + stroke, view.texts, setOf(stroke.id)); view.publishPage(false)
    }

    /** The page with [stroke] in place of [old]. Its words go to the middle of the new line, which leaves room for them. */
    private fun replaced(old: InkStroke, stroke: InkStroke, strokes: List<InkStroke>, texts: List<InkText>): Pair<List<InkStroke>, List<InkText>> {
        fun with(new: InkStroke) = strokes.map { if (it.id == old.id) new else it }
        val words = view.links(emptySet(), strokes, texts).labelsOf(old).map { it.id }
        val style = ShapeConnections.style(stroke)
        if (words.isEmpty() || style == null) return with(stroke) to texts
        val line = ShapeConnections.route(style, holding(stroke, true), holding(stroke, false), unit, ShapeConnections.bends(stroke, width, height))
        val middle = ShapeConnections.at(line, ShapeConnections.length(line) / 2f)
        val moved = texts.map { if (it.id in words) it.centredAt(middle, view.textBox(it), width, height) else it }
        return with(view.links(emptySet(), with(stroke), moved).redraw(stroke, style)) to moved
    }

    private fun holding(connector: InkStroke, start: Boolean) =
        view.links(emptySet()).holding(if (start) ShapeConnections.start(connector, width, height) else ShapeConnections.end(connector, width, height)).end

    /** Draws the connector [id] again with room for its words, unpublished. */
    private fun redraw(id: String) {
        val stroke = view.strokes.firstOrNull { it.id == id } ?: return
        val drawn = view.links(emptySet()).redraw(stroke, ShapeConnections.style(stroke) ?: return)
        view.changePage(view.strokes.map { if (it.id == id) drawn else it }, view.texts, setOf(id))
    }

    // ---- The Shapes tool's own lines ----

    /** A line or arrow of the Shapes tool ([kind], pixels) that starts or ends by a shape, as a connector holding it; null when it touches none. */
    fun joined(kind: ShapeKind, from: Offset, to: Offset, look: () -> InkStroke): InkStroke? {
        val style = LINES[kind] ?: return null
        fun end(at: Offset): ShapeConnections.End? {
            val shape = target(at, null) ?: return null
            val side = ShapeConnections.nearestSide(shape, at, width, height)
            return ShapeConnections.endAt(shape, side, width, height).takeIf { (it.at - at).getDistance() <= SNAP * d }
        }
        val a = end(from); val b = end(to)
        if (a == null && b == null) return null
        if ((from - to).getDistance() < 12f * d) return null
        return draw(look(), style, a ?: ShapeConnections.End(from), b ?: ShapeConnections.End(to))
    }

    // ---- Taps ----

    /** The connector or shape under a tap (page pixels): a line within reach first, else the smallest shape around it. */
    fun hit(at: Offset): InkStroke? {
        val reach = 12f * d
        val here = near(at, reach + view.strokeIndex.widest(view.strokes) * unit).filter { it.engine == "shape-v1" && view.editable(it.layerId) }
        here.lastOrNull { s -> ShapeConnections.isConnector(s) && touches(ShapeConnections.parts(s), at, reach) }?.let { return it }
        here.lastOrNull { s -> !ShapeConnections.isShape(s, width, height) && !ShapeConnections.isConnector(s) && touches(listOf(s), at, reach) }?.let { return it }
        return ShapeConnections.shapeAt(here, at, reach / 2f, width, height)
    }

    /** Whether [at] is on the line of the connector [c] or on the words written on it. */
    fun holds(c: InkStroke, at: Offset) = touches(ShapeConnections.parts(c), at, 14f * d) ||
        (view.texts.isNotEmpty() && view.links(emptySet()).labelsOf(c).any { view.textBox(it).inflate(8f * d).contains(at) })

    private fun touches(lines: List<InkStroke>, at: Offset, reach: Float) = lines.any { s ->
        ShapeConnections.nearest(s.points.map { Offset(it.x * width, it.y * height) }, at).second <= reach + s.width * unit / 2f
    }

    // ---- What comes next ----

    /** Adds a shape on [side] of [id], like it and joined to it by an arrow; [kind] null repeats the same shape. False when the page has no room. */
    fun addNext(id: String, side: ShapeSide, kind: ShapeKind?, words: String): Boolean {
        val source = view.strokes.firstOrNull { it.id == id && view.editable(it.layerId) } ?: return false
        val box = ShapeConnections.box(source, width, height)
        val far = 4f * maxOf(box.width, box.height)
        val others = near(box.center, far).filter { it.id != id && ShapeConnections.isShape(it, width, height) }.map { ShapeConnections.box(it, width, height) }
            // A frame drawn around the source is no obstacle.
            .filterNot { it.contains(box.topLeft) && it.contains(Offset(box.right - .1f, box.bottom - .1f)) }
        val place = ShapeConnections.nextBox(box, side, others, width, height, view.infiniteCanvas) ?: return false
        val points = if (kind == null) {
            val dx = (place.left - box.left) / width; val dy = (place.top - box.top) / height
            source.points.map { it.copy(x = it.x + dx, y = it.y + dy) }
        } else centredShape(kind, place, width, height)
        val next = source.copy(id = newId(), points = points, tags = emptyList(), filled = source.filled && (kind == null || kind.closed))
        val from = ShapeConnections.endAt(source, side, width, height)
        val arrow = draw(newConnector(source), defaultStyle, from, ShapeConnections.endAt(next, side.opposite, width, height))
        val text = words.trim().takeIf { it.isNotEmpty() }?.let { written(next, null, it, null, null) }
        view.changePage(view.strokes + arrow + next, if (text == null) view.texts else view.texts + text, setOf(next.id))
        view.publishPage(text != null)
        view.reveal(place)
        return true
    }

    // ---- Words ----

    /** The words already on the connector or shape [id]. */
    fun wordsOf(id: String): InkText? {
        val stroke = view.strokes.firstOrNull { it.id == id } ?: return null
        return view.links(emptySet()).let { if (ShapeConnections.isConnector(stroke)) it.labelsOf(stroke) else it.wordsIn(stroke) }.lastOrNull()
    }

    /** Writes [words] on the connector or centred in the shape [id], in place of what it said; empty takes them off. */
    fun write(id: String, words: String, size: Float, colour: Int?) {
        val stroke = view.strokes.firstOrNull { it.id == id && view.editable(it.layerId) } ?: return
        val old = wordsOf(id)
        val rest = view.texts.filterNot { it.id == old?.id }
        val text = words.trim().takeIf { it.isNotEmpty() }?.let { written(stroke, old, it, size, colour) }
        view.changePage(view.strokes, rest + listOfNotNull(text), setOf(id))
        redraw(id)
        view.publishPage(true)
    }

    private fun written(on: InkStroke, old: InkText?, words: String, size: Float?, colour: Int?): InkText {
        val style = ShapeConnections.style(on)
        val box = ShapeConnections.box(on, width, height)
        val center = if (style == null) box.center else old?.let { view.textBox(it).center } ?: ShapeConnections.route(style, holding(on, true), holding(on, false), unit, ShapeConnections.bends(on, width, height))
            .let { ShapeConnections.at(it, ShapeConnections.length(it) / 2f) }
        val base = (old ?: InkText(text = words, layerId = on.layerId, alignment = "Center", size = DEFAULT_SIZE, color = inkOn(on))).copy(text = words)
        val sized = base.copy(size = size ?: base.size, color = colour ?: base.color)
        val room = if (style == null) (box.width / width * .84f).coerceAtLeast(.03f) else .3f
        val fitted = HandwritingLayout.fit(sized, room)
        return fitted.centredAt(center, view.textBox(fitted), width, height)
    }

    /** Words take the border's colour, or on a filled shape black or white, whichever is read best. */
    fun inkOn(stroke: InkStroke): Int = if (stroke.filled && !ShapeConnections.isConnector(stroke)) {
        if (androidx.core.graphics.ColorUtils.calculateLuminance((stroke.fillColor ?: stroke.color) or (0xFF shl 24)) > .4) DEFAULT_INK else Color.WHITE
    } else stroke.color or (0xFF shl 24)

    // ---- Look ----

    /** Changes how the connector [id] is drawn. */
    fun restyle(id: String, style: ConnectorStyle, change: (InkStroke) -> InkStroke = { it }) {
        val stroke = view.strokes.firstOrNull { it.id == id && view.editable(it.layerId) } ?: return
        if (!ShapeConnections.isConnector(stroke)) return
        val drawn = view.links(emptySet()).redraw(change(stroke), style)
        view.changePage(view.strokes.map { if (it.id == id) drawn else it }, view.texts, setOf(id)); view.publishPage(false)
    }

    /** Whether the runs of [stroke] were moved by hand. */
    fun bent(stroke: InkStroke) = ShapeConnections.bends(stroke, width, height).isNotEmpty()

    /** Lets the connector [id] find its own way again. */
    fun straighten(id: String) {
        val stroke = view.strokes.firstOrNull { it.id == id && view.editable(it.layerId) } ?: return
        val texts = view.texts
        val (all, words) = replaced(stroke, draw(stroke, ShapeConnections.style(stroke) ?: return, holding(stroke, true), holding(stroke, false)), view.strokes, texts)
        view.changePage(all, words, setOf(id)); view.publishPage(words !== texts)
    }

    /**
     * [after] with the lines under changed words redrawn: writing, moving or deleting words from [before] opens or
     * closes the gap they need.
     */
    fun relabelled(before: NotebookPage, after: NotebookPage): NotebookPage {
        if (before.texts === after.texts || before.id != after.id || view.width == 0) return after
        val old = before.texts.toSet(); val new = after.texts.toSet()
        val changed = (before.texts.filter { it !in new } + after.texts.filter { it !in old }).filter { it.kind == "plain" }.map { view.textBox(it).inflate(8f * unit) }
        if (changed.isEmpty() || after.strokes.none { it.variant.startsWith("connector:") }) return after
        val links by lazy { view.links(emptySet(), after.strokes, after.texts) }
        var any = false
        val strokes = after.strokes.map { s ->
            val style = ShapeConnections.style(s) ?: return@map s
            if (changed.none { it.overlaps(ShapeConnections.box(s, width, height).inflate(1f)) }) return@map s
            links.redraw(s, style).let { if (it == s) s else { any = true; it } }
        }
        return if (any) after.copy(strokes = strokes) else after
    }

    // ---- Drawing ----

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BLUE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The buttons, or the ends and runs of the selected connector. */
    fun drawHandles(canvas: Canvas) {
        connector()?.let { c ->
            for (p in listOf(ShapeConnections.start(c, width, height), ShapeConnections.end(c, width, height))) dot(canvas, p, 7f, false)
            for ((_, p) in runHandles(c)) dot(canvas, p, 5f, true)
            return
        }
        for ((side, p) in buttons()) {
            line.strokeWidth = 1.5f * d
            fill.color = Color.WHITE; canvas.drawCircle(p.x, p.y, 13f * d, fill)
            line.color = BLUE; canvas.drawCircle(p.x, p.y, 13f * d, line)
            line.strokeWidth = 2f * d
            val u = 4f * d
            canvas.drawPath(Path().apply {
                moveTo(p.x - side.dx * u * .5f - side.dy * u, p.y - side.dy * u * .5f - side.dx * u)
                lineTo(p.x + side.dx * u * .6f, p.y + side.dy * u * .6f)
                lineTo(p.x - side.dx * u * .5f + side.dy * u, p.y - side.dy * u * .5f + side.dx * u)
            }, line)
        }
    }

    /** The connector as it would be let go now, and the shape it would hold with its connection points. */
    fun drawDrag(canvas: Canvas) {
        val current = drag?.takeIf { it.started } ?: return
        val (stroke, target) = outcome(current) ?: return
        target?.let { drawTarget(canvas, it, current.at) }
        if (current.connector == null) NotebookRenderer.drawStroke(canvas, stroke, width, height)
        if (target == null && current.run < 0) dot(canvas, current.at, 6f, false)
    }

    /** While a line of the Shapes tool is drawn: the shape its end would take. */
    fun drawTargetAt(canvas: Canvas, kind: ShapeKind, at: Offset) {
        if (kind in LINES) target(at, null)?.let { drawTarget(canvas, it, at) }
    }

    private fun drawTarget(canvas: Canvas, shape: InkStroke, at: Offset) {
        val box = ShapeConnections.box(shape, width, height).inflate(4f * d)
        fill.color = Color.argb(28, 55, 108, 177)
        val r = RectF(box.left, box.top, box.right, box.bottom)
        canvas.drawRoundRect(r, 6f * d, 6f * d, fill)
        line.color = BLUE; line.strokeWidth = 2f * d; canvas.drawRoundRect(r, 6f * d, 6f * d, line)
        val nearest = ShapeConnections.nearestSide(shape, at, width, height)
        for (side in ShapeSide.entries) dot(canvas, ShapeConnections.node(shape, side, width, height), if (side == nearest) 9f else 5f, side == nearest)
    }

    private fun dot(canvas: Canvas, p: Offset, radius: Float, on: Boolean) {
        fill.color = if (on) BLUE else Color.WHITE
        canvas.drawCircle(p.x, p.y, radius * d, fill)
        line.color = if (on) Color.WHITE else BLUE; line.strokeWidth = 2f * d
        canvas.drawCircle(p.x, p.y, radius * d, line)
    }

    companion object {
        const val BUTTON_AWAY = 40f
        const val DEFAULT_SIZE = 14f
        private const val DEFAULT_STYLE = "connectorStyle"
        private const val RUN_MIN = 28f
        private const val DRAG_SLOP = 8f
        private const val REACH = 16f
        private const val SNAP = 28f
        private val BLUE = Color.rgb(55, 108, 177)
        private const val DEFAULT_INK = 0xFF252525.toInt()

        private val LINES = mapOf(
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
    }
}

/** The points of [kind] inside [place] (pixels). Those with a fixed proportion (square, circle) go to its middle, not its corner. */
internal fun centredShape(kind: ShapeKind, place: Rect, width: Float, height: Float): List<InkPoint> {
    val points = ShapeGeometry.coded(kind, Offset(place.left / width, place.top / height), Offset(place.right / width, place.bottom / height), width, height, unbounded = true)
    if (points.isEmpty()) return emptyList()
    val dx = place.center.x / width - (points.minOf { it.first.x } + points.maxOf { it.first.x }) / 2f
    val dy = place.center.y / height - (points.minOf { it.first.y } + points.maxOf { it.first.y }) / 2f
    return points.map { (p, code) -> InkPoint(p.x + dx, p.y + dy, code) }
}
