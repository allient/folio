package com.allient.folio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

/** Translates passages of a book on the device with ML Kit. Only the language models are downloaded; the text goes nowhere. */
internal object BookTranslator {
    /** Languages it knows, as (tag, own name), sorted by name. */
    val languages: List<Pair<String, String>> by lazy {
        TranslateLanguage.getAllLanguages().map { tag -> tag to nativeName(tag) }.sortedBy { it.second.lowercase(Locale.ROOT) }
    }

    fun nativeName(tag: String): String = Locale.forLanguageTag(tag).let { locale -> locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) } }

    /** The translator's own tag for [tag] ("es-MX" is "es"), or null when it does not know the language. */
    fun known(tag: String?): String? = tag?.takeIf { it.isNotBlank() }?.let { TranslateLanguage.fromLanguageTag(Locale.forLanguageTag(it).language) }

    /** The language [text] is in, or null when it can't be told or is not one it translates. */
    suspend fun identify(text: String): String? {
        val identifier = LanguageIdentification.getClient()
        return try { known(identifier.identifyLanguage(text).await().takeIf { it != "und" }) } finally { identifier.close() }
    }

    /** The models of [tags] that are not on the device yet. English is part of the library. */
    suspend fun missing(vararg tags: String): List<String> {
        val here = RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().mapTo(HashSet()) { it.language }
        return tags.distinct().filter { it != TranslateLanguage.ENGLISH && it !in here }
    }

    suspend fun download(tags: List<String>) = tags.forEach { tag ->
        onceMore { RemoteModelManager.getInstance().download(TranslateRemoteModel.Builder(tag).build(), DownloadConditions.Builder().build()).await() }
    }

    suspend fun translate(text: String, source: String, target: String): String {
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        // Paragraph by paragraph: their breaks do not always survive a translation.
        return try { text.split('\n').map { translator.translate(it).await() }.joinToString("\n") } finally { translator.close() }
    }

    /** The person's languages: the app's, then the device's in their order. */
    fun own(): List<String> {
        val device = Resources.getSystem().configuration.locales
        return (listOf(Locale.getDefault().language) + List(device.size()) { device[it].language }).mapNotNull(::known).distinct()
    }

    /** What one model takes, as Google says. */
    const val MODEL_MB = 30
}

private const val TARGET = "translateTarget"
/** The language of a book the person corrected, kept for that book. */
private const val SOURCE = "translateSource."

/** What a text is translated from and to; [detected] unless the person said the first one. */
private class Sides(val source: String, val target: String?, val detected: Boolean)

/** A long text tells its language itself; a word is in the language the person gave the book, or the book's own. */
private suspend fun languagesFor(text: String, bookId: String, settings: android.content.SharedPreferences, bookLanguage: suspend () -> String?): Sides {
    val told = if (tellsItsLanguage(text)) BookTranslator.identify(text) else null
    val said = if (told == null) BookTranslator.known(settings.getString(SOURCE + bookId, null)) else null
    val found = told ?: said ?: BookTranslator.known(bookLanguage()) ?: BookTranslator.identify(text) ?: TranslateLanguage.ENGLISH
    return Sides(found, translationTarget(found, BookTranslator.known(settings.getString(TARGET, null)), BookTranslator.own()), said == null)
}

