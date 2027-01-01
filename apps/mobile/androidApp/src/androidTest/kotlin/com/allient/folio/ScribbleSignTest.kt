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

/** While Scribble to erase is on, the top bar says so; the first erased ink is explained, and both turn it off (issue #43). */
class ScribbleSignTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private val savedEditor = editor.all.toMap()
    private lateinit var screen: ActivityScenario<out Activity>
    private val id = "scribble-${UUID.randomUUID()}"

    @Before fun setUp() {
        instrumentation.uiAutomation.run { serviceInfo = serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS } }
        editor.edit().putBoolean("penSeen", true).putBoolean("liveBeautify", false).putBoolean("fingerDrawing", false)
            .putBoolean(ScribbleErase.ON, true).remove(ScribbleErase.EXPLAINED).remove(ScribbleErase.UNSIGNED).commit()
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

    @Test fun theFirstErasedInkIsExplainedAndUndoBringsItBack() = notebook("Single Page") {
        assertTrue("Said while on", node(SIGN) != null)
        assertTrue("Nothing to explain yet", node("scribble-note") == null)
        write(); scribble()
        await("the note") { node("scribble-note") != null }
        assertEquals(0, strokes())
        tap("scribble-note-undo")
        await("the ink back") { strokes() == 1 }
        await("the note closed") { node("scribble-note") == null }
        scribble(); await("it erases again") { strokes() == 0 }
        Thread.sleep(600); assertTrue("Explained once", node("scribble-note") == null)
        tap(SIGN); tap("scribble-off")
        await("no sign") { node(SIGN) == null }
        write(); scribble()
        assertEquals("Off: the scribble is ink", 2, strokes())
        Thread.sleep(500); assertTrue(!editor.getBoolean(ScribbleErase.ON, true))
    }

    @Test fun theSignCanBeHiddenWhileItGoesOnErasing() = notebook("Single Page") {
        tap(SIGN); tap("scribble-hide"); await("no sign") { node(SIGN) == null }
        write(); scribble(); assertEquals("still erases", 0, strokes()); Thread.sleep(500); assertTrue("and says nothing", node("scribble-note") == null)
        assertTrue(editor.getBoolean(ScribbleErase.ON, false))
        val scribble = ScribbleErase(editor); assertTrue(!scribble.signed); scribble.turn(false); scribble.turn(true); assertTrue("turned on anew, it shows", scribble.signed)
    }

    @Test fun theNoteTurnsItOffInTheScrollLayout() = notebook("Scroll") {
        write(); scribble()
        tap("scribble-note-off")
        await("no sign") { node(SIGN) == null }
        assertTrue("No note", node("scribble-note") == null)
        write(); scribble()
        assertEquals("Off: the scribble is ink", 2, strokes())
    }

    @Test fun writingOnClosesTheNoteAndItComesBackNextTime() = notebook("Single Page") {
        write(); scribble(); await("the note") { node("scribble-note") != null }
        write(); await("the note closed") { node("scribble-note") == null }
        assertEquals("The pen wrote under the note", 1, strokes())
        scribble(); await("the note again") { node("scribble-note") != null }
    }

    private fun strokes(): Int { var count = 0; screen.onActivity { }; pages().first().let { view -> instrumentation.runOnMainSync { count = view.strokes.size } }; return count }
    private fun pen() = pages().first().let { view -> instrumentation.runOnMainSync { view.brush = brushes.first { it.name == "Pen" }.copy(width = 4f) } }
    private fun line(points: List<Pair<Float, Float>>) {
        pen()
        val metrics = context.resources.displayMetrics
        fun at(p: Pair<Float, Float>) = p.first * metrics.widthPixels to 700f + p.second * metrics.widthPixels
        val down = SystemClock.uptimeMillis()
        at(points.first()).let { (x, y) -> touch(down, MotionEvent.ACTION_DOWN, x, y, pen = true) }
        points.zipWithNext { a, b -> for (s in 1..5) { Thread.sleep(6)
            at(a.first + (b.first - a.first) * s / 5 to a.second + (b.second - a.second) * s / 5).let { (x, y) -> touch(down, MotionEvent.ACTION_MOVE, x, y, pen = true) } } }
        at(points.last()).let { (x, y) -> touch(down, MotionEvent.ACTION_UP, x, y, pen = true) }
        Thread.sleep(500)
    }
    private fun write() = line(listOf(.45f to 0f, .55f to .08f))
    private fun scribble() = line(List(9) { (if (it % 2 == 0) .38f else .62f) to it * .01f })

    private fun notebook(layout: String, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Scribble probe", updatedAt = System.currentTimeMillis() + 100_000,
            pages = List(3) { NotebookPage() }))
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
        // The note is a window that never takes the focus, so the active window alone would miss it.
        return find(instrumentation.uiAutomation.rootInActiveWindow) ?: instrumentation.uiAutomation.windows.firstNotNullOfOrNull { find(it.root) }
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

    private companion object { const val SIGN = "action-scribble-to-erase" }
}
