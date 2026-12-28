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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import kotlinx.coroutines.flow.drop
import kotlin.math.roundToInt

/** Where this element is on the screen, given a view of its window (windows can start below the status bar). */
internal fun LayoutCoordinates.onScreen(view: android.view.View): Offset {
    val screen = IntArray(2); val window = IntArray(2)
    view.getLocationOnScreen(screen); view.getLocationInWindow(window)
    return localToWindow(Offset.Zero) + Offset((screen[0] - window[0]).toFloat(), (screen[1] - window[1]).toFloat())
}

/** The handle's size on screen: a wide, tall target (what is grabbed) around a slimmer thumb (what is seen). */
internal object FastScrollMetrics {
    val touchWidth = 64.dp
    val touchHeight = 80.dp
    val thumbWidth = 28.dp
    val thumbHeight = 56.dp
    /** A touch this close to the right edge brings the handle up even if the list is still. */
    val edgeStrip = 36.dp
    /** How long it stays after the list stopped: long enough to grab it, short enough that it is not on screen while reading. */
    const val DEFAULT_IDLE_MILLIS = 1500L
    /** Tests lengthen it so the handle stays while they look for it. */
    var idleMillis = DEFAULT_IDLE_MILLIS
    /** The brand ink: it stands out on white and on dark pages alike, which a theme colour cannot promise. */
    val thumbColor = FolioColors.ScrollHandle
}

/** First item on screen, how far into it, and how many items fit. */
private data class ScrollPlace(val first: Int, val within: Float, val visible: Float, val total: Int, val scrollable: Boolean, val moving: Boolean = false)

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
    var scrollTo: (Int, Float) -> Unit = { _, _ -> }
    /** How many items fit on screen, to map the handle to a position. */
    var visible = 1f
    var dragged by mutableStateOf<Float?>(null)
    var dragging: (Boolean) -> Unit = {}
    /** A finger is on the handle (even before it moves): the handle stays then. */
    var held by mutableStateOf(false)
    /** The view of the window the handle is drawn in, to relate it to another window's coordinates. */
    var view: android.view.View? = null
    /** Brings the handle up for a moment, as when the list scrolls: a touch in the edge strip does it. */
    var reveal: () -> Unit = {}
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
                fun palm(time: Long) = penDown || state.pen.near(time) || currentBlocked(time)
                fun local(of: LayoutCoordinates?, at: Offset): Offset? {
                    val from = state.container?.takeIf { it.isAttached } ?: return null
                    return of?.takeIf { it.isAttached }?.localPositionOf(from, at)
                }
                val pen = isPen(down)
                // A finger in the edge strip brings the handle up, even when the list has not moved.
                if (down.type == PointerType.Touch && !palm(down.uptimeMillis)) {
                    val width = state.container?.size?.width ?: 0
                    if (width > 0 && down.position.x >= width - FastScrollMetrics.edgeStrip.toPx()) state.reveal()
                }
                val thumb = state.thumb?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val onThumb = local(thumb, down.position) ?: return@awaitEachGesture
                if (onThumb.x !in 0f..thumb.size.width.toFloat() || onThumb.y !in 0f..thumb.size.height.toFloat()) return@awaitEachGesture
                if (pen && !currentStylus) return@awaitEachGesture
                // The wide grab area is for fingers: a pen only takes hold of the thumb that is drawn.
                if (pen && onThumb.x < thumb.size.width - (FastScrollMetrics.thumbWidth + 6.dp).toPx()) return@awaitEachGesture
                if (down.type == PointerType.Touch && palm(down.uptimeMillis)) return@awaitEachGesture
                dragThumb(state, down, onThumb, { local(state.track, it)?.y }, { down.type == PointerType.Touch && palm(it) }, ::isPen) { change -> currentTake?.invoke() ?: change.consume() }
            }
        }
    }
}

/**
 * Follows [down] (taken on the handle at [onThumb]) moving the handle and so the list, until it lifts. [trackY] maps a position
 * of the pointer to a height on the handle's track, [refused] ends the drag (a palm), [claim] takes the pointer from the pages.
 * Shared by the container and by a window above it (the reader's controls), which cannot let the touch through.
 */
