package com.allient.folio

/** Where the mini browser searches. [id] is stored; [site] is the engine's own name, never translated. */
enum class SearchEngine(val id: String, val site: String, internal val query: String) {
    DuckDuckGo("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
    Google("google", "Google", "https://www.google.com/search?q="),
    Bing("bing", "Bing", "https://www.bing.com/search?q="),
    Startpage("startpage", "Startpage", "https://www.startpage.com/do/search?query=");

    companion object {
        fun of(id: String?): SearchEngine = entries.firstOrNull { it.id == id } ?: DuckDuckGo
    }
}

/** More than this says no more to a search engine, and an address has a limit. */
private const val LONGEST_QUESTION = 300

/** The address that searches for [text] with [engine]. Line breaks become spaces and a long text is cut short. */
fun searchUrl(text: String, engine: SearchEngine): String {
    val question = text.trim().split(Regex("\\s+")).joinToString(" ")
    val short = if (question.length <= LONGEST_QUESTION) question
        else question.take(LONGEST_QUESTION).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trim()
    return engine.query + percentEncoded(short)
}

private fun percentEncoded(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val char = (byte.toInt() and 0xFF).toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") append(char)
        else append('%').append((byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
    }
}

/** What the address field opens for [typed]: a web address, always over https, or a search for anything else. Null for nothing. */
fun webTarget(typed: String, engine: SearchEngine): String? {
    val text = typed.trim()
    if (text.isEmpty()) return null
    val address = webAddress(text)?.takeIf { "://" in text || looksLikeSite(it) } ?: return searchUrl(text, engine)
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

/** The site an address is really on, for the address field: no path, and no name placed before an @ to look like another site. */
fun siteName(address: String): String = hostOf(address).lowercase().removePrefix("www.")

private val PictureTypes = setOf("*/*", "image/*", "image/png", ".png", "image/jpeg", "image/jpg", ".jpg", ".jpeg")

/** Whether a page's file field, which takes [accept], can be given a picture. */
fun takesPictures(accept: List<String>): Boolean {
    val types = accept.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    return types.isEmpty() || types.any { it in PictureTypes }
}
