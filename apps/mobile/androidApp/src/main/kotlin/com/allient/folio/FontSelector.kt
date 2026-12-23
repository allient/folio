package com.allient.folio

import com.composables.icons.lucide.Search
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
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
import com.composables.icons.lucide.Lucide
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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

/** The name shown for [choice]. */
@Composable
internal fun fontName(choice: FontChoice): String {
    val context = LocalContext.current
    return choice.hand?.label ?: when {
        choice.isUserFont -> UserFonts(context).label(File(choice.files.first()))
        choice.isDocumentFont -> stringResource(R.string.editor_font_original)
        else -> builtInName(choice.builtIn)
    }
}

/** The one "Font" row, shared by Convert to text and the text box editor: it opens [FontPicker]. */
@Composable
internal fun FontSelector(value: FontChoice, onPick: (FontChoice) -> Unit, documentFiles: List<String> = emptyList(), sample: String = "") {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    SelectorRow(stringResource(R.string.editor_font), fontName(value), "font-selector",
        valueFont = remember(value) { value.family(context) }) { open = true }
    if (open) FontPicker(value, onPick, { open = false }, documentFiles, sample)
}

/** Every font as a card in its own face, with search and Add font. */
@Composable
internal fun FontPicker(value: FontChoice, onPick: (FontChoice) -> Unit, onDismiss: () -> Unit, documentFiles: List<String> = emptyList(), sample: String = "") {
    val context = LocalContext.current
    val resources = LocalResources.current
    val original = stringResource(R.string.editor_font_original)
    val userFonts = remember { UserFonts(context.applicationContext) }
    var own by remember { mutableStateOf(userFonts.list()) }
    var adding by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var gallery by remember { mutableStateOf(false) }
    fun use(file: File) { onPick(FontChoice(files = listOf(file.path))); onDismiss() }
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
                is UserFonts.Result.Added -> use(result.file)
                UserFonts.Result.NoFontInZip -> problem = resources.getString(R.string.editor_font_zip_empty)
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
    // A specimen sheet: each card shows the words being styled (or the font's name) in that face.
    run {
        var query by remember { mutableStateOf("") }
        val names = choices.associateWith { name(it) }
        val matches = choices.filter { matchesSearch(query, names.getValue(it)) }
        val words = sample.trim().lineSequence().firstOrNull().orEmpty().take(40)
        val groups = listOf(
            R.string.editor_font_yours to matches.filter { it.isUserFont || it.isDocumentFont },
            R.string.editor_font_handwritten to matches.filter { it.hand != null },
            R.string.editor_font_typed to matches.filter { it.hand == null && it.files.isEmpty() },
        ).filter { it.second.isNotEmpty() }
        Dialog(onDismissRequest = onDismiss) {
            FolioDialogSurface(Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.editor_font), style = MaterialTheme.typography.headlineSmall, color = ChromeInk)
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("font-search"), singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        placeholder = { Text(stringResource(R.string.editor_font_search)) },
                        leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) })
                    LazyVerticalGrid(GridCells.Adaptive(180.dp), Modifier.weight(1f, fill = false).heightIn(max = 440.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        groups.forEach { (title, fonts) ->
                            item(key = title, span = { GridItemSpan(maxLineSpan) }) {
                                Text(stringResource(title), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = ChromeMuted)
                            }
                            items(fonts) { choice ->
                                val label = names.getValue(choice)
                                val selected = same(choice, value)
                                // Some handwritten faces draw small, so they get a bigger size to look as large as the others.
                                val size = when (choice.hand) { null -> 20.sp; HandFont.Caveat, HandFont.ShadowsIntoLight, HandFont.DancingScript, HandFont.GreatVibes, HandFont.Sacramento, HandFont.CoveredByYourGrace -> 28.sp; else -> 23.sp }
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .12f) else FolioColors.Surface,
                                    border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth().height(80.dp).selectable(selected, role = Role.RadioButton) { onPick(choice); onDismiss() }
                                        .testTag("font-${choice.hand?.name ?: if (choice.isUserFont) "user-$label" else if (choice.isDocumentFont) "original" else choice.builtIn}"),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                            Text(words.ifEmpty { label }, fontFamily = faces[choice], fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChromeInk)
                                            if (words.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ChromeMuted)
                                        }
                                        if (choice.isUserFont) {
                                            val remove = stringResource(R.string.editor_font_remove, label)
                                            IconButton(onClick = { userFonts.remove(File(choice.files.first())); own = userFonts.list() },
                                                modifier = Modifier.semantics { contentDescription = remove }) { LucideGlyph(Lucide.X, Modifier.size(18.dp), ChromeMuted) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // Pinned under the cards, so it is found without scrolling or while searching.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        FilledTonalButton(onClick = { problem = null; gallery = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("font-add")) {
                            LucideGlyph(Lucide.Plus, Modifier.size(18.dp), MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.editor_font_add))
                        }
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
                    }
                }
            }
        }
    }
    if (gallery) AddFontDialog(userFonts, readingFile = adding, fileProblem = problem, onChooseFile = { problem = null; picker.launch(FONT_TYPES) },
        onAdded = ::use, onDismiss = { gallery = false; own = userFonts.list() })
}

/** Many file apps report fonts as plain binary, so that is offered too; [UserFonts] checks the content. */
private val FONT_TYPES = arrayOf("font/*", "application/x-font-ttf", "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream",
    "application/zip", "application/x-zip-compressed")
