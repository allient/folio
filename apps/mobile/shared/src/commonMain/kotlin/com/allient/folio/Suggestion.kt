package com.allient.folio

/**
 * Text an assistant on a connected computer would like to add to a note. It only ever becomes part of the note after the
 * person said yes on this device, seeing all of it. It adds a text box or a sticky note and changes nothing that is there.
 */
class Suggestion private constructor(val id: String, val note: String, val page: String, val sticky: Boolean, val text: String) {
    fun json(): String = JsonWriter(StringBuilder()).beginObject().field("id", id).field("note", note).field("page", page).field("sticky", sticky).field("text", text).endObject().out.toString()

    companion object {
        const val MAX_TEXT = 2_000
        const val MAX_STICKY = 600
        const val MAX_LINES = 40
        private const val MAX_ID = 200

        /** Spaces in a row, and lines in a row with nothing on them: more would put words where nobody looks for them. */
        const val MAX_SPACES = 16
        const val MAX_BLANK_LINES = 2

        private fun plain(text: String) = text.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")

        /** Why [text] can't be suggested, or null when it can. Nothing is taken out of it to make it fit. */
        fun problem(sticky: Boolean, text: String): SuggestionProblem? {
            val all = plain(text); val clean = all.trim()
            return when {
                clean.length > (if (sticky) MAX_STICKY else MAX_TEXT) || clean.count { it == '\n' } >= MAX_LINES -> SuggestionProblem.TooLong
                hidesText(all) -> SuggestionProblem.Hidden
                clean.isEmpty() -> SuggestionProblem.Empty
                gaps(clean).let { (spaces, lines) -> spaces > MAX_SPACES || lines > MAX_BLANK_LINES } -> SuggestionProblem.Gap
                else -> null
            }
        }

        /** Null when [text] has a [problem], or it is for nowhere. */
        fun of(id: String, note: String, page: String, sticky: Boolean, text: String): Suggestion? =
            if (listOf(id, note, page).any { it.isBlank() || it.length > MAX_ID } || problem(sticky, text) != null) null else Suggestion(id, note, page, sticky, plain(text).trim())

        /** Reads what came from the other device, which can be anything. */
        fun read(json: String): Suggestion? = try {
            if (json.length > MAX_TEXT * 8) null else NotebookJsonReader().metadata(json).run { of(optString("id"), optString("note"), optString("page"), optBoolean("sticky"), optString("text")) }
        } catch (_: JsonFormatException) { null }
    }
}

/** What is wrong with a text for a [Suggestion]. [Hidden]: the person would not see all of it. [Gap]: many blank lines or spaces in a row. */
enum class SuggestionProblem { Empty, TooLong, Hidden, Gap }

/** How a [Suggestion] ended. They travel by their place in this list, so new ones only go at its end. */
enum class SuggestionEnd {
    /** The question shows on the device; the end follows as [FeedNews.SUGGESTION]. */
    Asked,
    Added, Declined,
    /** Nobody answered in time, or the person left the screen. */
    Unanswered,
    /** Another one is being asked about, or the person is where it can't be asked. */
    NotNow,
    /** The person did not want the last ones: no more until sharing starts again. */
    NoMore,
    /** The note or the page is not there. */
    Gone,
    /** Every layer of the page is hidden or locked, or there is no room for so much text. */
    NoRoom,
    /** It is not a suggestion this device takes. */
    Refused;
    companion object { fun at(place: Int) = entries.getOrElse(place) { Refused } }
}

/** [FeedNews.SUGGESTION] as it travels. */
class SuggestionAnswer(val id: String, val end: SuggestionEnd) {
    fun json(): String = JsonWriter(StringBuilder()).beginObject().field("id", id).field("end", end.ordinal).endObject().out.toString()
    companion object { fun read(json: String) = NotebookJsonReader().metadata(json).run { SuggestionAnswer(optString("id"), SuggestionEnd.at(optInt("end", -1))) } }
}

private class Taken(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun covered(x: Float, y: Float, width: Float, height: Float) =
        (minOf(right, x + width) - maxOf(left, x)).coerceAtLeast(0f) * (minOf(bottom, y + height) - maxOf(top, y)).coerceAtLeast(0f)
}

/**
 * This page with [suggestion] on it, below what is there or else where it covers least, or null when it can't go on it.
 * [aspect] is the page's height / width; an [endless] canvas has no bottom. [widthOf] measures a line of a text, as a part
 * of the page's width. Everything else on the page stays the very same.
 */
