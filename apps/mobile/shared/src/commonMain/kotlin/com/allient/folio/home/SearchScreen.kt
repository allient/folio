package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import knotes.shared.generated.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/** Results of one kind shown before **Show all**. */
private const val GROUP_ROWS = 4

/**
 * The search page. Before anything is typed: the last searches, what the person may want next, folders and tags. Then the results
 * by kind, best first, with the line of a note that holds the words. [thing] draws an item as the library does and [detail] says where it is.
 * [focus] counts the times Search was tapped while the page was open: each puts the cursor in the field.
 */
@Composable
internal fun SearchScreen(
    query: String, onQuery: (String) -> Unit, focus: Int,
    folders: List<NoteFolder>, notes: List<HomeNotebook>, books: List<HomeBook>, boards: List<HomeBoard>, forYou: List<Suggested>,
    recent: List<String>, onRecent: (List<String>) -> Unit,
    thing: @Composable (FoundKind, String, Modifier) -> Unit, detail: @Composable (FoundKind, String) -> String,
    onOpen: (FoundKind, String) -> Unit, bottomSpace: Dp,
    /** Opens the switch for handwriting; null when handwriting is searched already. */
    onHandwriting: (() -> Unit)?,
) {
    val focusManager = LocalFocusManager.current
    val field = remember { FocusRequester() }
    var focused by rememberSaveable { mutableIntStateOf(focus) }
    LaunchedEffect(focus) { if (focus != focused) { focused = focus; field.requestFocus() } }
    var kind by rememberSaveable { mutableStateOf("all") }
    var results by remember { mutableStateOf<SearchResults?>(null) }
    // A # alone is a tag about to be typed, not a search yet.
    val asked = query.trim().takeIf { LibrarySearch.terms(it).isNotEmpty() }.orEmpty()
    LaunchedEffect(asked, folders, notes, books, boards) {
        if (asked.isEmpty()) { results = null; kind = "all"; return@LaunchedEffect }
        if (results != null) delay(90) // A word being typed is searched once, not letter by letter.
        results = withContext(Dispatchers.Default) { LibrarySearch.search(asked, folders, notes, books, boards) }
    }
    val open: (FoundKind, String) -> Unit = { what, id ->
        focusManager.clearFocus()
        if (asked.isNotEmpty()) onRecent(LibrarySearch.remember(recent, asked))
        onOpen(what, id)
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("search-page"), contentAlignment = Alignment.TopCenter) {
        val rail = LocalRail.current
        val pad = if (maxWidth < 480.dp) 20.dp else 28.dp
        val columns = if (maxWidth >= 720.dp) 2 else 1
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 1040.dp).fillMaxWidth().then(if (rail) Modifier.height(HeaderHeight).padding(horizontal = pad) else Modifier.padding(start = pad, end = pad, top = 12.dp, bottom = 8.dp)), verticalAlignment = Alignment.CenterVertically) {
                PageMark(Modifier.padding(end = 14.dp))
                SearchField(query, onQuery, field, Modifier.weight(1f)) {
                    focusManager.clearFocus()
                    if (results?.near == false && results?.found?.isNotEmpty() == true) onRecent(LibrarySearch.remember(recent, asked))
                }
            }
            val shown = results
            PageSheet { Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1040.dp).fillMaxSize().padding(top = if (rail) 12.dp else 0.dp)) { when {
                asked.isEmpty() -> SearchStart(folders, notes, forYou, recent, onRecent, { onQuery(it); focusManager.clearFocus() }, thing, open, pad, bottomSpace)
                shown != null -> Results(shown, kind, { kind = it }, thing, detail, open, pad, columns, bottomSpace, onHandwriting)
            } } }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, focus: FocusRequester, modifier: Modifier, onSearch: () -> Unit) {
    val style = LocalHomeStyle.current
    val touches = remember { MutableInteractionSource() }
    val active by touches.collectIsFocusedAsState()
    val shape = RoundedCornerShape(style.pill)
    val label = stringResource(Res.string.home_search_label)
    BasicTextField(query, { onQuery(it.replace('\n', ' ')) }, modifier.testTag("library-search").focusRequester(focus).semantics { contentDescription = label }, singleLine = true,
        textStyle = TextStyle(fontSize = 17.sp, color = HomeInk, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily), cursorBrush = SolidColor(style.accent), interactionSource = touches,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().height(54.dp).background(FolioColors.Surface, shape).border(if (active) 2.dp else 1.dp, if (active) style.accent else HomeLine, shape).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeSymbol(Symbol.Search, Modifier.size(21.dp), tint = if (active) style.accent else HomeMuted)
                Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(stringResource(Res.string.search_hint), fontSize = 16.sp, color = HomeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (query.isNotEmpty()) HomeIconButton(Symbol.Close, stringResource(Res.string.search_clear_text), false, { onQuery("") }, tag = "clear-search")
                else Spacer(Modifier.width(14.dp))
            }
        })
}

