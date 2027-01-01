package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

/** The Scribble to erase switch, and whether to explain it: people who forgot it was on thought their ink vanished (issue #43). */
internal class ScribbleErase(private val preferences: SharedPreferences) {
    var on by mutableStateOf(preferences.getBoolean(ON, false))
        private set
    /** Whether the bar says that it is on. Once hidden it stays so until the switch is turned on anew (issue #61). */
    var signed by mutableStateOf(!preferences.getBoolean(UNSIGNED, false))
        private set
    /** Something was just erased and the person has not been told about the switch yet. */
    var explaining by mutableStateOf(false)
        private set

    fun turn(value: Boolean) {
        on = value
        if (!value) explaining = false
        if (value) signed = true
        preferences.edit().putBoolean(ON, value).putBoolean(UNSIGNED, !signed).apply()
    }

    fun hideSign() { signed = false; preferences.edit().putBoolean(UNSIGNED, true).apply() }

    fun erased() { if (on && signed && !preferences.getBoolean(EXPLAINED, false)) explaining = true }

    /** Closes the explanation; with [understood] it does not come back. */
    fun close(understood: Boolean) {
        explaining = false
        if (understood) preferences.edit().putBoolean(EXPLAINED, true).apply()
    }

    companion object {
        const val ON = "scribbleErases"
        const val UNSIGNED = "scribbleSignHidden"
        const val EXPLAINED = "scribbleExplained"
    }
}

/**
 * Beside the eraser while Scribble to erase is on: says so, and turns it off. The first time it erases something, a note
 * under it explains what happened. The note takes no focus, so the pen goes on writing; [edits] changing (the next
 * stroke) closes it, since Undo would no longer bring back what was erased.
 */
@Composable
internal fun ScribbleSign(scribble: ScribbleErase, edits: Any?, onUndo: () -> Unit, tag: String) {
    if (!scribble.on || !scribble.signed) return
    var menu by remember { mutableStateOf(false) }
    Box {
        InkToolButton(InkIcon.Scribble, stringResource(R.string.editor_scribble_on), { scribble.close(understood = true); menu = true }, tag = tag,
            buttonSize = BarSlot, iconSize = BarIcon, tint = MaterialTheme.colorScheme.primary)
        DropdownMenu(menu, { menu = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            Column(Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.editor_scribble_on), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
                Text(stringResource(R.string.editor_scribble_erase_detail), fontSize = 13.sp, color = ChromeMuted)
            }
            DropdownMenuItem({ Text(stringResource(R.string.editor_scribble_off), color = MaterialTheme.colorScheme.primary) },
                { menu = false; scribble.turn(false) }, Modifier.testTag("scribble-off"))
            DropdownMenuItem({ Text(stringResource(R.string.editor_scribble_hide)) }, { menu = false; scribble.hideSign() }, Modifier.testTag("scribble-hide"))
        }
        if (scribble.explaining) ScribbleNote(scribble, edits, onUndo)
    }
}

@Composable
private fun ScribbleNote(scribble: ScribbleErase, edits: Any?, onUndo: () -> Unit) {
    val shownAt = remember { edits }
    LaunchedEffect(edits) { if (edits !== shownAt) scribble.close(understood = false) }
    LaunchedEffect(Unit) { delay(NOTE_MILLIS); scribble.close(understood = true) }
    Popup(Alignment.TopEnd, with(LocalDensity.current) { IntOffset(0, 52.dp.roundToPx()) }, properties = PopupProperties(focusable = false)) { PenReach {
        Surface(shape = MaterialTheme.shapes.medium, color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 6.dp,
            modifier = Modifier.padding(8.dp).widthIn(max = 320.dp).semantics { testTagsAsResourceId = true; liveRegion = LiveRegionMode.Polite }.testTag("scribble-note")) {
            Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 4.dp)) {
                Text(stringResource(R.string.editor_scribble_erased), Modifier.padding(end = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
                Text(stringResource(R.string.editor_scribble_erased_detail), Modifier.padding(top = 2.dp, end = 8.dp), fontSize = 13.sp, color = ChromeMuted)
                Row(Modifier.align(Alignment.End)) {
                    TextButton({ scribble.turn(false) }, Modifier.testTag("scribble-note-off")) { Text(stringResource(R.string.editor_scribble_off)) }
                    TextButton({ scribble.close(understood = true); onUndo() }, Modifier.testTag("scribble-note-undo")) { Text(stringResource(R.string.editor_undo)) }
                }
            }
        }
    } }
}

private const val NOTE_MILLIS = 12_000L
