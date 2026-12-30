package com.allient.folio.reader

/** A book of [pageCount] pages shown two at a time. With [cover] the first page stands alone, as in a printed book, and the pairs start after it. */
data class Spreads(val pageCount: Int, val cover: Boolean) {
    private val shift = if (cover) 1 else 0
    val count get() = if (pageCount <= 0) 0 else (pageCount - 1 + shift) / 2 + 1

    fun of(page: Int) = (page.coerceIn(0, (pageCount - 1).coerceAtLeast(0)) + shift) / 2

    /** The two pages of a spread in reading order, null where there is none (beside the cover, after the last page). */
    fun pages(spread: Int): List<Int?> = listOf(spread * 2 - shift, spread * 2 - shift + 1).map { page -> page.takeIf { it in 0 until pageCount } }

    fun first(spread: Int) = pages(spread).firstNotNullOfOrNull { it } ?: 0

    /** The page to show after going one spread on or back from [page]; [page] itself at either end. */
    fun turn(page: Int, forward: Boolean): Int = (of(page) + if (forward) 1 else -1).let { if (it in 0 until count) first(it) else page }
}
