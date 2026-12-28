package com.allient.folio

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp

/** The one ruler of the Scroll layout: fixed on the screen while the pages move under it (issue #41: it was never shown there). */
internal class DocumentRulerState {
    val ruler = Ruler()
    val touch = RulerTouch(ruler)
    /** Where the pages' area starts in the window; the ruler's coordinates count from here. */
    var origin = Offset.Zero
    /** Fingers are on the ruler, so they neither scroll nor pinch the pages. */
    var held = false
    var changes by mutableIntStateOf(0)
}

/**
 * Draws the ruler over the pages and lets fingers move it. A touch it takes is consumed before the pages see it; everything
 * else, the pen beside its edge included, goes on to the page, which reads the ruler to follow the edge.
 */
@Composable
internal fun Modifier.documentRuler(state: DocumentRulerState, on: Boolean, zoom: () -> Float, penBlocks: (Long) -> Boolean): Modifier {
    val metrics = LocalResources.current.displayMetrics
    SideEffect { state.ruler.visible = on; if (!on) { state.touch.end(); state.held = false } }
    if (!on) return this
    return onGloballyPositioned { state.origin = it.positionInWindow() }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val pen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                if (down.isConsumed || (!pen && penBlocks(down.uptimeMillis))) return@awaitEachGesture
                if (!state.touch.down(down.position.x, down.position.y, pen, size.width, size.height, 22.dp.toPx())) return@awaitEachGesture
                down.consume(); state.held = true; state.changes++
                var fingers = 1
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        val first = pressed[0].position; val second = pressed.getOrNull(1)?.position
                        if (fingers < 2 && second != null) state.touch.second(first.x, first.y, second.x, second.y)
                        if (fingers >= 2 && second == null) state.touch.liftedOne(first.x, first.y)
                        fingers = pressed.size
                        if (second != null) state.touch.moved(first.x, first.y, second.x, second.y) else state.touch.moved(first.x, first.y)
                        state.changes++
                    }
                } finally { state.touch.end(); state.held = false; state.changes++ }
            }
        }
        .drawWithContent {
            drawContent()
            state.changes
            val width = size.width.toInt(); val height = size.height.toInt()
            state.ruler.fit(width, height, density)
            drawIntoCanvas { RulerRenderer.draw(it.nativeCanvas, state.ruler, width, height, density, metrics.xdpi / 2.54f * zoom()) }
        }
}
