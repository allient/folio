package com.allient.folio.home

import kotlin.math.abs
import kotlin.math.min

/** What a search can find; [id] is also the filter's. */
internal enum class FoundKind(val id: String) { Folder("folders"), Note("notes"), Canvas("canvas"), Book("books"), Board("boards") }

/** One result. [excerpt] is the piece of its text around the words, when the title does not hold them all. */
internal data class Found(val kind: FoundKind, val id: String, val title: String, val score: Int, val changed: Long = 0, val excerpt: String = "")

/** The results of [query], best first within each kind. [near]: nothing holds the words, and these have names close to them. */
internal data class SearchResults(val query: String, val terms: List<String>, val found: List<Found>, val near: Boolean = false)

/** Why the search page suggests something before anything is typed. */
internal enum class SuggestionReason { Continue, Reading, Exam, SameFolder, Favorite, Recent }

/** [folder] names the folder of [SuggestionReason.Exam] and [SuggestionReason.SameFolder]. */
internal data class Suggested(val kind: FoundKind, val id: String, val title: String, val reason: SuggestionReason, val folder: String = "")

/** The library's search: every word has to be found, in any order, and neither capitals nor accents matter. All on the device. */
internal object LibrarySearch {
    const val RECENT_MAX = 8
    private const val SUGGESTED_MAX = 8
    private const val BEFORE = 28
    private const val AFTER = 100
    private const val EXAM_DAYS = 21
    private const val LONG_AGO = 14 * 86_400_000L

    private const val ACCENTED = "áàâäãåāăąçćčďđéèêëēęěğíìîïīıłñńňóòôöõøōőřśşšșťțúùûüūůűýÿźżž"
    private const val PLAIN = "aaaaaaaaacccddeeeeeeegiiiiiilnnnoooooooorssssttuuuuuuuyyzzz"

    /** One character for one, so a place in the folded text is the same place in the text. */
    fun fold(char: Char): Char {
        val low = char.lowercaseChar()
        if (low.code < 0x80) return low
        val at = ACCENTED.indexOf(low)
        return if (at < 0) low else PLAIN[at]
    }

    fun fold(text: String): String = buildString(text.length) { text.forEach { append(fold(it)) } }

    /** The words of a query, folded; `#word` looks only at tags. */
    fun terms(query: String): List<String> = query.split(' ', '\n', '\t', '\u00a0').map(::fold).filter { it.isNotEmpty() && it != "#" }.distinct()

    /** A tag as it is searched: each of its words with its own #, since a tag may hold spaces. */
    fun tagWords(tag: String): String = tag.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { "#$it" }

    /** Where [term] (folded) starts in [text], or -1. Folds as it goes: a library's text is never copied for a search. */
    fun find(text: String, term: String, from: Int = 0): Int {
        if (term.isEmpty()) return -1
        for (start in from..text.length - term.length) {
            var at = 0
            while (at < term.length && fold(text[start + at]) == term[at]) at++
            if (at == term.length) return start
        }
        return -1
    }

    /** The parts of [text] that match, in order and without overlaps. */
    fun marks(text: String, terms: List<String>): List<IntRange> {
        val hits = terms.map { it.removePrefix("#") }.flatMap { term ->
            generateSequence(find(text, term).takeIf { it >= 0 }) { last -> find(text, term, last + term.length).takeIf { it >= 0 } }.map { it until it + term.length }.toList()
        }.sortedBy { it.first }
        val joined = mutableListOf<IntRange>()
        hits.forEach { hit ->
            val last = joined.lastOrNull()
            if (last != null && hit.first <= last.last + 1) joined[joined.lastIndex] = last.first..maxOf(last.last, hit.last) else joined += hit
        }
        return joined
    }

    /** The words around the first of [terms] in [text], on one line; "" when none is there. */
    fun excerpt(text: String, terms: List<String>): String {
        val hit = terms.map { find(text, it) }.filter { it >= 0 }.minOrNull() ?: return ""
        var start = (hit - BEFORE).coerceAtLeast(0)
        var end = min(text.length, hit + AFTER)
        // Whole words where there are spaces, and never half of a character made of two.
        if (start > 0) (start until hit).firstOrNull { text[it].isWhitespace() }?.let { start = it + 1 }
        if (end < text.length) (end downTo hit + 1).firstOrNull { text[it].isWhitespace() }?.let { if (it - hit > AFTER / 2) end = it }
        if (start > 0 && text[start].isLowSurrogate()) start++
        if (end < text.length && text[end - 1].isHighSurrogate()) end--
        val piece = text.substring(start, end).split(' ', '\n', '\t', '\r').filter { it.isNotEmpty() }.joinToString(" ")
        return (if (start > 0) "…" else "") + piece + (if (end < text.length) "…" else "")
    }

