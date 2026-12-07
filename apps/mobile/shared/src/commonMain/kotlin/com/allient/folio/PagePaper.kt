package com.allient.folio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A paper colour offered as a choice: its [id] is the stored `paperColor` for white ("" stored), beige and dark, and a "#RRGGBB" for the rest. */
class PaperPreset(val id: String, val argb: Int)

/**
 * The colour of a notebook page (`paperColor`, written only when set): "beige" or "dark" for the two old presets, "#RRGGBB" for
 * any other colour, nothing for white. A value that is none of these (a typo, a newer kind of colour) reads as white, so a note
 * is never unreadable; versions of Folio from before custom colours do the same. Whether a paper is dark is decided by its
 * luminance, not by its id.
 */
object PagePaper {
    private val HEX = Regex("#[0-9A-Fa-f]{6}")

    /** The presets of the colour menu, in order. Everything after the first three is stored as its hex. */
    val presets = listOf(
        PaperPreset("white", 0xFFFFFFFF.toInt()), PaperPreset("beige", 0xFFFFF4E0.toInt()), PaperPreset("dark", 0xFF4A4A4A.toInt()),
        PaperPreset("#ECECEC", 0xFFECECEC.toInt()), PaperPreset("#FFF9D6", 0xFFFFF9D6.toInt()), PaperPreset("#E4F2E4", 0xFFE4F2E4.toInt()),
        PaperPreset("#E3EEF8", 0xFFE3EEF8.toInt()), PaperPreset("#FBE6EA", 0xFFFBE6EA.toInt()), PaperPreset("#111111", 0xFF111111.toInt()),
    )

    fun isHex(id: String): Boolean = HEX.matches(id)

    fun stored(id: String): String = when {
        id == "beige" || id == "dark" -> id
        HEX.matches(id) -> id.uppercase()
        else -> ""
    }

    /** The stored value for an opaque or translucent [argb] colour (its alpha is ignored): a preset's id where it is one, else "#RRGGBB". */
    fun fromArgb(argb: Int): String = when (val rgb = argb or 0xFF000000.toInt()) {
        0xFFFFFFFF.toInt() -> ""
        InfinitePaper.colorArgb("beige") -> "beige"
        InfinitePaper.colorArgb("dark") -> "dark"
        else -> "#" + (rgb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
    }

    fun argb(stored: String): Int = InfinitePaper.colorArgb(stored)

    /** WCAG relative luminance of [argb], 0 (black) to 1 (white). */
    fun luminance(argb: Int): Float {
        fun channel(shift: Int): Float { val c = ((argb shr shift) and 0xFF) / 255f; return if (c <= .03928f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f) }
        return .2126f * channel(16) + .7152f * channel(8) + .0722f * channel(0)
    }

    /** WCAG contrast ratio of two colours, 1 to 21. */
    fun contrast(a: Int, b: Int): Float { val x = luminance(a); val y = luminance(b); return (max(x, y) + .05f) / (min(x, y) + .05f) }

    /** Below this luminance dark ink and light ink read equally well, so the paper is treated as dark. */
    private const val DARK_BELOW = .2f

    fun dark(stored: String): Boolean = luminance(argb(stored)) < DARK_BELOW

    /** The ruling, grid lines and dots of a template on this paper; the three old papers keep their exact greys. */
    fun ruleColour(stored: String, small: Boolean): Int = when {
        stored == "dark" -> if (small) 0xFF888888.toInt() else 0xFF7A7A7A.toInt()
        stored == "" || stored == "beige" -> if (small) 0xFFB2B8BD.toInt() else 0xFFC7CCD1.toInt()
        dark(stored) -> mix(argb(stored), 0xFFFFFFFF.toInt(), if (small) .40f else .32f)
        else -> mix(argb(stored), 0xFF000000.toInt(), if (small) .30f else .22f)
    }

    private fun mix(from: Int, to: Int, amount: Float): Int {
        fun channel(shift: Int): Int { val a = (from shr shift) and 0xFF; val b = (to shr shift) and 0xFF; return (a + (b - a) * amount).toInt().coerceIn(0, 255) }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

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
