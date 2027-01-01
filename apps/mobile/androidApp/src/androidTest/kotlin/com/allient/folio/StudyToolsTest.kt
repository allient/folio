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
    private fun open(covers: List<InkBlock> = emptyList(), block: () -> Unit) {
        val storage = NotebookStorage(context)
        // In a folder of its own, so the mistakes of the device's notes are not touched.
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Tools probe", folderId = folder, updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(NotebookPage(blocks = covers, strokes = listOf(line("question", .2f), line("answer", .5f))))))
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
        study("Save a mistake"); circle(.2f); tap("circling-go")
        await("the mistake beside") { node("beside-pane") != null }
        await("saving") { saved("Mistakes") != null }
        val page = saved("Mistakes")!!.pages.single()
        assertEquals("only what was circled", 1, page.strokes.size)
        val cover = page.blocks.single(); assertEquals(InkBlock.Cover, cover.kind); assertEquals("", cover.review)
        assertTrue(page.strokes.single().points.all { it.y < cover.y })
        assertEquals("the note is as it was", 2, note().strokes.size)
        // The next one goes to the same notebook.
        tap("beside-close"); study("Save a mistake"); circle(.5f); tap("circling-go")
        await("two mistakes") { saved("Mistakes")?.pages?.size == 2 }
    }

    /** A card that was rated does not come back before its day, and only then the page offers practice. */
    @Test fun ratedCardsAreGoneUntilTheirDayAndTheBarGoesWhereItIsDragged() {
        val covers = List(3) { InkBlock(id = "$id-card$it", kind = InkBlock.Cover, x = .2f, y = .15f + it * .1f, width = .4f, height = .05f) }
        open(covers) {
            // Something written before the review, to take back after it.
            val view = pages().single(); val at = IntArray(2); view.getLocationOnScreen(at)
            drag(at[0] + view.width * .3f to at[1] + view.height * .7f, at[0] + view.width * .6f to at[1] + view.height * .72f); await("the stroke") { note().strokes.size == 3 }
            tap("rail-visibilityoff"); await("the panel") { node("study-panel-review") != null }; assertEquals("only one way to ask them", null, words("Practice"))
            tap("study-panel-review"); await("the bar") { node("review-show") != null }; Thread.sleep(600)
            val before = bounds(node("review-bar")!!)
            drag(before.left + 30f to before.top + 20f, before.left - 120f to before.top - 480f); Thread.sleep(600)
            val after = bounds(node("review-bar")!!); assertEquals("it follows the finger", before.top - 500, after.top, 40)
            repeat(3) { tap("review-show"); await("the ratings") { node("review-easy") != null }; tap("review-easy"); await("the next") { node("review-easy") == null }; Thread.sleep(300)
                if (it < 2) assertEquals("it stays there for the next card", after.top, bounds(node("review-bar")!!).top, 60) }
            await("when they come back") { node("review-next") != null }; tap("review-done")
            await("saving") { note().blocks.all { b -> (SpacedRepetition.decode(b.review)?.due ?: 0) > studyToday() } }; assertEquals("nothing was written", 3, note().strokes.size)
            tap("action-undo"); await("the stroke is taken back") { note().strokes.size == 2 }; assertTrue("the ratings stay", note().blocks.all { b -> (SpacedRepetition.decode(b.review)?.due ?: 0) > studyToday() })
            tap("rail-visibilityoff"); await("nothing today") { node("study-panel-none") != null }; assertEquals(null, node("study-panel-review")); assertTrue(words("Practice") != null)
        }
    }
    private fun assertEquals(what: String, expected: Int, actual: Int, within: Int) = assertTrue("$what: $actual, not $expected", kotlin.math.abs(expected - actual) <= within)

    /** Answers are circled one after another; only they are hidden, and leaving without writing puts the page back. */
    @Test fun eachCircledAnswerIsHiddenAndNothingElse() = open {
        study("Hide my answers"); await("the bar") { words("Hide all I wrote") != null }
        circle(.2f); await("one is circled") { words("Hide") != null }; circle(.5f)
        val view = pages().single(); assertEquals("both loops stay", 2, view.picks!!.loops.size)
        val at = IntArray(2); view.getLocationOnScreen(at); val down = android.os.SystemClock.uptimeMillis()
        touch(down, android.view.MotionEvent.ACTION_DOWN, at[0] + view.width * .3f, at[1] + view.height * .2f); touch(down, android.view.MotionEvent.ACTION_UP, at[0] + view.width * .3f, at[1] + view.height * .2f); Thread.sleep(500)
        assertEquals("a tap takes one back", 1, view.picks!!.loops.size)
        tap("circling-go"); await("what to do") { node("rounds-bar-hint") != null }
        await("saving") { note().let { it.layers.size == 3 && it.strokes.count { s -> s.layerId == StudyRounds.rounds(it).first().id } == 1 } }
        tap("rounds-done"); await("the page as it was") { note().let { it.layers.size == 1 && it.strokes.all { s -> s.layerId == "ink" } } }
    }

    @Test fun aRoundHidesTheAnswersAndShowsThemAgain() = open {
        study("Hide my answers"); circle(.5f); tap("circling-go")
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
        study("Write from memory"); await("the sheet") { node("beside-compare") != null }; await("what to do with it") { node("memory-hint") != null }; Thread.sleep(1200)
        val pane = bounds(node("beside-pane")!!); val whole = context.resources.displayMetrics
        assertTrue("the sheet covers the note: $pane", pane.width() > whole.widthPixels * .85f)
        drag(pane.exactCenterX() - 200 to pane.exactCenterY(), pane.exactCenterX() + 200 to pane.exactCenterY() + 30); Thread.sleep(900); org.junit.Assert.assertNull("the hint leaves with the first stroke", node("memory-hint"))
        tap("beside-compare"); await("both") { node("beside-copy") != null }; Thread.sleep(900)
        val open = bounds(node("beside-pane")!!)
        assertTrue("both show: $open", open.width() * open.height() < pane.width() * pane.height() * .75f)
        await("saving") { saved("From memory: Tools probe")?.pages?.single()?.strokes?.size == 1 }
        assertEquals(2, note().strokes.size)
    }
}
