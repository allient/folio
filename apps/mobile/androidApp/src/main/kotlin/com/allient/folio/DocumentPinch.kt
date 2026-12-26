package com.allient.folio

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Pinch-to-zoom for a scrolling list of pages (issue #13). While the fingers move, the whole list is only scaled and
 * shifted as one picture: no page is resized, laid out or redrawn, so it stays smooth however much is on the pages.
 * When they lift, [onZoom] applies the new zoom once: the factor, and where the point that was at `from` ended up (`to`),
 * both in this element's pixels. [limit] bounds the factor to the zooms allowed.
 */
internal fun Modifier.documentPinch(
    enabled: Boolean, limit: (Float) -> Float,
    /** Whether the pen is on or near the page at this time: then no pinch starts, and one in progress is called off. */
    blocked: ((time: Long) -> Boolean)? = null,
    /**
     * Takes the fingers from the pages instead of consuming them. Consuming a finger stops Compose from handing the page
     * view anything until every contact lifts, so a pen landing beside two palms could not write. Only for a list whose
     * own scrolling is off, since nothing else keeps it from following the fingers.
     */
    take: (() -> Unit)? = null,
    /** A pen landing called off a pinch: its first position was mapped through the preview, so it is not to be trusted. */
    onPenCalledOff: () -> Unit = {},
    /** The fingers are on something above the pages (the ruler), so they never pinch. */
    held: () -> Boolean = { false },
    onZoom: (factor: Float, from: Offset, to: Offset) -> Unit,
): Modifier = composed {
    val currentBlocked by rememberUpdatedState(blocked)
    val currentTake by rememberUpdatedState(take)
    val currentCalledOff by rememberUpdatedState(onPenCalledOff)
    var factor by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val currentLimit by rememberUpdatedState(limit)
    val currentHeld by rememberUpdatedState(held)
    val currentZoom by rememberUpdatedState(onZoom)
    // The gesture is read outside the scaled layer, so its coordinates don't move with the preview.
    val gesture = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var startSpan = 0f
            var from = Offset.Zero
            var to = Offset.Zero
            var pinching = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (currentHeld()) break
                    val fingers = event.changes.filter { it.pressed }
                    // A pen on the page means writing, never zooming; a palm beside it must not scale the document.
                    val pen = event.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser }
                    val refuse = currentBlocked
                    if (refuse != null && (pen || refuse(event.changes.first().uptimeMillis))) {
                        if (pen && pinching) currentCalledOff()
                        pinching = false
                        break
                    }
                    if (fingers.size == 2 && !pen) {
                        val centre = (fingers[0].position + fingers[1].position) / 2f
                        val span = (fingers[0].position - fingers[1].position).getDistance()
                        if (startSpan == 0f) { startSpan = span; from = centre }
                        // Two fingers moving together scroll; only a changing distance between them is a pinch.
                        if (!pinching && abs(span - startSpan) > viewConfiguration.touchSlop * 1.5f) { pinching = true; startSpan = span; from = centre }
                        if (pinching && startSpan > 0f) {
                            to = centre
                            factor = currentLimit(span / startSpan)
                            shift = to - from * factor
                        }
                    }
                    if (pinching) currentTake?.invoke() ?: event.changes.forEach { it.consume() }
                    if (event.changes.none { it.pressed } || (pinching && fingers.size < 2)) break
                }
                if (pinching) {
                    currentZoom(factor, from, to)
                    // Swallow what is left of the gesture, so the finger still down does not scroll or write.
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.none { it.pressed }) break
                        currentTake?.invoke() ?: event.changes.forEach { it.consume() }
                    }
                }
            } finally {
                factor = 1f; shift = Offset.Zero
            }
        }
    }
    gesture.graphicsLayer {
        scaleX = factor; scaleY = factor; translationX = shift.x; translationY = shift.y
        transformOrigin = TransformOrigin(0f, 0f)
    }
}

/**
 * Scrolls [this] list so that after zooming by [factor] the spot that was at `fromY` sits at `toY`. [gap] is the part of
 * each item that does not scale.
 */
internal fun androidx.compose.foundation.lazy.LazyListState.zoomAround(factor: Float, fromY: Float, toY: Float, gap: Float = 0f) {
    val visible = layoutInfo.visibleItemsInfo
    val item = visible.firstOrNull { fromY < it.offset + it.size } ?: visible.lastOrNull() ?: return
    val within = (fromY - item.offset) / item.size.coerceAtLeast(1)
    val size = (item.size - gap) * factor + gap
    requestScrollToItem(item.index, kotlin.math.round(within * size - toY).toInt())
}
