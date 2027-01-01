package com.allient.folio

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings are changed with the pen as with a finger. A real pen comes from hovering, starts light, slides a little on the
 * glass and lifts without pressure; a slide of 10 dp used to scroll the panel instead of choosing.
 */
class PenPanelsTest : WebPanelScreen() {
    private fun pen(down: Long, action: Int, x: Float, y: Float, pressure: Float) {
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure; size = 1f }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }
    /** A tap of the pen on [node] whose tip slides [slide] dp down. */
    private fun penTap(node: AccessibilityNodeInfo, slide: Float) {
        val at = bounds(node); val x = at.exactCenterX(); val y = at.exactCenterY(); val far = slide * context.resources.displayMetrics.density
        val near = SystemClock.uptimeMillis()
        pen(near, MotionEvent.ACTION_HOVER_ENTER, x, y, 0f); repeat(3) { Thread.sleep(8); pen(near, MotionEvent.ACTION_HOVER_MOVE, x, y, 0f) }; pen(near, MotionEvent.ACTION_HOVER_EXIT, x, y, 0f)
        val down = SystemClock.uptimeMillis()
        pen(down, MotionEvent.ACTION_DOWN, x, y, .005f)
        for (i in 1..8) { Thread.sleep(11); pen(down, MotionEvent.ACTION_MOVE, x, y + far * i / 8, .4f) }
        pen(down, MotionEvent.ACTION_UP, x, y + far, 0f); Thread.sleep(450)
    }
    private fun described(text: String): AccessibilityNodeInfo? {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (n == null) null else if (n.contentDescription?.toString()?.contains(text) == true) n else (0 until n.childCount).firstNotNullOfOrNull { find(n.getChild(it)) }
        node("today"); return find(instrumentation.uiAutomation.rootInActiveWindow)
    }

    @Test fun thePenPicksPensColoursAndToolsThoughItSlides() {
        val store = BrushPresetStore(editor); val pens = store.load().options.first().let { pen -> List(3) { pen.copy(presetId = "test-pen-$it", label = "Pen $it", color = 0xFF252525.toInt()) } }
        editor.edit().apply { repeat(40) { remove("brush-preset-id-$it") } }.commit(); store.save(pens, pens); Thread.sleep(300)
        fun colour(pen: Int) = BrushPresetStore(editor).load().presets.first { it.presetId == pens[pen].presetId }.color and 0xFFFFFF
        notebook("Single Page", listOf(NotebookPage())) {
            tap("edit-pens"); await("the pens") { node("edit-pens-add") != null }; Thread.sleep(600)
            penTap(node("edit-pen-${pens[1].presetId}")!!, 12f); await("its settings") { node("edit-pen-done") != null }; Thread.sleep(400)
            penTap(described("#B33E3E")!!, 12f); await("a red pen") { colour(1) == 0xB33E3E }
            penTap(described("#345C91")!!, 0f); await("a blue pen") { colour(1) == 0x345C91 }
            penTap(node("edit-pen-done")!!, 6f); await("the list again") { node("edit-pens-add") != null }; back()
            // The palette is a menu, in a window of its own.
            await("the bar") { node("pen-colour") != null }; penTap(node("pen-colour")!!, 6f); await("the palette") { node("quick-colour-3") != null }; Thread.sleep(400)
            val before = colour(0); penTap(node("quick-colour-3")!!, 12f); await("another colour") { colour(0) != before }
            if (node("quick-colour-3") != null) back()
            // The side rail scrolls too.
            await("the rail") { node("rail-visibilityoff") != null }; Thread.sleep(400); penTap(node("rail-visibilityoff")!!, 12f); await("the Study panel") { words("Make cards") != null }
        }
    }

    /** The menu of a pen of the bar, with the types and the colours in it: most taps of a Xiaomi pen chose nothing there (issue #53). */
    @Test fun thePenChoosesATypeAndAColourInTheMenuOfAPen() {
        val store = BrushPresetStore(editor); val pen = store.load().options.first().let { BrushCatalog.default("Pen").copy(presetId = "test-pen-0", label = it.label, color = 0xFF252525.toInt()) }
        editor.edit().apply { repeat(40) { remove("brush-preset-id-$it") } }.commit(); store.save(listOf(pen), listOf(pen)); Thread.sleep(300)
        fun saved() = BrushPresetStore(editor).load().presets.first { it.presetId == pen.presetId }
        notebook("Single Page", listOf(NotebookPage())) {
            await("the bar") { node("preset-test-pen-0") != null }; penTap(node("preset-test-pen-0")!!, 6f)
            await("the pen's menu") { node("pen-more") != null }; Thread.sleep(600)
            for (type in listOf("Marker", "Pencil", "Spray", "Pen")) {
                penTap(described(context.getString(R.string.brush_type_description, type))!!, 12f); await("$type, not ${saved().name}") { saved().name == type }
            }
            for (colour in listOf("B33E3E", "345C91")) { penTap(described("#$colour")!!, 12f); await("the colour $colour") { saved().color and 0xFFFFFF == colour.toInt(16) } }
        }
    }

    @Test fun thePenStillScrollsAPanel() = notebook("Single Page", listOf(NotebookPage())) {
        tap("rail-add"); await("the tools") { node("more-tools") != null }; Thread.sleep(600)
        val panel = bounds(node("more-tools")!!)
        val first = node("rail-visibilityoff"); val was = first?.let { bounds(it).top }
        write(panel.exactCenterX() to panel.exactCenterY() + 200f, panel.exactCenterX() to panel.exactCenterY() - 300f)
        val now = node("rail-visibilityoff")?.let { bounds(it).top }
        assertTrue("the tools stay where they were: $was, $now", was == null || now == null || now < was - 50)
    }
}
