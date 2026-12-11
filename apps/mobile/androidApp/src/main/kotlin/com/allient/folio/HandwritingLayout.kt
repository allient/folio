package com.allient.folio

import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.sqrt

/** Turning handwriting into a text block that keeps its lines and stays on the page. */
internal object HandwritingLayout {
    private class Box(val stroke: InkStroke, val top: Float, val bottom: Float) {
        val center = (top + bottom) / 2f
        val height = bottom - top
    }

    /**
     * [strokes] grouped into written lines, top to bottom, each keeping the writing order. Heights are in page units
     * (600 × 960). A stroke belongs to the line whose middle is close to its own; dots, accents and dashes are too small
     * to start a line and join the nearest one.
     */
    fun lines(strokes: List<InkStroke>): List<List<InkStroke>> {
        val boxes = strokes.filter { it.points.isNotEmpty() }.map { stroke ->
            Box(stroke, stroke.points.minOf { it.y } * 960f, stroke.points.maxOf { it.y } * 960f)
        }
        if (boxes.isEmpty()) return emptyList()
        // A tall letter's height: most strokes are shorter, so look high in the distribution.
        val letter = boxes.map { it.height }.sorted()[(boxes.size - 1) * 3 / 4].coerceAtLeast(1f)
        val (marks, letters) = boxes.partition { it.height < letter * .35f }
        val lines = mutableListOf<MutableList<Box>>()
        fun middle(line: List<Box>) = line.map { it.center }.average().toFloat()
        letters.ifEmpty { boxes }.sortedBy { it.center }.forEach { box ->
            val line = lines.lastOrNull()?.takeIf { abs(box.center - middle(it)) < letter * .7f }
            if (line != null) line += box else lines += mutableListOf(box)
        }
        if (letters.isNotEmpty()) marks.forEach { mark -> lines.minBy { abs(mark.center - middle(it)) } += mark }
        val order = strokes.withIndex().associate { it.value.id to it.index }
        return lines.sortedBy(::middle).map { line -> line.map { it.stroke }.sortedBy { order[it.id] } }
    }

    /** The usual height of a written line, in page units: what the text size follows. */
    fun lineHeight(strokes: List<InkStroke>): Float {
        val heights = lines(strokes).map { line -> (line.maxOf { s -> s.points.maxOf { it.y } } - line.minOf { s -> s.points.minOf { it.y } }) * 960f }.sorted()
        return heights.getOrElse(heights.size / 2) { 0f }
    }

