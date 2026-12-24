package com.allient.folio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.close
import com.allient.folio.desktop.resources.update_auto
import com.allient.folio.desktop.resources.update_auto_what
import com.allient.folio.desktop.resources.update_available
import com.allient.folio.desktop.resources.update_check_failed
import com.allient.folio.desktop.resources.update_checking
import com.allient.folio.desktop.resources.update_download
import com.allient.folio.desktop.resources.update_download_failed
import com.allient.folio.desktop.resources.update_downloading
import com.allient.folio.desktop.resources.update_hand_mac
import com.allient.folio.desktop.resources.update_hand_windows
import com.allient.folio.desktop.resources.update_kept
import com.allient.folio.desktop.resources.update_new
import com.allient.folio.desktop.resources.update_newest
import com.allient.folio.desktop.resources.update_open
import com.allient.folio.desktop.resources.update_open_failed
import com.allient.folio.desktop.resources.update_preparing
import com.allient.folio.desktop.resources.update_ready
import com.allient.folio.desktop.resources.update_restart
import com.allient.folio.desktop.resources.update_close
import com.allient.folio.desktop.resources.update_refused
import com.allient.folio.desktop.resources.update_title
import com.allient.folio.desktop.resources.update_try
import com.allient.folio.desktop.resources.update_unversioned
import com.allient.folio.desktop.resources.update_version
import org.jetbrains.compose.resources.stringResource

/** What Folio knows about newer versions, and the one step that comes next. [browse] opens a page in the browser; [leave] closes Folio. */
@Composable
internal fun UpdateDialog(updates: Updates, browse: (String) -> Unit, leave: () -> Unit) = Dialog(updates::hide, DialogProperties(usePlatformDefaultWidth = false)) {
    val step = updates.step; val update = updates.update
    FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth().testTag("update-dialog")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
            Text(stringResource(Res.string.update_title), Modifier.semantics { heading() }, style = type(20, FontWeight.SemiBold, -.3f))
            Text(updates.current?.let { stringResource(Res.string.update_version, it) } ?: stringResource(Res.string.update_unversioned), Modifier.padding(top = 4.dp).testTag("update-version"), style = type(14), color = FolioColors.Muted)
            val news = when (step) {
                UpdateStep.Idle, UpdateStep.Checking -> stringResource(Res.string.update_checking)
                UpdateStep.Newest -> stringResource(Res.string.update_newest)
                UpdateStep.CheckFailed -> stringResource(Res.string.update_check_failed)
                UpdateStep.Available -> stringResource(Res.string.update_available, update?.version.orEmpty())
                UpdateStep.Downloading -> stringResource(Res.string.update_downloading, update?.version.orEmpty(), (updates.progress * 100).toInt())
                UpdateStep.Preparing -> stringResource(Res.string.update_preparing)
                UpdateStep.Ready -> stringResource(Res.string.update_ready, update?.version.orEmpty())
                UpdateStep.ByHand -> stringResource(if (update?.forWindows == true) Res.string.update_hand_windows else Res.string.update_hand_mac)
                UpdateStep.Refused -> stringResource(Res.string.update_refused)
                UpdateStep.OpenFailed -> stringResource(Res.string.update_open_failed)
                UpdateStep.DownloadFailed -> stringResource(Res.string.update_download_failed)
            }
            Text(news, Modifier.padding(top = 20.dp).testTag("update-news").semantics { liveRegion = LiveRegionMode.Polite }, style = type(16, FontWeight.Medium))
            when (step) {
                UpdateStep.Downloading -> LinearProgressIndicator({ updates.progress }, Modifier.padding(top = 12.dp).fillMaxWidth())
                UpdateStep.Idle, UpdateStep.Checking, UpdateStep.Preparing -> LinearProgressIndicator(Modifier.padding(top = 12.dp).fillMaxWidth())
                UpdateStep.Available -> Text(stringResource(Res.string.update_kept), Modifier.padding(top = 6.dp), style = type(14), color = FolioColors.Muted)
                else -> Unit
            }
            if (update != null) TextButton({ browse(update.notes) }, Modifier.padding(top = 4.dp).offset(x = (-12).dp).testTag("update-notes")) { Text(stringResource(Res.string.update_new)) }
            HorizontalDivider(Modifier.padding(top = 16.dp), color = FolioColors.Hairline)
            Row(Modifier.fillMaxWidth().toggleable(updates.automatic, role = Role.Switch) { updates.automatic = it }.testTag("update-auto").padding(vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.update_auto), style = type(15, FontWeight.SemiBold))
                    Text(stringResource(Res.string.update_auto_what), Modifier.padding(top = 2.dp), style = type(14), color = FolioColors.Muted)
                }
                Switch(updates.automatic, null)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
                if (step == UpdateStep.Downloading) TextButton(updates::cancel, Modifier.testTag("update-cancel")) { Text(stringResource(Res.string.cancel)) }
                TextButton(updates::hide, Modifier.testTag("update-close")) { Text(stringResource(Res.string.close)) }
                when (step) {
                    UpdateStep.CheckFailed -> Button(updates::check, Modifier.testTag("update-try")) { Text(stringResource(Res.string.update_try)) }
                    // A copy that was not installed can't be replaced; “What’s new” leads to the files.
                    UpdateStep.Available -> if (updates.current != null) Button(updates::download, Modifier.testTag("update-download")) { Text(stringResource(Res.string.update_download)) }
                    UpdateStep.DownloadFailed, UpdateStep.OpenFailed, UpdateStep.Refused -> Button(updates::download, Modifier.testTag("update-download")) { Text(stringResource(Res.string.update_try)) }
                    UpdateStep.Ready -> Button({ updates.install(leave) }, Modifier.testTag("update-restart")) { Text(stringResource(if (update?.forWindows == true) Res.string.update_close else Res.string.update_restart)) }
                    UpdateStep.ByHand -> Button(updates::byHand, Modifier.testTag("update-open")) { Text(stringResource(Res.string.update_open)) }
                    else -> Unit
                }
            }
        }
    }
}
