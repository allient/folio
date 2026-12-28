package com.allient.folio

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** The Ruler button always puts a ruler on the screen, in both page layouts and after changing pages (issue #41). */
class RulerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private val savedEditor = editor.all.toMap()
    private lateinit var screen: ActivityScenario<out Activity>
    private val id = "ruler-${UUID.randomUUID()}"

    @Before fun setUp() {
        // Ruler first in the rail, so it shows without scrolling on every device.
        editor.edit().putBoolean("penSeen", true).putBoolean("liveBeautify", false).putBoolean("fingerDrawing", false).putString("railOrder", "Ruler").commit()
        // Portrait, whichever way the device's own screen lies.
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            instrumentation.uiAutomation.setRotation(rotation); Thread.sleep(1500)
            val picture = instrumentation.uiAutomation.takeScreenshot()
            val portrait = picture.height > picture.width; picture.recycle()
            if (portrait) break
        }
    }

    @After fun tearDown() {
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id })
        restore(editor, savedEditor)
    }

    @Test fun itStaysWhenThePageChanges() = notebook("Single Page") {
        assertTrue("Nothing yet", !seen())
        ruler(); await("the ruler") { seen() }
        tap("action-next-page"); Thread.sleep(1200); assertTrue("On the next page", seen())
        ruler(); await("no ruler") { !seen() }
    }

    @Test fun itShowsInTheScrollLayoutWhereverTheDocumentIs() = notebook("Scroll") {
        assertTrue("Nothing yet", !seen())
        ruler(); await("the ruler") { seen() }
        // It stays in its place on the screen while the pages move under it.
        val shared = shared(); val y = shared.ruler.cy
        val x = shared.origin.x + shared.ruler.cx
        val top = where(pages().first()).top
        swipe(x, 1700f, 1200f); Thread.sleep(1500)
        assertTrue("The pages moved", where(pages().first()).top != top)
        assertEquals(y, shared.ruler.cy, 1f); assertTrue(seen())
        ruler(); await("no ruler") { !seen() }
        ruler(); await("the ruler again") { seen() }
    }

    @Test fun aFingerMovesItAndNotThePagesInTheScrollLayout() = notebook("Scroll") {
        ruler(); await("the ruler") { seen() }
        val shared = shared(); val y = shared.ruler.cy; val top = where(pages().first()).top
        val x = shared.origin.x + shared.ruler.cx + shared.ruler.thickness * 1.2f
        swipe(x, shared.origin.y + y, shared.origin.y + y + 200f); Thread.sleep(800)
        assertEquals("It follows the finger", y + 200f, shared.ruler.cy, 5f)
        assertEquals("The pages stay", top, where(pages().first()).top)
        assertTrue(seen())
    }

    @Test fun thePenFollowsItsEdgeInTheScrollLayout() = notebook("Scroll") {
        // Off the top of the document, so a page's own coordinates are not the ruler's.
        swipe(context.resources.displayMetrics.widthPixels * .6f, 1700f, 1300f); Thread.sleep(1500)
        ruler(); await("the ruler") { seen() }
        val shared = shared(); val edge = shared.origin.y + shared.ruler.cy + shared.ruler.thickness / 2f
        val left = shared.origin.x + 200f
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, left, edge + 12f, pen = true)
        for (step in 1..20) { Thread.sleep(12); touch(down, MotionEvent.ACTION_MOVE, left + step * 20f, edge + 12f + (step % 5) * 6f, pen = true) }
        touch(down, MotionEvent.ACTION_UP, left + 400f, edge + 12f, pen = true)
        await("the stroke") { pages().any { it.strokes.isNotEmpty() } }
        val view = pages().first { it.strokes.isNotEmpty() }
        val heights = view.strokes.single().points.map { where(view).top + it.y * view.width * view.pageAspect * view.zoom }
        assertEquals("On the edge", edge, heights.average().toFloat(), 4f)
        assertTrue("Straight: ${heights.min()} to ${heights.max()}", heights.max() - heights.min() < 3f)
    }

    // Issue #47: the zero is marked, and what lies under the ruler shows while it is moved.
    @Test fun itsZeroIsMarkedAndItIsSeeThroughWhileHeldInTheScrollLayout() = notebook("Scroll", paper = "dark") {
        zeroAndHolding { shared().let { Triple(it.ruler, it.origin.x, it.origin.y) } }
    }

    @Test fun itsZeroIsMarkedAndItIsSeeThroughWhileHeldOnASinglePage() = notebook("Single Page", paper = "dark") {
        zeroAndHolding { pages().first().let { view -> where(view).let { Triple(view.ruler, it.left.toFloat(), it.top.toFloat()) } } }
    }

    private fun zeroAndHolding(place: () -> Triple<Ruler, Float, Float>) {
        ruler(); Thread.sleep(700)
        val (ruler, left, top) = place()
        val x = left + ruler.cx + ruler.thickness * .7f; val y = top + ruler.cy
        // On dark paper: the lightest pixel of a stretch of the band between the buttons and a handle is its own fill.
        fun fill(): Int = picture { p -> (0..40).maxOf { android.graphics.Color.red(p.getPixel((x - 40 + it * 2).toInt(), (top + ruler.cy).toInt())) } }
        fun marked(): Boolean = picture { p ->
            listOf(0f, -.4f, .4f).all { across ->
                val c = p.getPixel((left + ruler.cx).toInt(), (top + ruler.cy + across * ruler.thickness).toInt())
                android.graphics.Color.green(c) - android.graphics.Color.red(c) > 40
            }
        }
        assertTrue("Zero is marked at both edges and in the middle", marked())
        val resting = fill()
        assertTrue("Solid at rest: $resting", resting > 200)
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, x, y); touch(down, MotionEvent.ACTION_MOVE, x, y + 40f); Thread.sleep(500)
        val held = fill(); val markedHeld = marked()
        touch(down, MotionEvent.ACTION_UP, x, y + 40f); Thread.sleep(500)
        assertTrue("See-through while held: $held, at rest $resting", held < resting - 60)
        assertTrue("Zero stays marked while held", markedHeld)
        assertEquals("Solid again when let go", resting.toFloat(), fill().toFloat(), 6f)
    }

    private fun <T> picture(read: (android.graphics.Bitmap) -> T): T {
        val picture = instrumentation.uiAutomation.takeScreenshot()
        return try { read(picture) } finally { picture.recycle() }
    }

    private fun shared() = requireNotNull(pages().first().documentRuler)
    /** Whether the ruler is really on the screen: a wide band of its own colour, whatever the page is showing. */
    private fun seen(): Boolean {
        val picture = instrumentation.uiAutomation.takeScreenshot()
        val left = where(pages().first()).left.coerceAtLeast(0) + 20
        val rows = (300 until picture.height - 40 step 6).count { y ->
            val row = (left until picture.width - 20 step 7).map { picture.getPixel(it, y) }
            row.count { android.graphics.Color.blue(it) - android.graphics.Color.red(it) in 3..9 && android.graphics.Color.red(it) > 225 } > row.size / 3
        }
        picture.recycle()
        return rows > 6
    }
    private fun where(view: View) = IntArray(2).let { at -> instrumentation.runOnMainSync { view.getLocationOnScreen(at) }; Rect(at[0], at[1], at[0] + view.width, at[1] + view.height) }

    private fun notebook(layout: String, paper: String = "", block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Ruler probe", updatedAt = System.currentTimeMillis() + 100_000,
            pages = List(3) { NotebookPage(paperColor = paper, texts = listOf(InkText(text = "$it", x = .05f, y = .02f, size = 12f))) }))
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
    /** The ruler's button: in the bar while it is on, else among All tools ("rail-add"). */
    private fun ruler() {
        if (node("rail-ruler") == null) { tap("rail-add"); await("all tools") { node("rail-ruler") != null }; Thread.sleep(500) }
        tap("rail-ruler"); Thread.sleep(500)
    }
    private fun tap(tag: String) {
        await(tag) { node(tag) != null }
        val at = bounds(requireNotNull(node(tag)))
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
    }
    private fun swipe(x: Float, from: Float, to: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, x, from)
        for (step in 1..12) { Thread.sleep(16); touch(down, MotionEvent.ACTION_MOVE, x, from + (to - from) * step / 12) }
        touch(down, MotionEvent.ACTION_UP, x, to)
    }
    private fun touch(down: Long, action: Int, x: Float, y: Float, pen: Boolean = false) {
        val finger = MotionEvent.PointerProperties().apply { id = 0; toolType = if (pen) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER }
        val place = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = .1f }
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(finger), arrayOf(place), 0, 0, 1f, 1f, 0, 0,
            if (pen) InputDevice.SOURCE_STYLUS or InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_TOUCHSCREEN, 0)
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
