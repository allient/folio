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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What a text block is written in: a built-in family, a handwritten face, or the [files] of an imported document. */
internal data class FontChoice(val builtIn: String = "Sans", val hand: HandFont? = null, val files: List<String> = emptyList()) {
    /** A font the user added ([UserFonts]). */
    val isUserFont get() = hand == null && files.firstOrNull()?.let { File(it).parentFile?.name == "user-fonts" } == true
    val isDocumentFont get() = hand == null && files.isNotEmpty() && !isUserFont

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
    val resources = LocalResources.current
    var open by remember { mutableStateOf(false) }
    val original = stringResource(R.string.editor_font_original)
    val userFonts = remember { UserFonts(context.applicationContext) }
    var own by remember { mutableStateOf(userFonts.list()) }
    var adding by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // The system file picker: Folio only ever sees the file the user chose, so no storage permission.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        adding = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { userFonts.add(context.applicationContext, uri) }
            adding = false
            own = userFonts.list()
            when (result) {
                is UserFonts.Result.Added -> { onPick(FontChoice(files = listOf(result.file.path))); open = false }
                UserFonts.Result.NotAFont -> problem = resources.getString(R.string.editor_font_not_font)
                UserFonts.Result.TooLarge -> problem = resources.getString(R.string.editor_font_too_large, UserFonts.MAX_BYTES / (1024 * 1024))
                UserFonts.Result.Failed -> problem = resources.getString(R.string.editor_font_unreadable)
            }
        }
    }
    val choices = remember(documentFiles, own) {
        listOfNotNull(FontChoice(files = documentFiles).takeIf { it.isDocumentFont }) +
            own.map { FontChoice(files = listOf(it.path)) } +
            listOf("Sans", "Serif", "Mono").map { FontChoice(it) } + HandFont.entries.map { FontChoice(hand = it) }
    }
    val faces = remember(choices) { choices.associateWith { it.family(context) } }
    fun same(a: FontChoice, b: FontChoice) = a.hand == b.hand && a.isDocumentFont == b.isDocumentFont && a.isUserFont == b.isUserFont &&
        if (a.isUserFont) a.files.first() == b.files.first() else a.hand != null || a.isDocumentFont || a.builtIn == b.builtIn
    @Composable fun name(choice: FontChoice) = choice.hand?.label ?: when {
        choice.isUserFont -> userFonts.label(File(choice.files.first()))
        choice.isDocumentFont -> original
        else -> builtInName(choice.builtIn)
    }
    SelectorRow(stringResource(R.string.editor_font), name(value), "font-selector",
        valueFont = choices.firstOrNull { same(it, value) }?.let { faces[it] } ?: value.family(context)) { problem = null; open = true }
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
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp)) {
                        items(matches) { choice ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(role = Role.RadioButton) { onPick(choice); open = false }
                                .testTag("font-${choice.hand?.name ?: if (choice.isUserFont) "user-${names.getValue(choice)}" else if (choice.isDocumentFont) "original" else choice.builtIn}"),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(names.getValue(choice), Modifier.weight(1f), fontFamily = faces[choice], fontSize = if (choice.hand != null || choice.isUserFont) 20.sp else 15.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChromeInk)
                                if (same(choice, value)) LucideGlyph(Lucide.Check, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                                if (choice.isUserFont) {
                                    val remove = stringResource(R.string.editor_font_remove, names.getValue(choice))
                                    IconButton(onClick = { userFonts.remove(File(choice.files.first())); own = userFonts.list() },
                                        modifier = Modifier.semantics { contentDescription = remove }) { LucideGlyph(Lucide.X, Modifier.size(18.dp), ChromeMuted) }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    // Pinned under the list, so it is found without scrolling or while searching.
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = !adding, role = Role.Button) { problem = null; picker.launch(FONT_TYPES) }.testTag("font-add"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (adding) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else LucideGlyph(Lucide.Plus, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
                        Column {
                            Text(stringResource(R.string.editor_font_add), color = MaterialTheme.colorScheme.primary, fontSize = 15.sp)
                            Text(stringResource(R.string.editor_font_add_hint), color = ChromeMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.editor_cancel)) } })
    }
}

/** Many file apps report fonts as plain binary, so that is offered too; [UserFonts] checks the content. */
private val FONT_TYPES = arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream")
