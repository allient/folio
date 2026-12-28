package com.allient.folio.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryGridTest {
    private fun grid(available: Dp, screen: Dp) = libraryGrid(available, screen, wide = true, cell = 136.dp, pad = 28.dp, gap = 22.dp)

    /** What is left beside the sidebar on a screen of [pixels], where each width is rounded to whole pixels. */
    private fun besideSidebar(pixels: Int, density: Float) =
        ((pixels - (SidebarWidth.value * density).roundToInt() - (SidebarLine.value * density).roundToInt()) / density).dp

    private fun LibraryGrid.right() = (tile * columns + 22.dp * (columns - 1) + 56.dp).value

    @Test
    fun cardsFillTheWidthAtEveryDensityWithAndWithoutTheSidebar() {
        for (pixels in listOf(1200, 1600, 1920, 2136, 2560, 3200)) for (dpi in 160..480) {
            val density = dpi / 160f
            val screen = (pixels / density).dp
            if (screen < 720.dp) continue
            for (available in listOf(besideSidebar(pixels, density), screen))
                assertTrue(abs(available.value - grid(available, screen).right()) < .01f, "$pixels px at $dpi dpi, $available wide")
        }
    }

    @Test
    fun theReportedTabletGetsAllItsColumns() {
        assertEquals(3, grid(besideSidebar(2136, 2.75f), (2136 / 2.75f).dp).columns)
        assertEquals(5, grid(besideSidebar(3200, 2.75f), (3200 / 2.75f).dp).columns)
    }

    @Test
    fun hidingTheSidebarAddsColumnsAndNeverShrinksACard() {
        for (width in 720..1400) {
            val screen = width.dp
            val shown = grid(screen - SidebarWidth - SidebarLine, screen)
            val hidden = grid(screen, screen)
            assertTrue(hidden.columns > shown.columns, "$screen: ${shown.columns} to ${hidden.columns} columns")
            assertTrue(hidden.tile.value >= shown.tile.value - 1f, "$screen: ${shown.tile} to ${hidden.tile}")
        }
    }

    @Test
    fun aPhoneFillsItsWidthWithItsCards() {
        val grid = libraryGrid(411.dp, 411.dp, wide = false, cell = 100.dp, pad = 16.dp, gap = 14.dp)
        assertEquals(3, grid.columns)
        assertTrue(abs((grid.tile * 3 + 14.dp * 2 + 32.dp - 411.dp).value) < .01f)
    }
}
