package com.allient.folio

/**
 * The colour of a notebook page: the infinite canvas's white, beige and dark gray. Pages store "beige" or "dark"
 * (`paperColor`); white is stored as nothing, so notes from before page colours are unchanged.
 */
object PagePaper {
    fun stored(id: String): String = if (id == "beige" || id == "dark") id else ""
    fun argb(stored: String): Int = InfinitePaper.colorArgb(stored)
    fun dark(stored: String): Boolean = stored == "dark"

    /** What near-black ink writes as on dark paper. */
    const val LIGHT_INK: Int = 0xFFF1F1EC.toInt()

    /**
     * The colour new ink or text takes on [paper]: on dark paper the near-black inks (every channel at most 0x60,
     * which covers the default pens, gel navy and pencil graphites) turn light, keeping their transparency. Only for
     * new content: stored ink is never changed.
     */
    fun inkOn(paper: String, color: Int): Int {
        val nearBlack = (color shr 16 and 0xFF) <= 0x60 && (color shr 8 and 0xFF) <= 0x60 && (color and 0xFF) <= 0x60
        return if (dark(paper) && nearBlack) (color and 0xFF000000.toInt()) or (LIGHT_INK and 0xFFFFFF) else color
    }
}
