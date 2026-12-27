package com.allient.folio

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** The mini browser in the editor (issue #36): beside the note, as a small window, and what passes between them. */
class WebPanelDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private val savedEditor = editor.all.toMap()
    private lateinit var screen: ActivityScenario<out Activity>
    private val id = "web-panel-${UUID.randomUUID()}"

    @Before fun setUp() {
        editor.edit().putBoolean("penSeen", true).putBoolean("liveBeautify", false).remove(PageFitChoice.KEY).remove("webFloating").remove("webPortion")
            .remove("webX").remove("webY").remove("webWidth").remove("webHeight").commit()
        portrait()
    }

    @After fun tearDown() {
        portrait()
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id })
        restore(editor, savedEditor)
    }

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

    private fun openWeb() {
        tap("rail-more"); await("the tools") { node("more-tools") != null }; Thread.sleep(500)
        repeat(12) { if (node("rail-web")?.let { bounds(it).height() > 30 } != true) { val b = bounds(node("more-tools")!!); drag(b.exactCenterX() to b.exactCenterY(), b.exactCenterX() to b.exactCenterY() - 250f) } }
        tap("rail-web"); await("the panel") { node("web-panel") != null && web() != null }; Thread.sleep(1000)
    }
    private fun show(body: String) {
        instrumentation.runOnMainSync { web()!!.loadDataWithBaseURL("https://folio.test/", "<html><head><meta name=viewport content='width=device-width'></head><body>$body</body></html>", "text/html", "utf-8", "https://folio.test/") }
        Thread.sleep(1500)
    }
    /** The system's bar over the words is a window tests can't see into, so its button is pressed from here. */
    private fun addSelection() {
        instrumentation.runOnMainSync {
            val bar = web()!!.startActionMode(object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true
                override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
                override fun onDestroyActionMode(mode: ActionMode) = Unit
            }, ActionMode.TYPE_FLOATING)!!
            val add = (0 until bar.menu.size()).map(bar.menu::getItem).single { it.title == context.getString(R.string.web_add_to_note) }
            bar.menu.performIdentifierAction(add.itemId, 0)
        }
    }
    private fun title(): String { var title = ""; instrumentation.runOnMainSync { title = web()?.title.orEmpty() }; return title }
    private fun pressPage() {
        val at = IntArray(2); instrumentation.runOnMainSync { web()!!.getLocationOnScreen(at) }
        val density = context.resources.displayMetrics.density; val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at[0] + 60 * density, at[1] + 30 * density); Thread.sleep(60); touch(down, MotionEvent.ACTION_UP, at[0] + 60 * density, at[1] + 30 * density)
    }
    private fun web(): NoteWebView? {
        var found: NoteWebView? = null
        fun walk(view: View) { if (view is NoteWebView) found = view; if (view is ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        val look = { screen.onActivity { walk(it.window.decorView) } }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) android.view.inspector.WindowInspector.getGlobalWindowViews().forEach(::walk) else look()
        return found
    }

    private fun notebook(layout: String, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Web panel probe", updatedAt = System.currentTimeMillis() + 100_000,
            pages = List(3) { NotebookPage(texts = listOf(InkText(text = "$it", x = .05f, y = .02f, size = 12f))) }))
        editor.edit().putString("pageLayout", layout).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            screen = scenario
            tap("notebook-$id")
            await("editor") { pages().isNotEmpty() }
            Thread.sleep(1500)
            block()
        }
    }

    private fun pages(): List<InkCanvasView> {
        val found = mutableListOf<InkCanvasView>()
        fun walk(view: View) { if (view is InkCanvasView && view.isShown && view.width > 0) found += view; if (view is ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        screen.onActivity { walk(it.window.decorView) }
        return found
    }

    private fun portrait() = rotate(landscape = false)
    private fun landscape() = rotate(landscape = true)
    private fun rotate(landscape: Boolean) {
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            instrumentation.uiAutomation.setRotation(rotation); Thread.sleep(1800)
            val display = context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)
            @Suppress("DEPRECATION") val size = android.graphics.Point().also(display::getRealSize)
            if ((size.x > size.y) == landscape) return
        }
        error("The display does not turn")
    }

    private fun node(tag: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            node.viewIdResourceName?.endsWith(tag) == true -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        // A scrolled list can stay in the cache as it was.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
    private fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(200) }
    }
    private fun tap(tag: String) {
        await(tag) { node(tag) != null }
        val at = bounds(requireNotNull(node(tag)))
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
    }
    private fun drag(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, from.first, from.second)
        for (step in 1..12) { Thread.sleep(16); touch(down, MotionEvent.ACTION_MOVE, from.first + (to.first - from.first) * step / 12, from.second + (to.second - from.second) * step / 12) }
        touch(down, MotionEvent.ACTION_UP, to.first, to.second); Thread.sleep(700)
    }
    private fun touch(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }
    private fun restore(preferences: android.content.SharedPreferences, saved: Map<String, *>) = preferences.edit().clear().apply {
        saved.forEach { (key, value) -> when (value) {
            is String -> putString(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value)
            is Float -> putFloat(key, value); is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        } }
    }.commit()
}
