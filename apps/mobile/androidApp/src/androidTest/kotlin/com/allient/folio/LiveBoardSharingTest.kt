package com.allient.folio

import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Live boards is a screen of its own: that notes are shown elsewhere is said there too, beside the board and not on it. */
@RunWith(AndroidJUnit4::class)
class LiveBoardSharingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val main = Handler(Looper.getMainLooper())
    private val computer = ComputerLink(context, { main.post(it) }) { _, _ -> false }
    private val browser = BrowserShare(context, { main.post(it) }, NotebookFiles(context)) { _, _ -> false }
    private val board = LiveBoardStore(context).create("Sharing test")

    private fun onMain(work: () -> Unit) = instrumentation.runOnMainSync(work)
    @After fun clean() { onMain { computer.stop(); browser.stop() }; LiveBoardStore(context).delete(board.id) }

    private fun find(matches: (AccessibilityNodeInfo) -> Boolean): Rect? {
        fun look(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null || matches(node)) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it)) }
        return look(instrumentation.uiAutomation.rootInActiveWindow)?.let { node -> Rect().also(node::getBoundsInScreen) }
    }
    private fun tagged(tag: String) = find { it.viewIdResourceName == tag }
    private fun waitFor(what: String, check: () -> Boolean) { repeat(100) { if (check()) return; Thread.sleep(50) }; throw AssertionError(what) }
    private fun tap(at: Rect) {
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, at.exactCenterX(), at.exactCenterY(), 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
    }

    @Test fun bothSignsShowBesideTheBoardAndStopTheirSharing() {
        ActivityScenario.launch<LiveBoardActivity>(Intent(context, LiveBoardActivity::class.java).putExtra(LiveBoardActivity.EXTRA_BOARD_ID, board.id)).use {
            val back = context.getString(R.string.board_back_to_boards)
            waitFor("the board") { find { it.contentDescription == back } != null }
            assertNull(tagged("computer-link-sign"))
            onMain { computer.start(); browser.update(emptyList(), LibrarySettings(), null); browser.start() }
            for ((tag, running) in listOf<Pair<String, () -> Boolean>>("computer-link" to { computer.running }, "browser-share" to { browser.running })) {
                waitFor("the sign of $tag") { tagged("$tag-sign") != null }
                // The board moves down as the strip appears: the two places are read a moment apart, so wait until they settle.
                waitFor("the sign beside the board's own bar") { val sign = tagged("$tag-sign"); val bar = find { it.contentDescription == back }; sign != null && bar != null && sign.bottom <= bar.top }
                assertTrue(running()); tap(tagged("$tag-stop")!!)
                waitFor("$tag stops") { !running() && tagged("$tag-sign") == null }
            }
            assertFalse(computer.running || browser.running)
        }
    }
}
