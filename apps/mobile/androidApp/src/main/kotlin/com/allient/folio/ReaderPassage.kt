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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.text.HtmlCompat
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Volume2
import kotlinx.coroutines.*
import java.util.Locale

/** The mark the bar is working on, the passages that are uncovered, and which window of the passage is open. */
internal class PassageState {
    /** The passage's anchor as the bar has it, with the mark made from it. Another selection has no mark. */
    private var working by mutableStateOf<Pair<String, String>?>(null)
    var openCovers by mutableStateOf(emptySet<String>())
    /** "link", "card" or "word". */
    var window by mutableStateOf<String?>(null)
    /** Set while an EPUB tap waits to learn whether it was on a mark. */
    var tap: Job? = null
    private var left: Pair<String, Long>? = null

    fun mark(selection: PdfSelection?, marks: List<ReaderAnnotation>) = working?.takeIf { it.first == selection?.anchor }?.let { now -> marks.firstOrNull { it.id == now.second } }
    fun work(selection: PdfSelection, mark: ReaderAnnotation) { working = selection.anchor to mark.id }
    fun toggleCover(mark: ReaderAnnotation) { openCovers = if (mark.id in openCovers) openCovers - mark.id else openCovers + mark.id }
    /** The tap that ends the bar of a mark also arrives as a tap on that mark. */
    fun leave() { working?.let { left = it.second to android.os.SystemClock.uptimeMillis() } }
    fun justLeft(mark: ReaderAnnotation) = left?.let { it.first == mark.id && android.os.SystemClock.uptimeMillis() - it.second < 500 } == true
}

/** The passage a mark stands on, without how it looks. */
internal fun passageOf(mark: ReaderAnnotation) = PdfSelection(markAnchor(mark.anchor, MarkStyle.Highlight), mark.quote)

/** [passage] marked as [style]: [mark] changed, or a new one. It keeps its note and its link. */
internal fun marked(passage: PdfSelection, documentId: String, mark: ReaderAnnotation?, style: MarkStyle, color: Int, link: String? = mark?.link): ReaderAnnotation {
    val now = System.currentTimeMillis(); val anchor = markAnchor(passage.anchor, style, link)
    return mark?.copy(kind = style.kind, anchor = anchor, quote = passage.text, color = color, updatedAt = now)
        ?: ReaderAnnotation(java.util.UUID.randomUUID().toString(), documentId, style.kind, anchor, passage.text, "", color, now)
}

/** What a link says on the bar, or null when what it opens is gone. */
@Composable
internal fun linkLabel(link: PassageLink, book: (String) -> String?, note: (String) -> String?): String = when (link) {
    is PassageLink.Page -> stringResource(R.string.reader_page_number, link.page + 1)
    is PassageLink.Web -> siteName(link.address).ifEmpty { link.address }
    is PassageLink.Book -> book(link.id) ?: stringResource(R.string.reader_link_gone)
    is PassageLink.Note -> note(link.id) ?: stringResource(R.string.reader_link_gone)
}

