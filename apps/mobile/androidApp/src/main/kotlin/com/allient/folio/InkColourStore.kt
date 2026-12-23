package com.allient.folio

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

/** Keeps the person's own ink colours ([InkColours]) in the `editor` preferences; every pen, shape and text palette shows the same list. */
internal class InkColourStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("editor", Context.MODE_PRIVATE)

    /** The colours now; reading them in a composable makes it follow later changes. */
    fun read(): List<Int> = shared.value ?: InkColours.decode(preferences.getString(KEY, "").orEmpty()).also { shared.value = it }

    fun add(colour: Int, palette: List<Int> = emptyList()) = write(InkColours.add(read(), colour, palette))
    fun remove(colour: Int) = write(InkColours.remove(read(), colour))
    fun reorder(shown: List<Int>) = write(InkColours.reorder(read(), shown))

    private fun write(colours: List<Int>) {
        if (colours == shared.value) return
        shared.value = colours; preferences.edit().putString(KEY, InkColours.encode(colours)).apply()
    }

    private companion object {
        const val KEY = "ink-colours"
        val shared = mutableStateOf<List<Int>?>(null)
    }
}

private val SwatchSize = 30.dp
private val SwatchRowGap = 8.dp

/**
 * The person's own colours under a palette of [columns] swatches, newest last; nothing while there are none and no [extras] (the buttons that add one, after the last colour). Edit (or a long
 * press on a colour) puts a cross on each: a tap then takes that colour off the list and a drag moves it, the others making room.
 * The drag is tracked on the grid, not on the swatch, whose own coordinates jump as it changes place. [current] is null when no colour is in use.
 */
