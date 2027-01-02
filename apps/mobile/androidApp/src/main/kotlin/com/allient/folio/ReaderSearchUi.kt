package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.getOrElse

/** One place the words were found: the line around them, and where that is ([page] in a PDF, [progress] in an EPUB). */
internal data class ReaderSearchResult(val before: String, val match: String, val after: String, val anchor: String, val page: Int = -1, val progress: Double = 0.0)

/** The search in the open book. It outlives the screen turning, so that a person going through what was found keeps their place. */
internal class BookSearch {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<ReaderSearchResult>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    /** The result being looked at in the book, -1 while there is none. */
    var open by mutableIntStateOf(-1); private set
    /** The result is at the foot of a page that stands still, where the bar would cover it: the bar goes to the top. */
    var atFoot by mutableStateOf(false)
    val hit get() = results.getOrNull(open)
    /** The result the book was last taken to, so that a screen that is built again does not go back to it. */
    var followed = -1
    private var job: Job? = null
    private var runs = 0
    private var book: String? = null

    /** Another book has nothing to do with what was found in the last one. */
    fun use(id: String) { if (book != id) { book = id; clear() } }
    /** Nothing asked and nothing found, also in the middle of a search. */
    fun clear() { close(); results = emptyList(); query = "" }

    /** [find] gives what it finds to its argument, which says whether there is room for more. */
    fun start(scope: CoroutineScope, onError: (Exception) -> Unit, find: suspend (String, (List<ReaderSearchResult>) -> Boolean) -> Unit) {
        val words = query.trim()
        if (words.length < 2) return
        close()
        results = emptyList(); searching = true
        val run = ++runs
        job = scope.launch {
            try { find(words) { found -> if (run == runs) results = (results + found).take(MOST); results.size < MOST } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { onError(error) }
            finally { if (run == runs) searching = false }
        }
    }
    fun show(index: Int) { if (index in results.indices) open = index }
    /** Ends going through the results; the list stays. */
    fun close() { open = -1; followed = -1; atFoot = false; stop() }
    /** The list was put away: nobody waits for the rest of it, unless they are going through it. */
    fun leaveList() { if (open < 0) stop() }
    /** What was found so far stays. */
    fun stop() { runs++; job?.cancel(); job = null; searching = false }

    companion object { const val MOST = 300 }
}

@Composable
internal fun ColumnScope.BookSearchPanel(search: BookSearch, order: com.allient.folio.reader.ReadingOrder, onSearch: () -> Unit, onOpen: (Int) -> Unit) {
    OutlinedTextField(search.query, { if (it.isEmpty()) search.clear() else search.query = it }, Modifier.fillMaxWidth().testTag("reader-search-field"), label = { Text(stringResource(R.string.reader_search_document)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        trailingIcon = {
            Row {
                if (search.query.isNotEmpty()) InkToolButton(InkIcon.Close, stringResource(R.string.search_clear), search::clear, Modifier.testTag("reader-search-clear"), buttonSize = 48.dp)
                InkToolButton(InkIcon.Search, stringResource(R.string.reader_find), onSearch, Modifier.testTag("reader-search-find"), enabled = search.query.trim().length >= 2, buttonSize = 48.dp)
            }
        })
    if (search.searching) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(Modifier.weight(1f))
        TextButton(search::stop, Modifier.padding(start = 8.dp).testTag("reader-search-stop")) { Text(stringResource(R.string.timer_stop)) }
    }
    val count = search.results.size
    if (count > 0 || search.searching) Text(if (count >= BookSearch.MOST) stringResource(R.string.reader_search_matches_capped, count, BookSearch.MOST) else pluralStringResource(R.plurals.reader_search_matches, count, count),
        Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val state = rememberLazyListState((search.open - 2).coerceAtLeast(0))
    val accent = MaterialTheme.colorScheme.primary
    LazyColumn(Modifier.weight(1f, fill = false), state) {
        items(count) { index ->
            val result = search.results.getOrNull(index) ?: return@items
            Row(Modifier.fillMaxWidth().clickable { onOpen(index) }.testTag("reader-result-$index").heightIn(min = 56.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(buildAnnotatedString {
                    append(result.before)
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, background = accent.copy(alpha = .2f))) { append(result.match) }
                    append(result.after)
                }, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp)
                Text(if (result.page >= 0) "${order.of(result.page) + 1}" else readerPercent(result.progress), Modifier.padding(start = 16.dp), fontSize = 14.sp,
                    fontWeight = if (index == search.open) FontWeight.SemiBold else FontWeight.Normal, color = if (index == search.open) accent else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }
}

/** Over the page while what was found is gone through: the list again, the result before and after, and the end of it. */
@Composable
internal fun BookSearchBar(search: BookSearch, onList: () -> Unit, modifier: Modifier = Modifier) =
    Surface(modifier.widthIn(max = 460.dp).testTag("reader-search-bar"), shape = RoundedCornerShape(20.dp), color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 6.dp) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            InkToolButton(InkIcon.ReaderTabList, stringResource(R.string.reader_search_all), onList, Modifier.testTag("reader-search-list"), buttonSize = 48.dp)
            InkToolButton(InkIcon.Previous, stringResource(R.string.reader_search_previous), { search.show(search.open - 1) }, Modifier.testTag("reader-search-previous"), enabled = search.open > 0, buttonSize = 48.dp)
            Text(stringResource(R.string.reader_search_place, search.open + 1, search.results.size), Modifier.padding(horizontal = 8.dp).testTag("reader-search-place"), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1)
            InkToolButton(InkIcon.Next, stringResource(R.string.reader_search_next), { search.show(search.open + 1) }, Modifier.testTag("reader-search-next"), enabled = search.open < search.results.lastIndex, buttonSize = 48.dp)
            InkToolButton(InkIcon.Close, stringResource(R.string.reader_search_close), search::close, Modifier.testTag("reader-search-close"), buttonSize = 48.dp)
        }
    }

/** Takes a scrolling PDF to the line at [top] (0 to 1 of [page]), unless it is well in sight. */
internal suspend fun LazyListState.showLine(page: Int, top: Float) {
    withTimeoutOrNull(1_000) { snapshotFlow { layoutInfo.visibleItemsInfo.any { it.index == page } }.first { it } } ?: return
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == page } ?: return
    val y = item.offset + top * item.size; val height = layoutInfo.viewportSize.height
    if (y < height * .08f || y > height * .7f) animateScrollBy(y - height * .25f)
}

/** The search of a PDF, page after page. */
internal suspend fun findInPdf(session: PdfReaderSession, query: String, onFound: (List<ReaderSearchResult>) -> Boolean) {
    for (place in 0 until session.pageCount) {
        val page = session.order.at(place)
        currentCoroutineContext().ensureActive()
        if (!onFound(withContext(Dispatchers.IO) { session.searchPage(page, query) })) return
    }
}

/** The search of an EPUB, as Readium goes through its chapters. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun findInEpub(book: Publication, query: String, onFound: (List<ReaderSearchResult>) -> Boolean) {
    val iterator = book.search(query) ?: return
    try {
        while (true) {
            currentCoroutineContext().ensureActive()
            val batch = iterator.next().getOrElse { throw IllegalStateException(it.message) } ?: return
            if (!onFound(batch.locators.map { place ->
                    val before = place.text.before.orEmpty(); val after = place.text.after.orEmpty()
                    searchLine(before.takeLast(50), place.text.highlight ?: place.title.orEmpty(), after.take(70), place.toJSON().toString(), cutBefore = before.length > 50, cutAfter = after.length > 70)
                        .copy(progress = epubFraction(place.locations.totalProgression, place.locations.progression))
                })) return
        }
    } finally { iterator.close() }
}

private val Gaps = Regex("\\s+")
/** The words as one readable line. [cutBefore] and [cutAfter] say that the text goes on there: the piece of a word at that end is left out. */
internal fun searchLine(before: String, match: String, after: String, anchor: String, page: Int = -1, cutBefore: Boolean = false, cutAfter: Boolean = false): ReaderSearchResult {
    val start = before.replace(Gaps, " ").trimStart(); val end = after.replace(Gaps, " ").trimEnd()
    return ReaderSearchResult(if (cutBefore) "…" + start.substringAfter(' ', start) else start, match.replace(Gaps, " "),
        if (cutAfter) end.substringBeforeLast(' ', end) + "…" else end, anchor, page)
}

/** The middle of the words of a PDF's result, as parts of the page. */
internal fun PdfReaderSession.middleOf(result: ReaderSearchResult): android.graphics.PointF? {
    if (!JSONObject(result.anchor).has("rects")) return null
    val points = project(result.page, result.anchor).flatten().ifEmpty { return null }
    return android.graphics.PointF((points.minOf { it.x } + points.maxOf { it.x }) / 2, (points.minOf { it.y } + points.maxOf { it.y }) / 2)
}
