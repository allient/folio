package com.allient.folio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.DashPathEffect
import android.graphics.Typeface
import java.io.File

/**
 * Stacking order of a layer's images, notes/tables and text. Each has a z; ink is drawn at [INK].
 * Defaults keep the original order: images (0) and notes (1) under the ink, text (3) over it.
 */
internal object PageOrder {
    const val INK = 2f
    fun z(item: Any): Float = when (item) { is InkImage -> item.z; is InkBlock -> item.z; is InkText -> item.z; else -> INK }
    /** The layer's objects from back to front. Ties keep images, then notes, then text. */
    fun objects(page: NotebookPage, layerId: String): List<Any> =
        (page.images.filter { it.layerId == layerId } + page.blocks.filter { it.layerId == layerId } + page.texts.filter { it.layerId == layerId })
            .sortedBy { z(it) }

    enum class Move { Front, Forward, Backward, Back }

    /**
     * Moves one image, note or text box in its layer's stack. The ink level counts as a step, so
     * "forward" from under the ink lands just above it. Every object in the layer is renumbered.
     */
    fun reorder(page: NotebookPage, id: String, move: Move): NotebookPage {
        val layerId = page.images.firstOrNull { it.id == id }?.layerId ?: page.blocks.firstOrNull { it.id == id }?.layerId
            ?: page.texts.firstOrNull { it.id == id }?.layerId ?: return page
        val ink = Any()
        val stack = (objects(page, layerId).filter { z(it) < INK } + ink + objects(page, layerId).filter { z(it) >= INK }).toMutableList()
        val index = stack.indexOfFirst { idOf(it) == id }
        if (index < 0) return page
        val item = stack.removeAt(index)
        val target = when (move) { Move.Front -> stack.size; Move.Back -> 0; Move.Forward -> (index + 1).coerceAtMost(stack.size); Move.Backward -> (index - 1).coerceAtLeast(0) }
        stack.add(target, item)
        val inkAt = stack.indexOf(ink)
        val zs = stack.withIndex().filter { it.value !== ink }.associate { (i, value) -> idOf(value) to INK + (i - inkAt) }
        return page.copy(
            images = page.images.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it },
            blocks = page.blocks.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it },
            texts = page.texts.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it })
    }
    private fun idOf(item: Any) = when (item) { is InkImage -> item.id; is InkBlock -> item.id; is InkText -> item.id; else -> "" }
}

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

    fun drawPage(canvas: Canvas, page: NotebookPage, width: Int, height: Int, filesDir: File? = null,
                 allowImageDecode: Boolean = true, ink: JetpackInkEngine? = null, viewportZoom: Float = 1f,
                 imageBitmaps: Map<String, android.graphics.Bitmap>? = null, drawBackground: Boolean = true, covers: Boolean = true) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (drawBackground && !page.template.startsWith("inf-")) { canvas.drawColor(PagePaper.argb(page.paperColor)); drawTemplate(canvas, page.template, w, h, page.paperColor) }
        val scratch = local.get()!!
        for (layer in page.layers) {
            if (!layer.visible) continue
            // Images, notes and text are stacked by their z; ink sits at a fixed level between them.
            val objects = PageOrder.objects(page, layer.id)
            for (item in objects) if (PageOrder.z(item) < PageOrder.INK) drawObject(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps)
            // A big canvas skips the ink that is not in the clip (the view, when this draws to the screen).
            val clip = if (page.strokes.size >= CULL_MIN_STROKES) canvas.clipBounds else null
            for (stroke in page.strokes) if (stroke.layerId == layer.id && (clip == null || strokeInView(stroke, clip, w, h))) drawStroke(canvas, stroke, w, h, ink, viewportZoom)
            for (item in objects) if (PageOrder.z(item) >= PageOrder.INK) drawObject(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps)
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
            val radius = minOf(right - left, bottom - top) * .12f
            if (studying && cover.id !in revealed) {
                paint.style = Paint.Style.FILL; paint.pathEffect = null; paint.color = colour
                canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
                paint.color = Color.argb(170, 255, 255, 255); paint.textAlign = Paint.Align.CENTER; paint.isFakeBoldText = true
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
                           imageBitmaps: Map<String, android.graphics.Bitmap>?) {
        when (item) {
            is InkImage -> drawImage(canvas, item, w, h, scratch, filesDir, allowImageDecode, imageBitmaps)
            is InkBlock -> drawBlock(canvas, item, w, h)
            is InkText -> if (item.kind != "plain") drawEmbedCard(canvas, item, w, h, scratch) else drawText(canvas, item, w, h, scratch)
        }
    }

    private fun drawImage(canvas: Canvas, image: InkImage, w: Float, h: Float, scratch: Scratch, filesDir: File?, allowImageDecode: Boolean,
                          imageBitmaps: Map<String, android.graphics.Bitmap>?) {
        val bitmap = (if (imageBitmaps != null) imageBitmaps[image.path] else NotebookImageStore.get(image.path, filesDir, allowImageDecode)) ?: return
        scratch.bounds.set(image.x * w, image.y * h, (image.x + image.width) * w, (image.y + image.height) * h)
        val transformed = image.rotation != 0f || image.flipX || image.flipY
        if (transformed) {
            canvas.save()
            canvas.rotate(image.rotation, scratch.bounds.centerX(), scratch.bounds.centerY())
            canvas.scale(if (image.flipX) -1f else 1f, if (image.flipY) -1f else 1f, scratch.bounds.centerX(), scratch.bounds.centerY())
        }
        canvas.drawBitmap(bitmap, null, scratch.bounds, scratch.imagePaint)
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
        var start = 0; var line = 0
        while (start <= text.text.length) {
            val end = text.text.indexOf('\n', start).let { if (it < 0) text.text.length else it }
            canvas.drawText(text.text, start, end, text.x * w, text.y * h + line * paint.fontSpacing * text.lineSpacing.coerceIn(.6f, 2.5f), paint)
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
        paint.color = Color.WHITE
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        paint.color = Color.rgb(105, 111, 116)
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

    /** A 3D solid: silhouette fill, visible edges in the stroke's line style, hidden edges dashed. */
    private fun drawSolid(canvas: Canvas, stroke: InkStroke, width: Float, height: Float) {
        val paint = local.get()!!.paint.apply {
            reset(); isAntiAlias = true; strokeWidth = (stroke.width * width / 600f).coerceAtLeast(.5f)
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        if (stroke.filled) {
            val outline = SolidPen.silhouette(stroke.points)
            if (outline.size >= 3) {
                val fill = Path().apply { moveTo(outline[0].x * width, outline[0].y * height); outline.drop(1).forEach { lineTo(it.x * width, it.y * height) }; close() }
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

    private val simplePaint = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND } }

    /** Ink too small to see its shape (zoomed far out): a line through its start, middle and end in its colour. */
    fun drawStrokeSimply(canvas: Canvas, stroke: InkStroke, width: Float, height: Float, scale: Float) {
        val points = stroke.points
        if (points.isEmpty()) return
        val paint = simplePaint.get()!!
        paint.color = stroke.color
        paint.strokeWidth = maxOf(stroke.width * width / 600f, 1f / scale.coerceAtLeast(.001f))
        val first = points.first(); val middle = points[points.size / 2]; val last = points.last()
        canvas.drawLine(first.x * width, first.y * height, middle.x * width, middle.y * height, paint)
        canvas.drawLine(middle.x * width, middle.y * height, last.x * width, last.y * height, paint)
    }

    fun drawStroke(canvas: Canvas, stroke: InkStroke, width: Float, height: Float, ink: JetpackInkEngine? = null, viewportZoom: Float = 1f) {
        if (stroke.points.isEmpty()) return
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
            strokeCap = if (stroke.brush == "Highlighter" && stroke.variant != JetpackInkEngine.STRAIGHT_HIGHLIGHTER) Paint.Cap.SQUARE else Paint.Cap.ROUND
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
            val layout = android.text.StaticLayout.Builder.obtain(block.text, 0, block.text.length, textPaint, (right - left - pad * 2).toInt().coerceAtLeast(1)).build()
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

    private fun drawTemplate(canvas: Canvas, template: String, w: Float, h: Float, paper: String) {
        val dark = PagePaper.dark(paper)
        if (template == "blank") return
        // Rules read clearly without competing with the ink; thumbnails (small) get a touch more contrast.
        val ruleColor = PagePaper.ruleColour(paper, w < 700f)
        // Fixed greys and reds are for the three old papers; on any other paper a mark is pushed towards ink until it shows.
        val legacy = PagePaper.isLegacy(paper)
        fun tone(colour: Int, minContrast: Float, coverage: Float = .5f) = if (legacy) colour else PagePaper.legible(paper, colour, minContrast, coverage)
        val paint = local.get()!!.paint.apply { reset(); isAntiAlias = true; val small = w < 700f; color = ruleColor; strokeWidth = if (small) 1f else (w / 1200f).coerceAtLeast(.5f) }
        val left = w * .07f; val right = w * .93f
        fun heading(label: String) { paint.color = tone(if (dark) Color.rgb(222, 222, 218) else Color.rgb(72, 76, 78), 4.5f, 1f); paint.textSize = w * .032f; paint.style = Paint.Style.FILL; canvas.drawText(label, left, h * .075f, paint); paint.color = ruleColor }
        fun ruled(start: Float = h * .09f, end: Float = h * .95f, gap: Float = w / if (template == "wide-ruled" || template == "english" || template == "custom-ruled") 15f else 24f) {
            var y = start; while (y < end) { canvas.drawLine(left, y, right, y, paint); y += gap }
            if (template == "english") { y = start + gap * .5f; paint.color = tone(Color.rgb(226, 176, 176), 1.3f); while (y < end) { canvas.drawLine(left, y, right, y, paint); y += gap }; paint.color = ruleColor }
        }
        fun panel(x: Float, y: Float, r: Float, b: Float) { paint.style = Paint.Style.STROKE; canvas.drawRect(x, y, r, b, paint); paint.style = Paint.Style.FILL }
        fun checklist(x: Float, y: Float, r: Float, count: Int, spacing: Float) {
            for (i in 0 until count) { val yy = y + i * spacing; val box = w * .014f; paint.style = Paint.Style.STROKE; canvas.drawRect(x, yy, x + box, yy + box, paint); paint.style = Paint.Style.FILL; canvas.drawLine(x + box * 1.8f, yy + box, r, yy + box, paint) }
        }
        when (template) {
            // The school ruled page: rules from edge to edge and a red margin line down the left.
            "margin-ruled" -> {
                var y = h * .09f; val gap = w / 24f
                while (y < h * .95f) { canvas.drawLine(0f, y, w, y, paint); y += gap }
                // Centred on a pixel so the line stays red, not a faint blur, in small thumbnails.
                val x = kotlin.math.floor(w * .14f) + .5f
                paint.color = tone(Color.rgb(217, 128, 128), 1.4f)
                paint.strokeWidth = (w / 600f).coerceAtLeast(1f)
                canvas.drawLine(x, 0f, x, h, paint)
            }
            "todo-daily" -> {
                heading("DAILY TO-DO"); paint.style = Paint.Style.FILL
                paint.textSize = w * .016f; canvas.drawText("DATE", left, h * .115f, paint); canvas.drawLine(left + w * .07f, h * .115f, w * .5f, h * .115f, paint)
                panel(left, h * .14f, right, h * .27f); paint.style = Paint.Style.FILL; paint.textSize = w * .016f; canvas.drawText("TOP 3 PRIORITIES", left + w * .02f, h * .165f, paint)
                for (i in 0..2) { val y = h * .19f + i * h * .027f; val box = w * .016f; paint.style = Paint.Style.STROKE; canvas.drawRect(left + w * .02f, y, left + w * .02f + box, y + box, paint); paint.style = Paint.Style.FILL; canvas.drawLine(left + w * .06f, y + box, right - w * .02f, y + box, paint) }
                paint.textSize = w * .016f; canvas.drawText("TASKS", left, h * .305f, paint); canvas.drawText("P", right - w * .17f, h * .305f, paint); canvas.drawText("DONE", right - w * .06f, h * .305f, paint)
                canvas.drawLine(right - w * .19f, h * .31f, right - w * .19f, h * .78f, paint); canvas.drawLine(right - w * .1f, h * .31f, right - w * .1f, h * .78f, paint)
                for (i in 0..11) { val y = h * .325f + i * h * .0375f; val box = w * .018f; paint.style = Paint.Style.STROKE; canvas.drawRect(left, y, left + box, y + box, paint); paint.style = Paint.Style.FILL; canvas.drawLine(left + w * .045f, y + box, right, y + box, paint) }
                panel(left, h * .8f, right, h * .94f); paint.style = Paint.Style.FILL; paint.textSize = w * .016f; canvas.drawText("NOTES", left + w * .02f, h * .825f, paint)
            }
            "todo" -> { heading("TO-DO LIST"); paint.style = Paint.Style.STROKE; for (i in 0..12) { val y = h * .15f + i * h * .06f; val box = w * .022f; canvas.drawRect(left, y, left + box, y + box, paint); canvas.drawLine(left + w * .08f, y + box, right, y + box, paint) }; paint.style = Paint.Style.FILL }
            "meeting" -> { heading("MEETING NOTES"); canvas.drawLine(left, h * .12f, right, h * .12f, paint); canvas.drawLine(left, h * .18f, right, h * .18f, paint); ruled(h * .24f); canvas.drawLine(w * .72f, h * .24f, w * .72f, h * .95f, paint) }
            "daily" -> {
                heading("DAILY PLANNER"); val top = h * .13f
                panel(left, top, right, h * .23f); panel(left, h * .25f, w * .59f, h * .49f)
                panel(w * .62f, h * .25f, right, h * .49f); panel(left, h * .51f, w * .59f, h * .73f)
                panel(w * .62f, h * .51f, right, h * .73f); panel(left, h * .75f, right, h * .94f)
                checklist(left + w * .02f, h * .29f, w * .56f, 4, h * .044f)
                checklist(w * .64f, h * .29f, right - w * .02f, 4, h * .044f)
                ruled(h * .78f, h * .93f, h * .04f)
            }
            "weekly", "project" -> {
                heading(if (template == "weekly") "WEEKLY PLANNER" else "PROJECT PLANNER")
                val top = h * .14f; val bottom = h * .94f; val columns = if (template == "weekly") 5 else 2
                for (i in 0..columns) { val x = left + (right - left) * i / columns; canvas.drawLine(x, top, x, bottom, paint) }
                for (i in 0..5) { val y = top + (bottom - top) * i / 5f; canvas.drawLine(left, y, right, y, paint) }
            }
            "time-block" -> { heading("TIME BLOCKS"); val top = h * .13f; val gap = h * .064f; for (i in 0..12) { val y = top + i * gap; paint.textSize = w * .018f; canvas.drawText("${6 + i}:00", left, y + gap * .68f, paint); canvas.drawLine(left + w * .12f, y, right, y, paint) }; canvas.drawLine(left + w * .12f, top + gap * 13, right, top + gap * 13, paint) }
            "monthly" -> { heading("MONTHLY PLANNER"); val top = h * .14f; val bottom = h * .93f; for (i in 0..7) canvas.drawLine(left + (right-left) * i / 7, top, left + (right-left) * i / 7, bottom, paint); for (i in 0..5) canvas.drawLine(left, top + (bottom-top) * i / 5, right, top + (bottom-top) * i / 5, paint) }
            "habit" -> { heading("HABIT TRACKER"); val top = h * .15f; val nameEnd = w * .40f; canvas.drawLine(nameEnd, top, nameEnd, h * .94f, paint); for (i in 0..7) canvas.drawLine(nameEnd + (right-nameEnd) * i / 7, top, nameEnd + (right-nameEnd) * i / 7, h * .94f, paint); for (i in 0..11) canvas.drawLine(left, top + (h*.79f) * i / 11, right, top + (h*.79f) * i / 11, paint) }
            "priority" -> { heading("PRIORITY MATRIX"); val top = h * .16f; canvas.drawLine(w*.5f, top, w*.5f, h*.92f, paint); canvas.drawLine(left, h*.54f, right, h*.54f, paint); panel(left, top, w*.49f, h*.52f); panel(w*.51f, top, right, h*.52f); panel(left, h*.56f, w*.49f, h*.92f); panel(w*.51f, h*.56f, right, h*.92f) }
            "kanban" -> { heading("KANBAN BOARD"); val top = h*.14f; for (i in 0..3) { val x = left + (right-left)*i/3; canvas.drawLine(x, top, x, h*.94f, paint) }; for (i in 0..2) { val x = left + (right-left)*i/3 + w*.012f; for (j in 0..3) panel(x, top+h*.06f+j*h*.19f, x+(right-left)/3-w*.024f, top+h*.20f+j*h*.19f) } }
            "revision" -> { heading("REVISION NOTES"); panel(left, h*.13f, right, h*.27f); panel(left, h*.30f, w*.5f, h*.59f); panel(w*.5f, h*.30f, right, h*.59f); panel(left, h*.62f, right, h*.94f); ruled(h*.33f,h*.57f,h*.045f); ruled(h*.65f,h*.92f,h*.045f) }
            "vocabulary" -> { heading("VOCABULARY"); val top=h*.14f; canvas.drawLine(w*.34f,top,w*.34f,h*.94f,paint); canvas.drawLine(w*.68f,top,w*.68f,h*.94f,paint); for(i in 0..12) canvas.drawLine(left,top+(h*.8f)*i/12,right,top+(h*.8f)*i/12,paint) }
            "lab" -> { heading("LAB REPORT"); val labels = listOf("QUESTION", "HYPOTHESIS", "MATERIALS", "METHOD", "OBSERVATIONS", "CONCLUSION"); val heights = listOf(.10f,.13f,.12f,.18f,.22f,.11f); var y=h*.12f; labels.indices.forEach { i -> paint.textSize=w*.018f; canvas.drawText(labels[i],left,y+h*.025f,paint); y += h*heights[i]; canvas.drawLine(left,y,right,y,paint) } }
            "cornell" -> { heading("CORNELL NOTES"); val gap = w / 24f; var y = h * .12f; while (y < h * .78f) { canvas.drawLine(w * .3f, y, right, y, paint); y += gap }; y = h * .78f + gap; while (y < h * .95f) { canvas.drawLine(left, y, right, y, paint); y += gap }; paint.color = tone(Color.rgb(160, 167, 172), 1.5f); canvas.drawLine(w * .3f, h * .12f, w * .3f, h * .78f, paint); canvas.drawLine(left, h * .78f, right, h * .78f, paint); paint.color = ruleColor }
            "lecture", "reading" -> { heading(if (template == "lecture") "LECTURE NOTES" else "READING NOTES"); canvas.drawLine(left, h * .12f, right, h * .12f, paint); ruled(h * .18f); if (template == "reading") canvas.drawLine(w * .68f, h * .18f, w * .68f, h * .95f, paint) }
            "graph" -> { val step=w/22f; var y=0f; while(y<h) { canvas.drawLine(0f,y,w,y,paint); y+=step }; var x=0f; while(x<w) { canvas.drawLine(x,0f,x,h,paint); x+=step } }
            "hex-grid" -> {
                val radius = w / 36f
                val horizontal = kotlin.math.sqrt(3f) * radius
                val vertical = 1.5f * radius
                var row = 0
                var cy = -radius
                while (cy < h + radius) {
                    var cx = if (row % 2 == 0) 0f else horizontal / 2f
                    while (cx < w + horizontal) {
                        var previousX = cx
                        var previousY = cy - radius
                        for (side in 1..6) {
                            val angle = (side * 60f - 90f) * kotlin.math.PI.toFloat() / 180f
                            val nextX = cx + radius * kotlin.math.cos(angle)
                            val nextY = cy + radius * kotlin.math.sin(angle)
                            canvas.drawLine(previousX, previousY, nextX, nextY, paint)
                            previousX = nextX; previousY = nextY
                        }
                        cx += horizontal
                    }
                    cy += vertical; row++
                }
            }
            "sketch" -> { paint.style=Paint.Style.STROKE; canvas.drawRect(left,h*.08f,right,h*.92f,paint); paint.style=Paint.Style.FILL }
            "mind-map" -> { heading("MIND MAP"); val cx=w*.5f; val cy=h*.53f; canvas.drawCircle(cx,cy,w*.12f,paint); canvas.drawCircle(cx,cy,w*.115f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=PagePaper.argb(paper)}); val points=listOf(.2f to .22f,.5f to .16f,.8f to .22f,.2f to .80f,.5f to .86f,.8f to .80f); points.forEach { (px,py)-> val x=w*px; val y=h*py; canvas.drawLine(cx,cy,x,y,paint); canvas.drawCircle(x,y,w*.07f,paint); canvas.drawCircle(x,y,w*.065f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=PagePaper.argb(paper)}) } }
            "comic" -> { heading("COMIC PANELS"); paint.style=Paint.Style.STROKE; for(row in 0..2) for(col in 0..1) { val x=left+col*w*.44f; val y=h*.12f+row*h*.27f; canvas.drawRect(x,y,x+w*.4f,y+h*.23f,paint) }; paint.style=Paint.Style.FILL }
            "isometric" -> { val step = w / 12f; var y = -h; while (y < h * 2) { canvas.drawLine(0f, y, w, y + w, paint); canvas.drawLine(0f, y, w, y - w, paint); y += step } }
            "music" -> { val staffGap = h / 12f; for (staff in 0..2) for (line in 0..4) { val y = h * .12f + staff * staffGap * 3f + line * staffGap * .35f; canvas.drawLine(left, y, right, y, paint) } }
            "storyboard" -> { paint.style = Paint.Style.STROKE; for (row in 0..2) for (col in 0..1) { val x = left + col * w * .44f; val y = h * .08f + row * h * .29f; canvas.drawRoundRect(x, y, x + w * .4f, y + h * .22f, w * .012f, w * .012f, paint) }; paint.style = Paint.Style.FILL }
            "dots", "custom-dots" -> { val step = w / 24f; var y = step; while (y < h) { var x = step; while (x < w) { canvas.drawCircle(x, y, (w / 700f).coerceAtLeast(1f), paint); x += step }; y += step } }
            "grid", "big-grid", "math-grid", "custom-grid" -> { val step = w / if (template == "big-grid") 12f else 24f; var y = step; while (y < h) { canvas.drawLine(0f, y, w, y, paint); y += step }; var x = step; while (x < w) { canvas.drawLine(x, 0f, x, h, paint); x += step } }
            else -> if (!PaperTemplates.draw(canvas, template, w, h, dark, paint, ruleColor, paper)) ruled()
        }
    }
}
