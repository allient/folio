package com.allient.folio

import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange

// How the drag that reorders a person's own colours starts, for the inks and for the covers.

/** A press held in place for the long-press time; null when the finger lifts or moves away first. */
suspend fun AwaitPointerEventScope.awaitStillPress(down: PointerInputChange): PointerInputChange? {
    var last = down
    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            last = change
        }
        true
    }
    return if (ended == null) last else null
}

/** The first move past the touch slop; null when the finger lifts before. The swatch under it also listens for taps, so its interest does not end the wait. */
suspend fun AwaitPointerEventScope.awaitMove(down: PointerInputChange): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return null
        if (!change.pressed) return null
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) { change.consume(); return change }
    }
}
