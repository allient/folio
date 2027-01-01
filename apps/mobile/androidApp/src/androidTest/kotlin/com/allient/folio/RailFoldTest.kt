package com.allient.folio

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arrow at the foot of the rail with the tools that folds it away, the tab that brings it back, and Tools. */
class RailFoldTest : WebPanelScreen() {
    private fun penOverTheTab(across: Float) {
        val at = bounds(node("rail-unfold")!!); val down = SystemClock.uptimeMillis()
        fun pen(action: Int, x: Float) {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; y = at.exactCenterY(); pressure = .6f; size = .1f })
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        pen(MotionEvent.ACTION_DOWN, at.exactCenterX())
        for (step in 1..12) { Thread.sleep(8); pen(MotionEvent.ACTION_MOVE, at.exactCenterX() + across * step / 12f) }
        pen(MotionEvent.ACTION_UP, at.exactCenterX() + across); Thread.sleep(900)
    }

    private fun works(layout: String, onRight: Boolean) {
        editor.edit().putBoolean("sideTools", true).putBoolean("railFolded", false).putBoolean("railOnRight", onRight).commit()
        notebook(layout, listOf(NotebookPage())) {
            val narrow = pages().first().width; val all = bounds(node("rail-add")!!)
            assertNotNull(node("rail-lasso")); assertNull("Nothing on the page while the rail shows", node("rail-unfold"))
            assertTrue("Tools is the last thing in the bar", all.right > context.resources.displayMetrics.widthPixels * .97f)
            assertTrue("Hide is the last thing on the rail, under Tools", bounds(node("rail-fold")!!).top >= bounds(node("rail-tools")!!).bottom)
            tap("rail-tools"); await("the tools from the rail") { node("more-tools") != null }; back()
            tap("rail-fold"); await("the rail folded") { node("rail-lasso") == null && node("rail-unfold") != null }; Thread.sleep(600)
            assertTrue("The page takes the room", pages().first().width > narrow)
            assertTrue("kept for every notebook", editor.getBoolean("railFolded", false))
            assertEquals("Tools stays in its place", all.left to all.right, bounds(node("rail-add")!!).run { left to right })
            penOverTheTab(if (onRight) -300f else 300f)
            assertNull("A pen leaves the rail alone", node("rail-lasso"))
            val written = pages().first().strokes.size
            assertTrue("and writes where the tab is", written > 0)
            Thread.sleep(800)
            penOverTheTab(0f); await("the rail back from a pen's tap (issue #58)") { node("rail-lasso") != null }; Thread.sleep(600)
            assertEquals("which leaves no dot", written, pages().first().strokes.size)
            tap("rail-fold"); await("the rail folded again") { node("rail-unfold") != null }; Thread.sleep(800)
            tap("rail-unfold"); await("the rail back from the tab") { node("rail-lasso") != null }
            assertNull(node("rail-unfold")); assertEquals("A finger on the tab never writes", written, pages().first().strokes.size)
        }
    }

    @Test fun theArrowFoldsTheRailAndTheTabBringsItBack() = works("Single Page", onRight = false)
    @Test fun alsoInTheScrollLayout() = works("Scroll", onRight = false)
    @Test fun alsoOnTheRight() = works("Single Page", onRight = true)

    @Test fun allToolsIsThereWithTheToolsInTheBarToo() {
        editor.edit().putBoolean("sideTools", false).putBoolean("railOnRight", false).commit()
        notebook("Single Page", listOf(NotebookPage())) {
            assertNull(node("rail-fold"))
            assertTrue(bounds(node("rail-add")!!).right > context.resources.displayMetrics.widthPixels * .97f)
        }
    }
}
