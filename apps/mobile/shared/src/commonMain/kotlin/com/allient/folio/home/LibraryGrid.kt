package com.allient.folio.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Cards side by side on a tablet: held upright, and on its side. */
private const val UPRIGHT_COLUMNS = 4
private const val WIDE_COLUMNS = 7
/** The narrowest card that still shows its cover and a few words of its name; a small window shows fewer cards instead. */
internal val SmallestCard = 96.dp
/** Widths are rounded to whole pixels, so a density as 2.75 leaves a fraction of a dp less than calculated: a column must not be lost to it. */
private val RoundingSlack = 2.dp

/** The library's cards in grid view: how many fit side by side and how wide each is. Together they always fill the width. */
internal class LibraryGrid(val columns: Int, val tile: Dp)

/** Lays out the cards in [available]: seven beside the [rail], four on an upright tablet, and as many of [cell] as fit on a phone, at least two. */
internal fun libraryGrid(available: Dp, rail: Boolean, tablet: Boolean, cell: Dp, pad: Dp, gap: Dp): LibraryGrid {
    val room = available - pad * 2 + gap
    fun fitting(size: Dp) = ((room + RoundingSlack) / (size + gap)).toInt()
    val columns = when { rail -> minOf(WIDE_COLUMNS, fitting(SmallestCard)); tablet -> minOf(UPRIGHT_COLUMNS, fitting(SmallestCard)); else -> fitting(cell) }.coerceAtLeast(2)
    return LibraryGrid(columns, room / columns - gap)
}
