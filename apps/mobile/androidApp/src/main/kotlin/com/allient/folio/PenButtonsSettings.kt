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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun penButtonActionLabel(action: PenButtonAction): String = stringResource(when (action) {
    PenButtonAction.None -> R.string.pen_action_none
    PenButtonAction.HoldToErase -> R.string.pen_action_hold_erase
    PenButtonAction.SwitchEraser -> R.string.pen_action_switch_eraser
    PenButtonAction.PreviousPen -> R.string.pen_action_previous_pen
    PenButtonAction.Undo -> R.string.pen_action_undo
})

@Composable
internal fun penAwayActionLabel(action: PenAwayAction): String = stringResource(when (action) {
    PenAwayAction.None -> R.string.pen_action_none
    PenAwayAction.NextPage -> R.string.pen_action_next_page
    PenAwayAction.PreviousPage -> R.string.pen_action_previous_page
    PenAwayAction.Undo -> R.string.pen_action_undo
})

/** "Pen buttons" block of the notebook and reader Gestures panels: one action per button, near the screen and away from it. */
@Composable
internal fun PenButtonsSettings(settings: PenButtonSettings, onChange: (PenButtonSettings) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("pen-buttons-settings")) {
        Text(stringResource(R.string.pen_buttons_title), fontSize = 14.sp, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.pen_buttons_help), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PenChoice(stringResource(R.string.pen_button_side), "pen-button-primary", settings.primary, PenButtonAction.entries, { penButtonActionLabel(it) }) { onChange(settings.copy(primary = it)) }
        PenChoice(stringResource(R.string.pen_button_second), "pen-button-secondary", settings.secondary, PenButtonAction.entries, { penButtonActionLabel(it) }) { onChange(settings.copy(secondary = it)) }
        PenChoice(stringResource(R.string.pen_button_side_away), "pen-away-primary", settings.awayPrimary, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awayPrimary = it)) }
        PenChoice(stringResource(R.string.pen_button_second_away), "pen-away-secondary", settings.awaySecondary, PenAwayAction.entries, { penAwayActionLabel(it) }) { onChange(settings.copy(awaySecondary = it)) }
    }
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
