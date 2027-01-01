package com.allient.folio

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The page templates added with the New note sheet, drawn from lines and boxes only: no printed words, so nothing here
 * needs translating and nothing depends on a font. [draw] is called by [NotebookRenderer] for ids it does not draw
 * itself and returns false for an unknown id, which then falls back to plain ruled paper (as old versions do for these).
 * Every shape is derived from the page's width and height, so it fits tall pages, wide pages and small thumbnails.
 */
internal object PaperTemplates {
    val ids = setOf(
        "cornell-square", "reading-journal", "error-book", "class-schedule", "yearly", "task-planner", "day-plan", "time-matrix",
        "legal-ruled", "essay", "field-grid", "four-line", "meeting-minutes", "swot", "guitar-tab",
        "court-football", "court-basketball", "court-tennis",
        "ecg", "soap", "history-physical", "drug-cards", "differential", "anatomy-labels", "lab-fishbones", "rotation-log",
        "wireframe-phone", "wireframe-tablet", "wireframe-desktop", "wireframe-watch", "crazy-8s", "journey-map", "persona",
        "user-flow", "usability-test", "design-critique",
        "system-design", "database-tables", "api-sheet", "bug-report", "standup", "retrospective",
        "perspective-one", "perspective-two", "scale-grid", "title-block", "elevation-sheet", "site-analysis",
        "lesson-plan", "seating-chart", "grading-grid",
        "engineering-paper", "log-graph", "polar-graph", "coordinate-plane",
        "chord-boxes", "drum-staff",
        "case-notes", "client-intake", "action-items", CardPaper.ID,
    )

    /** The line icons that stand in for headings. */
    private enum class Glyph { Plus, Minus, Check, Cross, Idea, Warning, Arrow, Clock, Person, Calendar, Target, Key, Sun, Wind, Eye, Smile, Neutral, Frown, Bubble, Device, Home, Scales, Heart, Bug, Pencil, Bell, Basket }

    /** [paint] is the renderer's paint, set to the rule colour and width; [rule] is that colour. */
    fun draw(canvas: PageCanvas, template: String, w: Float, h: Float, dark: Boolean, paint: PagePaint, rule: Int, paper: String = ""): Boolean {
        if (template !in ids) return false
        val pen = Pen(canvas, w, h, dark, paint, rule, paper)
        pen.run {
            when (template) {
                "cornell-square" -> cornellSquare()
                "reading-journal" -> readingJournal()
                "error-book" -> errorBook()
                CardPaper.ID -> studyCards()
                "class-schedule" -> classSchedule()
                "yearly" -> yearly()
                "task-planner" -> taskPlanner()
                "day-plan" -> dayPlan()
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
                "ecg" -> ecg()
                "soap" -> soap()
                "history-physical" -> historyPhysical()
                "drug-cards" -> drugCards()
                "differential" -> differential()
                "anatomy-labels" -> anatomyLabels()
                "lab-fishbones" -> labFishbones()
                "rotation-log" -> rotationLog()
                "wireframe-phone" -> wireframePhone()
                "wireframe-tablet" -> wireframeTablet()
                "wireframe-desktop" -> wireframeDesktop()
                "wireframe-watch" -> wireframeWatch()
                "crazy-8s" -> crazyEights()
                "journey-map" -> journeyMap()
                "persona" -> persona()
                "user-flow" -> userFlow()
                "usability-test" -> usabilityTest()
                "design-critique" -> designCritique()
                "system-design" -> systemDesign()
                "database-tables" -> databaseTables()
                "api-sheet" -> apiSheet()
                "bug-report" -> bugReport()
                "standup" -> standup()
                "retrospective" -> retrospective()
                "perspective-one" -> perspectiveOne()
                "perspective-two" -> perspectiveTwo()
                "scale-grid" -> scaleGrid()
                "title-block" -> titleBlock()
                "elevation-sheet" -> elevationSheet()
                "site-analysis" -> siteAnalysis()
                "lesson-plan" -> lessonPlan()
                "seating-chart" -> seatingChart()
                "grading-grid" -> gradingGrid()
                "engineering-paper" -> engineeringPaper()
                "log-graph" -> logGraph()
                "polar-graph" -> polarGraph()
                "coordinate-plane" -> coordinatePlane()
                "chord-boxes" -> chordBoxes()
                "drum-staff" -> drumStaff()
                "case-notes" -> caseNotes()
                "client-intake" -> clientIntake()
                "action-items" -> actionItems()
            }
        }
        paint.style = PaintStyle.FILL; paint.color = rule; paint.dash = null
        paint.strokeCap = PaintCap.BUTT; paint.strokeJoin = PaintJoin.MITER
        return true
    }

    private class Pen(val canvas: PageCanvas, val w: Float, val h: Float, val dark: Boolean, val paint: PagePaint, val rule: Int, val paper: String) {
        val left = w * .07f
        val right = w * .93f
        val width = paint.strokeWidth
        /** The lines that carry the layout; [rule] is for the finer ones. */
        val legacy = PagePaper.isLegacy(paper)
        val strong = if (legacy) { if (dark) Argb.rgb(176, 176, 172) else Argb.rgb(132, 140, 146) } else PagePaper.legible(paper, if (dark) Argb.rgb(176, 176, 172) else Argb.rgb(132, 140, 146), 1.6f, .5f)
        // A faint wash of the sage on the old papers; on any other paper a faint wash of ink, so it never clashes with the colour.
        val tint = if (legacy) { if (dark) Argb.argb(30, 255, 255, 255) else Argb.argb(44, 47, 122, 104) } else if (dark) Argb.argb(30, 255, 255, 255) else Argb.argb(36, 0, 0, 0)
        /** Red margin lines, as on school paper. */
        val margin = if (legacy) { if (dark) Argb.rgb(200, 120, 120) else Argb.rgb(217, 128, 128) } else PagePaper.legible(paper, if (dark) Argb.rgb(200, 120, 120) else Argb.rgb(217, 128, 128), 1.4f, .5f)

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int = rule, stroke: Float = width) {
            paint.style = PaintStyle.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawLine(x1, y1, x2, y2, paint)
        }
        fun box(l: Float, t: Float, r: Float, b: Float, color: Int = rule, stroke: Float = width) {
            paint.style = PaintStyle.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawRect(l, t, r, b, paint)
        }
        fun fill(l: Float, t: Float, r: Float, b: Float, color: Int = tint) {
            paint.style = PaintStyle.FILL; paint.color = color; canvas.drawRect(l, t, r, b, paint)
        }
        fun circle(x: Float, y: Float, r: Float, color: Int = rule, stroke: Float = width) {
            paint.style = PaintStyle.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawCircle(x, y, r, paint)
        }
        /** Digits only, so no translation. */
        fun number(text: String, cx: Float, cy: Float, size: Float, color: Int = strong) {
            paint.style = PaintStyle.FILL; paint.color = color; paint.textSize = size; paint.textAlign = PaintAlign.CENTER
            canvas.drawText(text, cx, cy + size * .35f, paint); paint.textAlign = PaintAlign.LEFT
        }
        fun faintGrid(l: Float, t: Float, r: Float, b: Float, step: Float) {
            val faint = Argb.argb(if (dark) 70 else 110, Argb.red(rule), Argb.green(rule), Argb.blue(rule))
            var y = t; while (y <= b + .5f) { line(l, y, r, y, faint); y += step }
            var x = l; while (x <= r + .5f) { line(x, t, x, b, faint); x += step }
        }
        /** A letter of a clinical acronym (SOAP), which medicine writes the same in every language. */
        fun letter(text: String, cx: Float, cy: Float, size: Float, color: Int = strong) {
            paint.isFakeBoldText = true; number(text, cx, cy, size, color); paint.isFakeBoldText = false
        }
        /** A row of [count] equal boxes with a tinted top band, for names, dates and readings written by hand. */
        fun boxRow(l: Float, t: Float, r: Float, b: Float, count: Int, gap: Float = w * .015f) {
            val each = (r - l - gap * (count - 1)) / count
            for (i in 0 until count) { val x = l + i * (each + gap); fill(x, t, x + each, t + (b - t) * .3f); box(x, t, x + each, b, strong) }
        }
        /** A boxed section with a tinted title band and ruled lines below it. */
        fun section(l: Float, t: Float, r: Float, b: Float, gap: Float = w / 24f) {
            val band = min(h * .028f, (b - t) * .3f)
            fill(l, t, r, t + band); box(l, t, r, b, strong)
            ruledLines(l + w * .015f, r - w * .015f, t + band + gap, b - gap * .2f, gap)
        }
        fun checkbox(x: Float, cy: Float, side: Float) = box(x, cy - side / 2f, x + side, cy + side / 2f, strong)
        fun ruledLines(l: Float, r: Float, top: Float, bottom: Float, gap: Float, color: Int = rule) { var y = top; while (y < bottom) { line(l, y, r, y, color); y += gap } }
        fun dashed(on: Float, block: () -> Unit) { paint.dash = floatArrayOf(on, on * 1.2f); block(); paint.dash = null }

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
                val faint = Argb.argb(if (dark) 70 else 110, Argb.red(rule), Argb.green(rule), Argb.blue(rule))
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

