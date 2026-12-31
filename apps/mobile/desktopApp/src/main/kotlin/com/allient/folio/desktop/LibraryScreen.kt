package com.allient.folio.desktop

import com.allient.folio.home.BookCloth
import com.allient.folio.home.DESK_ASPECT
import com.allient.folio.home.DeskObject
import com.allient.folio.home.DeskShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.FolioSymbol
import com.allient.folio.LucideGlyph
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.upload_button
import com.allient.folio.desktop.resources.upload_here
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.clear_search
import com.allient.folio.desktop.resources.close
import com.allient.folio.desktop.resources.empty_favorites
import com.allient.folio.desktop.resources.empty_favorites_hint
import com.allient.folio.desktop.resources.empty_folder
import com.allient.folio.desktop.resources.empty_folder_hint
import com.allient.folio.desktop.resources.empty_library
import com.allient.folio.desktop.resources.empty_library_hint
import com.allient.folio.desktop.resources.empty_recent
import com.allient.folio.desktop.resources.empty_recent_hint
import com.allient.folio.desktop.resources.favorites
import com.allient.folio.desktop.resources.folders
import com.allient.folio.desktop.resources.kind_all
import com.allient.folio.desktop.resources.kind_canvases
import com.allient.folio.desktop.resources.kind_notebooks
import com.allient.folio.desktop.resources.library
import com.allient.folio.desktop.resources.link_getting
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.nothing_found
import com.allient.folio.desktop.resources.nothing_found_hint
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.opening_notes
import com.allient.folio.desktop.resources.pdf_making
import com.allient.folio.desktop.resources.recent
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.desktop.resources.search
import com.allient.folio.desktop.resources.show_all
import com.allient.folio.desktop.resources.sort_by
import com.allient.folio.desktop.resources.sort_created
import com.allient.folio.desktop.resources.sort_edited
import com.allient.folio.desktop.resources.sort_name
import com.allient.folio.desktop.resources.view_grid
import com.allient.folio.desktop.resources.view_list
import com.allient.folio.desktop.resources.welcome_body
import com.allient.folio.desktop.resources.welcome_title
import com.allient.folio.home.FolderArtwork
import com.allient.folio.home.NoteFolder
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.X
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource
import kotlin.math.sin

/** What shows before there are notes. Few words: the next steps explain themselves. */
@Composable
internal fun Welcome(onTablet: () -> Unit, onOpen: () -> Unit, onRemove: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Row(Modifier.padding(bottom = 40.dp), Arrangement.spacedBy(24.dp), Alignment.Bottom) {
            DeskObject(DeskShape.Notebook, BookCloth.Green, Modifier.width(120.dp).aspectRatio(DESK_ASPECT)) { Lines() }
            DeskObject(DeskShape.Canvas, BookCloth.Green, Modifier.width(120.dp).aspectRatio(DESK_ASPECT)) { Map() }
        }
        Text(stringResource(Res.string.welcome_title), Modifier.semantics { heading() }, style = type(28, FontWeight.SemiBold, -.5f), textAlign = TextAlign.Center)
        Text(stringResource(Res.string.welcome_body), Modifier.padding(top = 8.dp, bottom = 32.dp).widthIn(max = 420.dp), style = type(15), color = FolioColors.Muted, textAlign = TextAlign.Center)
        Button(onTablet, Modifier.testTag("get-from-tablet")) { Text(stringResource(Res.string.link_title)) }
        TextButton(onOpen, Modifier.padding(top = 8.dp).testTag("open-file")) { Text(stringResource(Res.string.open_file)) }
        // What a tablet that left halfway had sent.
        if (onRemove != null) TextButton(onRemove, Modifier.testTag("remove-kept"), colors = ButtonDefaults.textButtonColors(contentColor = FolioColors.Muted)) { Text(stringResource(Res.string.remove_title)) }
    }
}

/** While notes open and there is nothing else to show. Short waits show nothing, so the window does not flicker. */
@Composable
internal fun Opening() {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(250); long = true }
    Column(Modifier.fillMaxSize().testTag("opening"), Arrangement.Center, Alignment.CenterHorizontally) {
        if (!long) return@Column
        FolioSymbol(Modifier.size(50.dp, 56.dp), FolioColors.Sage)
        Text(stringResource(Res.string.opening_notes), Modifier.padding(top = 24.dp, bottom = 16.dp), style = type(15), color = FolioColors.Muted)
        LinearProgressIndicator(Modifier.width(120.dp))
    }
}

