package com.allient.folio.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.LucideGlyph
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.PagePaper
import com.allient.folio.endlessPage
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.back
import com.allient.folio.desktop.resources.follow
import com.allient.folio.desktop.resources.full_screen
import com.allient.folio.desktop.resources.next_page
import com.allient.folio.desktop.resources.pdf_notebook
import com.allient.folio.desktop.resources.pdf_page
import com.allient.folio.desktop.resources.pdf_pages
import com.allient.folio.desktop.resources.previous_page
import com.allient.folio.desktop.resources.zoom_fit
import com.allient.folio.desktop.resources.zoom_in
import com.allient.folio.desktop.resources.zoom_out
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.FileDown
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.Maximize2
import com.composables.icons.lucide.Minimize2
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Rect

/** Width of a page at 100 %. */
private val PAGE_WIDTH = 800.dp
private const val STEP = 1.25f

/** The note is open on the tablet, on [page]. [on]: this window goes where the tablet goes. */
internal class Following(val on: Boolean, val page: String?, val turn: (Boolean) -> Unit)

/** What the bar offers besides the pages and the zoom. */
private class BarTools(val connected: Boolean?, val following: Following?, val onPdf: (List<Int>?) -> Unit, val onPickPages: () -> Unit, val fullScreen: Boolean, val onFullScreen: () -> Unit, val onBack: () -> Unit)

/** A notebook, read-only. [connected] says whether its tablet is there, null when it is not from one. [onPdf] saves it, or only the pages it is given; [onPickPages] asks which. */
@Composable
internal fun NotebookViewer(note: Notebook, pictures: PagePictures, connected: Boolean?, following: Following?, onPdf: (List<Int>?) -> Unit, onPickPages: () -> Unit, fullScreen: Boolean, onFullScreen: () -> Unit, onBack: () -> Unit) {
    val tools = BarTools(connected, following, onPdf, onPickPages, fullScreen, onFullScreen, onBack)
    if (note.infiniteCanvas) InfiniteViewer(note, pictures, tools) else PagesViewer(note, pictures, tools)
}

@Composable
private fun ViewerBar(note: Notebook, page: Int, zoom: Float, tools: BarTools, onZoom: (Float) -> Unit, onFit: () -> Unit, pages: @Composable () -> Unit = {}) {
    // Zooming stays on the keyboard and the wheel where the title needs the room.
    val narrow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 640.dp
    Row(Modifier.fillMaxWidth().height(52.dp).background(FolioColors.Surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(Lucide.ArrowLeft, stringResource(Res.string.back), "viewer-back", tools.onBack)
        Text(note.title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        tools.connected?.let { ConnectionLabel(it, Modifier.padding(end = 12.dp)) }
        tools.following?.let { FilterChip(it.on, { it.turn(!it.on) }, { Text(stringResource(Res.string.follow), maxLines = 1) }, Modifier.padding(end = 8.dp).testTag("follow")) }
        pages()
        if (!narrow) {
            BarButton(Lucide.ZoomOut, stringResource(Res.string.zoom_out), "zoom-out") { onZoom(1 / STEP) }
            Text("${(zoom * 100).roundToInt()}%", Modifier.testTag("zoom"), style = MaterialTheme.typography.labelLarge)
            BarButton(Lucide.ZoomIn, stringResource(Res.string.zoom_in), "zoom-in") { onZoom(STEP) }
        }
        BarButton(Lucide.Maximize, stringResource(Res.string.zoom_fit), "zoom-fit", onFit)
        Box {
            var open by remember { mutableStateOf(false) }
            BarButton(Lucide.FileDown, stringResource(Res.string.pdf_notebook), "pdf") { if (note.pages.size > 1) open = true else tools.onPdf(null) }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text(stringResource(Res.string.pdf_notebook)) }, { open = false; tools.onPdf(null) }, Modifier.testTag("pdf-notebook"))
                DropdownMenuItem({ Text(stringResource(Res.string.pdf_page)) }, { open = false; tools.onPdf(listOf(page)) }, Modifier.testTag("pdf-page"))
                DropdownMenuItem({ Text(stringResource(Res.string.pdf_pages)) }, { open = false; tools.onPickPages() }, Modifier.testTag("pdf-pages"))
            }
        }
        BarButton(if (tools.fullScreen) Lucide.Minimize2 else Lucide.Maximize2, stringResource(Res.string.full_screen), "full-screen", tools.onFullScreen)
    }
}

