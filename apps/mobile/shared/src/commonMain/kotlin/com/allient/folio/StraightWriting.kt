package com.allient.folio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Handwriting set straight (issue #60): every written line is turned level around where it starts, and words that stand above or
 * below their line come down or up to it. It stays the person's ink: points are moved, nothing is redrawn.
 */
object StraightWriting {
    /** The steepest line that is still a slip of the hand, not writing put at an angle on purpose. */
    private const val STEEPEST = 35
    /** What nobody would see: a quarter of a degree. */
    private const val LEVEL = .0044f

    private class Spot(val x: Float, val y: Float)
    /** A stroke in square units (600 to the page's width), with the places where it turns up again: on a baseline, mostly. */
    private class Mark(val stroke: InkStroke, val points: List<Spot>) {
        val left = points.minOf { it.x }; val right = points.maxOf { it.x }; val top = points.minOf { it.y }; val bottom = points.maxOf { it.y }
        val height = bottom - top
        fun turned(angle: Float): Mark { val c = cos(angle); val s = sin(angle); return Mark(stroke, points.map { Spot(it.x * c - it.y * s, it.x * s + it.y * c) }) }
        val feet: List<Spot> by lazy {
            val least = height * .2f; val found = mutableListOf<Spot>(); var low = points.first(); var high = points.first(); var falling = true
            for (p in points) {
                if (falling) { if (p.y > low.y) low = p else if (low.y - p.y > least) { found += low; high = p; falling = false } }
                else { if (p.y < high.y) high = p else if (p.y - high.y > least) { low = p; falling = true } }
            }
            if (falling) found += low
            found.ifEmpty { listOf(points.maxBy { it.y }) }
        }
    }

    /** [strokes] of writing straightened; [shape] is the page's height over its width, [limited] when the page ends at its sides. The same list when they are straight already. */
    fun straightened(strokes: List<InkStroke>, shape: Float, limited: Boolean = true): List<InkStroke> {
        val marks = strokes.filter { it.points.isNotEmpty() }.map { s -> Mark(s, s.points.map { Spot(it.x * 600f, it.y * 600f * shape) }) }
        if (marks.size < 2 && marks.none { it.feet.size > 2 }) return strokes
        val piece = marks.map { it.height }.sorted()[(marks.size - 1) * 3 / 4].coerceAtLeast(1f)
        val tilt = tilt(marks, piece)
        // The stem and the bar of a "t" are one letter: what touches moves as one.
        val letters = joined(marks.map { it.turned(-tilt) }, piece)
        val tall = letters.map { letter -> letter.maxOf { it.bottom } - letter.minOf { it.top } }.sorted()[(letters.size - 1) * 3 / 4].coerceAtLeast(1f)
        val moved = mutableMapOf<String, InkStroke>(); val byId = marks.associateBy { it.stroke.id }
        for (line in lines(letters, tall)) {
            val baseline = fit(line.filterNot { it.flat(tall) }.ifEmpty { line }.flatMap { it.feet }, tall)
            val angle = tilt + baseline.first
            if (abs(angle) > STEEPEST * PI.toFloat() / 180f) continue
            val upright = line.map { mark -> byId.getValue(mark.stroke.id).turned(-angle) }
            val feet = upright.filterNot { it.flat(tall) }.ifEmpty { upright }.flatMap { it.feet }
            val base = feet.map { it.y }.median()
            // The line starts where it was written: its first foot keeps its place.
            val start = upright.minOf { it.left }; val c = cos(angle); val s = sin(angle)
            var dx = start * c - base * s - start; val dy = start * s + base * c - base
            if (limited) { dx = minOf(dx, 600f - upright.maxOf { it.right }); dx = maxOf(dx, -start) }
            val lifts = words(upright, tall).flatMap { word ->
                val stands = word.filterNot { it.flat(tall) }.flatMap { it.feet }
                // Few feet say little: "y" alone hangs under its line and is right there.
                val off = if (stands.size < 3) 0f else stands.map { it.y }.median() - base
                word.map { it.stroke.id to if (abs(off) < tall * .6f) -off else 0f }
            }.toMap()
            if (abs(angle) < LEVEL && lifts.values.all { abs(it) < tall * .04f }) continue
            for (mark in upright) {
                val lift = lifts[mark.stroke.id] ?: 0f
                moved[mark.stroke.id] = mark.stroke.copy(points = mark.stroke.points.mapIndexed { i, p -> mark.points[i].let { p.copy(x = (it.x + dx) / 600f, y = (it.y + dy + lift) / (600f * shape)) } })
            }
        }
        return if (moved.isEmpty()) strokes else strokes.map { moved[it.id] ?: it }
    }

    /** A dash, an underline or a dot: it says nothing of where letters stand. */
    private fun Mark.flat(tall: Float) = height < tall * .35f

    /** The turn that puts the most feet at the same heights. */
    private fun tilt(marks: List<Mark>, tall: Float): Float {
        val feet = marks.filterNot { it.flat(tall) }.ifEmpty { marks }.flatMap { it.feet }
        val wide = feet.maxOf { it.x } - feet.minOf { it.x }
        if (feet.size < 3 || wide < tall * 2f) return 0f
        val step = tall * .25f
        fun score(degrees: Float): Float {
            val a = degrees * PI.toFloat() / 180f; val c = cos(a); val s = sin(a); val rows = HashMap<Int, Float>()
            for (foot in feet) { val at = (-foot.x * s + foot.y * c) / step; val row = kotlin.math.floor(at).toInt(); val part = at - row; rows[row] = (rows[row] ?: 0f) + 1f - part; rows[row + 1] = (rows[row + 1] ?: 0f) + part }
            // Of turns as good as each other the smallest: writing is mostly level.
            return rows.values.sumOf { (it * it).toDouble() }.toFloat() * (1f - abs(degrees) * .002f)
        }
        val rough = (-STEEPEST..STEEPEST).maxBy { score(it.toFloat()) }
        return (-4..4).map { rough + it * .25f }.maxBy(::score) * PI.toFloat() / 180f
    }

    /** [marks], about level, as letters or joined words: strokes that touch, unless together they would reach over two lines. */
    private fun joined(marks: List<Mark>, tall: Float): List<List<Mark>> {
        val near = tall * .14f; val groups = marks.mapIndexed { index, mark -> mutableListOf(index to mark) }
        fun touch(a: Mark, b: Mark): Boolean {
            if (a.left > b.right + near || b.left > a.right + near || a.top > b.bottom + near || b.top > a.bottom + near) return false
            return a.points.any { p -> b.points.zipWithNext().any { (q, r) -> away(p, q, r) <= near } || away(p, b.points.first(), b.points.first()) <= near } ||
                b.points.any { p -> a.points.zipWithNext().any { (q, r) -> away(p, q, r) <= near } }
        }
        val order = marks.indices.sortedBy { marks[it].left }; val group = IntArray(marks.size) { it }
        for (a in order.indices) for (b in a + 1 until order.size) {
            val i = order[a]; val j = order[b]
            if (marks[j].left > marks[i].right + near) break
            val one = groups[group[i]]; val other = groups[group[j]]
            if (one === other || !touch(marks[i], marks[j])) continue
            if (maxOf(one.maxOf { it.second.bottom }, other.maxOf { it.second.bottom }) - minOf(one.minOf { it.second.top }, other.minOf { it.second.top }) > tall * 2.6f) continue
            val into = group[i]; val from = group[j]
            for ((index, mark) in other) { group[index] = into; one += index to mark }
            groups[from].clear()
        }
        return groups.filter { it.isNotEmpty() }.map { letter -> letter.map { it.second } }
    }

    private fun away(p: Spot, a: Spot, b: Spot): Float {
        val dx = b.x - a.x; val dy = b.y - a.y; val long = dx * dx + dy * dy
        val at = if (long == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / long).coerceIn(0f, 1f)
        return hypot(p.x - a.x - at * dx, p.y - a.y - at * dy)
    }

    /** A letter or joined word on its way to a line: how high its middle is, where it starts and ends. */
    private class Letter(val marks: List<Mark>) {
        val left = marks.minOf { it.left }; val right = marks.maxOf { it.right }; val top = marks.minOf { it.top }; val bottom = marks.maxOf { it.bottom }
        val x = (left + right) / 2f; val y = (top + bottom) / 2f; val height = bottom - top
    }

    /**
     * [letters], about level, as written lines. Each line is followed from left to right, so lines may slant each in its own way. Middles
     * are compared, not feet: a tail hangs as far under the line as a tall letter stands over it. Small marks join the nearest line.
     */
    private fun lines(letters: List<List<Mark>>, tall: Float): List<List<Mark>> {
        val all = letters.map(::Letter); val (small, large) = all.partition { it.height < tall * .35f }
        val lines = mutableListOf<MutableList<Letter>>()
        fun goesOn(line: List<Letter>, x: Float): Float {
            val near = line.sortedBy { abs(it.x - x) }.take(3); val nearX = near.map { it.x }.average().toFloat(); val nearY = near.map { it.y }.average().toFloat()
            val far = line.filter { abs(it.x - nearX) in tall * 2.5f..tall * 12f }
            val slope = if (far.isEmpty()) 0f else far.map { (nearY - it.y) / (nearX - it.x) }.median()
            return nearY + slope.coerceIn(-.7f, .7f) * (x - nearX)
        }
        for (letter in large.ifEmpty { all }.sortedBy { it.left }) {
            val line = lines.minByOrNull { abs(goesOn(it, letter.x) - letter.y) }?.takeIf { abs(goesOn(it, letter.x) - letter.y) < tall * .9f }
            if (line != null) line += letter else lines += mutableListOf(letter)
        }
        if (large.isNotEmpty()) { val whole = lines.map { it.toList() }; small.forEach { mark -> lines[whole.indices.minBy { abs(goesOn(whole[it], mark.x) - mark.y) }] += mark } }
        return lines.map { line -> line.flatMap { it.marks } }
    }

    /** The slope of the line through most of [feet] (the middle one of all pairs), as an angle, and the feet on it. */
    private fun fit(feet: List<Spot>, tall: Float): Pair<Float, Int> {
        val slopes = feet.indices.flatMap { i -> (i + 1 until feet.size).mapNotNull { j -> (feet[j].x - feet[i].x).let { if (abs(it) < tall * 1.5f) null else (feet[j].y - feet[i].y) / it } } }
        return if (slopes.size < 3) 0f to feet.size else atan2(slopes.median(), 1f) to feet.size
    }

    private fun words(line: List<Mark>, tall: Float): List<List<Mark>> {
        val words = mutableListOf<MutableList<Mark>>(); var end = -Float.MAX_VALUE
        for (mark in line.sortedBy { it.left }) { if (mark.left - end > tall * .45f) words += mutableListOf<Mark>(); words.last() += mark; end = maxOf(end, mark.right) }
        return words
    }

    private fun List<Float>.median(): Float = sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2f }
}
