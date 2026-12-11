package com.allient.folio

private val Whitespace = Regex("\\s+")

/** One readable line: runs of spaces, tabs and line breaks become a single space, then trimmed. */
fun String.collapseWhitespace(): String = replace(Whitespace, " ").trim()

/**
 * What a file name keeps: letters, combining marks and digits of every script (an Indic vowel sign is a mark, so without
 * \p{M} "हिंदी" became "ह__द_"), symbols such as emoji, the joiners that shape conjuncts and emoji (U+200C, U+200D), and
 * a few separators. Everything else becomes "_": path separators, wildcards, control characters and bidi overrides,
 * which could make "…txt.exe" read as an innocent name.
 */
private val UnsafeFileCharacters = Regex("[^\\p{L}\\p{M}\\p{N}\\p{So}\\u200C\\u200D._ ()-]")

/** A file name that works on every storage provider, in any language, at most 100 UTF-16 units and never cut inside a character. */
fun String.toSafeFileName(fallback: String): String {
    val safe = replace(UnsafeFileCharacters, "_").trim()
    val capped = if (safe.length <= 100) safe else safe.take(100).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
    return capped.trim().ifBlank { fallback }
}
