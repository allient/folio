package com.allient.folio.desktop

import com.allient.folio.PageCanvas
import com.allient.folio.PagePaint
import com.allient.folio.PagePath
import com.allient.folio.PaintAlign
import com.allient.folio.PaintCap
import com.allient.folio.PaintJoin
import com.allient.folio.PaintStyle
import com.allient.folio.PathStep
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect

/** Page templates straight on Skia. Compose's own canvas exists only while a window is open; pages are also drawn without one. */
internal class SkiaPageCanvas(private val canvas: Canvas) : PageCanvas {
    private val paint = Paint()

    private fun PagePaint.skia() = paint.also {
        it.reset(); it.isAntiAlias = true
        it.color = color
        it.mode = if (style == PaintStyle.FILL) PaintMode.FILL else PaintMode.STROKE
        it.strokeWidth = strokeWidth
        it.strokeCap = if (strokeCap == PaintCap.ROUND) PaintStrokeCap.ROUND else PaintStrokeCap.BUTT
        it.strokeJoin = if (strokeJoin == PaintJoin.ROUND) PaintStrokeJoin.ROUND else PaintStrokeJoin.MITER
        it.pathEffect = dash?.let { lengths -> PathEffect.makeDash(lengths, 0f) }
    }

    private fun PagePath.skia() = PathBuilder().also { path ->
        for (step in steps) when (step) {
            is PathStep.Move -> path.moveTo(step.x, step.y)
            is PathStep.Line -> path.lineTo(step.x, step.y)
            is PathStep.Quad -> path.quadTo(step.x1, step.y1, step.x2, step.y2)
            is PathStep.Cubic -> path.cubicTo(step.x1, step.y1, step.x2, step.y2, step.x3, step.y3)
            is PathStep.RoundRect -> path.addRRect(RRect.makeLTRB(step.left, step.top, step.right, step.bottom, step.rx, step.ry))
            PathStep.Close -> path.closePath()
        }
    }.detach()

    // Rect(…) rather than makeLTRB, which refuses a box whose sides are swapped.
    private fun box(left: Float, top: Float, right: Float, bottom: Float) = Rect(minOf(left, right), minOf(top, bottom), maxOf(left, right), maxOf(top, bottom))

    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: PagePaint) { canvas.drawLine(x1, y1, x2, y2, paint.skia().apply { mode = PaintMode.STROKE }) }
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) { canvas.drawRect(box(left, top, right, bottom), paint.skia()) }
    override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: PagePaint) {
        val b = box(left, top, right, bottom)
        canvas.drawRRect(RRect.makeLTRB(b.left, b.top, b.right, b.bottom, rx, ry), paint.skia())
    }
    override fun drawCircle(x: Float, y: Float, radius: Float, paint: PagePaint) { canvas.drawCircle(x, y, radius, paint.skia()) }
    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) { canvas.drawOval(box(left, top, right, bottom), paint.skia()) }
    override fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: PagePaint) {
        canvas.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint.skia())
    }
    override fun drawPath(path: PagePath, paint: PagePaint) { canvas.drawPath(path.skia(), paint.skia()) }
    override fun drawText(text: String, x: Float, y: Float, paint: PagePaint) {
        val line = Fonts.line(text, Fonts.font(null, paint.textSize).apply { isEmboldened = paint.isFakeBoldText })
        canvas.drawTextLine(line, if (paint.textAlign == PaintAlign.CENTER) x - line.width / 2f else x, y, paint.skia())
    }
    override fun save() { canvas.save() }
    override fun restore() { canvas.restore() }
    override fun translate(dx: Float, dy: Float) { canvas.translate(dx, dy) }
    override fun rotate(degrees: Float) { canvas.rotate(degrees) }
    override fun scale(sx: Float, sy: Float) { canvas.scale(sx, sy) }
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) { canvas.clipRect(box(left, top, right, bottom)) }
    override fun clipPath(path: PagePath) { canvas.clipPath(path.skia()) }
}
