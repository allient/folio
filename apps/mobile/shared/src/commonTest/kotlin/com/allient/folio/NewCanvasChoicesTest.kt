package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the New canvas sheet offers lands on the paper settings an infinite canvas already stores: nothing new. */
class NewCanvasChoicesTest {
    @Test fun openingZoomsAreTheEditorsQuickLevelsAndTheNearestOneIsFound() {
        assertEquals(listOf(.01f, .12f, .5f, 1f, 2f, 5f), NewCanvas.zoomLevels)
        assertEquals(1f, NewCanvas.nearestZoom(1.04f))
        assertEquals(.12f, NewCanvas.nearestZoom(.1f))
        assertEquals(5f, NewCanvas.nearestZoom(9f))
        assertEquals(listOf("1%", "12%", "50%", "100%", "200%", "500%"), NewCanvas.zoomLevels.map { NewCanvas.zoomLabel(it) })
    }

    @Test fun spacingLevelsMatchWhatAPaperCanStore() {
        assertEquals((1..8).toList(), NewCanvas.spacings)
        assertEquals(NewCanvas.spacings.last(), InfinitePaper.parse("inf-dots:white:99")!!.spacing)
    }

    @Test fun changingTheSpacingKeepsThePatternAndTheColour() {
        val paper = InfinitePaper("graph", "dark", 3)
        assertEquals("inf-graph:dark:5", paper.copy(spacing = 5).template)
        assertTrue(InfinitePaper.parse(paper.copy(spacing = 5).template) == paper.copy(spacing = 5))
    }
}