@Composable
internal fun MyInkColours(store: InkColourStore, palette: List<Int>, current: Int?, columns: Int, extras: List<@Composable () -> Unit> = emptyList(), onPick: (Int) -> Unit) {
    val colours = store.read().filter { mine -> palette.none { it and 0xFFFFFF == mine } }
    if (colours.isEmpty() && extras.isEmpty()) return
    var edit by remember { mutableStateOf(false) }
    val editing = edit && colours.isNotEmpty()
    var dragged by remember { mutableStateOf<Int?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    /** The order while a colour is being dragged; it is saved once, when the finger lifts. */
    var order by remember { mutableStateOf<List<Int>?>(null) }
    var width by remember { mutableIntStateOf(0) }
    val saved by rememberUpdatedState(colours)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val swatch = with(density) { SwatchSize.toPx() }
    val rowPitch = swatch + with(density) { SwatchRowGap.toPx() }
    fun pitch() = ((width - swatch) / (columns - 1)).coerceAtLeast(1f)
    fun centre(index: Int) = Offset(swatch / 2 + index % columns * pitch(), swatch / 2 + index / columns * rowPitch)
    fun slot(at: Offset, count: Int): Int {
        val column = ((at.x - swatch / 2) / pitch()).roundToInt().coerceIn(0, columns - 1)
        val row = ((at.y - swatch / 2) / rowPitch).roundToInt().coerceIn(0, (count - 1) / columns)
        return (row * columns + column).coerceAtMost(count - 1)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.tools_my_colors), fontSize = 12.sp)
            if (editing) Text(stringResource(R.string.tools_my_colors_hint), fontSize = 10.sp, lineHeight = 12.sp, color = ChromeMuted)
        }
        if (colours.isNotEmpty()) Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { edit = !editing }.testTag("my-colors-edit").padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (editing) R.string.tools_done else R.string.tools_my_colors_edit), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = FolioColors.SageStrong)
        }
    }
    val shown = order ?: colours
    // On a phone the panel reaches the screen's edge, where Android would take the drag as its Back gesture.
    SwatchGrid(columns, places = colours.map { shown.indexOf(it) }, front = dragged?.let(colours::indexOf), Modifier.fillMaxWidth().then(if (editing) Modifier.systemGestureExclusion() else Modifier).onSizeChanged { width = it.width }.pointerInput(columns) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (saved.isEmpty()) return@awaitEachGesture
            val from = slot(down.position, saved.size)
            if ((down.position - centre(from)).getDistance() > swatch) return@awaitEachGesture
            // While editing a colour moves with the finger at once; otherwise a long press starts it (and turns Edit on).
            val start = if (edit) awaitMove(down) else awaitStillPress(down)
            if (start == null) return@awaitEachGesture
            val colour = saved.getOrNull(from) ?: return@awaitEachGesture
            edit = true
            try {
                order = saved; finger = start.position; dragged = colour
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                while (true) {
                    // Read before the swatch, which marks the lift after its own long press as used.
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    // A cancelled gesture ends as a lift that is already consumed: it saves nothing.
                    if (!change.pressed) { if (!change.isConsumed) order?.let(store::reorder); change.consume(); break }
                    finger = change.position; change.consume()
                    val now = order ?: break
                    val to = slot(finger, now.size)
                    if (now.indexOf(colour) != to) {
                        order = (now - colour).toMutableList().apply { add(to, colour) }
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            } finally { dragged = null; order = null }
        }
    }) {
        // Composed in the saved order and only placed in the new one: a swatch that moved to another parent would end the drag.
        colours.forEach { rgb -> key(rgb) {
                val index = shown.indexOf(rgb)
                val hex = String.format(Locale.US, "%06X", rgb)
                val description = stringResource(if (editing) R.string.tools_my_colors_remove else R.string.tools_color_value, "#$hex")
                val earlier = stringResource(R.string.panel_move_earlier); val later = stringResource(R.string.panel_move_later)
                val inUse = current != null && current and 0xFFFFFF == rgb
                val held = dragged == rgb
                fun moveTo(to: Int): Boolean { if (to !in colours.indices) return false; store.reorder((colours - rgb).toMutableList().apply { add(to, rgb) }); return true }
                Box(Modifier.graphicsLayer {
                    if (held) { val away = finger - centre(index); translationX = away.x; translationY = away.y; scaleX = 1.25f; scaleY = 1.25f }
                }.size(SwatchSize).testTag("my-color-$hex").semantics {
                    contentDescription = description; selected = inUse
                    if (editing) customActions = listOf(CustomAccessibilityAction(earlier) { moveTo(index - 1) }, CustomAccessibilityAction(later) { moveTo(index + 1) })
                }.combinedClickable(role = Role.Button, onLongClick = { edit = true }) { if (editing) store.remove(rgb) else onPick(rgb) }) {
                    Box(Modifier.size(SwatchSize).clip(CircleShape).background(Color(0xFF000000.toInt() or rgb))
                        .border(if (inUse) 3.dp else 1.dp, if (inUse) FolioColors.SageStrong else ChromeLine, CircleShape))
                    if (editing && !held) Box(Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp).size(16.dp).clip(CircleShape).background(ChromeInk), contentAlignment = Alignment.Center) {
                        InkSymbol(InkIcon.Close, Modifier.size(10.dp), FolioColors.Surface)
                    }
                }
        } }
        extras.forEach { it() }
    }
}

/** Swatches in rows of [columns]; child n goes to place [places]`[n]`, the rest follow in order. [front] is drawn over the others. */
@Composable
private fun SwatchGrid(columns: Int, places: List<Int>, front: Int?, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val size = SwatchSize.roundToPx(); val row = size + SwatchRowGap.roundToPx()
        val swatches = measurables.map { it.measure(Constraints.fixed(size, size)) }
        val rows = (swatches.size + columns - 1) / columns
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else size * columns
        layout(width, (rows * row - SwatchRowGap.roundToPx()).coerceAtLeast(0)) {
            swatches.forEachIndexed { index, swatch ->
                val place = places.getOrElse(index) { index }
                swatch.place((place % columns * (width - size) / (columns - 1f)).roundToInt(), place / columns * row, if (index == front) 1f else 0f)
            }
        }
    }
}

/** A press held in place for the long-press time; null when the finger lifts or moves away first. */
private suspend fun AwaitPointerEventScope.awaitStillPress(down: PointerInputChange): PointerInputChange? {
    var last = down
    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            last = change
        }
        true
    }
    return if (ended == null) last else null
}

/** The first move past the touch slop; null when the finger lifts before. The swatch under it also listens for taps, so its interest does not end the wait. */
private suspend fun AwaitPointerEventScope.awaitMove(down: PointerInputChange): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
        if (!change.pressed) return null
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) { change.consume(); return change }
    }
}