@Composable
private fun SearchStart(
    folders: List<NoteFolder>, notes: List<HomeNotebook>, forYou: List<Suggested>, recent: List<String>, onRecent: (List<String>) -> Unit, onSearch: (String) -> Unit,
    thing: @Composable (FoundKind, String, Modifier) -> Unit, onOpen: (FoundKind, String) -> Unit, pad: Dp, bottomSpace: Dp,
) {
    val tags = remember(notes) { notes.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(16).map { it.key } }
    val side = PaddingValues(horizontal = pad)
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize().testTag("search-start"), contentPadding = PaddingValues(bottom = bottomSpace)) {
        if (recent.isNotEmpty()) item("recent") {
            Column(Modifier.padding(side)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionHeader("search-recent", stringResource(Res.string.search_recent)) }
                    TextButton({ onRecent(emptyList()) }, Modifier.padding(top = 10.dp).heightIn(min = 48.dp).testTag("search-recent-clear")) { Text(stringResource(Res.string.home_clear), color = LocalHomeStyle.current.accent) }
                }
                recent.take(5).forEachIndexed { index, words ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalHomeStyle.current.item)).clickable { onSearch(words) }.heightIn(min = 48.dp).testTag("search-recent-$index"), verticalAlignment = Alignment.CenterVertically) {
                        HomeSymbol(Symbol.Clock, Modifier.size(19.dp), tint = HomeMuted)
                        Text(words, Modifier.weight(1f).padding(start = 14.dp), fontSize = 16.sp, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HomeIconButton(Symbol.Close, stringResource(Res.string.search_forget, words), false, { onRecent(recent - words) }, tag = "search-forget-$index")
                    }
                }
            }
        }
        if (forYou.isNotEmpty()) item("for-you") {
            Column {
                Box(Modifier.padding(side)) { SectionHeader("search-for-you", stringResource(Res.string.search_for_you)) }
                LazyRow(contentPadding = PaddingValues(start = pad, end = pad, top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(forYou, key = { it.id }) { item ->
                        Column(Modifier.width(120.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 8.dp, bottomEnd = 8.dp)).clickable { onOpen(item.kind, item.id) }.testTag("suggested-${item.id}")) {
                            thing(item.kind, item.id, Modifier.padding(end = 5.dp).fillMaxWidth().aspectRatio(DESK_ASPECT))
                            Text(item.title, Modifier.padding(top = 10.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(reason(item, notes), fontSize = 13.sp, lineHeight = 17.sp, color = HomeMuted, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (folders.isNotEmpty()) item("folders") {
            Column {
                Box(Modifier.padding(side)) { SectionHeader("search-folders", stringResource(Res.string.home_section_folders)) }
                LazyRow(contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(folders, key = { it.id }) { folder ->
                        Column(Modifier.width(104.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(FoundKind.Folder, folder.id) }.testTag("search-folder-${folder.id}")) {
                            thing(FoundKind.Folder, folder.id, Modifier.fillMaxWidth().aspectRatio(1.35f))
                            Text(folder.name, Modifier.padding(top = 6.dp, bottom = 6.dp), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (tags.isNotEmpty()) item("tags") {
            Column(Modifier.padding(side)) {
                SectionHeader("search-tags", stringResource(Res.string.search_tags))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tags.forEach { tag ->
                        Box(Modifier.heightIn(min = 48.dp).clickable { onSearch(LibrarySearch.tagWords(tag)) }.testTag("search-tag-$tag"), contentAlignment = Alignment.Center) {
                            Text("#$tag", Modifier.background(FolioColors.Well, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 15.sp, lineHeight = 20.sp, color = HomeInk, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (forYou.isEmpty() && folders.isEmpty()) item("empty") { Text(stringResource(Res.string.search_start_empty), Modifier.padding(horizontal = pad, vertical = 40.dp), fontSize = 15.sp, lineHeight = 21.sp, color = HomeMuted) }
    }
}

@Composable
private fun reason(item: Suggested, notes: List<HomeNotebook>): String = when (item.reason) {
    SuggestionReason.Continue -> stringResource(Res.string.search_reason_continue)
    SuggestionReason.Reading -> stringResource(Res.string.search_reason_reading)
    SuggestionReason.Exam -> stringResource(Res.string.search_reason_exam, item.folder)
    SuggestionReason.SameFolder -> stringResource(Res.string.search_reason_folder, item.folder)
    SuggestionReason.Favorite -> stringResource(Res.string.search_reason_favorite)
    SuggestionReason.Recent -> notes.firstOrNull { it.id == item.id }?.dateLabel ?: stringResource(Res.string.search_reason_recent)
}

@Composable
private fun kindName(kind: FoundKind) = stringResource(when (kind) {
    FoundKind.Folder -> Res.string.home_section_folders
    FoundKind.Note -> Res.string.home_segment_notes
    FoundKind.Canvas -> Res.string.home_segment_canvas
    FoundKind.Book -> Res.string.home_segment_books
    FoundKind.Board -> Res.string.home_segment_live
})

@Composable
private fun Results(
    results: SearchResults, chosen: String, onKind: (String) -> Unit,
    thing: @Composable (FoundKind, String, Modifier) -> Unit, detail: @Composable (FoundKind, String) -> String, onOpen: (FoundKind, String) -> Unit,
    pad: Dp, columns: Int, bottomSpace: Dp, onHandwriting: (() -> Unit)?,
) {
    // The kind of the best result comes first.
    val groups = results.found.groupBy { it.kind }.toList()
    val kind = chosen.takeIf { id -> groups.any { it.first.id == id } } ?: "all"
    val full: LazyGridScope.(String, @Composable () -> Unit) -> Unit = { key, content -> item(key, span = { GridItemSpan(maxLineSpan) }) { content() } }
    if (groups.size > 1) {
        val filters = listOf("all" to stringResource(Res.string.home_segment_all)) + groups.map { (what, found) -> what.id to "${kindName(what)} ${found.size}" }
        SegmentPill(filters, kind, true, onKind, Modifier.fillMaxWidth().padding(start = pad - 14.dp, end = 8.dp))
    }
    LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().testTag("search-results"), contentPadding = PaddingValues(start = pad - 8.dp, end = pad - 8.dp, bottom = bottomSpace), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (results.found.isEmpty() || results.near) full("none") {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp)) {
                Text(stringResource(Res.string.search_none, results.query), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
                Text(stringResource(if (results.near) Res.string.search_near else Res.string.search_none_hint), Modifier.padding(top = 4.dp), fontSize = 15.sp, lineHeight = 21.sp, color = HomeMuted)
            }
        }
        groups.filter { kind == "all" || it.first.id == kind }.forEach { (what, found) ->
            if (kind == "all") full("title-${what.id}") {
                Row(Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionHeader("search-${what.id}", kindName(what)) }
                    if (found.size > GROUP_ROWS) TextButton({ onKind(what.id) }, Modifier.padding(top = 10.dp).heightIn(min = 48.dp).testTag("search-all-${what.id}")) { Text(stringResource(Res.string.search_show_all, found.size), color = LocalHomeStyle.current.accent) }
                }
            }
            items(if (kind == "all") found.take(GROUP_ROWS) else found, key = { "${what.id}:${it.id}" }) { item -> ResultRow(item, results.terms, detail(what, item.id), { thing(what, item.id, it) }) { onOpen(what, item.id) } }
        }
        if (onHandwriting != null) full("handwriting") {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 20.dp)) {
                Text(stringResource(Res.string.search_ink_off), fontSize = 14.sp, lineHeight = 20.sp, color = HomeMuted)
                TextButton(onHandwriting, Modifier.offset(x = (-12).dp).heightIn(min = 48.dp).testTag("search-handwriting")) { Text(stringResource(Res.string.search_ink_open), color = LocalHomeStyle.current.accent) }
            }
        }
    }
}

@Composable
private fun ResultRow(item: Found, terms: List<String>, detail: String, thing: @Composable (Modifier) -> Unit, onClick: () -> Unit) {
    val tag = when (item.kind) { FoundKind.Folder -> "folder"; FoundKind.Note, FoundKind.Canvas -> "notebook"; FoundKind.Book -> "book"; FoundKind.Board -> "board" }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(LocalHomeStyle.current.item)).clickable(onClick = onClick).padding(8.dp).testTag("found-$tag-${item.id}"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 50.dp, height = 66.dp), contentAlignment = Alignment.Center) { thing(if (item.kind == FoundKind.Folder) Modifier.fillMaxWidth().aspectRatio(1.35f) else Modifier.aspectRatio(DESK_ASPECT)) }
        Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MarkedText(item.title, terms, 16.sp, 22.sp, HomeInk, FontWeight.SemiBold, 1)
            if (item.excerpt.isNotEmpty()) MarkedText(item.excerpt, terms, 14.sp, 20.sp, HomeInk, FontWeight.Normal, 2)
            if (detail.isNotEmpty()) Text(detail, fontSize = 13.sp, lineHeight = 17.sp, color = HomeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** [text] with a pen stroke under the words that were searched for. */
@Composable
private fun MarkedText(text: String, terms: List<String>, size: TextUnit, line: TextUnit, color: Color, weight: FontWeight, lines: Int) {
    val marks = remember(text, terms) { LibrarySearch.marks(text, terms) }
    val pen = LocalHomeStyle.current.accent
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(text, Modifier.drawBehind {
        val laid = layout ?: return@drawBehind
        // The text may have changed since it was laid out.
        if (laid.layoutInput.text.text != text) return@drawBehind
        marks.forEach { mark ->
            for (row in laid.getLineForOffset(mark.first)..laid.getLineForOffset(mark.last)) {
                val from = maxOf(mark.first, laid.getLineStart(row))
                val to = minOf(mark.last, laid.getLineEnd(row, visibleEnd = true) - 1)
                if (to < from) continue
                val first = laid.getBoundingBox(from); val last = laid.getBoundingBox(to)
                val left = minOf(first.left, last.left); val right = minOf(maxOf(first.right, last.right), this.size.width)
                if (right <= left) continue
                val y = laid.getLineBottom(row) - 1.dp.toPx(); val lift = 1.4.dp.toPx()
                val stroke = Path().apply { moveTo(left, y); cubicTo(left + (right - left) * .3f, y - lift, left + (right - left) * .65f, y + lift * .6f, right + 1.dp.toPx(), y - lift * .7f) }
                drawPath(stroke, pen, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }, fontSize = size, lineHeight = line, color = color, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { layout = it })
}
