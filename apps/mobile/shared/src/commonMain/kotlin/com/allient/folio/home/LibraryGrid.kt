package com.allient.folio.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What the sidebar takes from the library: its own width and the line beside it. */
internal val SidebarWidth = 264.dp
internal val SidebarLine = 1.dp

/**
 * Room missing for a whole column that still counts as enough. The sidebar and its line are each rounded to whole pixels, so on
 * a density as 2.75 they leave a fraction of a dp less than calculated, and a whole column was lost to it.
 */
private val RoundingSlack = 2.dp

/** The library's cards in grid view: how many fit side by side and how wide each is. Together they always fill the width. */
internal class LibraryGrid(val columns: Int, val tile: Dp)

/**
 * Lays out cards of at least [cell] in [available]. On a [wide] [screen], one with the sidebar, as many
 * cards fit as there is room for at the size they have beside it, and they share what is left over: hiding it adds columns and
 * never shrinks a card, nor leaves an empty strip on the right (issue #50).
 */
internal fun libraryGrid(available: Dp, screen: Dp, wide: Boolean, cell: Dp, pad: Dp, gap: Dp): LibraryGrid {
    val sized = if (wide) screen - SidebarWidth - SidebarLine else available
    val sizedColumns = ((sized - pad * 2 + gap) / (cell + gap)).toInt().coerceAtLeast(2)
    val tile = (sized - pad * 2 - gap * (sizedColumns - 1)) / sizedColumns
    val columns = ((available + RoundingSlack - pad * 2 + gap) / (tile + gap)).toInt().coerceAtLeast(2)
    return LibraryGrid(columns, (available - pad * 2 - gap * (columns - 1)) / columns)
}
