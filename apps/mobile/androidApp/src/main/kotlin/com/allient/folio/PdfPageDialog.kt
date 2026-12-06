package com.allient.folio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Asks which page (1 to [pages]) of a PDF to use as a template; [onUse] gets the 1-based number. [key] tells one PDF from the next. */
@Composable
internal fun PdfPageDialog(pages: Int, key: Any, onUse: (Int) -> Unit, onDismiss: () -> Unit) {
    var number by rememberSaveable(key) { mutableIntStateOf(1) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.editor_template_pdf_page)) },
        text = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                val previous = stringResource(R.string.editor_template_previous); val next = stringResource(R.string.editor_template_next)
                TextButton(enabled = number > 1, onClick = { number-- }, modifier = Modifier.size(48.dp).semantics { contentDescription = previous }) { Text("\u2212", fontSize = 22.sp) }
                OutlinedTextField(value = if (number == 0) "" else number.toString(),
                    onValueChange = { typed -> number = typed.filter(Char::isDigit).take(4).toIntOrNull()?.coerceIn(0, pages) ?: 0 },
                    singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.width(88.dp).testTag("template-pdf-page"))
                Text(stringResource(R.string.editor_template_pdf_of, pages), Modifier.padding(horizontal = 6.dp))
                TextButton(enabled = number < pages, onClick = { number++ }, modifier = Modifier.size(48.dp).semantics { contentDescription = next }) { Text("+", fontSize = 22.sp) }
            }
        },
        confirmButton = { TextButton(enabled = number >= 1, onClick = { onUse(number) }) { Text(stringResource(R.string.editor_template_use_page)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } })
}
