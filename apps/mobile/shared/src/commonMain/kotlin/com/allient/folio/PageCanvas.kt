package com.allient.folio

/**
 * The few drawing calls page templates need, so the same template code paints on every platform. The names follow
 * android.graphics on purpose: Android forwards each call unchanged, which keeps the pages it drew before.
 */
interface PageCanvas {
    fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: PagePaint)
    fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint)
    fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: PagePaint)
    fun drawCircle(x: Float, y: Float, radius: Float, paint: PagePaint)
    fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint)
    fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: PagePaint)
    fun drawPath(path: PagePath, paint: PagePaint)
    /** [y] is the baseline; [x] is where [PagePaint.textAlign] says. */
    fun drawText(text: String, x: Float, y: Float, paint: PagePaint)
    fun save()
    fun restore()
    fun translate(dx: Float, dy: Float)
    fun rotate(degrees: Float)
    fun scale(sx: Float, sy: Float)
    fun clipRect(left: Float, top: Float, right: Float, bottom: Float)
    fun clipPath(path: PagePath)
}

internal inline fun PageCanvas.withClip(left: Float, top: Float, right: Float, bottom: Float, block: () -> Unit) {
    save(); clipRect(left, top, right, bottom); block(); restore()
}
internal inline fun PageCanvas.withClip(path: PagePath, block: () -> Unit) { save(); clipPath(path); block(); restore() }

enum class PaintStyle { FILL, STROKE }
enum class PaintCap { BUTT, ROUND }
enum class PaintJoin { MITER, ROUND }
enum class PaintAlign { LEFT, CENTER }

/** Colours are 0xAARRGGBB. */
class PagePaint {
    var color: Int = 0xFF000000.toInt()
    var style = PaintStyle.FILL
    var strokeWidth = 0f
    var strokeCap = PaintCap.BUTT
    var strokeJoin = PaintJoin.MITER
    var textSize = 12f
    var textAlign = PaintAlign.LEFT
    var isFakeBoldText = false
    /** Lengths of the dashes and gaps, or null for a solid line. */
    var dash: FloatArray? = null
}

sealed interface PathStep {
    data class Move(val x: Float, val y: Float) : PathStep
    data class Line(val x: Float, val y: Float) : PathStep
    data class Quad(val x1: Float, val y1: Float, val x2: Float, val y2: Float) : PathStep
    data class Cubic(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x3: Float, val y3: Float) : PathStep
    data class RoundRect(val left: Float, val top: Float, val right: Float, val bottom: Float, val rx: Float, val ry: Float) : PathStep
    data object Close : PathStep
}

class PagePath {
    private val list = mutableListOf<PathStep>()
    val steps: List<PathStep> get() = list
    fun moveTo(x: Float, y: Float) { list += PathStep.Move(x, y) }
    fun lineTo(x: Float, y: Float) { list += PathStep.Line(x, y) }
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { list += PathStep.Quad(x1, y1, x2, y2) }
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { list += PathStep.Cubic(x1, y1, x2, y2, x3, y3) }
    fun addRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float) { list += PathStep.RoundRect(left, top, right, bottom, rx, ry) }
    fun close() { list += PathStep.Close }
    fun reset() { list.clear() }
}

internal class PageRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal object Argb {
    val WHITE = 0xFFFFFFFF.toInt()
    fun rgb(r: Int, g: Int, b: Int) = argb(255, r, g, b)
    fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    fun alpha(c: Int) = c ushr 24
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
}
