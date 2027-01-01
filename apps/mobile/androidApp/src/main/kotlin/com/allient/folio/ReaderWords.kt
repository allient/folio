package com.allient.folio

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.text.HtmlCompat
import com.allient.folio.reader.SavedWord
import com.allient.folio.reader.VocabularyWord
import com.allient.folio.reader.vocabulary
import com.composables.icons.lucide.BookmarkCheck
import com.composables.icons.lucide.BookmarkPlus
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Volume2
import kotlinx.coroutines.*
import java.util.Locale

/** What a word means, as it is kept with it: one line, and whether Google's translator said it. */
internal data class WordMeaning(val text: String, val translated: Boolean)
private const val LONGEST_MEANING = 300

internal val WordPanelWidth = 480.dp
/** What is looked up of a passage: the word alone, or its beginning. */
internal fun wordIn(passage: String) = singleWord(passage) ?: passage.trim().replace(Regex("\\s+"), " ").take(100)

/** What the dictionary asks of the reader. [web] and [online] leave the device, so each is a tap of its own. */
internal class WordActions(val web: (String) -> Unit, val online: (String) -> Unit, val otherApp: (String) -> Unit)

/** Says one word with an offline voice, as [ReadAloud] does for a book. */
private class WordVoice(private val context: Context) {
    private var engine: TextToSpeech? = null
    suspend fun say(word: String, language: String?): Boolean {
        val ready = CompletableDeferred<Boolean>()
        val tts = engine?.also { ready.complete(true) } ?: TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }.also { engine = it }
        if (!ready.await()) { engine = null; return false }
        val locale = Locale.forLanguageTag(language ?: "en")
        val voice = withContext(Dispatchers.IO) { ReadAloud.offlineVoice(runCatching { tts.voices }.getOrNull().orEmpty(), runCatching { tts.defaultVoice }.getOrNull(), locale) } ?: return false
        return tts.setVoice(voice) == TextToSpeech.SUCCESS && tts.speak(word, TextToSpeech.QUEUE_FLUSH, null, "word") == TextToSpeech.SUCCESS
    }
    fun close() { engine?.let { it.stop(); it.shutdown() }; engine = null }
}

/** Only words are taken from an article: no picture or address in it is ever opened. */
private fun articleText(type: Char, text: String): String = when (type) {
    in "hgxk" -> HtmlCompat.fromHtml(text.replace("\n", if (type == 'h') " " else "<br>"), HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "").trim()
    't', 'y' -> "/$text/"
    else -> text
}

/** A word being looked up in the dictionaries on the device: what each says, and which one is shown. */
@Stable
internal class WordLookup(context: Context) {
    val store = StarDictionaries(context)
    private val settings = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    var dictionaries by mutableStateOf<List<StarDictionaries.Dictionary>?>(null)
    /** Null while it is looked for. */
    var found by mutableStateOf<List<WordArticle>?>(null)
    var translation by mutableStateOf<String?>(null)
    var changes by mutableIntStateOf(0)
    private var preferred by mutableStateOf(settings.getString(PREFERRED, null))

    val names: List<String> get() = found.orEmpty().map { it.dictionary }.distinct()
    /** The dictionary the person likes best, or the first that has the word. */
    val shown: String? get() = names.let { all -> preferred?.takeIf { it in all } ?: all.firstOrNull() }
    val articles: List<WordArticle> get() = shown.let { name -> found.orEmpty().filter { it.dictionary == name } }
    fun prefer(name: String) { preferred = name; settings.edit().putString(PREFERRED, name).apply() }

    val meaning: WordMeaning? get() {
        val article = articles.firstNotNullOfOrNull { one -> one.parts.firstOrNull { it.first !in "ty" }?.let { articleText(it.first, it.second) }?.takeIf(String::isNotBlank) }
        val text = article ?: translation ?: return null
        return WordMeaning(text.trim().replace(Regex("\\s+"), " ").let { if (it.length > LONGEST_MEANING) it.take(LONGEST_MEANING).trim() + "\u2026" else it }, article == null)
    }
    private companion object { const val PREFERRED = "dictionary" }
}

@Composable
private fun rememberLookup(word: String): WordLookup {
    val context = LocalContext.current
    val lookup = remember { WordLookup(context) }
    LaunchedEffect(lookup.changes) { lookup.dictionaries = withContext(Dispatchers.IO) { lookup.store.all() } }
    LaunchedEffect(word, lookup.dictionaries) {
        if (lookup.dictionaries == null) return@LaunchedEffect
        lookup.found = null; lookup.translation = null
        delay(150) // it can be typed
        lookup.found = if (word.isBlank()) emptyList() else withContext(Dispatchers.IO) { lookup.store.find(word) }
    }
    return lookup
}

