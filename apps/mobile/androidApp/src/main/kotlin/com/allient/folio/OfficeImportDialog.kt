package com.allient.folio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * Asks how a Word or PowerPoint file becomes a notebook. [onAnswer]: true keeps the design as a picture with the text
 * as editable blocks, false imports each page as an exact picture, null (dismissed or Cancel) imports nothing.
 */
@Composable
internal fun OfficeImportDialog(onAnswer: (Boolean?) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        modifier = Modifier.testTag("office-import-dialog"),
        title = { Text(stringResource(R.string.office_import_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OfficeImportChoice(stringResource(R.string.office_import_editable), stringResource(R.string.office_import_editable_detail), "office-import-editable") { onAnswer(true) }
                OfficeImportChoice(stringResource(R.string.office_import_static), stringResource(R.string.office_import_static_detail), "office-import-static") { onAnswer(false) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { onAnswer(null) }, modifier = Modifier.testTag("office-import-cancel")) { Text(stringResource(R.string.office_import_cancel)) }
        },
    )
}

@Composable
private fun OfficeImportChoice(title: String, detail: String, tag: String, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 48.dp).testTag(tag).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
