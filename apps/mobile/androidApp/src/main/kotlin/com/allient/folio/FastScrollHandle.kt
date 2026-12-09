package com.allient.folio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** How long the handle stays after the pages moved or the edge was touched: long enough to reach for it. */
private const val HANDLE_VISIBLE_MS = 4000L
/** A finger this close to the right edge brings the handle back. */
private val HANDLE_EDGE = 36.dp
private val HANDLE_WIDTH = 64.dp
private val HANDLE_HEIGHT = 72.dp

/** First item on screen, how far into it, and how many items fit. */
private data class ScrollPlace(val first: Int, val within: Float, val visible: Float, val total: Int, val scrollable: Boolean)

/**
 * What a fast-scroll handle and its container share. The handle itself takes no touches: they are read by the container
 * ([fastScrollDrag]), so whatever it does not take goes on to the page underneath, a pen stroke included.
 */
internal class FastScrollState {
    var container: LayoutCoordinates? = null
    var track: LayoutCoordinates? = null
    /** The handle, only while it is on screen. */
    var thumb: LayoutCoordinates? = null
    var travel = 1
    var total = 0
    var scrollTo: (Int) -> Unit = {}
    var dragged by mutableStateOf<Float?>(null)
    var dragging: (Boolean) -> Unit = {}
    /** Counts the touches of the right edge, so the handle shows again each time. */
    var revealed by mutableIntStateOf(0)
        private set
    fun reveal() { revealed++ }
    /** The pen seen over this container, hovering or touching. */
    val pen = PenProximity()
}

/**
 * Drags the handle of [state] from the container that holds both it and the pages. With [stylusDrags] false (a pen or
 * eraser is writing) the pen is never taken. A finger is refused while the pen is on or near the screen, or when
 * [blocked] says so, and a drag in progress ends when the pen shows up.
 */
internal fun Modifier.fastScrollDrag(
    state: FastScrollState, stylusDrags: Boolean = true, blocked: (time: Long) -> Boolean = { false },
    /** With pages that must still get a pen landing beside this finger: takes it from them without consuming it. */
    take: (() -> Unit)? = null,
): Modifier = composed {
    val currentTake by rememberUpdatedState(take)
    val currentStylus by rememberUpdatedState(stylusDrags)
    val currentBlocked by rememberUpdatedState(blocked)
    onGloballyPositioned { state.container = it }.pointerInput(state) {
        var penDown = false
        fun isPen(change: PointerInputChange) = change.type == PointerType.Stylus || change.type == PointerType.Eraser
        coroutineScope {
            // Watches the pen, hover included, without taking anything.
            launch {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.filter(::isPen).forEach {
                            penDown = it.pressed
                            if (it.pressed || it.previousPressed) state.pen.touched(it.uptimeMillis)
                            else if (event.type == PointerEventType.Enter || event.type == PointerEventType.Move) state.pen.hovered(it.uptimeMillis)
                        }
                    }
                }
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // Looking for the handle: a finger at the right edge shows it, wherever the book is. Nothing is taken.
                state.container?.takeIf { it.isAttached }?.let { container ->
                    if (down.type == PointerType.Touch && down.position.x > container.size.width - HANDLE_EDGE.toPx()) state.reveal()
                }
                fun palm(time: Long) = penDown || state.pen.near(time) || currentBlocked(time)
                fun local(of: LayoutCoordinates?, at: Offset): Offset? {
                    val from = state.container?.takeIf { it.isAttached } ?: return null
                    return of?.takeIf { it.isAttached }?.localPositionOf(from, at)
                }
                val thumb = state.thumb?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val onThumb = local(thumb, down.position) ?: return@awaitEachGesture
                if (onThumb.x !in 0f..thumb.size.width.toFloat() || onThumb.y !in 0f..thumb.size.height.toFloat()) return@awaitEachGesture
                val pen = isPen(down)
                if (pen && !currentStylus) return@awaitEachGesture
                if (down.type == PointerType.Touch && palm(down.uptimeMillis)) return@awaitEachGesture
                fun claim(change: PointerInputChange) { currentTake?.invoke() ?: change.consume() }
                claim(down)
                val startY = local(state.track, down.position)?.y ?: return@awaitEachGesture
                var target = -1
                var moving = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) { claim(change); break }
                        if (down.type == PointerType.Touch && (event.changes.any(::isPen) || palm(change.uptimeMillis))) break
                        val y = local(state.track, change.position)?.y ?: break
                        claim(change)
                        if (!moving && abs(y - startY) > viewConfiguration.touchSlop) { moving = true; state.dragging(true) }
                        if (!moving) continue
                        // [onThumb] is where on the handle it was taken: that point stays under the finger.
                        val next = ((y - onThumb.y) / state.travel).coerceIn(0f, 1f)
                        state.dragged = next
                        val index = fastScrollIndex(next, state.total)
                        if (index != target) { target = index; state.scrollTo(index) }
                    }
                } finally {
                    if (moving) { state.dragged = null; state.dragging(false) }
                }
            }
        }
    }
}

