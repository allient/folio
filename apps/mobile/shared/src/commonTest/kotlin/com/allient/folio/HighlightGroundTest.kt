package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Where highlighter ink is mixed with the page and where it is painted over it. */
class HighlightGroundTest {
    private fun ground(page: NotebookPage, dark: Set<String> = emptySet()) = HighlightGround(page) { it.path in dark }
    private fun mark(x: Float = .5f, y: Float = .5f, brush: String = "Highlighter") = InkStroke(brush, 0x66FFEB3B, 20f, listOf(InkPoint(x, y, .5f), InkPoint(.9f, .9f, .5f)))

    @Test fun lightPaperIsMixedAndDarkPaperPainted() {
        for (paper in listOf("", "beige", "#FFF9D6", "#E3EEF8", "#FBE6EA")) assertTrue(ground(NotebookPage(paperColor = paper)).multiplies(mark()), paper)
        for (paper in listOf("dark", "#111111", "#88AACC")) assertFalse(ground(NotebookPage(paperColor = paper)).multiplies(mark()), paper)
        assertFalse(ground(NotebookPage(template = HighlightGround.CLEAR)).multiplies(mark()))
    }
    @Test fun otherPensNever() = assertFalse(ground(NotebookPage()).multiplies(mark(brush = "Marker")))

    @Test fun aPictureUnderTheStartOfTheStrokeDecides() {
        val page = NotebookPage(paperColor = "#111111", images = listOf(InkImage(path = "scan", x = 0f, y = 0f, width = 1f, height = .6f), InkImage(path = "slide", x = 0f, y = .6f, width = 1f, height = .4f)))
        val ground = ground(page, dark = setOf("slide"))
        assertTrue(ground.multiplies(mark(y = .3f))); assertFalse(ground.multiplies(mark(y = .8f)))
    }
    @Test fun aNoteOnTopOfAPictureToo() {
        val page = NotebookPage(images = listOf(InkImage(path = "slide", x = 0f, y = 0f, width = 1f, height = 1f)),
            blocks = listOf(InkBlock(kind = InkBlock.Sticky, x = .4f, y = .4f, width = .2f, height = .2f, fill = 0xFFFFD98A.toInt())))
        assertTrue(ground(page, setOf("slide")).multiplies(mark())); assertFalse(ground(page, setOf("slide")).multiplies(mark(.1f, .1f)))
    }
    @Test fun whatIsOnAHiddenLayerDoesNotCount() {
        val page = NotebookPage(layers = listOf(InkLayer("a", "A", visible = false), InkLayer("ink", "Ink")), images = listOf(InkImage(path = "slide", x = 0f, y = 0f, width = 1f, height = 1f, layerId = "a")))
        assertTrue(ground(page, setOf("slide")).multiplies(mark()))
    }
    @Test fun darkPictures() {
        val white = -1; val black = 0xFF000000.toInt()
        assertTrue(HighlightGround.mostlyDark(IntArray(100) { if (it < 85) black else white }))
        assertFalse(HighlightGround.mostlyDark(IntArray(100) { if (it < 40) black else white }), "a page full of words")
        assertFalse(HighlightGround.mostlyDark(IntArray(100)), "see-through")
    }
}
