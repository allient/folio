package com.allient.folio

import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.sqrt

/** Turning handwriting into a text block that keeps its lines and stays on the page. */
internal object HandwritingLayout {
    /** The size of a text box when the writing gives nothing to measure, as for a new text box. */
    const val DEFAULT_SIZE = 22f
    /** Writing done with the page zoomed out is many times bigger on the page than at 100 %, and its text as well. */
    const val LARGEST_SIZE = LARGEST_TEXT_SIZE

    private class Box(val stroke: InkStroke, val top: Float, val bottom: Float, val left: Float = 0f, val right: Float = 0f) {
        val center = (top + bottom) / 2f
        val height = bottom - top
    }

    /**
     * [strokes] grouped into written lines, top to bottom, each keeping the writing order. Heights are in page units
     * (600 × 960). A stroke belongs to the line whose middle is close to its own; dots, accents and dashes are too small
     * to start a line and join the nearest one; a sign or a tail touching a taller line and reaching over its words joins that line.
     */
    fun lines(strokes: List<InkStroke>): List<List<InkStroke>> {
        val boxes = strokes.filter { it.points.isNotEmpty() }.map { stroke ->
            Box(stroke, stroke.points.minOf { it.y } * 960f, stroke.points.maxOf { it.y } * 960f, stroke.points.minOf { it.x } * 600f, stroke.points.maxOf { it.x } * 600f)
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
        // A sign written above a headline (Devanagari े and ै, the hook of ि or ी, a chandrabindu) or a tail hanging under it
        // can be taller than a dot and further from its word's middle than a letter, so it starts a line (issue #16). Two
        // neighbouring lines are one when they touch, the smaller is clearly shorter and reaches over the other sideways (a
        // sign may stick out past the word's end, as ै after म does): real lines of writing have a gap between them and
        // are about as tall as each other.
        fun top(line: List<Box>) = line.minOf { it.top }
        fun bottom(line: List<Box>) = line.maxOf { it.bottom }
        fun height(line: List<Box>) = bottom(line) - top(line)
        val sorted = lines.sortedBy(::middle).toMutableList()
        var index = 0
        while (index < sorted.size - 1) {
            val above = sorted[index]
            val below = sorted[index + 1]
            val (small, large) = if (height(above) <= height(below)) above to below else below to above
            val left = small.minOf { it.left }
            val right = small.maxOf { it.right }
            val shared = minOf(right, large.maxOf { it.right }) - maxOf(left, large.minOf { it.left })
            val touch = top(below) - bottom(above) <= letter * .2f
            // A sign written above the next line's headline lies between the two lines and touches both: it goes with the one it is
            // closer to, the line under it, or it would be taken for a sign of the word above (issue #16).
            val after = sorted.getOrNull(index + 2)
            val gapUp = top(below) - bottom(above)
            val gapDown = if (after != null) top(after) - bottom(below) else Float.MAX_VALUE
            // It rests on the next line's headline (touching it) while it only brushes the line above.
            val closerToNext = small === below && after != null && (gapDown < gapUp || (gapDown <= letter * .06f && gapUp > -letter * .2f))
            if (!closerToNext && touch && height(small) < height(large) * .8f && shared > -letter * .25f) {
                large += small; sorted.removeAt(sorted.indexOfFirst { it === small }); index = maxOf(0, index - 1)
            } else index++
        }
        val order = strokes.withIndex().associate { it.value.id to it.index }
        return sorted.map { line -> line.map { it.stroke }.sortedBy { order[it.id] } }
    }

    /**
     * [line]'s words, left to right, each keeping the writing order: strokes split where the gap between them is wider
     * than 0.4 of the line's height. Letters of a word sit closer, and a Devanagari word hangs from one headline.
     */
    fun words(line: List<InkStroke>): List<List<InkStroke>> {
        val drawn = line.filter { it.points.isNotEmpty() }
        if (drawn.isEmpty()) return emptyList()
        val height = (drawn.maxOf { s -> s.points.maxOf { it.y } } - drawn.minOf { s -> s.points.minOf { it.y } }) * 960f
        val order = line.withIndex().associate { it.value.id to it.index }
        val words = mutableListOf<MutableList<InkStroke>>()
        var right = Float.NEGATIVE_INFINITY
        drawn.sortedBy { s -> s.points.minOf { it.x } }.forEach { stroke ->
            val left = stroke.points.minOf { it.x } * 600f
            if (words.isEmpty() || left - right > height * .4f) words += mutableListOf(stroke) else words.last() += stroke
            right = maxOf(right, stroke.points.maxOf { it.x } * 600f)
        }
        return words.map { word -> word.sortedBy { order[it.id] } }
    }

    /**
     * Whether [mark], written after [word], is part of it: a sign added above or under a word (a Devanagari े written once
     * the word was already turned into text, issue #16) or a stroke added inside it. It touches the word, is clearly
     * shorter and reaches over it sideways (it may stick out past the word's end); the next word, written beside it
     * after a gap, does not.
     */
    fun belongsTo(mark: List<InkStroke>, word: List<InkStroke>): Boolean {
        if (mark.isEmpty() || word.isEmpty()) return false
        fun box(strokes: List<InkStroke>) = strokes.flatMap { it.points }.let { points ->
            floatArrayOf(points.minOf { it.x } * 600f, points.minOf { it.y } * 960f, points.maxOf { it.x } * 600f, points.maxOf { it.y } * 960f)
        }
        val (left, top, right, bottom) = box(mark)
        val (wordLeft, wordTop, wordRight, wordBottom) = box(word)
        val wordHeight = wordBottom - wordTop
        val gap = maxOf(top - wordBottom, wordTop - bottom)
        val shared = minOf(right, wordRight) - maxOf(left, wordLeft)
        return gap <= wordHeight * .15f && bottom - top < wordHeight * .8f && shared > -wordHeight * .1f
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
        // Writing with no height or length (dots, one flat stroke) makes 0/0: coerceIn keeps a NaN, so give a usual size.
        val size = minOf(tall * sqrt((long / tall).coerceIn(.6f, 1.8f)), long * 1.03f)
        return if (size.isFinite()) size.coerceIn(12f, LARGEST_SIZE) else DEFAULT_SIZE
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
        if (block.runs.isNotEmpty()) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = block.size * 2f; typeface = InkTextTypefaces.typeface(block) } // a 1200 px page
            val words = TextStyles.wrapped(StyledText(block.text, block.styles), maxWidth) { from, to -> StyledWords.width(block, from, to, paint) / 1200f }
            val broken = block.copy(text = words.text, styles = words.styles); var at = 0
            val widest = words.text.split('\n').maxOf { line -> (StyledWords.width(broken, at, at + line.length, paint) / 1200f).also { at += line.length + 1 } }
            return broken.copy(boxWidth = (widest + .02f).coerceIn(.08f, 1f))
        }
        val wrapped = wrappedLines(block.text, maxWidth, widthOf)
        val widest = wrapped.maxOf(widthOf)
        return block.copy(text = wrapped.joinToString("\n"), boxWidth = (widest + .02f).coerceIn(.08f, 1f))
    }
}