@Composable
internal fun BarButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, Modifier.testTag(tag).focusRing(source, CircleShape).semantics { contentDescription = label }, interactionSource = source) { LucideGlyph(icon, Modifier.size(20.dp), FolioColors.Ink) }
}

/** Keys every notebook answers to; [onKey] takes the rest. */
@Composable
private fun Modifier.viewerKeys(onBack: () -> Unit, onZoom: (Float) -> Unit, onFit: () -> Unit, onKey: (Key) -> Boolean): Modifier {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    return onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val command = event.isCtrlPressed || event.isMetaPressed
        when {
            event.key == Key.Escape -> { onBack(); true }
            command && (event.key == Key.Equals || event.key == Key.Plus || event.key == Key.NumPadAdd) -> { onZoom(STEP); true }
            command && (event.key == Key.Minus || event.key == Key.NumPadSubtract) -> { onZoom(1 / STEP); true }
            command && event.key == Key.Zero -> { onFit(); true }
            command -> false
            else -> onKey(event.key)
        }
    }.focusRequester(focus).focusable()
}

/** The wheel or trackpad with Ctrl (Command on a Mac) held: [onZoom] gets the factor and where the pointer is. */
private fun Modifier.wheelZoom(onScroll: () -> Unit = {}, onZoom: (Float, Offset) -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Scroll) continue
            if (!(event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed)) { onScroll(); continue }
            val change = event.changes.first()
            onZoom(exp(-change.scrollDelta.y * .08f), change.position)
            event.changes.forEach { it.consume() }
        }
    }
}

@Composable
private fun rememberPicture(page: NotebookPage, note: Notebook, pictures: PagePictures): Picture? {
    var picture by remember(page.id, pictures) { mutableStateOf(pictures.ready(page)) }
    val now by rememberUpdatedState(page)
    // A page that is being written on changes faster than it can be drawn: each drawing is finished and shows until the next.
    LaunchedEffect(page.id, pictures) { snapshotFlow { now }.collect { picture = pictures.picture(it, note.pageRatio) } }
    return picture
}

