package com.allient.folio

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path

/** [PageCanvas] over an Android canvas. */
internal class AndroidPageCanvas(private val canvas: Canvas) : PageCanvas {
    private val native = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun PagePaint.android(): Paint {
        native.color = color
        native.style = if (style == PaintStyle.FILL) Paint.Style.FILL else Paint.Style.STROKE
        native.strokeWidth = strokeWidth
        native.strokeCap = if (strokeCap == PaintCap.ROUND) Paint.Cap.ROUND else Paint.Cap.BUTT
        native.strokeJoin = if (strokeJoin == PaintJoin.ROUND) Paint.Join.ROUND else Paint.Join.MITER
        native.textSize = textSize
        native.textAlign = if (textAlign == PaintAlign.CENTER) Paint.Align.CENTER else Paint.Align.LEFT
        native.isFakeBoldText = isFakeBoldText
        native.pathEffect = dash?.let { DashPathEffect(it, 0f) }
        return native
    }

    private fun PagePath.android() = Path().also { path ->
        for (step in steps) when (step) {
            is PathStep.Move -> path.moveTo(step.x, step.y)
            is PathStep.Line -> path.lineTo(step.x, step.y)
            is PathStep.Quad -> path.quadTo(step.x1, step.y1, step.x2, step.y2)
            is PathStep.Cubic -> path.cubicTo(step.x1, step.y1, step.x2, step.y2, step.x3, step.y3)
            is PathStep.RoundRect -> path.addRoundRect(step.left, step.top, step.right, step.bottom, step.rx, step.ry, Path.Direction.CW)
            PathStep.Close -> path.close()
        }
    }

    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: PagePaint) = canvas.drawLine(x1, y1, x2, y2, paint.android())
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) = canvas.drawRect(left, top, right, bottom, paint.android())
    override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: PagePaint) =
        canvas.drawRoundRect(left, top, right, bottom, rx, ry, paint.android())
    override fun drawCircle(x: Float, y: Float, radius: Float, paint: PagePaint) = canvas.drawCircle(x, y, radius, paint.android())
    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) = canvas.drawOval(left, top, right, bottom, paint.android())
    override fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: PagePaint) =
        canvas.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint.android())
    override fun drawPath(path: PagePath, paint: PagePaint) = canvas.drawPath(path.android(), paint.android())
    override fun drawText(text: String, x: Float, y: Float, paint: PagePaint) = canvas.drawText(text, x, y, paint.android())
    override fun save() { canvas.save() }
    override fun restore() = canvas.restore()
    override fun translate(dx: Float, dy: Float) = canvas.translate(dx, dy)
    override fun rotate(degrees: Float) = canvas.rotate(degrees)
    override fun scale(sx: Float, sy: Float) = canvas.scale(sx, sy)
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) { canvas.clipRect(left, top, right, bottom) }
    override fun clipPath(path: PagePath) { canvas.clipPath(path.android()) }
}
