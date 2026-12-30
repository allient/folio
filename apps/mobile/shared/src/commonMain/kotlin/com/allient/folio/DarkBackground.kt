package com.allient.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

/**
 * The background of the dark theme, chosen apart from the accent. Stored as an id, or as "#RRGGBB" for a colour of the
 * person's own. [FolioColors] derives every other dark surface and line from it.
 */
object DarkBackground {
    const val DEFAULT = "default"
    /** Folio's own charcoal; the palette in [FolioColors] was drawn for it. */
    val Folio = Color(0xFF17191B)
    /** The ready-made ones, in the order they are offered. "green" is the tint of the dark theme Folio had until
     * 1.0.66 (`#14201D`), stronger: that one looked black. */
    val presets: List<Pair<String, Color>> = listOf(DEFAULT to Folio, "black" to Color.Black, "gray" to Color(0xFF121212),
        "charcoal" to Color(0xFF1E1E1E), "green" to Color(0xFF10302A))

    /** Light text must stay readable on every surface above the background, so nothing brighter than this is taken. */
    private const val BRIGHTEST = .025f

    fun isOwn(stored: String) = stored.startsWith("#")

    /** [stored] if this version knows it, else the default. */
    fun known(stored: String?): String = when {
        stored == null -> DEFAULT
        presets.any { it.first == stored } -> stored
        isOwn(stored) && stored.length == 7 && stored.drop(1).all { it in '0'..'9' || it in 'A'..'F' } -> own(0xFF000000.toInt() or stored.drop(1).toInt(16))
        else -> DEFAULT
    }

    /** What to store for a picked colour: the same hue, darkened as far as the text needs. */
    fun own(argb: Int): String {
        val picked = Color(argb).copy(alpha = 1f)
        var step = 0
        while (step < 50 && lerp(picked, Color.Black, step * .02f).luminance() > BRIGHTEST) step++
        return "#" + (lerp(picked, Color.Black, step * .02f).toArgb() and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
    }

    fun colour(stored: String): Color = presets.firstOrNull { it.first == stored }?.second
        ?: if (known(stored) == DEFAULT) Folio else Color(0xFF000000.toInt() or known(stored).drop(1).toInt(16))
}
