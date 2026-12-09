package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** The page manager gives the pages it has selected their own paper colour. */
class PageManagerColourTest {
    private val pages = listOf(NotebookPage(id = "a"), NotebookPage(id = "b", paperColor = "beige"), NotebookPage(id = "c"), NotebookPage(id = "d", paperColor = "#102030"))

    @Test fun onlyTheSelectedPagesChange() {
        val changed = pagesWithPaperColour(pages, setOf("a", "d"), "dark")
        assertEquals(listOf("dark", "beige", "", "dark").map(PagePaper::stored), changed.map { it.paperColor })
        assertEquals(pages.map { it.id }, changed.map { it.id })
    }

    @Test fun aCustomColourIsStoredAsHex() {
        assertEquals("#FF8800", pagesWithPaperColour(pages, setOf("c"), "#ff8800").first { it.id == "c" }.paperColor.uppercase())
    }

    @Test fun pagesNobodyChoseAreTheSameObjects() {
        val changed = pagesWithPaperColour(pages, setOf("a"), "beige")
        assertSame(pages[1], changed[1]); assertSame(pages[2], changed[2])
    }

    @Test fun noSelectionChangesNothing() {
        assertEquals(pages, pagesWithPaperColour(pages, emptySet(), "dark"))
    }

    @Test fun aSinglePageFromItsMenuChangesAlone() {
        val changed = pagesWithPaperColour(pages, setOf("c"), "beige")
        assertEquals(listOf("", "beige", "beige", "#102030"), changed.map { it.paperColor })
    }
}
