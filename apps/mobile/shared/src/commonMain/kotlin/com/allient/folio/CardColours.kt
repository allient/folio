package com.allient.folio

/**
 * The colours of a card on a page (a link, a file, a recording or a date), shared by every renderer so a card looks the same on
 * the tablet, in exports and on a computer. A card without colours of its own is white with a grey frame and words.
 */
object CardColours {
    const val PAPER = 0xFFFFFFFF.toInt()
    const val INK = 0xFF696F74.toInt()
    private const val DARK_INK = 0xFF252525.toInt()

    /** What [InkText.color] holds until a colour is picked: the words then follow the background. */
    const val AUTOMATIC = 0xFF252525.toInt()

    fun paper(card: InkText): Int = if (card.fill == 0) PAPER else card.fill or 0xFF000000.toInt()

    /** The words, icon and frame of [card]. */
    fun ink(card: InkText): Int = if (card.color == AUTOMATIC) readable(paper(card)) else card.color

    /** The usual grey where it can be read on [paper], else black or white, whichever stands out more. */
    fun readable(paper: Int): Int = when {
        PagePaper.contrast(INK, paper) >= 4.5f -> INK
        PagePaper.contrast(DARK_INK, paper) >= PagePaper.contrast(PAPER, paper) -> DARK_INK
        else -> PAPER
    }
}
