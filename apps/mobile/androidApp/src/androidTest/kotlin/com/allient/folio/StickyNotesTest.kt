package com.allient.folio

import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sticky notes: two ways to add one, a note that grows with the writing, and notes folded to a strip (issue #60). */
class StickyNotesTest : WebPanelScreen() {
    private fun onScreen(view: InkCanvasView, x: Float, y: Float): Pair<Float, Float> {
        val at = IntArray(2); instrumentation.runOnMainSync { view.getLocationOnScreen(at) }
        return view.inView(x, y).let { at[0] + it.x to at[1] + it.y }
    }
    private fun penTap(at: Pair<Float, Float>, slide: Float = 0f) {
        val down = SystemClock.uptimeMillis()
        fun pen(action: Int, x: Float) {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; y = at.second; pressure = .6f; size = .1f })
            MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0).let { instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
        }
        pen(MotionEvent.ACTION_DOWN, at.first)
        if (slide != 0f) for (step in 1..10) { Thread.sleep(8); pen(MotionEvent.ACTION_MOVE, at.first + slide * step / 10f) }
        pen(MotionEvent.ACTION_UP, at.first + slide); Thread.sleep(700)
    }
    private fun note() = pages().first().blocks.single()
    private fun corner(view: InkCanvasView): Pair<Float, Float> { val n = note(); val d = context.resources.displayMetrics.density; return onScreen(view, n.x + n.width, n.y).let { it.first - 17 * d to it.second + 17 * d } }
    private fun line(x: Float, y: Float) = InkStroke("Pen", 0xFF252525.toInt(), 2f, List(8) { InkPoint(x + it * .01f, y, .5f, it * 8L) })
    private val page = NotebookPage(blocks = listOf(InkBlock(kind = InkBlock.Sticky, x = .3f, y = .3f, width = .4f, height = .2f, fill = StickyColors[1])), strokes = listOf(line(.4f, .4f), line(.1f, .8f)))

    private fun folds(layout: String) = notebook(layout, listOf(page)) {
        val view = pages().first()
        penTap(corner(view)); await("the strip") { StickyFold.isFolded(note()) }
        assertEquals("the pen left no dot", 2, pages().first().strokes.size); assertEquals(1, pages().first().strokes.count { it.layerId == "ink" })
        assertTrue(note().height < .08f)
        Thread.sleep(400); val strip = note().let { onScreen(view, it.x + it.width / 2f, it.y + it.height / 2f) }
        penTap(strip, slide = 120f); assertTrue("writing over it is writing", StickyFold.isFolded(note())); assertEquals(3, pages().first().strokes.size)
        penTap(strip); await("the note open") { !StickyFold.isFolded(note()) }
        assertEquals(page.blocks.single(), note()); assertEquals(3, pages().first().strokes.count { it.layerId == "ink" })
        page.strokes.first().points.zip(pages().first().strokes.first().points) { was, now -> assertEquals(was.x, now.x, .0001f); assertEquals(was.y, now.y, .0001f) }
    }

    @Test fun aTapOnItsArrowFoldsANoteAndATapOpensIt() = folds("Single Page")
    @Test fun alsoInTheScrollLayout() = folds("Scroll")

    @Test fun aNoteByHandIsWrittenOnAtOnceAndGrows() = notebook("Single Page", listOf(NotebookPage())) {
        openTool("rail-sticky"); await("the two ways") { node("sticky-by-hand") != null && node("sticky-by-typing") != null }; Thread.sleep(500)
        tap("sticky-by-hand"); await("the note") { pages().first().blocks.size == 1 }; Thread.sleep(700)
        val view = pages().first(); val before = note()
        assertEquals(CanvasMode.Write, view.mode); assertNull(view.selectedBlockId); assertNull("no keyboard", node("sticky-text"))
        fun letter(x: Float, y: Float) { val from = onScreen(view, x, y); write(from, from.first + 40f to from.second + 30f); Thread.sleep(300) }
        letter(before.x + .1f, before.y + .03f); assertEquals(before, note())
        letter(before.x + .1f, before.y + before.height - .01f); await("more room below") { note().height > before.height + .01f }
        assertEquals(before.x to before.y, note().x to note().y); assertEquals(2, view.strokes.size)
        tap("action-undo"); await("one step back takes both") { view.strokes.size == 1 && note() == before }
    }

    @Test fun theOtherWayIsTyping() = notebook("Single Page", listOf(NotebookPage())) {
        openTool("rail-sticky"); await("the two ways") { node("sticky-by-typing") != null }; Thread.sleep(500)
        tap("sticky-by-typing"); await("the panel") { node("sticky-text") != null }; assertEquals(1, pages().first().blocks.size); back()
    }

    @Test fun aNoteGoesWhereThereIsRoom() {
        val screen = RectF(0f, 0f, 1f, 1f); val middle = RectF(.35f, .4f, .65f, .6f)
        assertEquals(middle, freePlace(middle, screen, listOf(RectF(0f, 0f, 1f, .2f))))
        val taken = RectF(.1f, .3f, .9f, .62f); val place = freePlace(middle, screen, listOf(taken))
        assertTrue("$place", !RectF.intersects(place, taken) && screen.contains(place)); assertEquals(.3f, place.width(), .001f)
        assertEquals("no room at all", middle, freePlace(middle, screen, listOf(screen))); assertNotEquals(middle, place)
    }

    @Test fun aFoldedNoteIsDrawnAsAStripWithoutWhatIsOnIt() {
        val folded = StickyFold.toggled(page, page.blocks.single().id, .04f)
        fun drawn(page: NotebookPage) = android.graphics.Bitmap.createBitmap(600, 960, android.graphics.Bitmap.Config.ARGB_8888).also { NotebookRenderer.drawPage(android.graphics.Canvas(it), page, 600, 960, context.filesDir, true) }
        val open = drawn(page); val strip = drawn(folded)
        val under = Rect(200, 340, 400, 460)
        assertEquals("the paper shows again", android.graphics.Color.WHITE, strip.getPixel(under.centerX(), under.centerY())); assertNotEquals(android.graphics.Color.WHITE, open.getPixel(under.centerX(), under.centerY()))
        assertEquals("the strip", StickyColors[1], strip.getPixel(182 + 100, 290))
    }
}
