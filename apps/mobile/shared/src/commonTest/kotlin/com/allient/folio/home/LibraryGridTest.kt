package com.allient.folio.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryGridTest {
    private fun wide(available: Dp) = libraryGrid(available, rail = true, tablet = true, cell = 148.dp, pad = 24.dp, gap = 16.dp)
    private fun upright(available: Dp) = libraryGrid(available, rail = false, tablet = true, cell = 148.dp, pad = 28.dp, gap = 20.dp)

    @Test
    fun tabletsShowSevenCardsOnTheirSideAndFourUpright() {
        // Beside the 100 dp rail: a 960, a 1163 (3200 px at 440 dpi) and a 1280 dp wide screen.
        for (width in listOf(960, 1163, 1280)) assertEquals(7, wide((width - RailWidth.value).dp).columns, "$width dp")
        for (width in listOf(600, 727, 800)) assertEquals(4, upright(width.dp).columns, "$width dp")
    }

    @Test
    fun cardsFillTheWidthAtEveryDensity() {
        for (pixels in listOf(1200, 1600, 1920, 2136, 2560, 3200)) for (dpi in 160..480) {
            val density = dpi / 160f
            val available = (floor(pixels - RailWidth.value * density) / density).dp
            if (available < 520.dp) continue
            val grid = wide(available)
            assertTrue(abs((grid.tile * grid.columns + 16.dp * (grid.columns - 1) + 48.dp - available).value) < .01f, "$pixels px at $dpi dpi")
        }
    }

    @Test
    fun aSmallWindowShowsFewerCardsThatCanStillBeRead() {
        for (width in 300..1400) {
            val grid = wide(width.dp)
            assertTrue(grid.columns in 2..7 && grid.tile >= SmallestCard - 2.dp, "$width dp: ${grid.columns} of ${grid.tile}")
        }
    }

    @Test
    fun aPhoneFillsItsWidthWithItsCards() {
        val grid = libraryGrid(411.dp, rail = false, tablet = false, cell = 140.dp, pad = 20.dp, gap = 18.dp)
        assertEquals(2, grid.columns)
        assertTrue(abs((grid.tile * 2 + 18.dp + 40.dp - 411.dp).value) < .01f)
    }
}
