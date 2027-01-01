package com.allient.folio

import com.allient.folio.TextStyles.BOLD
import com.allient.folio.TextStyles.CODE
import com.allient.folio.TextStyles.HEADING
import com.allient.folio.TextStyles.ITALIC
import com.allient.folio.TextStyles.STRIKE
import com.allient.folio.TextStyles.TITLE
import com.allient.folio.TextStyles.UNDERLINE

/**
 * What was copied elsewhere, as text with styles (issue #60): bold, italics, underline, headings and lists of a website or a
 * document, or the same written as Markdown. Only words and styles are taken: nothing in it is run, opened or fetched.
 */
object PastedText {
    private const val LONGEST = 400_000

    /** [plain] and [html] as the clipboard holds them; null when there is nothing but plain words. */
    fun read(plain: String, html: String?): StyledText? {
        val page = html?.takeIf { it.length <= LONGEST }?.let(::html)?.takeIf { it.text.isNotBlank() }
        if (page != null && (page.styles.isNotEmpty() || ListLine.containsMatchIn(page.text))) return page
        return if (plain.length <= LONGEST) markdown(plain) else null
    }

    private val ListLine = Regex("(?m)^ *(?:[•◦]|\\d+\\.) ")

    private class Writer {
        val text = StringBuilder(); val flags = ArrayList<Int>()
        fun add(words: String, style: Int) { text.append(words); repeat(words.length) { flags += style } }
        fun line() { if (text.isNotEmpty() && text.last() != '\n') add("\n", 0) }
        fun gap() { line(); if (text.isNotEmpty() && !text.endsWith("\n\n")) add("\n", 0) }
        fun done(): StyledText {
            var start = 0; var end = text.length
            while (end > start && text[end - 1].isWhitespace()) end--
            while (start < end && text[start] == '\n') start++
            return StyledText(text.substring(start, end), TextStyles.encode(flags.subList(start, end).toIntArray()))
        }
    }

    // ---- Markdown ----

    private val Title = Regex("^ {0,3}(#{1,6}) +(.+?)(?: +#+)?\\s*$"); private val Task = Regex("^([ \\t]*)[-*+] \\[([ xX])] +(.*)$")
    private val Bullet = Regex("^([ \\t]*)[-*+] +(\\S.*)$"); private val Number = Regex("^([ \\t]*)(\\d{1,3})[.)] +(\\S.*)$"); private val Rule = Regex("^ {0,3}([-*_])(?: *\\1){2,} *$"); private val Fence = Regex("^ {0,3}(```|~~~).*$")
    private fun depth(indent: String) = "    ".repeat((indent.sumOf { if (it == '\t') 4.toInt() else 1 } / 2).coerceAtMost(4))

    /** [source] with its Markdown turned into styles, or null when it has none. */
    fun markdown(source: String): StyledText? {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n'); val out = Writer(); var fenced: String? = null; var found = false
        lines.forEachIndexed { index, line ->
            val fence = Fence.find(line)?.groupValues?.get(1)
            if (fenced != null) { if (fence == fenced) { fenced = null; return@forEachIndexed }; out.add(line, CODE) }
            // A fence that is never closed is not one.
            else if (fence != null && lines.drop(index + 1).any { Fence.find(it)?.groupValues?.get(1) == fence }) { fenced = fence; found = true; return@forEachIndexed }
            else {
                val title = Title.find(line); val task = Task.find(line); val bullet = Bullet.find(line); val number = Number.find(line)
                when {
                    title != null -> { found = true; inline(title.groupValues[2], BOLD or if (title.groupValues[1].length == 1) TITLE else if (title.groupValues[1].length <= 3) HEADING else 0, out) }
                    Rule.matches(line) -> { found = true; out.add("————————", 0) }
                    task != null -> { found = true; out.add(depth(task.groupValues[1]) + if (task.groupValues[2] == " ") "☐ " else "☑ ", 0); inline(task.groupValues[3], 0, out) }
                    bullet != null -> { found = true; val inset = depth(bullet.groupValues[1]); out.add(inset + if (inset.length % 8 == 0) "• " else "◦ ", 0); inline(bullet.groupValues[2], 0, out) }
                    number != null -> { out.add(depth(number.groupValues[1]) + number.groupValues[2] + ". ", 0); found = inline(number.groupValues[3], 0, out) || found }
                    line.startsWith("> ") -> { found = true; inline(line.drop(2), ITALIC, out) }
                    else -> found = inline(line, 0, out) || found
                }
            }
            if (index < lines.lastIndex) out.add("\n", 0)
        }
        return if (found) out.done() else null
    }

