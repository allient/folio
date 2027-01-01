package com.allient.folio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.DashPathEffect
import android.graphics.Typeface
import java.io.File

/** No paper at all: the ink lies over what is under the view. Never stored with a page. */
internal const val CLEAR_PAPER = HighlightGround.CLEAR

/** One renderer for the editor, page thumbnails, PNG and PDF output. */
internal object NotebookRenderer {
    private class Scratch {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val path = Path()
        val bounds = RectF()
        val ink = JetpackInkEngine()
    }
    // Exports run on workers; mutable drawing scratch and native Ink caches are thread confined.
    private val local = ThreadLocal.withInitial { Scratch() }

    /** Lays highlighter ink on the page so that what is under it stays as dark as it is ([HighlightGround]); before Android 10 it is painted. */
    val multiply: Paint? = if (android.os.Build.VERSION.SDK_INT >= 29) Paint().apply { blendMode = android.graphics.BlendMode.MULTIPLY } else null

    fun drawPage(canvas: Canvas, page: NotebookPage, width: Int, height: Int, filesDir: File? = null,
                 allowImageDecode: Boolean = true, ink: JetpackInkEngine? = null, viewportZoom: Float = 1f,
                 imageBitmaps: Map<String, android.graphics.Bitmap>? = null, drawBackground: Boolean = true, covers: Boolean = true,
                 sharp: Map<String, PicturePart> = emptyMap(), ground: HighlightGround? = null) {
        val highlights by lazy(LazyThreadSafetyMode.NONE) { ground ?: HighlightGround(page) { image -> PictureTone.dark(if (imageBitmaps != null) imageBitmaps[image.path] else NotebookImageStore.get(image.path, filesDir, allowImageDecode)) } }
        val w = width.toFloat()
        val h = height.toFloat()
        if (drawBackground && page.template != CLEAR_PAPER && !page.template.startsWith("inf-")) { canvas.drawColor(PagePaper.argb(page.paperColor)); drawPageTemplate(AndroidPageCanvas(canvas), page.template, w, h, page.paperColor) }
        val scratch = local.get()!!
        for (layer in page.layers) {
            if (!layer.visible) continue
            // Images, notes and text are stacked by their z; ink sits at a fixed level between them.
            val objects = PageOrder.objects(page, layer.id)
            for (item in objects) if (PageOrder.z(item) < PageOrder.INK) drawObject(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps, sharp)
            // A big canvas skips the ink that is not in the clip (the view, when this draws to the screen).
            val clip = if (page.strokes.size >= CULL_MIN_STROKES) canvas.clipBounds else null
            val strokes = page.strokes.filter { it.layerId == layer.id && (clip == null || strokeInView(it, clip, w, h)) }
            drawStrokes(canvas, strokes, w, h, { it.brush == HighlightGround.HIGHLIGHTER && highlights.multiplies(it) }) { drawStroke(canvas, it, w, h, ink, viewportZoom) }
            for (item in objects) if (PageOrder.z(item) >= PageOrder.INK) drawObject(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps, sharp)
        }
        if (covers) drawCovers(canvas, page, w, h)
    }

