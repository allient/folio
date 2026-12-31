package com.allient.folio

/** Where the mini browser searches. [id] is stored; [site] is the engine's own name, never translated. A "*" stands for the language. */
enum class SearchEngine(val id: String, val site: String, private val query: String) {
    DuckDuckGo("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
    Google("google", "Google", "https://www.google.com/search?q="),
    Bing("bing", "Bing", "https://www.bing.com/search?q="),
    Startpage("startpage", "Startpage", "https://www.startpage.com/do/search?query="),
    Wikipedia("wikipedia", "Wikipedia", "https://*.wikipedia.org/w/index.php?search="),
    Wiktionary("wiktionary", "Wiktionary", "https://*.wiktionary.org/w/index.php?search=");

    /** Only letters make it into the name of a site. */
    internal fun address(language: String) = query.replace("*", language.lowercase().takeIf { it.length in 2..3 && it.all { letter -> letter in 'a'..'z' } } ?: "en")

    companion object {
        fun of(id: String?): SearchEngine = entries.firstOrNull { it.id == id } ?: DuckDuckGo
    }
}

/** More than this says no more to a search engine, and an address has a limit. */
private const val LONGEST_QUESTION = 300

/** The address that searches for [text] with [engine]. Line breaks become spaces and a long text is cut short. */
fun searchUrl(text: String, engine: SearchEngine, language: String = "en"): String {
    val question = text.trim().split(Regex("\\s+")).joinToString(" ")
    val short = if (question.length <= LONGEST_QUESTION) question
        else question.take(LONGEST_QUESTION).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trim()
    return engine.address(language) + percentEncoded(short)
}

/** Codes that Google Translate's website writes in its own way. */
private val TranslateSiteCodes = mapOf("zh" to "zh-CN", "he" to "iw", "fil" to "tl", "nb" to "no")

/**
 * Google Translate's website with [text] already in it, [from] (null: it tells the language itself) [to] a language (null: its own
 * choice). A long text ends at the last word that fits, so that the address stays short enough to be opened and kept.
 */
fun translateUrl(text: String, from: String?, to: String?): String {
    fun code(tag: String) = percentEncoded(TranslateSiteCodes[tag] ?: tag)
    val address = "https://translate.google.com/?sl=" + (from?.let(::code) ?: "auto") + (to?.let { "&tl=" + code(it) } ?: "") + "&op=translate&text="
    val room = LONGEST_ADDRESS - address.length
    val whole = percentEncoded(text.trim())
    if (whole.length <= room) return address + whole
    var end = 0; var used = 0; var word = 0
    val clean = text.trim()
    while (end < clean.length) {
        val step = if (clean[end].isHighSurrogate() && end + 1 < clean.length) 2 else 1
        used += percentEncoded(clean.substring(end, end + step)).length
        if (used > room) break
        if (clean[end].isWhitespace()) word = end
        end += step
    }
    return address + percentEncoded(clean.substring(0, if (word > end / 2) word else end))
}

private fun percentEncoded(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val char = (byte.toInt() and 0xFF).toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") append(char)
        else append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
    }
}

/** What the address field opens for [typed]: a web address, always over https, or a search for anything else. Null for nothing. */
fun webTarget(typed: String, engine: SearchEngine, language: String = "en"): String? {
    val text = typed.trim()
    if (text.isEmpty()) return null
    val address = webAddress(text)?.takeIf { "://" in text || looksLikeSite(it) } ?: return searchUrl(text, engine, language)
    return secured(address)
}

/** "3.14" and "e.g." are written with dots but are not sites: a name ends in letters, and only four numbers make an address. */
private fun looksLikeSite(address: String): Boolean {
    val host = hostOf(address).substringBefore(':')
    if (host == "localhost" || host.startsWith("[")) return true
    val parts = host.split('.')
    if (parts.all { part -> part.isNotEmpty() && part.all { it.isDigit() } }) return parts.size == 4
    return parts.last().let { it.length >= 2 && !it.all(Char::isDigit) }
}

private fun secured(address: String) = "https://" + address.substringAfter("://")

private fun hostOf(address: String): String =
    address.substringAfter("://", "").takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }.substringAfterLast('@')

/** What the mini browser does with a link. */
sealed interface WebLink {
    data object Open : WebLink
    /** Plain http, opened over https instead. */
    data class Upgrade(val address: String) : WebLink
    /** For another app (mail, phone, a map): offered, and opened only when the person says so. */
    data object Outside : WebLink
    /** Not followed: files, scripts and links that start apps. */
    data object Refused : WebLink
}

private val OutsideSchemes = setOf("mailto", "tel", "sms", "smsto", "geo")

fun webLink(address: String): WebLink = when (address.substringBefore(':', "").lowercase()) {
    "https" -> if (hostOf(address).isEmpty()) WebLink.Refused else WebLink.Open
    "http" -> if (hostOf(address).isEmpty()) WebLink.Refused else WebLink.Upgrade(secured(address))
    in OutsideSchemes -> WebLink.Outside
    else -> WebLink.Refused
}

/**
 * The site an address is really on, for the address field: no path, and no name placed before an @ to look like another
 * site. Empty for anything but https: "about:blank?https://bank.com/" is no page of the bank.
 */
fun siteName(address: String): String =
    if (address.substringBefore(':', "").lowercase() != "https" || !address.substring(5).startsWith("://")) "" else hostOf(address).lowercase().removePrefix("www.")

/** The longest address that is kept, shown or saved. A script can make one of megabytes, which Android can't save. */
private const val LONGEST_ADDRESS = 2000
/** A name on the internet has at most 253 letters; with a port. */
private const val LONGEST_SITE = 260

/** [address], or only its site when it is too long to keep; empty when even that is. */
fun keptAddress(address: String): String = if (address.length <= LONGEST_ADDRESS) address else siteName(address).let { if (it.isEmpty() || it.length > LONGEST_SITE) "" else "https://$it/" }

/**
 * [site] as it is shown where only some of it [fits]: its end stays, which says whose it is ("bank.com.account.evil.test"
 * is of evil.test), and its beginning is cut.
 */
fun shownSite(site: String, fits: (String) -> Boolean): String {
    if (site.length < 2 || fits(site)) return site
    var low = 1; var high = site.length - 1
    while (low < high) { val middle = (low + high) / 2; if (fits("…" + site.substring(middle))) high = middle else low = middle + 1 }
    return "…" + site.substring(low)
}

private val PictureTypes = setOf("*/*", "image/*", "image/png", ".png", "image/jpeg", "image/jpg", ".jpg", ".jpeg")

/** Whether a page's file field, which takes [accept], can be given a picture. */
fun takesPictures(accept: List<String>): Boolean {
    val types = accept.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    return types.isEmpty() || types.any { it in PictureTypes }
}
