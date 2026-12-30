package com.allient.folio

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LaserColors = listOf(0xFFFF2D2D, 0xFFFF7A00, 0xFF1EE61E, 0xFF1E5BFF, 0xFFB01EFF, 0xFFFF1E9E).map { it.toInt() }
private val LaserFadeSeconds = listOf(.5f, 1f, 2f, 4f)
private const val FADE_OUT_MS = 350f

internal class LaserMark(val color: Color, val dot: Boolean) {
    val points = mutableStateListOf<Offset>()
    var liftedAt by mutableStateOf<Long?>(null)
}

/** A pointer for presenting: its marks glow over the page, fade by themselves and are never saved. */
internal class LaserState(private val preferences: SharedPreferences) {
    var on by mutableStateOf(false)
    /** The options menu; kept here because the reader moves the button to another window when the laser turns on. */
    var menu by mutableStateOf(false)
    /** Which of its buttons the menu hangs from: the pen bar shows another one while the laser is on. */
    var menuAtSign by mutableStateOf(false)
    var color by mutableIntStateOf(preferences.getInt("laserColor", LaserColors.first()))
        private set
    var dot by mutableStateOf(preferences.getBoolean("laserDot", false))
        private set
    var fadeSeconds by mutableFloatStateOf(preferences.getFloat("laserFade", 1f))
        private set
    internal val marks = mutableStateListOf<LaserMark>()

    fun choose(color: Int = this.color, dot: Boolean = this.dot, fadeSeconds: Float = this.fadeSeconds) {
        this.color = color; this.dot = dot; this.fadeSeconds = fadeSeconds
        preferences.edit().putInt("laserColor", color).putBoolean("laserDot", dot).putFloat("laserFade", fadeSeconds).apply()
    }
}

/**
 * Tools that put something on the page or select what is there. Choosing one puts the laser away: it would otherwise
 * keep the pen and the fingers for itself and the new tool would seem not to work. Lower case, as panels are named.
 */
private val LaserEndingTools = setOf("lasso", "shapes", "fill", "text", "table", "stickers", "sticky", "insert")

/** Puts the laser away and closes its menu. */
internal fun LaserState.end() { on = false; menu = false }

/** Puts the laser away when [tool] (a rail tool or a panel name, in any case) is one that adds or selects something. */
internal fun LaserState.endFor(tool: String) { if (tool.lowercase(java.util.Locale.ROOT) in LaserEndingTools) end() }

/**
 * Draws the laser over [this] and, while it is on, takes the pen from the canvas below (the finger too when it writes),
 * before the canvas sees it. Fingers that don't write still scroll and zoom.
 */
@Composable
internal fun Modifier.laserPointer(state: LaserState, fingerDraws: Boolean): Modifier {
    var now by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    LaunchedEffect(state.marks.isNotEmpty()) {
        while (state.marks.isNotEmpty()) withFrameMillis {
            now = SystemClock.uptimeMillis()
            state.marks.removeAll { mark -> mark.liftedAt?.let { now - it > state.fadeSeconds * 1000 + FADE_OUT_MS } == true }
        }
    }
    val input = if (!state.on) Modifier else Modifier.pointerInput(fingerDraws) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Already taken, by the fast-scroll handle.
            if (down.isConsumed) return@awaitEachGesture
            if (down.type != PointerType.Stylus && !(fingerDraws && down.type == PointerType.Touch) && down.type != PointerType.Mouse) return@awaitEachGesture
            down.consume()
            val mark = LaserMark(Color(state.color), state.dot)
            mark.points += down.position
            state.marks += mark
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    if (!change.pressed) break
                    if (mark.dot) mark.points[0] = change.position else mark.points += change.position
                }
            } finally { mark.liftedAt = SystemClock.uptimeMillis() }
        }
    }
    return this.then(input).drawWithContent {
        drawContent()
        state.marks.forEach { mark ->
            // A dot goes as soon as the pen lifts; a line stays for the chosen time.
            val hold = if (mark.dot) 0f else state.fadeSeconds * 1000
            val alpha = mark.liftedAt?.let { 1f - ((now - it - hold) / FADE_OUT_MS).coerceIn(0f, 1f) } ?: 1f
            if (alpha > 0f) drawLaser(mark, alpha)
        }
    }
}

