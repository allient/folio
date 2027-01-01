package com.allient.folio

import androidx.core.graphics.withTranslation
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


@Composable
/** [pageAspect]: the notebook's wide page shape ([Notebook.widePageAspect]); the page is fitted and centred in the box. */
internal fun NotebookPageThumbnail(page: NotebookPage, modifier: Modifier = Modifier, bordered: Boolean = true, pageAspect: Float? = null) {
    val filesDir = LocalContext.current.filesDir
    val imagePaths = page.images.map { it.path }
    var loadedImages by remember(imagePaths) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    DisposableEffect(imagePaths, filesDir) {
        val cancel = NotebookImageStore.preload(page.images, filesDir, maxPixels = 256 * 1024) { loadedImages = it }
        onDispose(cancel)
    }
    var box by remember { mutableStateOf(IntSize.Zero) }
    // A wide page keeps its shape inside the box: as wide as fits, centred on the grey desk.
    val (width, height) = pageIn(box, pageAspect)
    // Drawn once off the main thread (after its images loaded), then reused while the tile scrolls in and out of view.
    val imagesReady = imagePaths.isEmpty() || loadedImages.keys.containsAll(imagePaths)
    var drawn by remember { mutableStateOf<Triple<NotebookPage, IntArray, android.graphics.Bitmap>?>(null) }
    LaunchedEffect(page, width, height, imagesReady, loadedImages, filesDir) {
        if (width <= 0 || height <= 0) return@LaunchedEffect
        // An image that never loads must not leave the tile blank: draw without it after a moment.
        if (!imagesReady) kotlinx.coroutines.delay(1500)
        drawn = Triple(page, intArrayOf(width, height), ThumbnailCache.render(page, width, height, filesDir, loadedImages))
    }
    // Until the picture is ready the paper and its ruling show, in their own colours; ink never, as each stroke builds a mesh.
    val paper = remember(page) { page.copy(strokes = emptyList(), texts = emptyList(), images = emptyList(), blocks = emptyList()) }
    Canvas(modifier.background(if (pageAspect != null) FolioColors.Desk else if (page.template.startsWith("inf-")) FolioColors.Page else Color(PagePaper.argb(page.paperColor)))
        .then(if (bordered) Modifier.border(1.dp, ChromeLine) else Modifier).onSizeChanged { box = it }) {
        // By the size drawn at, never by [box]: that is known a frame late, and a blank frame at each folder opened was a white flash (issue #55).
        val (w, h) = pageIn(IntSize(size.width.toInt(), size.height.toInt()), pageAspect)
        if (w <= 0 || h <= 0) return@Canvas
        val left = (size.width.toInt() - w) / 2f; val top = (size.height.toInt() - h) / 2f
        val bitmap = ThumbnailCache.page(page, w, h) ?: drawn?.takeIf { it.first === page && it.second[0] == w && it.second[1] == h }?.third
        drawIntoCanvas { canvas ->
            if (bitmap != null) canvas.nativeCanvas.drawBitmap(bitmap, left, top, null)
            else canvas.nativeCanvas.withTranslation(left, top) { clipRect(0, 0, w, h); NotebookRenderer.drawPage(this, paper, w, h, allowImageDecode = false) }
        }
    }
}

/** The size of a page in [box]: all of it, or with [aspect] (a wide page) as wide as fits. */
private fun pageIn(box: IntSize, aspect: Float?): IntSize {
    if (box.width <= 0 || box.height <= 0) return IntSize.Zero
    val width = if (aspect != null) minOf(box.width, (box.height / aspect).toInt()).coerceAtLeast(1) else box.width
    return IntSize(width, if (aspect != null) (width * aspect).toInt().coerceAtLeast(1) else box.height)
}

