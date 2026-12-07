package com.allient.folio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The page templates added with the New note sheet, drawn from lines and boxes only: no printed words, so nothing here
 * needs translating and nothing depends on a font. [draw] is called by [NotebookRenderer] for ids it does not draw
 * itself and returns false for an unknown id, which then falls back to plain ruled paper (as old versions do for these).
 * Every shape is derived from the page's width and height, so it fits tall pages, wide pages and small thumbnails.
 */
internal object PaperTemplates {
    val ids = setOf(
        "cornell-square", "reading-journal", "error-book", "class-schedule", "yearly", "task-planner", "time-matrix",
        "legal-ruled", "essay", "field-grid", "four-line", "meeting-minutes", "swot", "guitar-tab",
        "court-football", "court-basketball", "court-tennis",
    )

    /** [paint] is the renderer's paint, set to the rule colour and width; [rule] is that colour. */
    fun draw(canvas: Canvas, template: String, w: Float, h: Float, dark: Boolean, paint: Paint, rule: Int, paper: String = ""): Boolean {
        if (template !in ids) return false
        val pen = Pen(canvas, w, h, dark, paint, rule, paper)
        pen.run {
            when (template) {
                "cornell-square" -> cornellSquare()
                "reading-journal" -> readingJournal()
                "error-book" -> errorBook()
                "class-schedule" -> classSchedule()
                "yearly" -> yearly()
                "task-planner" -> taskPlanner()
                "time-matrix" -> timeMatrix()
                "legal-ruled" -> legalRuled()
                "essay" -> essay()
                "field-grid" -> fieldGrid()
                "four-line" -> fourLine()
                "meeting-minutes" -> meetingMinutes()
                "swot" -> swot()
                "guitar-tab" -> guitarTab()
                "court-football" -> court(105f, 68f) { football() }
                "court-basketball" -> court(28f, 15f) { basketball() }
                "court-tennis" -> court(23.77f, 10.97f) { tennis() }
            }
        }
        paint.style = Paint.Style.FILL; paint.color = rule; paint.pathEffect = null
        return true
    }

    private class Pen(val canvas: Canvas, val w: Float, val h: Float, val dark: Boolean, val paint: Paint, val rule: Int, val paper: String) {
        val left = w * .07f
        val right = w * .93f
        val width = paint.strokeWidth
        /** The lines that carry the layout; [rule] is for the finer ones. */
        private val legacy = PagePaper.isLegacy(paper)
        val strong = if (legacy) { if (dark) Color.rgb(176, 176, 172) else Color.rgb(132, 140, 146) } else PagePaper.legible(paper, if (dark) Color.rgb(176, 176, 172) else Color.rgb(132, 140, 146), 1.6f, .5f)
        // A faint wash of the sage on the old papers; on any other paper a faint wash of ink, so it never clashes with the colour.
        val tint = if (legacy) { if (dark) Color.argb(30, 255, 255, 255) else Color.argb(44, 47, 122, 104) } else if (dark) Color.argb(30, 255, 255, 255) else Color.argb(36, 0, 0, 0)
        /** Red margin lines, as on school paper. */
        val margin = if (legacy) { if (dark) Color.rgb(200, 120, 120) else Color.rgb(217, 128, 128) } else PagePaper.legible(paper, if (dark) Color.rgb(200, 120, 120) else Color.rgb(217, 128, 128), 1.4f, .5f)

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int = rule, stroke: Float = width) {
            paint.style = Paint.Style.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawLine(x1, y1, x2, y2, paint)
        }
        fun box(l: Float, t: Float, r: Float, b: Float, color: Int = rule, stroke: Float = width) {
            paint.style = Paint.Style.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawRect(l, t, r, b, paint)
        }
        fun fill(l: Float, t: Float, r: Float, b: Float, color: Int = tint) {
            paint.style = Paint.Style.FILL; paint.color = color; canvas.drawRect(l, t, r, b, paint)
        }
        fun circle(x: Float, y: Float, r: Float, color: Int = rule, stroke: Float = width) {
            paint.style = Paint.Style.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawCircle(x, y, r, paint)
        }
        /** Digits only, so no translation. */
        fun number(text: String, cx: Float, cy: Float, size: Float, color: Int = strong) {
            paint.style = Paint.Style.FILL; paint.color = color; paint.textSize = size; paint.textAlign = Paint.Align.CENTER
            canvas.drawText(text, cx, cy + size * .35f, paint); paint.textAlign = Paint.Align.LEFT
        }
        fun faintGrid(l: Float, t: Float, r: Float, b: Float, step: Float) {
            val faint = Color.argb(if (dark) 70 else 110, Color.red(rule), Color.green(rule), Color.blue(rule))
            var y = t; while (y <= b + .5f) { line(l, y, r, y, faint); y += step }
            var x = l; while (x <= r + .5f) { line(x, t, x, b, faint); x += step }
        }
        fun ruledLines(l: Float, r: Float, top: Float, bottom: Float, gap: Float, color: Int = rule) { var y = top; while (y < bottom) { line(l, y, r, y, color); y += gap } }
        fun dashed(on: Float, block: () -> Unit) { paint.pathEffect = DashPathEffect(floatArrayOf(on, on * 1.2f), 0f); block(); paint.pathEffect = null }

