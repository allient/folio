package com.allient.folio.desktop

import com.allient.folio.CardColours
import com.allient.folio.CodeHighlight
import com.allient.folio.InfinitePaper
import com.allient.folio.HighlightGround
import com.allient.folio.InkBlock
import com.allient.folio.InkImage
import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import com.allient.folio.InkText
import com.allient.folio.NotebookPage
import com.allient.folio.PageOrder
import com.allient.folio.PagePaper
import com.allient.folio.SolidPen
import com.allient.folio.StyledText
import com.allient.folio.TextRun
import com.allient.folio.TextStyles
import com.allient.folio.drawPageTemplate
import com.allient.folio.inkPassStarts
import com.allient.folio.wrappedLines
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.TextLine
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Draws a page of a note, following Android's `NotebookRenderer` (DrawingRenderer.kt) object by object. The colours of
 * notes and their paper never follow the app's theme. Not thread-safe: use one per worker.
 */
internal class PagePainter(private val images: PageImages) {
    private val paint = Paint()
    private val natural = NaturalMedia()
    private val multiply = Paint().apply { blendMode = org.jetbrains.skia.BlendMode.MULTIPLY }
    private val tones = java.util.WeakHashMap<org.jetbrains.skia.Image, Boolean>()

    private fun fresh() = paint.apply { reset(); isAntiAlias = true }

    /** The whole page, [w] × [h]. An infinite canvas gets no paper here: see [drawInfinitePaper]. */
    fun drawPage(canvas: Canvas, page: NotebookPage, w: Float, h: Float) {
        if (!page.template.startsWith("inf-")) {
            canvas.drawRect(Rect(0f, 0f, w, h), fresh().apply { color = PagePaper.argb(page.paperColor) })
            drawPageTemplate(SkiaPageCanvas(canvas), page.template, w, h, page.paperColor)
        }
        val ground = HighlightGround(page) { dark(images[it.path]) }
        for (layer in page.layers) {
            if (!layer.visible) continue
            val objects = PageOrder.objects(page, layer.id)
            for (item in objects) if (PageOrder.z(item) < PageOrder.INK) drawObject(canvas, item, w, h)
            for (stroke in page.strokes) if (stroke.layerId == layer.id) {
                if (ground.multiplies(stroke)) drawMultiplied(canvas, stroke, w, h) else drawStroke(canvas, stroke, w, h)
            }
            for (item in objects) if (PageOrder.z(item) >= PageOrder.INK) drawObject(canvas, item, w, h)
        }
        drawCovers(canvas, page, w, h)
    }

    private fun drawObject(canvas: Canvas, item: Any, w: Float, h: Float) {
        when (item) {
            is InkImage -> drawImage(canvas, item, w, h)
            is InkBlock -> drawBlock(canvas, item, w, h)
            is InkText -> if (item.kind == "plain") drawText(canvas, item, w, h) else drawCard(canvas, item, w, h)
        }
    }

    private inline fun Canvas.turned(x: Float, y: Float, degrees: Float, flipX: Boolean, flipY: Boolean, draw: () -> Unit) {
        save()
        if (degrees != 0f || flipX || flipY) {
            translate(x, y); rotate(degrees); scale(if (flipX) -1f else 1f, if (flipY) -1f else 1f); translate(-x, -y)
        }
        draw()
        restore()
    }

