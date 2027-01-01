package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The tools all at the top, in one piece with the pens (issue #60). */
class TopToolsTest : WebPanelScreen() {
    private val tools = listOf("lasso", "shapes", "insert")

    @Before fun atTheTop() {
        editor.edit().putBoolean("sideTools", false).putBoolean("railOnRight", false).putBoolean("toolsOnTop", true).putBoolean("railFolded", false).commit()
    }

    private fun works(layout: String) = notebook(layout, listOf(NotebookPage(), NotebookPage())) {
        val bar = bounds(node("top-tools")!!)
        tools.forEach { assertNotNull("$it is one tap away", node("focus-$it")) }
        assertTrue("The page starts under it", android.graphics.Rect().also { r -> instrumentation.runOnMainSync { pages().first().getGlobalVisibleRect(r) } }.top >= bar.bottom - 2)
        assertTrue("under the pens", bounds(node("focus-lasso")!!).top >= bounds(node("rail-add")!!).bottom - 4)
        tap("focus-lasso"); await("the lasso") { pages().first().mode == CanvasMode.Lasso }
        tap("top-tools-fold"); await("the tools folded") { node("focus-lasso") == null }
        assertTrue("kept for every notebook", editor.getBoolean("railFolded", false)); assertNull("and no tab on the page", node("rail-unfold"))
        assertTrue("The page takes the room", bounds(node("top-tools")!!).bottom < bar.bottom)
        tap("top-tools-fold"); await("the tools back") { node("focus-lasso") != null }
        tap("rail-add"); await("every tool there is") { node("more-tools") != null }; back()
    }

    @Test fun everyToolIsOneTapAway() = works("Single Page")
    @Test fun alsoInTheScrollLayout() = works("Scroll")

    @Test fun thePlaceIsChosenByAPictureOfIt() {
        ToolsPlace.Left.save(editor)
        notebook("Single Page", listOf(NotebookPage())) {
            assertNotNull(node("rail-lasso"))
            tap("rail-add"); await("the tools") { node("more-tools") != null }; press(context.getString(R.string.editor_customize_toolbar)); await("the places") { node("tools-place-top") != null }
            tap("tools-place-top"); await("the tools at the top") { editor.getBoolean("toolsOnTop", false) }
            assertFalse(editor.getBoolean("sideTools", true)); back(); await("the bar") { node("focus-lasso") != null }
            assertNull(node("rail-lasso"))
        }
    }

    @Test fun whatWasChosenBeforeStays() {
        fun saved(vararg keys: Pair<String, Boolean>) = editor.edit().remove("sideTools").remove("railOnRight").remove("toolsOnTop").apply { keys.forEach { putBoolean(it.first, it.second) } }.commit().let { ToolsPlace.read(editor, wide = true) }
        assertEquals(ToolsPlace.Left, saved()); assertEquals(ToolsPlace.Right, saved("sideTools" to true, "railOnRight" to true)); assertEquals(ToolsPlace.Bar, saved("sideTools" to false, "railOnRight" to true))
        ToolsPlace.entries.forEach { it.save(editor); assertEquals(it, ToolsPlace.read(editor, wide = false)) }
        editor.edit().remove("sideTools").remove("railOnRight").remove("toolsOnTop").commit()
        assertEquals("a phone", ToolsPlace.Bar, ToolsPlace.read(editor, wide = false))
    }
}
