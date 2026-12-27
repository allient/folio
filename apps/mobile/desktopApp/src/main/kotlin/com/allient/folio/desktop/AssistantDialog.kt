package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.assistant_act
import com.allient.folio.desktop.resources.assistant_act_what
import com.allient.folio.desktop.resources.assistant_any
import com.allient.folio.desktop.resources.assistant_any_how
import com.allient.folio.desktop.resources.assistant_body
import com.allient.folio.desktop.resources.assistant_copied
import com.allient.folio.desktop.resources.assistant_copy
import com.allient.folio.desktop.resources.assistant_desktop_how
import com.allient.folio.desktop.resources.assistant_failed
import com.allient.folio.desktop.resources.assistant_last
import com.allient.folio.desktop.resources.assistant_move
import com.allient.folio.desktop.resources.assistant_other
import com.allient.folio.desktop.resources.assistant_other_how
import com.allient.folio.desktop.resources.assistant_read
import com.allient.folio.desktop.resources.assistant_read_what
import com.allient.folio.desktop.resources.assistant_set_up
import com.allient.folio.desktop.resources.assistant_suggest
import com.allient.folio.desktop.resources.assistant_suggest_what
import com.allient.folio.desktop.resources.assistant_terminal_how
import com.allient.folio.desktop.resources.assistant_title
import com.allient.folio.desktop.resources.close
import org.jetbrains.compose.resources.stringResource
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Copies [text]. The system can refuse while another app has the clipboard. */
internal fun copyText(text: String): Boolean = runCatching { StringSelection(text).let { Toolkit.getDefaultToolkit().systemClipboard.setContents(it, it) } }.isSuccess

/** What assistants may do, and how to add Folio to one. */
@Composable
internal fun AssistantDialog(assistants: Assistants, command: AssistantCommand, copy: (String) -> Boolean, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 640.dp).fillMaxWidth().testTag("assistant-dialog")) {
        Column {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
                Text(stringResource(Res.string.assistant_title), Modifier.semantics { heading() }, style = type(20, FontWeight.SemiBold, -.3f))
                Text(stringResource(Res.string.assistant_body), Modifier.padding(top = 4.dp, bottom = 12.dp), style = type(14), color = FolioColors.Muted)
                Allowed(stringResource(Res.string.assistant_read), stringResource(Res.string.assistant_read_what), assistants.reading, true, "assistant-read") { assistants.allow(it) }
                HorizontalDivider(color = FolioColors.Hairline)
                Allowed(stringResource(Res.string.assistant_act), stringResource(Res.string.assistant_act_what), assistants.acting, assistants.reading, "assistant-act") { assistants.allow(true, it, assistants.suggesting) }
                HorizontalDivider(color = FolioColors.Hairline)
                Allowed(stringResource(Res.string.assistant_suggest), stringResource(Res.string.assistant_suggest_what), assistants.suggesting, assistants.reading, "assistant-suggest") { assistants.allow(true, assistants.acting, it) }
                if (assistants.failed) Text(stringResource(Res.string.assistant_failed), Modifier.padding(vertical = 4.dp).testTag("assistant-failed"), style = type(14), color = FolioColors.Danger)
                assistants.last?.let { (what, at) -> Text(stringResource(Res.string.assistant_last, what, at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))), Modifier.padding(vertical = 4.dp).testTag("assistant-last"), style = type(13), color = FolioColors.Muted) }
                SetUp(command, copy)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.End) { TextButton(onClose, Modifier.testTag("assistant-close")) { Text(stringResource(Res.string.close)) } }
        }
    }
}

@Composable
private fun Allowed(title: String, what: String, on: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).alpha(if (enabled) 1f else .5f).testTag(tag).padding(vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = type(15, FontWeight.SemiBold))
            Text(what, Modifier.padding(top = 2.dp), style = type(14), color = FolioColors.Muted)
        }
        Switch(on, null, enabled = enabled)
    }

private enum class Way { Any, ClaudeCode, Codex, ClaudeDesktop, Other }

@Composable
private fun SetUp(command: AssistantCommand, copy: (String) -> Boolean) {
    var way by remember { mutableStateOf(Way.Any) }
    var copied by remember(way) { mutableStateOf(false) }
    val text = when (way) { Way.Any -> command.instructions; Way.ClaudeCode -> command.claudeCode; Way.Codex -> command.codex; Way.ClaudeDesktop, Way.Other -> command.file }
    val how = when (way) {
        Way.Any -> stringResource(Res.string.assistant_any_how)
        Way.ClaudeCode, Way.Codex -> stringResource(Res.string.assistant_terminal_how)
        Way.ClaudeDesktop -> stringResource(Res.string.assistant_desktop_how)
        Way.Other -> stringResource(Res.string.assistant_other_how)
    }
    Text(stringResource(Res.string.assistant_set_up), Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() }, style = type(16, FontWeight.SemiBold))
    if (command.passing) Text(stringResource(Res.string.assistant_move), Modifier.padding(bottom = 10.dp), style = type(14), color = FolioColors.Danger)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LookChip(stringResource(Res.string.assistant_any), way == Way.Any, "assistant-any") { way = Way.Any }
        LookChip("Claude Code", way == Way.ClaudeCode, "assistant-claude-code") { way = Way.ClaudeCode }
        LookChip("Codex", way == Way.Codex, "assistant-codex") { way = Way.Codex }
        LookChip("Claude Desktop", way == Way.ClaudeDesktop, "assistant-claude-desktop") { way = Way.ClaudeDesktop }
        LookChip(stringResource(Res.string.assistant_other), way == Way.Other, "assistant-other") { way = Way.Other }
    }
    Text(how, Modifier.padding(top = 12.dp), style = type(14))
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(max = 180.dp).clip(shape).background(FolioColors.Background).border(1.dp, FolioColors.Line, shape).verticalScroll(rememberScrollState()).padding(12.dp)) {
        SelectionContainer { Text(text, Modifier.testTag("assistant-text"), style = type(13).copy(fontFamily = FontFamily.Monospace)) }
    }
    Button({ copied = copy(text) }, Modifier.padding(top = 12.dp).testTag("assistant-copy")) {
        Text(stringResource(if (copied) Res.string.assistant_copied else Res.string.assistant_copy), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
