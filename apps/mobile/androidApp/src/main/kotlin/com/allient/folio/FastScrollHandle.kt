package com.allient.folio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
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

/** First item on screen, how far into it, and how many items fit. */
private data class ScrollPlace(val first: Int, val within: Float, val visible: Float, val total: Int, val scrollable: Boolean)

/** The fast-scroll handle of a continuous page list: drag it to jump through a long document. */
@Composable
internal fun FastScrollHandle(list: LazyListState, modifier: Modifier = Modifier, blocked: (PointerInputChange) -> Boolean = { false }, onDragging: (Boolean) -> Unit = {}) {
    FastScrollHandle(list, {
        val info = list.layoutInfo
        val shown = info.visibleItemsInfo
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val size = shown.map { it.size + info.mainAxisItemSpacing }.average().toFloat()
        ScrollPlace(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset / (shown.firstOrNull()?.size?.coerceAtLeast(1) ?: 1).toFloat(),
            if (size > 0f) viewport / size else 1f, info.totalItemsCount, list.canScrollForward || list.canScrollBackward)
    }, { list.requestScrollToItem(it) }, modifier, blocked, onDragging)
}

/** The same handle for the page manager's grid, where several pages share a row. */
@Composable
internal fun FastScrollHandle(grid: LazyGridState, modifier: Modifier = Modifier) {
    FastScrollHandle(grid, {
        val info = grid.layoutInfo
        val shown = info.visibleItemsInfo
        val columns = shown.count { it.offset.y == shown.first().offset.y }.coerceAtLeast(1)
        val height = shown.firstOrNull()?.size?.height?.plus(info.mainAxisItemSpacing) ?: 0
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        ScrollPlace(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset / height.coerceAtLeast(1).toFloat() * columns,
            if (height > 0) viewport / height * columns else 1f, info.totalItemsCount, grid.canScrollForward || grid.canScrollBackward)
    }, { grid.requestScrollToItem(it) }, modifier, { false }, {})
}

/**
 * Shows after the list moves and fades when idle; while faded it is not there at all, and only the handle itself ever
 * takes a touch, so writing and resting hands elsewhere are left alone. [blocked] refuses a touch (a palm).
 */
@Composable
private fun FastScrollHandle(
    key: Any, read: () -> ScrollPlace, scrollTo: (Int) -> Unit, modifier: Modifier,
    blocked: (PointerInputChange) -> Boolean, onDragging: (Boolean) -> Unit,
) {
    val currentRead by rememberUpdatedState(read)
    val currentScroll by rememberUpdatedState(scrollTo)
    val currentBlocked by rememberUpdatedState(blocked)
    val currentDragging by rememberUpdatedState(onDragging)
    val place by remember(key) { derivedStateOf { currentRead() } }
    var recent by remember(key) { mutableStateOf(false) }
    var drag by remember(key) { mutableStateOf<Float?>(null) }
    LaunchedEffect(key) {
        // Position, not "is scrolling": pages are also moved by the pen canvas and by page jumps.
        snapshotFlow { currentRead().let { it.first to it.within } }.collectLatest { recent = true; delay(1500); recent = false }
    }
    DisposableEffect(key) { onDispose { currentDragging(false) } }
    val label = stringResource(R.string.tools_fast_scroll)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val track = (constraints.maxHeight - with(LocalDensity.current) { 48.dp.roundToPx() }).coerceAtLeast(1)
        val trackBox = remember { arrayOfNulls<LayoutCoordinates>(1) }
        Box(Modifier.fillMaxSize().onGloballyPositioned { trackBox[0] = it })
        val fraction = drag ?: fastScrollFraction(place.first, place.within, place.visible, place.total)
        val top = (fraction * track).roundToInt()
        val currentTop by rememberUpdatedState(top)
        AnimatedVisibility((recent || drag != null) && place.scrollable && place.total > 3,
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, top) }, enter = fadeIn(), exit = fadeOut()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (drag != null) Surface(Modifier.padding(end = 4.dp).testTag("fast-scroll-label"), shape = RoundedCornerShape(10.dp), color = Color(0xFF1E2B28), shadowElevation = 3.dp) {
                    Text("${fastScrollIndex(fraction, place.total) + 1} / ${place.total}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White, fontSize = 14.sp, maxLines = 1)
                }
                val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
                Box(Modifier.size(48.dp).testTag("fast-scroll").semantics { contentDescription = label }.systemGestureExclusion()
                    .onGloballyPositioned { coordinates[0] = it }
                    .pointerInput(key, track) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (currentBlocked(down)) return@awaitEachGesture
                            down.consume()
                            // The handle moves under the finger, so the finger is followed in the track's coordinates.
                            fun onTrack(change: PointerInputChange): Float? {
                                val from = coordinates[0]?.takeIf { it.isAttached } ?: return null
                                return trackBox[0]?.takeIf { it.isAttached }?.localPositionOf(from, change.position)?.y
                            }
                            val grab = (onTrack(down) ?: return@awaitEachGesture) - currentTop
                            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                            var target = -1
                            fun follow(change: PointerInputChange) {
                                val next = (((onTrack(change) ?: return) - grab) / track).coerceIn(0f, 1f)
                                drag = next
                                val index = fastScrollIndex(next, currentRead().total)
                                if (index != target) { target = index; currentScroll(index) }
                            }
                            currentDragging(true)
                            try {
                                follow(start)
                                verticalDrag(start.id) { change -> change.consume(); follow(change) }
                            } finally { drag = null; currentDragging(false) }
                        }
                    }, contentAlignment = Alignment.CenterEnd) {
                    Column(Modifier.padding(end = 4.dp).size(22.dp, 44.dp).clip(RoundedCornerShape(11.dp)).background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .55f), RoundedCornerShape(11.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                        repeat(3) { Box(Modifier.size(10.dp, 2.dp).background(MaterialTheme.colorScheme.primary)) }
                    }
                }
            }
        }
    }
}
