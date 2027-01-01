package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StickyFoldTest {
    private fun line(x: Float, y: Float, layer: String = "ink") = InkStroke("Pen", 0, 2f, listOf(InkPoint(x, y, .5f), InkPoint(x + .05f, y + .01f, .5f)), layerId = layer)
    private val note = InkBlock(id = "note", kind = InkBlock.Sticky, x = .2f, y = .2f, width = .4f, height = .3f)
    private val page = NotebookPage(strokes = listOf(line(.3f, .3f), line(.8f, .8f), line(.3f, .35f, "locked")), blocks = listOf(note),
        texts = listOf(InkText(id = "t", text = "on it", x = .25f, y = .4f), InkText(id = "u", text = "away", x = .1f, y = .9f)),
        images = listOf(InkImage(id = "i", path = "p", x = .3f, y = .25f, width = .1f, height = .1f)),
        layers = listOf(InkLayer(id = "ink", name = "Layer 1"), InkLayer(id = "locked", name = "Layer 2", locked = true)))

    private fun seen(page: NotebookPage) = page.layers.filter { it.visible }.map { it.id }.toSet().let { shown -> page.strokes.count { it.layerId in shown } to (page.texts.count { it.layerId in shown } to page.images.count { it.layerId in shown }) }

    @Test fun whatIsOnTheNoteGoesAndComesBackWithIt() {
        val folded = StickyFold.toggled(page, "note", .05f)
        assertTrue(StickyFold.isFolded(folded.blocks.single())); assertEquals(.05f, folded.blocks.single().height)
        assertEquals(2 to (1 to 0), seen(folded), "a locked layer is left alone"); assertEquals(3, StickyFold.contentOf(folded, "note").size)
        assertEquals(page.layers, StickyFold.listed(folded).layers)
        assertEquals(page, StickyFold.toggled(folded, "note", .05f))
    }

    @Test fun movedWhileFoldedItOpensThereAndInsideThePage() {
        val folded = StickyFold.toggled(page, "note", .05f)
        val moved = folded.copy(blocks = folded.blocks.map { it.copy(x = .3f, y = .9f) })
        val open = StickyFold.open(moved, "note")
        assertEquals(.3f to .7f, open.blocks.single().let { it.x to it.y }); assertEquals(.4f, open.strokes.first().points.first().x, .0001f); assertEquals(.8f, open.strokes.first().points.first().y, .0001f)
        assertEquals(.9f, StickyFold.open(moved, "note", sides = false, bottom = false).blocks.single().y)
    }

    @Test fun aNoteThatIsGoneTakesItsContentAlong() {
        val folded = StickyFold.toggled(page, "note", .05f)
        assertEquals(folded, StickyFold.tidy(folded)); assertEquals(page, StickyFold.tidy(page))
        val gone = StickyFold.tidy(folded.copy(blocks = emptyList()))
        assertEquals(2, gone.strokes.size); assertEquals(listOf("u"), gone.texts.map { it.id }); assertEquals(0, gone.images.size); assertEquals(page.layers, gone.layers)
    }

    @Test fun aCopyOfAFoldedNoteIsWhole() {
        val folded = StickyFold.toggled(page, "note", .05f)
        val copy = StickyFold.whole(ObjectClipboard(blocks = folded.blocks), folded)
        assertEquals(listOf(note), copy.blocks); assertEquals(Triple(1, 1, 1), Triple(copy.strokes.size, copy.texts.size, copy.images.size))
        val other = ObjectClipboard(strokes = page.strokes, blocks = page.blocks); assertEquals(other, StickyFold.whole(other, page))
    }

    @Test fun damagedValuesAreAnOpenNote() {
        for (value in listOf("x", "1 2 3 folded-a", "a b c d folded-a", "NaN 0 1 1 folded-a", "0 0 1 1 ink")) assertFalse(StickyFold.isFolded(note.copy(folded = value)), value)
        assertEquals(page, StickyFold.open(page, "note"))
    }

    @Test fun aHandwrittenNoteGrowsWithTheWriting() {
        fun ink(left: Float, top: Float, right: Float, bottom: Float) = StrokeBounds(left, top, right, bottom)
        assertNull(StickyGrowth.grown(note, ink(.3f, .3f, .35f, .32f), 1.6f), "there is room")
        assertNull(StickyGrowth.grown(note, ink(.8f, .8f, .85f, .82f), 1.6f), "somewhere else")
        assertNull(StickyGrowth.grown(note, ink(.1f, .3f, .9f, .31f), 1.6f), "a line across the page")
        val down = assertNotNull(StickyGrowth.grown(note, ink(.3f, .48f, .33f, .51f), 1.6f))
        assertTrue(down.y + down.height > .53f); assertEquals(note.x to note.width, down.x to down.width)
        val right = assertNotNull(StickyGrowth.grown(note, ink(.57f, .3f, .62f, .32f), 1.6f)); assertEquals(.645f, right.x + right.width, .001f)
        val edge = assertNotNull(StickyGrowth.grown(note.copy(y = .69f), ink(.3f, .96f, .33f, .995f), 1.6f)); assertEquals(1f, edge.y + edge.height, .0001f)
        assertNull(StickyGrowth.grown(note.copy(text = "typed"), ink(.3f, .48f, .33f, .51f), 1.6f))
    }
}
