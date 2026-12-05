package com.allient.folio

import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

/** Steepest climb or fall that is taken for a crooked line (about 15°); more is meant. */
private const val STEEPEST = .27f
/** How far a line's height may be scaled towards the others'. */
private const val MOST_RESIZE = .15f
/** How far a word gap may move, as a share of itself. */
private const val MOST_SPACING = .4f

private class Dot(var x: Float, var y: Float)

private fun median(values: List<Float>): Float = values.sorted().let { if (it.isEmpty()) 0f else (it[(it.size - 1) / 2] + it[it.size / 2]) / 2f }

/**
 * The writer's own ink, made neater with geometry only: each written line is levelled, its word gaps are evened and,
 * across several lines, slant and letter height are brought towards their middle value. Letter shapes are not redrawn.
 * [shape] is the page's height over its width. Strokes come back in the same order under new ids.
 */
internal fun tidyHandwriting(strokes: List<InkStroke>, shape: Float): List<InkStroke> {
    // Work in square units (600 across the page), where angles and distances mean what they look like.
    val high = 600f * shape
    val dots = strokes.associate { s -> s.id to s.points.map { Dot(it.x * 600f, it.y * high) } }
    val lines = HandwritingLayout.lines(strokes).map { line -> line.map { dots.getValue(it.id) } }
    fun height(stroke: List<Dot>) = stroke.maxOf { it.y } - stroke.minOf { it.y }
    // The usual height of a letter in each line, ignoring dots and dashes through a high percentile.
    val letter = lines.map { line -> line.map(::height).sorted()[(line.size - 1) * 3 / 4].coerceAtLeast(1f) }

    lines.forEachIndexed { index, line -> level(line, letter[index]) }

    if (lines.size > 1) {
        val slants = lines.map(::slant)
        val commonSlant = median(slants)
        val commonHeight = median(letter)
        lines.forEachIndexed { index, line ->
            val scale = (commonHeight / letter[index]).coerceIn(1f - MOST_RESIZE, 1f + MOST_RESIZE)
            val shear = commonSlant - slants[index]
            val left = line.minOf { s -> s.minOf { it.x } }
            val base = median(line.map { s -> s.maxOf { it.y } })
            line.flatten().forEach { dot ->
                dot.x = left + (dot.x + shear * (dot.y - base) - left) * scale
                dot.y = base + (dot.y - base) * scale
            }
        }
    }

    lines.forEachIndexed { index, line -> space(line, letter[index]) }

    return strokes.map { stroke ->
        val moved = dots.getValue(stroke.id)
        stroke.copy(id = UUID.randomUUID().toString(), points = stroke.points.mapIndexed { i, point -> point.copy(x = moved[i].x / 600f, y = moved[i].y / high) })
    }
}

/** Turns a line so its baseline is flat. The baseline is the median slope under the writing, so descenders don't tilt it. */
private fun level(line: List<List<Dot>>, letter: Float) {
    val all = line.flatten()
    if (all.isEmpty()) return
    val left = all.minOf { it.x }
    val width = all.maxOf { it.x } - left
    // A short word says too little about the direction of a line.
    if (width < letter * 3f) return
    val lowest = all.groupBy { ((it.x - left) / letter).toInt() }.values.map { bin -> bin.maxBy { it.y } }
    val slopes = lowest.flatMapIndexed { i, a -> lowest.drop(i + 1).filter { abs(it.x - a.x) > letter }.map { (it.y - a.y) / (it.x - a.x) } }
    val slope = median(slopes)
    if (slope == 0f || abs(slope) > STEEPEST) return
    val angle = -atan(slope)
    val centerX = left + width / 2f
    val centerY = median(lowest.map { it.y })
    all.forEach { dot ->
        val x = dot.x - centerX
        val y = dot.y - centerY
        dot.x = centerX + x * cos(angle) - y * sin(angle)
        dot.y = centerY + x * sin(angle) + y * cos(angle)
    }
}

/** How much the upright parts of a line lean, as sideways travel per unit of height (weighted by that height). */
private fun slant(line: List<List<Dot>>): Float {
    var lean = 0f
    var weight = 0f
    line.forEach { stroke ->
        stroke.zipWithNext { a, b ->
            val up = b.y - a.y
            val across = b.x - a.x
            if (abs(up) > abs(across)) { lean += across / up * abs(up); weight += abs(up) }
        }
    }
    return if (weight == 0f) 0f else lean / weight
}

/** Evens the gaps between the words of a line; a word keeps its inner spacing, dots and accents. */
private fun space(line: List<List<Dot>>, letter: Float) {
    val words = mutableListOf<MutableList<List<Dot>>>()
    var right = 0f
    line.sortedBy { s -> s.minOf { it.x } }.forEach { stroke ->
        if (words.isEmpty() || stroke.minOf { it.x } - right > letter * .5f) words += mutableListOf(stroke) else words.last() += stroke
        right = maxOf(right, stroke.maxOf { it.x })
    }
    // With one gap there is nothing to compare it to.
    if (words.size < 3) return
    val gaps = words.zipWithNext { a, b -> b.minOf { s -> s.minOf { it.x } } - a.maxOf { s -> s.maxOf { it.x } } }
    val usual = median(gaps)
    var shift = 0f
    gaps.forEachIndexed { index, gap ->
        shift += (usual - gap).coerceIn(-gap * MOST_SPACING, gap * MOST_SPACING)
        words[index + 1].flatten().forEach { it.x += shift }
    }
}