/** A ruled page somebody has begun to write on. */
@Composable
private fun Lines() {
    val rule = FolioColors.Hairline; val ink = FolioColors.Sage
    Canvas(Modifier.fillMaxSize()) {
        for (i in 2..8) drawLine(rule, Offset(0f, size.height * i / 9f), Offset(size.width, size.height * i / 9f), 1.dp.toPx())
        for ((row, words) in listOf(2 to listOf(.12f to .4f, .48f to .8f), 3 to listOf(.12f to .55f, .63f to .85f), 4 to listOf(.12f to .34f))) for ((from, to) in words) drawPath(Path().apply {
            val steps = 28
            for (i in 0..steps) {
                val x = size.width * (from + (to - from) * i / steps); val y = size.height * row / 9f - 3.5.dp.toPx() - 2.5.dp.toPx() * (sin(i * 1.5f) + .5f * sin(i * .6f + row))
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }, ink, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Thoughts joined on a canvas. */
@Composable
private fun Map() {
    val ink = FolioColors.Sage; val soft = FolioColors.AccentSoft
    Canvas(Modifier.fillMaxSize()) {
        val pen = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round); val w = size.width; val h = size.height
        val middle = Offset(w * .36f, h * .5f)
        for (end in listOf(Offset(w * .76f, h * .26f), Offset(w * .74f, h * .76f))) {
            drawPath(Path().apply { moveTo(middle.x, middle.y); cubicTo(w * .56f, middle.y, w * .52f, end.y, end.x, end.y) }, ink, style = pen)
            val box = Size(w * .24f, h * .24f); val at = end - Offset(box.width / 2, box.height / 2)
            drawRoundRect(soft, at, box, CornerRadius(4.dp.toPx())); drawRoundRect(ink, at, box, CornerRadius(4.dp.toPx()), pen)
        }
        drawCircle(soft, h * .2f, middle); drawCircle(ink, h * .2f, middle, style = pen)
    }
}

/** Below this the sidebar is a drawer. */
private val WIDE = 720.dp

@Composable
internal fun LibraryScreen(library: OpenLibrary, state: DesktopState, choose: Choose, onRemove: (() -> Unit)?) {
    val place = library.reachable(state.place)
    val search = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
        var drawer by remember { mutableStateOf(false) }
        LaunchedEffect(state.searching) { if (state.searching) { drawer = false; search.requestFocus(); state.searching = false } }
        LaunchedEffect(wide) { if (wide) drawer = false }
        Row(Modifier.fillMaxSize()) {
            if (wide) SideBar(library, place, state, choose, onRemove) { }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(start = if (wide) 32.dp else 8.dp, end = if (wide) 32.dp else 16.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!wide) BarButton(Lucide.Menu, stringResource(Res.string.folders), "folders") { drawer = true }
                    SearchField(state.query, { state.query = it }, Modifier.widthIn(max = 480.dp).weight(1f, false).focusRequester(search))
                    // The sidebar says it where there is one.
                    if (!wide && library.mirrored != null) ConnectionLabel(state.connection != null, Modifier.padding(start = 12.dp))
                }
                Shelf(library, place, state, choose, if (wide) 32.dp else 16.dp)
            }
        }
        UploadButton(wide, Modifier.align(Alignment.BottomEnd).padding(if (wide) 24.dp else 16.dp)) { state.chooseUploads() }
        if (!wide) Drawer(drawer, { drawer = false }) { SideBar(library, place, state, choose, onRemove) { drawer = false } }
    }
}

/** Room the notes and the corner cards leave for [UploadButton]. */
internal val UPLOAD_ROOM = 72.dp

/** The green + of the tablet's library, with its word where there is room: here all that can be added is a file. */
@Composable
private fun UploadButton(wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(Res.string.upload_button)
    Surface(onClick, modifier.height(56.dp).widthIn(min = 56.dp).testTag("upload").semantics { contentDescription = label }, shape = CircleShape, color = FolioColors.Sage, contentColor = FolioColors.OnAccent, shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = if (wide) 20.dp else 16.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            LucideGlyph(Lucide.Plus, Modifier.size(24.dp), FolioColors.OnAccent)
            if (wide) Text(label, Modifier.clearAndSetSemantics { }, style = type(15, FontWeight.SemiBold), color = FolioColors.OnAccent)
        }
    }
}