    /**
     * Study covers, over everything else on the page. Outside study mode (and in thumbnails and exports) a cover is a faint
     * tint with a dashed edge, so what it covers still shows; while [studying] it is solid with a question mark until it is
     * [revealed], and then only its dashed edge stays.
     */
    /** [current] is the card a flashcard review asks now: drawn in [CoverAsked] with a heavier edge so it stands out. */
    fun drawCovers(canvas: Canvas, page: NotebookPage, w: Float, h: Float, studying: Boolean = false, revealed: Set<String> = emptySet(), current: String? = null) {
        val hiddenLayers = page.layers.filterNot { it.visible }.map { it.id }.toSet()
        val covers = page.blocks.filter { it.kind == InkBlock.Cover && it.layerId !in hiddenLayers }.sortedBy { it.z }
        if (covers.isEmpty()) return
        val paint = local.get()!!.paint.apply { reset(); isAntiAlias = true }
        val dash = android.graphics.DashPathEffect(floatArrayOf(w * .012f, w * .008f), 0f)
        covers.forEach { cover ->
            val left = cover.x * w; val top = cover.y * h; val right = (cover.x + cover.width) * w; val bottom = (cover.y + cover.height) * h
            val colour = if (cover.id == current) CoverAsked else if (cover.fill == 0) CoverFill else cover.fill
            val radius = minOf(minOf(right - left, bottom - top) * .12f, w * .014f) // a tall cover's corners never uncover what is under it
            if (studying && cover.id !in revealed) {
                paint.style = Paint.Style.FILL; paint.pathEffect = null; paint.color = colour
                canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
                paint.color = if (cover.id == current) Color.argb(190, 40, 34, 12) else Color.argb(170, 255, 255, 255); paint.textAlign = Paint.Align.CENTER; paint.isFakeBoldText = true
                paint.textSize = minOf(bottom - top, right - left) * .55f
                canvas.drawText("?", (left + right) / 2f, (top + bottom) / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
                paint.isFakeBoldText = false; paint.textAlign = Paint.Align.LEFT
            } else if (!studying) {
                paint.style = Paint.Style.FILL; paint.pathEffect = null; paint.color = Color.argb(56, Color.red(colour), Color.green(colour), Color.blue(colour))
                canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
            }
            paint.style = Paint.Style.STROKE; paint.strokeWidth = (w * if (cover.id == current) .006f else .003f).coerceAtLeast(1f); paint.color = colour
            paint.pathEffect = if (cover.id == current) null else dash
            if (!studying || cover.id in revealed || cover.id == current) canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
            paint.pathEffect = null
        }
    }

    private fun drawObject(canvas: Canvas, item: Any, w: Float, h: Float, scratch: Scratch, filesDir: File?, allowImageDecode: Boolean,
                           imageBitmaps: Map<String, android.graphics.Bitmap>?, sharp: Map<String, PicturePart>) {
        when (item) {
            is InkImage -> drawImage(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps, sharp)
            is InkBlock -> drawBlock(canvas, item, w, h)
            is InkText -> if (item.kind != "plain") drawEmbedCard(canvas, item, w, h, scratch) else drawText(canvas, item, w, h, scratch)
        }
    }

    private fun drawImage(canvas: Canvas, image: InkImage, w: Float, h: Float, scratch: Scratch, filesDir: File?, allowImageDecode: Boolean,
                          imageBitmaps: Map<String, android.graphics.Bitmap>?, sharp: Map<String, PicturePart>) {
        val bitmap = (if (imageBitmaps != null) imageBitmaps[image.path] else NotebookImageStore.get(image.path, filesDir, allowImageDecode)) ?: return
        scratch.bounds.set(image.x * w, image.y * h, (image.x + image.width) * w, (image.y + image.height) * h)
        val transformed = image.rotation != 0f || image.flipX || image.flipY
        if (transformed) {
            canvas.save()
            canvas.rotate(image.rotation, scratch.bounds.centerX(), scratch.bounds.centerY())
            canvas.scale(if (image.flipX) -1f else 1f, if (image.flipY) -1f else 1f, scratch.bounds.centerX(), scratch.bounds.centerY())
        }
        canvas.drawBitmap(bitmap, null, scratch.bounds, scratch.imagePaint)
        sharp[image.id]?.let { part ->
            val left = image.x * w; val top = image.y * h; val width = image.width * w; val height = image.height * h
            scratch.bounds.set(left + part.place.left * width, top + part.place.top * height, left + part.place.right * width, top + part.place.bottom * height)
            canvas.drawBitmap(part.bitmap, null, scratch.bounds, scratch.imagePaint)
        }
        if (transformed) canvas.restore()
    }

    private fun drawText(canvas: Canvas, text: InkText, w: Float, h: Float, scratch: Scratch) {
        val paint = scratch.paint
        paint.reset(); paint.isAntiAlias = true; paint.color = text.color; paint.textSize = text.size * w / 600f
        paint.typeface = InkTextTypefaces.typeface(text); paint.isUnderlineText = text.underline
        paint.textAlign = when (text.alignment) { "Center" -> Paint.Align.CENTER; "End" -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
        val transformed = text.rotation != 0f || text.flipX || text.flipY
        if (transformed) {
            canvas.save()
            canvas.rotate(text.rotation, text.x * w, text.y * h)
            canvas.scale(if (text.flipX) -1f else 1f, if (text.flipY) -1f else 1f, text.x * w, text.y * h)
        }
        // Walk newline offsets rather than creating a list of lines during every recording.
        var start = 0; var line = 0; val spacing = paint.fontSpacing * text.lineSpacing.coerceIn(.6f, 2.5f)
        while (start <= text.text.length) {
            val end = text.text.indexOf('\n', start).let { if (it < 0) text.text.length else it }
            val baseline = text.y * h + line * spacing
            if (text.runs.isEmpty()) canvas.drawText(text.text, start, end, text.x * w, baseline, paint) else StyledWords.draw(canvas, text, start, end, text.x * w, baseline, paint)
            if (end == text.text.length) break
            start = end + 1; line++
        }
        if (transformed) canvas.restore()
    }

    /** Embedded links, recordings, and dates use the same geometry in the editor and exports. */
    private fun drawEmbedCard(canvas: Canvas, text: InkText, w: Float, h: Float, scratch: Scratch) {
        val left = text.x * w
        val top = text.y * h
        val cardWidth = text.boxWidth.coerceIn(.08f, 1f) * w
        val cardHeight = h * (.055f * (text.size / 22f)).coerceIn(.035f, .16f)
        val right = left + cardWidth
        val bottom = top + cardHeight
        val radius = cardHeight * .18f
        val paint = scratch.paint.apply { reset(); isAntiAlias = true }
        paint.color = CardColours.paper(text)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        paint.color = CardColours.ink(text)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (w * .0017f).coerceAtLeast(1f)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)

        val iconX = left + cardHeight * .48f
        val iconY = top + cardHeight * .5f
        val iconR = cardHeight * .19f
        paint.strokeWidth = (w * .0022f).coerceAtLeast(1f)
        when (text.kind) {
            "audio" -> {
                paint.style = Paint.Style.FILL
                val path = scratch.path.apply {
                    rewind()
                    moveTo(iconX - iconR * .6f, iconY - iconR)
                    lineTo(iconX + iconR, iconY)
                    lineTo(iconX - iconR * .6f, iconY + iconR)
                    close()
                }
                canvas.drawPath(path, paint)
            }
            "timestamp" -> {
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(iconX - iconR, iconY - iconR, iconX + iconR, iconY + iconR, iconR * .16f, iconR * .16f, paint)
                canvas.drawLine(iconX - iconR, iconY - iconR * .35f, iconX + iconR, iconY - iconR * .35f, paint)
                canvas.drawLine(iconX - iconR * .45f, iconY - iconR * 1.2f, iconX - iconR * .45f, iconY - iconR * .75f, paint)
                canvas.drawLine(iconX + iconR * .45f, iconY - iconR * 1.2f, iconX + iconR * .45f, iconY - iconR * .75f, paint)
            }
            else -> {
                paint.style = Paint.Style.STROKE
                canvas.drawCircle(iconX - iconR * .55f, iconY + iconR * .42f, iconR * .7f, paint)
                canvas.drawCircle(iconX + iconR * .55f, iconY - iconR * .42f, iconR * .7f, paint)
                canvas.drawLine(iconX - iconR * .22f, iconY + iconR * .15f, iconX + iconR * .22f, iconY - iconR * .15f, paint)
            }
        }

        val actionX = right - cardHeight * .45f
        paint.style = Paint.Style.STROKE
        if (text.kind == "audio") {
            canvas.drawCircle(actionX, iconY, iconR * .88f, paint)
            val path = scratch.path.apply {
                rewind(); moveTo(actionX - iconR * .25f, iconY - iconR * .45f)
                lineTo(actionX + iconR * .48f, iconY)
                lineTo(actionX - iconR * .25f, iconY + iconR * .45f)
                close()
            }
            paint.style = Paint.Style.FILL
            canvas.drawPath(path, paint)
        } else if (text.kind != "timestamp") {
            canvas.drawLine(actionX - iconR * .5f, iconY + iconR * .45f, actionX + iconR * .5f, iconY - iconR * .45f, paint)
            canvas.drawLine(actionX - iconR * .1f, iconY - iconR * .45f, actionX + iconR * .5f, iconY - iconR * .45f, paint)
            canvas.drawLine(actionX + iconR * .5f, iconY - iconR * .45f, actionX + iconR * .5f, iconY + iconR * .1f, paint)
        }

        paint.style = Paint.Style.FILL
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        paint.textSize = (cardHeight * .39f).coerceAtLeast(1f)
        val labelLeft = left + cardHeight * .83f
        val labelRight = if (text.kind == "timestamp") right - cardHeight * .20f else right - cardHeight * .83f
        val available = (labelRight - labelLeft).coerceAtLeast(0f)
        val label = text.text.replace('\n', ' ')
        val count = paint.breakText(label, true, available, null)
        val visible = if (count < label.length) {
            val shortCount = paint.breakText(label, true, (available - paint.measureText("…")).coerceAtLeast(0f), null)
            label.take(shortCount) + "…"
        } else label
        canvas.drawText(visible, labelLeft, iconY - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    /** A 3D solid or a stamp: its fill ([SolidPen.fills]), visible edges in the stroke's line style, hidden edges dashed. */
    private fun drawSolid(canvas: Canvas, stroke: InkStroke, width: Float, height: Float) {
        val paint = local.get()!!.paint.apply {
            reset(); isAntiAlias = true; strokeWidth = (stroke.width * width / 600f).coerceAtLeast(.5f)
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        if (stroke.filled) {
            val outlines = SolidPen.fills(stroke.points)
            if (outlines.isNotEmpty()) {
                val fill = Path().apply { for (outline in outlines) { moveTo(outline[0].x * width, outline[0].y * height); outline.drop(1).forEach { lineTo(it.x * width, it.y * height) }; close() } }
                paint.style = Paint.Style.FILL; paint.color = stroke.fillColor ?: stroke.color; canvas.drawPath(fill, paint)
            }
        }
        val edges = Path(); val hidden = Path()
        var previous: InkPoint? = null; var run = -1f
        for (point in stroke.points) {
            if (point.pressure == SolidPen.SILHOUETTE) { previous = null; continue }
            val from = previous
            if (from != null && point.pressure != SolidPen.LIFT) {
                val path = if (point.pressure == SolidPen.HIDDEN) hidden else edges
                // Continuing runs stay one path so dashes flow around curves instead of restarting on each segment.
                if (run != point.pressure) path.moveTo(from.x * width, from.y * height)
                path.lineTo(point.x * width, point.y * height)
            }
            run = point.pressure; previous = point
        }
        paint.style = Paint.Style.STROKE; paint.color = stroke.color
        val unit = paint.strokeWidth.coerceAtLeast(1f)
        paint.pathEffect = when (stroke.lineStyle) {
            "dotted" -> DashPathEffect(floatArrayOf(unit, unit * 2.4f), 0f)
            "dashed" -> DashPathEffect(floatArrayOf(unit * 6f, unit * 4f), 0f)
            "dashdot" -> DashPathEffect(floatArrayOf(unit * 6f, unit * 3f, unit, unit * 3f), 0f)
            else -> null
        }
        canvas.drawPath(edges, paint)
        paint.pathEffect = DashPathEffect(floatArrayOf(unit * 3f, unit * 3f), 0f)
        canvas.drawPath(hidden, paint); paint.pathEffect = null
    }

    /**
     * Draws [strokes] in their order with [draw], the [multiplied] ones multiplied with the page. A layer for each of them made a
     * page with hundreds of highlights slow while zoomed in, so those close together share one. A stroke that touches none of the
     * waiting ones looks the same drawn before or after them.
     */
    fun drawStrokes(canvas: Canvas, strokes: List<InkStroke>, width: Float, height: Float, multiplied: (InkStroke) -> Boolean, draw: (InkStroke) -> Unit) {
        val blend = multiply
        if (blend == null || strokes.none(multiplied)) { strokes.forEach(draw); return }
        fun box(stroke: InkStroke) = stroke.bounds.let { b -> val pad = stroke.width * width / 600f * .75f + 1f; RectF(b.left * width - pad, b.top * height - pad, b.right * width + pad, b.bottom * height + pad) }
        val waiting = mutableListOf<InkStroke>(); val boxes = mutableListOf<RectF>(); val whole = RectF(); var covered = 0f
        fun flush() {
            if (waiting.isEmpty()) return
            val room = waiting.maxOf { it.width } * width / 600f
            canvas.saveLayer(whole.left - room, whole.top - room, whole.right + room, whole.bottom + room, blend); waiting.forEach(draw); canvas.restore()
            waiting.clear(); boxes.clear(); covered = 0f
        }
        for (stroke in strokes) {
            if (stroke.points.isEmpty()) continue
            val box = box(stroke)
            if (!multiplied(stroke)) { if (boxes.any { RectF.intersects(it, box) }) flush(); draw(stroke); continue }
            val area = box.width() * box.height()
            if (waiting.isNotEmpty()) {
                val joined = RectF(whole).apply { union(box) }
                // Far apart, one layer would be mostly empty and as big as the page.
                if (joined.width() * joined.height() > 3f * (covered + area)) flush() else whole.set(joined)
            }
            if (waiting.isEmpty()) whole.set(box)
            waiting += stroke; boxes += box; covered += area
        }
        flush()
    }

    fun drawStroke(canvas: Canvas, stroke: InkStroke, width: Float, height: Float, ink: JetpackInkEngine? = null, viewportZoom: Float = 1f, multiplied: Boolean = false) {
        if (stroke.points.isEmpty()) return
        if (multiplied) { drawStrokes(canvas, listOf(stroke), width, height, { true }) { drawStroke(canvas, it, width, height, ink, viewportZoom) }; return }
        if (SolidPen.isCoded(stroke)) { drawSolid(canvas, stroke, width, height); return }
        if (stroke.engine == "shape-v1") {
            val scratch = local.get()!!
            val path = scratch.path.apply {
                rewind(); moveTo(stroke.points.first().x * width, stroke.points.first().y * height)
                for (i in 1 until stroke.points.size) lineTo(stroke.points[i].x * width, stroke.points[i].y * height)
                if (stroke.filled) close()
            }
            val paint = scratch.paint.apply {
                reset(); isAntiAlias = true; color = stroke.color; strokeWidth = (stroke.width * width / 600f).coerceAtLeast(.5f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND; style = if (stroke.filled) Paint.Style.FILL else Paint.Style.STROKE
            }
            if (stroke.filled) { paint.color = stroke.fillColor ?: stroke.color; canvas.drawPath(path, paint) }
            paint.color = stroke.color
            paint.style = Paint.Style.STROKE
            val unit = paint.strokeWidth.coerceAtLeast(1f)
            paint.pathEffect = when (stroke.lineStyle) {
                "dotted" -> DashPathEffect(floatArrayOf(unit, unit * 2.4f), 0f)
                "dashed" -> DashPathEffect(floatArrayOf(unit * 6f, unit * 4f), 0f)
                "dashdot" -> DashPathEffect(floatArrayOf(unit * 6f, unit * 3f, unit, unit * 3f), 0f)
                else -> null
            }
            canvas.drawPath(path, paint); paint.pathEffect = null
            return
        }
        if (JetpackInkEngine.supports(stroke.engine) && !stroke.filled) {
            (ink ?: local.get()!!.ink).draw(canvas, stroke, width, height, viewportZoom)
            return
        }
        val scratch = local.get()!!
        val paint = scratch.paint.apply {
            reset(); isAntiAlias = true
            color = stroke.color
            style = Paint.Style.STROKE
            strokeCap = if (stroke.brush == "Highlighter" && !JetpackInkEngine.roundHighlighter(stroke.variant)) Paint.Cap.SQUARE else Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (stroke.filled && stroke.points.size >= 3) {
            val path = scratch.path.apply {
                rewind()
                moveTo(stroke.points.first().x * width, stroke.points.first().y * height)
                for (i in 1 until stroke.points.size) { val p = stroke.points[i]; lineTo(p.x * width, p.y * height) }
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = stroke.fillColor ?: stroke.color
            canvas.drawPath(path, paint)
            if (stroke.engine == FilledInkEraser.FORMAT) return
            paint.style = Paint.Style.STROKE
            paint.color = stroke.color
        }
        fun thickness(p: Float): Float {
            val pressure = p.coerceIn(0f, 1f)
            val factor = when (stroke.brush) {
                "Fineliner", "Highlighter" -> 1f
                "Fountain pen" -> .15f + .85f * pressure
                "Brush pen" -> .08f + .92f * pressure * pressure
                else -> .35f + .65f * pressure
            }
            return stroke.width * width / 600f * factor
        }
        fun pencilOpacity(p: Float) {
            if (stroke.brush == "Pencil") paint.alpha = (Color.alpha(stroke.color) * (.35f + .65f * p.coerceIn(0f, 1f))).toInt()
        }
        if (stroke.brush == "Highlighter" && stroke.points.size > 1) {
            val path = scratch.path.apply {
                rewind()
                moveTo(stroke.points.first().x * width, stroke.points.first().y * height)
                for (i in 1 until stroke.points.size) { val p = stroke.points[i]; lineTo(p.x * width, p.y * height) }
            }
            paint.strokeWidth = thickness(1f)
            canvas.drawPath(path, paint)
            return
        }
        if (stroke.points.size == 1) {
            val point = stroke.points.first()
            paint.strokeWidth = thickness(point.pressure)
            pencilOpacity(point.pressure)
            canvas.drawPoint(point.x * width, point.y * height, paint)
        }
        for (index in 1 until stroke.points.size) {
            val a = stroke.points[index - 1]; val b = stroke.points[index]
            paint.strokeWidth = thickness((a.pressure + b.pressure) / 2f)
            pencilOpacity((a.pressure + b.pressure) / 2f)
            canvas.drawLine(a.x * width, a.y * height, b.x * width, b.y * height, paint)
        }
    }

    /** Unbounded paper for infinite canvases. Fills the background and draws only the visible world rectangle; spacing doubles when zoomed out so density stays readable. */
    fun drawInfinitePattern(canvas: Canvas, template: String, width: Float, left: Float, top: Float, right: Float, bottom: Float, zoom: Float) {
        val paper = com.allient.folio.InfinitePaper.parse(template) ?: return
        if (width <= 0f) return
        val z = zoom.coerceAtLeast(.01f)
        canvas.drawColor(paper.background)
        if (paper.pattern == "blank") return
        var gap = width * paper.gapFraction
        while (gap * zoom < 8f) gap *= 2f
        // The three old papers keep their exact greys; any other paper's marks come from its own colour and always show.
        val marks = PagePaper.canvasMarks(paper.color)
        val ink = marks.dot; val major = marks.major; val rule = marks.rule
        val paint = local.get()!!.paint.apply { reset(); isAntiAlias = true; color = rule; strokeCap = Paint.Cap.ROUND; strokeWidth = 1f / z }
        val x0 = kotlin.math.floor(left / gap) * gap; val y0 = kotlin.math.floor(top / gap) * gap
        when (paper.pattern) {
            "dots" -> {
                paint.color = ink; paint.strokeWidth = (2.2f / z).coerceAtLeast(width / 800f)
                var y = y0; while (y <= bottom) { var x = x0; while (x <= right) { canvas.drawPoint(x, y, paint); x += gap }; y += gap }
            }
            "lines" -> { var y = y0; while (y <= bottom) { canvas.drawLine(left, y, right, y, paint); y += gap } }
            else -> {
                var y = y0; while (y <= bottom) { canvas.drawLine(left, y, right, y, paint.also { it.color = if (paper.pattern == "sheet" && kotlin.math.round(y / gap).toLong() % 5L == 0L) major else rule }); y += gap }
                var x = x0; while (x <= right) { canvas.drawLine(x, top, x, bottom, paint.also { it.color = if (paper.pattern == "sheet" && kotlin.math.round(x / gap).toLong() % 5L == 0L) major else rule }); x += gap }
            }
        }
    }

    /** Tables and sticky notes sit under ink so pen strokes write over them. */
    fun drawBlock(canvas: Canvas, block: InkBlock, w: Float, h: Float) {
        val left = block.x * w; val top = block.y * h; val right = (block.x + block.width) * w; val bottom = (block.y + block.height) * h
        val paint = local.get()!!.paint.apply { reset(); isAntiAlias = true }
        if (block.kind == InkBlock.Sticky) { drawSticky(canvas, block, left, top, right, bottom, w, paint); return }
        if (block.kind == InkBlock.Cover) return // drawn over everything by drawCovers
        val columns = block.columns.ifEmpty { listOf(1f) }.let { c -> val sum = c.sum().coerceAtLeast(.001f); c.map { it / sum } }
        val rows = block.rows.ifEmpty { listOf(1f) }.let { r -> val sum = r.sum().coerceAtLeast(.001f); r.map { it / sum } }
        val xs = FloatArray(columns.size + 1).also { var a = left; it[0] = a; columns.forEachIndexed { i, f -> a += f * (right - left); it[i + 1] = a } }
        val ys = FloatArray(rows.size + 1).also { var a = top; it[0] = a; rows.forEachIndexed { i, f -> a += f * (bottom - top); it[i + 1] = a } }
        paint.style = Paint.Style.FILL
        if (block.fill != 0) { paint.color = block.fill; canvas.drawRect(left, top, right, bottom, paint) }
        paint.color = block.headerFill
        if (block.headerRow) canvas.drawRect(left, top, right, ys[1], paint)
        if (block.headerColumn) canvas.drawRect(left, top, xs[1], bottom, paint)
        if (block.borderWidth > 0f) {
            paint.style = Paint.Style.STROKE; paint.color = block.borderColor; paint.strokeWidth = (block.borderWidth * w / 1200f).coerceAtLeast(1f)
            // A grid line is hidden where it runs through the inside of a merged range.
            fun hiddenH(k: Int, c: Int) = block.merges.any { (r0, c0, r1, c1) -> k > r0 && k <= r1 && c in c0..c1 }
            fun hiddenV(k: Int, r: Int) = block.merges.any { (r0, c0, r1, c1) -> k > c0 && k <= c1 && r in r0..r1 }
            for (k in ys.indices) for (c in columns.indices) if (!hiddenH(k, c)) canvas.drawLine(xs[c], ys[k], xs[c + 1], ys[k], paint)
            for (k in xs.indices) for (r in rows.indices) if (!hiddenV(k, r)) canvas.drawLine(xs[k], ys[r], xs[k], ys[r + 1], paint)
        }
    }

    private fun drawSticky(canvas: Canvas, block: InkBlock, left: Float, top: Float, right: Float, bottom: Float, w: Float, paint: Paint) {
        if (StickyFold.isFolded(block)) { drawFoldedNote(canvas, block, left, top, right, bottom, w, paint); return }
        if (block.code) { drawCode(canvas, block, left, top, right, bottom, w, paint); return }
        val fold = minOf(right - left, bottom - top) * .16f
        val path = local.get()!!.path.apply { rewind(); moveTo(left, top); lineTo(right, top); lineTo(right, bottom - fold); lineTo(right - fold, bottom); lineTo(left, bottom); close() }
        paint.style = Paint.Style.FILL; paint.setShadowLayer(w * .006f, 0f, w * .003f, 0x33000000)
        paint.color = if (block.fill == 0) 0xFFFDDC8C.toInt() else block.fill
        canvas.drawPath(path, paint); paint.clearShadowLayer()
        paint.color = Color.argb(60, 0, 0, 0)
        val flap = local.get()!!.path.apply { rewind(); moveTo(right, bottom - fold); lineTo(right - fold, bottom); lineTo(right - fold, bottom - fold * .35f); close() }
        canvas.drawPath(flap, paint)
        if (block.text.isNotBlank()) {
            val pad = w * .018f
            val textPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = if (block.textColor == 0) StickyInk else block.textColor; textSize = block.textSize * w / 600f }
            val layout = android.text.StaticLayout.Builder.obtain(StyledWords.spanned(block), 0, block.text.length, textPaint, (right - left - pad * 2).toInt().coerceAtLeast(1)).build()
            canvas.save(); canvas.clipRect(left, top, right, bottom); canvas.translate(left + pad, top + pad); layout.draw(canvas); canvas.restore()
        }
    }

    /**
     * A code block: a light panel with line numbers in a gutter and the code in monospace, coloured by [CodeHighlight].
     * Lines are never wrapped, so the numbers stay true; what does not fit is clipped.
     */
    private fun drawCode(canvas: Canvas, block: InkBlock, left: Float, top: Float, right: Float, bottom: Float, w: Float, paint: Paint) {
        val radius = w * .01f
        paint.style = Paint.Style.FILL; paint.color = if (block.fill == 0) CodeFill else block.fill
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = (w * .0015f).coerceAtLeast(1f); paint.color = Color.argb(40, 0, 0, 0)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        val code = CodeHighlight.expandTabs(block.text)
        val text = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = block.textSize * w / 600f }
        val lines = code.split('\n')
        val digits = lines.size.toString().length.coerceAtLeast(2)
        val pad = w * .014f
        val gutter = pad + text.measureText("0".repeat(digits)) + pad
        val lineHeight = text.fontSpacing
        paint.style = Paint.Style.STROKE; paint.color = Color.argb(30, 0, 0, 0)
        canvas.drawLine(left + gutter, top + pad * .5f, left + gutter, bottom - pad * .5f, paint)
        canvas.save(); canvas.clipRect(left, top, right, bottom)
        val ink = if (block.textColor == 0) StickyInk else block.textColor
        val spans = CodeHighlight.spans(code)
        var offset = 0; var spanIndex = 0
        lines.forEachIndexed { index, line ->
            val baseline = top + pad + lineHeight * (index + 1) - text.descent()
            if (baseline - lineHeight > bottom) return@forEachIndexed
            text.color = CodeGutter; text.textAlign = Paint.Align.RIGHT
            canvas.drawText((index + 1).toString(), left + gutter - pad, baseline, text)
            text.textAlign = Paint.Align.LEFT
            var x = left + gutter + pad; var at = 0
            fun run(until: Int, colour: Int) {
                if (until <= at) return
                text.color = colour; val part = line.substring(at, until)
                canvas.drawText(part, x, baseline, text); x += text.measureText(part); at = until
            }
            while (spanIndex < spans.size && spans[spanIndex].end <= offset) spanIndex++
            var k = spanIndex
            while (k < spans.size && spans[k].start < offset + line.length) {
                val span = spans[k]
                run((span.start - offset).coerceIn(0, line.length), ink)
                run((span.end - offset).coerceIn(0, line.length), codeColour(span.kind, ink))
                if (span.end > offset + line.length) break
                k++
            }
            run(line.length, ink)
            offset += line.length + 1
        }
        canvas.restore()
    }

    private fun codeColour(kind: CodeHighlight.Kind, ink: Int) = when (kind) {
        CodeHighlight.Kind.Keyword -> CodeKeyword
        CodeHighlight.Kind.Text -> CodeString
        CodeHighlight.Kind.Comment -> CodeGutter
        CodeHighlight.Kind.Number -> CodeNumber
    }

}

/** Whether a picture is mostly dark, looked at once per bitmap in a few of its pixels. */
internal object PictureTone {
    private val known = java.util.WeakHashMap<android.graphics.Bitmap, Boolean>()
    fun dark(bitmap: android.graphics.Bitmap?): Boolean {
        if (bitmap == null || bitmap.isRecycled) return false
        synchronized(known) { known[bitmap] }?.let { return it }
        val readable = if (android.os.Build.VERSION.SDK_INT >= 26 && bitmap.config == android.graphics.Bitmap.Config.HARDWARE) bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return false else bitmap
        val side = 24
        val pixels = IntArray(side * side) { readable.getPixel((it % side * 2 + 1) * readable.width / (side * 2), (it / side * 2 + 1) * readable.height / (side * 2)) }
        return HighlightGround.mostlyDark(pixels).also { synchronized(known) { known[bitmap] = it } }
    }
}
