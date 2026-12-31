package com.allient.folio

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Two notes side by side: each side keeps its own ink, and Undo follows the pen. */
@RunWith(AndroidJUnit4::class)
class BesideNoteTest : WebPanelScreen() {
    private val other = "$id-beside"

    @After fun removeOther() { val storage = NotebookStorage(context); storage.save(storage.load().filterNot { it.id.startsWith(id) || it.title.startsWith("Draft: Beside") }) }

    private fun open(landscape: Boolean, block: () -> Unit) {
        val storage = NotebookStorage(context); val now = System.currentTimeMillis() + 100_000
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Beside main", updatedAt = now) + Notebook(id = other, title = "Beside other", updatedAt = now - 1))
        editor.edit().putString("pageLayout", "Single Page").putBoolean("fingerDrawing", true).putBoolean("holdForShapes", false).commit()
        if (landscape) landscape()
        ActivityScenario.launch(MainActivity::class.java).use { screen = it; tap("notebook-$id"); await("editor") { pages().isNotEmpty() }; Thread.sleep(1200); block() }
    }
    private fun pickOther() {
        openTool("rail-side-by-side"); await("the notes") { node("beside-draft") != null }; Thread.sleep(400)
        tap("beside-note-Beside other"); await("two pages") { pages().size == 2 }; Thread.sleep(1200)
    }
    /** The note itself, then the one beside it. */
    private fun sides(): List<InkCanvasView> { val pane = bounds(node("beside-pane")!!); return pages().sortedBy { v -> val at = IntArray(2); v.getLocationOnScreen(at); if (pane.contains(at[0] + v.width / 2, at[1] + v.height / 2)) 1 else 0 } }
    private fun ink() = sides().map { it.strokes.size }
    private fun write(side: Int, at: Float) {
        val view = sides()[side]; val place = IntArray(2); view.getLocationOnScreen(place)
        drag(place[0] + view.width * .35f to place[1] + view.height * at, place[0] + view.width * .6f to place[1] + view.height * (at + .05f)); Thread.sleep(900)
    }
    private fun saved(note: String) = NotebookStorage(context).load().single { it.id == note }.pages.sumOf { it.strokes.size }

    @Test fun undoFollowsThePenAndEachNoteKeepsItsInk() = open(landscape = true) {
        pickOther()
        write(0, .3f); write(1, .3f); write(1, .5f)
        assertEquals(listOf(1, 2), ink())
        tap("action-undo"); Thread.sleep(700); assertEquals(listOf(1, 1), ink())
        write(0, .5f); assertEquals(listOf(2, 1), ink())
        tap("action-undo"); Thread.sleep(700); assertEquals(listOf(1, 1), ink())
        tap("action-redo"); Thread.sleep(700); assertEquals(listOf(2, 1), ink())
        await("saving") { saved(id) == 2 && saved(other) == 1 }
        // The sides change places with their ink.
        tap("beside-swap"); Thread.sleep(1500); assertEquals(listOf(1, 2), ink())
        tap("beside-close"); await("one page") { pages().size == 1 }
        assertEquals(1, pages().single().strokes.size)
    }

    @Test fun aDraftIsCopiedAndThePairIsRemembered() = open(landscape = false) {
        openTool("rail-side-by-side"); await("the notes") { node("beside-draft") != null }; Thread.sleep(400); tap("beside-draft")
        await("two pages") { pages().size == 2 }; Thread.sleep(1200)
        write(1, .4f); write(1, .6f); assertEquals(listOf(0, 2), ink())
        tap("beside-copy"); Thread.sleep(900); assertEquals(listOf(2, 2), ink())
        val ids = sides().map { v -> v.strokes.map { it.id }.toSet() }
        assertTrue("copies have ids of their own", ids[0].intersect(ids[1]).isEmpty())
        tap("action-undo"); Thread.sleep(700); assertEquals("the copy is one step", listOf(0, 2), ink())
        tap("beside-add-page"); Thread.sleep(900); assertEquals(listOf(0, 0), ink())
        tap("beside-previous"); Thread.sleep(900); assertEquals(listOf(0, 2), ink())
        tap("beside-close"); await("one page") { pages().size == 1 }
        openTool("rail-side-by-side"); await("the same draft") { pages().size == 2 }
        assertFalse(NotebookStorage(context).load().single { it.title == "Draft: Beside main" }.pages.isEmpty())
    }
}
