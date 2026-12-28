package com.allient.folio

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

/** The small tools the cover drawings are made with, on a sheet [W] units wide and [H] tall. */
internal object CoverTools {
    const val W = 100f
    const val H = 100f * NotebookCovers.SHAPE

    fun c(rgb: Long) = Color(0xFF000000 or rgb)
    fun DrawScope.fill(color: Color) = drawRect(color, Offset.Zero, Size(W, H))
    fun DrawScope.sky(top: Color, middle: Color, bottom: Color = middle) = drawRect(Brush.verticalGradient(listOf(top, middle, bottom), 0f, H), Offset.Zero, Size(W, H))
    fun DrawScope.dot(color: Color, x: Float, y: Float, r: Float) = drawCircle(color, r, Offset(x, y))
    fun DrawScope.ring(color: Color, x: Float, y: Float, r: Float, width: Float) = drawCircle(color, r, Offset(x, y), style = Stroke(width))
    fun DrawScope.oval(color: Color, x: Float, y: Float, rx: Float, ry: Float) = drawOval(color, Offset(x - rx, y - ry), Size(rx * 2, ry * 2))
    fun DrawScope.box(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float = 0f) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))
    fun DrawScope.frame(color: Color, x: Float, y: Float, w: Float, h: Float, width: Float, r: Float = 0f) = drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r), Stroke(width))
    fun DrawScope.line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, width: Float) = drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)
    fun DrawScope.shape(color: Color, build: Path.() -> Unit) = drawPath(Path().apply(build), color)
    fun DrawScope.stroke(color: Color, width: Float, build: Path.() -> Unit) = drawPath(Path().apply(build), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    /** Draws around its own middle, put at ([x], [y]), [k] times as big and turned. */
    fun DrawScope.at(x: Float, y: Float, k: Float = 1f, turn: Float = 0f, content: DrawScope.() -> Unit) =
        translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) { content() } } }

    /** The same scatter every time, so a cover never changes between two drawings. */
    class Scatter(private var state: Int) {
        fun next(): Float { state = state * 1103515245 + 12345; return ((state ushr 16) and 0x7FFF) / 32767f }
        fun between(a: Float, b: Float) = a + (b - a) * next()
    }
}
