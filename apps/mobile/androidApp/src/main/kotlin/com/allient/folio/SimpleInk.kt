package com.allient.folio

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/**
 * Ink that is small on the screen (a big canvas zoomed out): one plain line along the stroke's points, leaving out the
 * ones too close together to tell apart, so letters keep their shape at a fraction of the cost. It was a line through
 * start, middle and end, which turned handwriting into dashes (issue #33). Main thread only.
 */
internal object SimpleInk {
    /** Points nearer than this many screen pixels (half of it just after a zoom step) to the last one are left out. */
    private const val STEP = 2f
    /** The thinnest line, in screen pixels, so ink stays visible far out. */
    private const val MIN_WIDTH = .35f
    private const val MAX_LINES = 20_000

    private class Line(val source: InkStroke, val pageWidth: Float, val pageHeight: Float, val step: Float, val path: Path, val width: Float)
    // Walking every point of thousands of strokes on each frame of a zoom cost more than drawing them, so lines are kept.
    private val lines = LruCache<String, Line>(MAX_LINES)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    /** Draws [stroke] on a page [width] × [height] shown at [scale]. Shapes, fills and stamps are drawn as they are. */
    fun draw(canvas: Canvas, stroke: InkStroke, width: Float, height: Float, scale: Float) {
        if (stroke.points.isEmpty()) return
        if (stroke.filled || SolidPen.isCoded(stroke) || !JetpackInkEngine.supports(stroke.engine)) {
            NotebookRenderer.drawStroke(canvas, stroke, width, height, viewportZoom = scale); return
        }
        val zoom = scale.coerceAtLeast(.001f)
        // In powers of two, so a line serves a range of zooms.
        val step = 2f.pow(floor(log2(STEP / zoom)))
        val line = lines[stroke.id]?.takeIf { it.source === stroke && it.step == step && it.pageWidth == width && it.pageHeight == height }
            ?: Line(stroke, width, height, step, path(stroke, width, height, step), JetpackInkEngine.averageWidth(stroke) * width / 600f).also { lines.put(stroke.id, it) }
        paint.color = stroke.color
        // As wide as the full shape would be, so ink does not turn bolder where it is drawn simply.
        paint.strokeWidth = maxOf(line.width, MIN_WIDTH / zoom)
        canvas.drawPath(line.path, paint)
    }

    private fun path(stroke: InkStroke, width: Float, height: Float, step: Float) = Path().apply {
        val points = stroke.points
        var x = points[0].x * width; var y = points[0].y * height
        moveTo(x, y)
        for (i in 1 until points.size) {
            val nextX = points[i].x * width; val nextY = points[i].y * height
            if (i < points.lastIndex && abs(nextX - x) < step && abs(nextY - y) < step) continue
            lineTo(nextX, nextY); x = nextX; y = nextY
        }
        // A dot is a line of no length, which only a round end makes visible.
        if (points.size == 1) lineTo(x, y)
    }
}