        fun cornellSquare() {
            val step = w / 24f
            faintGrid(0f, h * .09f, w, h * .95f, step)
            line(w * .3f, h * .09f, w * .3f, h * .8f, strong, width * 1.4f)
            line(left, h * .8f, right, h * .8f, strong, width * 1.4f)
            fill(left, h * .09f, right, h * .09f + step * 1.4f)
        }

        fun readingJournal() {
            box(left, h * .06f, right, h * .12f, strong)
            val cover = w * .27f
            box(left, h * .15f, left + cover, h * .15f + cover * 1.4f, strong); fill(left, h * .15f, left + cover, h * .15f + cover * .12f)
            val x = left + cover + w * .05f
            for (i in 0..3) line(x, h * .19f + i * h * .055f, right, h * .19f + i * h * .055f)
            for (i in 0..4) circle(x + w * .02f + i * w * .06f, h * .405f, w * .018f, strong)
            val notesTop = h * .15f + cover * 1.4f + h * .04f
            ruledLines(left, right, notesTop, h * .78f, w / 24f)
            box(left, h * .8f, right, h * .94f, strong); fill(left, h * .8f, right, h * .8f + h * .03f)
            ruledLines(left + w * .02f, right - w * .02f, h * .86f, h * .94f, w / 24f)
        }

        fun errorBook() {
            val blockHeight = h * .43f
            for (b in 0..1) {
                val top = h * .06f + b * (blockHeight + h * .02f)
                fill(left, top, right, top + h * .035f)
                box(left, top, right, top + blockHeight, strong)
                number("${b + 1}", left + w * .03f, top + h * .0175f, w * .026f)
                val q = top + h * .035f
                box(left, q, right, q + blockHeight * .36f)
                val mid = (left + right) / 2f
                val row = q + blockHeight * .36f
                box(left, row, mid, row + blockHeight * .34f); box(mid, row, right, row + blockHeight * .34f)
                ruledLines(left + w * .02f, right - w * .02f, row + blockHeight * .34f + h * .02f, top + blockHeight - h * .005f, h * .02f)
            }
        }

        fun classSchedule() {
            val top = h * .07f; val bottom = h * .94f
            val rows = 9; val rowHeight = (bottom - top) / rows
            val first = w * .1f; val columns = 5; val colWidth = (right - left - first) / columns
            fill(left, top, right, top + rowHeight)
            box(left, top, right, bottom, strong)
            for (r in 1 until rows) line(left, top + r * rowHeight, right, top + r * rowHeight)
            line(left + first, top, left + first, bottom, strong)
            for (c in 1 until columns) line(left + first + c * colWidth, top, left + first + c * colWidth, bottom)
            for (r in 1 until rows) number("$r", left + first / 2f, top + (r + .5f) * rowHeight, w * .03f)
        }

        fun yearly() {
            val top = h * .06f; val bottom = h * .95f
            val cols = 3; val rows = 4; val gap = w * .02f
            val cellW = (right - left - gap * (cols - 1)) / cols; val cellH = (bottom - top - gap * (rows - 1)) / rows
            for (m in 0 until 12) {
                val x = left + (m % cols) * (cellW + gap); val y = top + (m / cols) * (cellH + gap)
                fill(x, y, x + cellW, y + cellH * .16f); box(x, y, x + cellW, y + cellH, strong)
                number("${m + 1}", x + cellW * .12f, y + cellH * .08f, w * .026f)
                val faint = Color.argb(if (dark) 70 else 110, Color.red(rule), Color.green(rule), Color.blue(rule))
                for (i in 1..5) line(x, y + cellH * (.16f + .84f * i / 6f), x + cellW, y + cellH * (.16f + .84f * i / 6f), faint)
                for (i in 1..6) line(x + cellW * i / 7f, y + cellH * .16f, x + cellW * i / 7f, y + cellH, faint)
            }
        }

        fun taskPlanner() {
            val top = h * .1f
            line(left, h * .07f, right, h * .07f, strong)
            val due = right - w * .34f; val done = right - w * .13f
            fill(left, top, right, top + h * .04f)
            for (x in listOf(due, done)) line(x, top, x, h * .94f)
            box(left, top, right, h * .94f, strong)
            val rows = 15; val rowH = (h * .94f - top - h * .04f) / rows
            for (i in 0 until rows) {
                val y = top + h * .04f + i * rowH
                if (i > 0) line(left, y, right, y)
                val side = min(rowH * .5f, w * .024f)
                box(left + w * .02f, y + (rowH - side) / 2f, left + w * .02f + side, y + (rowH + side) / 2f, strong)
                circle((done + right) / 2f, y + rowH / 2f, side * .5f)
            }
        }

