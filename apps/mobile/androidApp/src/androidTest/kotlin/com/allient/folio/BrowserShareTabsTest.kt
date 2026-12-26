package com.allient.folio

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** FolioDrop explains both ways to a computer: the browser, and the app for Mac and Windows. */
@RunWith(AndroidJUnit4::class)
class BrowserShareTabsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val main = Handler(Looper.getMainLooper())
    private val share = BrowserShare(instrumentation.targetContext, { main.post(it) }, NotebookFiles(instrumentation.targetContext)) { _, _ -> false }
    @Volatile private var computer = 0

    @After fun stop() = instrumentation.runOnMainSync { share.stop() }

    private fun tagged(tag: String): Rect? {
        fun look(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null || node.viewIdResourceName == tag) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it)) }
        return look(instrumentation.uiAutomation.rootInActiveWindow)?.let { node -> Rect().also(node::getBoundsInScreen) }
    }
    private fun waitFor(what: String, check: () -> Boolean) { repeat(100) { if (check()) return; Thread.sleep(50) }; throw AssertionError(what) }
    private fun tap(tag: String) {
        // The window grows and shrinks with what it holds: tap where the button came to rest.
        var at: Rect? = null
        waitFor(tag) { val before = at; at = tagged(tag); at != null && at == before }
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, at!!.exactCenterX(), at!!.exactCenterY(), 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
    }
    private fun open(note: String?, onComputer: (() -> Unit)?, test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity {
            share.update(listOf(Notebook(id = "a", title = "A", pages = listOf(NotebookPage()))), LibrarySettings(), note); share.show(note)
            it.setContent { BrowserShareUi(share, onComputer = onComputer) }
        }
        waitFor("the window") { tagged("browser-share-close") != null }
        test()
    }

    @Test fun theSecondTabLeadsToTheComputerScreen() = open(null, { computer++ }) {
        assertNull(tagged("browser-share-app-start"))
        tap("browser-share-tab-app"); waitFor("the steps") { tagged("browser-share-download") != null }
        tap("browser-share-tab-browser"); waitFor("the browser again") { tagged("browser-share-download") == null }
        tap("browser-share-tab-app"); tap("browser-share-app-start"); waitFor("the computer screen") { computer == 1 }
        assertEquals(1, computer)
    }

    @Test fun oneNoteHasNoTabsBecauseTheAppGetsAllOfThem() = open("a", { computer++ }) { assertNull(tagged("browser-share-tab-app")) }
    @Test fun withoutAComputerScreenThereIsNoTab() = open(null, null) { assertNull(tagged("browser-share-tab-app")) }
}
