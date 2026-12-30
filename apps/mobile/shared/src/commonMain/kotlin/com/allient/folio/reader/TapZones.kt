package com.allient.folio.reader

/** What a tap on a part of the page does. The letters are saved: never change them. */
enum class TapAction(val letter: Char) { Previous('P'), Menu('M'), Next('N'), Nothing('-') }

/**
 * What a tap does in each part of the page, as three rows of three squares. No [squares] is Folio's own way: a strip at each
 * side turns the page, the middle shows the bars and the rest of the page does nothing.
 */
data class TapZones(val squares: List<TapAction> = emptyList()) {
    val standard get() = squares.isEmpty()

    /** [x] and [y] are parts of the page, 0 to 1. [fromRight] is a book read from right to left, whose next page is at the left. */
    fun at(x: Float, y: Float, fromRight: Boolean = false): TapAction {
        if (standard) return when {
            x in .28f..0.72f && y in .28f..0.72f -> TapAction.Menu
            x > .8f -> if (fromRight) TapAction.Previous else TapAction.Next
            x < .2f -> if (fromRight) TapAction.Next else TapAction.Previous
            else -> TapAction.Nothing
        }
        // The person put each square of their own zones where they want it; Folio's follow the book.
        val across = if (fromRight && this in Presets) 1f - x else x
        fun third(part: Float) = (part * 3).toInt().coerceIn(0, 2)
        return squares[third(y) * 3 + third(across)]
    }

    /** With the next action in the square [index]. The last square that shows the bars keeps doing so, or there would be no way to them. */
    fun changed(index: Int): TapZones {
        val now = squares[index]
        if (now == TapAction.Menu && squares.count { it == TapAction.Menu } == 1) return this
        val next = TapAction.entries[(now.ordinal + 1) % TapAction.entries.size]
        return TapZones(squares.toMutableList().also { it[index] = next })
    }

    fun stored() = squares.joinToString("") { it.letter.toString() }

    companion object {
        /** Anything that is not nine known squares with a way to the bars is Folio's own way. */
        fun of(stored: String?): TapZones {
            val squares = stored.orEmpty().mapNotNull { letter -> TapAction.entries.firstOrNull { it.letter == letter } }
            return if (stored?.length == 9 && squares.size == 9 && TapAction.Menu in squares) TapZones(squares) else TapZones()
        }
        /** Either side goes on, for a hand that holds the tablet at either side; a swipe goes back. */
        val Forward = of("NMNNMNNMN")
        /** The top and the left go back, the bottom and the right go on. */
        val Corner = of("PPPPMNNNN")
        val Presets = listOf(Forward, Corner)
        /** Where a person's own zones start: a third of the page for each. */
        val Thirds = of("PMNPMNPMN")
    }
}
