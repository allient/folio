package com.allient.folio

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Real lengths for scale drawings. A page's short side is taken as 210 mm (an A4 sheet, as the scale grid template draws
 * it), so a length means the same on every screen; at 1:100 one page millimetre is 100 real ones. Dimension lines use it
 * to label themselves.
 */
object DrawingScale {
    /** The scales offered, as the n of 1:n. */
    val scales: List<Int> = listOf(1, 2, 5, 10, 20, 50, 100, 200, 500, 1000)

    const val PAGE_SHORT_SIDE_MM = 210f

    /** Real millimetres for a line [dx] x [dy] pixels long on a page drawn [pageWidth] x [pageHeight] pixels, at 1:[scale]. */
    fun millimetres(dx: Float, dy: Float, pageWidth: Float, pageHeight: Float, scale: Int): Float {
        val pxPerMm = min(pageWidth, pageHeight) / PAGE_SHORT_SIDE_MM
        if (pxPerMm <= 0f) return 0f
        return hypot(dx, dy) / pxPerMm * scale.coerceAtLeast(1)
    }

    /**
     * A length as architects write it: whole millimetres below a metre ("450 mm"), metres with up to two decimals from a
     * metre on ("3.45 m", "12 m"); [decimal] is the locale's decimal sign.
     */
    fun label(mm: Float, decimal: Char = '.'): String {
        if (mm < 999.5f) return "${mm.roundToLong()} mm"
        val hundredths = (mm / 10f).roundToLong()
        val whole = hundredths / 100; val part = hundredths % 100
        val fraction = when { part == 0L -> ""; part % 10 == 0L -> "$decimal${part / 10}"; else -> "$decimal${part.toString().padStart(2, '0')}" }
        return "$whole$fraction m"
    }

    /** "1:100". */
    fun name(scale: Int): String = "1:$scale"
}
