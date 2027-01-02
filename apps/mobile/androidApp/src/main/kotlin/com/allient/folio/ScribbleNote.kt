package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
    /** Something was just erased and the person has not been told about the switch yet. */
    var explaining by mutableStateOf(false)
        private set

    fun turn(value: Boolean) {
        on = value
        if (!value) explaining = false
        preferences.edit().putBoolean(ON, value).apply()
    }

    fun erased() { if (on && !preferences.getBoolean(EXPLAINED, false)) explaining = true }

    /** Closes the explanation; with [understood] it does not come back. */
    fun close(understood: Boolean) {
        explaining = false
        if (understood) preferences.edit().putBoolean(EXPLAINED, true).apply()
    }

    companion object {
        const val ON = "scribbleErases"
        const val EXPLAINED = "scribbleExplained"
    }
}

/**
 * The first time Scribble to erase removes something, a note under the eraser explains what happened and where the switch
 * is. It takes no focus, so the pen goes on writing; [edits] changing (the next stroke) closes it, since Undo would no
 * longer bring back what was erased. Nothing else in the bar says that the switch is on (issue #61).
 */
@Composable
internal fun ScribbleNote(scribble: ScribbleErase, edits: Any?, onUndo: () -> Unit) {
    val shownAt = remember { edits }
    LaunchedEffect(edits) { if (edits !== shownAt) scribble.close(understood = false) }
    LaunchedEffect(Unit) { delay(NOTE_MILLIS); scribble.close(understood = true) }
    Popup(Alignment.TopCenter, with(LocalDensity.current) { IntOffset(0, 52.dp.roundToPx()) }, properties = PopupProperties(focusable = false)) { PenReach {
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