@Composable
internal fun NotebookPageManager(
    notebook: Notebook,
    currentPageId: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    onPageAction: (pageId: String, action: String) -> Unit,
    onDeletePages: (Set<String>) -> Unit = {},
    onPagesColour: (Set<String>, String) -> Unit = { _, _ -> },
    onMovePage: (pageId: String, to: Int) -> Unit = { _, _ -> },
    /** Makes one PDF of the chosen pages, to save or, with share, to send. */
    onPdf: (pages: Set<String>, share: Boolean) -> Unit = { _, _ -> },
    /** Opens with the pages ready to be ticked. */
    startSelecting: Boolean = false,
) {
    var tab by remember { mutableIntStateOf(0) }
    var gridMode by remember { mutableStateOf(true) }
    var selecting by rememberSaveable { mutableStateOf(startSelecting) }
    var selectedIdList by rememberSaveable { mutableStateOf(listOf<String>()) }
    val pageIds = notebook.pages.map { it.id }.toSet()
    val selectedIds = selectedIdList.filter { it in pageIds }.toSet()
    var confirmDelete by remember { mutableStateOf(false) }
    // The pages whose paper colour is being chosen: one from its ⋯ menu, or every page selected.
    var colouringIds by remember { mutableStateOf<Set<String>?>(null) }
    // Colour is the manager's own action; the rest go to the editor.
    val pageAction: (String, String) -> Unit = { id, action -> if (action == "colour") colouringIds = setOf(id) else onPageAction(id, action) }
    fun toggle(id: String) { selectedIdList = if (id in selectedIds) selectedIds.minus(id).toList() else selectedIds.plus(id).toList() }
    fun startSelecting(id: String? = null) { selecting = true; selectedIdList = listOfNotNull(id) }
    fun stopSelecting() { selecting = false; selectedIdList = emptyList() }
    fun open(id: String) { if (selecting) toggle(id) else onSelect(id) }
    // Deleting every page is not allowed: a notebook keeps at least one page.
    val canDelete = selectedIds.isNotEmpty() && selectedIds.size < notebook.pages.size
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(pluralStringResource(R.plurals.panel_delete_pages, selectedIds.size, selectedIds.size)) },
        text = { Text(stringResource(R.string.panel_delete_pages_message)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDeletePages(selectedIds); stopSelecting() }, Modifier.testTag("pages-delete-confirm")) { Text(stringResource(R.string.tools_delete), color = FolioColors.Danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.tools_cancel)) } },
    )
    // The colour the chosen pages share (none when they differ), as the menu's current value.
    colouringIds?.let { chosen -> AlertDialog(
        onDismissRequest = { colouringIds = null },
        title = { Text(stringResource(R.string.editor_page_colour)) },
        text = {
            PaperColourSelect("pages-colour", stringResource(R.string.editor_page_colour),
                notebook.pages.filter { it.id in chosen }.map { it.paperColor }.distinct().singleOrNull().orEmpty()) { id -> colouringIds = null; onPagesColour(chosen, id) }
        },
        confirmButton = { TextButton(onClick = { colouringIds = null }) { Text(stringResource(R.string.tools_cancel)) } },
    ) }
    val deleteLabel = stringResource(R.string.tools_delete)
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    Column(Modifier.fillMaxSize().background(FolioColors.SurfaceRaised)) {
        if (selecting && tab == 0) Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            InkToolButton(InkIcon.Close, stringResource(R.string.panel_cancel_selection), ::stopSelecting, tag = "Cancel selection")
            Text(if (selectedIds.isEmpty()) stringResource(R.string.panel_select_pages) else pluralStringResource(R.plurals.panel_selected_count, selectedIds.size, selectedIds.size),
                Modifier.weight(1f).padding(start = 8.dp), fontSize = 18.sp, color = ChromeInk, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { selectedIdList = if (selectedIds.size == notebook.pages.size) emptyList() else notebook.pages.map { it.id } }) {
                Text(stringResource(if (selectedIds.size == notebook.pages.size) R.string.panel_clear else R.string.panel_select_all), color = FolioColors.SageText)
            }
            if (selectedIds.isNotEmpty()) {
                SelectedPagesPdf { share -> onPdf(selectedIds, share); stopSelecting() }
                InkToolButton(InkIcon.Fill, stringResource(R.string.editor_page_colour), { colouringIds = selectedIds }, tag = "Page colour")
            }
            if (selectedIds.isNotEmpty()) InkToolButton(InkIcon.Trash, stringResource(R.string.tools_delete), { confirmDelete = true }, Modifier.testTag("pages-delete-selected"), enabled = canDelete, tint = FolioColors.Danger)
        } else Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            InkToolButton(InkIcon.Back, stringResource(R.string.panel_back_to_notebook), onClose, tag = "Back to notebook")
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(stringResource(if (tab == 0) R.string.panel_pages else if (tab == 1) R.string.panel_outline else R.string.panel_tags), fontSize = 18.sp, color = ChromeInk, fontWeight = FontWeight.Medium)
                Text(pluralStringResource(R.plurals.panel_pages_title, notebook.pages.size, notebook.pages.size, notebook.title), fontSize = 11.sp, color = ChromeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tab == 0) {
                // One button that shows the other view, as in the library.
                InkToolButton(if (gridMode) InkIcon.ReaderTabList else InkIcon.PageGrid, stringResource(if (gridMode) R.string.panel_list else R.string.panel_grid),
                    { gridMode = !gridMode }, tag = if (gridMode) "List" else "Grid")
                if (notebook.pages.size > 1) TextButton(onClick = { startSelecting() }, Modifier.testTag("pages-select")) { Text(stringResource(R.string.panel_select), color = ChromeInk) }
                val addLabel = stringResource(R.string.panel_add_page)
                if (LocalConfiguration.current.screenWidthDp < 600) InkToolButton(InkIcon.Add, addLabel, onAdd, tag = "Add page")
                else Button(onClick = onAdd, shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    InkSymbol(InkIcon.Add, Modifier.size(17.dp), androidx.compose.material3.LocalContentColor.current); Text(addLabel, Modifier.padding(start = 6.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            listOf(R.string.panel_pages, R.string.panel_outline, R.string.panel_tags).map { stringResource(it) }.forEachIndexed { index, label ->
                Column(Modifier.weight(1f).clickable(role = Role.Tab) { tab = index }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, fontSize = 13.sp, color = if (tab == index) FolioColors.SageText else ChromeMuted, modifier = Modifier.padding(vertical = 10.dp))
                    Box(Modifier.fillMaxWidth().height(if (tab == index) 3.dp else 1.dp).background(if (tab == index) FolioColors.SageStrong else ChromeLine))
                }
            }
        }
        HorizontalDivider(color = ChromeLine)
        val reorder = remember { PageReorderState() }
        val shownPages = reorder.ordered(notebook.pages)
        val canReorder = !selecting && notebook.pages.size > 1
        val gridState = rememberLazyGridState()
        val listState = rememberLazyListState()
        val fastScroll = remember { FastScrollState() }
        when (tab) {
            // A gutter on the right keeps the fast-scroll handle clear of the cards' menus, and one as wide on the left keeps the pages centred; the handle sits outside the
            // reorder gesture, which only starts on a page's grip. The smaller minimum cell keeps phones at their three columns.
            0 -> Box(Modifier.weight(1f).fillMaxWidth().fastScrollDrag(fastScroll)) {
              if (gridMode) LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize()
                .pageReorder(reorder, notebook.pages.map { it.id }, gridState,
                    // Keeps the grid still when the first visible page is one of the two swapping.
                    { gridState.requestScrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) }, onMovePage), state = gridState,
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                gridItems(shownPages, key = { it.id }) { page ->
                    val index = shownPages.indexOfFirst { it.id == page.id }
                    ReorderablePage(reorder, page.id) {
                        PageManagerCard(page, index, page.id == currentPageId, { open(page.id) }, pageAction, notebook.widePageAspect,
                            checked = if (selecting) page.id in selectedIds else null, onLongPress = { if (!selecting) startSelecting(page.id) },
                            pageCount = shownPages.size,
                            grip = { modifier -> if (canReorder) PageGrip(reorder, page.id, stringResource(R.string.panel_drag_page, index + 1), "page-grip-${index + 1}", modifier) })
                    }
                }
            } else LazyColumn(Modifier.fillMaxSize()
                .pageReorder(reorder, notebook.pages.map { it.id }, listState,
                    { listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }, onMovePage), state = listState, contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(shownPages, key = { _, page -> page.id }) { index, page ->
                    ReorderablePage(reorder, page.id) {
                    val checked = selecting && page.id in selectedIds
                    val framed = if (selecting) checked else page.id == currentPageId
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = if (checked) FolioColors.AccentSoft else FolioColors.Surface),
                        border = androidx.compose.foundation.BorderStroke(if (framed) 2.dp else 1.dp, if (framed) FolioColors.SageStrong else ChromeLine),
                        modifier = Modifier.combinedClickable(onClick = { open(page.id) }, onLongClick = { if (!selecting) startSelecting(page.id) })) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (selecting) PageCheck(checked, Modifier.padding(end = 10.dp))
                            if (canReorder) PageGrip(reorder, page.id, stringResource(R.string.panel_drag_page, index + 1), "page-grip-${index + 1}")
                            NotebookPageThumbnail(page, Modifier.width(48.dp).aspectRatio(1f / pageHeightRatio(notebook.widePageAspect ?: 0f)).clip(RoundedCornerShape(6.dp)), pageAspect = notebook.widePageAspect)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(stringResource(if (page.id == currentPageId) R.string.panel_page_current else R.string.panel_page_number, index + 1), fontSize = 14.sp, color = ChromeInk, fontWeight = FontWeight.Medium)
                                if (page.outline.isNotBlank()) Text(page.outline, fontSize = 12.sp, color = ChromeMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(pluralStringResource(R.plurals.panel_strokes, page.strokes.size, page.strokes.size), fontSize = 11.sp, color = ChromeMuted)
                            }
                            if (!selecting) PageActions(index, notebook.pages.size) { action -> pageAction(page.id, action) }
                        }
                    }
                    }
                }
            }
              if (reorder.dragged == null) { if (gridMode) FastScrollHandle(fastScroll, gridState) else FastScrollHandle(fastScroll, listState) }
            }
            1 -> {
                val outlined = notebook.pages.mapIndexedNotNull { index, page -> if (page.outline.isNotBlank()) index to page else null }
                if (outlined.isEmpty()) Text(stringResource(R.string.panel_outline_empty), fontSize = 14.sp, color = ChromeMuted, modifier = Modifier.padding(24.dp))
                else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
                    itemsIndexed(outlined, key = { _, pair -> pair.second.id }) { _, pair ->
                        Column(Modifier.fillMaxWidth().clickable { onSelect(pair.second.id) }.padding(16.dp)) {
                            Text(pair.second.outline, fontSize = 15.sp, color = ChromeInk); Text(stringResource(R.string.panel_page_number, pair.first + 1), fontSize = 12.sp, color = ChromeMuted)
                        }; HorizontalDivider(color = ChromeLine)
                    }
                }
            }
            else -> {
                val tags = notebook.pages.flatMap { it.strokes.flatMap { stroke -> stroke.tags } }.distinct().sorted()
                if (tags.isEmpty()) Text(stringResource(R.string.panel_tags_empty), fontSize = 14.sp, color = ChromeMuted, modifier = Modifier.padding(24.dp))
                else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
                    itemsIndexed(tags, key = { _, tag -> tag }) { _, tag ->
                        val matches = notebook.pages.filter { page -> page.strokes.any { tag in it.tags } }
                        Column(Modifier.fillMaxWidth().clickable { matches.firstOrNull()?.let { onSelect(it.id) } }.padding(16.dp)) {
                            Text("# $tag", fontSize = 15.sp, color = ChromeInk); Text(pluralStringResource(R.plurals.panel_tag_pages, matches.size, matches.size), fontSize = 12.sp, color = ChromeMuted)
                        }; HorizontalDivider(color = ChromeLine)
                    }
                }
            }
        }
    }
}

