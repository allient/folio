package com.allient.folio.reader

/**
 * The order the person reads the pages of a PDF in. The file is never changed, and everything kept about a book (marks,
 * bookmarks, links, the place it was left at) names the page of the file; only turning pages and the numbers shown ask
 * here where a page stands. [stored] is what the book keeps: empty for the order of the file. A list that does not name
 * each of [count] pages once (a damaged row, another file) is ignored.
 */
class ReadingOrder(val count: Int, order: List<Int> = emptyList()) {
    private val pages: IntArray?
    private val places: IntArray?

    init {
        val at = IntArray(if (order.size == count) count else 0) { -1 }
        order.takeIf { it.size == count }?.forEachIndexed { place, page -> if (page in at.indices && at[page] < 0) at[page] = place }
        val sound = at.isNotEmpty() && at.none { it < 0 } && at.withIndex().any { (page, place) -> page != place }
        pages = if (sound) order.toIntArray() else null
        places = if (sound) at else null
    }

    val changed get() = pages != null
    val stored: List<Int> get() = pages?.toList().orEmpty()

    /** The page of the file shown at [place]; what lies outside the book is given back as it is. */
    fun at(place: Int): Int = pages?.getOrNull(place) ?: place
    /** Where a page of the file is shown. */
    fun of(page: Int): Int = places?.getOrNull(page) ?: page
    /** The page [by] places after [page], or null past either end. */
    fun next(page: Int, by: Int): Int? = (of(page) + by).takeIf { it in 0 until count }?.let(::at)
    /** As [next], staying on the first or last page at the ends. */
    fun turn(page: Int, by: Int): Int = at((of(page) + by).coerceIn(0, (count - 1).coerceAtLeast(0)))
    /** How much of the book lies before [page], 0 to 1. */
    fun progress(page: Int): Double = if (count <= 1) 1.0 else of(page).toDouble() / (count - 1)

    /** With [page] shown at [place], the pages between moving up by one. */
    fun moved(page: Int, place: Int): ReadingOrder {
        if (page !in 0 until count) return this
        val next = (0 until count).map(::at).toMutableList()
        next.remove(page); next.add(place.coerceIn(0, count - 1), page)
        return ReadingOrder(count, next)
    }
}