/** Slides [content] in over the window. Escape and a click beside it close it, and the keyboard stays in it meanwhile. */
@Composable
private fun Drawer(open: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val closing = stringResource(Res.string.close)
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(FolioColors.Desk.copy(alpha = .7f)).clickable(remember { MutableInteractionSource() }, null, onClick = onClose)
            .focusProperties { canFocus = false }.testTag("drawer-close").semantics { contentDescription = closing })
    }
    AnimatedVisibility(open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Box(Modifier.onPreviewKeyEvent { event -> (event.key == Key.Escape).also { if (it && event.type == KeyEventType.KeyDown) onClose() } }
            .focusProperties { onExit = { if (open) cancelFocusChange() } }.focusRequester(focus).focusGroup().focusable()) { content() }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(query, onQuery, modifier.fillMaxWidth().height(44.dp).testTag("search").onPreviewKeyEvent { event ->
        (event.key == Key.Escape && query.isNotEmpty()).also { if (it && event.type == KeyEventType.KeyDown) onQuery("") }
    }, singleLine = true, textStyle = type(15).copy(color = FolioColors.Ink), cursorBrush = SolidColor(FolioColors.Sage), interactionSource = source) { field ->
        Row(Modifier.fillMaxSize().background(FolioColors.Surface, shape).border(if (focused) 2.dp else 1.dp, if (focused) FolioColors.Sage else FolioColors.Line, shape).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            LucideGlyph(Lucide.Search, Modifier.size(18.dp), FolioColors.Muted)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                if (query.isEmpty()) Text(stringResource(Res.string.search), style = type(15), color = FolioColors.Muted, maxLines = 1)
                field()
            }
            if (query.isNotEmpty()) SmallButton(Lucide.X, stringResource(Res.string.clear_search), "clear-search") { onQuery("") }
        }
    }
}

/** The title, the filters and the notes of [place]. */
@Composable
private fun Shelf(library: OpenLibrary, place: Place, state: DesktopState, choose: Choose, side: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val shown = remember(library, place, state.query, state.kind, state.sort) { library.shelves(place, state.query, state.kind, state.sort) }
    // Something else to look at starts at its top; coming back from a note does not. Only asked for: scrollToItem would
    // compose the new rows inside this coroutine, where loading a string for the first time waits for itself.
    LaunchedEffect(state) { snapshotFlow { listOf(state.place, state.query, state.kind, state.sort, state.asList) }.drop(1).collect { state.scroll.requestScrollToItem(0) } }
    val room = maxWidth - side * 2
    val narrow = room < 560.dp
    val gap = if (narrow) 16.dp else 24.dp
    fun columns(least: Dp) = ((room + gap) / (least + gap)).toInt().coerceAtLeast(2)
    val live = state.connection?.live?.first
    fun actions(note: Notebook) = NoteActions({ state.show(note) }, if (state.pdf == null) { { choose.pdf(note, null) } } else null,
        if (note.pages.size > 1 && !note.infiniteCanvas) { { state.picking = note.id } } else null,
        note.folderId?.let { Place.Folder(it) }?.takeIf { it != place && library.reachable(it) == it }?.let { folder -> { state.go(folder) } })
    val menu = remember { MenuPlace() }
    LazyColumn(Modifier.fillMaxSize().rightClick(menu, PointerEventPass.Main).testTag("shelf"), state.scroll, PaddingValues(start = side, end = side, bottom = 24.dp + UPLOAD_ROOM)) {
        item("title") { Title(library, place, state, shown) }
        if (shown.empty) item("empty") { Empty(place, state, library) }
        if (shown.folders.isNotEmpty()) {
            heading("folders") { stringResource(Res.string.folders) }
            rows("folder", shown.folders, columns(196.dp), 12.dp, { it.id }) { folder, modifier -> FolderCard(folder, library.held(folder.id), modifier.takesFiles { state.dropped(it, folder.id) }, { state.chooseUploads(folder.id) }) { state.go(Place.Folder(folder.id)) } }
        }
        fun section(name: String, title: @Composable () -> String, notes: List<Notebook>) {
            if (notes.isEmpty()) return
            heading(name, title)
            if (state.asList) items(notes, { it.id }) { note ->
                NoteRow(note, library.clothOf(note), state.pictures, note.id == live, place, state.sort, narrow, actions(note))
                HorizontalDivider(color = FolioColors.Hairline)
            } else rows(name, notes, columns(if (narrow) 128.dp else 164.dp), gap, { it.id }) { note, modifier -> NoteCard(note, library.clothOf(note), state.pictures, note.id == live, place, state.sort, narrow, actions(note), modifier) }
        }
        section("notebooks", { stringResource(Res.string.kind_notebooks) }, shown.notebooks)
        section("canvases", { stringResource(Res.string.kind_canvases) }, shown.canvases)
    }
    menu.at?.let { at -> Box(Modifier.offset { at }) { PlaceMenu(menu, state) } }
}

