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

    /** The three old papers (white, beige, dark gray): their marks keep exact fixed colours; every other paper derives them. */
    fun isLegacy(stored: String): Boolean = stored.isEmpty() || stored == "white" || stored == "beige" || stored == "dark"

    /** The ink to mix towards on [stored] paper: black on light paper, white on dark. */
    private fun inkOf(stored: String): Int = if (dark(stored)) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

    /**
     * [colour] as it reads on [stored] paper: unchanged when it already shows, otherwise pushed towards black (light paper) or white
     * (dark paper) until it does. Hue is kept as far as that allows. A thin line seldom covers a whole pixel, so what must reach
     * [minContrast] is the colour at [coverage] (1 = fully covered, .5 = a line straddling two pixel rows) blended into the paper.
     */
    fun legible(stored: String, colour: Int, minContrast: Float, coverage: Float = 1f): Int {
        val paper = argb(stored)
        fun shows(c: Int) = contrast(blend(paper, c, coverage), paper) >= minContrast
        if (shows(colour)) return colour
        val target = inkOf(stored)
        var amount = .05f
        var result = colour
        while (amount <= 1.001f) { result = blend(colour, target, amount); if (shows(result)) break; amount += .05f }
        return result
    }

    /** A mark of the paper's own tone: the paper mixed towards ink by [amount], strengthened until it shows (see [legible]). */
    fun mark(stored: String, amount: Float, minContrast: Float, coverage: Float = 1f): Int = legible(stored, blend(argb(stored), inkOf(stored), amount), minContrast, coverage)

    /** The ruling, grid lines and dots of a template on this paper; the three old papers keep their exact greys. */
    fun ruleColour(stored: String, small: Boolean): Int = when {
        stored == "dark" -> if (small) 0xFF888888.toInt() else 0xFF7A7A7A.toInt()
        stored == "" || stored == "beige" -> if (small) 0xFFB2B8BD.toInt() else 0xFFC7CCD1.toInt()
        dark(stored) -> mark(stored, if (small) .40f else .32f, 1.2f, .5f)
        else -> mark(stored, if (small) .30f else .22f, 1.2f, .5f)
    }

    /** What a sample of [ink] is shown on: [paper], or white or dark paper when the ink would not show there (it was written on a picture). */
    fun under(ink: Int, paper: String): Int =
        listOf(paper, "", "dark").map(::argb).let { papers -> papers.firstOrNull { contrast(ink, it) >= 2f } ?: papers.maxBy { contrast(ink, it) } }

    /** The minor lines, major lines and dots of an infinite canvas on a paper ([color] is "white", "beige", "dark" or "#RRGGBB"). */
    class CanvasMarks(val rule: Int, val major: Int, val dot: Int)

    /**
     * The marks of an infinite canvas pattern. White, beige and dark keep their exact greys ([preview] gives the lighter ones the
     * paper tiles use); any other paper gets marks mixed from its own colour, that still show when a one-pixel line straddles two pixel rows (half coverage): 1.25 for lines, 1.6 for major lines, 1.5 for dots at 70% coverage.
     */
    fun canvasMarks(color: String, preview: Boolean = false): CanvasMarks = when {
        isLegacy(color) && dark(color) -> if (preview) CanvasMarks(0xFF626262.toInt(), 0xFF808080.toInt(), 0xFF808080.toInt()) else CanvasMarks(0xFF707070.toInt(), 0xFF929292.toInt(), 0xFF929292.toInt())
        isLegacy(color) -> if (preview) CanvasMarks(0xFFD6DADE.toInt(), 0xFFBEC3C7.toInt(), 0xFFBEC3C7.toInt()) else CanvasMarks(0xFFC4C9CE.toInt(), 0xFFA6ACB1.toInt(), 0xFFA6ACB1.toInt())
        dark(color) -> CanvasMarks(mark(color, .28f, 1.25f, .5f), mark(color, .50f, 1.6f, .5f), mark(color, .45f, 1.5f, .7f))
        else -> CanvasMarks(mark(color, .16f, 1.25f, .5f), mark(color, .40f, 1.6f, .5f), mark(color, .35f, 1.5f, .7f))
    }

    /** [from] mixed towards [to] by [amount] (0 = from, 1 = to), opaque. */
    fun blend(from: Int, to: Int, amount: Float): Int = mix(from, to, amount)

    private fun mix(from: Int, to: Int, amount: Float): Int {
        fun channel(shift: Int): Int { val a = (from shr shift) and 0xFF; val b = (to shr shift) and 0xFF; return (a + (b - a) * amount).toInt().coerceIn(0, 255) }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** What the default dark ink writes as on bare dark paper. */
    const val LIGHT_INK: Int = 0xFFF1F1EC.toInt()

    /** The blacks Folio itself gives its pens (ballpoint and the rest, fountain pens, 4B and 6B pencils), shapes and text, without alpha. */
    private val DEFAULT_INKS = setOf(0x232927, 0x252525, 0x242629, 0x292623, 0x25221F)

    /**
     * [color] as it should read on bare dark paper of [paper]: only the app's default dark ink turns light, keeping
     * its transparency. Every other colour, black included, is the user's choice and stays. The caller decides whether
     * the paper is bare there; stored ink is never changed.
     */
    fun inkOn(paper: String, color: Int): Int =
        if (dark(paper) && (color and 0xFFFFFF) in DEFAULT_INKS) (color and 0xFF000000.toInt()) or (LIGHT_INK and 0xFFFFFF) else color
}
