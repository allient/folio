package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Type

/**
 * Asks how a Word or PowerPoint file becomes a notebook: two tiles, editable text or an exact picture. [onAnswer]:
 * true keeps the design as a picture with the text as editable blocks, false imports each page as a picture, null
 * (dismissed or Cancel) imports nothing.
 */
@Composable
internal fun OfficeImportDialog(onAnswer: (Boolean?) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        modifier = Modifier.testTag("office-import-dialog"),
        title = { Text(stringResource(R.string.office_import_title)) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OfficeImportTile(Lucide.Type, stringResource(R.string.office_import_editable), stringResource(R.string.office_import_editable_detail), "office-import-editable", Modifier.weight(1f)) { onAnswer(true) }
                OfficeImportTile(Lucide.Image, stringResource(R.string.office_import_static), stringResource(R.string.office_import_static_detail), "office-import-static", Modifier.weight(1f)) { onAnswer(false) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { onAnswer(null) }, modifier = Modifier.testTag("office-import-cancel")) { Text(stringResource(R.string.office_import_cancel)) }
        },
    )
}

@Composable
private fun OfficeImportTile(icon: ImageVector, label: String, hint: String, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.heightIn(min = 112.dp).testTag(tag),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LucideGlyph(icon, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
