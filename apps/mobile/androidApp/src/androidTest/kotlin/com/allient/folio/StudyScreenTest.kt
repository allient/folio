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
    private val choice = study.choice
    private val run = study.run
    private val example = study.example

    @Before fun fresh() = instrumentation.runOnMainSync { study.choose(StudyChoice()); study.update(null); study.keepExample("") }
    @After fun putBack() = instrumentation.runOnMainSync { study.choose(choice); study.update(run); study.keepExample(example) }

    private fun open(page: NotebookPage, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Study probe", updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(page)))
        ActivityScenario.launch(MainActivity::class.java).use { screen = it; tap("nav-today"); block() }
    }

    @Test fun theGuideWaitsToBeAskedForAndACardStartsFromStudy() = open(NotebookPage(texts = listOf(InkText(text = "Paris", x = .2f, y = .2f, size = 30f)))) {
        await("Study") { node("study-review") != null }
        assertEquals("nothing stands before the first visit", null, words("Got it") ?: words("Next"))
        tap("study-how"); await("the guide") { words("Next") != null }
        repeat(5) { press("Next") }
        press("Got it")

        tap("segment-cards"); tap("study-make-cards"); press("Study probe")
        await("the page") { pages().isNotEmpty() && words("Tap the answer to cover it") != null }
        Thread.sleep(1200)
        val at = IntArray(2); var width = 0; var height = 0
        screen.onActivity { val page = pagesOf(it).first(); page.getLocationOnScreen(at); width = page.width; height = page.height }
        drag(at[0] + width * .2f to at[1] + height * .4f, at[0] + width * .6f to at[1] + height * .46f)
        await("the count") { words("1 card on this page") != null }
    }

    @Test fun cardsWrittenByHandAreCoveredByFolio() {
        val storage = NotebookStorage(context); val known = storage.load().map { it.id }.toSet(); val kept = study.cardNotes
        // A notebook of its own, whatever was written on this device before.
        context.getSharedPreferences("study", 0).edit().remove("card-notes").commit()
        try {
            open(NotebookPage()) {
                tap("segment-cards"); tap("study-make-cards"); press("Write new cards")
                await("the card paper") { pages().isNotEmpty() && words("Write a question, and its answer under the line") != null }
                Thread.sleep(1200)
                val at = IntArray(2); var width = 0; var height = 0
                screen.onActivity { val page = pagesOf(it).first(); page.getLocationOnScreen(at); width = page.width; height = page.height }
                val room = CardPaper.rooms[0]
                fun write(y: Float) = write(at[0] + width * .2f to at[1] + height * y, at[0] + width * .5f to at[1] + height * (y + .01f))
                write(room.top + .03f); write(room.line + .05f)
                await("one card is ready") { words("1 card ready") != null }
                tap("study-paper-done"); await("it was made") { words("1 card made") != null }
                // Another one, and out without a word.
                val second = CardPaper.rooms[1]; write(second.top + .03f); write(second.line + .05f)
                await("the next is ready") { words("1 card ready") != null }
                tap("action-back-to-notebooks"); await("both are cards") { words("2 cards · 2 to review") != null }; Thread.sleep(1500)
            }
            val made = storage.load().single { it.id !in known && it.id != id }
            assertEquals(2, made.pages.single().blocks.count { it.kind == InkBlock.Cover })
            assertEquals("the ink stays", 4, made.pages.single().strokes.size)
        } finally {
            storage.save(storage.load().filter { it.id in known })
            context.getSharedPreferences("study", 0).edit().putStringSet("card-notes", kept).commit()
        }
    }

    private fun pagesOf(activity: android.app.Activity): List<InkCanvasView> {
        val found = mutableListOf<InkCanvasView>()
        fun walk(view: android.view.View) { if (view is InkCanvasView && view.isShown && view.width > 0) found += view; if (view is android.view.ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        walk(activity.window.decorView); return found
    }

    @Test fun aReviewSaysWhatWasRememberedAtOnceAndUndoTakesItBack() {
        val covers = listOf(.2f, .5f).mapIndexed { i, y -> InkBlock(id = "$id-$i", kind = InkBlock.Cover, x = .5f, y = y, width = .4f, height = .06f) }
        open(NotebookPage(texts = listOf(InkText(text = "Paris", x = .4f, y = .2f, size = 30f)), blocks = covers)) {
            // Other notes of the device may have cards too, which are answered the same way.
            await("cards can be made with some waiting") { node("study-make") != null }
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

    @Test fun aSmallCoverDoesNotPushItsPageOffTheCard() {
        fun shown(width: Float, dp: Float) = cardView(InkBlock(kind = InkBlock.Cover, x = .3f, y = .2f, width = width, height = .04f), dp, dp * 1.4f, 1.6f, false, cardZoom(dp)).pageWidth / dp
        for (dp in listOf(380f, 560f, 900f)) assertEquals("Cards of one page are as large ($dp dp)", shown(.4f, dp), shown(.05f, dp), .001f)
        assertEquals(1.6f, shown(.05f, 360f), .01f); assertEquals(1f, shown(.05f, 560f), 0f); assertEquals(1f, shown(.05f, 900f), 0f)
    }

    @Test fun theExampleIsAnsweredAndLeadsToACardOfOnesOwn() {
        val storage = NotebookStorage(context)
        try {
            open(NotebookPage()) {
                tap("study-example-try"); await("its first question") { node("review-position")?.text?.toString() == "1 of 6" }
                repeat(6) { tap("review-show"); press("Good") }
                tap("review-make-one")
                await("the page to cover answers on") { pages().isNotEmpty() && words("Tap the answer to cover it") != null }
                Thread.sleep(1200)
                val at = IntArray(2); var width = 0; var height = 0
                screen.onActivity { val page = pagesOf(it).first(); page.getLocationOnScreen(at); width = page.width; height = page.height }
                drag(at[0] + width * .1f to at[1] + height * .36f, at[0] + width * .6f to at[1] + height * .4f)
                tap("study-try"); await("the card asked") { words("Tap a cover to reveal it") != null }
                tap("study-done"); await("what was made") { words("1 card made") != null }
                tap("study-made-review"); await("the card just made is asked") { node("review-show") != null }
            }
            val made = storage.load().single { it.id == study.example }
            assertEquals(listOf(6, 1, 0), made.pages.map { page -> page.blocks.count { it.kind == InkBlock.Cover } })
            assertTrue("its cards were rated", made.pages[0].blocks.all { it.review.isNotEmpty() })
        } finally { storage.save(storage.load().filterNot { it.id == study.example }) }
    }

    @Test fun anExamAsksOnlyItsCardsAndBringsThemForward() {
        val storage = NotebookStorage(context); val before = storage.loadLibrary(); val today = studyToday()
        val folder = com.allient.folio.home.NoteFolder("$id-folder", "Exam probe", exam = today + 20)
        fun page(vararg reviews: String) = NotebookPage(blocks = reviews.mapIndexed { i, review -> InkBlock(id = "$id-${reviews.size}-$i", kind = InkBlock.Cover, x = .5f, y = .2f + i * .2f, width = .4f, height = .06f, review = review) })
        // Another note with a due card, which is not of this exam.
        val inside = Notebook(id = id, title = "Study probe", folderId = folder.id, updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(page("", "d=${today + 90};i=95;e=2500;r=5;l=0")))
        val other = Notebook(id = "$id-other", title = "Other probe", pages = listOf(page("")))
        try {
            storage.save(storage.load().filterNot { it.id == id } + inside + other, before.copy(folders = before.folders + folder))
            ActivityScenario.launch(MainActivity::class.java).use {
                screen = it; tap("nav-today"); tap("segment-exams"); tap("exam-review-${folder.id}")
                await("the review") { node("review-position") != null }
                assertEquals("1 of 1", node("review-position")!!.text.toString())
                tap("review-show"); press("Easy"); tap("review-done"); await("the exams") { node("exam-${folder.id}") != null }
                assertEquals("nothing left to ask", null, node("exam-review-${folder.id}"))
            }
            val moved = beforeNewExams(listOf(inside, other), before.folders + folder.copy(exam = 0), before.folders + folder, today)
            val day = SpacedRepetition.decode(moved[0].pages[0].blocks[1].review)!!.due
            assertTrue("$day is before the exam", day in today + 1 until today + 20)
            assertEquals("a new card stays new", "", moved[0].pages[0].blocks[0].review); assertEquals(other, moved[1])
        } finally { storage.save(storage.load().filterNot { it.id == id || it.id == other.id }, before) }
    }
}