    fun search(query: String, folders: List<NoteFolder>, notes: List<HomeNotebook>, books: List<HomeBook>, boards: List<HomeBoard>): SearchResults {
        val terms = terms(query)
        if (terms.isEmpty()) return SearchResults(query, terms, emptyList())
        val names = folders.associate { it.id to it.name }
        fun all(match: (kind: FoundKind, id: String, title: String, changed: Long, more: List<String>, folder: String, text: String) -> Found?): List<Found> = buildList {
            folders.forEach { match(FoundKind.Folder, it.id, it.name, 0, emptyList(), "", "")?.let(::add) }
            notes.forEach { match(if (it.infinite) FoundKind.Canvas else FoundKind.Note, it.id, it.title, maxOf(it.openedAt, it.updatedAt), it.tags.map(::tagWords), names[it.folderId].orEmpty(), it.searchableText)?.let(::add) }
            books.forEach { match(FoundKind.Book, it.id, it.title, maxOf(it.openedAt, it.createdAt), listOf(it.author), names[it.folderId].orEmpty(), "")?.let(::add) }
            boards.forEach { match(FoundKind.Board, it.id, it.title, it.updatedAt, emptyList(), "", "")?.let(::add) }
        }.sortedWith(compareByDescending<Found> { it.score }.thenByDescending { it.changed })

        val found = all { kind, id, title, changed, more, folder, text ->
            var score = 0
            var own = false
            val inText = mutableListOf<String>()
            for (term in terms) {
                val worth = worth(term, title, more)
                when {
                    worth > 0 -> { score += worth; own = true }
                    find(text, term) >= 0 -> { score += 20; own = true; inText += term }
                    // The folder's name helps to tell two notes apart; by itself it would bring everything in the folder.
                    find(folder, term) >= 0 -> score += 10
                    else -> return@all null
                }
            }
            if (!own) null else {
                if (fold(title) == terms.joinToString(" ")) score += 100
                Found(kind, id, title, score, changed, if (inText.isEmpty()) "" else excerpt(text, inText))
            }
        }
        if (found.isNotEmpty()) return SearchResults(query, terms, found)
        val near = all { kind, id, title, changed, more, _, _ ->
            val words = (more + title).flatMap { it.split(' ', '-', '_', '.', ',') }.map { fold(it.removePrefix("#")) }
            val far = terms.map { term -> words.minOfOrNull { word -> distance(term.removePrefix("#"), word) } ?: Int.MAX_VALUE }
            if (terms.indices.all { far[it] <= slips(terms[it]) }) Found(kind, id, title, -far.sum(), changed) else null
        }
        return SearchResults(query, terms, near, near = near.isNotEmpty())
    }

    private fun worth(term: String, title: String, more: List<String>): Int {
        val at = find(title, term)
        return when {
            at == 0 -> 100
            at > 0 && !title[at - 1].isLetterOrDigit() -> 80
            at > 0 -> 60
            more.any { find(it, term) >= 0 } -> 50
            else -> 0
        }
    }

    /** How many letters may be wrong in a word that was found nowhere. */
    private fun slips(term: String) = when { term.length < 4 -> 0; term.length < 8 -> 1; else -> 2 }

    /** Letters to change, add, leave out or swap with the next one to make [a] into [b]; both folded. */
    fun distance(a: String, b: String): Int {
        if (abs(a.length - b.length) > 2) return Int.MAX_VALUE
        var before = IntArray(0)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = min(row[j], before[j - 2] + 1)
            }
            before = last; last = row
        }
        return last[b.length]
    }

    /** What the person may be looking for before typing: each thing once, with the reason it is here. [today] is a day since 1970-01-01, 0 when unknown. */
    fun forYou(folders: List<NoteFolder>, notes: List<HomeNotebook>, books: List<HomeBook>, now: Long, today: Int): List<Suggested> {
        class Item(val kind: FoundKind, val id: String, val title: String, val folderId: String?, val opened: Long, val favorite: Boolean, val reading: Boolean)
        val items = (notes.map { Item(if (it.infinite) FoundKind.Canvas else FoundKind.Note, it.id, it.title, it.folderId, it.openedAt, it.favorite, false) } +
            books.filter { !it.missing }.map { Item(FoundKind.Book, it.id, it.title, it.folderId, it.openedAt, it.favorite, it.openedAt > 0 && it.progress > 0f && it.progress < .98f) })
            .sortedByDescending { it.opened }
        val names = folders.associate { it.id to it.name }
        val picked = LinkedHashMap<String, Suggested>()
        fun add(item: Item, reason: SuggestionReason, folder: String = "") {
            if (picked.size < SUGGESTED_MAX && item.id !in picked) picked[item.id] = Suggested(item.kind, item.id, item.title, reason, folder)
        }
        val last = items.firstOrNull { it.opened > 0 }
        last?.let { add(it, SuggestionReason.Continue) }
        items.filter { it.reading }.take(2).forEach { add(it, SuggestionReason.Reading) }
        if (today > 0) folders.filter { it.exam in today..today + EXAM_DAYS }.minByOrNull { it.exam }?.let { folder ->
            items.filter { it.folderId == folder.id && it.id !in picked }.take(2).forEach { add(it, SuggestionReason.Exam, folder.name) }
        }
        last?.folderId?.let { id -> names[id]?.let { name -> items.filter { it.folderId == id && it.id !in picked }.take(2).forEach { add(it, SuggestionReason.SameFolder, name) } } }
        items.lastOrNull { it.favorite && it.id !in picked && now - it.opened > LONG_AGO }?.let { add(it, SuggestionReason.Favorite) }
        items.filter { it.opened > 0 }.forEach { add(it, SuggestionReason.Recent) }
        return picked.values.toList()
    }

    /** [recent] with [query] first. One letter is not a search, and typing the same words again moves them up. */
    fun remember(recent: List<String>, query: String): List<String> {
        val words = query.split(' ', '\n', '\t').filter { it.isNotEmpty() }.joinToString(" ").take(80)
        if (words.length < 2) return recent
        return (listOf(words) + recent.filter { fold(it) != fold(words) }).take(RECENT_MAX)
    }

}

/** How the hosts store [HomePreferences.recentSearches]: one a line. */
object RecentSearches {
    fun encode(recent: List<String>): String = recent.joinToString("\n")
    fun decode(stored: String): List<String> = stored.split('\n').filter { it.isNotBlank() }.take(LibrarySearch.RECENT_MAX)
}