@Composable
private fun WordButton(icon: ImageVector, label: String, tag: String, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(48.dp).testTag(tag).semantics { contentDescription = label }, enabled = enabled) {
        LucideGlyph(icon, Modifier.size(22.dp), if (enabled) color else color.copy(alpha = .3f))
    }

@Composable
private fun SayButton(word: String, bookLanguage: suspend () -> String?, onProblem: (Int?) -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val voice = remember { WordVoice(context) }
    DisposableEffect(Unit) { onDispose { voice.close() } }
    WordButton(Lucide.Volume2, stringResource(R.string.reader_dictionary_say), "dictionary-say", word.isNotBlank()) {
        onProblem(null); scope.launch { if (!voice.say(word, bookLanguage())) onProblem(R.string.reader_dictionary_no_voice) }
    }
}

@Composable
private fun SaveButton(saved: Boolean, onSave: () -> Unit) =
    WordButton(if (saved) Lucide.BookmarkCheck else Lucide.BookmarkPlus, stringResource(if (saved) R.string.reader_word_forget else R.string.reader_word_save),
        if (saved) "word-forget" else "word-save", color = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, onClick = onSave)

/** The dictionary shown, and the others that have the word. Nothing to choose with only one. */
@Composable
private fun DictionaryChoice(lookup: WordLookup) {
    val shown = lookup.shown ?: return
    var open by remember { mutableStateOf(false) }
    if (lookup.names.size < 2) Text(shown, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    else Box {
        TextButton({ open = true }, Modifier.heightIn(min = 48.dp).testTag("dictionary-choice"), contentPadding = PaddingValues(0.dp)) {
            Text(shown, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            LucideGlyph(Lucide.ChevronDown, Modifier.padding(start = 4.dp).size(18.dp), MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(open, { open = false }) { lookup.names.forEach { name -> DropdownMenuItem({ Text(name) }, { open = false; lookup.prefer(name) }) } }
    }
}

/** What the dictionaries say of [word]; without one, or when none has it, its translation is the answer. */
@Composable
private fun WordDefinition(word: String, lookup: WordLookup, bookId: String, bookLanguage: suspend () -> String?, actions: WordActions, onAdd: () -> Unit) {
    val mine = lookup.dictionaries; val found = lookup.found
    if (mine == null || found == null || word.isBlank()) return
    if (found.isNotEmpty()) {
        DictionaryChoice(lookup)
        lookup.articles.forEach { article ->
            if (lookup.articles.size > 1 || !article.word.equals(word, ignoreCase = true)) Text(article.word, fontWeight = FontWeight.SemiBold)
            article.parts.forEach { (type, text) ->
                Text(remember(text) { articleText(type, text) }, Modifier.testTag("dictionary-text"), fontSize = 16.sp, lineHeight = 24.sp,
                    color = if (type in "ty") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            }
        }
        return
    }
    if (mine.isNotEmpty()) Text(stringResource(R.string.reader_dictionary_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
    WordTranslation(word, bookId, bookLanguage, { lookup.translation = it }, actions.online)
    FlowRow {
        TextButton({ actions.web(word) }, Modifier.testTag("dictionary-web")) { Text(SearchEngine.Wiktionary.site) }
        if (mine.isEmpty()) TextButton(onAdd, Modifier.testTag("dictionary-manage")) { Text(stringResource(R.string.reader_dictionary_add)) }
    }
}

/** A saved word whose meaning was not known yet gets it once it is. */
@Composable
private fun KeepMeaning(lookup: WordLookup, saved: String?, onSave: (WordMeaning?) -> Unit) {
    val meaning = lookup.meaning
    LaunchedEffect(saved, meaning) { if (saved != null && saved.isEmpty() && meaning != null) onSave(meaning) }
}

/**
 * The dictionary beside a word of the page. [saved] is the meaning kept with it, null when it is not in the vocabulary.
 * Nothing is sent anywhere.
 */
@Composable
internal fun WordPanel(word: String, bookId: String, bookLanguage: suspend () -> String?, saved: String?, onSave: (WordMeaning?) -> Unit, onForget: () -> Unit,
    actions: WordActions, onFull: (String) -> Unit, onDismiss: () -> Unit) {
    val lookup = rememberLookup(word)
    var problem by remember(word) { mutableStateOf<Int?>(null) }
    KeepMeaning(lookup, saved, onSave)
    Column(Modifier.semantics { testTagsAsResourceId = true }.testTag("dictionary")) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(word, Modifier.weight(1f).testTag("dictionary-word"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SayButton(word, bookLanguage) { problem = it }
            SaveButton(saved != null) { if (saved != null) onForget() else onSave(lookup.meaning) }
            WordButton(Lucide.Maximize2, stringResource(R.string.reader_word_full), "word-full") { onFull("definition") }
            InkToolButton(InkIcon.Close, stringResource(R.string.tools_close), onDismiss, buttonSize = 48.dp, tag = "Close dictionary")
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 260.dp).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = if (lookup.found.isNullOrEmpty() || lookup.names.size > 1) 0.dp else 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WordDefinition(word, lookup, bookId, bookLanguage, actions) { onFull("dictionaries") }
            problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
    }
}

private val WordTabs = listOf("definition" to R.string.reader_definition, "translation" to R.string.reader_translation, "vocabulary" to R.string.reader_vocabulary)

/**
 * The whole dictionary: a field to look any word up, its translation, the words saved in every book and the dictionaries added.
 * [place] is the word of the page it was opened from, the only one that can be saved, because a saved word is a mark there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WordScreen(start: String, place: String?, bookId: String, bookLanguage: suspend () -> String?, saved: String?, onSave: (WordMeaning?) -> Unit, onForget: () -> Unit,
    actions: WordActions, words: suspend () -> List<SavedWord>, wordsChanged: Any?, onRemove: (List<String>) -> Unit, onShare: (List<VocabularyWord>) -> Unit, onDismiss: () -> Unit) {
    var word by rememberSaveable { mutableStateOf(place.orEmpty()) }
    var tab by rememberSaveable { mutableStateOf(if (start == "dictionaries") "definition" else start) }
    var managing by rememberSaveable { mutableStateOf(start == "dictionaries") }
    var problem by remember { mutableStateOf<Int?>(null) }
    val lookup = rememberLookup(word.trim())
    val here = place != null && word.trim() == place
    if (here) KeepMeaning(lookup, saved, onSave)
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { PenReach {
        Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.testTag("word-screen"), color = MaterialTheme.colorScheme.surface) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) { Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                Row(Modifier.padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InkToolButton(InkIcon.Back, stringResource(R.string.tools_close), onDismiss, buttonSize = 48.dp, tag = "Close dictionary")
                    OutlinedTextField(word, { word = it.take(100); problem = null; managing = false; if (tab == "vocabulary") tab = "definition" }, Modifier.weight(1f).padding(horizontal = 4.dp).testTag("word-field"), singleLine = true,
                        placeholder = { Text(stringResource(R.string.reader_look_up)) },
                        trailingIcon = if (word.isEmpty()) null else ({ InkToolButton(InkIcon.Close, stringResource(R.string.reader_word_clear), { word = "" }, buttonSize = 48.dp, tag = "Clear word") }))
                    SayButton(word.trim(), bookLanguage) { problem = it }
                    if (here) SaveButton(saved != null) { if (saved != null) onForget() else onSave(lookup.meaning) }
                }
                val chosen = WordTabs.indexOfFirst { it.first == tab }.coerceAtLeast(0)
                PrimaryTabRow(chosen, Modifier.fillMaxWidth().padding(top = 4.dp), containerColor = Color.Transparent, contentColor = FolioColors.SageStrong,
                    indicator = { TabRowDefaults.PrimaryIndicator(Modifier.tabIndicatorOffset(chosen, matchContentSize = true), width = Dp.Unspecified, color = FolioColors.SageStrong) }) {
                    WordTabs.forEach { (id, label) ->
                        Tab(id == tab, { tab = id; managing = false }, Modifier.testTag("word-tab-$id"), selectedContentColor = FolioColors.SageStrong, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            text = { Text(stringResource(label), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
                problem?.let { Text(stringResource(it), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
                if (tab == "vocabulary") Vocabulary(words, wordsChanged, onRemove, onShare) { word = it; tab = "definition" }
                else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        managing -> Dictionaries(lookup) { managing = false }
                        tab == "translation" -> if (word.isNotBlank()) {
                            WordTranslation(word.trim(), bookId, bookLanguage, { lookup.translation = it }, actions.online)
                        }
                        else -> {
                            SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { WordDefinition(word.trim(), lookup, bookId, bookLanguage, actions) { managing = true } } }
                            FlowRow(Modifier.padding(top = 8.dp)) {
                                if (!lookup.found.isNullOrEmpty()) TextButton({ actions.web(word.trim()) }, Modifier.testTag("dictionary-web")) { Text(SearchEngine.Wiktionary.site) }
                                if (word.isNotBlank()) TextButton({ actions.otherApp(word.trim()) }, Modifier.testTag("dictionary-other")) { Text(stringResource(R.string.reader_dictionary_other)) }
                                if (!lookup.dictionaries.isNullOrEmpty() || word.isBlank()) TextButton({ managing = true }, Modifier.testTag("dictionary-manage")) { Text(stringResource(R.string.reader_dictionaries)) }
                            }
                        }
                    }
                }
            } }
        }
    } }
}

/** The dictionaries added, each with a way off, and the button that adds one. */
@Composable
private fun Dictionaries(lookup: WordLookup, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files: List<Uri> ->
        if (files.isNotEmpty()) { problem = null; adding = scope.launch {
            try { withContext(Dispatchers.IO) { lookup.store.add(files) { ensureActive() } }; lookup.changes++; AppAnalytics.event("dictionary_added"); onAdded() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: StarDictionaries.NotADictionary) { problem = R.string.reader_dictionary_bad }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "dictionary_add"); problem = R.string.reader_dictionary_failed }
            finally { adding = null }
        } }
    }
    if (adding != null) {
        Text(stringResource(R.string.reader_dictionary_adding)); LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton({ adding?.cancel() }) { Text(stringResource(R.string.reader_cancel)) }
        return
    }
    lookup.dictionaries.orEmpty().forEach { one -> Row(verticalAlignment = Alignment.CenterVertically) {
        Text(one.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        WordButton(Lucide.Trash2, stringResource(R.string.reader_dictionary_remove, one.name), "dictionary-remove") {
            scope.launch { withContext(Dispatchers.IO) { lookup.store.remove(one) }; lookup.changes++ }
        }
    } }
    Button({ try { pick.launch(arrayOf("*/*")) } catch (_: android.content.ActivityNotFoundException) { problem = R.string.reader_dictionary_failed } }, Modifier.testTag("dictionary-add")) { Text(stringResource(R.string.reader_dictionary_add)) }
    Text(stringResource(R.string.reader_dictionary_files), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}

/** The words saved in every book; a tap looks one up again. */
@Composable
private fun ColumnScope.Vocabulary(words: suspend () -> List<SavedWord>, changed: Any?, onRemove: (List<String>) -> Unit, onShare: (List<VocabularyWord>) -> Unit, onWord: (String) -> Unit) {
    var recent by rememberSaveable { mutableStateOf(true) }
    val saved by produceState<List<SavedWord>?>(null, changed) { value = words() }
    val list = remember(saved, recent) { saved?.let { vocabulary(it, recent) } } ?: return
    if (list.isEmpty()) {
        Text(stringResource(R.string.reader_vocabulary_empty), Modifier.fillMaxWidth().padding(32.dp).testTag("vocabulary-empty"), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(recent, { recent = true }, { Text(stringResource(R.string.reader_vocabulary_recent)) }, Modifier.testTag("vocabulary-recent"))
        FilterChip(!recent, { recent = false }, { Text("A\u2013Z") }, Modifier.padding(start = 8.dp).testTag("vocabulary-az"))
        Spacer(Modifier.weight(1f))
        Text("${list.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        InkToolButton(InkIcon.Share, stringResource(R.string.reader_vocabulary_share), { onShare(list) }, buttonSize = 48.dp, tag = "Share vocabulary")
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        items(list, key = { it.word.lowercase() }) { one ->
            Row(Modifier.fillMaxWidth().clickable { onWord(one.word) }.padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp).testTag("vocabulary-word"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(one.word, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (one.meaning.isNotBlank()) Text(one.meaning, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (one.books.isNotEmpty()) Text(one.books.joinToString(), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                WordButton(Lucide.Trash2, stringResource(R.string.reader_word_forget), "vocabulary-remove") { onRemove(one.ids) }
            }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
        // Google asks for its badge beside its translations.
        if (list.any { it.translated }) item(key = "\u0000badge") { Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) { TranslatedByGoogle() } }
    }
}