        fun timeMatrix() {
            val top = h * .06f; val bottom = h * .95f
            val hours = 17; val rowH = (bottom - top) / (hours + 1)
            val hourCol = w * .1f; val planEnd = left + hourCol + (right - left - hourCol) * .6f
            fill(left, top, right, top + rowH)
            box(left, top, right, bottom, strong)
            line(left + hourCol, top, left + hourCol, bottom, strong); line(planEnd, top, planEnd, bottom, strong)
            for (i in 1..hours) {
                val y = top + i * rowH
                line(left, y, right, y)
                number("${5 + i}", left + hourCol / 2f, y + rowH / 2f, min(rowH * .55f, w * .026f))
            }
            line(left, top + rowH, right, top + rowH, strong)
        }

        fun legalRuled() {
            val gap = w / 20f
            line(left * .5f, h * .095f, w - left * .5f, h * .095f, strong)
            ruledLines(0f, w, h * .095f + gap, h * .97f, gap)
            val x = w * .13f
            line(x, 0f, x, h, margin); line(x + w * .012f, 0f, x + w * .012f, h, margin)
            line(w * .95f, 0f, w * .95f, h, margin)
        }

        fun essay() {
            val columns = 16; val cell = (right - left) / columns
            val top = h * .07f
            val rows = floor((h * .94f - top) / cell).toInt()
            val bottom = top + rows * cell
            for (c in 0..columns) line(left + c * cell, top, left + c * cell, bottom, if (c == 0 || c == columns) strong else rule)
            for (r in 0..rows) line(left, top + r * cell, right, top + r * cell, if (r == 0 || r == rows) strong else rule)
            fill(left, top, right, top + cell)
        }

        fun fieldGrid() {
            val columns = 6; val gap = w * .02f; val cell = (right - left - gap * (columns - 1)) / columns
            val top = h * .06f
            val rows = floor((h * .95f - top + gap) / (cell + gap)).toInt().coerceAtLeast(1)
            for (r in 0 until rows) for (c in 0 until columns) {
                val x = left + c * (cell + gap); val y = top + r * (cell + gap)
                dashed(cell * .06f) {
                    line(x + cell / 2f, y, x + cell / 2f, y + cell); line(x, y + cell / 2f, x + cell, y + cell / 2f)
                }
                box(x, y, x + cell, y + cell, strong)
            }
        }

        fun fourLine() {
            val g = w * .022f; val pitch = g * 3f + g * 2.2f
            var top = h * .07f
            while (top + g * 3f <= h * .95f) {
                line(left, top, right, top)
                dashed(g * .5f) { line(left, top + g, right, top + g) }
                line(left, top + g * 2f, right, top + g * 2f, margin, width * 1.3f)
                line(left, top + g * 3f, right, top + g * 3f)
                top += pitch
            }
        }

        fun meetingMinutes() {
            line(left, h * .075f, right, h * .075f, strong, width * 1.4f)
            val third = (right - left - w * .04f) / 3f
            for (i in 0..2) box(left + i * (third + w * .02f), h * .09f, left + i * (third + w * .02f) + third, h * .135f, strong)
            fill(left, h * .15f, right, h * .18f); box(left, h * .15f, right, h * .25f, strong)
            val mid = (left + right) / 2f
            fill(left, h * .27f, mid - w * .01f, h * .30f); fill(mid + w * .01f, h * .27f, right, h * .30f)
            box(left, h * .27f, mid - w * .01f, h * .6f, strong); box(mid + w * .01f, h * .27f, right, h * .6f, strong)
            for (i in 1..6) { val y = h * .30f + i * h * .043f; if (y < h * .6f) { line(left, y, mid - w * .01f, y); line(mid + w * .01f, y, right, y) } }
            val top = h * .63f; val rows = 7; val rowH = (h * .94f - top) / rows
            fill(left, top, right, top + rowH); box(left, top, right, h * .94f, strong)
            val a = left + (right - left) * .55f; val b = left + (right - left) * .8f
            for (x in listOf(a, b)) line(x, top, x, h * .94f)
            for (i in 1 until rows) line(left, top + i * rowH, right, top + i * rowH)
        }

