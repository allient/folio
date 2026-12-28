package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private val ZoomAccent: Color get() = FolioColors.SageStrong

/** Quick zoom levels: the infinite canvas spans 1 % to 500 % (issues #11, #13); pages stop at 25 %. */
internal val CanvasZoomLevels = listOf(MIN_INFINITE_ZOOM, .12f, .5f, 1f, 2f, 5f)
internal val PageZoomLevels = listOf(.5f, .75f, 1f, 1.5f, 2f, 3f)

private fun percent(zoom: Float) = "${(zoom * 100).roundToInt()}%"
private fun sameLevel(a: Float, b: Float) = abs(a - b) <= b * .02f

/**
 * The top of the Zoom panel: the current zoom between − and +, a slider that moves evenly through every
 * order of magnitude (1 % → 10 % takes as much travel as 100 % → 1000 %), and one-tap levels.
 */
@Composable
internal fun ZoomControls(zoom: Float, min: Float, levels: List<Float>, onZoom: (Float) -> Unit) {
    val max = 5f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Below 50 % a step halves or doubles the zoom; above it moves 25 points.
            StepButton(InkIcon.ZoomOut, stringResource(R.string.editor_zoom_out), zoom > min * 1.01f) { onZoom(if (zoom > .5f) zoom - .25f else zoom / 2f) }
            Text(percent(zoom), Modifier.weight(1f), fontSize = 34.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk, textAlign = TextAlign.Center)
            StepButton(InkIcon.ZoomIn, stringResource(R.string.editor_zoom_in), zoom < max * .99f) { onZoom(if (zoom < .5f) zoom * 2f else zoom + .25f) }
        }
        val span = ln(max / min)
        val label = stringResource(R.string.editor_canvas_zoom)
        Slider(value = (ln(zoom.coerceIn(min, max) / min) / span), onValueChange = { onZoom(min * (max / min).pow(it)) },
            modifier = Modifier.semantics { contentDescription = label },
            colors = SliderDefaults.colors(thumbColor = ZoomAccent, activeTrackColor = ZoomAccent, inactiveTrackColor = FolioColors.AccentSoft))
        ZoomLevelRow(levels, zoom, onZoom)
    }
}

/** One-tap zoom levels as a row of pills; the one matching [current] is filled. */
@Composable
internal fun ZoomLevelRow(levels: List<Float>, current: Float, onPick: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        levels.forEach { level ->
            val chosen = sameLevel(current, level)
            Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp))
                .background(if (chosen) ZoomAccent else Color.Transparent)
                .border(1.dp, if (chosen) ZoomAccent else ChromeLine, RoundedCornerShape(18.dp))
                .clickable(role = Role.Button) { onPick(level) }.semantics { selected = chosen },
                contentAlignment = Alignment.Center) {
                Text(percent(level), fontSize = 12.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (chosen) FolioColors.OnAccent else ChromeInk, maxLines = 1)
            }
        }
    }
}

@Composable
private fun StepButton(icon: InkIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine),
        modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { InkSymbol(icon, color = if (enabled) ChromeInk else FolioColors.Disabled) }
    }
}
