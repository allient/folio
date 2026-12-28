package com.allient.folio

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mini browser in the editor (issue #36): beside the note, as a small window, and what passes between them. */
class WebPanelDeviceTest : WebPanelScreen() {
    @Test fun besideTheNoteThePageKeepsItsShape() = notebook("Single Page") {
        val full = pages().single().pageAspect; val saved = FullPageShape.read(editor, context); val tall = pages().single().height
        openWeb()
        assertTrue("The note makes room", pages().single().height < tall * .6f)
        assertEquals("not squashed", full, pages().single().pageAspect, .01f)
        assertEquals("the pane is not the full page", saved, FullPageShape.read(editor, context))
        // The bar gives the web more room.
        val before = bounds(node("web-panel")!!); val bar = bounds(node("web-divider")!!)
        drag(bar.exactCenterX() to bar.exactCenterY(), bar.exactCenterX() to bar.exactCenterY() + 250f)
        assertEquals(before.height() + 250f, bounds(node("web-panel")!!).height().toFloat(), 20f)
        landscape(); Thread.sleep(800)
        val panel = bounds(node("web-panel")!!); val note = Rect().also { r -> pages().single().let { v -> instrumentation.runOnMainSync { v.getGlobalVisibleRect(r) } } }
        assertTrue("side by side", panel.left >= note.right && panel.top < note.bottom)
        assertEquals(full, pages().single().pageAspect, .01f)
        assertEquals(saved, FullPageShape.read(editor, context))
        tap("action-web-close"); Thread.sleep(800)
        assertNull(web())
        assertEquals(saved, FullPageShape.read(editor, context))
    }

    @Test fun theSmallWindowMovesGrowsAndIsRemembered() = notebook("Single Page") {
        val tall = pages().single().height
        openWeb()
        val view = web()
        tap("action-web-window"); Thread.sleep(800)
        assertEquals("the same page goes on", view, web())
        assertEquals("The note has all the room again", tall, pages().single().height)
        val before = bounds(node("web-panel")!!)
        val grip = bounds(node("web-move")!!)
        drag(grip.exactCenterX() to grip.exactCenterY(), grip.exactCenterX() - 200f to grip.exactCenterY() + 300f)
        val moved = bounds(node("web-panel")!!)
        assertEquals(before.left - 200f, moved.left.toFloat(), 24f); assertEquals(before.top + 300f, moved.top.toFloat(), 24f); assertEquals(before.width(), moved.width())
        val corner = bounds(node("web-resize")!!)
        drag(corner.exactCenterX() to corner.exactCenterY(), corner.exactCenterX() + 120f to corner.exactCenterY() + 150f)
        val grown = bounds(node("web-panel")!!)
        assertEquals(moved.width() + 120f, grown.width().toFloat(), 24f); assertEquals(moved.height() + 150f, grown.height().toFloat(), 24f)
        assertEquals("its corner stays", moved.left.toFloat(), grown.left.toFloat(), 4f); assertEquals(moved.top.toFloat(), grown.top.toFloat(), 4f)
        tap("action-web-close"); Thread.sleep(500); openWeb()
        assertEquals("remembered", grown.left.toFloat(), bounds(node("web-panel")!!).left.toFloat(), 4f)
    }

    /** With a Fit chosen, the pages were small for a frame when the web left the note's room, and the next page became the open one. */
    @Test fun undoOutlivesTheChangesOfRoom() {
        editor.edit().putString(PageFitChoice.KEY, PageFit.HEIGHT).commit()
        notebook("Scroll") {
            openWeb()
            show("<p id=a>one</p>")
            instrumentation.runOnMainSync { web()!!.evaluateJavascript("getSelection().selectAllChildren(document.getElementById('a'))", null) }
            addSelection(); Thread.sleep(500)
            fun undoIsOn() = node("action-undo")?.isEnabled == true
            assertTrue("one step to undo", undoIsOn())
            tap("action-web-window"); Thread.sleep(1200); assertTrue("as a window", undoIsOn())
            tap("action-web-beside"); Thread.sleep(1200); assertTrue("beside", undoIsOn())
            tap("action-web-close"); Thread.sleep(1200); assertTrue("closed", undoIsOn())
        }
    }

    @Test fun aWebsiteGetsThePageOnlyWhenItIsChosen() = notebook("Scroll") {
        openWeb()
        show("<input type=file accept='image/*' onchange='const f=this.files[0];document.title=f.name+\"|\"+f.type+\"|\"+(f.size>0)' style='display:block;width:300px;height:150px'>")
        pressPage(); await("the question") { node("web-file") != null }
        tap("web-file-page")
        await("the picture") { title().contains("|") }
        assertEquals("page.png|image/png|true", title())
        // Cancelled: the page gets nothing, and may ask again.
        pressPage(); await("the question") { node("web-file") != null }
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); Thread.sleep(700)
        pressPage(); await("the question again") { node("web-file") != null }
    }

    @Test fun selectedWordsBecomeATextBox() = notebook("Single Page") {
        openWeb()
        show("<p id=a style='font-size:40px'>Mitochondria make energy</p>")
        instrumentation.runOnMainSync { web()!!.evaluateJavascript("getSelection().selectAllChildren(document.getElementById('a'))", null) }
        addSelection()
        await("the text on the page") { pages().single().texts.any { it.text == "Mitochondria make energy" } }
    }

    /** In the Scroll layout a page view is taller than the room beside the web: its own middle can be off the screen. */
    @Test fun selectedWordsLandWhereTheyShow() = notebook("Scroll") {
        openWeb()
        show("<p id=a style='font-size:40px'>energy</p>")
        instrumentation.runOnMainSync { web()!!.evaluateJavascript("getSelection().selectAllChildren(document.getElementById('a'))", null) }
        addSelection()
        await("the text on the page") { pages().any { v -> v.texts.any { it.text == "energy" } } }
        val view = pages().first { v -> v.texts.any { it.text == "energy" } }; val text = view.texts.single { it.text == "energy" }; val shown = Rect()
        instrumentation.runOnMainSync { view.getLocalVisibleRect(shown) }
        assertTrue("part of the page is off the screen", shown.height() < view.height)
        assertTrue("${text.y * view.height} is in $shown", text.y * view.height > shown.top && text.y * view.height < shown.bottom - 40)
    }
}