/** What can be done with the place itself, where a right click lands beside everything. The tablet's notes are only read here, so no folder is made. */
@Composable
private fun PlaceMenu(menu: MenuPlace, state: DesktopState) = DropdownMenu(menu.open, { menu.open = false }) {
    MenuRow(menu, stringResource(Res.string.upload_here), Lucide.Upload, "place-upload") { state.chooseUploads() }
    if (state.place != Place.Recent) {
        HorizontalDivider(color = FolioColors.Hairline)
        Text(stringResource(Res.string.sort_by), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = type(13), color = FolioColors.Muted)
        for (sort in NoteSort.entries) MenuRow(menu, sortName(sort), Lucide.Check.takeIf { sort == state.sort }, "place-sort-${sort.name.lowercase()}") { state.sort = sort }
    }
    HorizontalDivider(color = FolioColors.Hairline)
    MenuRow(menu, stringResource(if (state.asList) Res.string.view_grid else Res.string.view_list), if (state.asList) Lucide.LayoutGrid else Lucide.List, "place-view") { state.asList = !state.asList }
}

private fun LazyListScope.heading(name: String, title: @Composable () -> String) = item("section-$name") {
    Text(title(), Modifier.padding(top = 28.dp, bottom = 12.dp).testTag("section-$name").semantics { heading() }, style = type(17, FontWeight.SemiBold))
}