    private fun drawImage(canvas: Canvas, item: InkImage, w: Float, h: Float) {
        val image = images[item.path] ?: return
        val box = Rect.makeXYWH(item.x * w, item.y * h, item.width * w, item.height * h)
        canvas.turned((box.left + box.right) / 2f, (box.top + box.bottom) / 2f, item.rotation, item.flipX, item.flipY) {
            canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), box, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), fresh(), true)
        }
    }

    private fun drawText(canvas: Canvas, text: InkText, w: Float, h: Float) {
        val font = Fonts.font(text, text.size * w / 600f)
        val spacing = Fonts.spacing(text, font) * text.lineSpacing.coerceIn(.6f, 2.5f)
        val x = text.x * w; val y = text.y * h
        canvas.turned(x, y, text.rotation, text.flipX, text.flipY) {
            var start = 0
            text.text.split('\n').forEachIndexed { index, words ->
                val from = start; start += words.length + 1
                if (words.isEmpty()) return@forEachIndexed
                if (text.runs.isNotEmpty()) {
                    val pieces = pieces(text, text.runs, text.text, from, from + words.length, font.size)
                    drawPieces(canvas, pieces, x - when (text.alignment) { "Center" -> pieces.width() / 2f; "End" -> pieces.width(); else -> 0f }, y + index * spacing, text.color, text.underline)
                    return@forEachIndexed
                }
                val line = Fonts.line(words, font)
                val left = x - when (text.alignment) { "Center" -> line.width / 2f; "End" -> line.width; else -> 0f }
                val baseline = y + index * spacing
                canvas.drawTextLine(line, left, baseline, fresh().apply { color = text.color })
                if (text.underline) canvas.drawRect(Rect.makeXYWH(left, baseline + font.size * .08f, line.width, (font.size * .05f).coerceAtLeast(1f)), fresh().apply { color = text.color })
            }
        }
    }

    /** A stretch of a line in one style. */
    private class Piece(val line: TextLine, val size: Float, val run: TextRun?)
    private fun List<Piece>.width() = sumOf { it.line.width.toDouble() }.toFloat()

    private fun pieces(base: InkText, runs: List<TextRun>, text: String, from: Int, to: Int, size: Float): List<Piece> {
        val out = mutableListOf<Piece>(); var at = from
        fun add(until: Int, run: TextRun?) {
            if (until <= at) return
            val worn = if (run == null) base else base.copy(bold = base.bold || run.bold, italic = base.italic || run.italic).let { if (run.code) it.copy(font = "Mono", fontFiles = emptyList()) else it }
            val big = size * (run?.scale ?: 1f); out += Piece(Fonts.line(text.substring(at, until), Fonts.font(worn, big)), big, run); at = until
        }
        for (run in runs) { if (run.end <= at) continue; if (run.start >= to) break; add(run.start, null); add(minOf(run.end, to), run) }
        add(to, null)
        return out
    }

    private fun drawPieces(canvas: Canvas, pieces: List<Piece>, left: Float, baseline: Float, colour: Int, underlined: Boolean) {
        var at = left
        for (piece in pieces) {
            canvas.drawTextLine(piece.line, at, baseline, fresh().apply { color = colour }); val thick = (piece.size * .05f).coerceAtLeast(1f)
            if (underlined || piece.run?.underline == true) canvas.drawRect(Rect.makeXYWH(at, baseline + piece.size * .08f, piece.line.width, thick), fresh().apply { color = colour })
            if (piece.run?.strike == true) canvas.drawRect(Rect.makeXYWH(at, baseline - piece.size * .28f, piece.line.width, thick), fresh().apply { color = colour })
            at += piece.line.width
        }
    }

    /** Links, recordings and dates. */
    private fun drawCard(canvas: Canvas, text: InkText, w: Float, h: Float) {
        val left = text.x * w; val top = text.y * h
        val height = h * (.055f * (text.size / 22f)).coerceIn(.035f, .16f)
        val right = left + text.boxWidth.coerceIn(.08f, 1f) * w; val bottom = top + height
        val card = RRect.makeLTRB(left, top, right, bottom, height * .18f)
        val ink = CardColours.ink(text)
        canvas.drawRRect(card, fresh().apply { color = CardColours.paper(text) })
        val pen = fresh().apply { color = ink; mode = PaintMode.STROKE; strokeWidth = (w * .0017f).coerceAtLeast(1f) }
        canvas.drawRRect(card, pen)
        val x = left + height * .48f; val y = top + height * .5f; val r = height * .19f
        pen.strokeWidth = (w * .0022f).coerceAtLeast(1f)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) = canvas.drawLine(x0, y0, x1, y1, pen)
        fun triangle(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) =
            canvas.drawPath(PathBuilder().moveTo(x0, y0).lineTo(x1, y1).lineTo(x2, y2).closePath().detach(), pen)
        when (text.kind) {
            "audio" -> { pen.mode = PaintMode.FILL; triangle(x - r * .6f, y - r, x + r, y, x - r * .6f, y + r) }
            "timestamp" -> {
                canvas.drawRRect(RRect.makeLTRB(x - r, y - r, x + r, y + r, r * .16f), pen)
                line(x - r, y - r * .35f, x + r, y - r * .35f)
                line(x - r * .45f, y - r * 1.2f, x - r * .45f, y - r * .75f); line(x + r * .45f, y - r * 1.2f, x + r * .45f, y - r * .75f)
            }
            else -> {
                canvas.drawCircle(x - r * .55f, y + r * .42f, r * .7f, pen); canvas.drawCircle(x + r * .55f, y - r * .42f, r * .7f, pen)
                line(x - r * .22f, y + r * .15f, x + r * .22f, y - r * .15f)
            }
        }
        val action = right - height * .45f
        pen.mode = PaintMode.STROKE
        if (text.kind == "audio") {
            canvas.drawCircle(action, y, r * .88f, pen)
            pen.mode = PaintMode.FILL; triangle(action - r * .25f, y - r * .45f, action + r * .48f, y, action - r * .25f, y + r * .45f)
        } else if (text.kind != "timestamp") {
            line(action - r * .5f, y + r * .45f, action + r * .5f, y - r * .45f)
            line(action - r * .1f, y - r * .45f, action + r * .5f, y - r * .45f); line(action + r * .5f, y - r * .45f, action + r * .5f, y + r * .1f)
        }
        val font = Fonts.font(null, (height * .39f).coerceAtLeast(1f))
        val from = left + height * .83f
        val available = ((if (text.kind == "timestamp") right - height * .2f else right - height * .83f) - from).coerceAtLeast(0f)
        var label = text.text.replace('\n', ' ')
        if (Fonts.line(label, font).width > available) {
            while (label.isNotEmpty() && Fonts.line("$label…", font).width > available) label = label.dropLast(1)
            label += "…"
        }
        canvas.drawTextLine(Fonts.line(label, font), from, y - (font.metrics.ascent + font.metrics.descent) / 2f, fresh().apply { color = ink })
    }

    // ---- Ink

    /** Highlighter ink leaves what is under it as dark as it is (see [HighlightGround]). */
    private fun drawMultiplied(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        val box = stroke.bounds; val pad = stroke.width * w / 600f * 1.5f + 2f
        canvas.saveLayer(Rect.makeLTRB(box.left * w - pad, box.top * h - pad, box.right * w + pad, box.bottom * h + pad), multiply)
        drawStroke(canvas, stroke, w, h)
        canvas.restore()
    }

    private fun dark(image: org.jetbrains.skia.Image?): Boolean = image != null && tones.getOrPut(image) {
        val small = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(24, 24) }
        Canvas(small).run { clear(0); drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(24f, 24f), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true) }
        HighlightGround.mostlyDark(IntArray(24 * 24) { small.getColor(it % 24, it / 24) })
    }

    private fun drawStroke(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        if (stroke.points.isEmpty()) return
        when {
            SolidPen.isCoded(stroke) -> drawCoded(canvas, stroke, w, h)
            stroke.engine == "shape-v1" -> drawShape(canvas, stroke, w, h)
            stroke.engine.startsWith("jetpack-ink-") && !stroke.filled -> {
                val height = inkHeight(w, h)
                canvas.save(); canvas.scale(w / INK_WIDTH, h / height)
                if (NaturalMedia.supports(stroke)) natural.draw(canvas, stroke, height) else drawInk(canvas, stroke, height)
                canvas.restore()
            }
            else -> drawLegacy(canvas, stroke, w, h)
        }
    }

    private fun drawInk(canvas: Canvas, stroke: InkStroke, height: Float) {
        val points = stroke.points
        // The oldest format squared the brush pen's pressure.
        val pressure: (InkPoint) -> Float = if (stroke.engine == "jetpack-ink-v1" && stroke.brush == "Brush pen") { { it.pressure * it.pressure } } else { { it.pressure } }
        // Translucent v5 ink darkens where it crosses itself: it is drawn in passes that end where the pen turns back.
        val starts = if (stroke.engine != "jetpack-ink-v5" || stroke.color.alpha == 255 || stroke.brush == "Brush pen") listOf(0)
            else inkPassStarts(FloatArray(points.size) { points[it].x * INK_WIDTH }, FloatArray(points.size) { points[it].y * height }, (stroke.width * .6f).coerceAtLeast(1f))
        val mean = points.sumOf { pressure(it).toDouble() }.toFloat() / points.size
        for (nib in nibsOf(stroke)) {
            val ink = fresh().apply { color = stroke.color.withAlpha((stroke.color.alpha * nib.opacity(mean)).roundToInt()) }
            starts.forEachIndexed { index, start ->
                val end = if (index + 1 < starts.size) starts[index + 1] + 1 else points.size
                canvas.save()
                if (index > 0) canvas.clipPath(PathBuilder().addCircle(points[start].x * INK_WIDTH, points[start].y * height, stroke.width * .55f).detach(), ClipMode.DIFFERENCE, true)
                canvas.drawPath(inkOutline(points.subList(start, end), nib, stroke.width, height, pressure), ink)
                canvas.restore()
            }
        }
    }

    private fun outline(points: List<InkPoint>, w: Float, h: Float, close: Boolean, into: PathBuilder = PathBuilder()) = into.apply {
        moveTo(points[0].x * w, points[0].y * h)
        for (i in 1 until points.size) lineTo(points[i].x * w, points[i].y * h)
        if (close) closePath()
    }

    private fun linePen(stroke: InkStroke, w: Float) = fresh().apply {
        mode = PaintMode.STROKE; color = stroke.color; strokeWidth = (stroke.width * w / 600f).coerceAtLeast(.5f)
        strokeCap = PaintStrokeCap.ROUND; strokeJoin = PaintStrokeJoin.ROUND
        val unit = strokeWidth.coerceAtLeast(1f)
        pathEffect = when (stroke.lineStyle) {
            "dotted" -> PathEffect.makeDash(floatArrayOf(unit, unit * 2.4f), 0f)
            "dashed" -> PathEffect.makeDash(floatArrayOf(unit * 6f, unit * 4f), 0f)
            "dashdot" -> PathEffect.makeDash(floatArrayOf(unit * 6f, unit * 3f, unit, unit * 3f), 0f)
            else -> null
        }
    }

    private fun drawShape(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        val path = outline(stroke.points, w, h, stroke.filled).detach()
        if (stroke.filled) canvas.drawPath(path, fresh().apply { color = stroke.fillColor ?: stroke.color })
        canvas.drawPath(path, linePen(stroke, w))
    }

    /** A 3D solid, a stamp or an arrow: each point says how the line that reaches it is drawn ([SolidPen]). */
    private fun drawCoded(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        if (stroke.filled) {
            val fill = PathBuilder()
            SolidPen.fills(stroke.points).forEach { outline(it, w, h, true, fill) }
            canvas.drawPath(fill.detach(), fresh().apply { color = stroke.fillColor ?: stroke.color })
        }
        val edges = PathBuilder(); val hidden = PathBuilder()
        var previous: InkPoint? = null; var run = -1f
        for (point in stroke.points) {
            if (point.pressure == SolidPen.SILHOUETTE) { previous = null; continue }
            val from = previous
            if (from != null && point.pressure != SolidPen.LIFT) {
                val path = if (point.pressure == SolidPen.HIDDEN) hidden else edges
                if (run != point.pressure) path.moveTo(from.x * w, from.y * h)
                path.lineTo(point.x * w, point.y * h)
            }
            run = point.pressure; previous = point
        }
        val pen = linePen(stroke, w)
        canvas.drawPath(edges.detach(), pen)
        val unit = pen.strokeWidth.coerceAtLeast(1f)
        canvas.drawPath(hidden.detach(), pen.apply { pathEffect = PathEffect.makeDash(floatArrayOf(unit * 3f, unit * 3f), 0f) })
    }

    /** Ink from before Jetpack Ink, and pieces a pixel eraser cut out of a filled shape (`fill-cut-v1`). */
    private fun drawLegacy(canvas: Canvas, stroke: InkStroke, w: Float, h: Float) {
        val points = stroke.points
        if (stroke.filled && points.size >= 3) {
            canvas.drawPath(outline(points, w, h, true).detach(), fresh().apply { color = stroke.fillColor ?: stroke.color })
            if (stroke.engine == "fill-cut-v1") return
        }
        val round = stroke.brush != "Highlighter" || stroke.variant == "straight" || stroke.variant == "round"
        val pen = fresh().apply { mode = PaintMode.STROKE; color = stroke.color; strokeCap = if (round) PaintStrokeCap.ROUND else PaintStrokeCap.SQUARE; strokeJoin = PaintStrokeJoin.ROUND }
        fun press(value: Float) {
            val p = value.coerceIn(0f, 1f)
            pen.strokeWidth = stroke.width * w / 600f * when (stroke.brush) {
                "Fineliner", "Highlighter" -> 1f
                "Fountain pen" -> .15f + .85f * p
                "Brush pen" -> .08f + .92f * p * p
                else -> .35f + .65f * p
            }
            if (stroke.brush == "Pencil") pen.color = stroke.color.withAlpha((stroke.color.alpha * (.35f + .65f * p)).toInt())
        }
        press(points[0].pressure)
        if (points.size == 1) { canvas.drawPoint(points[0].x * w, points[0].y * h, pen); return }
        if (stroke.brush == "Highlighter") { canvas.drawPath(outline(points, w, h, false).detach(), pen); return }
        for (i in 1 until points.size) {
            val a = points[i - 1]; val b = points[i]
            press((a.pressure + b.pressure) / 2f)
            canvas.drawLine(a.x * w, a.y * h, b.x * w, b.y * h, pen)
        }
    }

    // ---- Tables, notes, code and covers

    private fun drawBlock(canvas: Canvas, block: InkBlock, w: Float, h: Float) {
        val left = block.x * w; val top = block.y * h; val right = (block.x + block.width) * w; val bottom = (block.y + block.height) * h
        if (block.kind == InkBlock.Cover) return // over everything: drawCovers
        if (block.kind == InkBlock.Sticky) { if (block.code) drawCode(canvas, block, left, top, right, bottom, w) else drawSticky(canvas, block, left, top, right, bottom, w); return }
        fun edges(parts: List<Float>, from: Float, to: Float): FloatArray {
            val sizes = parts.ifEmpty { listOf(1f) }; val sum = sizes.sum().coerceAtLeast(.001f)
            var at = from
            return FloatArray(sizes.size + 1) { i -> if (i > 0) at += sizes[i - 1] / sum * (to - from); at }
        }
        val xs = edges(block.columns, left, right); val ys = edges(block.rows, top, bottom)
        if (block.fill != 0) canvas.drawRect(Rect(left, top, right, bottom), fresh().apply { color = block.fill })
        val header = fresh().apply { color = block.headerFill }
        if (block.headerRow) canvas.drawRect(Rect(left, top, right, ys[1]), header)
        if (block.headerColumn) canvas.drawRect(Rect(left, top, xs[1], bottom), header)
        if (block.borderWidth <= 0f) return
        val pen = fresh().apply { mode = PaintMode.STROKE; color = block.borderColor; strokeWidth = (block.borderWidth * w / 1200f).coerceAtLeast(1f) }
        fun hiddenH(k: Int, c: Int) = block.merges.any { (r0, c0, r1, c1) -> k > r0 && k <= r1 && c in c0..c1 }
        fun hiddenV(k: Int, r: Int) = block.merges.any { (r0, c0, r1, c1) -> k > c0 && k <= c1 && r in r0..r1 }
        for (k in ys.indices) for (c in 0 until xs.size - 1) if (!hiddenH(k, c)) canvas.drawLine(xs[c], ys[k], xs[c + 1], ys[k], pen)
        for (k in xs.indices) for (r in 0 until ys.size - 1) if (!hiddenV(k, r)) canvas.drawLine(xs[k], ys[r], xs[k], ys[r + 1], pen)
    }

    private fun drawSticky(canvas: Canvas, block: InkBlock, left: Float, top: Float, right: Float, bottom: Float, w: Float) {
        val fold = minOf(right - left, bottom - top) * .16f
        val note = PathBuilder().moveTo(left, top).lineTo(right, top).lineTo(right, bottom - fold).lineTo(right - fold, bottom).lineTo(left, bottom).closePath().detach()
        canvas.drawPath(note, fresh().apply {
            color = if (block.fill == 0) STICKY else block.fill
            imageFilter = org.jetbrains.skia.ImageFilter.makeDropShadow(0f, w * .003f, w * .003f, w * .003f, 0x33000000)
        })
        canvas.drawPath(PathBuilder().moveTo(right, bottom - fold).lineTo(right - fold, bottom).lineTo(right - fold, bottom - fold * .35f).closePath().detach(), fresh().apply { color = 0x3C000000 })
        if (block.text.isBlank()) return
        val pad = w * .018f
        val font = Fonts.font(null, block.textSize * w / 600f)
        val spacing = Fonts.spacing(null, font)
        canvas.save(); canvas.clipRect(Rect(left, top, right, bottom))
        if (block.runs.isNotEmpty()) {
            val room = (right - left - pad * 2).coerceAtLeast(1f); val base = InkText(text = ""); val ink = if (block.textColor == 0) STICKY_INK else block.textColor
            val words = TextStyles.wrapped(StyledText(block.text, block.styles), room) { from, to -> pieces(base, block.runs, block.text, from, to, font.size).width() }
            val runs = TextStyles.runs(words.styles, words.text); var start = 0
            words.text.split('\n').forEachIndexed { index, line -> drawPieces(canvas, pieces(base, runs, words.text, start, start + line.length, font.size), left + pad, top + pad + font.size * 1.05f + index * spacing, ink, false); start += line.length + 1 }
        } else wrappedLines(block.text, (right - left - pad * 2).coerceAtLeast(1f)) { Fonts.line(it, font).width }.forEachIndexed { index, words ->
            if (words.isNotEmpty()) canvas.drawTextLine(Fonts.line(words, font), left + pad, top + pad + font.size * 1.05f + index * spacing, fresh().apply { color = if (block.textColor == 0) STICKY_INK else block.textColor })
        }
        canvas.restore()
    }

    private fun drawCode(canvas: Canvas, block: InkBlock, left: Float, top: Float, right: Float, bottom: Float, w: Float) {
        val panel = RRect.makeLTRB(left, top, right, bottom, w * .01f)
        canvas.drawRRect(panel, fresh().apply { color = if (block.fill == 0) CODE_FILL else block.fill })
        canvas.drawRRect(panel, fresh().apply { mode = PaintMode.STROKE; strokeWidth = (w * .0015f).coerceAtLeast(1f); color = 0x28000000 })
        val code = CodeHighlight.expandTabs(block.text)
        val font = Fonts.mono(block.textSize * w / 600f)
        val lines = code.split('\n')
        val pad = w * .014f
        val gutter = pad * 2 + Fonts.line("0".repeat(lines.size.toString().length.coerceAtLeast(2)), font).width
        val spacing = font.size * ROBOTO_SPACING
        canvas.drawLine(left + gutter, top + pad * .5f, left + gutter, bottom - pad * .5f, fresh().apply { mode = PaintMode.STROKE; strokeWidth = (w * .0015f).coerceAtLeast(1f); color = 0x1E000000 })
        val ink = if (block.textColor == 0) STICKY_INK else block.textColor
        val spans = CodeHighlight.spans(code)
        canvas.save(); canvas.clipRect(Rect(left, top, right, bottom))
        var offset = 0
        for ((index, words) in lines.withIndex()) {
            val baseline = top + pad + spacing * (index + 1) - font.metrics.descent
            if (baseline - spacing > bottom) break
            val number = Fonts.line("${index + 1}", font)
            canvas.drawTextLine(number, left + gutter - pad - number.width, baseline, fresh().apply { color = CODE_GUTTER })
            var x = left + gutter + pad; var at = 0
            fun run(until: Int, colour: Int) {
                if (until <= at) return
                val part = Fonts.line(words.substring(at, until), font)
                canvas.drawTextLine(part, x, baseline, fresh().apply { color = colour }); x += part.width; at = until
            }
            for (span in spans) {
                if (span.end <= offset || span.start >= offset + words.length) continue
                run((span.start - offset).coerceIn(0, words.length), ink)
                run((span.end - offset).coerceIn(0, words.length), when (span.kind) {
                    CodeHighlight.Kind.Keyword -> CODE_KEYWORD
                    CodeHighlight.Kind.Text -> CODE_STRING
                    CodeHighlight.Kind.Comment -> CODE_GUTTER
                    CodeHighlight.Kind.Number -> CODE_NUMBER
                })
            }
            run(words.length, ink)
            offset += words.length + 1
        }
        canvas.restore()
    }

    /** Study covers outside study mode: a faint tint with a dashed edge. */
    private fun drawCovers(canvas: Canvas, page: NotebookPage, w: Float, h: Float) {
        val hidden = page.layers.filterNot { it.visible }.map { it.id }.toSet()
        page.blocks.filter { it.kind == InkBlock.Cover && it.layerId !in hidden }.sortedBy { it.z }.forEach { cover ->
            val width = cover.width * w; val height = cover.height * h
            val box = RRect.makeXYWH(cover.x * w, cover.y * h, width, height, minOf(width, height) * .12f)
            val colour = if (cover.fill == 0) COVER else cover.fill
            canvas.drawRRect(box, fresh().apply { color = colour.withAlpha(56) })
            canvas.drawRRect(box, fresh().apply { mode = PaintMode.STROKE; strokeWidth = (w * .003f).coerceAtLeast(1f); color = colour; pathEffect = PathEffect.makeDash(floatArrayOf(w * .012f, w * .008f), 0f) })
        }
    }

    /** The paper of an infinite canvas over the visible part of its world; [width] is the world's own page width. */
    fun drawInfinitePaper(canvas: Canvas, template: String, width: Float, left: Float, top: Float, right: Float, bottom: Float, zoom: Float) {
        val paper = InfinitePaper.parse(template) ?: InfinitePaper("blank")
        canvas.drawRect(Rect(left, top, right, bottom), fresh().apply { color = paper.background })
        if (paper.pattern == "blank") return
        val z = zoom.coerceAtLeast(.001f)
        var gap = width * paper.gapFraction
        while (gap * z < 8f) gap *= 2f
        val marks = PagePaper.canvasMarks(paper.color)
        val pen = fresh().apply { mode = PaintMode.STROKE; strokeCap = PaintStrokeCap.ROUND; strokeWidth = 1f / z }
        val x0 = floor(left / gap) * gap; val y0 = floor(top / gap) * gap
        fun rule(at: Float) { pen.color = if (paper.pattern == "sheet" && round(at / gap).toLong() % 5L == 0L) marks.major else marks.rule }
        if (paper.pattern == "dots") {
            pen.color = marks.dot; pen.strokeWidth = (2.2f / z).coerceAtLeast(width / 800f)
            var y = y0; while (y <= bottom) { var x = x0; while (x <= right) { canvas.drawPoint(x, y, pen); x += gap }; y += gap }
            return
        }
        var y = y0; while (y <= bottom) { rule(y); canvas.drawLine(left, y, right, y, pen); y += gap }
        if (paper.pattern == "lines") return
        var x = x0; while (x <= right) { rule(x); canvas.drawLine(x, top, x, bottom, pen); x += gap }
    }

    private companion object {
        const val STICKY = 0xFFFDDC8C.toInt()
        const val STICKY_INK = 0xFF3A3326.toInt()
        const val COVER = 0xFF6F9F92.toInt()
        const val CODE_FILL = 0xFFF3F4F1.toInt()
        const val CODE_GUTTER = 0xFF8A918E.toInt()
        const val CODE_KEYWORD = 0xFF2F7A68.toInt()
        const val CODE_STRING = 0xFFAE6140.toInt()
        const val CODE_NUMBER = 0xFF5A5A9C.toInt()
    }
}
