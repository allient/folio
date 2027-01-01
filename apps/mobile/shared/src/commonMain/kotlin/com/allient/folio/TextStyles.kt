package com.allient.folio

/** A stretch of a text with the same [flags] ([TextStyles.BOLD] and the others), from [start] until [end]. */
data class TextRun(val start: Int, val end: Int, val flags: Int) {
    val bold get() = flags and TextStyles.BOLD != 0
    val italic get() = flags and TextStyles.ITALIC != 0
    val underline get() = flags and TextStyles.UNDERLINE != 0
    val strike get() = flags and TextStyles.STRIKE != 0
    val code get() = flags and TextStyles.CODE != 0
    /** How much bigger than the rest. Small enough for the line spacing of the text, so lines stay where they are. */
    val scale get() = when { flags and TextStyles.TITLE != 0 -> 1.35f; flags and TextStyles.HEADING != 0 -> 1.18f; else -> 1f }
}

/** Text with the styles of its parts, as [TextStyles.encode] writes them. */
data class StyledText(val text: String, val styles: String = "")

/**
 * Styles of parts of a typed text, kept beside it (`InkText.styles`, `InkBlock.styles`): the length of the text they were written
 * for, then ranges, as `12;0-4:1;6-9:3`. They count only for a text of that length, so a version that changes the words without
 * knowing of styles loses them instead of putting them on other words.
 */
object TextStyles {
    const val BOLD = 1; const val ITALIC = 2; const val UNDERLINE = 4; const val STRIKE = 8; const val HEADING = 16; const val TITLE = 32; const val CODE = 64
    private const val KNOWN = 127

    fun encode(flags: IntArray): String {
        if (flags.all { it == 0 }) return ""
        val out = StringBuilder().append(flags.size); var at = 0
        while (at < flags.size) { var end = at + 1; while (end < flags.size && flags[end] == flags[at]) end++; if (flags[at] != 0) out.append(';').append(at).append('-').append(end).append(':').append(flags[at]); at = end }
        return out.toString()
    }

    /** The styled parts of [text], in order, or none when [styles] is damaged or of another text. */
    fun runs(styles: String, text: String): List<TextRun> {
        if (styles.isEmpty()) return emptyList()
        val parts = styles.split(';'); if (parts[0].toIntOrNull() != text.length) return emptyList()
        var last = 0
        return parts.drop(1).map { part ->
            val start = part.substringBefore('-').toIntOrNull(); val end = part.substringAfter('-', "").substringBefore(':').toIntOrNull(); val flags = part.substringAfter(':', "").toIntOrNull()
            if (start == null || end == null || flags == null || start < last || end <= start || end > text.length) return emptyList()
            last = end; TextRun(start, end, flags and KNOWN)
        }
    }

    fun flags(styles: String, text: String) = IntArray(text.length).also { all -> runs(styles, text).forEach { all.fill(it.flags, it.start, it.end) } }

    /** [styles] of [old] after it was changed to [new] in one place. What was typed takes the style of the letter before it. */
    fun adjusted(styles: String, old: String, new: String): String {
        if (styles.isEmpty() || old == new) return styles
        val was = flags(styles, old); val short = minOf(old.length, new.length)
        var head = 0; while (head < short && old[head] == new[head]) head++
        var tail = 0; while (tail < short - head && old[old.length - 1 - tail] == new[new.length - 1 - tail]) tail++
        val typed = if (head > 0 && old[head - 1] != '\n') was[head - 1] else 0
        return encode(IntArray(new.length) { at -> when { at < head -> was[at]; at >= new.length - tail -> was[at - new.length + old.length]; else -> typed } })
    }

    /** [flag] on all of [start] until [end], or off when all of it has it. */
    fun toggled(styles: String, text: String, start: Int, end: Int, flag: Int): String {
        val all = flags(styles, text); val on = (start until end).all { all[it] and flag != 0 }
        for (at in start until end) all[at] = if (on) all[at] and flag.inv() else all[at] or flag
        return encode(all)
    }

    /** [whole] with [part] in place of [start] until [end]. */
    fun inserted(whole: StyledText, start: Int, end: Int, part: StyledText): StyledText {
        val all = flags(whole.styles, whole.text)
        return StyledText(whole.text.replaceRange(start, end, part.text), encode(all.copyOfRange(0, start) + flags(part.styles, part.text) + all.copyOfRange(end, all.size)))
    }

    private val Marker = Regex("^ *(?:[•◦☐☑]|\\d{1,3}[.)]) ")

    /**
     * [text] with line breaks where a line would be wider than [maxWidth]; [widthOf] measures from one place until another. A list's
     * longer items go on under their words, not under the bullet.
     */
    fun wrapped(text: StyledText, maxWidth: Float, widthOf: (Int, Int) -> Float): StyledText {
        val all = flags(text.styles, text.text); val out = StringBuilder(); val kept = ArrayList<Int>(all.size + 16)
        fun copy(from: Int, to: Int) { for (at in from until to) { out.append(text.text[at]); kept += all[at] } }
        var start = 0
        while (true) {
            val end = text.text.indexOf('\n', start).let { if (it < 0) text.text.length else it }
            val marker = Marker.find(text.text.substring(start, end))?.value.orEmpty(); val space = text.text.indexOf(' ', start).let { if (it in start until end) widthOf(it, it + 1) else 0f }
            val indent = if (marker.isEmpty() || space <= 0f) 0 else kotlin.math.round(widthOf(start, start + marker.length) / space).toInt().coerceIn(0, 16)
            var line = start; var last = -1; var at = start + marker.length; var inset = 0f
            while (at <= end) {
                if (at == end || text.text[at] == ' ') {
                    if (last > line && inset + widthOf(line, at) > maxWidth) {
                        copy(line, last); out.append('\n'); kept += 0
                        repeat(indent) { out.append(' '); kept += 0 }
                        line = last + 1; inset = indent * space
                    }
                    last = at
                }
                at++
            }
            copy(line, end)
            if (end == text.text.length) break
            out.append('\n'); kept += 0; start = end + 1
        }
        return StyledText(out.toString(), encode(kept.toIntArray()))
    }
}