        fun swot() {
            val top = h * .08f; val bottom = h * .94f; val mid = (left + right) / 2f; val centre = (top + bottom) / 2f; val gap = w * .01f
            val boxes = listOf(RectF(left, top, mid - gap, centre - gap), RectF(mid + gap, top, right, centre - gap), RectF(left, centre + gap, mid - gap, bottom), RectF(mid + gap, centre + gap, right, bottom))
            boxes.forEach { r ->
                fill(r.left, r.top, r.right, r.top + h * .04f); box(r.left, r.top, r.right, r.bottom, strong)
                var y = r.top + h * .09f; while (y < r.bottom - h * .01f) { line(r.left + w * .02f, y, r.right - w * .02f, y); y += h * .05f }
            }
        }

        fun guitarTab() {
            val g = w * .019f; val staff = g * 5f; val pitch = staff + g * 4.6f
            var top = h * .08f
            while (top + staff <= h * .95f) {
                for (s in 0..5) line(left, top + s * g, right, top + s * g)
                for (x in listOf(left, right)) line(x, top, x, top + staff, strong, width * 1.4f)
                for (i in 1..3) line(left + (right - left) * i / 4f, top, left + (right - left) * i / 4f, top + staff, strong)
                top += pitch
            }
        }

        /** Draws a court of [length] x [breadth] metres, long side along the page's long side, filling most of it. */
        fun court(length: Float, breadth: Float, lines: Pen.() -> Unit) {
            val upright = h >= w
            val availLong = (if (upright) h else w) * .88f; val availShort = (if (upright) w else h) * .86f
            val scale = min(availLong / length, availShort / breadth)
            canvas.save()
            canvas.translate(w / 2f, h / 2f)
            if (upright) canvas.rotate(90f)
            canvas.scale(scale, scale)
            val oldWidth = paint.strokeWidth
            fill(-length / 2f, -breadth / 2f, length / 2f, breadth / 2f, if (dark) Color.argb(20, 255, 255, 255) else if (legacy) Color.argb(28, 47, 122, 104) else Color.argb(24, 0, 0, 0))
            paint.strokeWidth = (width * 1.5f) / scale
            lines()
            paint.strokeWidth = oldWidth
            canvas.restore()
        }

        private fun courtLine(x1: Float, y1: Float, x2: Float, y2: Float) = line(x1, y1, x2, y2, strong, paint.strokeWidth)
        private fun courtBox(l: Float, t: Float, r: Float, b: Float) = box(l, t, r, b, strong, paint.strokeWidth)
        private fun courtCircle(x: Float, y: Float, r: Float) = circle(x, y, r, strong, paint.strokeWidth)
        private fun courtArc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) {
            paint.style = Paint.Style.STROKE; paint.color = strong
            canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), start, sweep, false, paint)
        }

        fun football() {
            courtBox(-52.5f, -34f, 52.5f, 34f); courtLine(0f, -34f, 0f, 34f); courtCircle(0f, 0f, 9.15f)
            for (side in listOf(-1f, 1f)) {
                courtBox(if (side < 0) -52.5f else 52.5f - 16.5f, -20.15f, if (side < 0) -52.5f + 16.5f else 52.5f, 20.15f)
                courtBox(if (side < 0) -52.5f else 52.5f - 5.5f, -9.16f, if (side < 0) -52.5f + 5.5f else 52.5f, 9.16f)
                courtCircle(side * 41.5f, 0f, .5f)
                courtArc(side * 41.5f, 0f, 9.15f, if (side < 0) -53f else 127f, 106f)
            }
        }

        fun basketball() {
            courtBox(-14f, -7.5f, 14f, 7.5f); courtLine(0f, -7.5f, 0f, 7.5f); courtCircle(0f, 0f, 1.8f)
            val straight = 6.6f; val radius = 6.75f; val reach = sqrt(radius * radius - straight * straight)
            val sweep = Math.toDegrees(asin((straight / radius).toDouble())).toFloat()
            for (side in listOf(-1f, 1f)) {
                val baseline = side * 14f; val basket = baseline - side * 1.575f
                courtBox(if (side < 0) -14f else 14f - 5.8f, -2.45f, if (side < 0) -14f + 5.8f else 14f, 2.45f)
                courtCircle(baseline - side * 5.8f, 0f, 1.8f); courtCircle(basket, 0f, .23f)
                courtLine(baseline, -straight, basket + side * -reach, -straight); courtLine(baseline, straight, basket + side * -reach, straight)
                courtArc(basket, 0f, radius, if (side < 0) -sweep else 180f - sweep, sweep * 2f)
            }
        }

        fun tennis() {
            courtBox(-11.885f, -5.485f, 11.885f, 5.485f)
            courtLine(-11.885f, -4.115f, 11.885f, -4.115f); courtLine(-11.885f, 4.115f, 11.885f, 4.115f)
            courtLine(0f, -6.2f, 0f, 6.2f)
            courtLine(-6.4f, -4.115f, -6.4f, 4.115f); courtLine(6.4f, -4.115f, 6.4f, 4.115f)
            courtLine(-6.4f, 0f, 6.4f, 0f)
        }
    }
}