/** The fast-scroll handle of a continuous page list: drag it to jump through a long document. */
@Composable
internal fun FastScrollHandle(state: FastScrollState, list: LazyListState, modifier: Modifier = Modifier, onDragging: (Boolean) -> Unit = {}) {
    FastScrollHandle(state, list, {
        val info = list.layoutInfo
        val shown = info.visibleItemsInfo
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val size = shown.map { it.size + info.mainAxisItemSpacing }.average().toFloat()
        ScrollPlace(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset / (shown.firstOrNull()?.size?.coerceAtLeast(1) ?: 1).toFloat(),
            if (size > 0f) viewport / size else 1f, info.totalItemsCount, list.canScrollForward || list.canScrollBackward)
    }, { list.requestScrollToItem(it) }, modifier, onDragging)
}

/** The same handle for the page manager's grid, where several pages share a row. */
@Composable
internal fun FastScrollHandle(state: FastScrollState, grid: LazyGridState, modifier: Modifier = Modifier) {
    FastScrollHandle(state, grid, {
        val info = grid.layoutInfo
        val shown = info.visibleItemsInfo
        val columns = shown.count { it.offset.y == shown.first().offset.y }.coerceAtLeast(1)
        val height = shown.firstOrNull()?.size?.height?.plus(info.mainAxisItemSpacing) ?: 0
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        ScrollPlace(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset / height.coerceAtLeast(1).toFloat() * columns,
            if (height > 0) viewport / height * columns else 1f, info.totalItemsCount, grid.canScrollForward || grid.canScrollBackward)
    }, { grid.requestScrollToItem(it) }, modifier, {})
}

/** Shows after the list moves and fades when idle; while faded it is not there at all. */
@Composable
private fun FastScrollHandle(
    state: FastScrollState, key: Any, read: () -> ScrollPlace, scrollTo: (Int) -> Unit, modifier: Modifier, onDragging: (Boolean) -> Unit,
) {
    val currentRead by rememberUpdatedState(read)
    val place by remember(key) { derivedStateOf { currentRead() } }
    var recent by remember(key) { mutableStateOf(false) }
    val drag = state.dragged
    SideEffect { state.scrollTo = scrollTo; state.dragging = onDragging; state.total = place.total }
    LaunchedEffect(key) {
        // Position, not "is scrolling": pages are also moved by the pen canvas and by page jumps.
        snapshotFlow { Triple(currentRead().first, currentRead().within, state.revealed) }.collectLatest { recent = true; delay(HANDLE_VISIBLE_MS); recent = false }
    }
    DisposableEffect(key) { onDispose { state.dragged = null; onDragging(false) } }
    val label = stringResource(R.string.tools_fast_scroll)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val travel = (constraints.maxHeight - with(LocalDensity.current) { HANDLE_HEIGHT.roundToPx() }).coerceAtLeast(1)
        SideEffect { state.travel = travel }
        Box(Modifier.fillMaxSize().onGloballyPositioned { state.track = it })
        val fraction = drag ?: fastScrollFraction(place.first, place.within, place.visible, place.total)
        val top = (fraction * travel).roundToInt()
        AnimatedVisibility((recent || drag != null) && place.scrollable && place.total > 3,
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, top) }, enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (drag != null) Surface(Modifier.padding(end = 4.dp).testTag("fast-scroll-label"), shape = RoundedCornerShape(10.dp), color = Color(0xFF1E2B28), shadowElevation = 3.dp) {
                    Text("${fastScrollIndex(fraction, place.total) + 1} / ${place.total}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White, fontSize = 14.sp, maxLines = 1)
                }
                DisposableEffect(Unit) { onDispose { state.thumb = null } }
                Box(Modifier.size(HANDLE_WIDTH, HANDLE_HEIGHT).testTag("fast-scroll").semantics { contentDescription = label }.systemGestureExclusion()
                    .onGloballyPositioned { state.thumb = it }, contentAlignment = Alignment.CenterEnd) {
                    Column(Modifier.padding(end = 4.dp).size(26.dp, 56.dp).clip(RoundedCornerShape(13.dp)).background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .55f), RoundedCornerShape(13.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                        repeat(3) { Box(Modifier.size(10.dp, 2.dp).background(MaterialTheme.colorScheme.primary)) }
                    }
                }
            }
        }
    }
}