fun NotebookPage.withSuggestion(suggestion: Suggestion, aspect: Float, endless: Boolean, widthOf: (line: String, like: InkText) -> Float): NotebookPage? {
    val layer = (layers.firstOrNull { it.id == "ink" && it.visible && !it.locked } ?: layers.firstOrNull { it.visible && !it.locked })?.id ?: return null
    val taken = taken(aspect, widthOf)
    val edge = if (endless && !InfinitePaper.fixedWidth(template)) taken.minOfOrNull { it.left } ?: MARGIN else MARGIN
    for (size in if (suggestion.sticky) listOf(12f) else listOf(16f, 14f, 12f, 10f)) {
        val like = InkText(text = "", size = size)
        val line = size * LINE / 600f / aspect
        if (suggestion.sticky) {
            val lines = brokenLines(suggestion.text, STICKY_WIDTH - PAD * 2) { widthOf(it, like) }
            val height = maxOf(lines.size * line + (PAD * 2 + .06f) / aspect, .15f / aspect)
            val (x, y) = place(taken, STICKY_WIDTH, height, edge, endless) ?: continue
            return copy(blocks = blocks + InkBlock(kind = InkBlock.Sticky, x = x, y = y, width = STICKY_WIDTH, height = height, layerId = layer, fill = STICKY_FILL, text = suggestion.text, textSize = size))
        }
        val lines = brokenLines(suggestion.text, 1f - MARGIN * 2) { widthOf(it, like) }
        val width = (lines.maxOf { widthOf(it, like) } + .02f).coerceIn(.08f, 1f)
        val (x, y) = place(taken, width, lines.size * line, edge, endless) ?: continue
        // A text's place is the foot of its first line.
        val foot = y + size / 600f / aspect
        return copy(texts = texts + InkText(text = lines.joinToString("\n"), x = x, y = foot, size = size, layerId = layer, boxWidth = width, color = inkAt(x, foot, aspect, like.color)))
    }
    return null
}

private const val MARGIN = .08f
private const val GAP = .02f
private const val PAD = .018f
/** A line's height by the size of its letters. */
private const val LINE = 1.25f
private const val STICKY_WIDTH = .45f
private const val STICKY_FILL = 0xFFFDDC8C.toInt()

private fun NotebookPage.taken(aspect: Float, widthOf: (String, InkText) -> Float): List<Taken> =
    strokes.map { it.bounds.run { Taken(left, top, right, bottom) } } +
        // A page's own template lies under everything.
        images.filter { it.layerId != TEMPLATE_LAYER }.map { Taken(it.x, it.y, it.x + it.width, it.y + it.height) } +
        blocks.map { Taken(it.x, it.y, it.x + it.width, it.y + it.height) } +
        texts.map { text ->
            if (text.kind != "plain") return@map Taken(text.x, text.y, text.x + text.boxWidth, text.y + (.055f * (text.size / 22f)).coerceIn(.035f, .16f))
            val lines = text.text.split('\n'); val high = text.size / 600f / aspect; val width = lines.maxOf { widthOf(it, text) }
            val left = text.x - when (text.alignment) { "Center" -> width / 2; "End" -> width; else -> 0f }
            Taken(left, text.y - high, left + width, text.y - high + lines.size * high * LINE * text.lineSpacing.coerceIn(.6f, 2.5f))
        }

/** Where the free part of this page starts, under all there is, as a fraction of its height; null when nothing is on it. */
internal fun NotebookPage.foot(aspect: Float, widthOf: (line: String, like: InkText) -> Float): Float? = taken(aspect, widthOf).maxOfOrNull { it.bottom }

private fun place(taken: List<Taken>, width: Float, height: Float, edge: Float, endless: Boolean): Pair<Float, Float>? {
    val below = taken.maxOfOrNull { it.bottom }?.plus(GAP) ?: MARGIN
    if (endless) return edge to below
    val last = 1f - GAP - height
    if (last < GAP) return null
    if (below <= last) return edge to below.coerceAtLeast(GAP)
    // From the top down, on the left or the right: the first place that covers least.
    var best = edge to GAP; var least = Float.MAX_VALUE
    var y = GAP
    while (y <= last) {
        for (x in listOf(edge, 1f - MARGIN - width)) {
            val covers = taken.sumOf { it.covered(x, y, width, height).toDouble() }.toFloat()
            if (covers < least) { least = covers; best = x to y }
        }
        if (least == 0f) break
        y += GAP
    }
    return best
}

/** [wrappedLines], with a word that is wider than a whole line (a long address, or Chinese, which has no spaces) cut where it has to be. */
internal fun brokenLines(text: String, maxWidth: Float, widthOf: (String) -> Float): List<String> = wrappedLines(text, maxWidth, widthOf).flatMap { line ->
    if (widthOf(line) <= maxWidth) return@flatMap listOf(line)
    val out = mutableListOf<String>(); var start = 0
    while (start < line.length) {
        // The longest piece that fits, by halves.
        var fits = start + 1; var not = line.length + 1
        while (not - fits > 1) { val middle = (fits + not) / 2; if (widthOf(line.substring(start, middle)) <= maxWidth) fits = middle else not = middle }
        if (fits < line.length && line[fits].isLowSurrogate()) fits += if (fits - start > 1) -1 else 1
        out += line.substring(start, fits); start = fits
    }
    out
}
