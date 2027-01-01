package com.allient.folio

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** A word that looks misspelled, by its [box] in parts of the page; or one that was searched for ([found]). */
internal class SpellingMark(val id: String, val box: RectF, val found: Boolean = false)

/**
 * The wavy lines under misspelled words, and the bands over what a search found. They are drawn by the canvas over the page, so nothing that saves, exports or
 * pictures a page has them. A tap on one is reported; anything longer is writing, and goes to the page from where it began.
 * The canvas asks for no mark under a pen that writes: its dots are ink.
 */
internal class SpellingMarks(private val view: View) {
    var marks: List<SpellingMark> = emptyList()
        set(value) { if (field !== value) { field = value; view.invalidate() } }
    var onTap: (String) -> Unit = {}
    private val hold = TapHold(view)
    private val density = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = WAVE }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (FOUND and 0xFFFFFF) or (0x40 shl 24) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = FOUND }
    private val place = RectF()

    /** On a canvas already moved and zoomed to the page; the line keeps one thickness on the screen. */
    fun draw(canvas: Canvas, width: Int, height: Int, zoom: Float) {
        if (marks.isEmpty()) return
        val around = 3f * density / zoom
        for (mark in marks) if (mark.found) {
            place.set(mark.box.left * width - around, mark.box.top * height - around, mark.box.right * width + around, mark.box.bottom * height + around)
            canvas.drawRoundRect(place, around, around, band)
            canvas.drawRoundRect(place, around, around, edge.apply { strokeWidth = 1.5f * density / zoom })
        }
        val step = 3f * density / zoom
        paint.strokeWidth = 1.6f * density / zoom
        val wave = Path()
        for (mark in marks) {
            if (mark.found) continue
            val y = mark.box.bottom * height + 2f * density / zoom
            var x = mark.box.left * width
            val end = maxOf(mark.box.right * width, x + step * 4)
            wave.moveTo(x, y)
            var up = true
            while (x < end) { wave.quadTo(x + step / 2f, if (up) y - step else y + step, x + step, y); x += step; up = !up }
        }
        canvas.drawPath(wave, paint)
    }

    fun at(x: Float, y: Float, width: Int, height: Int, zoom: Float): String? {
        val reach = 8f * density / zoom
        return marks.firstOrNull { x * width in it.box.left * width - reach..it.box.right * width + reach && y * height in it.box.top * height - reach..it.box.bottom * height + reach }?.id
    }

    /** [hit] is the mark under a finger or pen that lands. True when the event is used here. */
    fun touch(event: MotionEvent, hit: () -> String?): Boolean = hold.touch(event, { if (marks.isEmpty()) null else hit() }) { onTap(it) }

    companion object {
        /** Red that can be told from ink on white, dark and coloured paper alike: a mark on the page, not part of the theme. */
        const val WAVE = 0xFFE5484D.toInt()
        /** Folio's green between its light and dark value, for the same reason. */
        const val FOUND = 0xFF3B9C85.toInt()
    }
}
