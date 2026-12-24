package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

data class SyncUi(
    val on: Boolean = false, val folder: String? = null,
    /** For example "Last in step today at 12:41"; empty before the first time. */
    val status: String = "",
    val running: Boolean = false, val preparing: Boolean = false, val locked: Boolean = false, val error: String? = null,
    /** Asks about the folder that was just chosen: a password for a new one, or the one it has. */
    val setup: Setup? = null, val shortestPassword: Int = 8,
) {
    data class Setup(val locked: Boolean, val wrong: Boolean = false)
}

/** Off, it says how syncing works and has one button. On, it says whether all is in step. */
@Composable
fun SyncScreen(state: SyncUi, onBack: () -> Unit, onChooseFolder: () -> Unit, onSync: () -> Unit, onTurnOff: () -> Unit, onAnswer: (String?) -> Unit, onCancelSetup: () -> Unit) {
    val style = LocalHomeStyle.current
    var turningOff by remember { mutableStateOf(false) }
    state.setup?.let { SyncSetupDialog(it, state.shortestPassword, state.preparing, onAnswer, onCancelSetup) }
    if (turningOff) AlertDialog(onDismissRequest = { turningOff = false }, title = { Text(stringResource(Res.string.sync_off_title)) }, text = { Text(stringResource(Res.string.sync_off_text)) },
        confirmButton = { TextButton({ turningOff = false; onTurnOff() }, Modifier.testTag("sync-off-confirm")) { Text(stringResource(Res.string.sync_off)) } },
        dismissButton = { TextButton({ turningOff = false }) { Text(stringResource(Res.string.home_cancel)) } })
    Column(Modifier.fillMaxSize().testTag("sync-screen").background(HomeBackground)) {
        ScreenHeader(stringResource(Res.string.sync_title), onBack)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(style.card)).background(FolioColors.Surface).border(1.dp, HomeHairline, RoundedCornerShape(style.card)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (state.on) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(if (state.error != null) BackupWarn else FolioColors.Sage))
                        Text(stringResource(when { state.running -> Res.string.sync_state_running; state.error != null -> Res.string.backup_state_attention; state.status.isEmpty() -> Res.string.sync_state_waiting; else -> Res.string.sync_state_done }),
                            Modifier.testTag("sync-state"), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, letterSpacing = (-.3).sp)
                    } else Text(stringResource(Res.string.sync_headline), fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, letterSpacing = (-.3).sp)
                    if (state.on) { if (state.status.isNotEmpty()) Text(state.status, fontSize = 14.sp, color = HomeInk) }
                    else listOf(Res.string.sync_step_folder, Res.string.sync_step_app, Res.string.sync_step_other).forEachIndexed { index, step ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${index + 1}", Modifier.width(12.dp), fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = style.accent)
                            Text(stringResource(step), fontSize = 15.sp, lineHeight = 21.sp, color = HomeInk)
                        }
                    }
                    state.error?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(style.item)).background(FolioColors.DangerContainer).padding(14.dp).testTag("sync-error"),
                        color = FolioColors.OnDangerContainer, fontSize = 13.sp, lineHeight = 19.sp) }
                    val busy = state.running || state.preparing
                    Button(if (state.on) onSync else onChooseFolder, Modifier.heightIn(min = 48.dp).testTag(if (state.on) "sync-now" else "sync-choose-folder"), enabled = !busy, shape = RoundedCornerShape(style.item),
                        colors = ButtonDefaults.buttonColors(containerColor = style.accent)) {
                        if (busy) { CircularProgressIndicator(Modifier.size(16.dp), color = LocalContentColor.current, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
                        Text(stringResource(if (state.on) Res.string.sync_now else Res.string.sync_choose_folder))
                    }
                }
                if (state.on) PreferenceGroup(stringResource(Res.string.sync_folder)) {
                    PreferenceRow(state.folder ?: stringResource(Res.string.backup_no_folder_selected), stringResource(if (state.locked) Res.string.sync_folder_locked else Res.string.sync_folder_open), Modifier.testTag("sync-folder")) {
                        TextButton(onChooseFolder, enabled = !state.running && !state.preparing) { Text(stringResource(Res.string.backup_change_folder), color = style.accent) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.sync_stop), stringResource(Res.string.sync_off_detail)) {
                        TextButton({ turningOff = true }, Modifier.testTag("sync-off"), enabled = !state.preparing) { Text(stringResource(Res.string.sync_off), color = MaterialTheme.colorScheme.error) }
                    }
                }
                Text(stringResource(Res.string.sync_note), Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp), fontSize = 13.sp, lineHeight = 19.sp, color = HomeMuted)
            }
        }
    }
}

@Composable
private fun SyncSetupDialog(setup: SyncUi.Setup, shortest: Int, busy: Boolean, onAnswer: (String?) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val short = !setup.locked && password.isNotEmpty() && password.length < shortest
    AlertDialog(onDismissRequest = { if (!busy) onCancel() }, title = { Text(stringResource(if (setup.locked) Res.string.sync_password_enter else Res.string.sync_password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (setup.locked) Res.string.sync_password_enter_text else Res.string.sync_password_text), fontSize = 14.sp, lineHeight = 20.sp)
                PasswordField(password, { password = it }, stringResource(Res.string.sync_password_label), show, "sync-password",
                    if (setup.wrong) stringResource(Res.string.sync_password_wrong) else if (short) stringResource(Res.string.backup_password_short, shortest) else null)
                Row(Modifier.toggleable(show, role = Role.Checkbox) { show = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(show, null); Text(stringResource(Res.string.backup_password_show), Modifier.padding(start = 12.dp), fontSize = 14.sp)
                }
            }
        },
        confirmButton = { TextButton({ onAnswer(password) }, Modifier.testTag("sync-password-use"), enabled = !busy && if (setup.locked) password.isNotEmpty() else password.length >= shortest) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(stringResource(if (setup.locked) Res.string.sync_password_open else Res.string.sync_password_use)) } },
        dismissButton = { if (setup.locked) TextButton(onCancel, enabled = !busy) { Text(stringResource(Res.string.home_cancel)) }
            else TextButton({ onAnswer(null) }, Modifier.testTag("sync-password-none"), enabled = !busy) { Text(stringResource(Res.string.sync_password_none)) } })
}
