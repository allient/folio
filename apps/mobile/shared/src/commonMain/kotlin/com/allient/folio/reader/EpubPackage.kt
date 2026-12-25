package com.allient.folio.reader

import com.allient.folio.JsonWriter
import com.allient.folio.NotebookJsonReader
import com.allient.folio.epubParagraphs

/** Where the reader was in an EPUB: a chapter file by its path inside the book, and how far down it (0..1). */
class EpubPosition(val href: String, val progression: Double)

/** The place as the locator Android's reader (Readium) stores, so a restored backup reopens there. */
fun epubLocator(href: String, progression: Double, total: Double): String =
    JsonWriter(StringBuilder()).beginObject().field("href", href).field("type", "application/xhtml+xml")
        .name("locations").beginObject().field("progression", progression).field("totalProgression", total).endObject()
        .endObject().out.toString()

fun epubPosition(locator: String): EpubPosition? {
    if (!locator.startsWith("{")) return null
    val json = NotebookJsonReader().metadata(locator)
    val href = json.optString("href").ifEmpty { return null }
    return EpubPosition(href.removePrefix("/"), json.optObject("locations")?.optDouble("progression", 0.0) ?: 0.0)
}

private val attribute = Regex("([\\w:-]+)\\s*=\\s*[\"']([^\"']*)[\"']")
private fun attributes(tag: String) = attribute.findAll(tag).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
private fun tags(xml: String, name: String) =
    Regex("<(?:\\w+:)?$name\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(xml).map { attributes(it.value) }

/** A path inside the book, from a link written in a file of folder [base]: percent escapes, `..` and anchors resolved. */
fun epubPath(base: String, href: String): String {
    val parts = ArrayDeque<String>()
    (base + decodePercent(href.substringBefore('#'))).split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> parts.removeLastOrNull()
            else -> parts.addLast(part)
        }
    }
    return parts.joinToString("/")
}

private fun decodePercent(text: String): String {
    if ('%' !in text) return text
    val bytes = mutableListOf<Byte>()
    var index = 0
    while (index < text.length) {
        val code = if (text[index] == '%' && index + 2 < text.length) text.substring(index + 1, index + 3).toIntOrNull(16) else null
        if (code != null) {
            bytes.add(code.toByte())
            index += 3
        } else {
            val length = if (text[index].isHighSurrogate() && index + 1 < text.length) 2 else 1
            bytes.addAll(text.substring(index, index + length).encodeToByteArray().asList())
            index += length
        }
    }
    return bytes.toByteArray().decodeToString()
}

/** The package file named by `META-INF/container.xml`. */
fun epubOpfPath(container: String): String? = tags(container, "rootfile").firstNotNullOfOrNull { it["full-path"] }

/** The reading order as paths inside the book, and the table of contents file (the EPUB 3 nav or the NCX). */
class EpubPackage(val chapters: List<String>, val contents: String?)

fun epubPackage(opfPath: String, opf: String): EpubPackage {
    val base = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    val items = tags(opf, "item").filter { "id" in it && "href" in it }.toList()
    val byId = items.associate { it.getValue("id") to epubPath(base, it.getValue("href")) }
    val contents = items.firstOrNull { "nav" in it["properties"].orEmpty().split(' ') }
        ?: items.firstOrNull { it["media-type"] == "application/x-dtbncx+xml" }
    return EpubPackage(tags(opf, "itemref").mapNotNull { byId[it["idref"]] }.toList(), contents?.let { epubPath(base, it.getValue("href")) })
}

/** Chapter paths and the first title the table of contents gives each. */
fun epubTitles(contentsPath: String, contents: String): Map<String, String> {
    val base = contentsPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    val ncx = contentsPath.endsWith(".ncx", ignoreCase = true)
    val entry = if (ncx) Regex("<text>(.*?)</text>\\s*</navLabel>\\s*<content\\s[^>]*src\\s*=\\s*[\"']([^\"']*)[\"']", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    else Regex("<a\\s[^>]*href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val titles = LinkedHashMap<String, String>()
    entry.findAll(contents).forEach { match ->
        val (first, second) = match.destructured
        val title = epubParagraphs(if (ncx) first else second).joinToString(" ")
        val path = epubPath(base, if (ncx) second else first)
        if (title.isNotBlank() && path !in titles) titles[path] = title
    }
    return titles
}