        /** One day on one page: what to do with what matters most, notes, what to buy and what not to forget. The list comes first, so it is there where only the top of the page shows. */
        fun dayPlan() {
            val top = h * .045f; val bottom = h * .95f; val gap = w * .035f; val icon = w * .015f
            val middle = left + (right - left) * .53f; val second = middle + gap; val head = h * .035f
            fun title(kind: Glyph, x: Float, y: Float) = glyph(kind, x + icon, y + head * .4f, icon)
            title(Glyph.Check, left, top)
            val listTop = top + head; val listEnd = h * .69f; val rows = 12; val row = (listEnd - listTop) / rows
            box(left, listTop, middle, listEnd, strong)
            for (i in 0 until rows) {
                val y = listTop + row * (i + .5f)
                circle(left + w * .035f, y, min(row * .3f, w * .017f), strong)
                if (i > 0) dashed(w * .004f) { line(left + w * .015f, listTop + row * i, middle - w * .015f, listTop + row * i) }
            }
            title(Glyph.Basket, left, listEnd + h * .02f); box(left, listEnd + h * .02f + head, middle, bottom, strong)
            title(Glyph.Target, second, top); box(second, listTop, right, h * .25f, strong)
            title(Glyph.Pencil, second, h * .27f)
            ruledLines(second, right, h * .27f + head + h * .025f, h * .605f, h * .036f)
            title(Glyph.Bell, second, h * .62f); box(second, h * .62f + head, right, bottom, strong)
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
            val boxes = listOf(PageRect(left, top, mid - gap, centre - gap), PageRect(mid + gap, top, right, centre - gap), PageRect(left, centre + gap, mid - gap, bottom), PageRect(mid + gap, centre + gap, right, bottom))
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

        /**
         * ECG paper: 1 mm squares and bold 5 mm squares in red, measured as if the page's short side were 210 mm (A4), with a
         * 10 mm calibration pulse at the start of each of four strips. Lines too close to tell apart (a thumbnail) are left out.
         */
        fun ecg() {
            val mm = min(w, h) / 210f
            val minor = if (legacy) { if (dark) Argb.rgb(120, 72, 72) else Argb.rgb(246, 196, 196) } else PagePaper.legible(paper, if (dark) Argb.rgb(120, 72, 72) else Argb.rgb(246, 196, 196), 1.15f, .5f)
            val major = if (legacy) { if (dark) Argb.rgb(196, 112, 112) else Argb.rgb(226, 120, 120) } else PagePaper.legible(paper, if (dark) Argb.rgb(196, 112, 112) else Argb.rgb(226, 120, 120), 1.5f, .5f)
            var majorStep = mm * 5f
            while (majorStep < 9f) majorStep *= 2f
            val top = h * .07f; val bottom = h * .97f
            val gridLeft = (w - floor(w / majorStep) * majorStep) / 2f
            val rows = floor((bottom - top) / majorStep).toInt(); val gridBottom = top + rows * majorStep
            val columns = floor((w - 2 * gridLeft) / majorStep + .01f).toInt(); val gridRight = gridLeft + columns * majorStep
            if (mm >= 3f) {
                var x = gridLeft; while (x <= gridRight + .5f) { line(x, top, x, gridBottom, minor, width * .6f); x += mm }
                var y = top; while (y <= gridBottom + .5f) { line(gridLeft, y, gridRight, y, minor, width * .6f); y += mm }
            }
            for (c in 0..columns) line(gridLeft + c * majorStep, top, gridLeft + c * majorStep, gridBottom, major, width * 1.1f)
            for (r in 0..rows) line(gridLeft, top + r * majorStep, gridRight, top + r * majorStep, major, width * 1.1f)
            boxRow(left, h * .015f, right, h * .055f, 3)
            val strips = 4; val stripHeight = (gridBottom - top) / strips
            for (s in 0 until strips) {
                val base = top + stripHeight * (s + .5f) + mm * 5f; val x = gridLeft + majorStep
                val pulse = PagePath().apply {
                    moveTo(x, base); lineTo(x + mm * 2f, base); lineTo(x + mm * 2f, base - mm * 10f)
                    lineTo(x + mm * 7f, base - mm * 10f); lineTo(x + mm * 7f, base); lineTo(x + mm * 9f, base)
                }
                paint.style = PaintStyle.STROKE; paint.color = strong; paint.strokeWidth = width * 1.4f; canvas.drawPath(pulse, paint)
            }
        }

        /** SOAP note: details at the top, then Subjective, Objective (with five boxes for vital signs), Assessment and Plan. */
        fun soap() {
            boxRow(left, h * .04f, right, h * .085f, 3)
            val tab = w * .08f
            val parts = listOf("S" to (.105f to .34f), "O" to (.355f to .585f), "A" to (.6f to .745f), "P" to (.76f to .955f))
            parts.forEach { (name, span) ->
                val t = h * span.first; val b = h * span.second
                fill(left, t, left + tab, b); box(left, t, right, b, strong); line(left + tab, t, left + tab, b, strong)
                letter(name, left + tab / 2f, t + tab * .55f, tab * .5f)
                var lines = t + w / 24f
                if (name == "O") { boxRow(left + tab + w * .02f, t + h * .012f, right - w * .02f, t + h * .06f, 5); lines = t + h * .06f + w / 24f }
                ruledLines(left + tab + w * .02f, right - w * .02f, lines, b - w / 60f, w / 24f)
            }
        }

        /** History and physical: details, chief complaint, history of the present illness, history columns, review of systems
         * as checkboxes beside vital signs and examination, then assessment and plan. */
        fun historyPhysical() {
            val gap = w / 26f
            boxRow(left, h * .035f, right, h * .075f, 3)
            fill(left, h * .09f, left + w * .18f, h * .125f); box(left, h * .09f, right, h * .125f, strong); line(left + w * .18f, h * .09f, left + w * .18f, h * .125f, strong)
            section(left, h * .14f, right, h * .34f, gap)
            val third = (right - left - w * .03f) / 3f
            for (i in 0..2) { val x = left + i * (third + w * .015f); section(x, h * .355f, x + third, h * .52f, gap) }
            val mid = left + (right - left) * .42f
            fill(left, h * .535f, mid - w * .01f, h * .535f + h * .028f); box(left, h * .535f, mid - w * .01f, h * .79f, strong)
            val rowH = (h * .79f - h * .563f) / 9f; val side = min(rowH * .5f, w * .022f)
            for (r in 0 until 9) for (c in 0..1) {
                val x = left + w * .015f + c * (mid - left) / 2f; val cy = h * .563f + (r + .5f) * rowH
                checkbox(x, cy, side); line(x + side * 1.6f, cy + side / 2f, x + (mid - left) / 2f - w * .03f, cy + side / 2f)
            }
            boxRow(mid + w * .01f, h * .535f, right, h * .595f, 3, w * .01f)
            section(mid + w * .01f, h * .605f, right, h * .79f, gap)
            section(left, h * .805f, right, h * .96f, gap)
        }

        /** Two pharmacology cards: a name band marked with a capsule, class, dose and route, how it works, then adverse effects
         * beside contraindications, and a strip for a mnemonic. */
        /** Four cards: a question, a dashed line, and the answer under it on two rules. */
        fun studyCards() = CardPaper.rooms.forEach { room ->
            val l = w * CardPaper.LEFT; val r = w * CardPaper.RIGHT; val top = h * room.top; val middle = h * room.line; val bottom = h * room.bottom; val round = w * .02f
            paint.style = PaintStyle.STROKE; paint.color = strong; paint.strokeWidth = width * 1.2f; canvas.drawRoundRect(l, top, r, bottom, round, round, paint)
            dashed(w * .01f) { line(l, middle, r, middle, strong) }
            number("?", l + w * .035f, top + (middle - top) * .5f, w * .034f)
            // A tick beside the answer, drawn, so it needs no font.
            val x = l + w * .035f; val y = middle + (middle - top) * .5f; val s = w * .012f
            line(x - s, y, x - s * .25f, y + s * .75f, strong, width * 1.6f); line(x - s * .25f, y + s * .75f, x + s, y - s * .75f, strong, width * 1.6f)
            val rows = (bottom - middle) / 3f
            for (row in 1..2) line(l + w * .07f, middle + rows * row, r - w * .025f, middle + rows * row)
        }

        fun drugCards() {
            val cardHeight = h * .44f
            for (c in 0..1) {
                val top = h * .045f + c * (cardHeight + h * .025f); val bottom = top + cardHeight
                val band = h * .045f
                fill(left, top, right, top + band); box(left, top, right, bottom, strong, width * 1.3f)
                val capsuleW = w * .07f; val capsuleH = band * .45f; val cx = left + w * .055f; val cy = top + band / 2f
                paint.style = PaintStyle.STROKE; paint.color = strong; paint.strokeWidth = width * 1.2f
                canvas.drawRoundRect(cx - capsuleW / 2f, cy - capsuleH / 2f, cx + capsuleW / 2f, cy + capsuleH / 2f, capsuleH / 2f, capsuleH / 2f, paint)
                line(cx, cy - capsuleH / 2f, cx, cy + capsuleH / 2f, strong, width * 1.2f)
                val inner = w * .015f
                boxRow(left + inner, top + band + h * .01f, right - inner, top + band + h * .055f, 3, w * .012f)
                val howTop = top + band + h * .065f
                box(left + inner, howTop, right - inner, howTop + cardHeight * .27f)
                ruledLines(left + inner * 2f, right - inner * 2f, howTop + w / 26f, howTop + cardHeight * .27f, w / 26f)
                val colsTop = howTop + cardHeight * .27f + h * .01f; val colsBottom = bottom - h * .05f
                val mid = (left + right) / 2f
                section(left + inner, colsTop, mid - inner / 2f, colsBottom, w / 26f)
                section(mid + inner / 2f, colsTop, right - inner, colsBottom, w / 26f)
                dashed(w * .01f) { box(left + inner, colsBottom + h * .01f, right - inner, bottom - h * .01f) }
            }
        }

        /** Differential diagnosis: the presenting problem, then a numbered table: diagnosis, findings for (+), against (-) and
         * the tests that would decide it. */
        fun differential() {
            section(left, h * .04f, right, h * .15f, w / 24f)
            val top = h * .17f; val bottom = h * .96f; val head = h * .035f
            val number = w * .06f; val name = (right - left - number) * .3f; val rest = (right - left - number - name) / 3f
            val xs = listOf(left + number, left + number + name, left + number + name + rest, left + number + name + rest * 2f)
            fill(left, top, right, top + head); box(left, top, right, bottom, strong); line(left, top + head, right, top + head, strong)
            xs.forEach { line(it, top, it, bottom, if (it == xs.first()) strong else rule) }
            val sign = head * .32f
            val plus = (xs[1] + xs[2]) / 2f; val minus = (xs[2] + xs[3]) / 2f; val cy = top + head / 2f
            line(plus - sign, cy, plus + sign, cy, strong, width * 1.6f); line(plus, cy - sign, plus, cy + sign, strong, width * 1.6f)
            line(minus - sign, cy, minus + sign, cy, strong, width * 1.6f)
            val lens = (xs[3] + right) / 2f
            circle(lens - sign * .25f, cy - sign * .25f, sign * .6f, strong, width * 1.4f); line(lens + sign * .2f, cy + sign * .2f, lens + sign * .8f, cy + sign * .8f, strong, width * 1.6f)
            val rows = 12; val rowH = (bottom - top - head) / rows
            for (r in 1 until rows) line(left, top + head + r * rowH, right, top + head + r * rowH)
            for (r in 0 until rows) number("${r + 1}", left + number / 2f, top + head + (r + .5f) * rowH, min(rowH * .4f, w * .026f))
        }

        /** A large drawing area on a faint dot grid with twenty numbered lines beside it for labels. */
        fun anatomyLabels() {
            val top = h * .05f; val bottom = h * .95f
            val split = left + (right - left) * .62f
            box(left, top, split, bottom, strong)
            val faint = Argb.argb(if (dark) 90 else 130, Argb.red(rule), Argb.green(rule), Argb.blue(rule))
            val step = w / 30f; paint.style = PaintStyle.FILL; paint.color = faint
            var y = top + step; while (y < bottom) { var x = left + step; while (x < split) { canvas.drawCircle(x, y, width * .9f, paint); x += step }; y += step }
            val rows = 20; val rowH = (bottom - top) / rows
            for (r in 0 until rows) {
                val ly = top + (r + .75f) * rowH
                number("${r + 1}", split + w * .035f, top + (r + .5f) * rowH, min(rowH * .38f, w * .024f))
                line(split + w * .065f, ly, right, ly)
            }
        }

        /** Rows of the shorthand skeletons used for lab results: the chemistry panel's fishbone beside the blood count's
         * crossed bars, each with two lines for notes. */
        fun labFishbones() {
            val top = h * .05f; val bottom = h * .96f; val rows = 5; val rowH = (bottom - top) / rows
            val stroke = width * 1.5f
            for (r in 0 until rows) {
                val t = top + r * rowH; val cy = t + rowH * .3f; val d = min(rowH * .17f, w * .07f)
                box(left, t + rowH * .02f, left + w * .16f, t + rowH * .12f)
                val x0 = left + w * .02f; val x3 = left + (right - left) * .5f; val cell = (x3 - x0) / 3f
                line(x0, cy, x3, cy, strong, stroke)
                for (i in 1..2) line(x0 + i * cell, cy - d, x0 + i * cell, cy + d, strong, stroke)
                line(x3, cy, x3 + d * .8f, cy - d, strong, stroke); line(x3, cy, x3 + d * .8f, cy + d, strong, stroke)
                val a = left + (right - left) * .7f; val b = right - w * .07f
                line(a, cy, b, cy, strong, stroke)
                line(a, cy, a - d * .8f, cy - d, strong, stroke); line(a, cy, a - d * .8f, cy + d, strong, stroke)
                line(b, cy, b + d * .8f, cy - d, strong, stroke); line(b, cy, b + d * .8f, cy + d, strong, stroke)
                ruledLines(left, right, t + rowH * .62f, t + rowH * .98f, rowH * .17f)
                if (r < rows - 1) line(left, t + rowH, right, t + rowH, strong)
            }
        }

        /** A clinical rotation log: details at the top, then a table with a tinted header and a supervised tick at the end. */
        fun rotationLog() {
            boxRow(left, h * .04f, right, h * .085f, 3)
            val top = h * .105f; val bottom = h * .96f; val rows = 18; val head = h * .035f; val rowH = (bottom - top - head) / rows
            val fractions = listOf(.13f, .11f, .27f, .22f, .19f)
            fill(left, top, right, top + head); box(left, top, right, bottom, strong); line(left, top + head, right, top + head, strong)
            var x = left
            fractions.forEach { f -> x += (right - left) * f; line(x, top, x, bottom) }
            val side = min(rowH * .45f, w * .022f); val tick = (x + right) / 2f - side / 2f
            for (r in 0 until rows) {
                val y = top + head + r * rowH
                if (r > 0) line(left, y, right, y)
                checkbox(tick, y + rowH / 2f, side)
            }
        }

        // Design, Code, Architecture, Teaching, Science, Music and Work shelves. Headings are small line icons ([glyph]),
        // digits and boxes, never words.

        val cw = right - left
        /** Lighter than [rule]: grids under a layout. */
        val faint = Argb.argb(if (dark) 70 else 110, Argb.red(rule), Argb.green(rule), Argb.blue(rule))
        /** Halfway between [rule] and [strong]: the major lines of a grid. */
        val medium = Argb.rgb((Argb.red(rule) + Argb.red(strong)) / 2, (Argb.green(rule) + Argb.green(strong)) / 2, (Argb.blue(rule) + Argb.blue(strong)) / 2)
        val path = PagePath()
        /** Ruled-line spacing: as on the other templates, but closer on a wide page so its sections still get lines. */
        val lineGap = min(w / 24f, h / 36f)

        fun roundBox(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int = strong, stroke: Float = width) {
            paint.style = PaintStyle.STROKE; paint.color = color; paint.strokeWidth = stroke; canvas.drawRoundRect(l, t, r, b, radius, radius, paint)
        }
        fun roundFill(l: Float, t: Float, r: Float, b: Float, radius: Float, color: Int = tint) {
            paint.style = PaintStyle.FILL; paint.color = color; canvas.drawRoundRect(l, t, r, b, radius, radius, paint)
        }
        /** Faint dots every [step], centred in the area; left out when they would merge (a thumbnail). */
        fun dotGrid(l: Float, t: Float, r: Float, b: Float, step: Float) {
            if (step < 5f || r <= l || b <= t) return
            paint.style = PaintStyle.FILL; paint.color = Argb.argb(if (dark) 90 else 130, Argb.red(rule), Argb.green(rule), Argb.blue(rule))
            val radius = width * .9f
            val x0 = l + ((r - l) - floor((r - l) / step) * step) / 2f; val y0 = t + ((b - t) - floor((b - t) / step) * step) / 2f
            var y = y0; while (y <= b + .5f) { var x = x0; while (x <= r + .5f) { canvas.drawCircle(x, y, radius, paint); x += step }; y += step }
        }
        fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, color: Int = strong, stroke: Float = width * 1.2f) {
            line(x1, y1, x2, y2, color, stroke)
            val length = sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1)); if (length <= 0f) return
            val dx = (x2 - x1) / length; val dy = (y2 - y1) / length; val head = min(length * .3f, w * .012f)
            line(x2, y2, x2 - dx * head - dy * head * .6f, y2 - dy * head + dx * head * .6f, color, stroke)
            line(x2, y2, x2 - dx * head + dy * head * .6f, y2 - dy * head - dx * head * .6f, color, stroke)
        }

        /** A small line icon centred on ([cx], [cy]); [s] is half its size. */
        fun glyph(kind: Glyph, cx: Float, cy: Float, s: Float, color: Int = strong) {
            paint.style = PaintStyle.STROKE; paint.color = color; paint.strokeWidth = width * 1.4f
            paint.strokeCap = PaintCap.ROUND; paint.strokeJoin = PaintJoin.ROUND
            fun x(v: Float) = cx + v * s
            fun y(v: Float) = cy + v * s
            fun l(x1: Float, y1: Float, x2: Float, y2: Float) = canvas.drawLine(x(x1), y(y1), x(x2), y(y2), paint)
            fun c(px: Float, py: Float, r: Float) = canvas.drawCircle(x(px), y(py), r * s, paint)
            fun d(px: Float, py: Float, r: Float) { paint.style = PaintStyle.FILL; canvas.drawCircle(x(px), y(py), r * s, paint); paint.style = PaintStyle.STROKE }
            fun poly(closed: Boolean, vararg p: Float) {
                path.reset(); path.moveTo(x(p[0]), y(p[1])); var i = 2; while (i < p.size) { path.lineTo(x(p[i]), y(p[i + 1])); i += 2 }
                if (closed) path.close(); canvas.drawPath(path, paint)
            }
            fun arc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float) = canvas.drawArc(x(l), y(t), x(r), y(b), start, sweep, false, paint)
            fun rr(l: Float, t: Float, r: Float, b: Float, radius: Float) = canvas.drawRoundRect(x(l), y(t), x(r), y(b), radius * s, radius * s, paint)
            when (kind) {
                Glyph.Plus -> { l(-.75f, 0f, .75f, 0f); l(0f, -.75f, 0f, .75f) }
                Glyph.Minus -> l(-.75f, 0f, .75f, 0f)
                Glyph.Check -> poly(false, -.8f, 0f, -.25f, .55f, .85f, -.6f)
                Glyph.Cross -> { l(-.65f, -.65f, .65f, .65f); l(-.65f, .65f, .65f, -.65f) }
                Glyph.Idea -> { c(0f, -.28f, .55f); l(-.3f, .2f, -.26f, .48f); l(.3f, .2f, .26f, .48f); l(-.28f, .5f, .28f, .5f); l(-.18f, .78f, .18f, .78f) }
                Glyph.Warning -> { poly(true, 0f, -.85f, .92f, .75f, -.92f, .75f); l(0f, -.28f, 0f, .2f); d(0f, .47f, .08f) }
                Glyph.Arrow -> { l(-.8f, 0f, .8f, 0f); poly(false, .35f, -.45f, .8f, 0f, .35f, .45f) }
                Glyph.Clock -> { c(0f, 0f, .85f); l(0f, 0f, 0f, -.55f); l(0f, 0f, .4f, 0f) }
                Glyph.Person -> { c(0f, -.42f, .32f); arc(-.7f, .05f, .7f, 1.45f, 180f, 180f) }
                Glyph.Calendar -> { poly(true, -.8f, -.6f, .8f, -.6f, .8f, .8f, -.8f, .8f); l(-.8f, -.2f, .8f, -.2f); l(-.4f, -.85f, -.4f, -.4f); l(.4f, -.85f, .4f, -.4f) }
                Glyph.Target -> { c(0f, 0f, .85f); c(0f, 0f, .5f); d(0f, 0f, .14f) }
                Glyph.Key -> { c(-.45f, 0f, .35f); l(-.1f, 0f, .85f, 0f); l(.5f, 0f, .5f, .32f); l(.76f, 0f, .76f, .26f) }
                Glyph.Sun -> { c(0f, 0f, .38f); for (i in 0 until 8) { val a = i * kotlin.math.PI.toFloat() / 4f; l(cos(a) * .6f, sin(a) * .6f, cos(a) * .92f, sin(a) * .92f) } }
                Glyph.Wind -> {
                    path.reset(); path.moveTo(x(-.85f), y(-.4f)); path.lineTo(x(.4f), y(-.4f)); path.quadTo(x(.8f), y(-.42f), x(.7f), y(-.75f)); canvas.drawPath(path, paint)
                    l(-.85f, 0f, .85f, 0f)
                    path.reset(); path.moveTo(x(-.85f), y(.4f)); path.lineTo(x(.25f), y(.4f)); path.quadTo(x(.65f), y(.42f), x(.55f), y(.75f)); canvas.drawPath(path, paint)
                }
                Glyph.Eye -> {
                    path.reset(); path.moveTo(x(-.9f), y(0f)); path.quadTo(x(0f), y(-.85f), x(.9f), y(0f)); path.quadTo(x(0f), y(.85f), x(-.9f), y(0f)); canvas.drawPath(path, paint)
                    c(0f, 0f, .26f)
                }
                Glyph.Smile, Glyph.Neutral, Glyph.Frown -> {
                    c(0f, 0f, .85f); d(-.3f, -.22f, .09f); d(.3f, -.22f, .09f)
                    when (kind) {
                        Glyph.Smile -> arc(-.45f, -.3f, .45f, .45f, 25f, 130f)
                        Glyph.Frown -> arc(-.45f, .22f, .45f, .97f, 205f, 130f)
                        else -> l(-.35f, .35f, .35f, .35f)
                    }
                }
                Glyph.Bell -> { poly(false, -.75f, .5f, -.5f, .2f, -.5f, -.25f); arc(-.5f, -.75f, .5f, .25f, 180f, 180f); poly(false, .5f, -.25f, .5f, .2f, .75f, .5f, -.75f, .5f); arc(-.22f, .5f, .22f, .9f, 0f, 180f) }
                Glyph.Basket -> { poly(true, -.85f, -.15f, .85f, -.15f, .6f, .75f, -.6f, .75f); l(-.5f, -.15f, -.15f, -.75f); l(.5f, -.15f, .15f, -.75f); l(-.2f, .12f, -.2f, .48f); l(.2f, .12f, .2f, .48f) }
                Glyph.Bubble -> { rr(-.85f, -.7f, .85f, .38f, .3f); poly(false, -.35f, .38f, -.55f, .82f, .05f, .38f) }
                Glyph.Device -> { rr(-.45f, -.85f, .45f, .85f, .15f); l(-.12f, .6f, .12f, .6f) }
                Glyph.Home -> { poly(false, -.9f, -.05f, 0f, -.85f, .9f, -.05f); poly(false, -.6f, -.3f, -.6f, .8f, .6f, .8f, .6f, -.3f) }
                Glyph.Scales -> {
                    l(0f, -.85f, 0f, .75f); l(-.45f, .78f, .45f, .78f); l(-.8f, -.6f, .8f, -.6f)
                    for (side in listOf(-1f, 1f)) { val px = side * .7f; l(px, -.6f, px - .3f, .1f); l(px, -.6f, px + .3f, .1f); arc(px - .32f, -.22f, px + .32f, .42f, 0f, 180f) }
                }
                Glyph.Heart -> {
                    path.reset(); path.moveTo(x(0f), y(.75f))
                    path.cubicTo(x(-1.1f), y(-.05f), x(-.6f), y(-.95f), x(0f), y(-.35f)); path.cubicTo(x(.6f), y(-.95f), x(1.1f), y(-.05f), x(0f), y(.75f))
                    canvas.drawPath(path, paint)
                }
                Glyph.Bug -> {
                    canvas.drawOval(x(-.42f), y(-.32f), x(.42f), y(.85f), paint); c(0f, -.55f, .22f); l(0f, -.32f, 0f, .85f)
                    for (ly in listOf(-.05f, .25f, .55f)) { l(-.42f, ly, -.85f, ly - .15f); l(.42f, ly, .85f, ly - .15f) }
                }
                Glyph.Pencil -> { poly(true, -.8f, .8f, -.62f, .28f, .42f, -.78f, .78f, -.42f, -.28f, .62f); l(-.62f, .28f, -.28f, .62f) }
            }
            paint.strokeCap = PaintCap.BUTT; paint.strokeJoin = PaintJoin.MITER
        }

        /** A [section] whose title band carries [kind] at its start (or in its middle, for columns). */
        fun iconSection(l: Float, t: Float, r: Float, b: Float, kind: Glyph, centred: Boolean = false, gap: Float = lineGap) {
            section(l, t, r, b, gap)
            val band = min(h * .028f, (b - t) * .3f)
            glyph(kind, if (centred) (l + r) / 2f else l + band * .8f, t + band / 2f, band * .32f)
        }
        /** A boxed area with a tinted band holding [kind], and nothing else: the caller fills it. */
        fun bandBox(l: Float, t: Float, r: Float, b: Float, kind: Glyph?): Float {
            val band = min(h * .028f, (b - t) * .3f)
            fill(l, t, r, t + band); box(l, t, r, b, strong)
            if (kind != null) glyph(kind, l + band * .8f, t + band / 2f, band * .32f)
            return t + band
        }
        /** A section with a tinted tab on the left holding [kind], like the SOAP note's letters. */
        fun tabSection(t: Float, b: Float, kind: Glyph) {
            val tab = w * .08f
            fill(left, t, left + tab, b); box(left, t, right, b, strong); line(left + tab, t, left + tab, b, strong)
            glyph(kind, left + tab / 2f, t + tab * .55f, tab * .22f)
            ruledLines(left + tab + w * .02f, right - w * .02f, t + lineGap, b - w / 60f, lineGap)
        }
        /** A square holding [kind], then a row of [count] boxes for names, dates and numbers. */
        fun iconHeader(t: Float, b: Float, kind: Glyph, count: Int = 3) {
            val side = b - t
            fill(left, t, left + side, b); box(left, t, left + side, b, strong)
            glyph(kind, left + side / 2f, (t + b) / 2f, side * .26f)
            boxRow(left + side + w * .015f, t, right, b, count)
        }
        /** Tick boxes with a line each, one every [gap]. */
        fun checkRows(l: Float, r: Float, top: Float, bottom: Float, gap: Float) {
            val side = min(gap * .45f, w * .022f)
            var y = top + gap * .7f
            while (y + side / 2f < bottom - gap * .15f) { checkbox(l, y, side); line(l + side * 1.8f, y + side / 2f, r, y + side / 2f); y += gap }
        }
        /** Alternating filled and open blocks, as under a plan. */
        fun scaleBar(l: Float, t: Float, length: Float, height: Float) {
            val each = length / 4f
            for (i in 0 until 4) { if (i % 2 == 0) fill(l + i * each, t, l + (i + 1) * each, t + height, strong); box(l + i * each, t, l + (i + 1) * each, t + height, strong) }
        }

        // Design

        fun wireframePhone() {
            val count = if (w > h) 4 else 3; val gap = w * .04f
            val column = (cw - gap * (count - 1)) / count
            boxRow(left, h * .035f, right, h * .07f, count, gap)
            val top = h * .09f
            var pw = column * .9f; var ph = pw * 2.05f
            val most = (h * .955f - top) * .75f
            if (ph > most) { ph = most; pw = ph / 2.05f }
            for (i in 0 until count) {
                val cl = left + i * (column + gap); val cx = cl + column / 2f
                val l = cx - pw / 2f; val r = cx + pw / 2f; val b = top + ph; val bezel = pw * .04f
                roundBox(l, top, r, b, pw * .15f, strong, width * 1.3f)
                roundBox(l + bezel, top + bezel, r - bezel, b - bezel, pw * .115f, rule)
                val py = top + bezel + pw * .06f
                roundFill(cx - pw * .11f, py - pw * .022f, cx + pw * .11f, py + pw * .022f, pw * .022f, strong)
                line(l + bezel, top + bezel + pw * .14f, r - bezel, top + bezel + pw * .14f, faint)
                line(cx - pw * .15f, b - bezel - pw * .035f, cx + pw * .15f, b - bezel - pw * .035f, strong, width * 1.4f)
                dotGrid(l + bezel + pw * .06f, top + bezel + pw * .22f, r - bezel - pw * .06f, b - bezel - pw * .09f, pw / 14f)
                ruledLines(cl, cl + column, b + lineGap * 1.3f, h * .955f, lineGap)
            }
        }

        /** Two frames of [aspect] (width / height): stacked on a tall page, side by side on a wide one, with lines under each. */
        fun twoFrames(aspect: Float, frame: (Float, Float, Float, Float) -> Unit) {
            val beside = w > h; val gap = w * .045f
            boxRow(left, h * .035f, right, h * .075f, 2, if (beside) gap else w * .015f)
            val top = h * .1f; val bottom = h * .955f
            val slotW = if (beside) (cw - gap) / 2f else cw
            val slotH = if (beside) bottom - top else (bottom - top - gap) / 2f
            var fw = slotW; var fh = fw / aspect
            if (fh > slotH * .8f) { fh = slotH * .8f; fw = fh * aspect }
            for (i in 0..1) {
                val sl = if (beside) left + i * (slotW + gap) else left
                val st = if (beside) top else top + i * (slotH + gap)
                val fl = sl + (slotW - fw) / 2f
                frame(fl, st, fl + fw, st + fh)
                ruledLines(sl, sl + slotW, st + fh + lineGap * 1.3f, st + slotH, lineGap)
            }
        }

        fun wireframeTablet() = twoFrames(1.42f) { l, t, r, b ->
            val s = min(r - l, b - t); val bezel = s * .055f
            roundBox(l, t, r, b, s * .07f, strong, width * 1.3f)
            roundBox(l + bezel, t + bezel, r - bezel, b - bezel, s * .025f, rule)
            circle((l + r) / 2f, t + bezel / 2f, bezel * .16f, strong)
            dotGrid(l + bezel * 2f, t + bezel * 2f, r - bezel * 2f, b - bezel * 2f, s / 22f)
        }

        fun wireframeDesktop() = twoFrames(1.6f) { l, t, r, b ->
            val radius = (r - l) * .012f; val bar = (b - t) * .08f
            path.reset(); path.addRoundRect(l, t, r, b, radius, radius)
            canvas.withClip(path) { fill(l, t, r, t + bar) }
            roundBox(l, t, r, b, radius, strong, width * 1.3f)
            line(l, t + bar, r, t + bar, strong)
            for (i in 0..2) circle(l + bar * (.5f + i * .42f), t + bar / 2f, bar * .13f, strong)
            roundBox(l + bar * 1.9f, t + bar * .25f, r - bar * .9f, t + bar * .75f, bar * .25f, rule)
            dotGrid(l + bar * .6f, t + bar * 1.6f, r - bar * .6f, b - bar * .6f, (r - l) / 32f)
        }

        fun wireframeWatch() {
            val cols = if (w > h) 5 else 3; val gap = w * .04f
            val cell = (cw - gap * (cols - 1)) / cols
            val caseW = cell * .6f; val caseH = caseW * 1.2f; val strap = caseH * .22f; val note = lineGap
            val top = h * .05f; val bottom = h * .955f
            val rowH = caseH + strap * 2f + note * 2.4f + gap * .6f
            val rows = floor((bottom - top) / rowH).toInt().coerceAtLeast(1)
            val spare = (bottom - top - rows * rowH) / rows
            for (row in 0 until rows) for (c in 0 until cols) {
                val cx = left + c * (cell + gap) + cell / 2f
                val ct = top + row * (rowH + spare) + spare / 2f + strap; val cb = ct + caseH; val cy = (ct + cb) / 2f
                val round = row % 2 == 1
                val radius = caseW * .55f
                val joint = if (round) sqrt(radius * radius - caseW * .32f * caseW * .32f) else caseH / 2f
                for (side in listOf(-1f, 1f)) {
                    val y0 = cy + side * joint; val y1 = cy + side * (caseH / 2f + strap)
                    path.reset(); path.moveTo(cx - caseW * .32f, y0); path.lineTo(cx - caseW * .28f, y1); path.lineTo(cx + caseW * .28f, y1); path.lineTo(cx + caseW * .32f, y0)
                    paint.style = PaintStyle.STROKE; paint.color = rule; paint.strokeWidth = width; canvas.drawPath(path, paint)
                }
                val edge = if (round) cx + radius else cx + caseW / 2f
                roundBox(edge - width, cy - caseH * .14f, edge + caseW * .06f, cy - caseH * .02f, caseW * .02f, strong)
                if (round) {
                    circle(cx, cy, radius, strong, width * 1.3f); circle(cx, cy, radius * .84f, rule)
                } else {
                    roundBox(cx - caseW / 2f, ct, cx + caseW / 2f, cb, caseW * .3f, strong, width * 1.3f)
                    roundBox(cx - caseW / 2f + caseW * .08f, ct + caseW * .08f, cx + caseW / 2f - caseW * .08f, cb - caseW * .08f, caseW * .22f, rule)
                }
                val lines = cb + strap + note * 1.1f
                ruledLines(cx - cell / 2f, cx + cell / 2f, lines, lines + note * 1.2f, note)
            }
        }

        fun crazyEights() {
            boxRow(left, h * .035f, right, h * .075f, 2)
            val cols = if (w > h) 4 else 2; val rows = 8 / cols; val gap = w * .02f
            val top = h * .095f; val bottom = h * .955f
            val pw = (cw - gap * (cols - 1)) / cols; val ph = (bottom - top - gap * (rows - 1)) / rows
            val tag = min(min(pw, ph) * .14f, w * .05f)
            for (i in 0 until 8) {
                val x = left + (i % cols) * (pw + gap); val y = top + (i / cols) * (ph + gap)
                fill(x, y, x + tag, y + tag); line(x + tag, y, x + tag, y + tag, strong); line(x, y + tag, x + tag, y + tag, strong)
                box(x, y, x + pw, y + ph, strong, width * 1.2f)
                number("${i + 1}", x + tag / 2f, y + tag / 2f, tag * .55f)
            }
        }

        /** Stages across, then rows for doing, touchpoints, thinking, feeling (a band for the emotion curve), pains and ideas. */
        fun journeyMap() {
            boxRow(left, h * .035f, right, h * .08f, 2)
            val stages = if (w > h) 6 else 5
            val top = h * .1f; val bottom = h * .955f; val head = h * .04f
            val label = cw * .1f; val col = (cw - label) / stages
            val rows = listOf(Glyph.Person, Glyph.Device, Glyph.Bubble, null, Glyph.Warning, Glyph.Idea)
            val weights = listOf(1f, 1f, 1f, 1.8f, 1f, 1f)
            val unit = (bottom - top - head) / weights.sum()
            fill(left + label, top, right, top + head)
            box(left, top, right, bottom, strong)
            line(left + label, top, left + label, bottom, strong); line(left, top + head, right, top + head, strong)
            for (s in 1 until stages) line(left + label + s * col, top, left + label + s * col, bottom)
            val n = min(head * .45f, w * .022f)
            for (s in 0 until stages) number("${s + 1}", left + label + s * col + n * 1.2f, top + head / 2f, n)
            var y = top + head
            val icon = min(label * .2f, unit * .2f)
            rows.forEachIndexed { i, kind ->
                val rh = unit * weights[i]
                if (i > 0) line(left, y, right, y)
                if (kind != null) glyph(kind, left + label / 2f, y + rh / 2f, icon)
                else {
                    glyph(Glyph.Smile, left + label / 2f, y + rh * .22f, icon); glyph(Glyph.Frown, left + label / 2f, y + rh * .78f, icon)
                    line(left + label, y + rh * .22f, right, y + rh * .22f, faint); line(left + label, y + rh * .78f, right, y + rh * .78f, faint)
                    dashed(w * .008f) { line(left + label, y + rh / 2f, right, y + rh / 2f) }
                }
                y += rh
            }
        }

        /** A photo, details, a quote, four trait sliders, then goals, frustrations, motivations and the devices used. */
        fun persona() {
            val top = h * .04f; val side = min(cw * .3f, h * .2f)
            fill(left, top, left + side, top + side); box(left, top, left + side, top + side, strong)
            glyph(Glyph.Person, left + side / 2f, top + side * .47f, side * .3f, rule)
            val x0 = left + side + w * .03f; val rowH = side / 3f
            for (r in 0..2) boxRow(x0, top + r * rowH, right, top + r * rowH + rowH * .8f, 2)
            val qt = top + side + h * .015f; val qb = qt + h * .05f
            dashed(w * .01f) { box(left, qt, right, qb, rule) }
            letter("“", left + w * .035f, (qt + qb) / 2f + h * .006f, h * .03f)
            val tt = qb + h * .02f; val tr = h * .032f
            for (i in 0..3) {
                val y = tt + (i + .5f) * tr; val bw = cw * .17f
                box(left, y - tr * .3f, left + bw, y + tr * .3f); box(right - bw, y - tr * .3f, right, y + tr * .3f)
                val a = left + bw + w * .025f; val b = right - bw - w * .025f
                line(a, y, b, y, strong)
                for (k in 0..4) { val x = a + (b - a) * k / 4f; line(x, y - tr * .16f, x, y + tr * .16f, strong) }
            }
            val st = tt + tr * 4f + h * .02f; val bottom = h * .955f; val gap = w * .02f
            val mid = (left + right) / 2f; val split = (st + bottom) / 2f
            iconSection(left, st, mid - gap / 2f, split - gap / 2f, Glyph.Target)
            iconSection(mid + gap / 2f, st, right, split - gap / 2f, Glyph.Frown)
            iconSection(left, split + gap / 2f, mid - gap / 2f, bottom, Glyph.Heart)
            iconSection(mid + gap / 2f, split + gap / 2f, right, bottom, Glyph.Device)
        }

        /** A lane of screens joined by arrows, a dot grid for the flow, and a key: start, screen, decision, step. */
        fun userFlow() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val laneTop = h * .095f; val laneH = min(h * .15f, cw * .28f)
            fill(left, laneTop, right, laneTop + laneH, Argb.argb(Argb.alpha(tint) / 2, Argb.red(tint), Argb.green(tint), Argb.blue(tint))); box(left, laneTop, right, laneTop + laneH, rule)
            val nodes = if (w > h) 6 else 4; val slot = cw / nodes
            val nh = laneH * .76f; val nw = min(nh / 1.8f, slot * .5f); val cy = laneTop + laneH / 2f
            for (i in 0 until nodes) {
                val cx = left + slot * (i + .5f)
                dashed(w * .007f) { roundBox(cx - nw / 2f, cy - nh / 2f, cx + nw / 2f, cy + nh / 2f, nw * .14f, strong) }
                if (i < nodes - 1) arrow(cx + nw / 2f + slot * .07f, cy, cx + slot - nw / 2f - slot * .07f, cy, rule)
            }
            val legend = h * .935f
            dotGrid(left, laneTop + laneH + h * .02f, right, legend - h * .03f, w / 30f)
            line(left, legend - h * .022f, right, legend - h * .022f)
            val s = min(h * .011f, w * .02f); val item = cw / 4f
            for (i in 0 until 4) {
                val x = left + i * item + s
                when (i) {
                    0 -> circle(x, legend, s, strong, width * 1.2f)
                    1 -> roundBox(x - s, legend - s * .8f, x + s, legend + s * .8f, s * .3f, strong, width * 1.2f)
                    2 -> { path.reset(); path.moveTo(x, legend - s); path.lineTo(x + s, legend); path.lineTo(x, legend + s); path.lineTo(x - s, legend); path.close(); paint.style = PaintStyle.STROKE; paint.color = strong; paint.strokeWidth = width * 1.2f; canvas.drawPath(path, paint) }
                    else -> arrow(x - s, legend, x + s, legend)
                }
                line(x + s * 2f, legend + s * .8f, left + (i + 1) * item - w * .03f, legend + s * .8f)
            }
        }

        /** Participant details, then tasks with a tick for success, a cross for failure, a 1-5 rating and the time taken. */
        fun usabilityTest() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val top = h * .095f; val bottom = h * .8f; val head = h * .04f
            val x1 = left + cw * .06f; val x4 = right - cw * .1f; val x3 = x4 - cw * .26f; val x2b = x3 - cw * .075f; val x2a = x2b - cw * .075f
            fill(left, top, right, top + head); box(left, top, right, bottom, strong); line(left, top + head, right, top + head, strong)
            line(x1, top, x1, bottom, strong); listOf(x2a, x2b, x3, x4).forEach { line(it, top, it, bottom) }
            val icon = head * .3f
            glyph(Glyph.Check, (x2a + x2b) / 2f, top + head / 2f, icon); glyph(Glyph.Cross, (x2b + x3) / 2f, top + head / 2f, icon)
            glyph(Glyph.Clock, (x4 + right) / 2f, top + head / 2f, icon)
            val rows = 8; val rowH = (bottom - top - head) / rows
            for (k in 0 until 5) number("${k + 1}", x3 + (x4 - x3) * (k + .5f) / 5f, top + head / 2f, min(head * .42f, w * .022f))
            for (r in 0 until rows) {
                val y = top + head + r * rowH
                if (r > 0) line(left, y, right, y)
                number("${r + 1}", (left + x1) / 2f, y + rowH / 2f, min(rowH * .3f, w * .024f))
                line(x1 + w * .015f, y + rowH * .45f, x2a - w * .015f, y + rowH * .45f, faint); line(x1 + w * .015f, y + rowH * .78f, x2a - w * .015f, y + rowH * .78f, faint)
                val side = min(rowH * .3f, w * .026f)
                checkbox((x2a + x2b) / 2f - side / 2f, y + rowH / 2f, side); checkbox((x2b + x3) / 2f - side / 2f, y + rowH / 2f, side)
                for (k in 0 until 5) circle(x3 + (x4 - x3) * (k + .5f) / 5f, y + rowH / 2f, min(rowH * .13f, (x4 - x3) / 14f), strong)
            }
            iconSection(left, h * .815f, right, h * .955f, Glyph.Bubble)
        }

        /** A frame for the design under review, then what works (+), what does not (-) and ideas. */
        fun designCritique() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val frameBottom = h * .37f
            dashed(w * .01f) { box(left, h * .095f, right, frameBottom, strong) }
            val gap = w * .02f; val col = (cw - gap * 2f) / 3f
            listOf(Glyph.Plus, Glyph.Minus, Glyph.Idea).forEachIndexed { i, kind ->
                val x = left + i * (col + gap); iconSection(x, frameBottom + h * .02f, x + col, h * .955f, kind, centred = true)
            }
        }

        // Code

        fun systemDesign() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val top = h * .095f; val bottom = h * .79f; val step = w / 30f
            box(left, top, right, bottom, strong)
            dotGrid(left + step * .5f, top + step * .5f, right - step * .5f, bottom - step * .5f, step)
            val mid = (left + right) / 2f
            iconSection(left, h * .81f, mid - w * .01f, h * .955f, Glyph.Plus); iconSection(mid + w * .01f, h * .81f, right, h * .955f, Glyph.Minus)
        }

        /** Table cards: a name band, then rows of key, column and type. */
        fun databaseTables() {
            val cols = if (w > h) 3 else 2; val cardRows = if (w > h) 2 else 3; val gap = w * .035f
            val top = h * .04f; val bottom = h * .96f
            val cardW = (cw - gap * (cols - 1)) / cols; val cardH = (bottom - top - gap * (cardRows - 1)) / cardRows
            for (i in 0 until cols * cardRows) {
                val x = left + (i % cols) * (cardW + gap); val y = top + (i / cols) * (cardH + gap)
                val band = min(cardH * .13f, h * .036f)
                fill(x, y, x + cardW, y + band); box(x, y, x + cardW, y + cardH, strong, width * 1.2f); line(x, y + band, x + cardW, y + band, strong)
                val rows = 8; val rowH = (cardH - band) / rows; val keyW = cardW * .13f; val typeX = x + cardW * .66f
                line(x + keyW, y + band, x + keyW, y + cardH); line(typeX, y + band, typeX, y + cardH)
                for (r in 1 until rows) line(x, y + band + r * rowH, x + cardW, y + band + r * rowH)
                glyph(Glyph.Key, x + keyW / 2f, y + band + rowH / 2f, min(keyW * .3f, rowH * .3f))
            }
        }

        /** Endpoints: a method box, the path, a box for the status, and lines for parameters and the response. */
        fun apiSheet() {
            boxRow(left, h * .035f, right, h * .075f, 2)
            val gap = lineGap; val top = h * .1f; val bottom = h * .955f
            val count = floor((bottom - top) / (gap * 3.6f)).toInt().coerceAtLeast(1); val block = (bottom - top) / count
            val pillH = gap * .8f; val pillW = cw * .14f; val pathLeft = left + pillW + cw * .03f; val status = right - cw * .1f
            for (i in 0 until count) {
                val y = top + i * block
                roundFill(left, y, left + pillW, y + pillH, pillH * .3f); roundBox(left, y, left + pillW, y + pillH, pillH * .3f)
                line(pathLeft, y + pillH, status - cw * .03f, y + pillH, strong)
                box(status, y, right, y + pillH, strong)
                ruledLines(pathLeft, right, y + pillH + gap, y + block - gap * .3f, gap)
            }
        }

        /** Details, priority 1-4, summary, numbered steps, expected (tick) beside actual (cross), environment, attachments. */
        fun bugReport() {
            iconHeader(h * .035f, h * .085f, Glyph.Bug)
            val py = h * .11f; val s = h * .011f
            glyph(Glyph.Warning, left + s, py, s)
            var x = left + s * 3.5f
            for (i in 0..3) { checkbox(x, py, s * 1.5f); number("${i + 1}", x + s * 2.6f, py, s * 1.35f); x += s * 5.5f }
            line(x + s, py + s * .75f, right, py + s * .75f)
            section(left, h * .135f, right, h * .24f, lineGap)
            val st = h * .255f; val sb = h * .52f; val band = h * .028f
            fill(left, st, right, st + band); box(left, st, right, sb, strong)
            val rows = 7; val rowH = (sb - st - band) / rows
            for (r in 0 until rows) {
                val y = st + band + (r + 1) * rowH - rowH * .25f
                number("${r + 1}", left + w * .03f, y - rowH * .25f, min(rowH * .4f, w * .022f)); line(left + w * .06f, y, right - w * .015f, y)
            }
            val mid = (left + right) / 2f
            iconSection(left, h * .535f, mid - w * .01f, h * .75f, Glyph.Check); iconSection(mid + w * .01f, h * .535f, right, h * .75f, Glyph.Cross)
            boxRow(left, h * .765f, right, h * .81f, 3)
            dashed(w * .01f) { box(left, h * .825f, right, h * .955f, strong) }
        }

        /** Done (tick), next (arrow) and blockers (warning). */
        fun standup() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            tabSection(h * .095f, h * .4f, Glyph.Check); tabSection(h * .415f, h * .72f, Glyph.Arrow); tabSection(h * .735f, h * .955f, Glyph.Warning)
        }

        /** Went well (+), did not (-), ideas, then actions with tick boxes. */
        fun retrospective() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val gap = w * .02f; val col = (cw - gap * 2f) / 3f
            listOf(Glyph.Plus, Glyph.Minus, Glyph.Idea).forEachIndexed { i, kind ->
                val x = left + i * (col + gap); iconSection(x, h * .095f, x + col, h * .7f, kind, centred = true)
            }
            val t = h * .72f; val b = h * .955f; val owner = right - cw * .2f
            val lines = bandBox(left, t, right, b, Glyph.Arrow)
            line(owner, lines, owner, b)
            glyph(Glyph.Person, (owner + right) / 2f, (t + lines) / 2f, (lines - t) * .32f)
            checkRows(left + w * .015f, owner - w * .02f, lines, b, lineGap)
        }

        // Architecture

        /** Rays from one vanishing point in the middle of the horizon to every side of the frame, and depth lines. */
        fun perspectiveOne() {
            val t = h * .04f; val b = h * .96f; val hz = t + (b - t) * .42f; val vx = (left + right) / 2f
            canvas.withClip(left, t, right, b) {
                val n = 16
                for (i in 0..n) {
                    val x = left + cw * i / n; line(vx, hz, x, t, faint); line(vx, hz, x, b, faint)
                    val y = t + (b - t) * i / n; line(vx, hz, left, y, faint); line(vx, hz, right, y, faint)
                }
                var f = 1f
                repeat(9) { f *= .7f; line(left, hz + (b - hz) * f, right, hz + (b - hz) * f, faint); line(left, hz - (hz - t) * f, right, hz - (hz - t) * f, faint) }
            }
            line(left, hz, right, hz, strong, width * 1.4f)
            paint.style = PaintStyle.FILL; paint.color = strong; canvas.drawCircle(vx, hz, width * 3f, paint)
            box(left, t, right, b, strong)
        }

        /** Two vanishing points at the ends of the horizon, rays fanning from each, verticals and a measuring line. */
        fun perspectiveTwo() {
            val t = h * .04f; val b = h * .96f; val hz = t + (b - t) * .45f; val span = b - t
            canvas.withClip(left, t, right, b) {
                val n = 12
                for (vp in listOf(left, right)) { val other = if (vp == left) right else left; for (j in -n / 2..n * 3 / 2) line(vp, hz, other, t + span * j / n, faint) }
                for (i in 1 until 12) dashed(w * .006f) { line(left + cw * i / 12f, t, left + cw * i / 12f, b, faint) }
            }
            line((left + right) / 2f, t, (left + right) / 2f, b, rule, width * 1.3f)
            line(left, hz, right, hz, strong, width * 1.4f)
            paint.style = PaintStyle.FILL; paint.color = strong
            canvas.drawCircle(left, hz, width * 3.5f, paint); canvas.drawCircle(right, hz, width * 3.5f, paint)
            box(left, t, right, b, strong)
        }

        /** Millimetre paper: 1, 5 and 10 mm lines, measured as if the page's short side were 210 mm (A4). */
        fun scaleGrid() {
            val mm = min(w, h) / 210f; val cm = mm * 10f
            val top = h * .07f; val bottom = h * .97f
            val cols = floor((w - cm * 2f) / cm).toInt().coerceAtLeast(1); val rows = floor((bottom - top) / cm).toInt().coerceAtLeast(1)
            val gl = (w - cols * cm) / 2f; val gr = gl + cols * cm; val gb = top + rows * cm
            boxRow(gl, h * .015f, gr, h * .055f, 3)
            if (mm >= 3f) {
                for (i in 0..cols * 10) if (i % 5 != 0) line(gl + i * mm, top, gl + i * mm, gb, faint, width * .6f)
                for (j in 0..rows * 10) if (j % 5 != 0) line(gl, top + j * mm, gr, top + j * mm, faint, width * .6f)
            }
            if (mm * 5f >= 4f) {
                for (i in 0..cols * 2) if (i % 2 == 1) line(gl + i * mm * 5f, top, gl + i * mm * 5f, gb, rule)
                for (j in 0..rows * 2) if (j % 2 == 1) line(gl, top + j * mm * 5f, gr, top + j * mm * 5f, rule)
            }
            for (i in 0..cols) line(gl + i * cm, top, gl + i * cm, gb, medium, width * 1.15f)
            for (j in 0..rows) line(gl, top + j * cm, gr, top + j * cm, medium, width * 1.15f)
            box(gl, top, gr, gb, strong)
        }

        /** A drawing sheet: 20 mm binding margin, a heavy frame with centring marks and grid zones, revisions and a title block. */
        fun titleBlock() {
            val mm = min(w, h) / 210f
            val fl = mm * 20f; val ft = mm * 10f; val fr = w - mm * 10f; val fb = h - mm * 10f
            val heavy = width * 2.2f
            line((fl + fr) / 2f, ft - mm * 6f, (fl + fr) / 2f, ft + mm * 3f, strong, heavy); line((fl + fr) / 2f, fb - mm * 3f, (fl + fr) / 2f, fb + mm * 6f, strong, heavy)
            line(fl - mm * 8f, (ft + fb) / 2f, fl + mm * 3f, (ft + fb) / 2f, strong, heavy); line(fr - mm * 3f, (ft + fb) / 2f, fr + mm * 6f, (ft + fb) / 2f, strong, heavy)
            val across = ((fr - fl) / (mm * 50f)).roundToInt().coerceAtLeast(2); val down = ((fb - ft) / (mm * 50f)).roundToInt().coerceAtLeast(2)
            val text = mm * 3f
            for (i in 0 until across) {
                val x = fl + (fr - fl) * i / across; val next = fl + (fr - fl) * (i + 1) / across
                if (i > 0) { line(x, ft - mm * 5f, x, ft); line(x, fb, x, fb + mm * 5f) }
                if (text >= 5f) { number("${i + 1}", (x + next) / 2f, ft / 2f, text, rule); number("${i + 1}", (x + next) / 2f, fb + (h - fb) / 2f, text, rule) }
            }
            for (j in 0 until down) {
                val y = ft + (fb - ft) * j / down; val next = ft + (fb - ft) * (j + 1) / down
                if (j > 0) { line(fl - mm * 5f, y, fl, y); line(fr, y, fr + mm * 5f, y) }
                if (text >= 5f) { number("${'A' + j}", fl - mm * 5f, (y + next) / 2f, text, rule); number("${'A' + j}", fr + mm * 5f, (y + next) / 2f, text, rule) }
            }
            box(fl, ft, fr, fb, strong, heavy)
            val bw = min(fr - fl, mm * 130f); val bh = mm * 42f; val bl = fr - bw; val bt = fb - bh
            val rh = mm * 5f; val rt = bt - rh * 4f
            fill(bl, bt - rh, fr, bt); box(bl, rt, fr, bt, strong, width * 1.4f)
            for (i in 1..3) line(bl, rt + i * rh, fr, rt + i * rh)
            listOf(bl + mm * 10f, bl + mm * 35f, fr - mm * 25f).forEach { line(it, rt, it, bt) }
            box(bl, bt, fr, fb, strong, width * 1.6f)
            val split = bl + bw * .64f; val titleBottom = bt + bh * .38f; val cellTop = bt + bh * .6f
            fill(bl, bt, split, titleBottom); line(bl, titleBottom, split, titleBottom, strong); line(split, bt, split, fb, strong, width * 1.2f)
            for (i in 1..2) line(bl, titleBottom + (fb - titleBottom) * i / 3f, split, titleBottom + (fb - titleBottom) * i / 3f)
            line((bl + split) / 2f, titleBottom, (bl + split) / 2f, fb)
            line(split, cellTop, fr, cellTop, strong); line((split + fr) / 2f, cellTop, (split + fr) / 2f, fb); fill((split + fr) / 2f, cellTop, fr, fb)
        }

        /** Numbered grid axes, a light grid, level lines with datum marks and label boxes, the ground with hatching, a title row. */
        fun elevationSheet() {
            val gx = right - cw * .15f; val ground = h * .78f; val top = h * .12f
            val axes = if (w > h) 7 else 5; val bubble = min(cw * .022f, h * .018f)
            faintGrid(left, top, gx, ground, (gx - left) / 24f)
            for (i in 0 until axes) {
                val x = left + (gx - left) * (i + .5f) / axes
                circle(x, h * .07f, bubble, strong); number("${i + 1}", x, h * .07f, bubble * 1.05f)
                dashed(w * .008f) { line(x, h * .07f + bubble, x, ground + h * .02f, rule) }
            }
            val s = min(cw * .012f, h * .008f)
            for (k in 0..4) {
                val y = ground - (ground - top) * k / 4.4f
                if (k > 0) dashed(w * .012f) { line(left, y, gx, y, medium) }
                val x = gx + cw * .035f
                line(gx, y, right, y, strong)
                path.reset(); path.moveTo(x - s, y - s * 1.5f); path.lineTo(x, y - s * 1.5f); path.lineTo(x, y); path.close()
                paint.style = PaintStyle.FILL; paint.color = strong; canvas.drawPath(path, paint)
                path.reset(); path.moveTo(x - s, y - s * 1.5f); path.lineTo(x + s, y - s * 1.5f); path.lineTo(x, y); path.close()
                paint.style = PaintStyle.STROKE; paint.strokeWidth = width; canvas.drawPath(path, paint)
                box(x + s * 1.8f, y - s * 3.6f, right, y - s * .6f)
            }
            val hatch = h * .022f
            canvas.withClip(left, ground, right, ground + hatch) {
                var hx = left - hatch; while (hx < right) { line(hx, ground + hatch, hx + hatch, ground, rule); hx += cw / 60f }
            }
            line(left, ground, right, ground, strong, width * 3f)
            boxRow(left, h * .85f, right, h * .905f, 3)
            scaleBar(left, h * .93f, cw * .3f, h * .01f)
        }

        /** A large site frame on faint dots; beside it north, a scale bar, a key (sun, wind, views, then swatches) and two boxes. */
        fun siteAnalysis() {
            val top = h * .04f; val bottom = h * .955f; val split = left + cw * .72f; val step = w / 30f
            box(left, top, split, bottom, strong, width * 1.3f)
            dotGrid(left + step * .5f, top + step * .5f, split - step * .5f, bottom - step * .5f, step)
            val cl = split + cw * .035f; val colW = right - cl; val cx = (cl + right) / 2f
            val nr = min(colW * .3f, h * .065f); val ny = top + nr * 1.75f
            letter("N", cx, top + nr * .3f, nr * .4f)
            circle(cx, ny, nr)
            path.reset(); path.moveTo(cx, ny - nr * .85f); path.lineTo(cx, ny + nr * .3f); path.lineTo(cx - nr * .42f, ny + nr * .62f); path.close()
            paint.style = PaintStyle.FILL; paint.color = strong; canvas.drawPath(path, paint)
            path.reset(); path.moveTo(cx, ny - nr * .85f); path.lineTo(cx + nr * .42f, ny + nr * .62f); path.lineTo(cx, ny + nr * .3f); path.lineTo(cx - nr * .42f, ny + nr * .62f); path.close()
            paint.style = PaintStyle.STROKE; paint.strokeWidth = width * 1.2f; paint.strokeJoin = PaintJoin.ROUND; canvas.drawPath(path, paint); paint.strokeJoin = PaintJoin.MITER
            scaleBar(cl, ny + nr + nr * .4f, colW, min(colW * .05f, h * .012f))
            val lt = ny + nr + nr * 1f; val lb = bottom - h * .13f
            val first = bandBox(cl, lt, right, lb, null)
            val rows = 10; val rowH = (lb - first) / rows
            val icons = listOf(Glyph.Sun, Glyph.Wind, Glyph.Eye)
            for (i in 0 until rows) {
                val y = first + (i + .5f) * rowH; val sw = min(rowH * .25f, colW * .07f)
                if (i < icons.size) glyph(icons[i], cl + colW * .15f, y, sw * 1.1f)
                else { val sx = cl + colW * .15f; box(sx - sw * 1.3f, y - sw, sx + sw * 1.3f, y + sw, strong) }
                line(cl + colW * .32f, y + sw, right - colW * .06f, y + sw)
            }
            boxRow(cl, lb + h * .015f, right, lb + h * .06f, 1)
            boxRow(cl, lb + h * .07f, right, bottom, 1)
        }

        // Teaching

        /** Details, objectives, materials with tick boxes, a timed plan, assessment beside homework, and a reflection. */
        fun lessonPlan() {
            boxRow(left, h * .035f, right, h * .075f, 4)
            iconSection(left, h * .09f, right, h * .2f, Glyph.Target)
            val mt = h * .215f; val mb = h * .32f; val mid = (left + right) / 2f
            val first = bandBox(left, mt, right, mb, Glyph.Pencil)
            checkRows(left + w * .015f, mid - w * .02f, first, mb, lineGap); checkRows(mid + w * .01f, right - w * .015f, first, mb, lineGap)
            val tt = h * .335f; val tb = h * .73f; val head = h * .03f; val timeX = left + cw * .14f; val resX = right - cw * .22f
            fill(left, tt, right, tt + head); box(left, tt, right, tb, strong); line(left, tt + head, right, tt + head, strong)
            line(timeX, tt, timeX, tb, strong); line(resX, tt, resX, tb)
            glyph(Glyph.Clock, (left + timeX) / 2f, tt + head / 2f, head * .32f); glyph(Glyph.Person, (timeX + resX) / 2f, tt + head / 2f, head * .32f)
            glyph(Glyph.Pencil, (resX + right) / 2f, tt + head / 2f, head * .32f)
            val rows = 7; val rowH = (tb - tt - head) / rows
            for (r in 1 until rows) line(left, tt + head + r * rowH, right, tt + head + r * rowH)
            iconSection(left, h * .745f, mid - w * .01f, h * .87f, Glyph.Check); iconSection(mid + w * .01f, h * .745f, right, h * .87f, Glyph.Home)
            iconSection(left, h * .885f, right, h * .955f, Glyph.Idea)
        }

        /** The board and the teacher's desk at the top, then numbered desks in rows with a chair behind each. */
        fun seatingChart() {
            val cx = (left + right) / 2f
            val bl = left + cw * .12f; val br = right - cw * .12f; val bt = h * .035f; val bb = h * .07f
            fill(bl, bt, br, bb); box(bl, bt, br, bb, strong, width * 1.3f)
            line(bl - cw * .02f, bb + h * .006f, br + cw * .02f, bb + h * .006f, strong, width * 2f)
            box(cx - cw * .12f, h * .1f, cx + cw * .12f, h * .145f, strong, width * 1.2f)
            val top = h * .19f; val bottom = h * .955f
            val cols = if (w > h) 7 else 5; val rows = if (w > h) 4 else 6
            val cellW = cw / cols; val cellH = (bottom - top) / rows
            val deskW = cellW * .84f; val deskH = min(cellH * .52f, deskW * .7f); val chairGap = deskH * .12f; val chairH = deskH * .3f
            for (r in 0 until rows) for (c in 0 until cols) {
                val x0 = left + c * cellW + (cellW - deskW) / 2f; val y0 = top + r * cellH + (cellH - deskH - chairGap - chairH) / 2f
                val band = deskH * .28f
                fill(x0, y0, x0 + deskW, y0 + band); box(x0, y0, x0 + deskW, y0 + deskH, strong)
                number("${r * cols + c + 1}", x0 + band * .75f, y0 + band / 2f, band * .6f)
                line(x0 + deskW * .1f, y0 + deskH * .75f, x0 + deskW * .9f, y0 + deskH * .75f)
                val mx = x0 + deskW / 2f
                roundBox(mx - deskW * .2f, y0 + deskH + chairGap, mx + deskW * .2f, y0 + deskH + chairGap + chairH, chairH * .35f, rule)
            }
        }

        /** Numbered names, many score columns under tall headings, and a total column; every fifth row is darker. */
        fun gradingGrid() {
            boxRow(left, h * .035f, right, h * .075f, 3)
            val top = h * .09f; val bottom = h * .96f; val head = h * .075f
            val x1 = left + cw * .05f; val sx = x1 + cw * .26f; val tx = right - cw * .08f
            val scores = if (w > h) 20 else 12; val sw = (tx - sx) / scores
            val rows = if (w > h) 20 else 30; val rowH = (bottom - top - head) / rows
            fill(left, top, right, top + head)
            // Slanted guides for writing the headings, and the row numbers, only where they can be read (not in a thumbnail).
            val digit = min(rowH * .45f, w * .02f)
            if (digit >= 5f) for (c in 0 until scores) line(sx + c * sw, top + head, sx + (c + 1) * sw, top, faint)
            for (c in 1 until scores) line(sx + c * sw, top, sx + c * sw, bottom)
            for (r in 1 until rows) line(left, top + head + r * rowH, right, top + head + r * rowH, if (r % 5 == 0) medium else rule)
            if (digit >= 5f) for (r in 0 until rows) number("${r + 1}", (left + x1) / 2f, top + head + (r + .5f) * rowH, digit)
            line(x1, top, x1, bottom); line(sx, top, sx, bottom, strong); line(tx, top, tx, bottom, strong)
            box(left, top, right, bottom, strong); line(left, top + head, right, top + head, strong)
        }

        // Science

        /** Engineering paper: a header strip, then a green grid of 35 squares across, heavier every fifth. */
        fun engineeringPaper() {
            val minor = if (legacy) { if (dark) Argb.rgb(66, 108, 86) else Argb.rgb(196, 226, 206) } else PagePaper.legible(paper, if (dark) Argb.rgb(66, 108, 86) else Argb.rgb(196, 226, 206), 1.15f, .5f)
            val major = if (legacy) { if (dark) Argb.rgb(108, 164, 132) else Argb.rgb(120, 178, 142) } else PagePaper.legible(paper, if (dark) Argb.rgb(108, 164, 132) else Argb.rgb(120, 178, 142), 1.5f, .5f)
            boxRow(left, h * .025f, right, h * .06f, 3)
            val cell = cw / 35f; val top = h * .075f
            val rows = (floor((h * .965f - top) / (cell * 5f)).toInt() * 5).coerceAtLeast(5); val bottom = top + rows * cell
            if (cell >= 4f) {
                for (i in 0..35) if (i % 5 != 0) line(left + i * cell, top, left + i * cell, bottom, minor)
                for (j in 0..rows) if (j % 5 != 0) line(left, top + j * cell, right, top + j * cell, minor)
            }
            for (i in 0..35 step 5) line(left + i * cell, top, left + i * cell, bottom, major, width * 1.2f)
            for (j in 0..rows step 5) line(left, top + j * cell, right, top + j * cell, major, width * 1.2f)
        }

        /** Semi-log paper: log cycles up the page, numbered 1-9, and a linear grid across. */
        fun logGraph() {
            boxRow(left, h * .025f, right, h * .06f, 3)
            val gl = left + cw * .05f; val top = h * .08f; val bottom = h * .96f
            val cycles = if (h > w) 3 else 2; val cycleH = (bottom - top) / cycles
            val cols = if (w > h) 30 else 20; val colW = (right - gl) / cols
            val digit = min(cycleH * .04f, cw * .02f)
            for (c in 0 until cycles) {
                val base = bottom - c * cycleH
                if (cycleH > 300f) for (k in 1..9) { val y = base - log10(k + .5f) * cycleH; line(gl, y, right, y, faint) }
                for (k in 1..9) {
                    val y = base - log10(k.toFloat()) * cycleH
                    line(gl, y, right, y, if (k == 1) medium else rule, if (k == 1) width * 1.3f else width)
                    if (digit >= 5f) number("$k", (left + gl) / 2f, y, digit, if (k == 1) strong else medium)
                }
            }
            for (c in 0..cols) line(gl + c * colW, top, gl + c * colW, bottom, if (c % 5 == 0) medium else rule, if (c % 5 == 0) width * 1.2f else width)
            line(gl, top, right, top, medium, width * 1.3f)
            if (digit >= 5f) number("1", (left + gl) / 2f, top, digit, strong)
        }

        /** Polar paper: rings, rays every 15 degrees with 5-degree ticks, and the angles printed every 30; two to a tall or wide page. */
        fun polarGraph() {
            val t = h * .04f; val b = h * .96f
            val stacked = h > w * 1.3f; val beside = w > h * 1.3f
            val count = if (stacked || beside) 2 else 1
            for (i in 0 until count) {
                val cx: Float; val cy: Float; val room: Float
                when {
                    stacked -> { val slot = (b - t) / 2f; cx = w / 2f; cy = t + slot * (i + .5f); room = min(cw, slot) }
                    beside -> { val slot = cw / 2f; cx = left + slot * (i + .5f); cy = (t + b) / 2f; room = min(slot, b - t) }
                    else -> { cx = w / 2f; cy = (t + b) / 2f; room = min(cw, b - t) }
                }
                val digit = room * .026f; val radius = room / 2f - digit * 2.4f
                for (ray in 0 until 72) {
                    val a = ray * 5f * kotlin.math.PI.toFloat() / 180f; val dx = cos(a); val dy = -sin(a)
                    when {
                        ray % 18 == 0 -> line(cx, cy, cx + dx * radius, cy + dy * radius, medium, width * 1.2f)
                        ray % 3 == 0 -> line(cx + dx * radius * .1f, cy + dy * radius * .1f, cx + dx * radius, cy + dy * radius)
                        else -> line(cx + dx * radius * .95f, cy + dy * radius * .95f, cx + dx * radius, cy + dy * radius)
                    }
                }
                for (k in 1..10) circle(cx, cy, radius * k / 10f, if (k == 10) strong else if (k == 5) medium else rule)
                if (digit >= 5f) for (deg in 0 until 360 step 30) {
                    val a = deg * kotlin.math.PI.toFloat() / 180f
                    number("$deg", cx + cos(a) * (radius + digit * 1.4f), cy - sin(a) * (radius + digit * 1.4f), digit, medium)
                }
            }
        }

        /** Coordinate planes from -10 to 10 with arrowed axes and unit ticks: six to a page. */
        fun coordinatePlane() {
            val cols = if (w > h) 3 else 2; val rows = if (w > h) 2 else 3
            val t = h * .04f; val b = h * .96f; val slotW = cw / cols; val slotH = (b - t) / rows
            val side = min(slotW, slotH) * .86f; val units = 20; val unit = side / units; val every = if (unit >= 4f) 1 else 2
            for (r in 0 until rows) for (c in 0 until cols) {
                val cx = left + slotW * (c + .5f); val cy = t + slotH * (r + .5f); val l = cx - side / 2f; val tp = cy - side / 2f
                for (i in 0..units step every) {
                    val edge = i == 0 || i == units
                    line(l + i * unit, tp, l + i * unit, tp + side, if (edge) rule else faint); line(l, tp + i * unit, l + side, tp + i * unit, if (edge) rule else faint)
                }
                val reach = side / 2f + unit * .9f
                arrow(cx - side / 2f, cy, cx + reach, cy, strong, width * 1.3f); arrow(cx + side / 2f, cy, cx - reach, cy, strong, width * 1.3f)
                arrow(cx, cy + side / 2f, cx, cy - reach, strong, width * 1.3f); arrow(cx, cy - side / 2f, cx, cy + reach, strong, width * 1.3f)
                if (unit >= 4f) for (i in 0..units) {
                    line(l + i * unit, cy - unit * .2f, l + i * unit, cy + unit * .2f, strong); line(cx - unit * .2f, tp + i * unit, cx + unit * .2f, tp + i * unit, strong)
                }
            }
        }

        // Music

        /** Rows of empty chord diagrams: a box for the name, room for open and muted marks, the nut, six strings and five frets. */
        fun chordBoxes() {
            val cols = if (w > h) 8 else 5; val top = h * .04f; val bottom = h * .96f
            val cellW = cw / cols; val cellH = cellW * 1.45f
            val rows = floor((bottom - top) / cellH).toInt().coerceAtLeast(1); val spare = (bottom - top - rows * cellH) / rows
            for (r in 0 until rows) for (c in 0 until cols) {
                val cx = left + cellW * (c + .5f); val y0 = top + r * (cellH + spare) + spare / 2f
                val dw = cellW * .6f; val sp = dw / 5f; val fret = sp * 1.3f
                val nameTop = y0 + cellW * .04f; val nameBottom = nameTop + cellW * .16f
                fill(cx - dw * .6f, nameTop, cx + dw * .6f, nameBottom); box(cx - dw * .6f, nameTop, cx + dw * .6f, nameBottom)
                val nut = nameBottom + sp * 1.2f
                for (f in 1..5) line(cx - dw / 2f, nut + f * fret, cx + dw / 2f, nut + f * fret, strong)
                for (s in 0..5) line(cx - dw / 2f + s * sp, nut, cx - dw / 2f + s * sp, nut + 5f * fret, strong)
                line(cx - dw / 2f - width, nut, cx + dw / 2f + width, nut, strong, width * 3f)
            }
        }

        /** Five-line staves with the percussion clef and four bars each. */
        fun drumStaff() {
            val g = w * .02f; val staff = g * 4f; val pitch = staff + g * 4.5f
            var top = h * .08f
            while (top + staff <= h * .95f) {
                for (s in 0..4) line(left, top + s * g, right, top + s * g)
                for (x in listOf(left, right)) line(x, top, x, top + staff, strong, width * 1.4f)
                for (i in 1..3) line(left + cw * i / 4f, top, left + cw * i / 4f, top + staff, strong)
                fill(left + g * .9f, top + g, left + g * 1.3f, top + g * 3f, strong); fill(left + g * 1.7f, top + g, left + g * 2.1f, top + g * 3f, strong)
                top += pitch
            }
        }

        // Work

        /** Case notes: case details, a dated column beside the notes, and next steps with due dates. */
        fun caseNotes() {
            iconHeader(h * .035f, h * .085f, Glyph.Scales)
            boxRow(left, h * .095f, right, h * .13f, 2)
            val t = h * .145f; val b = h * .765f; val band = h * .028f; val split = left + cw * .27f
            fill(left, t, right, t + band); box(left, t, right, b, strong); line(split, t, split, b, strong); line(left, t + band, right, t + band, strong)
            glyph(Glyph.Calendar, (left + split) / 2f, t + band / 2f, band * .32f)
            letter("§", split + band * .8f, t + band / 2f, band * .62f)
            ruledLines(left + w * .015f, right - w * .015f, t + band + lineGap, b - w / 120f, lineGap)
            val nt = h * .78f; val nb = h * .955f; val due = right - cw * .18f
            val first = bandBox(left, nt, right, nb, Glyph.Arrow)
            line(due, first, due, nb); glyph(Glyph.Calendar, (due + right) / 2f, (nt + first) / 2f, (first - nt) * .32f)
            checkRows(left + w * .015f, due - w * .02f, first, nb, lineGap)
        }

        /** Client intake: contact rows, the kind of matter as tick boxes, the facts, fees and conflict check, consent and signature. */
        fun clientIntake() {
            iconHeader(h * .035f, h * .085f, Glyph.Person)
            val ct = h * .1f; val cb = h * .33f; val mid = (left + right) / 2f
            val first = bandBox(left, ct, right, cb, Glyph.Device)
            val rows = 5; val rowH = (cb - first) / rows
            for (col in 0..1) {
                val x0 = if (col == 0) left + w * .015f else mid + w * .015f; val x1 = if (col == 0) mid - w * .015f else right - w * .015f
                val lw = (x1 - x0) * .26f
                for (r in 0 until rows) {
                    val y = first + (r + 1) * rowH - rowH * .22f
                    fill(x0, y - rowH * .5f, x0 + lw, y); line(x0 + lw + w * .01f, y, x1, y)
                }
            }
            val mt = h * .345f; val mb = h * .45f
            val firstMatter = bandBox(left, mt, right, mb, Glyph.Scales)
            val third = cw / 3f; val side = min(h * .012f, w * .022f)
            for (i in 0 until 6) {
                val x = left + w * .015f + (i % 3) * third; val y = firstMatter + (mb - firstMatter) * ((i / 3) + .5f) / 2f
                checkbox(x, y, side); line(x + side * 1.8f, y + side / 2f, x + third - w * .03f, y + side / 2f)
            }
            iconSection(left, h * .465f, right, h * .725f, Glyph.Bubble)
            boxRow(left, h * .74f, right, h * .79f, 3)
            checkRows(left + w * .015f, right, h * .795f, h * .885f, lineGap)
            glyph(Glyph.Pencil, left + w * .02f, h * .93f, w * .014f)
            line(left + w * .05f, h * .945f, left + cw * .6f, h * .945f, strong)
            box(right - cw * .3f, h * .905f, right, h * .95f)
        }

        /** Action items: tick, number, the task, an owner box and a due box on every row. */
        fun actionItems() {
            iconHeader(h * .035f, h * .085f, Glyph.Arrow)
            val top = h * .1f; val bottom = h * .96f; val head = h * .036f
            val x1 = left + cw * .07f; val x2 = x1 + cw * .06f; val x4 = right - cw * .15f; val x3 = x4 - cw * .2f
            fill(left, top, right, top + head); box(left, top, right, bottom, strong); line(left, top + head, right, top + head, strong)
            line(x1, top, x1, bottom, strong); listOf(x2, x3, x4).forEach { line(it, top, it, bottom) }
            glyph(Glyph.Check, (left + x1) / 2f, top + head / 2f, head * .3f); glyph(Glyph.Person, (x3 + x4) / 2f, top + head / 2f, head * .3f)
            glyph(Glyph.Calendar, (x4 + right) / 2f, top + head / 2f, head * .3f)
            val rows = ((bottom - top - head) / (h * .045f)).toInt().coerceAtLeast(4); val rowH = (bottom - top - head) / rows
            val inset = cw * .015f; val side = min(rowH * .38f, w * .026f)
            for (r in 0 until rows) {
                val y = top + head + r * rowH
                if (r > 0) line(left, y, right, y)
                checkbox((left + x1) / 2f - side / 2f, y + rowH / 2f, side)
                number("${r + 1}", (x1 + x2) / 2f, y + rowH / 2f, min(rowH * .36f, w * .022f), medium)
                roundBox(x3 + inset, y + rowH * .2f, x4 - inset, y + rowH * .8f, rowH * .12f, rule)
                roundBox(x4 + inset, y + rowH * .2f, right - inset, y + rowH * .8f, rowH * .12f, rule)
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
            fill(-length / 2f, -breadth / 2f, length / 2f, breadth / 2f, if (dark) Argb.argb(20, 255, 255, 255) else if (legacy) Argb.argb(28, 47, 122, 104) else Argb.argb(24, 0, 0, 0))
            paint.strokeWidth = (width * 1.5f) / scale
            lines()
            paint.strokeWidth = oldWidth
            canvas.restore()
        }

        private fun courtLine(x1: Float, y1: Float, x2: Float, y2: Float) = line(x1, y1, x2, y2, strong, paint.strokeWidth)
        private fun courtBox(l: Float, t: Float, r: Float, b: Float) = box(l, t, r, b, strong, paint.strokeWidth)
        private fun courtCircle(x: Float, y: Float, r: Float) = circle(x, y, r, strong, paint.strokeWidth)
        private fun courtArc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) {
            paint.style = PaintStyle.STROKE; paint.color = strong
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, start, sweep, false, paint)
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
            val sweep = (asin((straight / radius).toDouble()) * 180.0 / kotlin.math.PI).toFloat()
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
