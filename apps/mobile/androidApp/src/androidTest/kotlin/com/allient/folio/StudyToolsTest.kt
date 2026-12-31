package com.allient.folio

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Mistakes as cards, rounds on a clean page and writing from memory, as they are used in a notebook. */
@RunWith(AndroidJUnit4::class)
class StudyToolsTest : WebPanelScreen() {
    private val folder = "$id-folder"
    @After fun removeMade() { val storage = NotebookStorage(context); storage.save(storage.load().filterNot { it.id == id || it.folderId == folder }) }

    private fun line(name: String, y: Float) = InkStroke(id = "$id-$name", brush = "Pen", color = 0xFF232927.toInt(), width = 4f, points = List(20) { InkPoint(.2f + it * .02f, y, .6f) })
    private fun open(block: () -> Unit) {
        val storage = NotebookStorage(context)
        // In a folder of its own, so the mistakes of the device's notes are not touched.
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Tools probe", folderId = folder, updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(NotebookPage(strokes = listOf(line("question", .2f), line("answer", .5f))))))
        editor.edit().putString("pageLayout", "Single Page").putBoolean("fingerDrawing", true).putBoolean("holdForShapes", false).commit()
        ActivityScenario.launch(MainActivity::class.java).use { screen = it; tap("notebook-$id"); await("editor") { pages().isNotEmpty() }; Thread.sleep(1200); block() }
    }
    private fun study(way: String) { tap("rail-visibilityoff"); press(way) }
    /** Draws a loop around the ink at [y] of the page. */
    private fun circle(y: Float) {
        val view = pages().first(); val at = IntArray(2); view.getLocationOnScreen(at); val down = android.os.SystemClock.uptimeMillis()
        val round = (0..40).map { val a = it / 40.0 * 2 * Math.PI; at[0] + view.width * (.39f + .3f * Math.cos(a).toFloat()) to at[1] + view.height * (y + .06f * Math.sin(a).toFloat()) }
        round.forEachIndexed { i, (x, py) -> touch(down, if (i == 0) android.view.MotionEvent.ACTION_DOWN else android.view.MotionEvent.ACTION_MOVE, x, py); Thread.sleep(12) }
        touch(down, android.view.MotionEvent.ACTION_UP, round.last().first, round.last().second); Thread.sleep(700)
    }
    private fun saved(title: String) = NotebookStorage(context).load().singleOrNull { it.title == title && it.folderId == folder }
    private fun note() = NotebookStorage(context).load().single { it.id == id }.pages.single()

    @Test fun aCircledExerciseBecomesACardAmongTheMistakes() = open {
        study("Save as mistake"); circle(.2f); tap("circling-go")
        await("the mistake beside") { node("beside-pane") != null }
        await("saving") { saved("Mistakes") != null }
        val page = saved("Mistakes")!!.pages.single()
        assertEquals("only what was circled", 1, page.strokes.size)
        val cover = page.blocks.single(); assertEquals(InkBlock.Cover, cover.kind); assertEquals("", cover.review)
        assertTrue(page.strokes.single().points.all { it.y < cover.y })
        assertEquals("the note is as it was", 2, note().strokes.size)
        // The next one goes to the same notebook.
        tap("beside-close"); study("Save as mistake"); circle(.5f); tap("circling-go")
        await("two mistakes") { saved("Mistakes")?.pages?.size == 2 }
    }

    @Test fun aRoundHidesTheAnswersAndShowsThemAgain() = open {
        study("Solve again"); circle(.5f); tap("circling-go")
        await("the rounds") { node("round-2") != null }
        val shown = { val view = pages().single(); val hidden = view.layers.filterNot { it.visible }.map { it.id }; view.strokes.filterNot { it.layerId in hidden }.map { it.id.substringAfterLast('-') } }
        assertEquals(listOf("question"), shown())
        val view = pages().single(); val at = IntArray(2); view.getLocationOnScreen(at)
        drag(at[0] + view.width * .3f to at[1] + view.height * .7f, at[0] + view.width * .6f to at[1] + view.height * .72f); Thread.sleep(900)
        assertEquals("the pen writes in the new round", 2, shown().size)
        tap("round-1"); Thread.sleep(700); assertEquals(listOf("question", "answer"), shown())
        tap("round-2"); Thread.sleep(700); assertEquals(2, shown().size); assertTrue("answer" !in shown())
        await("saving") { note().let { it.strokes.size == 3 && StudyRounds.shown(it) == 2 } }
    }

    @Test fun writingFromMemoryHidesTheNoteUntilTheyAreCompared() = open {
        study("Write from memory"); await("the sheet") { node("beside-compare") != null }; Thread.sleep(1200)
        val pane = bounds(node("beside-pane")!!); val whole = context.resources.displayMetrics
        assertTrue("the sheet covers the note: $pane", pane.width() > whole.widthPixels * .85f)
        drag(pane.exactCenterX() - 200 to pane.exactCenterY(), pane.exactCenterX() + 200 to pane.exactCenterY() + 30); Thread.sleep(900)
        tap("beside-compare"); await("both") { node("beside-copy") != null }; Thread.sleep(900)
        val open = bounds(node("beside-pane")!!)
        assertTrue("both show: $open", open.width() * open.height() < pane.width() * pane.height() * .75f)
        await("saving") { saved("From memory: Tools probe")?.pages?.single()?.strokes?.size == 1 }
        assertEquals(2, note().strokes.size)
    }
}