    private val Marks = listOf("***" to (BOLD or ITALIC), "___" to (BOLD or ITALIC), "**" to BOLD, "__" to BOLD, "~~" to STRIKE, "*" to ITALIC, "_" to ITALIC)
    private val Link = Regex("!?\\[([^\\[\\]\\n]+)]\\(<?([^\\s()<>]+)>?(?: +\"[^\"\\n]*\")?\\)")

    /** Writes [line] with what stands between marks in their style; whether there was any. */
    private fun inline(line: String, style: Int, out: Writer, deep: Int = 0): Boolean {
        var at = 0; var found = false
        while (at < line.length) {
            val c = line[at]
            if (c == '\\' && at + 1 < line.length && line[at + 1] in "\\`*_{}[]()#+-.!~>") { out.add(line[at + 1].toString(), style); at += 2; found = true; continue }
            if (c == '`') {
                val ticks = line.substring(at).takeWhile { it == '`' }; val end = line.indexOf(ticks, at + ticks.length)
                if (end > at + ticks.length) { out.add(line.substring(at + ticks.length, end).trim().ifEmpty { " " }, style or CODE); at = end + ticks.length; found = true; continue }
            }
            if ((c == '[' || c == '!') && deep < 6) Link.matchAt(line, at)?.let { link ->
                val (name, address) = link.destructured
                inline(name, style or UNDERLINE, out, deep + 1)
                if (name != address && webAddress(address) != null) out.add(" ($address)", style)
                at = link.range.last + 1; found = true
            }?.let { continue }
            val mark = if (deep < 6) Marks.firstOrNull { line.startsWith(it.first, at) } else null
            val end = mark?.let { closing(line, at, it.first) } ?: -1
            if (mark != null && end > 0) { inline(line.substring(at + mark.first.length, end), style or mark.second, out, deep + 1); at = end + mark.first.length; found = true; continue }
            // A mark with no end is what it looks like, all of it.
            val plain = mark?.first ?: c.toString(); out.add(plain, style); at += plain.length
        }
        return found
    }

    /** Where the [mark] opened at [at] closes: against words on both sides, so 2 * 3 * 4, *args and snake_case_names stay as they are. */
    private fun closing(line: String, at: Int, mark: String): Int {
        val first = at + mark.length
        if (first >= line.length || line[first].isWhitespace() || (at > 0 && line[at - 1].isLetterOrDigit())) return -1
        var end = line.indexOf(mark, first + 1)
        while (end > 0) {
            val after = end + mark.length
            if (!line[end - 1].isWhitespace() && line[end - 1] != '\\' && (after >= line.length || (!line[after].isLetterOrDigit() && line[after] != mark[0])) && (mark.length > 1 || line[end - 1] != mark[0])) return end
            var next = end + 1; while (next < line.length && line[next] == mark[0]) next++
            end = line.indexOf(mark, next)
        }
        return -1
    }

    // ---- HTML ----

