package com.allient.folio

/** Where a marked passage of a book leads: a page of the same book, a website, another book or a note. */
sealed interface PassageLink {
    data class Page(val page: Int) : PassageLink
    data class Web(val address: String) : PassageLink
    data class Book(val id: String) : PassageLink
    data class Note(val id: String) : PassageLink

    /** The text kept in the mark. */
    fun stored(): String = when (this) { is Page -> "page:$page"; is Web -> address; is Book -> "book:$id"; is Note -> "note:$id" }

    companion object {
        /** Null for anything a version of Folio does not know, and for an address that is no website: a file may come from anywhere. */
        fun of(stored: String): PassageLink? {
            val value = stored.substringAfter(':', "")
            return when (stored.substringBefore(':')) {
                "page" -> value.toIntOrNull()?.takeIf { it >= 0 }?.let(::Page)
                "book" -> value.ifBlank { null }?.let(::Book)
                "note" -> value.ifBlank { null }?.let(::Note)
                "http", "https" -> webAddress(stored)?.let(::Web)
                else -> null
            }
        }
    }
}

/** The word itself when [passage] is only one, without the signs around it. */
fun singleWord(passage: String): String? = passage.trim { !it.isLetterOrDigit() }.takeIf { word -> word.isNotEmpty() && word.length <= 60 && word.none { it.isWhitespace() } }

/**
 * The first of [sentences] that is still to be read after [passage], which stands somewhere in them. A sentence the passage
 * stops in the middle of is read whole, so nothing is left out. Their count when nothing is left or the passage is not found.
 */
fun afterPassage(sentences: List<String>, passage: String): Int {
    fun letters(text: String) = text.filter { it.isLetterOrDigit() }.lowercase()
    val wanted = letters(passage)
    val all = StringBuilder(); val ends = sentences.map { all.append(letters(it)); all.length }
    val at = if (wanted.isEmpty()) -1 else all.indexOf(wanted)
    if (at < 0) return sentences.size
    val stop = at + wanted.length
    return ends.indexOfFirst { it > stop }.let { if (it < 0) sentences.size else it }
}

/** What a dictionary is asked for [word], best first: as it stands, then without the usual endings of English. */
fun dictionaryForms(word: String): List<String> {
    val plain = word.trim().lowercase().replace('’', '\'')
    val forms = mutableListOf(plain)
    fun cut(ending: String, vararg instead: String) {
        if (!plain.endsWith(ending) || plain.length - ending.length < 2) return
        val stem = plain.dropLast(ending.length)
        instead.forEach { forms += stem + it }
        if (ending in setOf("ed", "ing", "er", "est") && stem.length > 2 && stem[stem.length - 1] == stem[stem.length - 2]) forms += stem.dropLast(1)
    }
    cut("'s", ""); cut("ies", "y", "ie"); cut("ied", "y", "ie"); cut("ier", "y"); cut("iest", "y"); cut("es", "", "e"); cut("s", "")
    cut("ed", "", "e"); cut("ing", "", "e"); cut("er", "", "e"); cut("est", "", "e"); cut("ly", "")
    return forms.distinct().filter { it.isNotEmpty() }
}

/** The parts of one StarDict article that are text, each with its type. [sequence] is the dictionary's `sametypesequence`. */
fun starDictFields(article: ByteArray, sequence: String): List<Pair<Char, String>> {
    val out = mutableListOf<Pair<Char, String>>(); var at = 0; var index = 0
    while (at < article.size && (sequence.isEmpty() || index < sequence.length)) {
        val type = if (sequence.isEmpty()) (article[at++].toInt() and 255).toChar() else sequence[index]
        val last = sequence.isNotEmpty() && index == sequence.lastIndex
        index++
        if (type.isUpperCase()) {
            // Sounds and pictures: a size, then the bytes. They are passed over.
            if (last || at + 4 > article.size) break
            var size = 0L; repeat(4) { size = size shl 8 or (article[at++].toLong() and 255) }
            if (size > article.size - at) break
            at += size.toInt()
        } else {
            var end = at
            if (last) end = article.size else while (end < article.size && article[end] != 0.toByte()) end++
            val text = article.decodeToString(at, end).trim('\u0000', '\n', ' ')
            if (text.isNotEmpty() && type != 'r' && type != 'w') out += type to text
            at = end + 1
        }
    }
    return out
}
