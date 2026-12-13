package com.allient.folio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Folio mark written by a pen while the library opens: an ink trail follows the stem, the bar and the page fold with
 * a glowing nib, the real shapes fade in under it, the dot lands with a ripple and a few drops, a glint sweeps over the
 * mark, and then the dot breathes until the library is ready. About 2.3 s end to end; [onFinished] runs when the sequence
 * has played (at once when not [animated]), so the host can keep it on screen until then. With [animated] false (the app coming back after being in the background) the finished mark is shown at once, with no
 * sequence. The shapes are the three paths of `folio_symbol.xml`, the pen follows hand-made centre lines.
 */
@Composable
fun FolioLoading(message: String, modifier: Modifier = Modifier, animated: Boolean = true, onFinished: () -> Unit = {}) {
    val finished by rememberUpdatedState(onFinished)
    val stem = remember { PathParser().parsePathString(STEM).toPath() }
    val fold = remember { PathParser().parsePathString(FOLD).toPath() }
    val dot = remember { PathParser().parsePathString(DOT).toPath() }
    val pens = remember {
        listOf(Pen(PEN_STEM, 40f), Pen(PEN_BAR, 30f), Pen(PEN_FOLD, 32f)).onEach { it.prepare() }
    }
    val clock = remember { Animatable(if (animated) 0f else 1f) }
    LaunchedEffect(animated) {
        if (animated) clock.animateTo(1f, tween(DURATION_MS, easing = LinearEasing))
        finished()
    }
    val breathe by rememberInfiniteTransition().animateFloat(
        1f, 1.16f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
    )
    val t = clock.value
    fun span(from: Float, to: Float, easing: Easing = FastOutSlowInEasing) = easing.transform(((t - from) / (to - from)).coerceIn(0f, 1f))
    val fill = span(.62f, .74f, FastOutSlowInEasing)
    val textAlpha = span(.74f, .90f, LinearEasing)
    Column(modifier.fillMaxSize().background(FolioBrand.Paper).semantics { contentDescription = message },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(width = 150.dp, height = 168.dp).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            val scale = size.width / WIDTH
            withTransform({ scale(scale, scale, Offset.Zero); translate(-ORIGIN_X, -ORIGIN_Y) }) {
                // The pen: three strokes one after the other, each with the nib at its head.
                val progress = floatArrayOf(span(.05f, .30f), span(.30f, .41f), span(.41f, .60f))
                var nib: Offset? = null
                pens.forEachIndexed { index, pen ->
                    val p = progress[index]
                    if (p > 0f) {
                        val head = pen.trace(this, p, FolioBrand.Sage.copy(alpha = (1f - fill) * (1f - fill)))
                        if (p < 1f) nib = head
                    }
                }
                // The real shapes arrive under the trail.
                if (fill > 0f) {
                    drawPath(stem, FolioBrand.Sage.copy(alpha = fill))
                    drawPath(fold, FolioBrand.Sage.copy(alpha = fill))
                }
                nib?.let { head ->
                    drawCircle(FolioBrand.Sage.copy(alpha = .22f), 34f, head)
                    drawCircle(FolioBrand.Ink, 13f, head)
                    drawCircle(Color.White.copy(alpha = .7f), 4f, head + Offset(-3f, -3f))
                }
                // The dot lands: ripple, drops and a small overshoot.
                val land = span(.60f, .74f, LinearEasing)
                if (land > 0f) {
                    val grow = FastOutSlowInEasing.transform(land)
                    val overshoot = if (land < .6f) grow / .6f * 1.25f else 1.25f - (land - .6f) / .4f * .25f
                    withTransform({ scale(overshoot, overshoot, Offset(DOT_X, DOT_Y)) }) { drawPath(dot, FolioBrand.Sage) }
                    ripple(land)
                }
                if (t >= 1f) withTransform({ scale(breathe, breathe, Offset(DOT_X, DOT_Y)) }) { drawPath(dot, FolioBrand.Sage) }
                // A glint across the finished mark.
                val glint = span(.78f, .96f)
                if (glint in .001f..0.999f) {
                    val x = -90f + 560f * glint
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .55f), Color.Transparent),
                        Offset(x - 70f, 60f), Offset(x + 70f, 140f)), topLeft = Offset(100f, 60f), size = androidx.compose.ui.geometry.Size(360f, 400f), blendMode = BlendMode.SrcAtop)
                }
            }
        }
        Text(message, Modifier.padding(top = 26.dp).alpha(textAlpha), fontSize = 14.sp, color = FolioBrand.Muted)
    }
}

/** The ring and the ink drops thrown when the dot lands; [p] runs 0..1. */
private fun DrawScope.ripple(p: Float) {
    val center = Offset(DOT_X, DOT_Y)
    drawCircle(FolioBrand.Sage.copy(alpha = (1f - p) * .45f), 19f + 72f * p, center, style = Stroke(3.2f))
    repeat(8) { i ->
        val angle = i * PI.toFloat() / 4f + .3f
        val distance = 34f + 62f * FastOutSlowInEasing.transform(p) * (if (i % 2 == 0) 1f else .7f)
        drawCircle(FolioBrand.Sage.copy(alpha = (1f - p)), 5.5f * (1f - p) + .8f, center + Offset(cos(angle) * distance, sin(angle) * distance))
    }
}

/** A hand-made centre line of the mark that the pen follows, and how thick the ink is. */
private class Pen(private val data: String, private val width: Float) {
    private val path = Path()
    private val measure = PathMeasure()
    private var length = 0f
    private val piece = Path()
    fun prepare() { path.addPath(PathParser().parsePathString(data).toPath()); measure.setPath(path, false); length = measure.length }
    /** Draws the first part ([p] of the line) as a round ink stroke and returns where the nib is. */
    fun trace(scope: DrawScope, p: Float, color: Color): Offset {
        piece.reset()
        measure.getSegment(0f, length * p, piece, true)
        scope.drawPath(piece, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        return measure.getPosition(length * p)
    }
}

private const val DURATION_MS = 2300
private const val WIDTH = 325f
private const val ORIGIN_X = 112f
private const val ORIGIN_Y = 80f
private const val DOT_X = 347f
private const val DOT_Y = 266f
private const val STEM = "M167,185 C173,174 195,173 212,178 C208,202 203,226 200,257 C230,246 257,240 288,247 C306,251 315,260 310,264 C290,277 239,287 195,305 C187,360 179,399 163,425 C158,434 152,429 151,418 C148,335 156,234 167,185 Z"
private const val FOLD = "M122,182 C145,125 211,116 272,120 C327,124 373,126 408,90 C427,130 400,162 364,170 C315,182 263,160 210,156 C167,151 141,161 122,182 Z"
private const val DOT = "M347,247 A19,19 0,1 1,347 285 A19,19 0,1 1,347 247 Z"
private const val PEN_STEM = "M190,184 C197,214 198,238 197,262 C194,322 181,384 160,426"
private const val PEN_BAR = "M200,268 C234,254 270,250 303,259"
private const val PEN_FOLD = "M126,176 C166,134 218,130 272,134 C330,140 380,130 410,94"