internal suspend fun AwaitPointerEventScope.dragThumb(
    state: FastScrollState, down: PointerInputChange, onThumb: Offset, trackY: (Offset) -> Float?,
    refused: (time: Long) -> Boolean, isPen: (PointerInputChange) -> Boolean, claim: (PointerInputChange) -> Unit,
) {
    claim(down)
    state.held = true
    val startY = trackY(down.position) ?: run { state.held = false; return }
    var target = -1
    var moving = false
    try {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) { claim(change); break }
            if (down.type == PointerType.Touch && (event.changes.any(isPen) || refused(change.uptimeMillis))) break
            val y = trackY(change.position) ?: break
            claim(change)
            if (!moving && abs(y - startY) > viewConfiguration.touchSlop) { moving = true; state.dragging(true) }
            if (!moving) continue
            // [onThumb] is where on the handle it was taken: that point stays under the finger.
            val next = ((y - onThumb.y) / state.travel).coerceIn(0f, 1f)
            state.dragged = next
            val position = fastScrollPosition(next, state.visible, state.total)
            // Many small steps, not whole items: the list follows the finger by a fraction of a page.
            val step = (position.index * 1000 + (position.within * 1000).toInt())
            if (step != target) { target = step; state.scrollTo(position.index, position.within) }
        }
    } finally {
        state.held = false
        if (moving) { state.dragged = null; state.dragging(false) }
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
            if (size > 0f) viewport / size else 1f, info.totalItemsCount, list.canScrollForward || list.canScrollBackward, list.isScrollInProgress)
    }, { index, within ->
        // The offset is in pixels: a part of the size of an item on screen (pages share one size).
        val itemSize = list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
        list.requestScrollToItem(index, (within * itemSize).toInt())
    }, modifier, onDragging)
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
            if (height > 0) viewport / height * columns else 1f, info.totalItemsCount, grid.canScrollForward || grid.canScrollBackward, grid.isScrollInProgress)
    }, { index, within ->
        val itemSize = grid.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
        grid.requestScrollToItem(index, (within * itemSize).toInt())
    }, modifier, {})
}

/** Shows when the list moves or the edge is touched, stays while a finger is on it or the list still moves, and fades when idle; while faded it is not there at all. */
@Composable
private fun FastScrollHandle(
    state: FastScrollState, key: Any, read: () -> ScrollPlace, scrollTo: (Int, Float) -> Unit, modifier: Modifier, onDragging: (Boolean) -> Unit,
) {
    val currentRead by rememberUpdatedState(read)
    val place by remember(key) { derivedStateOf { currentRead() } }
    var recent by remember(key) { mutableStateOf(false) }
    // Bumped by a touch at the edge: the timer starts over even though the list did not move.
    var revealed by remember(key) { mutableIntStateOf(0) }
    val drag = state.dragged
    SideEffect { state.scrollTo = scrollTo; state.dragging = onDragging; state.total = place.total; state.visible = place.visible; state.reveal = { revealed++ } }
    LaunchedEffect(key) {
        // Position, not "is scrolling": pages are also moved by the pen canvas and by page jumps. A touch at the edge counts too,
        // and while a fling or a finger still moves the list the position keeps changing, so the timer keeps starting over.
        // The first value is only where the list is when it opens: the handle shows when something moves, not on arrival.
        snapshotFlow { currentRead().let { Triple(it.first, it.within, it.moving) } to revealed }.drop(1).collectLatest { recent = true; delay(FastScrollMetrics.idleMillis); recent = false }
    }
    DisposableEffect(key) { onDispose { state.dragged = null; state.held = false; onDragging(false) } }
    val label = stringResource(R.string.tools_fast_scroll)
    val hostView = androidx.compose.ui.platform.LocalView.current
    SideEffect { state.view = hostView }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val travel = (constraints.maxHeight - with(LocalDensity.current) { FastScrollMetrics.touchHeight.roundToPx() }).coerceAtLeast(1)
        SideEffect { state.travel = travel }
        Box(Modifier.fillMaxSize().onGloballyPositioned { state.track = it })
        val fraction = drag ?: fastScrollFraction(place.first, place.within, place.visible, place.total)
        val top = (fraction * travel).roundToInt()
        AnimatedVisibility((recent || drag != null || state.held || place.moving) && place.scrollable && place.total > 1,
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, top) }, enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (drag != null) Surface(Modifier.padding(end = 4.dp).testTag("fast-scroll-label"), shape = RoundedCornerShape(10.dp), color = FolioColors.ScrollHandle, shadowElevation = 3.dp) {
                    Text("${fastScrollIndex(fraction, place.total) + 1} / ${place.total}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = FolioColors.Knob, fontSize = 14.sp, maxLines = 1)
                }
                DisposableEffect(Unit) { onDispose { state.thumb = null } }
                // What is grabbed is wider and taller than what is seen, and reaches inward from the edge.
                Box(Modifier.size(FastScrollMetrics.touchWidth, FastScrollMetrics.touchHeight).testTag("fast-scroll").semantics { contentDescription = label }.systemGestureExclusion()
                    .onGloballyPositioned { state.thumb = it }, contentAlignment = Alignment.CenterEnd) {
                    // Not a Surface: it takes the touches that land on it, and a pen on the handle must reach the page.
                    val thumbShape = RoundedCornerShape(14.dp)
                    Box(Modifier.padding(end = 6.dp).size(FastScrollMetrics.thumbWidth, FastScrollMetrics.thumbHeight).shadow(8.dp, thumbShape).clip(thumbShape)
                        // A fixed dark fill with a white edge, whatever the accent colour: a white handle vanished on a white PDF
                        // page, and a pale accent did the same.
                        .background(FastScrollMetrics.thumbColor).border(2.dp, FolioColors.Knob, thumbShape)) {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                            repeat(3) { Box(Modifier.size(14.dp, 2.5.dp).background(FolioColors.Knob, RoundedCornerShape(2.dp))) }
                        }
                    }
                }
            }
        }
    }
}
