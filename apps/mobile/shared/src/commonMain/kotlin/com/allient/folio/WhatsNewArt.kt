package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/** The sky behind the title of What's new. The same in both themes, as an illustration is. */
fun DrawScope.drawWhatsNewSky() {
    drawRect(Brush.linearGradient(listOf(Color(0xFF17443A), Color(0xFF2F7A68), Color(0xFF7DB59F)), Offset.Zero, Offset(size.width, size.height)))
    // The ruled lines of a page, very faint: this is a notebook's sky.
    val step = size.height / 7
    for (i in 1..6) drawLine(Color.White.copy(alpha = .07f), Offset(0f, i * step), Offset(size.width, i * step), size.height * .008f)
    listOf(.08f to .20f, .20f to .66f, .33f to .12f, .47f to .78f, .56f to .24f, .70f to .60f, .93f to .72f, .90f to .16f).forEachIndexed { i, (x, y) ->
        drawCircle(Color(0xFFFBE08A).copy(alpha = if (i % 2 == 0) .85f else .5f), size.height * if (i % 3 == 0) .014f else .009f, Offset(x * size.width, y * size.height))
    }
    val cloud = size.height * .2f
    for ((x, r) in listOf(.46f to .8f, .56f to 1.1f, .67f to .95f, .78f to 1.25f, .90f to 1.05f, 1f to 1.3f)) drawCircle(Color.White.copy(alpha = .16f), cloud * r, Offset(x * size.width, size.height * 1.02f))
}

/**
 * The rocket of What's new and the ink line it leaves, looped as a pen would. It is drawn over the card and past its
 * edges: [progress] 0..1 is how far the rocket has come, up to its place at the top right.
 */
fun DrawScope.drawWhatsNewRocket(progress: Float) {
    val w = size.width; val h = size.height
    val way = Path().apply {
        moveTo(w * .03f, h * .96f)
        cubicTo(w * .30f, h * 1.02f, w * .56f, h * .98f, w * .60f, h * .74f)
        cubicTo(w * .63f, h * .55f, w * .49f, h * .52f, w * .50f, h * .70f)
        cubicTo(w * .51f, h * .92f, w * .74f, h * .86f, w * .80f, h * .56f)
    }
    val measure = PathMeasure().apply { setPath(way, false) }
    val at = measure.length * progress.coerceIn(0f, 1f)
    val line = Path().also { measure.getSegment(0f, at, it, true) }
    drawPath(line, Color(0xFFF0BF36), style = Stroke(h * .035f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line, Color.White.copy(alpha = .55f), style = Stroke(h * .009f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val nose = measure.getPosition(at); val heading = measure.getTangent(at)
    val turn = kotlin.math.atan2(heading.y, heading.x) * 180f / kotlin.math.PI.toFloat() + 90f
    // The line ends at the flame: the rocket is moved forward by its own tail.
    val k = h / 150f
    rocketAt(nose.x + heading.x * 40f * k, nose.y + heading.y * 40f * k, k, turn)
}
