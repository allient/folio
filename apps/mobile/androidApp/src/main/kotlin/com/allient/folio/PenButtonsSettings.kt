package com.allient.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun penClickActionLabel(action: PenClickAction): String = stringResource(when (action) {
    PenClickAction.None -> R.string.pen_action_none
    PenClickAction.SwitchEraser -> R.string.pen_action_switch_eraser
    PenClickAction.PreviousTool -> R.string.pen_action_previous_tool
    PenClickAction.Lasso -> R.string.pen_action_lasso
    PenClickAction.Undo -> R.string.pen_action_undo
    PenClickAction.Redo -> R.string.pen_action_redo
    PenClickAction.PenPicker -> R.string.pen_action_pen_picker
})

@Composable
internal fun penHoldActionLabel(action: PenHoldAction): String = stringResource(when (action) {
    PenHoldAction.None -> R.string.pen_action_none
    PenHoldAction.Erase -> R.string.pen_action_hold_erase
    PenHoldAction.Lasso -> R.string.pen_action_hold_lasso
    PenHoldAction.Pan -> R.string.pen_action_hold_pan
})

@Composable
internal fun penAwayActionLabel(action: PenAwayAction): String = stringResource(when (action) {
    PenAwayAction.None -> R.string.pen_action_none
    PenAwayAction.NextPage -> R.string.pen_action_next_page
    PenAwayAction.PreviousPage -> R.string.pen_action_previous_page
    PenAwayAction.Undo -> R.string.pen_action_undo
    PenAwayAction.Redo -> R.string.pen_action_redo
    PenAwayAction.SwitchEraser -> R.string.pen_action_switch_eraser
    PenAwayAction.PreviousTool -> R.string.pen_action_previous_tool
    PenAwayAction.Lasso -> R.string.pen_action_lasso
    PenAwayAction.PenPicker -> R.string.pen_action_pen_picker
})

/**
 * "Pen buttons" block of the notebook and reader settings (Gestures): what a click of each button does, what holding a
 * button does while writing, and what the buttons do with the pen away (Bluetooth pens).
 */
@Composable
internal fun PenButtonsSettings(settings: PenButtonSettings, onChange: (PenButtonSettings) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("pen-buttons-settings")) {
        Text(stringResource(R.string.pen_buttons_title), fontSize = 14.sp, style = MaterialTheme.typography.titleSmall)
        PenChoice(stringResource(R.string.pen_button_primary_click), "pen-button-primary", settings.primaryClick, PenClickAction.entries, { penClickActionLabel(it) }) { onChange(settings.copy(primaryClick = it)) }
        PenChoice(stringResource(R.string.pen_button_secondary_click), "pen-button-secondary", settings.secondaryClick, PenClickAction.entries, { penClickActionLabel(it) }) { onChange(settings.copy(secondaryClick = it)) }
        PenChoice(stringResource(R.string.pen_button_long_press), "pen-button-hold", settings.hold, PenHoldAction.entries, { penHoldActionLabel(it) }) { onChange(settings.copy(hold = it)) }
        PenChoice(stringResource(R.string.pen_button_secondary_hold), "pen-button-secondary-hold", settings.secondaryHold, PenHoldAction.entries, { penHoldActionLabel(it) }) { onChange(settings.copy(secondaryHold = it)) }
        val hover = stringResource(R.string.pen_button_hover)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(hover, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.pen_button_hover_detail), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(settings.holdWhileHovering, { onChange(settings.copy(holdWhileHovering = it)) }, modifier = Modifier.testTag("pen-button-hover").semantics { contentDescription = hover })
        }
        PenChoice(stringResource(R.string.pen_button_primary_away), "pen-away-primary", settings.awayPrimary, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awayPrimary = it)) }
        PenChoice(stringResource(R.string.pen_button_secondary_away), "pen-away-secondary", settings.awaySecondary, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awaySecondary = it)) }
        PenChoice(stringResource(R.string.pen_button_long_away), "pen-away-long", settings.awayLong, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awayLong = it)) }
        PenChoice(stringResource(R.string.pen_button_double_tap), "pen-away-double-tap", settings.awayDoubleTap, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awayDoubleTap = it)) }
    }
}

/** What a double tap with two and with three fingers does. [lasso] is false in the reader, which has none. */
@Composable
internal fun FingerTapSettings(settings: PenButtonSettings, onChange: (PenButtonSettings) -> Unit, lasso: Boolean = true) {
    val actions = PenClickAction.entries.filter { lasso || it != PenClickAction.Lasso }
    PenChoice(stringResource(R.string.finger_taps_two), "finger-taps-two", settings.twoFingerTaps, actions, { penClickActionLabel(it) }) { onChange(settings.copy(twoFingerTaps = it)) }
    PenChoice(stringResource(R.string.finger_taps_three), "finger-taps-three", settings.threeFingerTaps, actions, { penClickActionLabel(it) }) { onChange(settings.copy(threeFingerTaps = it)) }
}

@Composable
private fun <T> PenChoice(label: String, tag: String, value: T, options: List<T>, name: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Box {
            TextButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) { Text(name(value), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                options.forEach { option -> DropdownMenuItem(text = { Text(name(option)) }, onClick = { open = false; onPick(option) }) }
            }
        }
    }
}
