package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Handwriting-like ink for tests that run the real recognizer. [text] is drawn in Kalam (a handwritten font with Latin
 * and Devanagari), thinned to its centre line (Zhang-Suen) and traced into pen strokes, so the recognizer sees single
 * lines as a pen draws them rather than letter outlines. Strokes are in page fractions; the text starts at ([left],
 * [top]) page units of 600 × 960 and is about [size] units tall. Strokes go left to right, one after another in time.
 */
internal object WrittenInk {
    private const val PIXELS = 160f

    private val kalam: Typeface by lazy {
        Typeface.createFromAsset(InstrumentationRegistry.getInstrumentation().targetContext.assets, "fonts/hand/Kalam.ttf")
    }

    fun write(text: String, left: Float, top: Float, size: Float = 48f): List<InkStroke> {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = kalam; textSize = PIXELS; color = Color.BLACK }
        val width = (paint.measureText(text) + PIXELS * .4f).toInt()
        val height = (PIXELS * 1.6f).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { drawColor(Color.WHITE); drawText(text, PIXELS * .2f, PIXELS * 1.15f, paint) }
        val ink = Array(height) { y -> BooleanArray(width) { x -> Color.red(bitmap.getPixel(x, y)) < 128 } }
        bitmap.recycle()
        thin(ink)
        val scale = size / PIXELS
        var clock = 0L
        // Left to right, with the headline of Devanagari (a long flat line) drawn last, as people write it.
        fun headline(line: List<Pair<Int, Int>>) = (line.maxOf { it.first } - line.minOf { it.first }) > PIXELS * .5f &&
            (line.maxOf { it.second } - line.minOf { it.second }) < PIXELS * .12f
        return trace(ink).filter { it.size >= 6 }.sortedWith(compareBy({ headline(it) }, { line -> line.minOf { it.first } })).map { line ->
            val points = line.mapIndexed { i, (x, y) -> InkPoint((left + x * scale) / 600f, (top + (y - PIXELS * .35f) * scale) / 960f, .5f, i * 6L) }
            clock += line.size * 6L + 150L
            InkStroke("Pen", 0xFF232927.toInt(), 2f, points)
        }
    }

    /** Zhang-Suen thinning in place: what is left is one pixel wide. */
    private fun thin(ink: Array<BooleanArray>) {
        val h = ink.size
        val w = ink[0].size
        fun at(x: Int, y: Int) = if (x in 0 until w && y in 0 until h && ink[y][x]) 1 else 0
        var changed = true
        while (changed) {
            changed = false
            for (pass in 0..1) {
                val clear = mutableListOf<Pair<Int, Int>>()
                for (y in 1 until h - 1) for (x in 1 until w - 1) {
                    if (!ink[y][x]) continue
                    val p = intArrayOf(at(x, y - 1), at(x + 1, y - 1), at(x + 1, y), at(x + 1, y + 1), at(x, y + 1), at(x - 1, y + 1), at(x - 1, y), at(x - 1, y - 1))
                    val count = p.sum()
                    val turns = (0..7).count { p[it] == 0 && p[(it + 1) % 8] == 1 }
                    val ok = if (pass == 0) p[0] * p[2] * p[4] == 0 && p[2] * p[4] * p[6] == 0 else p[0] * p[2] * p[6] == 0 && p[0] * p[4] * p[6] == 0
                    if (count in 2..6 && turns == 1 && ok) clear += x to y
                }
                clear.forEach { (x, y) -> ink[y][x] = false }
                if (clear.isNotEmpty()) changed = true
            }
        }
    }

    /** The skeleton as polylines: each walk starts at an end (or anywhere on a loop) and follows unvisited pixels. */
    private fun trace(ink: Array<BooleanArray>): List<List<Pair<Int, Int>>> {
        val h = ink.size
        val w = ink[0].size
        val seen = Array(h) { BooleanArray(w) }
        val around = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
        fun on(x: Int, y: Int) = x in 0 until w && y in 0 until h && ink[y][x]
        fun neighbours(x: Int, y: Int) = around.map { (dx, dy) -> x + dx to y + dy }.filter { (nx, ny) -> on(nx, ny) }
        val lines = mutableListOf<List<Pair<Int, Int>>>()
        fun walk(start: Pair<Int, Int>) {
            val line = mutableListOf(start)
            seen[start.second][start.first] = true
            var current = start
            var direction = 0 to 0
            while (true) {
                val next = neighbours(current.first, current.second).filter { (nx, ny) -> !seen[ny][nx] }
                    .maxByOrNull { (nx, ny) -> (nx - current.first) * direction.first + (ny - current.second) * direction.second } ?: break
                direction = next.first - current.first to next.second - current.second
                seen[next.second][next.first] = true
                line += next
                current = next
            }
            lines += line
        }
        for (y in 0 until h) for (x in 0 until w) if (on(x, y) && !seen[y][x] && neighbours(x, y).size == 1) walk(x to y)
        for (y in 0 until h) for (x in 0 until w) if (on(x, y) && !seen[y][x]) walk(x to y)
        return lines
    }
}
