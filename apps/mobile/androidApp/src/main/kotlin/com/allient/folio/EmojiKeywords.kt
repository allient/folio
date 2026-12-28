package com.allient.folio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Search words for the emoji stickers, from the Unicode CLDR annotations (`assets/emoji-keywords/<lang>.tsv`, made by
 * `scripts/emoji-keywords.py`). One file per language is read once, off the main thread, and kept in memory. A sticker is
 * found by the words of the app language and by the English ones, so "happy" works everywhere.
 */
internal object EmojiKeywords {
    private val cache = ConcurrentHashMap<String, Map<String, String>>()

    /** The emoji key used in the files: no variation selector, so "❤" and "❤️" are the same sticker. */
    fun key(emoji: String): String = emoji.replace("️", "")

    /** The keyword file language for [locale]: its language when Folio has a file for it, else English. Every Chinese locale is `zh`. */
    fun languageOf(locale: Locale): String = locale.language.takeIf { it in LANGUAGES } ?: "en"

    private val BOM = 0xFEFF.toChar().toString()
    private val LANGUAGES = setOf("en", "es", "pt", "fr", "de", "hi", "zh", "tr")

    /** Parses a keywords file: a line is the emoji, a tab and its keywords separated by `|`. A leading BOM is ignored. */
    fun parse(text: String): Map<String, String> {
        val map = HashMap<String, String>()
        text.removePrefix(BOM).lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab > 0) map[key(line.substring(0, tab))] = line.substring(tab + 1).replace('|', ' ')
        }
        return map
    }

    /** The keywords of [language] (empty when the file is missing); read at most once. */
    suspend fun load(context: Context, language: String): Map<String, String> {
        cache[language]?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("emoji-keywords/$language.tsv").bufferedReader(Charsets.UTF_8).use { parse(it.readText()) } }.getOrDefault(emptyMap())
        }
        cache[language] = loaded
        return loaded
    }

    /** The app-language keywords and the English ones, for [StickerSearch]. */
    suspend fun forApp(context: Context): List<Map<String, String>> {
        val language = languageOf(Locale.getDefault())
        return if (language == "en") listOf(load(context, "en")) else listOf(load(context, language), load(context, "en"))
    }
}

/** What the sticker search needs to match one sticker: the keyword tables and the names of the body diagrams. */
internal class StickerSearch(private val tables: List<Map<String, String>>, private val diagramName: (String) -> String?) {
    /** The searchable texts of [item]: its keywords in every language loaded, or the diagram's name. */
    private fun texts(item: String): List<String> {
        diagramName(item)?.let { return listOf(it, item.removePrefix(AnatomyDiagrams.PREFIX).replace('-', ' ')) }
        val key = EmojiKeywords.key(item)
        return tables.mapNotNull { it[key] }
    }

    fun matches(query: String, item: String): Boolean = matchesAll(query, texts(item))

    /** Stickers of every category that match [query], each once, in the order of the lists. */
    fun filter(query: String, categories: List<Pair<String, List<String>>>): List<String> =
        categories.flatMap { it.second }.distinct().filter { matches(query, it) }
}
