package com.allient.folio.reader

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PagePartsTest {
    private fun corners(parts: PageParts) = parts.boxes().map { (if (it.top == 0f) "top" else "bottom") + if (it.left == 0f) "Left" else "Right" }

    @Test fun eachOrderReadsThePartsAsItSays() {
        assertEquals(listOf("topLeft", "bottomLeft", "topRight", "bottomRight"), corners(PageParts.Article))
        assertEquals(listOf("topRight", "topLeft", "bottomRight", "bottomLeft"), corners(PageParts.Comic))
        assertEquals(listOf("topLeft", "topRight", "bottomLeft", "bottomRight"), corners(PageParts.even(2, 2, PartOrder.Rows)))
        assertEquals(listOf("topRight", "bottomRight", "topLeft", "bottomLeft"), corners(PageParts.even(2, 2, PartOrder.ColumnsFromRight)))
    }

    @Test fun partsLieInsideTheirFrameAndFillIt() {
        val frame = PartBox(.1f, .2f, .9f, .8f)
        PageParts.Layouts.forEach { (columns, rows) ->
            val boxes = PageParts.even(columns, rows, PartOrder.Rows).boxes(frame)
            assertEquals(columns * rows, boxes.size)
            assertTrue(abs(boxes.map { it.width * it.height }.sum() - frame.width * frame.height) < .001f)
            assertEquals(frame.left, boxes.minOf { it.left }); assertEquals(frame.bottom, boxes.maxOf { it.bottom }, .0001f)
        }
    }

    @Test fun aPartThatFitsIsOneStep() {
        val steps = PageParts.Article.steps(PartBox(0f, 0f, 1f, 1f), .7f, .7f)
        assertEquals(listOf(0, 1, 2, 3), steps.map { it.part })
        assertEquals(4, PageParts.Article.steps(PartBox(0f, 0f, 1f, 1f), .7f, .8f).size, "A little taller than the screen is still shown whole")
        assertTrue(steps[1].box.top < steps[0].box.bottom, "A line of text on the edge is whole in one of them")
        assertEquals(0f, steps[0].box.top); assertEquals(1f, steps[1].box.bottom)
    }

    @Test fun aColumnTallerThanTheScreenIsReadInWindowsThatOverlap() {
        listOf(.45f, .6f, .7f, 1.6f).forEach { view ->
            val steps = PageParts.even(2, 1, PartOrder.Columns).steps(PartBox(.1f, .05f, .9f, .95f), .7f, view)
            val first = steps.filter { it.part == 0 }
            assertTrue(first.size > 1)
            assertEquals(.05f, first.first().box.top, .0001f); assertEquals(.95f, first.last().box.bottom, .0001f)
            first.zipWithNext().forEach { (a, b) -> assertTrue(b.box.top < a.box.bottom - a.box.height * .05f, "No gap at $view") }
            first.forEach { assertTrue(abs(it.box.width * .7f / it.box.height - view) < .001f, "A window has the screen's shape") }
        }
    }

    @Test fun aPlaceIsFoundAgainWhenTheScreenTurns() {
        val whole = PartBox(0f, 0f, 1f, 1f)
        val upright = PageParts.Article.steps(whole, .7f, .7f)
        val wide = PageParts.Article.steps(whole, .7f, 1.5f)
        assertTrue(wide.size > upright.size)
        assertEquals(2, wide[wide.indexOf(PartPlace(0, 2, 0))].part)
        assertEquals(1, upright[upright.indexOf(PartPlace(0, 1, 5))].part)
        assertEquals(wide.lastIndex, wide.indexOf(PartPlace.lastOf(0)))
        assertEquals(0, upright.indexOf(PartPlace(0)))
    }

    @Test fun aMovedLineKeepsClearOfTheOthers() {
        val parts = PageParts.even(3, 2, PartOrder.Rows)
        assertEquals(.4f, parts.withAcross(0, .4f).across[0])
        assertTrue(parts.withAcross(0, .95f).across.let { it[0] <= it[1] - .0999f })
        assertEquals(.1f, parts.withDown(0, -3f).down[0])
    }

    @Test fun aDivisionIsReadBackAsStored() {
        PageParts.Layouts.forEach { (columns, rows) ->
            val parts = PageParts.even(columns, rows, PartOrder.ColumnsFromRight)
            val read = PageParts.of(parts.stored())!!
            assertEquals(columns to rows, read.columns to read.rows); assertEquals(parts.order, read.order)
        }
        assertEquals("0.42||Rows", PageParts(listOf(.42f), emptyList(), PartOrder.Rows).stored())
        listOf(null, "", "x", "0.5|0.5|Sideways", "0.9,0.2||Rows", "NaN||Rows", "0.2,0.4,0.6||Rows", "0.5|a|Rows").forEach { assertNull(PageParts.of(it), it) }
    }
}
