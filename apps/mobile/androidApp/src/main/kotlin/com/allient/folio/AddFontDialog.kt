package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.allient.folio.home.SheetTabs
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FileType
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Add font: a gallery of free handwritten fonts that are installed with one tap, and, behind **Use a font file**, the
 * steps to get one from a website. The samples are pictures in the app; Google Fonts is asked only for a font that is tapped.
 */
@Composable
internal fun AddFontDialog(fonts: UserFonts, readingFile: Boolean, fileProblem: String?, onChooseFile: () -> Unit, onAdded: (File) -> Unit, onDismiss: () -> Unit) {
    var guide by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (guide) guide = false else onDismiss() }) {
        FolioDialogSurface(Modifier.fillMaxWidth().widthIn(max = 560.dp)) {
            if (guide) FontFileGuide(readingFile, fileProblem, onChooseFile) { guide = false }
            else FontGallery(fonts, onAdded, { guide = true }, onDismiss)
        }
    }
}

@Composable
private fun FontGallery(fonts: UserFonts, onAdded: (File) -> Unit, onUseFile: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val owned = remember { fonts.list().associateBy { fonts.label(it) } }
    var style by rememberSaveable { mutableStateOf(GoogleFonts.Style.Cursive) }
    // One style at a time; a search looks through all of them.
    val searching = query.isNotBlank()
    val matches = GoogleFonts.gallery.filter { if (searching) matchesSearch(query, it.name) else it.style == style }
    val typed = GoogleFonts.cleanName(query)
    fun add(name: String) {
        owned[name]?.let { onAdded(it); return }
        if (fetching != null) return
        fetching = name; problem = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { fonts.addFromGoogle(context.applicationContext, name) }
            fetching = null
            when (result) {
                is UserFonts.Result.Added -> onAdded(result.file)
                // Without a connection Play services answers "no such font" too, so only a font of the gallery is surely a download that failed.
                else -> problem = if (GoogleFonts.gallery.any { it.name == name }) resources.getString(R.string.editor_font_offline)
                    else resources.getString(R.string.editor_font_unknown, name)
            }
        }
    }
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.editor_font_add), style = MaterialTheme.typography.headlineSmall, color = ChromeInk)
        Text(stringResource(R.string.editor_font_gallery_hint), style = MaterialTheme.typography.bodyMedium, color = ChromeMuted)
        OutlinedTextField(query, { query = it; problem = null }, Modifier.fillMaxWidth().testTag("font-gallery-search"), singleLine = true,
            shape = MaterialTheme.shapes.large, placeholder = { Text(stringResource(R.string.editor_font_search)) },
            leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), ChromeMuted) })
        if (!searching) SheetTabs(GoogleFonts.Style.entries.map { it.name to stringResource(it.title) }, style.name, { style = GoogleFonts.Style.valueOf(it) }, "font-style")
        // The height stays the same between styles, so the dialog does not jump.
        LazyVerticalGrid(GridCells.Adaptive(180.dp), Modifier.weight(1f, fill = false).height(440.dp).testTag("font-gallery"),
            state = key(if (searching) null else style) { rememberLazyGridState() },
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            matches.groupBy { it.style }.forEach { (style, entries) ->
                if (searching) item(key = style.name, span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(style.title), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = ChromeMuted)
                }
                items(entries, key = { it.name }) { entry ->
                    GalleryCard(entry, entry.name in owned, fetching == entry.name, fetching == null) { add(entry.name) }
                }
            }
            // Google Fonts has far more than the gallery: any of them can be added by its name.
            if (typed.length >= 2 && matches.none { it.name.equals(typed, ignoreCase = true) }) item(key = "by-name", span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(onClick = { add(typed) }, enabled = fetching == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("font-by-name")) {
                    if (fetching == typed) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else LucideGlyph(Lucide.Download, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.editor_font_by_name, typed))
                }
            }
        }
        problem?.let { Text(it, Modifier.testTag("font-problem"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onUseFile, modifier = Modifier.weight(1f, fill = false).heightIn(min = 48.dp).testTag("font-use-file")) {
                LucideGlyph(Lucide.FileType, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.editor_font_use_file))
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        }
    }
}

