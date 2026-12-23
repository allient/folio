package com.allient.folio

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.compose.ui.geometry.Offset
import java.util.UUID
import kotlin.math.ceil

/** Boolean vector subtraction retains holes in solid shapes, including in PDF/PNG exports. */
internal object FilledInkEraser {
    const val FORMAT = "fill-cut-v1"

    fun intersectsPolygon(stroke: InkStroke, polygon: List<Offset>): Boolean {
        fun path(points: List<Offset>) = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }; close()
        }
        if (stroke.points.isEmpty() || polygon.size < 3) return false
        val intersection = Path()
        return intersection.op(path(stroke.points.map { Offset(it.x * 600f, it.y * 960f) }),
            path(polygon.map { Offset(it.x * 600f, it.y * 960f) }), Path.Op.INTERSECT) && !intersection.isEmpty
    }

    /**
     * What is left of a filled [stroke] after erasing. A cut shape is painted in one colour, so a shape whose border
     * differs from its fill becomes two: the fill (keeping the id) and, on top, the border. Empty when all of it goes.
     */
    fun cut(stroke: InkStroke, from: Offset, to: Offset, radius: Float, width: Float, height: Float,
            wholeStroke: Boolean): List<InkStroke> {
        if (SolidPen.isCoded(stroke)) return cutCoded(stroke, from, to, radius, width, height, wholeStroke)
        val whole = erase(stroke, from, to, radius, width, height, wholeStroke)
        val fill = stroke.fillColor
        val twoColours = stroke.engine != FORMAT && fill != null && fill != stroke.color && stroke.color ushr 24 != 0
        if (!twoColours || fill == null || whole === stroke || whole == null) return listOfNotNull(whole)
        // The fill reaches the shape's centre line; the border is that line drawn at its width.
        val inside = erase(stroke.copy(engine = FORMAT, color = fill), from, to, radius, width, height, false)
        val line = outline(stroke, width, height)
        val ring = Path().also { strokePaint(stroke.width * width / 600f).getFillPath(line, it) }
        val eraser = eraserPath(from, to, radius)
        val rest = Path()
        if (!rest.op(ring, eraser, Path.Op.DIFFERENCE)) return listOf(whole)
        val border = points(rest, width, height)?.let { stroke.copy(points = it, engine = FORMAT, fillColor = null,
            id = if (inside == null) stroke.id else UUID.randomUUID().toString()) }
        return listOfNotNull(inside, border)
    }

    /** [cut] for a 3D solid or a stamp, whose points are several lines: joining them all would paint what lies between them. */
    private fun cutCoded(stroke: InkStroke, from: Offset, to: Offset, radius: Float, width: Float, height: Float,
                         wholeStroke: Boolean): List<InkStroke> {
        fun Path.add(points: List<InkPoint>) {
            moveTo(points[0].x * width, points[0].y * height)
            for (i in 1 until points.size) lineTo(points[i].x * width, points[i].y * height)
        }
        val fill = Path().apply { SolidPen.fills(stroke.points).forEach { add(it); close() } }
        val thickness = stroke.width * width / 600f
        val ink = Path()
        if (stroke.color ushr 24 != 0) for ((hidden, lines) in SolidPen.lines(stroke.points).groupBy { it[1].pressure == SolidPen.HIDDEN }) {
            val paint = strokePaint(thickness).apply {
                if (hidden) pathEffect = android.graphics.DashPathEffect(floatArrayOf(thickness.coerceAtLeast(1f) * 3f, thickness.coerceAtLeast(1f) * 3f), 0f)
            }
            val drawn = Path(); paint.getFillPath(Path().apply { lines.forEach { add(it) } }, drawn)
            ink.op(drawn, Path.Op.UNION)
        }
        val eraser = eraserPath(from, to, radius)
        fun touched(path: Path) = Path().let { it.op(path, eraser, Path.Op.INTERSECT) && !it.isEmpty }
        if (!touched(fill) && !touched(ink)) return listOf(stroke)
        if (wholeStroke) return emptyList()
        fun rest(path: Path, color: Int) = Path().takeIf { it.op(path, eraser, Path.Op.DIFFERENCE) }?.let { points(it, width, height) }
            ?.let { stroke.copy(points = it, engine = FORMAT, color = color, fillColor = null, lineStyle = "solid") }
        val inside = rest(fill, stroke.fillColor ?: stroke.color)
        val border = rest(ink, stroke.color)?.let { if (inside == null) it else it.copy(id = UUID.randomUUID().toString()) }
        return listOfNotNull(inside, border)
    }

    private fun outline(stroke: InkStroke, width: Float, height: Float) = Path().apply {
        moveTo(stroke.points.first().x * width, stroke.points.first().y * height)
        stroke.points.drop(1).forEach { lineTo(it.x * width, it.y * height) }
        close()
    }

    private fun strokePaint(thickness: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = thickness
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }

    private fun eraserPath(from: Offset, to: Offset, radius: Float) = Path().also { eraser ->
        if ((to - from).getDistance() < .001f) eraser.addCircle(from.x, from.y, radius, Path.Direction.CW)
        else strokePaint(radius * 2).getFillPath(Path().apply { moveTo(from.x, from.y); lineTo(to.x, to.y) }, eraser)
    }

    /** [path], drawn on a page [width] × [height] pixels, as the polygon a stroke stores. */
    internal fun polygon(path: Path, width: Float, height: Float): List<InkPoint>? = points(path, width, height)

    /** [path] as the polygon a stroke stores, or null when nothing is left of it. */
    private fun points(path: Path, width: Float, height: Float): List<InkPoint>? {
        if (path.isEmpty) return null
        val measure = PathMeasure(path, true)
        val contours = mutableListOf<List<InkPoint>>()
        val position = FloatArray(2)
        do {
            if (measure.length <= 0) continue
            val count = ceil(measure.length / (width / 600f).coerceAtLeast(.5f)).toInt().coerceIn(3, 8192)
            contours += (0..count).map { index ->
                measure.getPosTan(measure.length * index / count, position, null)
                InkPoint(position[0] / width, position[1] / height, 1f)
            }
        } while (measure.nextContour())
        if (contours.isEmpty()) return null
        // Closed contours share zero-area bridges. The polygon is filled by winding, so a hole must run against the
        // outline around it; path operations don't promise that, so each contour's direction follows its nesting.
        val wound = contours.mapIndexed { index, contour ->
            val depth = contours.indices.count { it != index && inside(contour.first(), contours[it]) }
            if ((signedArea(contour) > 0f) == (depth % 2 == 0)) contour else contour.asReversed()
        }
        return buildList {
            val anchor = wound.first().first()
            for (contour in wound) {
                add(contour.first()); addAll(contour.drop(1)); add(contour.first()); add(anchor)
            }
        }
    }

    private fun signedArea(contour: List<InkPoint>) =
        contour.indices.sumOf { i -> val a = contour[i]; val b = contour[(i + 1) % contour.size]; (a.x * b.y - b.x * a.y).toDouble() }.toFloat()

    private fun inside(point: InkPoint, contour: List<InkPoint>): Boolean {
        var inside = false
        var previous = contour.last()
        for (current in contour) {
            if ((current.y > point.y) != (previous.y > point.y) &&
                point.x < (previous.x - current.x) * (point.y - current.y) / (previous.y - current.y) + current.x) inside = !inside
            previous = current
        }
        return inside
    }

    fun erase(stroke: InkStroke, from: Offset, to: Offset, radius: Float, width: Float, height: Float,
              wholeStroke: Boolean): InkStroke? {
        if (stroke.points.isEmpty()) return stroke
        val original = outline(stroke, width, height)
        if (stroke.engine != FORMAT) {
            val edge = Path()
            strokePaint(stroke.width * width / 600f).getFillPath(original, edge)
            original.op(edge, Path.Op.UNION)
        }
        val eraser = eraserPath(from, to, radius)
        val intersection = Path()
        if (!intersection.op(original, eraser, Path.Op.INTERSECT) || intersection.isEmpty) return stroke
        if (wholeStroke) return null
        val remainder = Path()
        if (!remainder.op(original, eraser, Path.Op.DIFFERENCE)) return stroke
        if (remainder.isEmpty) return null
        val points = points(remainder, width, height) ?: return null
        return stroke.copy(points = points, engine = FORMAT)
    }
}
