package com.allient.folio

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The handle as the notebook editor uses it while a pen is writing. */
class FastScrollTouchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun aWritingPenAndAHandBesideThePenLeaveTheHandleAlone() {
        val list = LazyListState(firstVisibleItemIndex = 20)
        var palm = false
        // The handle shows when the list moves: long enough for each attempt below to find it.
        FastScrollMetrics.idleMillis = 8_000
        try { ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    val state = androidx.compose.runtime.remember { FastScrollState() }
                    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.fastScrollDrag(state, stylusDrags = false, blocked = { palm })) {
                        LazyColumn(Modifier.fillMaxSize(), list, userScrollEnabled = false) { items(100) { Text("Row $it", Modifier.height(120.dp)) } }
                        FastScrollHandle(state, list)
                    }
                }
            }
            // The handle watches the list once it is composed; a nudge of a few pixels then brings it up without changing the first row.
            Thread.sleep(800)
            scenario.onActivity { list.requestScrollToItem(20, 5) }
            drag(MotionEvent.TOOL_TYPE_STYLUS)
            assertEquals("The pen never takes the handle while writing", 20, first(scenario, list))
            palm = true
            drag(MotionEvent.TOOL_TYPE_FINGER)
            assertEquals("A palm beside the pen is refused", 20, first(scenario, list))
            palm = false
            // Past the moment after the pen's stroke in which a finger counts as the hand holding it.
            Thread.sleep(1000)
            // The handle has faded by now: moving the list brings it back.
            scenario.onActivity { list.requestScrollToItem(21) }
            drag(MotionEvent.TOOL_TYPE_FINGER)
            assertTrue("A finger drags it", first(scenario, list) > 40)
        } } finally { FastScrollMetrics.idleMillis = FastScrollMetrics.DEFAULT_IDLE_MILLIS }
    }

    private fun first(scenario: ActivityScenario<MainActivity>, list: LazyListState): Int {
        var index = -1
        scenario.onActivity { index = list.firstVisibleItemIndex }
        return index
    }

    private fun handle(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
        node == null -> null
        node.viewIdResourceName?.endsWith("fast-scroll") == true -> node
        else -> (0 until node.childCount).firstNotNullOfOrNull { handle(node.getChild(it)) }
    }

    /** From the handle to the bottom of the screen, right after a small scroll that brings the handle up. */
    private fun drag(tool: Int) {
        Thread.sleep(300)
        var found = handle(instrumentation.uiAutomation.rootInActiveWindow)
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (found == null && SystemClock.uptimeMillis() < deadline) { Thread.sleep(100); found = handle(instrumentation.uiAutomation.rootInActiveWindow) }
        val from = Rect().also { requireNotNull(found) { "No handle" }.getBoundsInScreen(it) }
        val height = instrumentation.targetContext.resources.displayMetrics.heightPixels
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }),
                arrayOf(MotionEvent.PointerCoords().apply { x = from.exactCenterX(); this.y = y; pressure = .6f }), 0, 0, 1f, 1f, 0, 0,
                if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_TOUCHSCREEN, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from.exactCenterY())
        for (step in 1..15) { send(MotionEvent.ACTION_MOVE, from.exactCenterY() + (height * .7f - from.exactCenterY()) * step / 15f); Thread.sleep(15) }
        send(MotionEvent.ACTION_UP, height * .7f)
        Thread.sleep(300)
    }
}
