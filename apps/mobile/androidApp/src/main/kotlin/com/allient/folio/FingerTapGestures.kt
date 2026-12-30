package com.allient.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Runs [PenButtonSettings.twoFingerTaps] or [PenButtonSettings.threeFingerTaps] on a double tap with that many fingers. It only
 * watches: the page gets every touch as before. Nothing counts while the pen writes or is near, when fingers are a palm.
 */
@Composable
internal fun Modifier.fingerTaps(settings: PenButtonSettings, onAction: (PenClickAction) -> Unit): Modifier {
    val run by rememberUpdatedState<(Int) -> Unit> { count -> onAction(if (count == 2) settings.twoFingerTaps else settings.threeFingerTaps) }
    if (settings.twoFingerTaps == PenClickAction.None && settings.threeFingerTaps == PenClickAction.None) return this
    return pointerInput(Unit) {
        val taps = FingerTaps(24.dp.toPx())
        val pen = PenProximity()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                var done = 0
                for (change in event.changes) {
                    if (change.type != PointerType.Touch) {
                        if (change.pressed || change.previousPressed) pen.touched(change.uptimeMillis) else pen.hovered(change.uptimeMillis)
                        taps.spoil()
                        continue
                    }
                    val id = change.id.value
                    if (change.changedToDownIgnoreConsumed()) taps.down(id, change.position.x, change.position.y, change.uptimeMillis)
                    else taps.moved(id, change.position.x, change.position.y)
                    // Taken by a control above the page, or called off by the system.
                    if (change.isConsumed || pen.near(change.uptimeMillis)) taps.spoil()
                    if (change.changedToUpIgnoreConsumed()) done = maxOf(done, taps.up(id, change.uptimeMillis))
                }
                if (done > 0) run(done)
            }
        }
    }
}