private fun DrawScope.drawLaser(mark: LaserMark, alpha: Float) {
    // Wide faint halo, then the colour, then a white-hot core.
    val layers = listOf(Triple(14.dp.toPx(), mark.color, .22f), Triple(7.dp.toPx(), mark.color, .9f), Triple(2.5.dp.toPx(), Color.White, .95f))
    if (mark.dot || mark.points.size == 1) {
        layers.forEach { (width, color, strength) -> drawCircle(color, width * .8f, mark.points.last(), strength * alpha) }
        return
    }
    val path = Path().apply {
        moveTo(mark.points.first().x, mark.points.first().y)
        mark.points.drop(1).forEach { lineTo(it.x, it.y) }
    }
    layers.forEach { (width, color, strength) -> drawPath(path, color, strength * alpha, Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

/** The laser button: one tap turns it on, another opens its colours, shape and fade time. A pen or the eraser turns it off. */
@Composable
internal fun LaserButton(state: LaserState, onTurnOn: () -> Unit,
    /** From the panel of tools, which closes: the menu opens at the sign in the pen bar. */ opensAtSign: Boolean = false,
    // The side rail's labelled button by default; the floating toolbar passes its own icon button.
    button: @Composable (onClick: () -> Unit) -> Unit = { InkRailButton(InkIcon.Laser, stringResource(R.string.tools_laser_short), it, selected = state.on) }) {
    val sign = LocalRailAsSign.current || LocalRailAsIcon.current
    Box {
        button { if (!state.on) { onTurnOn(); state.on = true }; state.menuAtSign = sign || opensAtSign; state.menu = true }
        // No penPressureFilter here: it swallows the pen lifting (pressure 0), so a pen tap in the menu never clicked.
        DropdownMenu(state.menu && state.on && state.menuAtSign == sign, { state.menu = false }) { LaserOptions(state) { state.menu = false; state.on = false } }
    }
}

@Composable
private fun LaserOptions(state: LaserState, onOff: () -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            LaserColors.forEachIndexed { index, color ->
                val label = stringResource(R.string.tools_laser_color, index + 1)
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.RadioButton) { state.choose(color = color) }
                    .semantics { contentDescription = label; selected = state.color == color }
                    .then(if (state.color == color) Modifier.border(2.dp, ChromeInk, CircleShape) else Modifier)
                    .padding(6.dp).background(Color(color), CircleShape))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LaserChip(stringResource(R.string.tools_laser_line), !state.dot) { state.choose(dot = false) }
            LaserChip(stringResource(R.string.tools_laser_dot), state.dot) { state.choose(dot = true) }
        }
        if (!state.dot) {
            Text(stringResource(R.string.tools_laser_fade), fontSize = 12.sp, color = ChromeMuted)
            val number = java.text.NumberFormat.getNumberInstance()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LaserFadeSeconds.forEach { seconds ->
                    LaserChip(stringResource(R.string.tools_laser_seconds, number.format(seconds)), state.fadeSeconds == seconds) { state.choose(fadeSeconds = seconds) }
                }
            }
        }
        LaserChip(stringResource(R.string.tools_laser_off), false, onOff)
    }
}

@Composable
private fun LaserChip(label: String, chosen: Boolean, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 40.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(20.dp))
        .background(if (chosen) FolioColors.SageStrong else FolioColors.SurfaceRaised)
        .clickable(role = Role.Button, onClick = onClick).semantics { selected = chosen }.padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 13.sp, color = if (chosen) FolioColors.OnAccent else ChromeInk)
    }
}
