package com.allient.folio

private val Whitespace = Regex("\\s+")

/** One readable line: runs of spaces, tabs and line breaks become a single space, then trimmed. */
fun String.collapseWhitespace(): String = replace(Whitespace, " ").trim()

/**
 * What a file name keeps: letters, combining marks and digits of every script (an Indic vowel sign is a mark, so without
 * marks "हिंदी" became "ह__द_"), symbols such as emoji, the joiners that shape conjuncts and emoji (U+200C, U+200D), and
 * a few separators. Everything else becomes "_": path separators, wildcards, control characters and bidi overrides,
 * which could make "…txt.exe" read as an innocent name. A pair of surrogates (emoji, rare letters) stays; a lone one does not.
 * Written as a check of each character because the regex that did this (`[^\p{L}\p{M}\p{N}\p{So}…]`) is read differently by
 * the Kotlin/Native engine on iOS, which replaced spaces and brackets.
 */
private fun keepsInFileName(c: Char): Boolean = when (c) {
    '\u200C', '\u200D', '.', '_', ' ', '(', ')', '-' -> true
    else -> when (c.category) {
        CharCategory.UPPERCASE_LETTER, CharCategory.LOWERCASE_LETTER, CharCategory.TITLECASE_LETTER, CharCategory.MODIFIER_LETTER, CharCategory.OTHER_LETTER,
        CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK,
        CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER, CharCategory.OTHER_SYMBOL -> true
        else -> false
    }
}

private fun String.withUnsafeCharactersReplaced(): String {
    val out = StringBuilder(length)
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) { out.append(c).append(this[i + 1]); i += 2; continue }
        out.append(if (keepsInFileName(c)) c else '_')
        i++
    }
    return out.toString()
}

/** A file name that works on every storage provider, in any language, at most 100 UTF-16 units and never cut inside a character. */
fun String.toSafeFileName(fallback: String): String {
    val safe = withUnsafeCharactersReplaced().trim()
    val capped = if (safe.length <= 100) safe else safe.take(100).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
    return capped.trim().ifBlank { fallback }
}

/** [text] with its long lines broken between words so none is wider than [maxWidth], as [widthOf] measures them. A single longer word stays whole. */
fun wrappedLines(text: String, maxWidth: Float, widthOf: (String) -> Float): List<String> = text.lines().flatMap { paragraph ->
    val out = mutableListOf<String>()
    var line = ""
    paragraph.split(' ').forEach { word ->
        val longer = if (line.isEmpty()) word else "$line $word"
        if (line.isNotEmpty() && widthOf(longer) > maxWidth) { out += line; line = word } else line = longer
    }
    out + line
}

private val DoubledScheme = Regex("^(https?://)+(?=https?://)", RegexOption.IGNORE_CASE)

/**
 * The web address a person typed, ready to open, or null when it is not one. "https://" is added when no scheme was typed;
 * only http and https are addresses, because a card opens nothing else.
 */
fun webAddress(typed: String): String? {
    // A link pasted after a scheme that was already there: "https://https://example.com".
    val text = typed.trim().replace(DoubledScheme, "")
    if (text.any { it.isWhitespace() }) return null
    val schemed = "://" in text.substringBefore('?').substringBefore('#')
    val address = if (schemed) text else "https://$text"
    val scheme = address.substringBefore("://").lowercase()
    if (scheme != "http" && scheme != "https") return null
    val authority = address.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }
    // name@example.com is a mail address, not a site.
    if (!schemed && '@' in authority) return null
    val host = authority.substringAfterLast('@')
    val name = if (host.startsWith("[")) host.substringBefore(']') else host.substringBefore(':')
    val port = host.removePrefix(name).removePrefix("]").removePrefix(":")
    if (port.any { !it.isDigit() } || name.trim('.', '[').isEmpty()) return null
    // Without a scheme a single word is more likely a slip than a site.
    if (!schemed && '.' !in name.trim('.') && name != "localhost") return null
    return address
}
