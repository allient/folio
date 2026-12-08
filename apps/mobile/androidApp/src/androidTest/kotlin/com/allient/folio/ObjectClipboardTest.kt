package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObjectClipboardTest {
    private val image = InkImage(path = "/media/page.png", x = .1f, y = .2f, width = .5f, height = .4f, layerId = "ink", rotation = 15f, z = 1f)
    private val text = InkText(text = "Hello", x = .2f, y = .3f, boxWidth = .3f, layerId = "ink", z = 3f)

    @Test fun pastedCopiesGetNewIdsOnTheActiveLayerAndShareTheImageFile() {
        val pasted = ObjectClipboard(listOf(image), listOf(text)).pasted(layerId = "layer-2", z = 7f, infiniteCanvas = false)
        val copy = pasted.images.single(); val copiedText = pasted.texts.single()
        assertNotEquals(image.id, copy.id); assertNotEquals(text.id, copiedText.id)
        assertEquals("layer-2", copy.layerId); assertEquals("layer-2", copiedText.layerId)
        assertEquals(image.path, copy.path)
        assertEquals(15f, copy.rotation); assertEquals("Hello", copiedText.text)
        assertEquals(7f, copy.z); assertEquals(7f, copiedText.z)
    }

    @Test fun pastedCopiesAreOffsetSoTheyDoNotHideTheOriginal() {
        val pasted = ObjectClipboard(listOf(image), listOf(text)).pasted("ink", 1f, infiniteCanvas = false)
        assertEquals(image.x + .03f, pasted.images.single().x, 1e-4f); assertEquals(image.y + .03f, pasted.images.single().y, 1e-4f)
        assertEquals(text.x + .03f, pasted.texts.single().x, 1e-4f)
    }

    @Test fun pastedCopiesStayOnThePage() {
        val wide = image.copy(x = .1f, y = .55f, width = .9f, height = .45f)
        val pasted = ObjectClipboard(listOf(wide)).pasted("ink", 1f, infiniteCanvas = false).images.single()
        assertTrue(pasted.x + pasted.width <= 1f + 1e-4f); assertTrue(pasted.y + pasted.height <= 1f + 1e-4f)
    }

    @Test fun emptyClipboardHasNoItems() {
        assertTrue(ObjectClipboard().isEmpty())
        assertEquals(2, ObjectClipboard(listOf(image), listOf(text)).size)
    }

    @Test fun pastedInkAndNotesGetNewIdsOnTheActiveLayerAndMoveTogether() {
        val stroke = InkStroke("Pen", 0, 2f, listOf(InkPoint(.1f, .1f, .5f), InkPoint(.4f, .2f, .5f)), id = "stroke", layerId = "ink")
        val note = InkBlock(id = "note", kind = InkBlock.Sticky, x = .5f, y = .5f, width = .2f, height = .1f, layerId = "ink", z = 1f)
        val pasted = ObjectClipboard(strokes = listOf(stroke), blocks = listOf(note)).pasted("layer-2", 9f, infiniteCanvas = false)
        assertNotEquals("stroke", pasted.strokes.single().id); assertNotEquals("note", pasted.blocks.single().id)
        assertEquals("layer-2", pasted.strokes.single().layerId); assertEquals("layer-2", pasted.blocks.single().layerId)
        assertEquals(.13f, pasted.strokes.single().points.first().x, 1e-4f); assertEquals(.53f, pasted.blocks.single().x, 1e-4f)
        assertEquals(9f, pasted.blocks.single().z)
        assertEquals(2, ObjectClipboard(strokes = listOf(stroke), blocks = listOf(note)).size)
    }
}
