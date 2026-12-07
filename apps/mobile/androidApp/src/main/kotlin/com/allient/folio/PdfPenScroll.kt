package com.allient.folio

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** A page view whose finger gesture the list around it can end. */
internal interface PenPage { fun cancelFingerGesture() }

/**
 * What the page views of one continuous document (a PDF, or a notebook's Scroll layout) know about the pen. Every page
 * is its own view, so a palm resting on the next page must be rejected there too.
 */
internal class DocumentPenState {
    val proximity = PenProximity()
    /** The page the pen is touching, if any. */
    var contact: PenPage? = null
    /** Pages with a finger gesture in progress, ended when the pen lands on any page. */
    val fingers = mutableSetOf<PenPage>()
    /** A page is using the finger to drag something (a selection, a sticker, the ruler), so it must not scroll. */
    var grabbed = false
    /** The current finger gesture scrolled the book, so it is not a tap. */
    var scrolled = false
    /** The current finger gesture became a pinch, or is dragging the fast-scroll handle. */
    var pinched = false
    /** The pen's touch-down was mapped through a pinch preview: the page starts the stroke at its next position. */
    var displacedDown = false
    /**
     * The fingers belong to a scroll or a pinch: the pages drop what they were writing with them. Nothing is consumed in
     * Compose for this, which would also keep a pen landing afterwards from ever reaching its page.
     */
    fun takeFingers() = fingers.toList().forEach { it.cancelFingerGesture() }
    fun blocks(time: Long) = contact != null || proximity.near(time)
}

/**
 * Scrolling a continuous document while a pen or the eraser is picked, when the list's own scrolling is off: one finger
 * scrolls with "Write with finger" off, two fingers with it on. A pen, or a hand near it, never scrolls. Two fingers are
 * taken from the pages below, so the stroke the first one started is cancelled and never saved. [onSideways] pans a
 * zoomed book and returns false when there is nothing to pan, and then a sideways swipe turns the page ([onTurn]).
 */
internal fun Modifier.penDocumentScroll(
    list: LazyListState, pen: DocumentPenState, fingerDrawing: Boolean, enabled: Boolean,
    onSideways: (Float) -> Boolean, onTurn: (forward: Boolean) -> Unit = {},
    /** Moves the pages by a finger's drag (positive: toward later pages). */
    scroll: (Float) -> Unit = { list.dispatchRawDelta(it) },
    /** A drag ended; true when it was used up (a pull past the end), so there is no fling. */
    onEnd: () -> Boolean = { false },
    /** Also take a single scrolling finger from its page, so lifting it is not read as a tap there. */
    takeOne: Boolean = false,
): Modifier = composed {
    val currentSideways by rememberUpdatedState(onSideways)
    val currentTurn by rememberUpdatedState(onTurn)
    val currentScroll by rememberUpdatedState(scroll)
    val currentEnd by rememberUpdatedState(onEnd)
    pointerInput(list, pen, fingerDrawing, enabled, takeOne) {
    val decay = splineBasedDecay<Float>(this)
    coroutineScope {
        var fling: Job? = null
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fling?.cancel()
            pen.scrolled = false
            pen.pinched = false
            pen.grabbed = false
            pen.displacedDown = false
            if (down.type != PointerType.Touch || pen.blocks(down.uptimeMillis)) return@awaitEachGesture
            val needed = if (fingerDrawing) 2 else 1
            val velocity = VelocityTracker()
            var travel = Offset.Zero
            var most = 1
            var scrolling = false
            var turned = false
            var moved = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // A pen arriving or coming near, a pinch, or the fast-scroll handle (which consumes) ends the scroll.
                if (pen.blocks(event.changes.first().uptimeMillis) || pen.pinched || event.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser || it.isConsumed }) {
                    scrolling = false
                    break
                }
                val fingers = event.changes.filter { it.pressed && it.previousPressed }
                most = maxOf(most, event.changes.count { it.pressed })
                if (fingers.size >= needed && !(pen.grabbed && most == 1)) {
                    val move = fingers.fold(Offset.Zero) { sum, change -> sum + change.positionChange() } / fingers.size.toFloat()
                    travel += move
                    velocity.addPosition(fingers[0].uptimeMillis, travel)
                    if (!scrolling && travel.getDistance() > viewConfiguration.touchSlop) { scrolling = true; pen.scrolled = true }
                    if (scrolling && enabled) {
                        // Taken first: the page must not see the scroll as its own gesture.
                        if (takeOne || most >= 2) pen.takeFingers()
                        moved = true
                        currentScroll(-move.y)
                        // One finger's sideways drag is already followed by the page under it.
                        if (most >= 2 && !currentSideways(move.x) && !turned &&
                            abs(travel.x) >= maxOf(48.dp.toPx(), size.width * .12f) && abs(travel.x) > abs(travel.y) * 1.25f) {
                            turned = true
                            currentTurn(travel.x < 0f)
                        }
                    }
                }
                // Two fingers are a scroll, so the pages drop them; a single finger stays with its page.
                if (most >= 2 && (scrolling || event.changes.any { !it.pressed })) pen.takeFingers()
                if (event.changes.none { it.pressed }) break
            }
            val used = moved && currentEnd()
            if (scrolling && enabled && !used) {
                val speed = -velocity.calculateVelocity().y
                fling = this@coroutineScope.launch {
                    list.scroll {
                        var last = 0f
                        AnimationState(0f, speed).animateDecay(decay) {
                            val step = value - last
                            last = value
                            if (abs(scrollBy(step) - step) > .5f) cancelAnimation()
                        }
                    }
                }
            }
        }
    }
}
}
