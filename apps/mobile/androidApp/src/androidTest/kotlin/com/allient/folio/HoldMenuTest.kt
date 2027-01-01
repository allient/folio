package com.allient.folio

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A finger held on the page takes what is under it or opens a menu; the pen only writes (issue #60). */
class HoldMenuTest : WebPanelScreen() {
    private fun ink(id: String, x: Float, y: Float = .3f) = InkStroke("Pen", -0x1000000, 2f, listOf(InkPoint(x, y, .5f), InkPoint(x + .012f, y + .01f, .5f), InkPoint(x + .02f, y + .02f, .5f)), id = id)
    private val word = listOf(ink("a", .30f), ink("b", .325f), ink("c", .35f), ink("far", .6f))
    private val note = InkBlock(id = "note", kind = InkBlock.Sticky, x = .2f, y = .5f, width = .3f, height = .15f, text = "Mitosis")
    private fun at(view: InkCanvasView, x: Float, y: Float): Pair<Float, Float> { val at = IntArray(2); instrumentation.runOnMainSync { view.getLocationOnScreen(at) }; return view.inView(x, y).let { at[0] + it.x to at[1] + it.y } }
    private fun holdFinger(at: Pair<Float, Float>, millis: Long = 900) { val down = SystemClock.uptimeMillis(); touch(down, MotionEvent.ACTION_DOWN, at.first, at.second); Thread.sleep(millis); touch(down, MotionEvent.ACTION_UP, at.first, at.second); Thread.sleep(500) }
    private fun tapFinger(at: Pair<Float, Float>) = holdFinger(at, 40)
    /** The menu takes no focus, so it is not in the active window. */
    private fun shown(tag: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null) null else if (node.viewIdResourceName?.endsWith(tag) == true) node else (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        node(tag)?.let { return it }
        return instrumentation.uiAutomation.windows.firstNotNullOfOrNull { find(it.root) }
    }
    private fun choose(tag: String) { await(tag) { shown(tag) != null }; bounds(shown(tag)!!).let { tapFinger(it.exactCenterX() to it.exactCenterY()) } }
    private fun copy(clip: ClipData) = instrumentation.runOnMainSync { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip) }
    @org.junit.Before fun seeEveryWindow() { instrumentation.uiAutomation.run { serviceInfo = serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS } } }
    private fun finger(writes: Boolean) { context.getSharedPreferences("editor", 0).edit().putBoolean("fingerDrawing", writes).putBoolean("penSeen", true).putBoolean("fingerHold", true).commit() }

    private fun takes(layout: String, writes: Boolean) { finger(writes)
        notebook(layout, listOf(NotebookPage(strokes = word, blocks = listOf(note)), NotebookPage())) {
            val view = pages().first(); val saved = view.strokes
            holdFinger(at(view, .335f, .31f)); await("the word") { view.selectedStrokeIds == setOf("a", "b", "c") }
            assertNull(shown("hold-menu")); assertEquals("no dot", saved, view.strokes)
            // The pen writes on beside it, and lets it go.
            val from = at(view, .3f, .8f); write(from, from.first + 150f to from.second); await("a stroke") { view.strokes.size == saved.size + 1 }
            assertTrue("let go", view.selectedStrokeIds.isEmpty())
            holdFinger(at(view, .35f, .57f)); await("the note's own bar") { view.selectedBlockId == "note" }; assertEquals(saved.size + 1, view.strokes.size)
            tapFinger(at(view, .8f, .75f)); await("nothing selected") { view.selectedBlockId == null }
            // A finger also works the bar of what it took: the last button deletes.
            holdFinger(at(view, .335f, .31f)); await("the word again") { view.selectedStrokeIds.size == 3 }
            val delete = view.inkAction(CanvasAction.Delete)!!; tapFinger(at(view, delete.x, delete.y)); await("the word deleted") { view.strokes.none { it.id in setOf("a", "b", "c") } && view.strokes.any { it.id == "far" } }
        }
    }
    @Test fun aHoldTakesTheWordOrTheNote() = takes("Single Page", writes = false)
    @Test fun alsoInTheScrollLayout() = takes("Scroll", writes = false)
    @Test fun alsoWhereAFingerWrites() = takes("Single Page", writes = true)

    @Test fun barePaperOpensTheMenu() { finger(false); copy(ClipData.newHtmlText("x", "Cells divide", "<b>Cells</b> divide"))
        notebook("Single Page", listOf(NotebookPage())) {
            val view = pages().first(); val place = at(view, .5f, .4f)
            holdFinger(place); await("the menu") { shown("hold-menu") != null }; assertEquals(0, view.strokes.size)
            choose("hold-paste-copied"); await("the words") { view.texts.size == 1 }
            view.texts.single().let { assertEquals("Cells divide", it.text); assertTrue("bold kept", it.styles.isNotEmpty()); assertEquals(.5f, it.x, .03f); assertEquals(.4f, it.y, .03f) }
            tapFinger(at(view, .1f, .9f))
            holdFinger(at(view, .3f, .7f)); choose("hold-sticky"); tap("sticky-by-hand"); await("the note") { view.blocks.size == 1 }
            view.blocks.single().let { assertEquals("where it was asked", .3f, it.x + it.width / 2, .03f); assertEquals(.7f, it.y + it.height / 2, .03f) }
            tapFinger(at(view, .9f, .1f))
            holdFinger(at(view, .7f, .2f)); choose("hold-outline"); await("the outline") { node("text-field-outline") != null }
        }
    }

    @Test fun closingTheMenuLeavesNoDotAndAVideoIsHeldByItsSign() { finger(true)
        val picture = NotebookFiles(context).importVideoLink(android.net.Uri.EMPTY, VideoLink("aBcDeFgH-_1").address).single().images.single().copy(layerId = "ink", x = .2f, y = .2f, width = .6f, height = .21f)
        try { notebook("Single Page", listOf(NotebookPage(images = listOf(picture)))) {
            val view = pages().first(); holdFinger(at(view, .5f, .6f)); await("the menu") { shown("hold-menu") != null }
            tapFinger(at(view, .15f, .85f)); await("closed") { shown("hold-menu") == null }; assertEquals("no dot", 0, view.strokes.size)
            holdFinger(at(view, .5f, .305f), 1100); await("the video's bar") { view.holdable(5f, 5f).not() && view.video.let { shown("hold-menu") == null } }; assertEquals(0, view.strokes.size)
            tapFinger(at(view, .15f, .85f)); await("let go") { view.holdable(view.width * .5f, view.height * .6f) }
        } } finally { java.io.File(picture.path).delete() }
    }

    @Test fun thePenNeverOpensItAndClosesIt() { finger(false)
        notebook("Single Page", listOf(NotebookPage())) {
            val view = pages().first(); holdFinger(at(view, .5f, .4f)); await("the menu") { shown("hold-menu") != null }
            val from = at(view, .2f, .8f); write(from, from.first + 200f to from.second); await("a stroke") { view.strokes.size == 1 }
            await("closed") { shown("hold-menu") == null }
            // Held still, then moved: a stroke.
            val down = SystemClock.uptimeMillis()
            fun pen(action: Int, x: Float, y: Float) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = .1f }), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0).let { instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
            val at = at(view, .3f, .6f); pen(MotionEvent.ACTION_DOWN, at.first, at.second); Thread.sleep(1000); assertNull(shown("hold-menu"))
            for (i in 1..8) { pen(MotionEvent.ACTION_MOVE, at.first + i * 20f, at.second); Thread.sleep(16) }; pen(MotionEvent.ACTION_UP, at.first + 160f, at.second)
            await("the second stroke") { view.strokes.size == 2 }
        }
    }

    @Test fun aSwipeStillTurnsAndAnImportedPageIsPaper() { finger(false); val file = java.io.File(context.filesDir, "media/hold-page.png").apply { parentFile!!.mkdirs() }
        android.graphics.Bitmap.createBitmap(60, 96, android.graphics.Bitmap.Config.ARGB_8888).run { file.outputStream().use { compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) } }
        try { notebook("Single Page", listOf(NotebookPage(images = listOf(InkImage(path = file.path, x = 0f, y = 0f, width = 1f, height = 1f))), NotebookPage(strokes = word))) {
            val view = pages().first(); holdFinger(at(view, .5f, .4f)); await("the menu") { shown("hold-menu") != null }
            tapFinger(at(view, .1f, .9f)); await("closed") { shown("hold-menu") == null }
            drag(at(view, .8f, .5f), at(view, .15f, .5f)); await("the second page") { pages().first().strokes.size == 4 }; assertNotNull(pages().first())
        } } finally { file.delete() }
    }
}
