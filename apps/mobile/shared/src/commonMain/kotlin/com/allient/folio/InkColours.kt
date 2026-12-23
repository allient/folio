package com.allient.folio

/** The ink colours a person made themselves, shown after the built-in palette: oldest first, each new one at the end. Values are 0xRRGGBB. */
object InkColours {
    /** Three rows of the palette. When they are full, a new colour takes the place of the oldest. */
    const val MAX = 24

    /** [colours] with [colour] (its opacity is ignored) at the end; one that is already there, or in [palette], changes nothing. */
    fun add(colours: List<Int>, colour: Int, palette: List<Int> = emptyList()): List<Int> {
        val rgb = colour and 0xFFFFFF
        return if (rgb in colours || palette.any { it and 0xFFFFFF == rgb }) colours else (colours + rgb).takeLast(MAX)
    }

    /** [colours] without [colour]. Pens and drawings that use it keep it. */
    fun remove(colours: List<Int>, colour: Int): List<Int> = colours - (colour and 0xFFFFFF)

    /** [colours] with the ones in [shown] in that order; any other keeps its place. Nothing changes if [shown] has a colour that is not there. */
    fun reorder(colours: List<Int>, shown: List<Int>): List<Int> {
        if (shown.toSet().size != shown.size || !colours.containsAll(shown)) return colours
        val next = shown.iterator()
        return colours.map { if (it in shown) next.next() else it }
    }

    fun encode(colours: List<Int>): String = colours.joinToString(",") { it.toString(16).padStart(6, '0') }

    /** Reads [encode]'s text, leaving out whatever is not a colour. */
    fun decode(text: String): List<Int> =
        text.split(',').mapNotNull { it.takeIf { hex -> hex.length == 6 }?.toIntOrNull(16)?.takeIf { rgb -> rgb in 0..0xFFFFFF } }.distinct().takeLast(MAX)
}
