package com.allient.folio

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot

/**
 * Tells a tap on something the canvas draws over the page from writing that begins there: the touch is kept until it lifts (a tap),
 * moves or, with [patience], stays down; then it goes to the page from where it began.
 */
internal class TapHold(private val view: View, private val patience: Long? = null) {
    private var held: MotionEvent? = null
    private var tapped: String? = null
    private var replaying = false
    private val waited = Runnable { if (held != null) replay() }

    /** [hit] is what is under a finger or pen that lands. True when the event is used here. */
    fun touch(event: MotionEvent, hit: () -> String?, onTap: (String) -> Unit): Boolean {
        if (replaying) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                forget()
                tapped = hit() ?: return false
                held = MotionEvent.obtain(event)
                patience?.let { view.postDelayed(waited, it) }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val down = held ?: return false
                if (hypot(event.x - down.x, event.y - down.y) <= ViewConfiguration.get(view.context).scaledTouchSlop) return true
                replay()
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (held != null) replay()
            MotionEvent.ACTION_UP -> {
                val id = tapped?.takeIf { held != null } ?: return false
                forget()
                view.performClick(); onTap(id)
                return true
            }
            MotionEvent.ACTION_CANCEL -> { val had = held != null; forget(); return had }
        }
        return false
    }

    private fun replay() {
        val down = held ?: return
        held = null; tapped = null; view.removeCallbacks(waited)
        replaying = true
        try { view.onTouchEvent(down) } finally { replaying = false; down.recycle() }
    }

    private fun forget() { view.removeCallbacks(waited); held?.recycle(); held = null; tapped = null }
}

/** The arrow in the corner of a sticky note that folds it, and the strips of folded notes, which a tap opens (issue #60). Never part of the page. */
internal class NoteFolds(view: View) {
    private val density = view.resources.displayMetrics.density
    private val hold = TapHold(view, patience = 250)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x17000000 }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = StickyInk }
    private val path = Path()

    private fun roomy(note: InkBlock, width: Int, height: Int, zoom: Float) = note.width * width * zoom >= 88f * density && note.height * height * zoom >= 56f * density

    /** On a canvas already moved and zoomed to the page. */
    fun draw(canvas: Canvas, notes: List<InkBlock>, width: Int, height: Int, zoom: Float) {
        val unit = density / zoom
        for (note in notes) if (!StickyFold.isFolded(note) && roomy(note, width, height, zoom)) {
            val x = (note.x + note.width) * width - 17f * unit; val y = note.y * height + 17f * unit
            canvas.drawCircle(x, y, 11f * unit, disc)
            path.rewind(); path.moveTo(x - 4.5f * unit, y + 2.2f * unit); path.lineTo(x, y - 2.3f * unit); path.lineTo(x + 4.5f * unit, y + 2.2f * unit)
            canvas.drawPath(path, arrow.apply { strokeWidth = 1.8f * unit })
        }
    }

    fun at(x: Float, y: Float, notes: List<InkBlock>, width: Int, height: Int, zoom: Float): String? {
        val px = x * width; val py = y * height; val unit = density / zoom
        return notes.lastOrNull { note ->
            if (StickyFold.isFolded(note)) px in note.x * width..(note.x + note.width) * width && py in note.y * height - 4f * unit..(note.y + note.height) * height + 4f * unit
            else roomy(note, width, height, zoom) && hypot(px - ((note.x + note.width) * width - 17f * unit), py - (note.y * height + 17f * unit)) <= 20f * unit
        }?.id
    }

    fun touch(event: MotionEvent, hit: () -> String?, onTap: (String) -> Unit) = hold.touch(event, hit, onTap)

    companion object {
        /** A strip in parts of the page's height, tall enough to be tapped. */
        fun tall(height: Int, density: Float): Float = (36f * density / height.coerceAtLeast(1)).coerceIn(.028f, .07f)
    }
}

