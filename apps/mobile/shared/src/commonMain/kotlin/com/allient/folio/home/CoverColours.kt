package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.allient.folio.awaitMove
import com.allient.folio.awaitStillPress
import com.allient.folio.FolioColors
import com.allient.folio.InkColours
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The colours a person made for folders and covers (0xRRGGBB, oldest first), how to keep a changed list, and the host's picker for a new one. */
class CoverColourBook(val own: List<Int> = emptyList(), val picker: ColourPicker? = null, val change: (List<Int>) -> Unit = {})

/**
 * The colours of a folder or a notebook's cover: Folio's own ([BookCloth.palette]), then **My colors**. Every swatch is painted
 * in the very colour the folder or spine gets. [chosen] and what [onChosen] gets are stored values: a folder colour id or
 * "#RRGGBB"; with [automatic] the first choice is "", shown in that colour. Tags are "[tag]-<value>".
 */
@Composable
internal fun CoverColours(tag: String, chosen: String, book: CoverColourBook, modifier: Modifier = Modifier, automatic: Color? = null, onChosen: (String) -> Unit) = Column(modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val own = book.own.map(BookCloth::hex).filter { it !in BookCloth.palette }
    // A colour made on another device, or taken off the list, is still the one in use. A drawn cover or a picture is no colour.
    val stray = chosen.takeIf { BookCloth.stored(it).isNotEmpty() && it !in BookCloth.palette && it !in own }
    Column(Modifier.selectableGroup()) {
        if (automatic != null) {
            val label = stringResource(Res.string.home_cover_automatic)
            Row(Modifier.testTag("$tag-automatic").clip(CircleShape).selectable(chosen.isEmpty(), role = Role.RadioButton) { onChosen("") }
                .height(48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Swatch(automatic, chosen.isEmpty())
                Text(label, Modifier.padding(start = 8.dp, end = 6.dp), fontSize = 13.sp)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = colourColumns(maxWidth)
            Column(Modifier.widthIn(max = 48.dp * columns)) {
                (BookCloth.palette + listOfNotNull(stray)).chunked(columns).forEach { row ->
                    Row {
                        row.forEach { value -> Choice(tag, value, chosen == value, Modifier.weight(1f)) { onChosen(value) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    if (own.isEmpty() && book.picker == null) return@Column
    // A title only once there is something under it.
    if (own.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(stringResource(Res.string.home_my_colors), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (editing) Text(stringResource(Res.string.home_my_colors_hint), fontSize = 12.sp, lineHeight = 16.sp, color = FolioColors.Muted)
        }
        Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) { editing = !editing }.testTag("$tag-edit").padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (editing) Res.string.home_my_colors_done else Res.string.home_my_colors_edit), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FolioColors.SageStrong)
        }
    }
    val add: (@Composable (Modifier) -> Unit)? = if (book.picker == null) null else { place ->
        val label = stringResource(Res.string.home_new_color)
        Row(place.height(48.dp).clip(CircleShape).clickable(role = Role.Button) { picking = true }.testTag("$tag-new").semantics { contentDescription = label }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Box(Modifier.size(36.dp).padding(4.dp).border(1.5.dp, FolioColors.Muted, CircleShape), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(16.dp)) }
            if (own.isEmpty()) Text(label, Modifier.padding(start = 6.dp, end = 10.dp), fontSize = 13.sp)
        }
    }
    if (own.isEmpty()) add?.invoke(Modifier.padding(start = 6.dp))
    else OwnColours(tag, own, chosen, editing, { editing = it }, book, onChosen, add)
    if (picking) book.picker?.invoke((if (chosen.isEmpty()) automatic ?: BookCloth.Green else BookCloth.of(chosen)).toArgb(), { picking = false }) { argb, _ ->
        picking = false
        val value = BookCloth.fromArgb(argb)
        if (value !in BookCloth.palette) book.change(InkColours.add(book.own, argb))
        onChosen(value)
    }
}

/**
 * The person's own colours in the palette's columns, then [add]. While [editing] a tap takes one off the list and a drag moves it, the others
 * making room; a long press starts both. The drag is tracked on the grid, not on the swatch, which moves as it changes place.
 */
@Composable
private fun OwnColours(tag: String, own: List<String>, chosen: String, editing: Boolean, onEditing: (Boolean) -> Unit, book: CoverColourBook, onChosen: (String) -> Unit, add: (@Composable (Modifier) -> Unit)?) {
    var dragged by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    /** The order while a colour is dragged; it is saved once, when the finger lifts. */
    var order by remember { mutableStateOf<List<String>?>(null) }
    val saved by rememberUpdatedState(own)
    val isEditing by rememberUpdatedState(editing)
    val setEditing by rememberUpdatedState(onEditing)
    fun rgb(value: String) = BookCloth.of(value).toArgb() and 0xFFFFFF
    val save by rememberUpdatedState { values: List<String> -> book.change(InkColours.reorder(book.own, values.map(::rgb))) }
    val haptic = LocalHapticFeedback.current
    val earlier = stringResource(Res.string.home_move_earlier); val later = stringResource(Res.string.home_move_later)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = colourColumns(maxWidth)
        val cell = minOf(maxWidth / columns, 48.dp)
        val tall = 48.dp
        val wide = with(LocalDensity.current) { cell.toPx() }; val high = with(LocalDensity.current) { tall.toPx() }
        fun centre(index: Int) = Offset((index % columns + .5f) * wide, (index / columns + .5f) * high)
        fun slot(at: Offset, count: Int) = ((at.y / high).toInt().coerceIn(0, (count - 1) / columns) * columns + (at.x / wide).toInt().coerceIn(0, columns - 1)).coerceAtMost(count - 1)
        val shown = order ?: own
        val count = own.size + if (add != null && !editing) 1 else 0
        Box(Modifier.width(cell * columns).height(tall * ((count + columns - 1) / columns)).pointerInput(columns, wide) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (saved.isEmpty()) return@awaitEachGesture
                val from = slot(down.position, saved.size)
                if ((down.position - centre(from)).getDistance() > high / 2) return@awaitEachGesture
                // While editing a colour moves with the finger at once; otherwise a long press starts it.
                val start = (if (isEditing) awaitMove(down) else awaitStillPress(down)) ?: return@awaitEachGesture
                val colour = saved.getOrNull(from) ?: return@awaitEachGesture
                setEditing(true)
                try {
                    order = saved; finger = start.position; dragged = colour
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    while (true) {
                        // Read before the swatch, which marks the lift after its own long press as used.
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        // A cancelled gesture ends as a lift that is already consumed: it saves nothing.
                        if (!change.pressed) { if (!change.isConsumed) order?.takeIf { it != saved }?.let(save); change.consume(); break }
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
            // Composed in the saved order and only placed in the new one: a swatch that left would end the drag.
            own.forEach { value -> key(value) {
                val index = shown.indexOf(value)
                val held = dragged == value
                val place = Modifier.offset(cell * (index % columns), tall * (index / columns)).zIndex(if (held) 1f else 0f).graphicsLayer {
                    if (held) { val away = finger - centre(index); translationX = away.x; translationY = away.y; scaleX = 1.2f; scaleY = 1.2f }
                }.width(cell)
                if (!editing) Choice(tag, value, chosen == value, place) { onChosen(value) }
                else {
                    val remove = stringResource(Res.string.home_my_colors_remove, value)
                    fun moveTo(to: Int): Boolean { if (to !in own.indices) return false; save((own - value).toMutableList().apply { add(to, value) }); return true }
                    Box(place.height(tall).clip(CircleShape).clickable(role = Role.Button) { book.change(InkColours.remove(book.own, rgb(value))); if (own.size == 1) onEditing(false) }
                        .testTag("$tag-remove-${value.drop(1)}").semantics {
                            contentDescription = remove
                            customActions = listOf(CustomAccessibilityAction(earlier) { moveTo(index - 1) }, CustomAccessibilityAction(later) { moveTo(index + 1) })
                        }, contentAlignment = Alignment.Center) {
                        Swatch(BookCloth.of(value), false)
                        if (!held) Box(Modifier.align(Alignment.Center).offset(11.dp, (-11).dp).size(18.dp).background(FolioColors.Ink, CircleShape), contentAlignment = Alignment.Center) {
                            HomeSymbol(Symbol.Close, Modifier.size(11.dp), tint = FolioColors.Surface)
                        }
                    }
                }
            } }
            if (!editing) add?.invoke(Modifier.offset(cell * (own.size % columns), tall * (own.size / columns)).width(cell))
        }
    }
}

/** Whole rows of the palette's six, or nine where there is room, so no colour is left alone on a line. */
private fun colourColumns(width: Dp) = if (width >= 420.dp) 9 else 6

/** What a stored folder or cover colour is called: its name, or the "#RRGGBB" itself. */
@Composable
internal fun coverColourName(value: String): String = if (value in FolderColorIds) folderColorName(value) else value

@Composable
private fun Choice(tag: String, value: String, on: Boolean, modifier: Modifier = Modifier.width(48.dp), onClick: () -> Unit) {
    val label = coverColourName(value)
    Box(modifier.height(48.dp).testTag("$tag-${value.removePrefix("#")}").clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Swatch(BookCloth.of(value), on) }
}

@Composable
private fun Swatch(cloth: Color, on: Boolean) = Box(Modifier.size(36.dp).then(if (on) Modifier.border(2.dp, FolioColors.Ink, CircleShape) else Modifier)
    .padding(4.dp).background(cloth, CircleShape), contentAlignment = Alignment.Center) {
    if (on) HomeSymbol(Symbol.Check, Modifier.size(16.dp), tint = BookCloth.markOn(cloth))
}
