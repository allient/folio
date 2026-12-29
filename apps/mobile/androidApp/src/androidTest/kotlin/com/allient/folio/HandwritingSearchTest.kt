package com.allient.folio

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Test

/** Handwriting is found from the library and inside its own notebook (issue #42), with the real recognizer and [WrittenInk]. */
class HandwritingSearchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val notFound by lazy { context.getString(R.string.editor_search_no_matches) }
    private val secondPage by lazy { context.getString(R.string.editor_page_number, 2) }

    @Test fun theLibraryFindsTheNotebook() = notebook(searchOn = true) { id ->
        // The bar of a phone, the sidebar of a wide screen, or its button while the sidebar is away.
        tap("search button") { it.id("nav-search") || it.id("sidebar-search") || it.id("home-search-notebooks") }
        type("hello")
        await("the notebook among the matches") { find { it.id("notebook-$id") } }
    }

    @Test fun theNotebookFindsThePage() = notebook(searchOn = true) { id ->
        searchInside(id, "hello ") // Keyboards leave a space after a word they complete.
        await("page 2 among the matches") { find { it.text?.toString() == secondPage } }
    }

    @Test fun nothingIsReadWithTheSwitchOff() = notebook(searchOn = false) { id ->
        searchInside(id, "hello")
        await("the message") { find { it.text?.toString()?.startsWith(notFound) == true } }
        Thread.sleep(3000)
        assertNull(find { it.text?.toString() == secondPage })
    }

    private fun searchInside(id: String, words: String) {
        tap("card") { it.id("notebook-$id") }
        Thread.sleep(1500)
        tap("More") { it.contentDescription?.toString() == context.getString(R.string.editor_more) || it.text?.toString() == context.getString(R.string.editor_more) }
        tap("Search") { it.text?.toString() == context.getString(R.string.editor_search) }
        type(words)
    }

    private fun AccessibilityNodeInfo.id(tag: String) = viewIdResourceName?.endsWith(tag) == true

    private fun find(node: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow, wanted: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? = when {
        node == null -> null
        wanted(node) -> node
        else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it) ?: return@firstNotNullOfOrNull null, wanted) }
    }

    private fun <T> await(what: String, find: () -> T?): T {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            find()?.let { return it }
            Thread.sleep(200)
            // The nodes are cached, and now and then one missed the change that filled it.
            if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        }
        val shown = mutableListOf<String>()
        find { node -> listOfNotNull(node.text, node.contentDescription, node.viewIdResourceName).joinToString("/").takeIf { it.isNotEmpty() }?.let(shown::add); false }
        error("No $what in $shown")
    }

    private fun tap(what: String, wanted: (AccessibilityNodeInfo) -> Boolean) {
        await(what) { find(wanted = wanted) }
        Thread.sleep(600) // Dialogs and the library settle first.
        val bounds = Rect().also { await(what) { find(wanted = wanted) }.getBoundsInScreen(it) }
        val now = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
    }

    private fun type(words: String) {
        await("search field") { find { it.isEditable } }.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, words) })
    }

    /** A notebook with "hello" written by hand on its second page, in the library while [check] runs. */
    private fun notebook(searchOn: Boolean, check: (String) -> Any?) {
        val handwriting = context.getSharedPreferences("handwriting", android.content.Context.MODE_PRIVATE)
        val language = handwriting.getString("language", null)
        handwriting.edit().putString("language", "en-US").commit()
        runBlocking { HandwritingRecognizer.download("en-US") }
        val preferences = HomePreferencesStore(context)
        val before = preferences.read()
        preferences.write(before.copy(searchHandwriting = searchOn))
        val storage = NotebookStorage(context)
        val id = "ink-search-${UUID.randomUUID()}"
        storage.save(storage.load() + Notebook(id = id, title = "Ink", updatedAt = System.currentTimeMillis() + 100_000,
            pages = listOf(NotebookPage(), NotebookPage(strokes = WrittenInk.write("hello", 60f, 200f)))))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { check(id) }
        } finally {
            storage.save(storage.load().filterNot { it.id == id })
            preferences.write(before)
            handwriting.edit().putString("language", language).commit()
        }
    }
}
