package com.allient.folio

/**
 * Whether [text] holds something a person looking at it does not see, or that shows the words around it in another order:
 * control and format characters, tag characters, blank letters, private and unassigned places, halves of a pair, and marks
 * piled on one letter or that are small letters themselves, which end as a smudge. What some
 * scripts and emoji need stays: joiners inside words of those scripts and inside emoji, and the selector after an emoji.
 */
internal fun hidesText(text: String): Boolean {
    var before = 0; var at = 0; var marks = 0
    while (at < text.length) {
        val point = text.point(at); at += if (point > 0xFFFF) 2 else 1
        val after = if (at < text.length) text.point(at) else 0
        val shows = when (point) {
            '\n'.code -> true
            ZWNJ, ZWJ -> before in Viramas && after != ZWNJ && after != ZWJ || joins(before) && joins(after) || point == ZWJ && (isEmoji(before) || before == EMOJI_STYLE) && isEmoji(after)
            // A digit takes it only as a key: 1 in a box.
            0xFE0E, EMOJI_STYLE -> isEmoji(before) || after == 0x20E3 && (before in '0'.code..'9'.code || before == '#'.code || before == '*'.code)
            else -> shows(point)
        }
        if (!shows) return true
        // A joiner or selector between marks does not begin a new letter.
        if (isMark(point)) marks++ else if (point != ZWNJ && point != ZWJ && point != 0xFE0E && point != EMOJI_STYLE) marks = 0
        if (marks > MAX_MARKS) return true
        before = point
    }
    return false
}

/** The longest run of spaces, whatever kind of space they are, and of lines with nothing on them. */
internal fun gaps(text: String): Pair<Int, Int> {
    var spaces = 0; var most = 0
    for (c in text) { spaces = if (c.isWhitespace() && c != '\n') spaces + 1 else 0; most = maxOf(most, spaces) }
    var lines = 0; var mostLines = 0
    for (line in text.split('\n')) { lines = if (line.isBlank()) lines + 1 else 0; mostLines = maxOf(mostLines, lines) }
    return most to mostLines
}

private const val ZWNJ = 0x200C
private const val ZWJ = 0x200D
private const val EMOJI_STYLE = 0xFE0F
/** The signs that join two consonants in the scripts of India, Sri Lanka, Myanmar and Cambodia. */
private val Viramas = setOf(0x94D, 0x9CD, 0xA4D, 0xACD, 0xB4D, 0xBCD, 0xC4D, 0xCCD, 0xD4D, 0xDCA, 0x1039, 0x103A, 0x17D2)
/** Letters, marks and symbols by their category that show nothing. */
private val Blank = setOf(0x34F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x180B, 0x180C, 0x180D, 0x180F, 0x2800, 0x3164, 0xFFA0, 0xFFFC)
/** Marks that are small letters over another letter: they can spell words nobody can read. */
private val MarkLetters = listOf(0x363..0x36F, 0x1DCA..0x1DCA, 0x1DD3..0x1DF4, 0x2DE0..0x2DFF, 0xA674..0xA67B, 0xA69E..0xA69F)
/** Marks among [Beyond]: of Chakma, of notes and of Adlam. */
private val MarksBeyond = listOf(0x11100..0x11102, 0x11127..0x11134, 0x11145..0x11146, 0x1D165..0x1D172, 0x1D17B..0x1D182, 0x1D185..0x1D18B, 0x1D1AA..0x1D1AD, 0x1E944..0x1E94A)
/** The most marks one letter has in ordinary writing, Hebrew with its points and accents included. */
private const val MAX_MARKS = 4
/** Signs of the Arabic script that are of the format category but show. */
private val ShownFormat = setOf(0x600, 0x601, 0x602, 0x603, 0x604, 0x605, 0x6DD, 0x8E2)
/**
 * What is taken beyond the first 65,536 places, where common Kotlin knows no categories: Chakma, Adlam, notes of music, letters
 * of mathematics, emoji and pictures, and rare Chinese characters.
 */
private val Beyond = listOf(0x11100..0x11147, 0x1D100..0x1D126, 0x1D129..0x1D158, 0x1D15A..0x1D172, 0x1D17B..0x1D1EA, 0x1D400..0x1D7FF, 0x1E900..0x1E95F, 0x1F000..0x1FAFF, 0x20000..0x2A6DF, 0x2A700..0x2EE5D, 0x30000..0x323AF)

private fun String.point(at: Int): Int {
    val high = this[at]; val low = getOrNull(at + 1)
    return if (high.isHighSurrogate() && low?.isLowSurrogate() == true) 0x10000 + (high.code - 0xD800 shl 10) + (low.code - 0xDC00) else high.code
}

private fun shows(point: Int): Boolean = if (point > 0xFFFF) Beyond.any { point in it } else point !in Blank && point !in 0xFE00..0xFE0F && MarkLetters.none { point in it } && when (point.toChar().category) {
    CharCategory.CONTROL, CharCategory.SURROGATE, CharCategory.PRIVATE_USE, CharCategory.UNASSIGNED, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR -> false
    CharCategory.FORMAT -> point in ShownFormat
    else -> true
}

/** A letter or mark of a script whose words can need a joiner: Arabic and Syriac, those of India and Sri Lanka, Myanmar, Khmer, Mongolian. */
private fun joins(point: Int) = (point in 0x620..0x8FF || point in 0x900..0xDFF || point in 0x1000..0x109F || point in 0x1780..0x17FF || point in 0x1820..0x18AA) && shows(point) &&
    point.toChar().category.let { it == CharCategory.OTHER_LETTER || it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK || it == CharCategory.MODIFIER_LETTER }

private fun isEmoji(point: Int) = point in 0x1F000..0x1FAFF || point in 0x2190..0x2BFF && point !in Blank || point in setOf(0xA9, 0xAE, 0x203C, 0x2049, 0x2122, 0x2139, 0x3030, 0x303D, 0x3297, 0x3299)

private fun isMark(point: Int) = if (point > 0xFFFF) MarksBeyond.any { point in it } else
    point.toChar().category.let { it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK || it == CharCategory.ENCLOSING_MARK }
