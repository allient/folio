package com.allient.folio.assistant

import com.allient.folio.CardPaper
import com.allient.folio.InkBlock
import com.allient.folio.InkLayer
import com.allient.folio.InkText
import com.allient.folio.NotebookPage
import com.allient.folio.ShapeConnections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantPagesTest {
    private val aspect = 1.6f
    private val width = { line: String, like: InkText -> line.length * like.size * .5f / 600f }
    private val like = InkText(text = "", size = 18f)

    @Test fun wordsGoUnderWhatIsThereAndOnToMorePages() {
        val page = NotebookPage(texts = listOf(InkText(text = "Title", y = .3f)))
        val one = assertNotNull(AssistantPages.write(page, "**Hello** there\n- one", like, aspect, false, width))
        assertEquals(1, one.size); assertEquals("Hello there\n• one", one[0].texts.last().text); assertTrue(one[0].texts.last().y > .3f)
        val long = assertNotNull(AssistantPages.write(page, List(90) { "Line $it" }.joinToString("\n"), like, aspect, false, width))
        assertTrue(long.size > 1); assertEquals(90, long.sumOf { p -> p.texts.filter { "Line" in it.text }.sumOf { it.text.lines().size } })
        assertEquals(page.id, long[0].id); assertTrue(long.flatMap { it.texts }.all { it.y in 0f..1f })
        assertEquals(1, assertNotNull(AssistantPages.write(page, List(90) { "Line $it" }.joinToString("\n"), like, aspect, true, width)).size)
        assertNull(AssistantPages.write(page.copy(layers = listOf(InkLayer(id = "ink", name = "a", locked = true))), "x", like, aspect, false, width))
    }

    @Test fun whatTheAssistantReadsHasHandlesAndIsErasedByThem() {
        val page = NotebookPage(texts = listOf(InkText(text = "B", y = .5f), InkText(text = "A", y = .1f)), blocks = listOf(InkBlock(kind = InkBlock.Sticky, text = "note", y = .3f)))
        val parts = AssistantPages.parts(page, emptyList())
        assertEquals(listOf("t1", "n1", "t2"), parts.map { it.handle }); assertEquals("A", parts[0].line)
        val left = AssistantPages.without(page, parts[1].ids + parts[2].ids)
        assertEquals(listOf("A"), left.texts.map { it.text }); assertTrue(left.blocks.isEmpty())
        val locked = page.copy(layers = page.layers.map { it.copy(locked = true) })
        assertEquals(locked, AssistantPages.without(locked, parts.flatMap { it.ids }.toSet()))
    }

    @Test fun cardsAreFourToAPageEachWithACoveredAnswer() {
        val pages = CardPaper.written(List(6) { "Question $it" to "An answer that is a good deal longer than one line of the card and so must be broken, number $it" }, "white", like, aspect, width)
        assertEquals(listOf(4, 2), pages.map { p -> p.blocks.count { it.kind == InkBlock.Cover } }); assertEquals(0, pages.sumOf(CardPaper::ready))
        for (page in pages) page.texts.forEachIndexed { index, text ->
            val room = CardPaper.rooms[index / 2]; val foot = text.y + (text.text.lines().size - 1) * text.size / 600f / aspect * 1.25f
            assertTrue(if (index % 2 == 0) text.y > room.top && foot < room.line else text.y > room.line && foot < room.bottom)
            assertTrue(text.text.lines().all { width(it, text) + text.x < CardPaper.RIGHT })
        }
    }

    private fun chart(boxes: String, vararg arrows: String) = FlowChart(boxes.split(' ').map { FlowChart.Box(it, "Box $it", if (it == "q") "decision" else "step") }, arrows.map { FlowChart.Arrow(it.substringBefore('>'), it.substringAfter('>').substringBefore(':'), it.substringAfter(':', "")) })

    @Test fun aChartStandsInRowsWithoutBoxesOverEachOther() {
        val chart = chart("a q b c d", "a>q", "q>b:Yes", "q>c:No", "b>d", "c>d", "d>a")
        assertNull(chart.complaint()); assertEquals(listOf(1, 1, 2, 1), chart.rows().map { it.size })
        val page = assertNotNull(chart.on(NotebookPage(), "ink", .1f, aspect, false, like, width))
        val shapes = page.strokes.filterNot(ShapeConnections::isConnector); assertEquals(5, shapes.size); assertEquals(6, page.strokes.count(ShapeConnections::isConnector))
        val boxes = shapes.map { ShapeConnections.box(it, 1000f, 1600f) }
        boxes.forEachIndexed { i, a -> boxes.drop(i + 1).forEach { b -> assertTrue(!a.overlaps(b), "$a $b") } }
        assertTrue(page.strokes.all { s -> s.points.all { it.x in 0f..1f && it.y in 0f..1f } }); assertEquals(7, page.texts.size)
    }

    @Test fun aChartThatCannotBeDrawnSaysWhy() {
        assertNotNull(chart("a b", "a>x").complaint()); assertNotNull(FlowChart(emptyList(), emptyList()).complaint())
        assertNotNull(chart("a b c d e f", "a>b", "a>c", "a>d", "a>e", "a>f").complaint())
        assertNull(chart("a b", "a>b").on(NotebookPage(), "ink", .95f, aspect, false, like, width))
    }
}
