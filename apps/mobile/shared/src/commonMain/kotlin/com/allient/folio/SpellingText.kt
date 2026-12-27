package com.allient.folio

/** A word in a checked text that looks wrong. */
data class Mistake(val start: Int, val length: Int, val suggestions: List<String>)

/** The words of a line that is checked for spelling, and how they lie in the writing. */
object SpellingText {
    private val Word = Regex("\\S+")

    /** Where each word of [text] is, punctuation included. */
    fun tokens(text: String): List<IntRange> = Word.findAll(text).map { it.range }.toList()

    /** Which of [tokens] the character at [offset] is in; null between words. */
    fun tokenAt(text: String, offset: Int): Int? = tokens(text).indexOfFirst { offset in it }.takeIf { it >= 0 }

    /** Not checked: single letters, abbreviations in capitals, addresses and anything with a number in it. */
    fun checkable(word: String): Boolean {
        val letters = word.filter { it.isLetter() }
        if (letters.length < 2 || word.any { it.isDigit() || it == '@' || it == '/' || it == '.' }) return false
        return letters.any { it.isLowerCase() || !it.isUpperCase() }
    }

    /** [text] with the [length] characters from [start] replaced; unchanged when they are not all there. */
    fun replace(text: String, start: Int, length: Int, by: String): String =
        if (start < 0 || length < 0 || start + length > text.length) text else text.replaceRange(start, start + length, by)

    /** [text] in stretches of at most [size] characters, cut between words where it can be. */
    fun pieces(text: String, size: Int): List<IntRange> {
        val all = mutableListOf<IntRange>()
        var from = 0
        while (from < text.length) {
            val end = if (text.length - from <= size) text.length else
                (from + size downTo from + 1).firstOrNull { text[it].isWhitespace() } ?: (from + size)
            all += from until end
            from = end
        }
        return all
    }

    /**
     * The wrong words of [span], which a checker says should be one of [suggestions]. A checker may mark several words at
     * once: they are told apart when a suggestion has as many. Only another capital or comma is not a misspelling. When
     * the mark is not about spelling for [sure] (Gboard marks grammar and spelling alike), a suggestion that looks
     * nothing like the word is a rewriting of the sentence, and the word is left alone.
     */
    fun words(span: String, suggestions: List<String>, sure: Boolean): List<Mistake> {
        val spoken = tokens(span)
        val offered = suggestions.filter { it.isNotBlank() }.distinct()
        if (spoken.size < 2) {
            if (offered.isNotEmpty() && offered.all { tokens(it).size == 1 && plain(it) == plain(span) }) return emptyList()
            val better = offered.filter { sure || alike(span, it) }
            return if (better.isEmpty() && !sure) emptyList() else listOf(Mistake(0, span.length, better))
        }
        val same = offered.map { suggestion -> tokens(suggestion).map { suggestion.substring(it) } }.filter { it.size == spoken.size }
        return spoken.mapIndexedNotNull { index, range ->
            val word = span.substring(range)
            val better = same.map { it[index] }.filter { plain(it) != plain(word) && (sure || alike(word, it)) }.distinct()
            if (better.isEmpty()) null else Mistake(range.first, word.length, better)
        }
    }

    /** Whether [word] can be a slip of the pen for [other]: about a third of its letters wrong, two swapped counting as one. */
    private fun alike(word: String, other: String): Boolean {
        val a = plain(word); val b = plain(other)
        val rows = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            rows[i][j] = minOf(rows[i - 1][j] + 1, rows[i][j - 1] + 1, rows[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) rows[i][j] = minOf(rows[i][j], rows[i - 2][j - 2] + 1)
        }
        return rows[a.length][b.length] <= if (tokens(other).size > 1) 1 else maxOf(1, (maxOf(a.length, b.length) + 1) / 3)
    }

    private fun plain(word: String) = key(word.filterNot { (it.category.code.startsWith("P") && it != '\'' && it != '’') || it.isWhitespace() })

    /** A sentence with a mistake every checker of [language] finds, to learn whether there is one. */
    fun mistaken(language: String): String? = when (language.substringBefore('-').lowercase()) {
        "en" -> "I will recieve it tomorrow."
        "es" -> "Quiero ir tambein a la playa."
        "pt" -> "Eu quero ir tambme à praia."
        "fr" -> "Merci beacoup pour votre aide."
        "de" -> "Ich weiß es nciht genau."
        "it" -> "Grazie mlile per il tuo aiuto."
        "tr" -> "Bu akşam eve gidiyourm."
        "hi" -> "यह किताब बहुत अच्छछी है।"
        else -> null
    }

    /** The same for a word however its capitals are written. */
    fun key(word: String): String = word.lowercase()

    /**
     * Strokes, given by their left and right edges, cut into [count] words at the widest gaps between them. Each word is a
     * list of indices into [edges], in the order they were written. Null when there are not that many gaps.
     */
    fun cut(edges: List<Pair<Float, Float>>, count: Int): List<List<Int>>? {
        val order = edges.indices.sortedBy { edges[it].first }
        val gaps = mutableListOf<Pair<Int, Float>>()
        var right = Float.NEGATIVE_INFINITY
        order.forEachIndexed { place, index ->
            if (place > 0 && edges[index].first > right) gaps += place to edges[index].first - right
            right = maxOf(right, edges[index].second)
        }
        if (count < 1 || gaps.size < count - 1) return null
        val cuts = listOf(0) + gaps.sortedByDescending { it.second }.take(count - 1).map { it.first }.sorted() + order.size
        return cuts.zipWithNext { from, to -> order.subList(from, to).sorted() }
    }
}
