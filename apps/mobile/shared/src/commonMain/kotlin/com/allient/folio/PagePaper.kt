package com.allient.folio

/**
 * The colour of a notebook page: the infinite canvas's white, beige and dark gray. Pages store "beige" or "dark"
 * (`paperColor`); white is stored as nothing, so notes from before page colours are unchanged.
 */
object PagePaper {
    fun stored(id: String): String = if (id == "beige" || id == "dark") id else ""
    fun argb(stored: String): Int = InfinitePaper.colorArgb(stored)
    fun dark(stored: String): Boolean = stored == "dark"

    /** What the default dark ink writes as on bare dark paper. */
    const val LIGHT_INK: Int = 0xFFF1F1EC.toInt()

    /** The default pens' ink and the default shape and text colour, without alpha. */
    private val DEFAULT_INKS = setOf(0x232927, 0x252525)

    /**
     * [color] as it should read on bare dark paper of [paper]: only the app's default dark ink turns light, keeping
     * its transparency. Every other colour, black included, is the user's choice and stays. The caller decides whether
     * the paper is bare there; stored ink is never changed.
     */
    fun inkOn(paper: String, color: Int): Int =
        if (dark(paper) && (color and 0xFFFFFF) in DEFAULT_INKS) (color and 0xFF000000.toInt()) or (LIGHT_INK and 0xFFFFFF) else color
}
