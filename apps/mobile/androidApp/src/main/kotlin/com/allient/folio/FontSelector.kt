package com.allient.folio

import com.composables.icons.lucide.Search
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import android.content.Context
import android.graphics.Typeface
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import java.io.File

/** What a text block is written in: a built-in family, a handwritten face, or the [files] of an imported document. */
internal data class FontChoice(val builtIn: String = "Sans", val hand: HandFont? = null, val files: List<String> = emptyList()) {
    val isDocumentFont get() = hand == null && files.isNotEmpty()

    /** The [InkText.fontFiles] to store; a handwritten face is copied into the media folder on first use. */
    fun storedFiles(context: Context): List<String> = hand?.let { listOfNotNull(it.file(context)?.path) } ?: files

    /** The same face for Compose, so fields and previews look like the page. */
    fun family(context: Context): FontFamily = when {
        hand != null -> FontFamily(hand.preview(context))
        files.isNotEmpty() -> runCatching { FontFamily(Typeface.createFromFile(File(files.first()))) }.getOrDefault(builtInFamily(builtIn))
        else -> builtInFamily(builtIn)
    }

    companion object {
        private fun builtInFamily(name: String) = when (name) { "Serif" -> FontFamily.Serif; "Mono" -> FontFamily.Monospace; else -> FontFamily.SansSerif }

        fun of(font: String, files: List<String>): FontChoice {
            val hand = files.firstOrNull()?.let { path -> HandFont.entries.firstOrNull { path.endsWith("/hand-fonts/${it.name}.ttf") } }
            return FontChoice(font, hand, if (hand == null) files else emptyList())
        }
    }
}

@Composable
private fun builtInName(name: String) = stringResource(when (name) { "Serif" -> R.string.editor_font_serif; "Mono" -> R.string.editor_font_mono; else -> R.string.editor_font_sans })

/** The one "Font" row, shared by Convert to text and the text box editor: every choice is shown in its own face. */
@Composable
internal fun FontSelector(value: FontChoice, onPick: (FontChoice) -> Unit, documentFiles: List<String> = emptyList()) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val original = stringResource(R.string.editor_font_original)
    val choices = remember(documentFiles) {
        listOfNotNull(FontChoice(files = documentFiles).takeIf { documentFiles.isNotEmpty() }) +
            listOf("Sans", "Serif", "Mono").map { FontChoice(it) } + HandFont.entries.map { FontChoice(hand = it) }
    }
    val faces = remember(choices) { choices.associateWith { it.family(context) } }
    fun same(a: FontChoice, b: FontChoice) = a.hand == b.hand && a.isDocumentFont == b.isDocumentFont && (a.hand != null || a.isDocumentFont || a.builtIn == b.builtIn)
    @Composable fun name(choice: FontChoice) = choice.hand?.label ?: if (choice.isDocumentFont) original else builtInName(choice.builtIn)
    SelectorRow(stringResource(R.string.editor_font), name(value), "font-selector",
        valueFont = choices.firstOrNull { same(it, value) }?.let { faces[it] }) { open = true }
    // The same shape as the language picker: type a name, or scroll and see each face.
    if (open) {
        var query by remember { mutableStateOf("") }
        val names = choices.associateWith { name(it) }
        val matches = choices.filter { matchesSearch(query, names.getValue(it)) }
        AlertDialog(onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.editor_font)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("font-search"), singleLine = true,
                        placeholder = { Text(stringResource(R.string.editor_font_search)) },
                        leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) })
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(matches) { choice ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(role = Role.RadioButton) { onPick(choice); open = false }
                                .testTag("font-${choice.hand?.name ?: if (choice.isDocumentFont) "original" else choice.builtIn}"),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(names.getValue(choice), Modifier.weight(1f), fontFamily = faces[choice], fontSize = if (choice.hand != null) 20.sp else 15.sp, color = ChromeInk)
                                if (same(choice, value)) LucideGlyph(Lucide.Check, Modifier.size(18.dp), androidx.compose.ui.graphics.Color(0xFF2F7A68))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.editor_cancel)) } })
    }
}
