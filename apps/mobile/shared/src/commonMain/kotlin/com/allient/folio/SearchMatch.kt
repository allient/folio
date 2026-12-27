package com.allient.folio

/** Letters with accents grouped by what they fold to, so "cafe" finds "café" and "nino" finds "niño". */
private val FOLDS: Map<Char, String> = buildMap {
    listOf("a" to "àáâãäåāăą", "c" to "çćč", "d" to "ďđ", "e" to "èéêëēėęě", "g" to "ğ", "i" to "ìíîïīįı", "l" to "ł",
        "n" to "ñńň", "o" to "òóôõöøōő", "r" to "ř", "s" to "śšşș", "t" to "ťţ", "u" to "ùúûüūůűų", "y" to "ýÿ",
        "z" to "źżž", "ae" to "æ", "oe" to "œ", "ss" to "ß").forEach { (plain, accented) -> accented.forEach { put(it, plain) } }
    put('\u0307', "") // The dot left over when Turkish İ is lowercased.
}

/**
 * Lowercases [text] and folds Latin accents, so a search ignores case and accents. Done in plain Kotlin because this
 * file is common code (no `java.text.Normalizer`).
 */
fun normalizeForSearch(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text.lowercase()) { val plain = FOLDS[c]; if (plain == null) out.append(c) else out.append(plain) }
    return out.toString()
}

/** The normalized words of [text]: split on anything that is not a letter or a digit. */
fun searchWords(text: String): List<String> {
    val words = mutableListOf<String>()
    val current = StringBuilder()
    for (c in normalizeForSearch(text)) {
        if (c.isLetterOrDigit()) current.append(c)
        else if (current.isNotEmpty()) { words += current.toString(); current.clear() }
    }
    if (current.isNotEmpty()) words += current.toString()
    return words
}

private fun String.hasCjk() = any { it.code in 0x3040..0x30FF || it.code in 0x3400..0x9FFF || it.code in 0xF900..0xFAFF }

/**
 * Whether every word of [query] starts a word of [texts] ("hap" finds "happy face"), ignoring case and accents. Chinese
 * has no spaces between words, so a query word with Chinese characters only has to appear inside one. An empty query
 * matches everything.
 */
fun matchesAll(query: String, texts: List<String>): Boolean {
    val wanted = searchWords(query)
    if (wanted.isEmpty()) return true
    val have = texts.flatMap { searchWords(it) }
    return wanted.all { w -> have.any { if (w.hasCjk()) it.contains(w) else it.startsWith(w) } }
}
