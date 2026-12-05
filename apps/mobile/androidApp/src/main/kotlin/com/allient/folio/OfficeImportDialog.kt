package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Type

/**
 * Asks how a Word or PowerPoint file becomes a notebook: a picture (selected by default) or editable text, then
 * Import. [onAnswer]: true keeps the design as a picture with the text as editable blocks, false imports each page
 * as a picture, null (dismissed or Cancel) imports nothing. A narrow, centred sheet: two option cards and one button.
 * For a PowerPoint file [fileIsLandscape] is its own orientation: Portrait / Landscape radio buttons below the cards
 * start there, and [onAnswer]'s second value is the choice (null when none was offered).
 */
@Composable
internal fun OfficeImportDialog(fileIsLandscape: Boolean?, onAnswer: (Boolean?, Boolean?) -> Unit) {
    var editable by rememberSaveable { mutableStateOf(false) }
    var landscape by rememberSaveable(fileIsLandscape) { mutableStateOf(fileIsLandscape) }
    Dialog(onDismissRequest = { onAnswer(null, null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(24.dp).widthIn(max = 320.dp).fillMaxWidth().testTag("office-import-dialog")) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.office_import_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Column(Modifier.padding(top = 20.dp).fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OfficeImportOption(Lucide.Image, stringResource(R.string.office_import_static), stringResource(R.string.office_import_static_detail), !editable, "office-import-static") { editable = false }
                    OfficeImportOption(Lucide.Type, stringResource(R.string.office_import_editable), stringResource(R.string.office_import_editable_detail), editable, "office-import-editable") { editable = true }
                }
                if (landscape != null) Row(Modifier.padding(top = 12.dp).fillMaxWidth().selectableGroup()) {
                    OfficeOrientation(stringResource(R.string.office_import_portrait), landscape == false, "office-import-portrait", Modifier.weight(1f)) { landscape = false }
                    OfficeOrientation(stringResource(R.string.office_import_landscape), landscape == true, "office-import-landscape", Modifier.weight(1f)) { landscape = true }
                }
                Button(onClick = { onAnswer(editable, landscape) }, modifier = Modifier.padding(top = 20.dp).fillMaxWidth().heightIn(min = 48.dp).testTag("office-import-confirm")) {
                    Text(stringResource(R.string.office_import_confirm))
                }
                TextButton(onClick = { onAnswer(null, null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("office-import-cancel")) {
                    Text(stringResource(R.string.office_import_cancel))
                }
            }
        }
    }
}

@Composable
private fun OfficeOrientation(label: String, selected: Boolean, tag: String, modifier: Modifier, onSelect: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).testTag(tag),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun OfficeImportOption(icon: ImageVector, label: String, hint: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Surface(
        shape = shape,
        color = if (selected) colors.primary.copy(alpha = .08f) else colors.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().clip(shape).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).testTag(tag),
    ) {
        Box {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).background(if (selected) colors.primary.copy(alpha = .14f) else colors.onSurface.copy(alpha = .06f), CircleShape), contentAlignment = Alignment.Center) {
                    LucideGlyph(icon, Modifier.size(22.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
                }
                Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            if (selected) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(20.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                    LucideGlyph(Lucide.Check, Modifier.size(13.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}
