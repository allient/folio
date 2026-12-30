package com.allient.folio

/** More than this is not a passage to understand but a chapter; a translation of it would take long and fit no window. */
const val LONGEST_TRANSLATION = 3000

/**
 * Words selected in a book, ready to be translated: the lines of a PDF are joined to sentences again, with words cut at the end
 * of a line whole, and an empty line still separates paragraphs. A text that is too long ends at a word, with an ellipsis.
 */
fun translationText(selected: String): String {
    val joined = selected.replace("\u00AD", "").replace("\r\n", "\n").split(Regex("\n\\s*\n")).map { paragraph ->
        paragraph.replace(Regex("(\\p{L})[-\u2010]\\s*\n\\s*(\\p{Ll})"), "$1$2").trim().split(Regex("\\s+")).joinToString(" ")
    }.filter { it.isNotEmpty() }.joinToString("\n")
    if (joined.length <= LONGEST_TRANSLATION) return joined
    val cut = joined.take(LONGEST_TRANSLATION).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
    return cut.substring(0, cut.lastIndexOfAny(charArrayOf(' ', '\n')).takeIf { it > LONGEST_TRANSLATION / 2 } ?: cut.length) + "\u2026"
}

/** Whether [text] is long enough to tell its language by itself; a word or two can be of many. */
fun tellsItsLanguage(text: String): Boolean = text.count(Char::isLetter) >= 40

/**
 * The language to translate to from [source]: the one chosen last, else the first of [own] (the app's, then the device's) that
 * the text is not already in, else English. Null for a book in English read by a person with no other language: they are asked.
 */
fun translationTarget(source: String, chosen: String?, own: List<String>): String? = (listOfNotNull(chosen) + own + "en").firstOrNull { it != source }