private val GoogleFonts.Style.title get() = when (this) {
    GoogleFonts.Style.Cursive -> R.string.editor_font_style_cursive
    GoogleFonts.Style.Print -> R.string.editor_font_style_print
    GoogleFonts.Style.Notes -> R.string.editor_font_style_notes
    GoogleFonts.Style.Marker -> R.string.editor_font_style_marker
    GoogleFonts.Style.Hindi -> R.string.editor_font_style_hindi
    GoogleFonts.Style.Chinese -> R.string.editor_font_style_chinese
}

/** The font's name written in it, over its plain name, with what a tap does on the right. */
@Composable
private fun GalleryCard(entry: GoogleFonts.Entry, owned: Boolean, fetching: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val sample by produceState<ImageBitmap?>(null, entry) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(entry.preview).use(android.graphics.BitmapFactory::decodeStream)?.asImageBitmap() }.getOrNull()
        }
    }
    val action = stringResource(if (owned) R.string.editor_font_use_named else R.string.editor_font_add_named, entry.name)
    Surface(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.medium, color = FolioColors.Surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().height(80.dp).semantics { contentDescription = action }.testTag("google-font-${entry.name}")) {
        Row(Modifier.padding(start = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(36.dp)) {
                    sample?.let { Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.CenterStart, contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(ChromeInk)) }
                }
                Text(entry.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, color = ChromeMuted)
            }
            Spacer(Modifier.width(8.dp))
            if (fetching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else LucideGlyph(if (owned) Lucide.Check else Lucide.Download, Modifier.size(20.dp), MaterialTheme.colorScheme.primary)
        }
    }
}

/** How to get a font from a website, for someone who never has: three steps, each with its button where it needs one. */
@Composable
private fun FontFileGuide(reading: Boolean, problem: String?, onChooseFile: () -> Unit, onBack: () -> Unit) {
    val inApp = LocalInAppBrowser.current
    val links = LocalUriHandler.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val back = stringResource(R.string.editor_font_guide_back)
            IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp).semantics { contentDescription = back }.testTag("font-guide-back")) { LucideGlyph(Lucide.ArrowLeft, Modifier.size(22.dp), ChromeInk) }
            Text(stringResource(R.string.editor_font_use_file), style = MaterialTheme.typography.headlineSmall, color = ChromeInk)
        }
        GuideStep(1, stringResource(R.string.editor_font_step1), stringResource(R.string.editor_font_step1_detail)) {
            OutlinedButton(onClick = { runCatching { inApp?.invoke(GoogleFonts.SITE) ?: links.openUri(GoogleFonts.SITE) } }, modifier = Modifier.heightIn(min = 48.dp).testTag("font-open-site")) {
                LucideGlyph(Lucide.ExternalLink, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.editor_font_open_site))
            }
        }
        GuideStep(2, stringResource(R.string.editor_font_step2), stringResource(R.string.editor_font_step2_detail))
        GuideStep(3, stringResource(R.string.editor_font_step3), stringResource(R.string.editor_font_step3_detail)) {
            FilledTonalButton(onClick = onChooseFile, enabled = !reading, modifier = Modifier.heightIn(min = 48.dp).testTag("font-choose-file")) {
                if (reading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else LucideGlyph(Lucide.FileType, Modifier.size(18.dp), MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.editor_font_choose_file))
            }
            problem?.let { Text(it, Modifier.testTag("font-problem"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        Text(stringResource(R.string.editor_font_add_hint), color = ChromeMuted, style = MaterialTheme.typography.bodySmall)
    }
}

/** The number is handwritten, in one of the faces this dialog is about. */
@Composable
private fun GuideStep(number: Int, title: String, detail: String, action: @Composable ColumnScope.() -> Unit = {}) {
    val context = LocalContext.current
    val hand = remember { FontFamily(HandFont.Caveat.preview(context)) }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("$number", Modifier.width(28.dp), fontFamily = hand, fontSize = 44.sp, lineHeight = 44.sp, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ChromeInk)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = ChromeMuted)
            action()
        }
    }
}
