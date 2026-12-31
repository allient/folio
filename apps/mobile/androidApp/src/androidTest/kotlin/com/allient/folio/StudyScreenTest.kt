package com.allient.folio

import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The Study tab from the first visit to a finished review, with the fingers. */
@RunWith(AndroidJUnit4::class)
class StudyScreenTest : WebPanelScreen() {
    // One object for the process, so it is set through itself and not through its preferences.
    private val study = StudyStore.get(context)
    private val seen = study.guideSeen
    private val choice = study.choice
    private val run = study.run

    @Before fun fresh() = instrumentation.runOnMainSync { study.markGuide(false); study.choose(StudyChoice()); study.update(null) }
    @After fun putBack() = instrumentation.runOnMainSync { study.markGuide(seen); study.choose(choice); study.update(run) }

    private fun words(text: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            node.text?.toString() == text -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        node("today") // Empties the cache.
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun press(text: String) {
        await(text) { words(text) != null }; Thread.sleep(400)
        val at = bounds(requireNotNull(words(text))); val down = android.os.SystemClock.uptimeMillis()
        touch(down, android.view.MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, android.view.MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
        Thread.sleep(500)
    }
    private fun open(page: NotebookPage, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Study probe", updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(page)))
        ActivityScenario.launch(MainActivity::class.java).use { screen = it; tap("nav-today"); block() }
    }

    @Test fun theGuideShowsOnceAndACardStartsFromStudy() = open(NotebookPage(texts = listOf(InkText(text = "Paris", x = .2f, y = .2f, size = 30f)))) {
        await("the guide") { words("How it works") != null && words("Next") != null }
        repeat(4) { press("Next") }
        press("Got it")
        await("Study") { node("study-review") != null }
        assertTrue(study.guideSeen)
        tap("nav-home"); Thread.sleep(500); tap("nav-today"); await("Study") { node("study-review") != null }
        assertEquals(null, words("Got it") ?: words("Next"))

        tap("segment-cards"); tap("study-make-cards"); press("Study probe")
        await("the page") { pages().isNotEmpty() && words("Drag over the answer to cover it") != null }
        Thread.sleep(1200)
        val at = IntArray(2); var width = 0; var height = 0
        screen.onActivity { val page = pagesOf(it).first(); page.getLocationOnScreen(at); width = page.width; height = page.height }
        drag(at[0] + width * .2f to at[1] + height * .4f, at[0] + width * .6f to at[1] + height * .46f)
        await("the count") { words("1 card on this page") != null }
    }

    private fun pagesOf(activity: android.app.Activity): List<InkCanvasView> {
        val found = mutableListOf<InkCanvasView>()
        fun walk(view: android.view.View) { if (view is InkCanvasView && view.isShown && view.width > 0) found += view; if (view is android.view.ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        walk(activity.window.decorView); return found
    }

    @Test fun aReviewSaysWhatWasRememberedAtOnceAndUndoTakesItBack() {
        instrumentation.runOnMainSync { study.markGuide(true) }
        val covers = listOf(.2f, .5f).mapIndexed { i, y -> InkBlock(id = "$id-$i", kind = InkBlock.Cover, x = .5f, y = y, width = .4f, height = .06f) }
        open(NotebookPage(texts = listOf(InkText(text = "Paris", x = .4f, y = .2f, size = 30f)), blocks = covers)) {
            // Other notes of the device may have cards too, which are answered the same way.
            tap("study-review-now"); await("the review") { node("review-show") != null }
            tap("review-show"); press("Forgot")
            // Undo brings the card back with its answer still showing.
            tap("review-undo"); press("Good")
            repeat(12) { if (node("review-remembered") == null) { tap("review-show"); press("Good") } }
            await("the end") { node("review-remembered") != null }
            val said = node("review-remembered")!!.text.toString()
            val (known, all) = Regex("(\\d+) of (\\d+)").find(said)!!.destructured
            assertEquals("Undo takes the forgotten card back: $said", all, known)
        }
    }
}
