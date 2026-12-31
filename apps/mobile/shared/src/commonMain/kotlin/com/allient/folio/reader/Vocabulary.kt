package com.allient.folio.reader

/** A word the person saved in a book: [id] is its mark there. */
class SavedWord(val id: String, val word: String, val meaning: String, val book: String, val at: Long, val translated: Boolean = false)

/** One line of the vocabulary: a word saved in several places is one, with its newest meaning. */
class VocabularyWord(val word: String, val meaning: String, val books: List<String>, val at: Long, val ids: List<String>, val translated: Boolean)

/** The vocabulary, newest first or by name. A word stands once, however it was written ("Mad" and "mad"). */
fun vocabulary(saved: List<SavedWord>, recent: Boolean): List<VocabularyWord> {
    val words = saved.filter { it.word.isNotBlank() }.groupBy { it.word.trim().lowercase() }.values.map { same ->
        val newest = same.sortedByDescending { it.at }
        val told = newest.firstOrNull { it.meaning.isNotBlank() } ?: newest.first()
        VocabularyWord(newest.first().word.trim(), told.meaning, newest.map { it.book }.filter { it.isNotBlank() }.distinct(), newest.first().at, newest.map { it.id }, told.translated)
    }
    return if (recent) words.sortedByDescending { it.at } else words.sortedBy { it.word.lowercase() }
}

/** The list as text: a word and its meaning on each line with a tab between them, which spreadsheets and Anki read. */
fun vocabularyText(words: List<VocabularyWord>): String {
    fun plain(text: String) = text.trim().replace(Regex("\\s+"), " ")
    return words.joinToString("") { plain(it.word) + "\t" + plain(it.meaning) + "\n" }
}
