package com.allient.folio

import android.content.Context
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
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.composables.icons.lucide.Lucide
import kotlinx.coroutines.*

/** The mark the bar is working on, the passages that are uncovered, and which window of the passage is open. */
internal class PassageState {
    /** The passage's anchor as the bar has it, with the mark made from it. Another selection has no mark. */
    private var working by mutableStateOf<Pair<String, String>?>(null)
    var openCovers by mutableStateOf(emptySet<String>())
    /** "link", "card" or "word". */
    var window by mutableStateOf<String?>(null)
    /** The whole dictionary, opened at one of its tabs; null when it is closed. */
    var dictionary by mutableStateOf<String?>(null)
    /** The word panel was opened by a tap on a saved word, so closing it leaves the word. */
    var tappedWord = false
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

/** The vocabulary's mark on this very passage. */
internal fun savedWord(passage: PdfSelection, marks: List<ReaderAnnotation>): ReaderAnnotation? {
    val words = marks.filter { it.markStyle == MarkStyle.Word && it.quote == passage.text }
    if (words.isEmpty()) return null
    val place = markAnchor(passage.anchor, MarkStyle.Highlight)
    return words.firstOrNull { markAnchor(it.anchor, MarkStyle.Highlight) == place } ?: overlappingPdfMarks(passage, words).firstOrNull()
}

/** [passage] in the vocabulary, with what it means. */
internal fun wordMark(passage: PdfSelection, documentId: String, mark: ReaderAnnotation?, meaning: WordMeaning?): ReaderAnnotation =
    marked(passage, documentId, mark, MarkStyle.Word, MarkStyle.Word.firstColor, link = null).let { it.copy(anchor = wordAnchor(it.anchor, meaning)) }

/** What a link says on the bar, or null when what it opens is gone. */
@Composable
internal fun linkLabel(link: PassageLink, order: com.allient.folio.reader.ReadingOrder, book: (String) -> String?, note: (String) -> String?): String = when (link) {
    is PassageLink.Page -> stringResource(R.string.reader_page_number, order.of(link.page) + 1)
    is PassageLink.Web -> siteName(link.address).ifEmpty { link.address }
    is PassageLink.Book -> book(link.id) ?: stringResource(R.string.reader_link_gone)
    is PassageLink.Note -> note(link.id) ?: stringResource(R.string.reader_link_gone)
}

@Composable
internal fun LinkDialog(current: PassageLink?, order: com.allient.folio.reader.ReadingOrder, pages: Int, books: List<Pair<String, String>>, notes: List<Pair<String, String>>, onLink: (PassageLink) -> Unit, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(when (current) { is PassageLink.Web -> "web"; is PassageLink.Book -> "book"; is PassageLink.Note -> "note"; else -> "page" }) }
    var number by rememberSaveable { mutableStateOf((current as? PassageLink.Page)?.let { "${order.of(it.page) + 1}" }.orEmpty()) }
    var address by rememberSaveable { mutableStateOf((current as? PassageLink.Web)?.address.orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    val target = when (tab) {
        "page" -> number.toIntOrNull()?.takeIf { it in 1..pages }?.let { PassageLink.Page(order.at(it - 1)) }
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
