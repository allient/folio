package com.allient.folio.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What **Sync folder** shows. Texts are in the app language already. */
data class FolderSyncUi(
    val enabled: Boolean = false,
    /** The folder's name; null when none was chosen. */
    val folder: String? = null,
    val lastSync: String? = null,
    val running: Boolean = false,
    val choosing: Boolean = false,
    /** Notes with a newer version in the folder that is taken later, mostly because they are open. */
    val waiting: Int = 0,
    val error: String? = null,
    /** File or note names with what is wrong with each. */
    val problems: List<Pair<String, String>> = emptyList(),
)

/** Preferences → **Sync folder**: notes kept in step between devices through a folder another program copies. */
@Composable
fun FolderSyncScreen(state: FolderSyncUi, onBack: () -> Unit, onEnabled: (Boolean) -> Unit, onChooseFolder: () -> Unit, onSyncNow: () -> Unit) {
    val style = LocalHomeStyle.current
    Column(Modifier.fillMaxSize().testTag("folder-sync-screen").background(HomeBackground)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.testTag("folder-sync-back")) { HomeIconButton(Symbol.Back, stringResource(Res.string.home_back), false, onBack, tag = "back") }
            Text(stringResource(Res.string.sync_title), Modifier.padding(start = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
        }
        HorizontalDivider(color = HomeHairline)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                SyncStatus(state, onSyncNow)
                PreferenceGroup(stringResource(Res.string.sync_title)) {
                    val label = stringResource(Res.string.sync_switch)
                    PreferenceRow(label, stringResource(Res.string.sync_switch_detail),
                        Modifier.toggleable(state.enabled, enabled = !state.choosing, role = Role.Switch) { onEnabled(it) }.testTag("folder-sync-enabled").semantics { contentDescription = label }) {
                        PreferenceSwitch(state.enabled) { onEnabled(it) }
                    }
                    if (state.enabled || state.folder != null) {
                        PreferenceDivider()
                        PreferenceRow(stringResource(Res.string.sync_folder)) {
                            OutlinedButton(onClick = onChooseFolder, enabled = !state.choosing, shape = RoundedCornerShape(style.item), border = BorderStroke(1.dp, HomeLine),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("folder-sync-choose")) { Text(stringResource(Res.string.sync_change_folder), color = HomeInk, fontSize = 14.sp) }
                        }
                        // Under its title, full width, so a long path wraps instead of squeezing the button.
                        Text(state.folder ?: stringResource(Res.string.backup_no_folder_selected), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).testTag("folder-sync-path"),
                            fontSize = 13.sp, lineHeight = 18.sp, color = if (state.folder != null) HomeInk else HomeMuted)
                    }
                }
                if (state.problems.isNotEmpty()) PreferenceGroup(stringResource(Res.string.sync_problems)) {
                    state.problems.take(MAX_PROBLEMS).forEachIndexed { index, (name, problem) ->
                        if (index > 0) PreferenceDivider()
                        PreferenceRow(name, problem, Modifier.testTag("folder-sync-problem"))
                    }
                    if (state.problems.size > MAX_PROBLEMS) { PreferenceDivider(); PreferenceRow("+${state.problems.size - MAX_PROBLEMS}") }
                }
                PreferenceGroup(stringResource(Res.string.sync_how_title)) {
                    Lines(listOf(Res.string.sync_how_1, Res.string.sync_how_2, Res.string.sync_how_3).mapIndexed { index, text -> "${index + 1}." to stringResource(text) })
                }
                PreferenceGroup(stringResource(Res.string.sync_rules_title)) {
                    Lines(listOf(Res.string.sync_rule_both, Res.string.sync_rule_delete, Res.string.sync_rule_books, Res.string.sync_rule_private).map { "•" to stringResource(it) })
                }
            }
        }
    }
}

private const val MAX_PROBLEMS = 50

@Composable
private fun Lines(lines: List<Pair<String, String>>) = Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    lines.forEach { (mark, text) -> Row {
        Text(mark, Modifier.width(22.dp), fontSize = 14.sp, lineHeight = 20.sp, color = HomeMuted)
        Text(text, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp, color = HomeInk)
    } }
}

/** "Are my notes in step?": the state, when it last ran, what waits, and Sync now. */
@Composable
private fun SyncStatus(state: FolderSyncUi, onSyncNow: () -> Unit) {
    val style = LocalHomeStyle.current
    val attention = state.error != null || state.problems.isNotEmpty()
    val label = when { state.running || state.choosing -> Res.string.sync_state_running; !state.enabled && state.error == null -> Res.string.sync_state_off
        attention -> Res.string.sync_state_attention; else -> Res.string.sync_state_on }
    Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(style.card)).background(FolioColors.Surface)
        .border(1.dp, HomeHairline, RoundedCornerShape(style.card)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val text = @Composable { Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(if (attention) BackupWarn else if (state.enabled) BackupOk else BackupOff))
                    Text(stringResource(label), Modifier.testTag("folder-sync-state"), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
                }
                if (state.enabled) Text(state.lastSync?.let { stringResource(Res.string.sync_last, it) } ?: stringResource(Res.string.sync_never),
                    Modifier.padding(top = 6.dp).testTag("folder-sync-last"), fontSize = 14.sp, color = HomeInk)
                if (state.enabled && state.waiting > 0) Text(pluralStringResource(Res.plurals.sync_waiting, state.waiting, state.waiting),
                    Modifier.padding(top = 2.dp).testTag("folder-sync-waiting"), fontSize = 13.sp, color = HomeMuted)
            } }
            val button = @Composable { modifier: Modifier ->
                Button(onClick = onSyncNow, enabled = state.enabled && !state.running && !state.choosing, shape = RoundedCornerShape(style.item),
                    colors = ButtonDefaults.buttonColors(containerColor = style.accent), modifier = modifier.heightIn(min = 48.dp).testTag("folder-sync-now")) {
                    if (state.running) { CircularProgressIndicator(Modifier.size(16.dp), color = com.allient.folio.FolioColors.OnAccent, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                    Text(stringResource(if (state.running) Res.string.sync_state_running else Res.string.sync_now))
                }
            }
            if (maxWidth >= 520.dp) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Box(Modifier.weight(1f)) { text() }; button(Modifier) }
            else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { text(); button(Modifier.fillMaxWidth()) }
        }
        state.error?.let {
            Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(style.item)).background(FolioColors.DangerContainer).padding(14.dp).testTag("folder-sync-error"),
                color = FolioColors.OnDangerContainer, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}
