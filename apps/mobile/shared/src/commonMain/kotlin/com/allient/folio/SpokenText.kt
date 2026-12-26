package com.allient.folio

/**
 * Cuts the text of a page into the sentences Folio reads aloud. A page's text comes with a line break at the end of every
 * printed line, so a break only ends a sentence where the text itself seems to stop: after a heading or a paragraph.
 */
object SpokenText {
    /** One sentence: [text] as it is spoken, and where it stands in the page's own text ([start] until [end]). */
    data class Sentence(val text: String, val start: Int, val end: Int)

    /** The longest piece handed to the voice at once. */
    const val LONGEST = 600

    /** Pdfium's mark for a word cut at the end of a line. */
    private const val WORD_CUT = '\u0002'
    private const val STOPS = ".!?…"
    private const val WIDE_STOPS = "。！？．।॥"
    private const val CLOSERS = "\"'”’»)]」』"
    private val short = setOf(
        "mr", "mrs", "ms", "dr", "prof", "st", "sr", "jr", "vs", "etc", "fig", "figs", "eq", "ref", "vol", "ch", "sec", "pp", "no", "nos", "ed", "eds", "al", "approx", "cf", "ca",
        "e.g", "i.e", "a.m", "p.m", "u.s", "ej", "pág", "núm", "sra", "dra", "ex", "bzw", "z.b", "d.h", "nr", "abb", "bspw", "ggf", "usw", "p", "art",
    )

    fun sentences(raw: String): List<Sentence> {
        val out = mutableListOf<Sentence>()
        paragraphs(raw).forEach { (from, to) ->
            var start = from; var i = from
            while (i < to) {
                if (ends(raw, i, to)) {
                    var end = i + 1
                    while (end < to && (raw[end] in STOPS || raw[end] in WIDE_STOPS || raw[end] in CLOSERS)) end++
                    add(raw, start, end, out); start = end; i = end
                } else i++
            }
            add(raw, start, to, out)
        }
        return out
    }

    /** Whether the character at [i] ends a sentence. */
    private fun ends(raw: String, i: Int, to: Int): Boolean {
        val c = raw[i]
        if (c in WIDE_STOPS) return true
        if (c !in STOPS) return false
        var next = i + 1
        while (next < to && (raw[next] in STOPS || raw[next] in CLOSERS)) next++
        if (next >= to) return true
        if (!raw[next].isWhitespace()) return false // 3.14, example.org
        while (next < to && (raw[next].isWhitespace() || raw[next] in "\"'“‘«([")) next++
        if (next < to && raw[next].isLowerCase()) return false
        if (c != '.') return true
        var word = i
        while (word > 0 && !raw[word - 1].isWhitespace() && raw[word - 1] !in "([\"“‘«") word--
        val before = raw.substring(word, i).lowercase()
        // An initial ("J. Smith") or a number at the start of a list ("2. Methods") goes on; so does a known short form.
        return before !in short && !(before.length == 1 && before[0].isLetter()) && !(before.isNotEmpty() && before.all { it.isDigit() } && startsLine(raw, word))
    }

    private fun startsLine(raw: String, at: Int): Boolean {
        var i = at - 1
        while (i >= 0 && raw[i] == ' ') i--
        return i < 0 || raw[i] == '\n' || raw[i] == '\r'
    }

    /** The stretches of text that belong together: a line goes on into the next one unless it is a short line that stops. */
    private fun paragraphs(raw: String): List<Pair<Int, Int>> {
        val lines = mutableListOf<Pair<Int, Int>>(); var start = 0; var i = 0
        while (i <= raw.length) {
            if (i == raw.length || raw[i] == '\n' || raw[i] == '\r') {
                lines += start to i
                if (i + 1 < raw.length && raw[i] == '\r' && raw[i + 1] == '\n') i++
                start = i + 1
            }
            i++
        }
        val widest = lines.maxOf { (a, b) -> b - a }
        val out = mutableListOf<Pair<Int, Int>>(); var open = -1; var last = 0
        lines.forEachIndexed { index, (a, b) ->
            if (raw.substring(a, b).isBlank()) { if (open >= 0) out += open to last; open = -1; return@forEachIndexed }
            if (open < 0) open = a
            last = b
            val next = lines.getOrNull(index + 1)?.let { (x, y) -> raw.substring(x, y).trimStart().firstOrNull() }
            val cut = raw[b - 1] == WORD_CUT || raw[b - 1] == '-'
            if (next != null && !cut && b - a < widest * .6f && !next.isLowerCase() && raw.substring(a, b).trimEnd().lastOrNull() !in setOf(',', ';', ':')) { out += open to last; open = -1 }
        }
        if (open >= 0) out += open to last
        return out
    }

    private fun add(raw: String, from: Int, to: Int, out: MutableList<Sentence>) {
        var start = from; var end = to
        while (start < end && raw[start].isWhitespace()) start++
        while (end > start && raw[end - 1].isWhitespace()) end--
        while (end - start > LONGEST) {
            val cut = (start + LONGEST downTo start + LONGEST / 2).firstOrNull { raw[it].isWhitespace() } ?: (start + LONGEST)
            say(raw, start, cut)?.let { out += it }
            start = cut
            while (start < end && raw[start].isWhitespace()) start++
        }
        say(raw, start, end)?.let { out += it }
    }

    /** The words as they are spoken: one line, words cut at a line's end joined again. Nothing without a letter or a digit is read. */
    private fun say(raw: String, from: Int, to: Int): Sentence? {
        val spoken = StringBuilder(); var i = from
        while (i < to) {
            val c = raw[i]
            var next = i + 1
            while (next < to && raw[next].isWhitespace()) next++
            val lineEnds = (i + 1 until next).any { raw[it] == '\n' || raw[it] == '\r' }
            when {
                c == WORD_CUT -> { i = next; continue }
                c == '-' && lineEnds && i > from && raw[i - 1].isLetter() && next < to && raw[next].isLowerCase() -> { i = next; continue }
                c.isWhitespace() -> if (spoken.isNotEmpty() && spoken.last() != ' ') spoken.append(' ')
                c == '\u00AD' -> Unit
                else -> spoken.append(c)
            }
            i++
        }
        val text = spoken.toString().trim()
        return if (text.any { it.isLetterOrDigit() }) Sentence(text, from, to) else null
    }

    /** The speeds offered for a voice and for a recording. */
    val speeds = listOf(.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
}
