package com.allient.folio

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

/** The quick filter gives the very pixels the plain sum did. */
class PixelFilterTest {
    @Test fun theQuickFilterChangesNothing() {
        val random = Random(7)
        fun pixel() = when (random.nextInt(5)) { 0, 1 -> -1; 2 -> random.nextInt(256) * 0x010101 or -0x1000000; 3 -> random.nextInt() or -0x1000000; else -> 0 }
        fun row() = IntArray(97).also { row -> var last = pixel(); row.indices.forEach { if (random.nextInt(3) == 0) last = pixel(); row[it] = last } }
        listOf(ReaderImageAdjustments(darken = 12), ReaderImageAdjustments(bleach = 60), ReaderImageAdjustments(embolden = 3), ReaderImageAdjustments(sharpen = 5, darken = 100), ReaderImageAdjustments(5, 2, 100, 40)).forEach { setting ->
            val filter = PixelFilter(setting)
            repeat(300) {
                val above = row(); val here = row(); val below = if (it % 3 == 0) here.copyOf() else row(); val out = IntArray(here.size)
                filter.row(above, here, below, out)
                assertArrayEquals("$setting", plain(above, here, below, setting), out)
            }
        }
    }

    /** The filter as it was up to 1.0.66. */
    private fun plain(previous: IntArray, current: IntArray, next: IntArray, settings: ReaderImageAdjustments): IntArray {
        val bold = settings.embolden / 5f; val sharp = settings.sharpen * .3f; val bleach = settings.bleach / 100f; val dark = settings.darken / 100f
        return IntArray(current.size) { x ->
            val left = (x - 1).coerceAtLeast(0); val right = (x + 1).coerceAtMost(current.size - 1); val pixel = current[x]
            val luminance = (((pixel shr 16) and 255) * .2126f + ((pixel shr 8) and 255) * .7152f + (pixel and 255) * .0722f) / 255f
            val light = ((luminance - .4f) / .6f).coerceIn(0f, 1f)
            var result = pixel and -0x1000000
            for (shift in 16 downTo 0 step 8) {
                val center = (pixel shr shift) and 255; val above = (previous[x] shr shift) and 255; val below = (next[x] shr shift) and 255
                val before = (current[left] shr shift) and 255; val after = (current[right] shr shift) and 255
                var value = center + bold * (minOf(minOf(center, above, below), minOf(before, after)) - center)
                value += sharp * (center - (above + below + before + after) / 4f)
                value += bleach * light * light * 155f
                value *= 1f - dark * .65f * (1f - luminance)
                result = result or (value.roundToInt().coerceIn(0, 255) shl shift)
            }
            result
        }
    }
}
