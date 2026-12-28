package com.allient.folio

import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.WhatsNew
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val preferences = instrumentation.targetContext.getSharedPreferences("home-preferences", Context.MODE_PRIVATE)
    private val savedField = preferences.getString("profession", null)

    @After fun tearDown() { preferences.edit().putInt("whats_new_seen", WhatsNew.RELEASE).apply { if (savedField == null) remove("profession") else putString("profession", savedField) }.commit() }

    @Test fun onlyAnUpdateHasSomethingToTell() {
        assertTrue("From a version that never told anything", WhatsNew.due(null, updated = true))
        assertFalse("Fresh install", WhatsNew.due(null, updated = false))
        assertTrue(WhatsNew.due(WhatsNew.RELEASE - 1, updated = true))
        assertFalse(WhatsNew.due(WhatsNew.RELEASE, updated = true))
    }

    @Test fun itIsShownOnce() {
        preferences.edit().putInt("whats_new_seen", WhatsNew.RELEASE - 1).putString("profession", "general").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            await("What's new") { find { it.text?.toString() == "Got it" } != null }
            var button = requireNotNull(find { it.text?.toString() == "Got it" })
            while (!button.isClickable) button = requireNotNull(button.parent)
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("the library") { find { it.text?.toString() == "Got it" } == null && (tag("home-toggle-sidebar") ?: tag("sidebar-preferences")) != null }
        }
        assertEquals(WhatsNew.RELEASE, preferences.getInt("whats_new_seen", 0))
        ActivityScenario.launch(MainActivity::class.java).use {
            await("the library") { (tag("home-toggle-sidebar") ?: tag("sidebar-preferences")) != null }
            Thread.sleep(3500)
            assertNull(find { it.text?.toString() == "Got it" })
        }
    }

    private fun tag(tag: String) = find { it.viewIdResourceName?.endsWith(tag) == true }

    /** A dialog is a window of its own, where the test tags are no resource ids: its button is found by its text. */
    private fun find(wanted: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            wanted(node) -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { search(node.getChild(it)) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return search(instrumentation.uiAutomation.rootInActiveWindow)
    }

    private fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(300) }
    }
}