/** Google's badge, which its terms ask for beside every translation, and its notice behind the info button. */
@Composable
internal fun TranslatedByGoogle() = Column {
    var notice by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Google's own picture, as it gives it: never recoloured or cut.
        Image(painterResource(if (FolioColors.dark) R.drawable.google_translate_badge_white else R.drawable.google_translate_badge), "Powered by Google Translate", Modifier.height(16.dp).testTag("translation-badge"))
        val about = stringResource(R.string.reader_translate_about)
        IconButton({ notice = !notice }, Modifier.testTag("translation-about").semantics { contentDescription = about }) {
            LucideGlyph(Lucide.Info, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (notice) Text(stringResource(R.string.reader_translate_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What [word] means in the person's language, at once: on the device, like [TranslationDialog]. Only a language not here yet waits for a tap. */
@Composable
internal fun WordTranslation(word: String, bookId: String, bookLanguage: suspend () -> String?, onResult: (String) -> Unit, onOnline: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE) }
    val tell by rememberUpdatedState(onResult)
    var sides by remember { mutableStateOf<Sides?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(emptyList<String>()) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(word, attempt) {
        result = null; problem = null
        if (word.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(200) // the word can be typed too
        try {
            val now = languagesFor(word, bookId, settings, bookLanguage); sides = now
            val to = now.target ?: return@LaunchedEffect
            missing = BookTranslator.missing(now.source, to)
            if (missing.isEmpty()) result = BookTranslator.translate(word, now.source, to).also(tell)
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { AppAnalytics.recordFailure(error, "translate"); problem = R.string.reader_translate_failed }
    }
    val between = sides
    if (between != null) Row(verticalAlignment = Alignment.CenterVertically) {
        LanguageButton(between.source, stringResource(R.string.reader_translate_from), "word-from", Modifier.weight(1f, fill = false), !loading, between.detected) { picking = "from" }
        LucideGlyph(Lucide.ArrowRight, Modifier.padding(horizontal = 2.dp).size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        LanguageButton(between.target, stringResource(R.string.reader_translate_to), "word-to", Modifier.weight(1f, fill = false), !loading) { picking = "to" }
    }
    val done = result
    when {
        done != null -> { SelectionContainer { Text(done, Modifier.testTag("word-translation"), fontSize = 22.sp, lineHeight = 29.sp) }; TranslatedByGoogle() }
        loading -> { Text(stringResource(R.string.reader_translate_downloading, missing.joinToString { BookTranslator.nativeName(it) })); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        // The book is in the only language the person reads: they say which one they want.
        between != null && between.target == null && word.isNotBlank() -> Button({ picking = "to" }, Modifier.testTag("word-choose")) { Text(stringResource(R.string.reader_translate)) }
        missing.isNotEmpty() -> {
            Button({
                if (!online(context)) problem = R.string.editor_beautify_setup_offline
                else { problem = null; loading = true; scope.launch {
                    try { BookTranslator.download(missing); attempt++ }
                    catch (error: CancellationException) { throw error }
                    catch (error: Exception) { AppAnalytics.recordDownload(error, "translate_download"); problem = R.string.tools_hw_download_failed }
                    finally { loading = false }
                } }
            }, Modifier.testTag("word-download")) { Text(stringResource(R.string.reader_translate_download, missing.joinToString { BookTranslator.nativeName(it) }, missing.size * BookTranslator.MODEL_MB)) }
            Text(stringResource(R.string.reader_translate_once), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        problem == null && word.isNotBlank() -> LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    problem?.let {
        Text(stringResource(it), color = MaterialTheme.colorScheme.error)
        if (missing.isEmpty()) TextButton({ attempt++ }) { Text(stringResource(R.string.main_try_again)) }
    }
    if (between != null && word.isNotBlank()) TextButton({ onOnline(translateUrl(word, between.source, between.target)) }, Modifier.testTag("word-online")) { Text(stringResource(R.string.reader_translate_online)) }
    picking?.let { side -> PickLanguage(side, between?.source, between?.target, between?.detected != false, bookId, { picking = null }) { attempt++ } }
}

/** Changes one side of a translation: "from" is kept for the book (null: told by itself again), "to" for every book. */
@Composable
private fun PickLanguage(side: String, source: String?, target: String?, detected: Boolean, bookId: String, onDismiss: () -> Unit, onPicked: (String?) -> Unit) {
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE) }
    val own = remember { (listOfNotNull(source, target) + BookTranslator.own()).distinct() }
    LanguagePickerDialog((if (side == "from") source.takeIf { !detected } else target).orEmpty(), own, { tag ->
        settings.edit().putString(if (side == "from") SOURCE + bookId else TARGET, tag).apply()
        onDismiss(); onPicked(tag)
    }, onDismiss, noneLabel = if (side == "from") stringResource(R.string.reader_translate_auto) else null, onNone = {
        settings.edit().remove(SOURCE + bookId).apply()
        onDismiss(); onPicked(null)
    }, all = BookTranslator.languages, title = stringResource(R.string.tools_hw_language))
}

/**
 * [passage] of the book [bookId] in the person's language. [bookLanguage] says what the book is in, for a passage too short to
 * tell. Google asks for its badge beside every translation and for the notice behind the info button.
 */
@Composable
internal fun TranslationDialog(passage: String, bookId: String, bookLanguage: suspend () -> String?, onNote: (String) -> Unit, onOnline: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE) }
    val text = remember(passage) { translationText(passage) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    /** Folio told the language of the passage; false once the person said it. */
    var detected by rememberSaveable { mutableStateOf(true) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var missing by remember { mutableStateOf(emptyList<String>()) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var download by remember { mutableStateOf<Job?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(source, target, attempt) {
        try {
            val from = source ?: run {
                val sides = languagesFor(text, bookId, settings, bookLanguage)
                detected = sides.detected; target = sides.target; source = sides.source
                return@LaunchedEffect
            }
            val to = target ?: return@LaunchedEffect
            if (result != null) return@LaunchedEffect
            missing = BookTranslator.missing(from, to)
            if (missing.isEmpty()) result = if (from == to) text else BookTranslator.translate(text, from, to)
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { AppAnalytics.recordFailure(error, "translate"); problem = R.string.reader_translate_failed }
    }
    fun again() { result = null; problem = null; missing = emptyList(); attempt++ }
    fun fetch() {
        if (!online(context)) { problem = R.string.editor_beautify_setup_offline; return }
        problem = null
        val wanted = missing
        download = scope.launch {
            try { BookTranslator.download(wanted); again() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { AppAnalytics.recordDownload(error, "translate_download"); problem = R.string.tools_hw_download_failed }
            finally { download = null }
        }
    }

    Dialog(onDismiss) {
        FolioDialogSurface(Modifier.widthIn(max = 520.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("translation")) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        LanguageButton(source, stringResource(R.string.reader_translate_from), "translation-from", Modifier.weight(1f, fill = false), download == null, detected) { picking = "from" }
                        LucideGlyph(Lucide.ArrowRight, Modifier.padding(horizontal = 2.dp).size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                        LanguageButton(target, stringResource(R.string.reader_translate_to), "translation-to", Modifier.weight(1f, fill = false), download == null) { picking = "to" }
                    }
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close), onDismiss, buttonSize = 48.dp, tag = "Close translation")
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    val done = result
                    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when {
                            done != null -> SelectionContainer { Text(done, Modifier.testTag("translation-result"), fontSize = 20.sp, lineHeight = 28.sp) }
                            download != null -> {
                                Text(stringResource(R.string.reader_translate_downloading, missing.joinToString { BookTranslator.nativeName(it) }))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            missing.isNotEmpty() -> {
                                Button(::fetch, Modifier.testTag("translation-download")) {
                                    Text(stringResource(R.string.reader_translate_download, missing.joinToString { BookTranslator.nativeName(it) }, missing.size * BookTranslator.MODEL_MB))
                                }
                                Text(stringResource(R.string.reader_translate_once), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                            source != null && target == null -> Button({ picking = "to" }, Modifier.testTag("translation-choose")) { Text(stringResource(R.string.reader_translate)) }
                            problem == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        problem?.let {
                            Text(stringResource(it), color = MaterialTheme.colorScheme.error)
                            if (missing.isEmpty()) TextButton(::again) { Text(stringResource(R.string.main_try_again)) }
                        }
                    }
                }
                if (result != null) TranslatedByGoogle()
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    // Google Translate's website, with the passage in it: only here do the words leave the device.
                    TextButton({ onOnline(translateUrl(text, source, target)) }, Modifier.testTag("translation-web")) { Text(stringResource(R.string.reader_translate_online)) }
                    TextButton({ result?.let(onNote) }, Modifier.testTag("translation-note"), enabled = result != null) { Text(stringResource(R.string.reader_translate_note)) }
                    val clip = stringResource(R.string.reader_clip_passage)
                    TextButton({
                        result?.let { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(clip, it)) }
                        onDismiss()
                    }, Modifier.testTag("translation-copy"), enabled = result != null) { Text(stringResource(R.string.reader_copy)) }
                }
            }
        }
    }
    picking?.let { side -> PickLanguage(side, source, target, detected, bookId, { picking = null }) { tag ->
        if (side == "from") { source = tag; if (tag != null) detected = false } else target = tag
        again()
    } }
}

@Composable
private fun LanguageButton(tag: String?, label: String, id: String, modifier: Modifier, enabled: Boolean, detected: Boolean = false, onClick: () -> Unit) {
    val name = tag?.let { BookTranslator.nativeName(it) }?.let { if (detected) stringResource(R.string.tools_hw_detected, it) else it } ?: "\u2026"
    TextButton(onClick, modifier.heightIn(min = 48.dp).testTag(id).semantics { contentDescription = "$label: $name" }, enabled = enabled) {
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
    }
}
