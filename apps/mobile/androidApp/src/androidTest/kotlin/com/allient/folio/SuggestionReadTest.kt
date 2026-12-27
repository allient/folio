package com.allient.folio

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The person can only say yes to a text they had all of on the screen. Runs at any screen and letter size. */
class SuggestionReadTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val library = object : SuggestedNotes {
        var notes = listOf(Notebook(id = "n", title = "Heart", pages = listOf(NotebookPage(id = "p"))))
        override fun ready() = true
        override fun note(id: String) = notes.firstOrNull { it.id == id }
        override fun with(note: Notebook, page: NotebookPage, suggestion: Suggestion) = page.withSuggestion(suggestion, 1.6f, note.infiniteCanvas) { line, like -> HandwritingLayout.width(line, like) }
        override fun put(note: Notebook, page: NotebookPage) { notes = notes.map { it.copy(pages = listOf(page)) } }
    }
    private val desk = SuggestionDesk(library)
    private val ends = mutableListOf<SuggestionEnd>()
    private fun ask(text: String) = instrumentation.runOnMainSync { desk.ask("Test computer", Suggestion.of("s", "n", "p", false, text)!!, ends::add) }

    private fun open(text: String, test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity { it.setContent { FolioTheme(com.allient.folio.home.HomePreferences()) { SuggestionDialog(desk) } } }
        ask(text); waitFor("the question") { node("suggestion-yes") != null }
        Thread.sleep(BrowserShare.READING_MS + 700); test()
    }

    @Test fun aLongTextIsAddedOnlyOnceItsEndWasOnTheScreen() = open("Buy milk\n" + List(37) { "${it + 1}." }.joinToString("\n") + "\nSECOND PART the person has not seen") {
        assertFalse("Add before the end was seen", node("suggestion-yes")!!.isEnabled)
        assertTrue("it says how many lines there are", Regex("\\d+").find(node("suggestion-more")!!.text)!!.value.toInt() >= 39)
        tap("suggestion-yes"); Thread.sleep(300); assertTrue(ends.isEmpty() && library.notes[0].pages[0].texts.isEmpty())
        assertTrue("there was more than one screen", readOn() > 0)
        assertNull(node("suggestion-more"))
        tap("suggestion-yes"); waitFor("the end") { ends == listOf(SuggestionEnd.Added) }
        assertTrue("SECOND PART" in library.notes[0].pages[0].texts.single().text)
    }

    @Test fun aShortTextNeedsNoScrollingAndUndoIsPromisedOnlyWhereItWorks() = open("Hello") {
        readOn(); assertNull(node("suggestion-more"))
        waitFor("the note below") { node("suggestion-note") != null }; assertFalse("this note is not open", "undo" in node("suggestion-note")!!.text)
        tap("suggestion-no"); waitFor("the end") { ends == listOf(SuggestionEnd.Declined) }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun aTouchThroughAnotherWindowIsNoAnswer() = open("Hello") {
        readOn()
        fun dialog() = WindowInspector.getGlobalWindowViews().last()
        val at = Rect().also(node("suggestion-yes")!!::getBoundsInScreen)
        for (flags in listOf(MotionEvent.FLAG_WINDOW_IS_OBSCURED, 0)) {
            instrumentation.runOnMainSync {
                val place = IntArray(2).also(dialog()::getLocationOnScreen); val down = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val finger = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
                    val spot = MotionEvent.PointerCoords().apply { x = at.exactCenterX() - place[0]; y = at.exactCenterY() - place[1]; pressure = 1f; size = 1f }
                    val event = MotionEvent.obtain(down, down + 20, action, 1, arrayOf(finger), arrayOf(spot), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, flags)
                    dialog().dispatchTouchEvent(event); event.recycle()
                }
            }
            Thread.sleep(400); assertEquals("flags $flags", if (flags == 0) listOf(SuggestionEnd.Added) else emptyList<SuggestionEnd>(), ends)
        }
    }

    @Test fun aComputerThatHangsUpOnItsQuestionsCannotNagEither() {
        repeat(SuggestionDesk.MAX_REFUSED) { ask("Hello"); assertNotNull(desk.question); instrumentation.runOnMainSync { desk.withdraw() }; assertNull(desk.question) }
        ask("Hello"); assertNull(desk.question); assertEquals(listOf(SuggestionEnd.NoMore), ends)
        // Nothing was asked: nothing counts.
        instrumentation.runOnMainSync { desk.forget(); repeat(9) { desk.withdraw() } }
        ask("Hello"); assertNotNull(desk.question)
    }

    /** Scrolls until Add works, which is only at the very end. How many turns that took: with big letters even a short text needs some. */
    private fun readOn(): Int {
        for (turn in 0 until 60) {
            if (node("suggestion-yes")!!.isEnabled) { waitFor("the end") { AccessibilityAction.ACTION_SCROLL_FORWARD !in node("suggestion-scroll")!!.actionList }; return turn }
            node("suggestion-scroll")!!.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); Thread.sleep(700)
        }
        throw AssertionError("Add never works")
    }
    private fun waitFor(what: String, check: () -> Boolean) { repeat(100) { if (check()) return; Thread.sleep(100) }; throw AssertionError("No $what") }
    private fun node(tag: String): AccessibilityNodeInfo? {
        fun look(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (node == null || node.viewIdResourceName == tag) node else (0 until node.childCount).firstNotNullOfOrNull { look(node.getChild(it)) }
        // The tree is a cached one, and can hold what is gone or miss that a button came to life.
        return look(instrumentation.uiAutomation.rootInActiveWindow)?.takeIf { it.refresh() }
    }
    private fun tap(tag: String) {
        val at = Rect().also(node(tag)!!::getBoundsInScreen); val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.exactCenterX(), at.exactCenterY(), 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
    }
}
