package com.allient.folio

import android.content.Context
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The floating toolbar of focus mode: the pens, what a pen is set to, and the two buttons always in sight at its end. */
class FocusToolbarTest : WebPanelScreen() {
    private val saved get() = context.getSharedPreferences("note-toolbox", Context.MODE_PRIVATE)
    private var before: Map<String, *> = emptyMap<String, Any>()
    @Before fun ownToolbar() { before = saved.all.toMap(); saved.edit().clear().commit() }
    @After fun giveItBack() {
        saved.edit().clear().apply { for ((key, value) in before) when (value) {
            is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Float -> putFloat(key, value); is Int -> putInt(key, value); is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        } }.commit()
    }

    private fun endsInSight() {
        val metrics = context.resources.displayMetrics
        for (tag in listOf("action-more-toolbar-options", "focus-tools")) {
            val at = bounds(checkNotNull(node(tag)) { "$tag is not on the screen" })
            assertTrue("$tag is whole: $at", at.left >= 0 && at.right <= metrics.widthPixels && at.width() >= 40 * metrics.density && at.height() >= 40 * metrics.density)
        }
    }

    @Test fun toolsAndOptionsStayInSightWithEveryToolOnFlatAndUpright() {
        saved.edit().putString("tools-Default", ToolboxTools.joinToString("|")).commit()
        notebook("Single Page", listOf(NotebookPage())) {
            tap("action-focus-mode"); await("the toolbar") { node("focus-tools") != null }; Thread.sleep(700)
            endsInSight()
            tap("focus-tools"); await("the tools") { node("more-tools") != null }; back()
            tap("action-more-toolbar-options"); await("the menu") { node("toolbox-turn") != null }
            tap("toolbox-turn"); Thread.sleep(900); endsInSight()
            tap("action-more-toolbar-options"); await("the menu") { node("toolbox-customize") != null }
            tap("toolbox-customize"); await("its settings") { node("toolbox-has-lasso") != null }; back()
            assertNotNull(node("action-exit-full-screen"))
            tap("action-exit-full-screen"); await("the bars") { node("rail-add") != null }
        }
    }
}