    private class Open(val tag: String, val style: Int, val hidden: Boolean, val list: IntArray?, val pre: Boolean)
    private val Hidden = setOf("script", "style", "head", "title", "template", "noscript", "svg", "iframe", "object", "select", "textarea")
    private val Blocks = setOf("p", "div", "section", "article", "header", "footer", "blockquote", "ul", "ol", "li", "table", "tr", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "figure", "dl", "dt", "dd")
    private val Spaced = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "table"); private val Alone = setOf("br", "hr", "img", "meta", "link", "input", "wbr", "col", "source")
    private val StyleOf = Regex("style\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE); private val StartOf = Regex("\\bstart\\s*=\\s*[\"']?(\\d{1,4})", RegexOption.IGNORE_CASE)

    fun html(source: String): StyledText {
        val out = Writer(); val open = ArrayList<Open>(); var at = 0; var waiting = false
        /** Where the text ended after a bullet or number: a paragraph that begins there goes on beside it. */
        var marked = -1
        fun words(raw: String) {
            val now = open.lastOrNull(); if (now?.hidden == true) return
            val text = entities(raw).filter { it == '\n' || it == '\t' || it >= ' ' }; val style = now?.style ?: 0
            if (now?.pre == true) { out.add(text, style); return }
            for (c in text) {
                // A hard space is how browsers copy a space beside a style.
                if (c.isWhitespace() || c == '\u00A0') waiting = true
                else { if (waiting && out.text.isNotEmpty() && !out.text.last().isWhitespace()) out.add(" ", style and out.flags.last()); waiting = false; out.add(c.toString(), style) }
            }
        }
        fun close(tag: String) {
            val index = open.indexOfLast { it.tag == tag }; if (index < 0) return
            while (open.size > index) open.removeAt(open.lastIndex)
            if (tag in Blocks) { if (tag in Spaced && open.none { it.list != null }) out.gap() else out.line(); waiting = false }
        }
        while (at < source.length) {
            val next = source.indexOf('<', at).let { if (it < 0) source.length else it }
            if (next > at) words(source.substring(at, next))
            if (next == source.length) break
            if (source.startsWith("<!--", next)) { at = source.indexOf("-->", next + 4).let { if (it < 0) source.length else it + 3 }; continue }
            val end = source.indexOf('>', next).let { if (it < 0) source.length else it }
            val inside = source.substring(next + 1, end); at = minOf(source.length, end + 1)
            val closing = inside.startsWith("/"); val tag = inside.removePrefix("/").takeWhile { it.isLetterOrDigit() }.lowercase()
            if (tag.isEmpty()) { if (!inside.startsWith("!") && !inside.startsWith("?") && !closing) { words("<"); at = next + 1 }; continue }
            if (closing) { close(tag); continue }
            val now = open.lastOrNull(); val hidden = now?.hidden == true || tag in Hidden
            if (!hidden && tag in Blocks && out.text.length != marked) { if (tag in Spaced && open.none { it.list != null }) out.gap() else out.line(); waiting = false }
            if (!hidden && tag == "br") { out.add("\n", 0); waiting = false }
            if (!hidden && tag == "hr") { out.line(); out.add("————————\n", 0) }
            if (!hidden && (tag == "td" || tag == "th") && out.text.isNotEmpty() && out.text.last() != '\n') { out.add("   ", 0); waiting = false }
            if (tag in Alone || inside.endsWith("/") || open.size > 200) continue
            var style = (now?.style ?: 0) or when (tag) { "b", "strong", "th" -> BOLD; "i", "em", "cite", "blockquote" -> ITALIC; "u", "ins" -> UNDERLINE; "s", "del", "strike" -> STRIKE; "code", "pre", "kbd", "samp", "tt" -> CODE; "h1" -> BOLD or TITLE; "h2", "h3" -> BOLD or HEADING; "h4", "h5", "h6" -> BOLD; else -> 0 }
            StyleOf.find(inside)?.let { m -> style = styled(style, m.groupValues[1].ifEmpty { m.groupValues[2] }) }
            val list = when (tag) { "ul" -> intArrayOf(-1); "ol" -> intArrayOf(StartOf.find(inside)?.groupValues?.get(1)?.toInt() ?: 1); else -> null }
            if (!hidden && tag == "li") {
                val lists = open.mapNotNull { it.list }; val mine = lists.lastOrNull() ?: intArrayOf(-1); val inset = "    ".repeat((lists.size - 1).coerceIn(0, 4))
                out.add(inset + if (mine[0] < 0) (if (lists.size % 2 == 0 && lists.isNotEmpty()) "◦ " else "• ") else "${mine[0]++}. ", 0); marked = out.text.length
            }
            open += Open(tag, style, hidden, list, now?.pre == true || tag == "pre")
        }
        return out.done()
    }

    private fun styled(style: Int, css: String): Int {
        var now = style
        for (rule in css.lowercase().split(';')) {
            val value = rule.substringAfter(':', "").trim()
            when (rule.substringBefore(':').trim()) {
                "font-weight" -> now = if (value == "bold" || value == "bolder" || (value.toIntOrNull() ?: 0) >= 600) now or BOLD else if (value == "normal" || value.toIntOrNull() != null) now and BOLD.inv() else now
                "font-style" -> now = if (value == "italic" || value == "oblique") now or ITALIC else if (value == "normal") now and ITALIC.inv() else now
                "text-decoration", "text-decoration-line" -> { if ("underline" in value) now = now or UNDERLINE; if ("line-through" in value) now = now or STRIKE; if (value.startsWith("none")) now = now and (UNDERLINE or STRIKE).inv() }
            }
        }
        return now
    }

    private val Entity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
    private val Named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "bull" to "•", "middot" to "·", "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°", "times" to "×", "euro" to "€", "laquo" to "«", "raquo" to "»")
    private fun entities(text: String) = if ('&' !in text) text else Entity.replace(text) { m ->
        val name = m.groupValues[1]
        if (name[0] != '#') return@replace Named[name] ?: m.value
        val code = (if (name[1] == 'x' || name[1] == 'X') name.drop(2).toInt(16) else name.drop(1).toInt())
        when { code in 0xD800..0xDFFF || code > 0x10FFFF || code < 32 -> " "; code < 0x10000 -> code.toChar().toString(); else -> (code - 0x10000).let { charArrayOf((0xD800 + (it shr 10)).toChar(), (0xDC00 + (it and 0x3FF)).toChar()).concatToString() } }
    }
}