/** [all] side by side in [columns] of the same width. A row is known by its number, so the list stays where it is when a note moves to the front. */
private fun <T> LazyListScope.rows(name: String, all: List<T>, columns: Int, gap: Dp, id: (T) -> String, card: @Composable (T, Modifier) -> Unit) {
    val rows = all.chunked(columns)
    items(rows.size, { "$name-$it" }) { at ->
        Row(Modifier.padding(bottom = gap), Arrangement.spacedBy(gap)) {
            for (each in rows[at]) key(id(each)) { card(each, Modifier.weight(1f)) }
            repeat(columns - rows[at].size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Title(library: OpenLibrary, place: Place, state: DesktopState, shown: Shelves) = Column(Modifier.padding(top = 12.dp)) {
    val path = (place as? Place.Folder)?.let { library.path(it.id) }.orEmpty()
    if (path.isNotEmpty()) FlowRow(Modifier.padding(bottom = 4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        val above = listOf<NoteFolder?>(null) + path.dropLast(1)
        for (folder in above) {
            Text(folder?.name ?: stringResource(Res.string.library), Modifier.pressable(RoundedCornerShape(4.dp)) { state.go(folder?.let { Place.Folder(it.id) } ?: Place.Library) }.testTag("path-${folder?.name.orEmpty()}").padding(vertical = 4.dp), style = type(13, FontWeight.Medium), color = FolioColors.Muted)
            if (folder != above.last()) LucideGlyph(Lucide.ChevronRight, Modifier.padding(horizontal = 6.dp).size(14.dp), FolioColors.Muted)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        path.lastOrNull()?.let { FolderArtwork(it.color, it.style, Modifier.padding(end = 12.dp).size(38.dp, 33.dp)) }
        val title = when (place) { Place.Library -> stringResource(Res.string.library); Place.Recent -> stringResource(Res.string.recent); Place.Favorites -> stringResource(Res.string.favorites); is Place.Folder -> path.last().name }
        Text(title, Modifier.weight(1f).testTag("place-title").semantics { heading() }, style = type(28, FontWeight.SemiBold, -.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        // What was opened last is always in that order.
        if (place != Place.Recent) SortButton(state)
        ViewButton(Lucide.LayoutGrid, stringResource(Res.string.view_grid), "view-grid", !state.asList) { state.asList = false }
        ViewButton(Lucide.List, stringResource(Res.string.view_list), "view-list", state.asList) { state.asList = true }
    }
    // The words stand on the line of the title, though each has room around it.
    FlowRow(Modifier.padding(top = 4.dp).offset(x = (-12).dp)) {
        for (kind in NoteKind.entries) KindTab(kind, shown.count(kind), kind == state.kind) { state.kind = kind }
    }
}

/** A filter in plain words over a line, as in the tablet's library. */
@Composable
private fun KindTab(kind: NoteKind, count: Int, chosen: Boolean, onClick: () -> Unit) {
    val label = stringResource(when (kind) { NoteKind.All -> Res.string.kind_all; NoteKind.Notebooks -> Res.string.kind_notebooks; NoteKind.Canvases -> Res.string.kind_canvases })
    val line = if (chosen) FolioColors.Sage else Color.Transparent
    Row(Modifier.height(44.dp).pressable(RoundedCornerShape(8.dp), Role.RadioButton, onClick).drawBehind {
        val edge = 12.dp.toPx(); val tall = 3.dp.toPx()
        drawRoundRect(line, Offset(edge, size.height - tall), Size(size.width - 2 * edge, tall * 2), CornerRadius(tall))
    }.semantics { selected = chosen }.testTag("filter-${kind.name.lowercase()}").padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(label, style = type(14, FontWeight.Medium), color = if (chosen) FolioColors.Sage else FolioColors.Muted)
        Text("$count", style = type(14), color = FolioColors.Muted)
    }
}

@Composable
private fun sortName(sort: NoteSort) = stringResource(when (sort) { NoteSort.Edited -> Res.string.sort_edited; NoteSort.Created -> Res.string.sort_created; NoteSort.Name -> Res.string.sort_name })

@Composable
private fun SortButton(state: DesktopState) = Box(Modifier.padding(end = 8.dp)) {
    var open by remember { mutableStateOf(false) }
    val name = sortName(state.sort); val label = "${stringResource(Res.string.sort_by)}: $name"
    Row(Modifier.height(36.dp).pressable(RoundedCornerShape(8.dp)) { open = true }.semantics { contentDescription = label }.testTag("sort").padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(name, style = type(14, FontWeight.Medium), maxLines = 1)
        LucideGlyph(Lucide.ChevronDown, Modifier.size(16.dp), FolioColors.Muted)
    }
    DropdownMenu(open, { open = false }) {
        Text(stringResource(Res.string.sort_by), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = type(13), color = FolioColors.Muted)
        for (sort in NoteSort.entries) DropdownMenuItem({ Text(sortName(sort), style = type(14)) }, { open = false; state.sort = sort }, Modifier.semantics { selected = sort == state.sort }.testTag("sort-${sort.name.lowercase()}"),
            trailingIcon = { if (sort == state.sort) LucideGlyph(Lucide.Check, Modifier.size(18.dp), FolioColors.Sage) })
    }
}

@Composable
private fun ViewButton(icon: ImageVector, label: String, tag: String, chosen: Boolean, onClick: () -> Unit) =
    Box(Modifier.size(36.dp).pressable(RoundedCornerShape(8.dp), Role.RadioButton, onClick).background(if (chosen) FolioColors.AccentSoft else FolioColors.Background).testTag(tag).semantics { contentDescription = label; selected = chosen }, Alignment.Center) {
        LucideGlyph(icon, Modifier.size(18.dp), if (chosen) FolioColors.Sage else FolioColors.Muted)
    }

/** Nothing to show: why, and what to do about it. */
@Composable
private fun Empty(place: Place, state: DesktopState, library: OpenLibrary) = Column(Modifier.padding(top = 56.dp).widthIn(max = 420.dp).testTag("empty")) {
    val filtered = state.query.isNotBlank() || state.kind != NoteKind.All
    if (!filtered && library.notebooks.isEmpty() && state.connection?.let { it.fraction < 1f } == true) {
        Text(stringResource(Res.string.link_getting), style = type(17, FontWeight.SemiBold)); return@Column
    }
    val (title, hint) = when {
        filtered -> Res.string.nothing_found to Res.string.nothing_found_hint
        place == Place.Recent -> Res.string.empty_recent to Res.string.empty_recent_hint
        place == Place.Favorites -> Res.string.empty_favorites to Res.string.empty_favorites_hint
        place is Place.Folder -> Res.string.empty_folder to Res.string.empty_folder_hint
        else -> Res.string.empty_library to Res.string.empty_library_hint
    }
    Text(stringResource(title), style = type(17, FontWeight.SemiBold))
    Text(stringResource(hint), Modifier.padding(top = 6.dp), style = type(15), color = FolioColors.Muted)
    if (filtered) OutlinedButton({ state.go(place) }, Modifier.padding(top = 16.dp).testTag("show-all"), colors = ButtonDefaults.outlinedButtonColors(contentColor = FolioColors.Ink)) { Text(stringResource(Res.string.show_all)) }
}

/** A small message in the corner that nothing waits for. */
@Composable
private fun CornerCard(tag: String, closing: String, onClose: (() -> Unit)?, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().testTag(tag), RoundedCornerShape(12.dp), FolioColors.Surface, FolioColors.Ink, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp)) { content() }
            if (onClose != null) BarButton(Lucide.X, closing, "$tag-close", onClose)
        }
    }
}

@Composable
internal fun PdfCard(state: DesktopState) {
    val work = state.pdf ?: return
    CornerCard("pdf-work", stringResource(Res.string.cancel), state::cancelPdf) {
        Text(stringResource(Res.string.pdf_making), style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator({ work.done / work.pages.toFloat() }, Modifier.padding(top = 8.dp).fillMaxWidth())
    }
}