/** Save or share the pages that are ticked as one PDF. */
@Composable
private fun SelectedPagesPdf(onPdf: (share: Boolean) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        InkToolButton(InkIcon.Share, stringResource(R.string.panel_pages_as_pdf), { menu = true }, tag = "Pages as PDF")
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.editor_save_pdf)) }, leadingIcon = { InkSymbol(InkIcon.Save) }, onClick = { menu = false; onPdf(false) }, modifier = Modifier.testTag("pages-save-pdf"))
            DropdownMenuItem(text = { Text(stringResource(R.string.editor_share_pdf)) }, leadingIcon = { InkSymbol(InkIcon.Share) }, onClick = { menu = false; onPdf(true) }, modifier = Modifier.testTag("pages-share-pdf"))
        }
    }
}

@Composable
private fun PageCheck(checked: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp).clip(CircleShape).background(if (checked) FolioColors.Sage else FolioColors.Surface).border(1.5.dp, if (checked) FolioColors.Sage else ChromeMuted, CircleShape),
        contentAlignment = Alignment.Center) { if (checked) InkSymbol(InkIcon.Saved, Modifier.size(16.dp), color = FolioColors.OnAccent) }
}

/** [checked] is null outside selection mode. */
@Composable
private fun PageManagerCard(page: NotebookPage, index: Int, selected: Boolean, onSelect: () -> Unit, onPageAction: (String, String) -> Unit,
    pageAspect: Float?, checked: Boolean? = null, onLongPress: () -> Unit = {}, pageCount: Int = 1,
    grip: @Composable (Modifier) -> Unit = {}) {
    var menu by remember(page.id) { mutableStateOf(false) }
    val highlighted = checked == true
    // While pages are chosen the frame means chosen, not open.
    val framed = checked ?: selected
    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = if (highlighted) FolioColors.AccentSoft else FolioColors.Surface),
        border = androidx.compose.foundation.BorderStroke(if (framed) 2.dp else 1.dp, if (framed) FolioColors.SageStrong else ChromeLine)) {
        Column(Modifier.combinedClickable(role = Role.Button, onClick = onSelect, onLongClick = onLongPress).padding(start = 7.dp, top = 7.dp, end = 7.dp).testTag("page-card-${index + 1}").semantics { this.selected = framed }) {
            Box {
                NotebookPageThumbnail(page, Modifier.fillMaxWidth().aspectRatio(1f / pageHeightRatio(pageAspect ?: 0f)).clip(RoundedCornerShape(8.dp)), pageAspect = pageAspect)
                if (checked != null) PageCheck(checked, Modifier.align(Alignment.TopEnd).padding(6.dp))
                grip(Modifier.align(Alignment.TopStart))
            }
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.panel_page_number, index + 1), Modifier.weight(1f).padding(start = 4.dp), fontSize = 13.sp, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (checked == null) Box {
                    InkToolButton(InkIcon.More, stringResource(R.string.panel_page_actions, index + 1), { menu = true }, buttonSize = 44.dp, tag = "Page ${index + 1} actions")
                    DropdownMenu(menu, { menu = false }) {
                        pageActions.forEach { (action, label) ->
                            DropdownMenuItem(text = { Text(stringResource(label)) }, enabled = pageActionEnabled(action, index, pageCount),
                                onClick = { menu = false; onPageAction(page.id, action) })
                        }
                    }
                }
            }
        }
    }
}