    /** The box of [line]'s letters in page units, from its baseline, in [block]'s font and size. */
    fun letters(line: String, block: InkText): Rect {
        val bounds = Rect()
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = block.size; typeface = InkTextTypefaces.typeface(block) }.getTextBounds(line, 0, line.length, bounds)
        return bounds
    }

    /**
     * The font size at which [text] takes up about the room the writing in [strokes] did. A font size is not the height
     * of its letters, and faces are narrower or wider than a hand, so the words are measured: the size follows the
     * line's height, then leans halfway to what its length asks for, since both can't match without stretching letters,
     * and never makes the text longer than the writing.
     * [shape] is the page's height over its width, which turns the strokes' 0–1 heights into the text's units.
     */
    fun size(strokes: List<InkStroke>, text: String, face: InkText, shape: Float): Float {
        val measured = letters(text.lineSequence().maxBy { it.length }, face.copy(size = 100f))
        // Marks with next to no height ("-") say nothing about size: assume a usual share.
        val tall = lineHeight(strokes) * 600f * shape / 960f * 100f / measured.height().coerceAtLeast(35)
        val written = lines(strokes).maxOf { line -> line.maxOf { s -> s.points.maxOf { it.x } } - line.minOf { s -> s.points.minOf { it.x } } } * 600f
        val long = written * 100f / measured.width().coerceAtLeast(35)
        // Limited, so widely spaced or crammed letters don't blow the text up or shrink it away.
        // The text never ends past where the writing did: what is written right after it would be covered, and it would
        // not be where the writer put it.
        return minOf(tall * sqrt((long / tall).coerceIn(.6f, 1.8f)), long * 1.03f).coerceIn(12f, 200f)
    }

    /** The ranges of [line] that are one visible letter each: grapheme clusters, so signs stay with their base letter. */
    fun letterClusters(line: String): List<Pair<Int, Int>> {
        val breaks = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT).apply { setText(line) }
        val ranges = mutableListOf<Pair<Int, Int>>()
        var start = breaks.first()
        var end = breaks.next()
        while (end != java.text.BreakIterator.DONE) { ranges += start to end; start = end; end = breaks.next() }
        return ranges
    }

    /**
     * The letters of [block] as ink: one filled shape per letter, cut from the font's outlines where the text would be
     * drawn, in the colour and layer of [like]. They erase, select and move like any other ink.
     */
    fun glyphs(block: InkText, like: InkStroke, shape: Float): List<InkStroke> {
        val pageWidth = 1200f; val pageHeight = pageWidth * shape
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = block.size * pageWidth / 600f; typeface = InkTextTypefaces.typeface(block) }
        val lineHeight = paint.fontSpacing * block.lineSpacing.coerceIn(.6f, 2.5f)
        val strokes = mutableListOf<InkStroke>()
        block.text.lines().forEachIndexed { row, line ->
            val baseline = block.y * pageHeight + row * lineHeight
            // A letter is what is seen as one: a consonant with its vowel sign or a conjunct is one shape, not one per code point
            // (cut apart, Devanagari signs come out as dotted circles and the letters are not joined).
            letterClusters(line).forEach { (start, end) ->
                if (line.substring(start, end).isBlank()) return@forEach
                // Offsets come from the text before the letter, so kerning between letters is kept.
                val path = android.graphics.Path()
                paint.getTextPath(line, start, end, block.x * pageWidth + paint.measureText(line, 0, start), baseline, path)
                FilledInkEraser.polygon(path, pageWidth, pageHeight)?.let { points ->
                    strokes += like.copy(id = java.util.UUID.randomUUID().toString(), points = points, engine = FilledInkEraser.FORMAT, filled = true, fillColor = like.color)
                }
            }
        }
        return strokes
    }

    /**
     * The size for the next piece of writing: [previous] again when the writing is about as big (within a quarter), so
     * pieces written one after another keep one size instead of changing every time the pen lifts.
     */
    fun steady(size: Float, previous: Float?): Float = if (previous != null && size in previous * .75f..previous * 1.33f) previous else size

    /** [block] moved to the left edge of the line of text just above it, when it starts about there (within 6 % of the page). */
    fun alignLeft(block: InkText, others: List<InkText>, shape: Float): InkText {
        val line = block.size / (600f * shape)
        val above = others.filter { it.layerId == block.layerId && it.kind == "plain" && it.y <= block.y + line * .2f && block.y - it.y < line * 3.2f && abs(it.x - block.x) < .06f }
            .maxByOrNull { it.y } ?: return block
        return block.copy(x = above.x)
    }

    /** Width of [line] as a fraction of the page, drawn with [block]'s font and size. */
    fun width(line: String, block: InkText): Float {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = block.size * 2f; typeface = InkTextTypefaces.typeface(block) } // a 1200 px page
        return paint.measureText(line) / 1200f
    }

    /**
     * [block] with its long lines broken between words so none is wider than [maxWidth] (a fraction of the page), and
     * its box sized to the widest line. Text is drawn only where it has line breaks, so they are written into it.
     */
    fun fit(block: InkText, maxWidth: Float, widthOf: (String) -> Float = { width(it, block) }): InkText {
        val wrapped = block.text.lines().flatMap { paragraph ->
            val out = mutableListOf<String>()
            var line = ""
            paragraph.split(' ').forEach { word ->
                val longer = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && widthOf(longer) > maxWidth) { out += line; line = word } else line = longer
            }
            out + line
        }
        val widest = wrapped.maxOf(widthOf)
        return block.copy(text = wrapped.joinToString("\n"), boxWidth = (widest + .02f).coerceIn(.08f, 1f))
    }
}