@Composable
private fun PagesViewer(note: Notebook, pictures: PagePictures, tools: BarTools) {
    val scope = rememberCoroutineScope()
    val list = remember(note.id) { LazyListState(note.pages.indexOfFirst { it.id == note.lastViewedPageId }.coerceAtLeast(0)) }
    val sideways = remember(note.id) { ScrollState(0) }
    // 0 follows the window until the person zooms.
    var chosen by remember(note.id) { mutableFloatStateOf(0f) }
    var held by remember(note.id) { mutableStateOf<Float?>(null) }
    var centring by remember(note.id) { mutableStateOf<Job?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioColors.Desk)) {
        val room = maxWidth
        val fit = ((room - 48.dp) / PAGE_WIDTH).coerceIn(.1f, 5f)
        val zoom = if (chosen > 0f) chosen else minOf(fit, 1f)
        val density = LocalDensity.current
        /** The page in the middle of the window; at the very end, the last one. */
        val current by remember(list) { derivedStateOf {
            val info = list.layoutInfo
            if (!list.canScrollForward && list.canScrollBackward) info.totalItemsCount - 1
            else info.visibleItemsInfo.lastOrNull { it.offset <= info.viewportSize.height / 2 }?.index ?: list.firstVisibleItemIndex
        } }
        fun zoomTo(next: Float) {
            val to = next.coerceIn(.1f, 5f); val ratio = to / zoom
            chosen = to
            val index = list.firstVisibleItemIndex; val offset = (list.firstVisibleItemScrollOffset * ratio).roundToInt()
            // The point of the page in the middle of the window stays there, held until the last of several quick steps is laid out.
            fun left(width: Dp) = with(density) { (maxOf(room, width + 48.dp) - width).toPx() / 2f }
            fun pixels(width: Dp) = with(density) { width.toPx() }
            val middle = held ?: ((sideways.value + pixels(room) / 2f - left(PAGE_WIDTH * zoom)) / pixels(PAGE_WIDTH * zoom)).also { held = it }
            centring?.cancel()
            centring = scope.launch {
                list.scrollToItem(index, offset)
                repeat(2) { withFrameNanos { } } // a wider page can be scrolled only once it is laid out
                sideways.scrollTo((left(PAGE_WIDTH * to) + middle * pixels(PAGE_WIDTH * to) - pixels(room) / 2f).roundToInt().coerceAtLeast(0))
                held = null
            }
        }
        val following = tools.following
        val livePage = note.pages.indexOfFirst { it.id == following?.page }
        LaunchedEffect(following?.on, livePage) { if (following?.on == true && livePage >= 0 && livePage != current) list.animateScrollToItem(livePage) }
        val latest by rememberUpdatedState(following)
        /** The person looks for themselves now. */
        fun byHand() { latest?.let { if (it.on) it.turn(false) } }
        fun turn(by: Int) { byHand(); scope.launch { list.animateScrollToItem((current + by).coerceIn(note.pages.indices)) } }
        val screen = with(density) { maxHeight.toPx() }
        Column(Modifier.fillMaxSize().viewerKeys(tools.onBack, { zoomTo(zoom * it) }, { zoomTo(fit) }) { key ->
            when (key) {
                Key.PageDown, Key.DirectionRight -> turn(1)
                Key.PageUp, Key.DirectionLeft -> turn(-1)
                Key.Spacebar -> scope.launch { list.scrollBy(screen * .8f) }
                Key.DirectionDown -> scope.launch { list.scrollBy(screen * .12f) }
                Key.DirectionUp -> scope.launch { list.scrollBy(-screen * .12f) }
                Key.MoveHome -> scope.launch { list.scrollToItem(0) }
                Key.MoveEnd -> scope.launch { list.scrollToItem(note.pages.lastIndex) }
                else -> return@viewerKeys false
            }
            byHand()
            true
        }) {
            ViewerBar(note, current, zoom, tools, { zoomTo(zoom * it) }, { zoomTo(fit) }) {
                BarButton(Lucide.ChevronUp, stringResource(Res.string.previous_page), "page-previous") { turn(-1) }
                Text("${current + 1} / ${note.pages.size}", Modifier.testTag("page-count"), style = MaterialTheme.typography.labelLarge)
                BarButton(Lucide.ChevronDown, stringResource(Res.string.next_page), "page-next") { turn(1) }
            }
            Box(Modifier.fillMaxSize().wheelZoom({ byHand() }) { factor, _ -> zoomTo(zoom * factor) }) {
                val width = PAGE_WIDTH * zoom
                Box(Modifier.fillMaxSize().horizontalScroll(sideways)) {
                    LazyColumn(Modifier.width(maxOf(room, width + 48.dp)).fillMaxHeight().testTag("pages"), list, PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        itemsIndexed(note.pages, key = { index, page -> "$index-${page.id}" }) { index, page -> PageSheet(note, page, pictures, width, "page-$index") }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight().pointerInput(Unit) { awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) byHand() } })
            }
        }
    }
}

@Composable
internal fun PageSheet(note: Notebook, page: NotebookPage, pictures: PagePictures, width: Dp, tag: String) {
    val picture = rememberPicture(page, note, pictures)
    Canvas(Modifier.size(width, width * note.pageRatio).clipToBounds().background(Color(PagePaper.argb(page.paperColor))).testTag(tag)) {
        if (picture == null) return@Canvas
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save(); native.scale(size.width / PAGE_UNITS, size.width / PAGE_UNITS); native.drawPicture(picture); native.restore()
        }
    }
}

