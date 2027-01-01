package com.allient.folio

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A page opened from a search shows where the words are (issue #60). */
class SearchMarksTest : WebPanelScreen() {
    private fun word(left: Float, top: Float) = List(3) { letter -> InkStroke("Pen", 0xFF252525.toInt(), 2f, List(6) { InkPoint(left + letter * .012f + it * .0015f, top + (it % 2) * .02f, .5f, it * 8L) }) }
    private val page = NotebookPage(
        texts = listOf(InkText(text = "Nothing here\nthe Solar wind and the solar day", x = .1f, y = .2f, size = 14f)),
        blocks = listOf(InkBlock(kind = InkBlock.Sticky, x = .1f, y = .5f, width = .4f, height = .2f, text = "Ask about solar panels", textSize = 12f)),
        strokes = word(.1f, .4f) + word(.3f, .4f) + word(.5f, .4f))

    @Test fun typedWordsNotesAndTagsAreFoundWhereTheyStand() {
        val boxes = SearchMarks.typed(page, " SOLAR ", 1.6f)
        assertEquals(3, boxes.size)
        val (first, second, note) = boxes
        assertTrue("$first, $second", first.right < second.left && first.top == second.top && first.top > .2f && first.left > .1f)
        assertTrue("$note", note.left > .1f && note.right < .5f && note.top >= .5f && note.bottom < .56f)
        assertEquals(0, SearchMarks.typed(page, "moon", 1.6f).size); assertEquals(0, SearchMarks.typed(page, " ", 1.6f).size)
        val tagged = page.copy(strokes = word(.1f, .4f).map { it.copy(tags = listOf("exam")) })
        assertEquals(.1f, SearchMarks.typed(tagged, "exam", 1.6f).single().left, .001f)
        val hidden = page.copy(layers = listOf(InkLayer(id = "ink", name = "Layer 1", visible = false)))
        assertEquals("A hidden layer stays hidden", 0, SearchMarks.typed(hidden, "solar", 1.6f).size)
    }

    @Test fun aWrittenWordIsMarkedAloneAndALineWhenItsWordsCannotBeTold() = runBlocking {
        val boxes = SearchMarks.written(page, "bright") { "the bright star" }
        assertEquals(.3f, boxes.single().left, .01f); assertTrue("${boxes.single()}", boxes.single().right < .36f)
        val over = SearchMarks.written(page, "bright st") { "the bright star" }.single()
        assertTrue("$over", over.left > .29f && over.right > .5f)
        assertTrue(SearchMarks.written(page, "moon") { "the bright star" }.isEmpty())
    }

    @Test fun aResultOpensItsPageWithTheWordsMarked() = notebook("Single Page", listOf(NotebookPage(), page)) {
        val marks = { pages().flatMap { it.spelling.marks } }
        openTool("all-search"); await("the field") { field() != null }
        check(field()!!.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "solar") }))
        Thread.sleep(600); press(context.getString(R.string.editor_page_number, 2))
        await("the marks") { marks().size == 3 }
        assertTrue(marks().all { it.found })
        // Writing goes on as before, and what was searched for is no longer marked.
        val b = android.graphics.Rect(); pages().first().let { view -> instrumentation.runOnMainSync { view.getGlobalVisibleRect(b) } }
        write(b.exactCenterX() to b.exactCenterY(), b.exactCenterX() + 150f to b.exactCenterY()); await("no marks") { marks().isEmpty() }
        assertEquals(page.strokes.size + 1, pages().first().strokes.size)
    }
    private fun field(): AccessibilityNodeInfo? {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? = if (n == null || n.isEditable) n else (0 until n.childCount).firstNotNullOfOrNull { find(n.getChild(it)) }
        node("today"); return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
}
