package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/**
 * Drag-to-reorder for the page manager's grid and list. A drag starts only on a page's grip, so long press still
 * selects and the rest still scrolls. As in the side rail, the drag is tracked on the container, which stays put while
 * pages swap places; the order is only a preview until the finger lifts, when the move is made once.
 */
internal class PageReorderState {
    var dragged by mutableStateOf<String?>(null)
    var preview by mutableStateOf(emptyList<String>())
    var finger by mutableStateOf(Offset.Zero) // root coordinates
    var grab = Offset.Zero
    var origin = Offset.Zero
    var height = 0f
    val slots = mutableStateMapOf<String, Rect>()
    val grips = HashMap<String, Rect>()

    fun ordered(pages: List<NotebookPage>): List<NotebookPage> {
        if (dragged == null) return pages
        val byId = pages.associateBy { it.id }
        return preview.mapNotNull(byId::get).takeIf { it.size == pages.size } ?: pages
    }
}

/**
 * The container's side of the drag. [beforeSwap] keeps the list where it is while items change places, and
 * [onMove] receives the dragged page and its new position.
 */
@Composable
internal fun Modifier.pageReorder(state: PageReorderState, ids: List<String>, scroll: ScrollableState, beforeSwap: () -> Unit,
    onMove: (String, Int) -> Unit, /** A page is held to drag it, for pages without grips; a tap opens it and a drag scrolls as ever. */ hold: Boolean = false): Modifier {
    val currentIds by rememberUpdatedState(ids)
    val currentBeforeSwap by rememberUpdatedState(beforeSwap)
    val currentOnMove by rememberUpdatedState(onMove)
    val haptics = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    // False between a swap and the next frame, while the slots still describe the old order.
    val settled = remember { booleanArrayOf(true) }

    fun follow() {
        val id = state.dragged ?: return
        if (!settled[0]) return
        val over = state.slots.entries.firstOrNull { it.key != id && it.value.contains(state.finger) }?.key ?: return
        val target = state.preview.indexOf(over)
        if (target < 0) return
        currentBeforeSwap()
        state.preview = state.preview.toMutableList().apply { remove(id); add(target, id) }
        settled[0] = false
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    LaunchedEffect(state.dragged) {
        while (state.dragged != null) {
            withFrameMillis { }
            settled[0] = true
            val y = state.finger.y - state.origin.y
            // Near the top or bottom edge the pages scroll, so a page can travel further than one screen.
            val step = when { y < edge -> -edge / 6; y > state.height - edge -> edge / 6; else -> 0f }
            if (step != 0f) scroll.scrollBy(step)
            withFrameMillis { }
            follow()
        }
    }

    return onGloballyPositioned { val bounds = it.boundsInRoot(); state.origin = bounds.topLeft; state.height = bounds.height }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val at = down.position + state.origin
                val id = (if (hold) state.slots else state.grips).entries.firstOrNull { it.value.contains(at) }?.key ?: return@awaitEachGesture
                if (hold && !held(down)) return@awaitEachGesture
                // Scrolling may have moved the pages since the finger landed.
                val slot = state.slots[id]?.takeIf { it.contains(at) } ?: return@awaitEachGesture
                down.consume()
                state.preview = currentIds
                state.grab = at - slot.topLeft
                state.finger = at
                state.dragged = id
                settled[0] = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        event.changes.forEach { it.consume() }
                        state.finger = change.position + state.origin
                        if (!change.pressed) {
                            follow()
                            val to = state.preview.indexOf(id)
                            if (to >= 0) currentOnMove(id, to)
                            break
                        }
                    }
                } finally {
                    state.dragged = null
                }
            }
        }
}

/** True when [down] stays where it landed until it counts as a long press; nothing is taken from it meanwhile. */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.held(down: androidx.compose.ui.input.pointer.PointerInputChange): Boolean {
    // Taken already: the fast-scroll handle lies over the edge of the pages.
    if (down.isConsumed) return false
    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null || change.isConsumed || !change.pressed || event.changes.size > 1 || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
        }
        true
    }
    return ended == null
}

/** One page of a reorderable grid or list: remembers its slot, and follows the finger while it is dragged. */
@Composable
internal fun ReorderablePage(state: PageReorderState, id: String, content: @Composable () -> Unit) {
    DisposableEffect(id) { onDispose { state.slots.remove(id); state.grips.remove(id) } }
    val lifted = state.dragged == id
    Box(Modifier.zIndex(if (lifted) 1f else 0f).onGloballyPositioned { state.slots[id] = it.boundsInRoot() }) {
        Box(Modifier.graphicsLayer {
            val slot = state.slots[id]
            if (state.dragged == id && slot != null) {
                val offset = state.finger - state.grab - slot.topLeft
                translationX = offset.x; translationY = offset.y; scaleX = 1.03f; scaleY = 1.03f
            }
        }) { content() }
    }
}

/** The six dots that drag a page: a 48 dp target around a small mark. */
@Composable
internal fun PageGrip(state: PageReorderState, id: String, label: String, tag: String, modifier: Modifier = Modifier) {
    val active = state.dragged == id
    Box(modifier.size(48.dp).testTag(tag).semantics { contentDescription = label }
        .onGloballyPositioned { state.grips[id] = it.boundsInRoot() }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(if (active) FolioColors.AccentSoft else FolioColors.Surface)
            .border(1.dp, if (active) FolioColors.SageStrong else ChromeLine, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Text("⠿", color = FolioColors.SageStrong, fontSize = 16.sp)
        }
    }
}
