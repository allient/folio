package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Type

/**
 * Asks how a Word or PowerPoint file becomes a notebook: a picture (selected by default) or editable text, then
 * Import. [onAnswer]: true keeps the design as a picture with the text as editable blocks, false imports each page
 * as a picture, null (dismissed or Cancel) imports nothing.
 */
@Composable
internal fun OfficeImportDialog(onAnswer: (Boolean?) -> Unit) {
    var editable by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        modifier = Modifier.testTag("office-import-dialog"),
        title = { Text(stringResource(R.string.office_import_title)) },
        text = {
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OfficeImportOption(Lucide.Image, stringResource(R.string.office_import_static), stringResource(R.string.office_import_static_detail), !editable, "office-import-static") { editable = false }
                OfficeImportOption(Lucide.Type, stringResource(R.string.office_import_editable), stringResource(R.string.office_import_editable_detail), editable, "office-import-editable") { editable = true }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(editable) }, modifier = Modifier.testTag("office-import-confirm")) { Text(stringResource(R.string.office_import_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(null) }, modifier = Modifier.testTag("office-import-cancel")) { Text(stringResource(R.string.office_import_cancel)) }
        },
    )
}

@Composable
private fun OfficeImportOption(icon: ImageVector, label: String, hint: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primary.copy(alpha = .08f) else colors.surface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LucideGlyph(icon, Modifier.size(24.dp), tint = if (selected) colors.primary else colors.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            RadioButton(selected = selected, onClick = null)
        }
    }
}