/** Page menu entries: the action ids go to the editor, the labels are resources. */
private val pageActions = listOf("outline" to R.string.panel_edit_outline, "insert-before" to R.string.panel_insert_before,
    "insert-after" to R.string.panel_insert_after, "duplicate" to R.string.panel_duplicate, "colour" to R.string.editor_page_colour,
    "move-up" to R.string.panel_move_earlier, "move-down" to R.string.panel_move_later, "delete" to R.string.tools_delete)

private fun pageActionEnabled(action: String, index: Int, pageCount: Int): Boolean = when (action) {
    "move-up" -> index > 0
    "move-down" -> index < pageCount - 1
    "delete" -> pageCount > 1
    else -> true
}

/** Layers are stored with English default names ("Layer 2"); those are shown translated, names the user typed as saved. */
@Composable
private fun layerLabel(name: String): String =
    Regex("^Layer (\\d+)$").matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()?.let { stringResource(R.string.panel_layer_default_name, it) }
        ?: StudyRounds.number(InkLayer(name = name))?.let { stringResource(R.string.rounds_number, it) } ?: name

@Composable
private fun PageActions(index: Int, pageCount: Int, onAction: (String) -> Unit) {
    var menu by remember(index) { mutableStateOf(false) }
    Box {
        InkToolButton(InkIcon.More, stringResource(R.string.panel_page_actions, index + 1), { menu = true }, buttonSize = 48.dp, tag = "Page ${index + 1} actions")
        DropdownMenu(menu, { menu = false }) {
            pageActions.forEach { (action, label) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, enabled = pageActionEnabled(action, index, pageCount), onClick = { menu = false; onAction(action) })
            }
        }
    }
}

