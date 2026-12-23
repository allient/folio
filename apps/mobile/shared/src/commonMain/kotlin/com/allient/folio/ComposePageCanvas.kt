package com.allient.folio

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin

/** [PageCanvas] over a Compose canvas. Compose has no common text call, so the platform draws [text]. */
class ComposePageCanvas(private val canvas: Canvas, private val text: (String, Float, Float, PagePaint) -> Unit) : PageCanvas {
    private val native = Paint()

    private fun PagePaint.compose(): Paint {
        native.color = Color(color)
        native.style = if (style == PaintStyle.FILL) PaintingStyle.Fill else PaintingStyle.Stroke
        native.strokeWidth = strokeWidth
        native.strokeCap = if (strokeCap == PaintCap.ROUND) StrokeCap.Round else StrokeCap.Butt
        native.strokeJoin = if (strokeJoin == PaintJoin.ROUND) StrokeJoin.Round else StrokeJoin.Miter
        native.pathEffect = dash?.let { PathEffect.dashPathEffect(it, 0f) }
        return native
    }

    private fun PagePath.compose() = Path().also { path ->
        for (step in steps) when (step) {
            is PathStep.Move -> path.moveTo(step.x, step.y)
            is PathStep.Line -> path.lineTo(step.x, step.y)
            is PathStep.Quad -> path.quadraticTo(step.x1, step.y1, step.x2, step.y2)
            is PathStep.Cubic -> path.cubicTo(step.x1, step.y1, step.x2, step.y2, step.x3, step.y3)
            is PathStep.RoundRect -> path.addRoundRect(RoundRect(Rect(step.left, step.top, step.right, step.bottom), CornerRadius(step.rx, step.ry)))
            PathStep.Close -> path.close()
        }
    }

    // Android draws a line with the stroke width whatever the style says.
    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: PagePaint) =
        canvas.drawLine(androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), paint.compose().apply { style = PaintingStyle.Stroke })
    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) = canvas.drawRect(left, top, right, bottom, paint.compose())
    override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: PagePaint) =
        canvas.drawRoundRect(left, top, right, bottom, rx, ry, paint.compose())
    override fun drawCircle(x: Float, y: Float, radius: Float, paint: PagePaint) = canvas.drawCircle(androidx.compose.ui.geometry.Offset(x, y), radius, paint.compose())
    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) = canvas.drawOval(left, top, right, bottom, paint.compose())
    override fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: PagePaint) =
        canvas.drawArc(left, top, right, bottom, startAngle, sweepAngle, useCenter, paint.compose())
    override fun drawPath(path: PagePath, paint: PagePaint) = canvas.drawPath(path.compose(), paint.compose())
    override fun drawText(text: String, x: Float, y: Float, paint: PagePaint) = text(text, x, y, paint)
    override fun save() = canvas.save()
    override fun restore() = canvas.restore()
    override fun translate(dx: Float, dy: Float) = canvas.translate(dx, dy)
    override fun rotate(degrees: Float) = canvas.rotate(degrees)
    override fun scale(sx: Float, sy: Float) = canvas.scale(sx, sy)
    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) = canvas.clipRect(left, top, right, bottom)
    override fun clipPath(path: PagePath) = canvas.clipPath(path.compose())
}

/** A page's paper colour and template on a Compose canvas of [w] x [h] pixels. Infinite canvas patterns are not templates. */
fun ComposePageCanvas.drawPaper(template: String, paperColor: String, w: Float, h: Float) {
    drawRect(0f, 0f, w, h, PagePaint().apply { color = PagePaper.argb(paperColor) })
    if (!template.startsWith("inf-")) drawPageTemplate(this, template, w, h, paperColor)
}
