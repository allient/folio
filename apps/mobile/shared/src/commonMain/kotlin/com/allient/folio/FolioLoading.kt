package com.allient.folio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * Folio's mark drawing itself while the library opens: the stem and bar are written top to bottom, the page fold
 * sweeps across, the dot drops in, and then it breathes until [message]'s work is done. It is the brand symbol
 * (`folio_symbol.xml`, three shapes) so nothing else needs to be loaded to show it.
 */
@Composable
fun FolioLoading(message: String, modifier: Modifier = Modifier) {
    val stem = remember { PathParser().parsePathString(STEM).toPath() }
    val fold = remember { PathParser().parsePathString(FOLD).toPath() }
    val dot = remember { PathParser().parsePathString(DOT).toPath() }
    val write = remember { Animatable(0f) }
    val sweep = remember { Animatable(0f) }
    val drop = remember { Animatable(0f) }
    val words = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        write.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        sweep.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
        drop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        words.animateTo(1f, tween(300, easing = LinearEasing))
    }
    val breathe by rememberInfiniteTransition().animateFloat(
        1f, 1.18f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
    )
    Column(modifier.fillMaxSize().background(FolioBrand.Paper).semantics { contentDescription = message },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(width = 92.dp, height = 103.dp)) {
            val scale = size.width / WIDTH
            withTransform({ scale(scale, scale, Offset.Zero); translate(-ORIGIN_X, -ORIGIN_Y) }) {
                clipRect(left = 140f, top = 170f, right = 320f, bottom = 170f + (436f - 170f) * write.value) { drawPath(stem, FolioBrand.Sage) }
                clipRect(left = 118f, top = 85f, right = 118f + (432f - 118f) * sweep.value, bottom = 186f) { drawPath(fold, FolioBrand.Sage) }
                withTransform({ val dotScale = drop.value * (if (words.value >= 1f) breathe else 1f); scale(dotScale, dotScale, Offset(DOT_X, DOT_Y)) }) { drawPath(dot, FolioBrand.Sage) }
            }
        }
        Text(message, Modifier.padding(top = 22.dp).alpha(words.value), fontSize = 14.sp, color = FolioBrand.Muted)
    }
}



private const val WIDTH = 325f
private const val ORIGIN_X = 112f
private const val ORIGIN_Y = 80f
private const val DOT_X = 347f
private const val DOT_Y = 266f
private const val STEM = "M167,185 C173,174 195,173 212,178 C208,202 203,226 200,257 C230,246 257,240 288,247 C306,251 315,260 310,264 C290,277 239,287 195,305 C187,360 179,399 163,425 C158,434 152,429 151,418 C148,335 156,234 167,185 Z"
private const val FOLD = "M122,182 C145,125 211,116 272,120 C327,124 373,126 408,90 C427,130 400,162 364,170 C315,182 263,160 210,156 C167,151 141,161 122,182 Z"
private const val DOT = "M347,247 A19,19 0,1 1,347 285 A19,19 0,1 1,347 247 Z"