/** Where the corner of a page of [size] pixels goes when it is moved [to]: in the middle while it is narrower than the window, else never past its edges. */
internal fun withinWindow(to: Offset, size: Size, window: Size, margin: Float) = Offset(
    if (size.width + 2 * margin <= window.width) (window.width - size.width) / 2f else to.x.coerceIn(window.width - size.width - margin, margin),
    to.y.coerceIn(minOf(margin, window.height - size.height - margin), margin))

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun InfiniteViewer(note: Notebook, pictures: PagePictures, tools: BarTools) {
    val page = note.pages.firstOrNull() ?: NotebookPage(template = "inf-dots:white:3")
    val picture = rememberPicture(page, note, pictures)
    val paper = remember { PagePainter(PageImages()) }
    val unit = with(LocalDensity.current) { PAGE_WIDTH.toPx() } / PAGE_UNITS // pixels of a page unit at 100 %
    var window by remember { mutableStateOf(Size.Zero) }
    var zoom by remember(note.id) { mutableFloatStateOf(0f) }
    var origin by remember(note.id) { mutableStateOf(Offset.Zero) } // where the canvas's own corner is in the window
    val endless = note.endlessPage != null
    val box = remember(page) { PagePictures.bounds(page, note.pageRatio) }
    val margin = with(LocalDensity.current) { 24.dp.toPx() }
    /** An endless page keeps its sides and its two ends in the window. */
    fun move(to: Offset) { origin = if (endless) withinWindow(to, Size(box.width * unit * zoom, box.height * unit * zoom), window, margin) else to }
    fun fit() {
        if (window == Size.Zero) return
        // Its width, from the top: all of a long page would be a thin strip.
        if (endless) { zoom = ((window.width - 2 * margin) / (box.width * unit)).coerceIn(.1f, 1f); return move(Offset(0f, margin)) }
        zoom = (minOf(window.width / box.width, window.height / box.height) * .94f / unit).coerceIn(.01f, 1f)
        origin = Offset(window.width / 2f - (box.left + box.width / 2f) * unit * zoom, window.height / 2f - (box.top + box.height / 2f) * unit * zoom)
    }
    fun zoomBy(factor: Float, at: Offset = Offset(window.width / 2f, window.height / 2f)) {
        val to = (zoom * factor).coerceIn(.01f, 5f)
        val next = at - (at - origin) * (to / zoom)
        zoom = to
        move(next)
    }
    LaunchedEffect(window == Size.Zero, note.id) { if (zoom == 0f) fit() }
    // What listens to the pointer stays while the page grows on the tablet.
    val latestMove by rememberUpdatedState<(Offset) -> Unit>(::move); val latestZoom by rememberUpdatedState<(Float, Offset) -> Unit>(::zoomBy)
    LaunchedEffect(window, box) { if (endless && zoom > 0f) move(origin) }
    Column(Modifier.fillMaxSize().viewerKeys(tools.onBack, { zoomBy(it) }, ::fit) { key ->
        val step = 80f
        val by = when (key) {
            Key.DirectionLeft -> Offset(step, 0f); Key.DirectionRight -> Offset(-step, 0f)
            Key.DirectionUp -> Offset(0f, step); Key.DirectionDown -> Offset(0f, -step)
            else -> if (!endless) return@viewerKeys false else when (key) {
                Key.PageDown, Key.Spacebar -> Offset(0f, -window.height * .8f); Key.PageUp -> Offset(0f, window.height * .8f)
                Key.MoveHome -> Offset(0f, 1e7f); Key.MoveEnd -> Offset(0f, -1e7f)
                else -> return@viewerKeys false
            }
        }
        move(origin + by)
        true
    }) {
        ViewerBar(note, 0, zoom, tools, { zoomBy(it) }, ::fit)
        Canvas(Modifier.fillMaxSize().clipToBounds().background(if (endless) FolioColors.Desk else Color.Transparent).testTag("infinite-canvas")
            .wheelZoom { factor, at -> latestZoom(factor, at) }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                if (event.type == PointerEventType.Scroll && !change.isConsumed) { latestMove(origin - change.scrollDelta * 40f); change.consume() }
            } } }
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); latestMove(origin + drag) } }) {
            if (window != size) window = size
            if (zoom == 0f) return@Canvas
            val scale = unit * zoom
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save(); native.translate(origin.x, origin.y); native.scale(scale, scale)
                if (endless) native.clipRect(box)
                paper.drawInfinitePaper(native, page.template, PAGE_UNITS, -origin.x / scale, -origin.y / scale, (size.width - origin.x) / scale, (size.height - origin.y) / scale, scale)
                // The clip in page units is what the recording's R-tree is asked for.
                native.clipRect(Rect(-origin.x / scale, -origin.y / scale, (size.width - origin.x) / scale, (size.height - origin.y) / scale))
                picture?.let { native.drawPicture(it) }
                native.restore()
            }
        }
    }
}
