package com.allient.folio

import android.graphics.Paint
import kotlin.math.abs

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
