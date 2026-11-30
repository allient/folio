package com.allient.folio

import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource

/**
 * Asks before a Word or PowerPoint import downloads Noto fonts the phone lacks. [onAnswer]: true downloads, false
 * imports without the fonts, null (dismissed) cancels the import.
 */
@Composable
internal fun FontDownloadDialog(prompt: FontDownloadPrompt, onAnswer: (Boolean?) -> Unit) {
    val resources = LocalResources.current
    val names = prompt.systems.map { resources.getString(it.displayName) }
    val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        android.icu.text.ListFormatter.getInstance(resources.configuration.locales[0]).format(names)
    } else names.joinToString(", ")
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        modifier = Modifier.testTag("font-download-dialog"),
        title = { Text(stringResource(R.string.font_download_title)) },
        text = { Text(stringResource(R.string.font_download_message, list)) },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, modifier = Modifier.testTag("font-download-accept")) {
                Text(stringResource(R.string.font_download_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }, modifier = Modifier.testTag("font-download-decline")) {
                Text(stringResource(R.string.font_download_decline))
            }
        },
    )
}

/** The writing system's name in the app language. */
private val WritingSystem.displayName: Int get() = when (this) {
    WritingSystem.Hebrew -> R.string.script_hebrew
    WritingSystem.Devanagari -> R.string.script_devanagari
    WritingSystem.Bengali -> R.string.script_bengali
    WritingSystem.Gurmukhi -> R.string.script_gurmukhi
    WritingSystem.Gujarati -> R.string.script_gujarati
    WritingSystem.Oriya -> R.string.script_oriya
    WritingSystem.Tamil -> R.string.script_tamil
    WritingSystem.Telugu -> R.string.script_telugu
    WritingSystem.Kannada -> R.string.script_kannada
    WritingSystem.Malayalam -> R.string.script_malayalam
    WritingSystem.Sinhala -> R.string.script_sinhala
    WritingSystem.Thai -> R.string.script_thai
    WritingSystem.Lao -> R.string.script_lao
    WritingSystem.Tibetan -> R.string.script_tibetan
    WritingSystem.Myanmar -> R.string.script_myanmar
    WritingSystem.Georgian -> R.string.script_georgian
    WritingSystem.Ethiopic -> R.string.script_ethiopic
    WritingSystem.Khmer -> R.string.script_khmer
    WritingSystem.Armenian -> R.string.script_armenian
}
