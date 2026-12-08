package com.allient.folio

import android.view.InputDevice
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotebookPenKeyTest {
    /** The Lenovo Tab Pen Plus sends its keys on release only, so the notebook's activity must forward releases too (issue #8). */
    @Test
    fun aReleaseOnlyPenKeyReachesTheOpenNotebook() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val previous = PenAwayKeys.handler
                val seen = mutableListOf<PenKey>()
                PenAwayKeys.handler = { seen += it; true }
                try {
                    listOf(600, 601, 603).forEach { code ->
                        activity.dispatchKeyEvent(KeyEvent(1, 1, KeyEvent.ACTION_UP, code, 0, 0, -1, 0, 0, InputDevice.SOURCE_STYLUS))
                    }
                } finally { PenAwayKeys.handler = previous }
                assertEquals(listOf(PenKey.Primary, PenKey.Secondary, PenKey.LongPress), seen)
            }
        }
    }

    /** A pen button acts on release in a notebook too, once, through the activity's key-down and key-up. */
    @Test
    fun aPenButtonsPageKeyActsOnceWhenItIsLetGo() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val previous = PenAwayKeys.handler
                val seen = mutableListOf<PenKey>()
                PenAwayKeys.handler = { seen += it; true }
                try {
                    fun send(action: Int) = activity.dispatchKeyEvent(KeyEvent(300, 300, action, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0, -1, 0, 0,
                        InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS))
                    send(KeyEvent.ACTION_DOWN)
                    assertEquals(emptyList<PenKey>(), seen)
                    send(KeyEvent.ACTION_UP)
                } finally { PenAwayKeys.handler = previous }
                assertEquals(listOf(PenKey.Primary), seen)
            }
        }
    }

    /** A focused control that used a page key's press keeps it: the release must not turn the page as well. */
    @Test
    fun aPageKeyAFocusedViewConsumedDoesNotAlsoTurnThePage() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val previous = PenAwayKeys.handler
            val seen = mutableListOf<PenKey>()
            lateinit var view: android.view.View
            scenario.onActivity { activity ->
                view = android.view.View(activity).apply {
                    isFocusable = true; isFocusableInTouchMode = true
                    setOnKeyListener { _, _, event -> event.action == KeyEvent.ACTION_DOWN }
                }
                activity.setContentView(view)
            }
            // A view takes focus only once it has a size.
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                PenAwayKeys.handler = { seen += it; true }
                try {
                    org.junit.Assert.assertTrue(view.requestFocus())
                    fun send(action: Int, time: Long) = activity.dispatchKeyEvent(KeyEvent(time, time, action, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD))
                    send(KeyEvent.ACTION_DOWN, 100); send(KeyEvent.ACTION_UP, 100)
                    assertEquals(emptyList<PenKey>(), seen)
                    // A press Android dropped on the way out of touch mode still acts on its release.
                    send(KeyEvent.ACTION_UP, 200)
                } finally { PenAwayKeys.handler = previous }
                assertEquals(listOf(PenKey.NextPage), seen)
            }
        }
    }
}