@Composable
internal fun LayerControls(
    wholePage: NotebookPage,
    activeLayerId: String,
    onActiveLayer: (String) -> Unit,
    onPage: (NotebookPage) -> Unit,
    onChooseDestination: ((NotebookPage, String) -> Unit)? = null,
) {
    // What waits with folded notes is no layer of the person's.
    val page = StickyFold.listed(wholePage)
    val waiting = wholePage.layers - page.layers.toSet()
    fun onChange(changed: NotebookPage) = onPage(if (waiting.isEmpty()) changed else changed.copy(layers = changed.layers + waiting))
    var deleting by remember(page.id) { mutableStateOf<InkLayer?>(null) }
    var renaming by remember(page.id) { mutableStateOf<String?>(null) }
    var layerName by remember(page.id) { mutableStateOf("") }
    fun changeLayer(layer: InkLayer) {
        onChange(page.copy(layers = page.layers.map { if (it.id == layer.id) layer else it }))
        if (layer.id == activeLayerId && (!layer.visible || layer.locked)) {
            page.layers.firstOrNull { it.id != layer.id && it.visible && !it.locked }?.let { onActiveLayer(it.id) }
        }
    }
    fun moveLayer(layer: InkLayer, delta: Int) {
        val index = page.layers.indexOfFirst { it.id == layer.id }
        val destination = index + delta
        if (index < 0 || destination !in page.layers.indices) return
        val updated = page.layers.toMutableList()
        updated.removeAt(index); updated.add(destination, layer)
        onChange(page.copy(layers = updated))
    }
    // Drag-to-reorder: a grip on each row's left. The drag is tracked on this column, which stays put while rows swap
    // places: the lifted row follows the finger and takes the slot of the row under it. Drags starting elsewhere scroll.
    val reorderable = onChooseDestination == null && page.layers.size > 1
    val rowBounds = remember(page.id) { mutableStateMapOf<String, Pair<Float, Float>>() }
    var draggedId by remember(page.id) { mutableStateOf<String?>(null) }
    var dragY by remember(page.id) { mutableFloatStateOf(0f) }
    var grabOffset by remember(page.id) { mutableFloatStateOf(0f) }
    val currentLayers by rememberUpdatedState(page.layers)
    val currentMove by rememberUpdatedState({ id: String, delta: Int -> page.layers.firstOrNull { it.id == id }?.let { moveLayer(it, delta) }; Unit })
    val gripZone = with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.toPx() }
    fun layerAt(y: Float) = rowBounds.entries.firstOrNull { (_, b) -> y >= b.first && y < b.second }?.key
    Column(Modifier.fillMaxWidth().then(if (!reorderable) Modifier else Modifier.pointerInput(page.id) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val id = layerAt(down.position.y)
            if (down.position.x > gripZone || id == null) return@awaitEachGesture
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
            draggedId = id; dragY = start.position.y; grabOffset = start.position.y - (rowBounds[id]?.first ?: start.position.y)
            verticalDrag(start.id) { change ->
                change.consume(); dragY = change.position.y
                val target = layerAt(dragY) ?: return@verticalDrag
                if (target == id) return@verticalDrag
                val visual = currentLayers.asReversed().map { it.id }
                // Rows are shown top layer first, so moving up the list raises the layer.
                currentMove(id, if (visual.indexOf(target) < visual.indexOf(id)) 1 else -1)
            }
            draggedId = null
        }
    }), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (onChooseDestination == null) R.string.panel_layers else R.string.panel_move_to_layer), color = ChromeInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(if (onChooseDestination == null) R.string.panel_layers_count_draw else R.string.panel_layers_count_move, page.layers.size, MAX_NOTEBOOK_LAYERS), color = ChromeMuted, fontSize = 11.sp)
            }
            TextButton(enabled = page.layers.size < MAX_NOTEBOOK_LAYERS, onClick = {
                // Stored in English like the first layer; layerLabel translates it on screen.
                val layer = InkLayer(name = "Layer ${page.layers.size + 1}")
                val updated = page.copy(layers = page.layers + layer)
                onChange(updated); onActiveLayer(layer.id)
            }) { Text(stringResource(R.string.panel_add_layer), color = if (page.layers.size < MAX_NOTEBOOK_LAYERS) ChromeInk else ChromeMuted) }
        }
        page.layers.asReversed().forEach { layer -> key(layer.id) {
            var menu by remember(layer.id) { mutableStateOf(false) }
            val lifted = draggedId == layer.id
            val preview = page.copy(
                layers = listOf(layer.copy(visible = true, locked = false)),
                strokes = page.strokes.filter { it.layerId == layer.id },
                texts = page.texts.filter { it.layerId == layer.id },
                images = page.images.filter { it.layerId == layer.id },
            )
            Row(Modifier.fillMaxWidth()
                .onGloballyPositioned { at -> val top = at.positionInParent().y; rowBounds[layer.id] = top to top + at.size.height }
                .zIndex(if (lifted) 1f else 0f)
                .graphicsLayer {
                    if (lifted) { translationY = dragY - grabOffset - (rowBounds[layer.id]?.first ?: 0f); scaleX = 1.02f; scaleY = 1.02f; shadowElevation = 12.dp.toPx(); shape = RoundedCornerShape(16.dp); clip = false }
                }
                .clip(RoundedCornerShape(16.dp))
                .background(if (lifted) FolioColors.Surface else if (layer.id == activeLayerId) FolioColors.AccentSoft else FolioColors.SurfaceRaised)
                .border(if (layer.id == activeLayerId) 2.dp else 1.dp, if (layer.id == activeLayerId) FolioColors.SageStrong else ChromeLine, RoundedCornerShape(16.dp))
                .clickable(enabled = onChooseDestination == null || (layer.visible && !layer.locked)) {
                    if (onChooseDestination != null) onChooseDestination(wholePage, layer.id) else onActiveLayer(layer.id)
                }.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (reorderable) LayerGrip(stringResource(R.string.panel_drag_layer, layerLabel(layer.name)), lifted)
                NotebookPageThumbnail(preview, Modifier.width(42.dp).height(58.dp).clip(RoundedCornerShape(7.dp)))
                val name = layerLabel(layer.name)
                Column(Modifier.weight(1f)) {
                    Text(name, color = ChromeInk, fontSize = 14.sp, fontWeight = if (layer.id == activeLayerId) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(when {
                        layer.id == activeLayerId -> R.string.panel_layer_active
                        layer.locked -> R.string.panel_layer_locked
                        !layer.visible -> R.string.panel_layer_hidden
                        else -> R.string.panel_layer_tap
                    }), color = ChromeMuted, fontSize = 11.sp)
                }
                InkToolButton(if (layer.visible) InkIcon.Visibility else InkIcon.VisibilityOff,
                    stringResource(if (layer.visible) R.string.panel_hide_layer else R.string.panel_show_layer, name),
                    { changeLayer(layer.copy(visible = !layer.visible)) }, selected = !layer.visible, buttonSize = 40.dp,
                    tag = if (layer.visible) "Hide ${layer.name}" else "Show ${layer.name}")
                InkToolButton(if (layer.locked) InkIcon.Lock else InkIcon.LockOpen,
                    stringResource(if (layer.locked) R.string.panel_unlock_layer else R.string.panel_lock_layer, name),
                    { changeLayer(layer.copy(locked = !layer.locked)) }, selected = layer.locked, buttonSize = 40.dp,
                    tag = if (layer.locked) "Unlock ${layer.name}" else "Lock ${layer.name}")
                Box {
                    InkToolButton(InkIcon.More, stringResource(R.string.panel_layer_actions, name), { menu = true }, buttonSize = 36.dp, tag = "${layer.name} actions")
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_rename)) }, onClick = { menu = false; renaming = layer.id; layerName = name })
                        DropdownMenuItem(text = { Text(stringResource(R.string.panel_move_up)) }, enabled = page.layers.indexOf(layer) < page.layers.lastIndex, onClick = { menu = false; moveLayer(layer, 1) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.panel_move_down)) }, enabled = page.layers.indexOf(layer) > 0, onClick = { menu = false; moveLayer(layer, -1) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.panel_delete_layer)) }, enabled = page.layers.size > 1, onClick = { menu = false; deleting = layer })
                    }
                }
            }
            if (renaming == layer.id) {
                OutlinedTextField(layerName, { layerName = it }, label = { Text(stringResource(R.string.panel_layer_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.tools_cancel)) }
                    TextButton(enabled = layerName.isNotBlank(), onClick = { changeLayer(layer.copy(name = layerName.trim())); renaming = null }) { Text(stringResource(R.string.tools_rename)) }
                }
            }
        } }
    }
    deleting?.let { layer ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.panel_delete_layer_title, layerLabel(layer.name))) },
            text = { Text(stringResource(R.string.panel_delete_layer_message)) },
            confirmButton = { TextButton(onClick = {
                if (page.layers.size > 1) {
                    val remaining = page.layers.filterNot { it.id == layer.id }
                    onChange(page.copy(layers = remaining, strokes = page.strokes.filterNot { it.layerId == layer.id }, texts = page.texts.filterNot { it.layerId == layer.id }, images = page.images.filterNot { it.layerId == layer.id }))
                    if (activeLayerId == layer.id) onActiveLayer(remaining.last().id)
                }
                deleting = null
            }) { Text(stringResource(R.string.tools_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.tools_cancel)) } })
    }
}

/** Six dots on a layer row's left: drag them to reorder (the drag itself is handled by the layer list). */
@Composable
private fun LayerGrip(label: String, active: Boolean) {
    val dot = if (active) FolioColors.SageStrong else ChromeMuted
    androidx.compose.foundation.Canvas(Modifier.width(20.dp).height(40.dp).semantics { contentDescription = label }) {
        val r = 2.2.dp.toPx(); val gapX = 7.dp.toPx(); val gapY = 7.dp.toPx()
        val cx = size.width / 2f; val cy = size.height / 2f
        for (col in listOf(-.5f, .5f)) for (row in -1..1) drawCircle(dot, r, androidx.compose.ui.geometry.Offset(cx + col * gapX, cy + row * gapY))
    }
}

/** [pages] with the paper colour [id] ("white", "beige", "dark" or "#RRGGBB") on those whose ids are in [chosen]. */
internal fun pagesWithPaperColour(pages: List<NotebookPage>, chosen: Set<String>, id: String): List<NotebookPage> {
    val stored = PagePaper.stored(id)
    return pages.map { if (it.id in chosen) it.copy(paperColor = stored) else it }
}
