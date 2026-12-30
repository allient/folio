package com.allient.folio

import android.graphics.Bitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

/** Display-only processing of a freshly rendered page; originals and exported PDFs stay intact. */
internal data class ReaderImageAdjustments(
    val embolden: Int = 0,
    val sharpen: Int = 0,
    val bleach: Int = 0,
    val darken: Int = 0,
    val smoothing: Boolean = true,
) {
    /** What [adjustReaderImage] changes in the pixels: smoothing only filters the drawing, so it is not part of a cached page's identity. */
    fun pixelSignature(): Int = ((embolden * 31 + sharpen) * 31 + bleach) * 31 + darken
}

/** Three source rows keep spatial filtering bounded without a second full-page bitmap. */
internal suspend fun adjustReaderImage(bitmap: Bitmap, settings: ReaderImageAdjustments) {
    if (settings.embolden == 0 && settings.sharpen == 0 && settings.bleach == 0 && settings.darken == 0) return
    val width = bitmap.width
    val height = bitmap.height
    val filter = PixelFilter(settings)
    var previous = IntArray(width)
    var current = IntArray(width)
    var next = IntArray(width)
    val output = IntArray(width)
    bitmap.getPixels(current, 0, width, 0, 0, width, 1)
    current.copyInto(previous)
    bitmap.getPixels(next, 0, width, 0, minOf(1, height - 1), width, 1)
    for (y in 0 until height) {
        if (y and 31 == 0) currentCoroutineContext().ensureActive()
        filter.row(previous, current, next, output)
        bitmap.setPixels(output, 0, width, 0, y, width, 1)
        val spare = previous; previous = current; current = next; next = spare
        if (y + 2 < height) bitmap.getPixels(next, 0, width, 0, y + 2, width, 1) else current.copyInto(next)
    }
}

/**
 * The adjustments on one row of pixels. Every page prepared ahead goes through this, so it must be quick: the full sum for
 * each pixel took a second a page on a tablet, and pages turned faster than that showed blank. Most of a page is paper and
 * grey letters: a pixel like its neighbours depends on itself alone, and those of the greys are worked out once.
 */
internal class PixelFilter(settings: ReaderImageAdjustments) {
    private val bold = settings.embolden.coerceIn(0, 5) / 5f
    private val sharp = settings.sharpen.coerceIn(0, 5) * .3f
    private val bleach = settings.bleach.coerceIn(0, 100) / 100f
    private val dark = settings.darken.coerceIn(0, 100) / 100f
    private val spatial = bold != 0f || sharp != 0f
    private val greys = IntArray(256) { alone(it * 0x010101) }

    fun row(previous: IntArray, current: IntArray, next: IntArray, output: IntArray) {
        val last = current.size - 1
        var seen = 0; var became = greys[0]
        for (x in 0..last) {
            val pixel = current[x]
            if (spatial) {
                val above = previous[x]; val below = next[x]; val before = current[if (x == 0) 0 else x - 1]; val after = current[if (x == last) last else x + 1]
                if (pixel != above || pixel != below || pixel != before || pixel != after) { output[x] = among(pixel, above, below, before, after); continue }
            }
            val colour = pixel and 0xFFFFFF
            if (colour != seen) {
                seen = colour
                became = if (colour == (colour and 255) * 0x010101) greys[colour and 255] else alone(colour)
            }
            output[x] = (pixel and -0x1000000) or became
        }
    }

    private fun luminance(pixel: Int) = (((pixel shr 16) and 255) * .2126f + ((pixel shr 8) and 255) * .7152f + (pixel and 255) * .0722f) / 255f

    private fun alone(colour: Int): Int {
        val luminance = luminance(colour); val light = ((luminance - .4f) / .6f).coerceIn(0f, 1f)
        val add = bleach * light * light * 155f; val times = 1f - dark * .65f * (1f - luminance)
        return (level((((colour shr 16) and 255) + add) * times) shl 16) or (level((((colour shr 8) and 255) + add) * times) shl 8) or level(((colour and 255) + add) * times)
    }

    private fun among(pixel: Int, above: Int, below: Int, before: Int, after: Int): Int {
        val luminance = luminance(pixel); val light = ((luminance - .4f) / .6f).coerceIn(0f, 1f)
        val add = bleach * light * light * 155f; val times = 1f - dark * .65f * (1f - luminance)
        var result = pixel and -0x1000000
        var shift = 16
        while (shift >= 0) {
            val center = (pixel shr shift) and 255
            val up = (above shr shift) and 255; val down = (below shr shift) and 255; val left = (before shr shift) and 255; val right = (after shr shift) and 255
            var value = center + bold * (minOf(minOf(center, up, down), minOf(left, right)) - center)
            value += sharp * (center - (up + down + left + right) / 4f)
            result = result or (level((value + add) * times) shl shift)
            shift -= 8
        }
        return result
    }

    private fun level(value: Float) = value.roundToInt().coerceIn(0, 255)
}

/** The colour filter the reader draws pages through; the adjusted export applies the same one. */
internal fun readerPageColorFilter(displayContrast: Float, displayBrightness: Float, enhancement: Float, night: Boolean = false, sepia: Boolean = false): android.graphics.ColorMatrixColorFilter {
    val contrast = displayContrast * (1f + enhancement * .045f)
    val shift = 128f * (1f - contrast) + displayBrightness - enhancement * 1.5f
    val matrix = android.graphics.ColorMatrix(floatArrayOf(contrast,0f,0f,0f,shift, 0f,contrast,0f,0f,shift, 0f,0f,contrast,0f,shift, 0f,0f,0f,1f,0f))
    if (night) matrix.postConcat(NIGHT_PAGES) else if (sepia) matrix.postConcat(SEPIA_PAGES)
    return android.graphics.ColorMatrixColorFilter(matrix)
}

/**
 * Dark pages: invert the lightness and turn the hue back half a circle, so white becomes dark, black becomes light and colours
 * keep their hue (a red heading stays red, a photo does not turn into a negative); then lift the black a little, so the
 * page is a dark grey like the rest of the dark theme and not a hole. Display only: the PDF, its exports and the marks on
 * it never change. This is the CSS `invert(1) hue-rotate(180deg)` matrix.
 */
private val NIGHT_PAGES = android.graphics.ColorMatrix(floatArrayOf(
    .574f * .88f, -1.430f * .88f, -.144f * .88f, 0f, 255f * .88f + 14f,
    -.426f * .88f, -.430f * .88f, -.144f * .88f, 0f, 255f * .88f + 14f,
    -.426f * .88f, -1.430f * .88f, .856f * .88f, 0f, 255f * .88f + 14f,
    0f, 0f, 0f, 1f, 0f,
))

/** Sepia pages: white becomes the sepia of the EPUB pages, black stays; display only, as the dark ones. */
private val SEPIA_PAGES = android.graphics.ColorMatrix(floatArrayOf(
    0xF4 / 255f, 0f, 0f, 0f, 0f,
    0f, 0xE8 / 255f, 0f, 0f, 0f,
    0f, 0f, 0xD0 / 255f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
))
