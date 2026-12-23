package com.allient.folio.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.back
import com.allient.folio.desktop.resources.next_page
import com.allient.folio.desktop.resources.previous_page
import com.allient.folio.desktop.resources.zoom_fit
import com.allient.folio.desktop.resources.zoom_in
import com.allient.folio.desktop.resources.zoom_out
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.skia.Picture
import org.jetbrains.skia.Rect
import kotlin.math.exp
import kotlin.math.roundToInt

/** Width of a page at 100 %. */
private val PAGE_WIDTH = 800.dp
private const val STEP = 1.25f

/** A notebook, read-only. */
@Composable
internal fun NotebookViewer(note: Notebook, pictures: PagePictures, onBack: () -> Unit) {
    if (note.infiniteCanvas) InfiniteViewer(note, pictures, onBack) else PagesViewer(note, pictures, onBack)
}

@Composable
private fun ViewerBar(title: String, zoom: Float, onBack: () -> Unit, onZoom: (Float) -> Unit, onFit: () -> Unit, pages: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(52.dp).background(FolioColors.Surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(Lucide.ArrowLeft, stringResource(Res.string.back), "viewer-back", onBack)
        Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        pages()
        BarButton(Lucide.ZoomOut, stringResource(Res.string.zoom_out), "zoom-out") { onZoom(1 / STEP) }
        Text("${(zoom * 100).roundToInt()}%", Modifier.testTag("zoom"), style = MaterialTheme.typography.labelLarge)
        BarButton(Lucide.ZoomIn, stringResource(Res.string.zoom_in), "zoom-in") { onZoom(STEP) }
        BarButton(Lucide.Maximize, stringResource(Res.string.zoom_fit), "zoom-fit", onFit)
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.testTag(tag).semantics { contentDescription = label }) { LucideGlyph(icon, Modifier.size(20.dp), FolioColors.Ink) }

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
private fun Modifier.wheelZoom(onZoom: (Float, Offset) -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Scroll || !(event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed)) continue
            val change = event.changes.first()
            onZoom(exp(-change.scrollDelta.y * .08f), change.position)
            event.changes.forEach { it.consume() }
        }
    }
}

@Composable
private fun rememberPicture(page: NotebookPage, note: Notebook, pictures: PagePictures): Picture? {
    val picture by produceState(pictures.ready(page), page.id) { value = pictures.picture(page, note.pageRatio) }
    return picture
}

@Composable
private fun PagesViewer(note: Notebook, pictures: PagePictures, onBack: () -> Unit) {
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
        fun turn(by: Int) { scope.launch { list.animateScrollToItem((current + by).coerceIn(note.pages.indices)) } }
        val screen = with(density) { maxHeight.toPx() }
        Column(Modifier.fillMaxSize().viewerKeys(onBack, { zoomTo(zoom * it) }, { zoomTo(fit) }) { key ->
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
            true
        }) {
            ViewerBar(note.title, zoom, onBack, { zoomTo(zoom * it) }, { zoomTo(fit) }) {
                BarButton(Lucide.ChevronUp, stringResource(Res.string.previous_page), "page-previous") { turn(-1) }
                Text("${current + 1} / ${note.pages.size}", Modifier.testTag("page-count"), style = MaterialTheme.typography.labelLarge)
                BarButton(Lucide.ChevronDown, stringResource(Res.string.next_page), "page-next") { turn(1) }
            }
            Box(Modifier.fillMaxSize().wheelZoom { factor, _ -> zoomTo(zoom * factor) }) {
                val width = PAGE_WIDTH * zoom
                Box(Modifier.fillMaxSize().horizontalScroll(sideways)) {
                    LazyColumn(Modifier.width(maxOf(room, width + 48.dp)).fillMaxHeight().testTag("pages"), list, PaddingValues(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        itemsIndexed(note.pages, key = { index, page -> "$index-${page.id}" }) { index, page -> PageSheet(note, page, pictures, width, "page-$index") }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun PageSheet(note: Notebook, page: NotebookPage, pictures: PagePictures, width: Dp, tag: String) {
    val picture = rememberPicture(page, note, pictures)
    Canvas(Modifier.size(width, width * note.pageRatio).clipToBounds().background(Color(PagePaper.argb(page.paperColor))).testTag(tag)) {
        if (picture == null) return@Canvas
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save(); native.scale(size.width / PAGE_UNITS, size.width / PAGE_UNITS); native.drawPicture(picture); native.restore()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun InfiniteViewer(note: Notebook, pictures: PagePictures, onBack: () -> Unit) {
    val page = note.pages.firstOrNull() ?: NotebookPage(template = "inf-dots:white:3")
    val picture = rememberPicture(page, note, pictures)
    val paper = remember { PagePainter(PageImages()) }
    val unit = with(LocalDensity.current) { PAGE_WIDTH.toPx() } / PAGE_UNITS // pixels of a page unit at 100 %
    var window by remember { mutableStateOf(Size.Zero) }
    var zoom by remember(note.id) { mutableFloatStateOf(0f) }
    var origin by remember(note.id) { mutableStateOf(Offset.Zero) } // where the canvas's own corner is in the window
    fun fit() {
        if (window == Size.Zero) return
        val box = PagePictures.bounds(page, note.pageRatio)
        zoom = (minOf(window.width / box.width, window.height / box.height) * .94f / unit).coerceIn(.01f, 1f)
        origin = Offset(window.width / 2f - (box.left + box.width / 2f) * unit * zoom, window.height / 2f - (box.top + box.height / 2f) * unit * zoom)
    }
    fun zoomBy(factor: Float, at: Offset = Offset(window.width / 2f, window.height / 2f)) {
        val to = (zoom * factor).coerceIn(.01f, 5f)
        origin = at - (at - origin) * (to / zoom)
        zoom = to
    }
    LaunchedEffect(window == Size.Zero, note.id) { if (zoom == 0f) fit() }
    Column(Modifier.fillMaxSize().viewerKeys(onBack, { zoomBy(it) }, ::fit) { key ->
        val step = 80f
        origin += when (key) {
            Key.DirectionLeft -> Offset(step, 0f); Key.DirectionRight -> Offset(-step, 0f)
            Key.DirectionUp -> Offset(0f, step); Key.DirectionDown -> Offset(0f, -step)
            else -> return@viewerKeys false
        }
        true
    }) {
        ViewerBar(note.title, zoom, onBack, { zoomBy(it) }, ::fit)
        Canvas(Modifier.fillMaxSize().clipToBounds().testTag("infinite-canvas")
            .wheelZoom { factor, at -> zoomBy(factor, at) }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.first()
                if (event.type == PointerEventType.Scroll && !change.isConsumed) { origin -= change.scrollDelta * 40f; change.consume() }
            } } }
            .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); origin += drag } }) {
            if (window != size) window = size
            if (zoom == 0f) return@Canvas
            val scale = unit * zoom
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save(); native.translate(origin.x, origin.y); native.scale(scale, scale)
                paper.drawInfinitePaper(native, page.template, PAGE_UNITS, -origin.x / scale, -origin.y / scale, (size.width - origin.x) / scale, (size.height - origin.y) / scale, scale)
                // The clip in page units is what the recording's R-tree is asked for.
                native.clipRect(Rect(-origin.x / scale, -origin.y / scale, (size.width - origin.x) / scale, (size.height - origin.y) / scale))
                picture?.let { native.drawPicture(it) }
                native.restore()
            }
        }
    }
}