/** A folded note: its first words, or a line of writing when it has none, after an arrow that says it opens. */
internal fun drawFoldedNote(canvas: Canvas, note: InkBlock, left: Float, top: Float, right: Float, bottom: Float, w: Float, paint: Paint) {
    val tall = bottom - top; val ink = if (note.textColor == 0) StickyInk else note.textColor
    paint.style = Paint.Style.FILL; paint.setShadowLayer(w * .004f, 0f, w * .002f, 0x33000000)
    paint.color = if (note.fill == 0) StickyColors.first() else note.fill
    canvas.drawRoundRect(left, top, right, bottom, tall * .24f, tall * .24f, paint); paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND; paint.color = ink; paint.strokeWidth = tall * .055f
    val middle = (top + bottom) / 2f; val arrow = left + tall * .5f
    canvas.drawPath(Path().apply { moveTo(arrow - tall * .13f, middle - tall * .07f); lineTo(arrow, middle + tall * .07f); lineTo(arrow + tall * .13f, middle - tall * .07f) }, paint)
    val start = left + tall * .95f; val end = right - tall * .4f
    if (end <= start) return
    val words = note.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
    if (words == null) {
        val step = tall * .2f; var x = start; var up = true
        canvas.drawPath(Path().apply { moveTo(x, middle); while (x + step <= end) { quadTo(x + step / 2f, middle + if (up) -tall * .2f else tall * .2f, x + step, middle); x += step; up = !up } }, paint.apply { alpha = 150 })
        paint.alpha = 255
    } else {
        val text = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = tall * .42f }
        canvas.drawText(android.text.TextUtils.ellipsize(words, text, end - start, android.text.TextUtils.TruncateAt.END).toString(), start, middle - (text.ascent() + text.descent()) / 2f, text)
    }
}

/**
 * Where a note of this size goes: in the middle of what is on the screen ([view], parts of the page), or as near to it as there is
 * room between what is written, drawn and placed there ([taken]).
 */
internal fun freePlace(middle: RectF, view: RectF, taken: List<RectF>): RectF {
    fun clash(place: RectF) = taken.count { RectF.intersects(it, place) }
    if (clash(middle) == 0) return middle
    val across = (view.width() - middle.width()).coerceAtLeast(0f); val down = (view.height() - middle.height()).coerceAtLeast(0f)
    val places = (0..8).flatMap { row -> (0..6).map { column -> RectF(middle).apply { offsetTo(view.left + across * column / 6f, view.top + down * row / 8f) } } }
    return places.filter { clash(it) == 0 }.minByOrNull { hypot(it.centerX() - middle.centerX(), it.centerY() - middle.centerY()) } ?: middle
}

/** The two ways to add a sticky note, each a note of the chosen colour: with the pen, first, or with the keyboard. */
@Composable
internal fun AddStickyNote(preferences: SharedPreferences, onAdd: (colour: Int, byHand: Boolean) -> Unit) {
    var colour by remember { mutableIntStateOf(preferences.getInt(STICKY_COLOUR, StickyColors.first()).takeIf { it in StickyColors } ?: StickyColors.first()) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StickyColors.forEach { option -> ColorDot(option, option == colour, stringResource(R.string.block_note_color, option.toUInt().toString(16)), diameter = 32) { colour = option; preferences.edit().putInt(STICKY_COLOUR, option).apply() } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(true to R.string.editor_sticky_hand, false to R.string.editor_sticky_type).forEach { (byHand, label) ->
                Column(Modifier.weight(1f).testTag(if (byHand) "sticky-by-hand" else "sticky-by-typing").clip(RoundedCornerShape(4.dp, 4.dp, 22.dp, 4.dp)).background(Color(colour))
                    .clickable(role = Role.Button) { onAdd(colour, byHand) }.semantics(mergeDescendants = true) {}.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.CenterStart) {
                        if (byHand) androidx.compose.foundation.Canvas(Modifier.size(104.dp, 44.dp)) {
                            val line = androidx.compose.ui.graphics.Path().apply {
                                moveTo(size.width * .02f, size.height * .62f)
                                cubicTo(size.width * .12f, -size.height * .1f, size.width * .2f, size.height * .1f, size.width * .15f, size.height * .8f)
                                cubicTo(size.width * .26f, size.height * .2f, size.width * .34f, size.height * .3f, size.width * .33f, size.height * .8f)
                                cubicTo(size.width * .46f, size.height * .1f, size.width * .58f, size.height * .4f, size.width * .44f, size.height * .78f)
                                cubicTo(size.width * .6f, size.height * 1f, size.width * .66f, size.height * .3f, size.width * .72f, size.height * .34f)
                                cubicTo(size.width * .66f, size.height * .96f, size.width * .82f, size.height * .9f, size.width * .98f, size.height * .5f)
                            }
                            drawPath(line, Color(StickyInk), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                        } else Text("Aa", fontSize = 40.sp, color = Color(StickyInk))
                    }
                    Text(stringResource(label), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(StickyInk))
                }
            }
        }
    }
}

private const val STICKY_COLOUR = "stickyColour"