@Composable
internal fun LinkDialog(current: PassageLink?, pages: Int, books: List<Pair<String, String>>, notes: List<Pair<String, String>>, onLink: (PassageLink) -> Unit, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(when (current) { is PassageLink.Web -> "web"; is PassageLink.Book -> "book"; is PassageLink.Note -> "note"; else -> "page" }) }
    var number by rememberSaveable { mutableStateOf((current as? PassageLink.Page)?.let { "${it.page + 1}" }.orEmpty()) }
    var address by rememberSaveable { mutableStateOf((current as? PassageLink.Web)?.address.orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    val target = when (tab) {
        "page" -> number.toIntOrNull()?.takeIf { it in 1..pages }?.let { PassageLink.Page(it - 1) }
        "web" -> webAddress(address)?.let(PassageLink::Web)
        else -> null
    }
    Dialog(onDismiss) {
        FolioDialogSurface(Modifier.widthIn(max = 480.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("passage-link")) {
            Column(Modifier.padding(top = 20.dp, bottom = 8.dp)) {
                Text(stringResource(R.string.reader_link), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
                com.allient.folio.home.SheetTabs(listOf("page" to stringResource(R.string.reader_link_page), "web" to stringResource(R.string.reader_link_web), "book" to stringResource(R.string.reader_link_book), "note" to stringResource(R.string.reader_kind_note)), tab, { tab = it; query = "" }, "link-tab")
                Column(Modifier.weight(1f, fill = false).padding(horizontal = 20.dp, vertical = 12.dp)) {
                    when (tab) {
                        "page" -> OutlinedTextField(number, { number = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth().testTag("link-page"), singleLine = true, label = { Text(stringResource(R.string.reader_page_range, pages)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { target?.let(onLink) }, isError = number.isNotEmpty() && target == null)
                        "web" -> OutlinedTextField(address, { address = it.take(2000) }, Modifier.fillMaxWidth().testTag("link-address"), singleLine = true, placeholder = { Text("example.com") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { target?.let(onLink) })
                        else -> {
                            val all = if (tab == "book") books else notes
                            if (all.size > 6) OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth().testTag("link-search"), singleLine = true, placeholder = { Text(stringResource(R.string.reader_contents_filter)) })
                            val shown = remember(all, query) { all.filter { matchesSearch(query, it.second) } }
                            if (shown.isEmpty()) Text(stringResource(R.string.reader_no_matches), Modifier.padding(vertical = 20.dp))
                            LazyColumn(Modifier.heightIn(max = 360.dp)) { items(shown, key = { it.first }) { (id, name) ->
                                Text(name, Modifier.fillMaxWidth().clickable { onLink(if (tab == "book") PassageLink.Book(id) else PassageLink.Note(id)) }.padding(vertical = 14.dp).testTag("link-choice"), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            } }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onDismiss) { Text(stringResource(R.string.reader_cancel)) }
                    if (tab == "page" || tab == "web") TextButton({ target?.let(onLink) }, Modifier.testTag("link-save"), enabled = target != null) { Text(stringResource(R.string.reader_link)) }
                }
            }
        }
    }
}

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

/** A word in the dictionaries on the device. Nothing is sent anywhere; [onOtherApp] hands it to an app the person picks. */
@Composable
internal fun WordDialog(passage: String, bookLanguage: suspend () -> String?, onTranslate: (String) -> Unit, onOtherApp: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val store = remember { StarDictionaries(context) }
    var word by rememberSaveable { mutableStateOf(singleWord(passage) ?: passage.trim().take(100)) }
    var changes by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var managing by rememberSaveable { mutableStateOf(false) }
    val dictionaries by produceState<List<StarDictionaries.Dictionary>?>(null, changes) { value = withContext(Dispatchers.IO) { store.all() } }
    val found by produceState<List<WordArticle>?>(null, word, dictionaries) {
        if (dictionaries == null) return@produceState
        delay(150); value = withContext(Dispatchers.IO) { store.find(word) }
    }
    val voice = remember { WordVoice(context) }
    DisposableEffect(Unit) { onDispose { voice.close() } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files: List<Uri> ->
        if (files.isNotEmpty()) { problem = null; adding = scope.launch {
            try { withContext(Dispatchers.IO) { store.add(files) { ensureActive() } }; changes++; managing = false; AppAnalytics.event("dictionary_added") }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: StarDictionaries.NotADictionary) { problem = R.string.reader_dictionary_bad }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "dictionary_add"); problem = R.string.reader_dictionary_failed }
            finally { adding = null }
        } }
    }
    fun add() = try { pick.launch(arrayOf("*/*")) } catch (_: android.content.ActivityNotFoundException) { problem = R.string.reader_dictionary_failed }
    Dialog(onDismiss) {
        FolioDialogSurface(Modifier.widthIn(max = 520.dp).fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("dictionary")) {
            Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(word, { word = it.take(100) }, Modifier.weight(1f).testTag("dictionary-word"), singleLine = true, textStyle = MaterialTheme.typography.titleLarge)
                    val say = stringResource(R.string.reader_dictionary_say)
                    IconButton({ problem = null; scope.launch { if (!voice.say(word, bookLanguage())) problem = R.string.reader_dictionary_no_voice } }, Modifier.size(48.dp).testTag("dictionary-say").semantics { contentDescription = say }, enabled = word.isNotBlank()) {
                        LucideGlyph(Lucide.Volume2, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface)
                    }
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close), onDismiss, buttonSize = 48.dp, tag = "Close dictionary")
                }
                val mine = dictionaries
                Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        adding != null -> { Text(stringResource(R.string.reader_dictionary_adding)); LinearProgressIndicator(Modifier.fillMaxWidth()); TextButton({ adding?.cancel() }) { Text(stringResource(R.string.reader_cancel)) } }
                        mine == null -> Unit
                        mine.isEmpty() || managing -> {
                            mine.forEach { one -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(one.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val remove = stringResource(R.string.reader_dictionary_remove, one.name)
                                IconButton({ scope.launch { withContext(Dispatchers.IO) { store.remove(one) }; changes++ } }, Modifier.testTag("dictionary-remove").semantics { contentDescription = remove }) { LucideGlyph(Lucide.Trash2, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurface) }
                            } }
                            Button({ add() }, Modifier.testTag("dictionary-add")) { Text(stringResource(R.string.reader_dictionary_add)) }
                            Text(stringResource(R.string.reader_dictionary_files), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        found?.isEmpty() == true -> Text(stringResource(R.string.reader_dictionary_none))
                        else -> SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { found?.forEachIndexed { index, article ->
                            if (index == 0 || found!![index - 1].dictionary != article.dictionary) Text(article.dictionary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(article.word, fontWeight = FontWeight.SemiBold)
                            article.parts.forEach { (type, text) ->
                                // Only words are taken from an article: no picture or address in it is ever opened.
                                val plain = remember(text) { if (type in "hgxk") HtmlCompat.fromHtml(text.replace("\n", if (type == 'h') " " else "<br>"), HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "").trim() else text }
                                Text(if (type == 't' || type == 'y') "/$plain/" else plain, Modifier.testTag("dictionary-text"), color = if (type == 't' || type == 'y') MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                            }
                        } } }
                    }
                    problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!mine.isNullOrEmpty() && adding == null) TextButton({ managing = !managing }, Modifier.testTag("dictionary-manage")) { Text(stringResource(if (managing) R.string.reader_dictionary else R.string.reader_dictionaries)) }
                    TextButton({ onOtherApp(word) }, Modifier.testTag("dictionary-other"), enabled = word.isNotBlank()) { Text(stringResource(R.string.reader_dictionary_other)) }
                    TextButton({ onTranslate(word) }, Modifier.testTag("dictionary-translate"), enabled = word.isNotBlank()) { Text(stringResource(R.string.reader_translate)) }
                }
            }
        }
    }
}
