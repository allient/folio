package com.allient.folio

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

/** The person's own colours in the pen settings: used with a tap, taken off the list with Edit. */
class MyInkColoursTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val store = InkColourStore(context)
    private lateinit var before: List<Int>

    @Before fun keepTheList() { onMain { before = store.read(); before.forEach(store::remove) } }
    @After fun giveTheListBack() {
        onMain { store.read().forEach(store::remove); before.forEach { store.add(it) } }
        // The process ends with the run, before a save in the background would.
        context.getSharedPreferences("editor", Context.MODE_PRIVATE).edit().commit()
    }

    @Test fun aSavedColourIsUsedWithItsPensOpacityAndLeavesTheListButNotThePen() {
        val brush = mutableStateOf(BrushStyle("Pen", 3f, 0x80252525.toInt()))
        onMain { store.add(0xFF12AB34.toInt()); store.add(0xFF5601EF.toInt()) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent {
                Column(Modifier.safeDrawingPadding().width(340.dp).verticalScroll(rememberScrollState()).semantics { testTagsAsResourceId = true }) {
                    BrushSettings(brush.value, listOf(brush.value), { changed -> brush.value = changed }, {}, {})
                }
            } }
            click("my-color-12AB34")
            assertEquals("A tap uses the colour and keeps the opacity", 0x8012AB34.toInt(), brush.value.color)
            click("my-colors-edit"); click("my-color-12AB34")
            assertEquals("With Edit on, a tap removes it", listOf(0x5601EF), onMain { store.read() })
            assertEquals("The pen keeps its colour", 0x8012AB34.toInt(), brush.value.color)
            click("my-colors-edit"); click("my-color-5601EF")
            assertEquals("Done goes back to picking", 0x805601EF.toInt(), brush.value.color)
        }
        assertEquals("What is on disk is the list", "5601ef", context.getSharedPreferences("editor", Context.MODE_PRIVATE).getString("ink-colours", null))
    }

    @Test fun aDragReordersWhileEditingAndALongPressGoesStraightIntoIt() {
        val brush = mutableStateOf(BrushStyle("Pen", 3f, 0xFF252525.toInt()))
        // Ten colours: the second row holds the last two.
        val colours = (1..10).map { 0x102030 + it * 0x0A0B0C }
        onMain { colours.forEach { store.add(it) } }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent {
                // Away from the edge, where Android takes a sideways drag as Back.
                Column(Modifier.safeDrawingPadding().padding(start = 120.dp).width(340.dp).verticalScroll(rememberScrollState()).semantics { testTagsAsResourceId = true }) {
                    BrushSettings(brush.value, listOf(brush.value), { changed -> brush.value = changed }, {}, {})
                }
            } }
            drag(colours[0], colours[2], hold = false)
            assertEquals("Without Edit a quick drag does nothing", colours, onMain { store.read() })
            click("my-colors-edit")
            drag(colours[0], colours[2], hold = false)
            val moved = listOf(colours[1], colours[2], colours[0]) + colours.drop(3)
            assertEquals("Dragged two places on", moved, onMain { store.read() })
            drag(colours[9], colours[1], hold = false)
            assertEquals("Dragged from the second row to the front", listOf(colours[9]) + moved.dropLast(1), onMain { store.read() })
            click("my-colors-edit")
            drag(colours[9], colours[1], hold = true)
            assertEquals("Held, then dragged", listOf(colours[1], colours[9]) + moved.drop(1).dropLast(1), onMain { store.read() })
            assertEquals("No drag picks a colour", 0xFF252525.toInt(), brush.value.color)
        }
    }

    /** One finger from the middle of [from] to the middle of [to]; [hold] waits for the long press first. */
    private fun drag(from: Int, to: Int, hold: Boolean) {
        fun middle(colour: Int): android.graphics.Rect = android.graphics.Rect().also { waitFor("my-color-%06X".format(colour)).run { refresh(); getBoundsInScreen(it) } } // refresh: the node keeps where it was before a move
        val a = middle(from); val b = middle(to); val down = SystemClock.uptimeMillis()
        fun send(action: Int, t: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, a.exactCenterX() + (b.exactCenterX() - a.exactCenterX()) * t, a.exactCenterY() + (b.exactCenterY() - a.exactCenterY()) * t, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, 0f)
        if (hold) Thread.sleep(900)
        for (step in 1..15) { send(MotionEvent.ACTION_MOVE, step / 15f); Thread.sleep(16) }
        send(MotionEvent.ACTION_UP, 1f)
        Thread.sleep(400); instrumentation.waitForIdleSync()
    }

    private fun <T> onMain(block: () -> T): T { var result: Result<T>? = null; instrumentation.runOnMainSync { result = runCatching(block) }; return result!!.getOrThrow() }

    private fun click(tag: String) {
        waitFor(tag).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(400); instrumentation.waitForIdleSync()
    }

    private fun waitFor(tag: String): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + 8_000
        var node: AccessibilityNodeInfo? = null
        while (node == null && SystemClock.uptimeMillis() < end) { node = find(instrumentation.uiAutomation.rootInActiveWindow, tag); if (node == null) Thread.sleep(100) }
        assertNotNull("$tag is on screen", node)
        return node!!
    }

    private fun find(node: AccessibilityNodeInfo?, tag: String): AccessibilityNodeInfo? {
        if (node == null || node.viewIdResourceName == tag) return node
        for (i in 0 until node.childCount) find(node.getChild(i), tag)?.let { return it }
        return null
    }
}
