package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StudyPagesTest {
    private fun line(id: String, x0: Float, y0: Float, x1: Float, y1: Float, layer: String = "ink") =
        InkStroke(id = id, brush = "Pen", points = listOf(InkPoint(x0, y0, 1f), InkPoint(x1, y1, 1f)), color = 0, width = 4f, layerId = layer)

    @Test fun aMistakeKeepsTheShapeOfTheExerciseAndHidesOnlyTheRest() {
        // On a wide page (half as tall as wide) and nearly as big as it.
        val page = MistakePage.of(ObjectClipboard(strokes = listOf(line("a", .1f, .1f, .9f, .9f))), from = .5f, to = 1.6f, wrong = "Wrong", solution = "Solution", source = InkText(text = "Note", kind = "link-note", target = "n"))
        val ink = page.strokes.single(); val (from, to) = ink.points
        assertTrue(ink.id != "a")
        val was = .8f / (.8f * .5f); val now = (to.x - from.x) / ((to.y - from.y) * 1.6f)
        assertEquals(was, now, .001f)
        val cover = page.blocks.single(); assertEquals(InkBlock.Cover, cover.kind)
        assertTrue(ink.points.all { it.x in 0f..1f && it.y < cover.y })
        val labels = page.texts.filter { it.kind == "plain" }
        assertEquals(listOf("Wrong", "Solution"), labels.map { it.text })
        assertTrue(labels.all { it.y in cover.y..cover.y + cover.height })
        assertEquals("n", page.texts.single { it.kind == "link-note" }.target)
    }

    @Test fun aSmallExerciseIsNotBlownUp() {
        val page = MistakePage.of(ObjectClipboard(strokes = listOf(line("a", .4f, .4f, .5f, .45f))), 1.6f, 1.6f, "", "", null)
        val (from, to) = page.strokes.single().points
        assertEquals(.1f, to.x - from.x, .0001f); assertEquals(4f, page.strokes.single().width)
    }

    @Test fun aRoundKeepsTheAnswersAndCleansThePage() {
        val page = NotebookPage(strokes = listOf(line("question", 0f, 0f, 1f, 0f), line("answer", 0f, .5f, 1f, .5f)))
        val second = StudyRounds.start(page, setOf("answer"))
        assertEquals(listOf("Round 1", "Round 2"), StudyRounds.rounds(second).map { it.name })
        assertEquals(2, StudyRounds.shown(second))
        val hidden = second.layers.filterNot { it.visible }.map { it.id }
        assertEquals(listOf("question"), second.strokes.filterNot { it.layerId in hidden }.map { it.id })
        assertEquals(2, second.strokes.size)
        val first = StudyRounds.show(second, 1)
        assertEquals(1, StudyRounds.shown(first)); assertTrue(first.layers.first().visible)
        assertEquals(second, StudyRounds.start(first), "an empty round is used, not another one made")
        val third = StudyRounds.start(second.copy(strokes = second.strokes + line("again", 0f, .6f, 1f, .6f, second.layers.last().id)))
        assertEquals(3, StudyRounds.shown(third)); assertEquals(listOf("Round 3"), StudyRounds.rounds(third).filter { it.visible }.map { it.name })
    }

    @Test fun onlyWhatWasCircledIsHiddenAlsoWhenItIsTypedAndAnUnusedTryLeavesNothingBehind() {
        val page = NotebookPage(strokes = listOf(line("drawing", 0f, 0f, 1f, 0f)), texts = listOf(InkText(id = "question", text = "Q"), InkText(id = "answer", text = "A")))
        val hidden = StudyRounds.start(page, setOf("answer"))
        val layer = StudyRounds.rounds(hidden).first().id
        assertEquals(listOf("answer"), hidden.texts.filter { it.layerId == layer }.map { it.id })
        assertEquals("ink", hidden.strokes.single().layerId, "a drawing nobody circled stays")
        assertEquals(page, StudyRounds.start(page, setOf("gone")), "nothing else is hidden instead")
        assertEquals(page, StudyRounds.end(hidden))
        val solved = hidden.copy(strokes = hidden.strokes + line("new", 0f, .6f, 1f, .6f, hidden.layers.last().id))
        assertEquals(solved, StudyRounds.end(solved), "a try that was used stays")
        assertEquals(1 + 2, StudyRounds.end(StudyRounds.start(solved)).layers.size)
    }

    @Test fun withoutAnswersNothingChangesAndLockedInkStays() {
        val empty = NotebookPage(); assertEquals(empty, StudyRounds.start(empty))
        val page = NotebookPage(layers = listOf(InkLayer(id = "sheet", name = "Page", locked = true), InkLayer(id = "ink", name = "Layer 1")),
            strokes = listOf(line("printed", 0f, 0f, 1f, 0f, "sheet"), line("mine", 0f, .5f, 1f, .5f)))
        assertEquals("sheet", StudyRounds.start(page).strokes.first { it.id == "printed" }.layerId)
    }

    @Test fun undoKeepsTheRatingsOfCards() {
        val before = NotebookPage(blocks = listOf(InkBlock(id = "card", kind = InkBlock.Cover), InkBlock(id = "note", kind = InkBlock.Sticky)))
        val now = before.copy(strokes = listOf(line("new", 0f, 0f, 1f, 0f)), blocks = before.blocks.map { if (it.id == "card") it.copy(review = "d=9;i=3") else it })
        val undone = before.withReviewsOf(now)
        assertTrue(undone.strokes.isEmpty()); assertEquals(listOf("d=9;i=3", ""), undone.blocks.map { it.review })
        assertEquals(before, before.withReviewsOf(before))
    }
}
