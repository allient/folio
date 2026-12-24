package com.allient.folio

import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType

/**
 * While the reader's bars show, their window covers the page. A touch on the page is passed on to [below], the book's
 * window, for as long as it may become a long press: the page then selects the word itself, and a finger that moves
 * after it extends the selection. A tap or a drag is called off ([cancel]) and stays with the bars' window.
 */
internal class HeldTouch(private val below: Window) {
    private var downTime = 0L
    private var active = false
    private var last = Offset.Zero
    private var tool = MotionEvent.TOOL_TYPE_FINGER

    fun down(change: PointerInputChange, onScreen: Offset) {
        downTime = change.uptimeMillis
        tool = if (change.type == PointerType.Stylus) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER
        active = true
        send(MotionEvent.ACTION_DOWN, change.uptimeMillis, onScreen)
    }

    fun move(change: PointerInputChange, onScreen: Offset) { if (active) send(MotionEvent.ACTION_MOVE, change.uptimeMillis, onScreen) }

    fun up(change: PointerInputChange, onScreen: Offset) {
        if (!active) return
        active = false
        send(MotionEvent.ACTION_UP, change.uptimeMillis, onScreen)
    }

    fun cancel() {
        if (!active) return
        active = false
        send(MotionEvent.ACTION_CANCEL, android.os.SystemClock.uptimeMillis(), last)
    }

    private fun send(action: Int, time: Long, onScreen: Offset) {
        last = onScreen
        val origin = IntArray(2).also(below.decorView::getLocationOnScreen)
        val event = MotionEvent.obtain(downTime, time, action, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }),
            arrayOf(MotionEvent.PointerCoords().apply { x = onScreen.x; y = onScreen.y; pressure = 1f; size = 1f }),
            0, 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0)
        // Raw coordinates stay those of the screen: the page's gestures read them.
        event.offsetLocation(-origin[0].toFloat(), -origin[1].toFloat())
        // Posted, in order: the bars' window may be closing inside a composition when the finger lifts, and the page
        // must not take a touch in the middle of one (Compose throws).
        below.decorView.post { below.superDispatchTouchEvent(event); event.recycle() }
    }
}
