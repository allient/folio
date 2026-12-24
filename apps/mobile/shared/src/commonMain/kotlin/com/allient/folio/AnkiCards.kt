package com.allient.folio

/** One side of an Anki card as Folio can show it: plain text with line breaks, and the pictures it names. */
data class AnkiSide(val text: String, val pictures: List<String> = emptyList()) { val isEmpty get() = text.isEmpty() && pictures.isEmpty() }

/** An Anki note type: its fields in order, and for each card template the question and answer format. */
data class AnkiModel(val fields: List<String>, val templates: List<Pair<String, String>>, val cloze: Boolean = false)

/**
 * Turns Anki notes into questions and answers. A card is made by filling a template with the note's fields, as Anki does
 * (`{{Field}}`, `{{#Field}}…{{/Field}}`, `{{^Field}}…{{/Field}}`, filters such as `{{cloze:Text}}`), and then read as plain
 * text: styles, scripts and sounds are left out. The answer never repeats the question, because Folio shows it below.
 */
object AnkiCards {
    /** Separates the fields of a note, and the levels of a deck's name in newer collections. */
    const val SEPARATOR = '\u001f'
    private const val MAX_DEPTH = 12
    private val dot = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val clozeStart = Regex("\\{\\{c(\\d+)::", RegexOption.IGNORE_CASE)
    private val dropped = Regex("<(script|style|svg|head)\\b[^>]*>.*?</\\1\\s*>|<!--.*?-->|\\[sound:[^\\]]*]|\\[anki:play:[^\\]]*]", dot)
    private val picture = Regex("<img\\b[^>]*?\\bsrc\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))[^>]*>", dot)
    private val lineBreak = Regex("<br\\s*/?>|</?(p|div|h[1-6]|li|ul|ol|blockquote|pre|tr|table|section|hr|dt|dd)\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val cell = Regex("</t[dh]>", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[a-zA-Z/!][^>]*>")
    private val math = Regex("\\\\[()\\[\\]]|\\[/?(?:latex|\\$\\$?)]")

    /**
     * The question and answer of card [ord] of a note, or null when the card has no question (Anki does not make those either).
     * For a cloze note [ord] is the number of the hidden part minus one.
     */
    fun card(model: AnkiModel, values: List<String>, ord: Int): Pair<AnkiSide, AnkiSide>? {
        val (front, back) = model.templates.getOrNull(if (model.cloze) 0 else ord) ?: return null
        val fields = HashMap<String, String>()
        model.fields.forEachIndexed { i, name -> fields[name] = values.getOrElse(i) { "" } }
        val number = if (model.cloze) ord + 1 else 0
        if (number > 0 && values.none { value -> clozeStart.findAll(value).any { it.groupValues[1].toIntOrNull() == number } }) return null
        val question = side(fill(front, fields, number, answer = false))
        if (question.isEmpty) return null
        val answer = side(fill(back, fields, number, answer = true))
        return question to withoutQuestion(answer, question)
    }

    /** Some decks repeat the question's field in the answer instead of using FrontSide: it is taken off the top. */
    private fun withoutQuestion(answer: AnkiSide, question: AnkiSide): AnkiSide {
        val text = answer.text
        val rest = if (question.text.isNotEmpty() && text.length > question.text.length && text.startsWith(question.text + "\n")) text.removePrefix(question.text).trim() else text
        val pictures = answer.pictures - question.pictures.toSet()
        return if (rest.isEmpty() && pictures.isEmpty()) answer else AnkiSide(rest, pictures)
    }

    private fun fill(template: String, fields: Map<String, String>, cloze: Int, answer: Boolean): String {
        val text = sections(template, fields, 0)
        val out = StringBuilder()
        var at = 0
        while (true) {
            val open = text.indexOf("{{", at); if (open < 0) break
            val close = text.indexOf("}}", open); if (close < 0) break
            out.append(text, at, open)
            at = close + 2
            val parts = text.substring(open + 2, close).trim().split(':')
            val name = parts.last().trim(); val filters = parts.dropLast(1).map { it.trim().lowercase() }
            // The question is already on the page, and typing or hearing an answer is not something a page does.
            if (name == "FrontSide" || filters.any { it == "tts" || it.startsWith("tts ") }) continue
            val value = fields[name] ?: continue
            if ("type" in filters && !answer) continue
            out.append(if ("cloze" in filters) cloze(value, cloze, answer) else value)
        }
        return out.append(text, at, text.length).toString()
    }

    /** Keeps `{{#Field}}` parts when the field has something in it and `{{^Field}}` parts when it has not. */
    private fun sections(template: String, fields: Map<String, String>, depth: Int): String {
        if (depth > MAX_DEPTH) return template
        val out = StringBuilder(); var at = 0
        val start = Regex("\\{\\{\\s*([#^])\\s*([^}]+?)\\s*\\}\\}")
        while (true) {
            val open = start.find(template, at) ?: break
            val name = open.groupValues[2]
            val end = closing(template, name, open.range.last + 1) ?: break
            out.append(template, at, open.range.first)
            val filled = side(fields[name].orEmpty()).let { !it.isEmpty }
            if (filled == (open.groupValues[1] == "#")) out.append(sections(template.substring(open.range.last + 1, end.first), fields, depth + 1))
            at = end.last + 1
        }
        return out.append(template, at, template.length).toString()
    }

    private fun closing(template: String, name: String, from: Int): IntRange? {
        val either = Regex("\\{\\{\\s*([#^/])\\s*" + Regex.escape(name) + "\\s*\\}\\}")
        var depth = 1; var at = from
        while (true) {
            val found = either.find(template, at) ?: return null
            depth += if (found.groupValues[1] == "/") -1 else 1
            if (depth == 0) return found.range
            at = found.range.last + 1
        }
    }

    /**
     * A cloze field for hidden part [number]. As a question the part reads "[…]", or its hint. As an answer only the hidden
     * words are given, one line for each, since the whole sentence stands above them.
     */
    internal fun cloze(value: String, number: Int, answer: Boolean): String {
        val hidden = ArrayList<String>()
        fun walk(from: Int, nested: Boolean, inside: Boolean): Pair<String, Int> {
            val out = StringBuilder(); var i = from
            while (i < value.length) {
                val open = if (value.startsWith("{{c", i, ignoreCase = true)) clozeStart.matchAt(value, i) else null
                if (open != null) {
                    val mine = open.groupValues[1].toIntOrNull() == number
                    val (body, next) = walk(open.range.last + 1, nested = true, inside = inside || mine)
                    val words = body.substringBefore("::"); val hint = body.substringAfter("::", "")
                    if (mine && !inside) hidden += words
                    out.append(if (mine && !answer) "[" + hint.ifBlank { "…" } + "]" else words)
                    i = next
                } else if (nested && value.startsWith("}}", i)) return out.toString() to i + 2
                else out.append(value[i++])
            }
            return out.toString() to i
        }
        val whole = walk(0, nested = false, inside = false).first
        return if (answer) hidden.joinToString("<br>") else whole
    }

    /** [html] as text with its pictures, in reading order. */
    fun side(html: String): AnkiSide {
        val clean = html.replace(dropped, " ")
        val pictures = picture.findAll(clean).map { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty() }
            .map { decodeEntities(it).trim() }.filter { it.isNotEmpty() && "://" !in it && !it.startsWith("data:") }.distinct().toList()
        val text = clean.replace('\n', ' ').replace('\r', ' ').replace(lineBreak, "\n").replace(cell, "  ").replace(tag, "").replace(math, "")
        val lines = decodeEntities(text).split('\n').map { it.replace(Regex("[ \\t\\u00a0]+"), " ").trim() }
        // Empty lines only separate: never two in a row, none at the ends.
        val kept = lines.filterIndexed { i, line -> line.isNotEmpty() || (i > 0 && lines[i - 1].isNotEmpty()) }
        return AnkiSide(kept.filter { it.isNotEmpty() }.joinToString("\n"), pictures)
    }

    /** A card's saved Anki schedule as Folio's. [created] is the day the collection was made, [today] today; null for a new card. */
    fun review(type: Int, queue: Int, due: Long, interval: Int, factor: Int, reps: Int, lapses: Int, created: Int, today: Int): SpacedRepetition.Review? {
        if (type == 0) return null
        // A card being learned is due by the clock (seconds), a reviewed one by days since the collection was made.
        val day = if (due > 1_000_000_000L) (due / 86_400).toInt() else if (type == 2 || queue == 2 || queue == 3) (created + due).coerceIn(0, 200_000).toInt() else today
        return SpacedRepetition.Review(day, interval.coerceIn(0, 36_500), if (factor == 0) SpacedRepetition.START_EASE else factor.coerceIn(SpacedRepetition.MIN_EASE, 5000),
            reps.coerceIn(if (type == 1) 0 else 1, 100_000), lapses.coerceIn(0, 100_000))
    }
}

/** Just enough of protocol buffers to read the few fields Folio needs from an Anki collection. Unknown fields are skipped. */
class ProtoFields(private val bytes: ByteArray, private var at: Int = 0, private val end: Int = bytes.size) {
    private fun varint(): Long {
        var value = 0L; var shift = 0
        while (at < end && shift < 64) { val b = bytes[at++].toInt(); value = value or ((b and 0x7f).toLong() shl shift); if (b and 0x80 == 0) return value; shift += 7 }
        throw IllegalArgumentException("damaged data")
    }

    /** Calls [number] for each whole number and [part] for each text or nested message, with its field number. */
    fun read(number: (Int, Long) -> Unit = { _, _ -> }, part: (Int, ByteArray) -> Unit = { _, _ -> }) {
        while (at < end) {
            val key = varint(); val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> number(field, varint())
                1 -> at += 8
                5 -> at += 4
                2 -> { val length = varint(); require(length in 0..(end - at).toLong()) { "damaged data" }; part(field, bytes.copyOfRange(at, at + length.toInt())); at += length.toInt() }
                else -> throw IllegalArgumentException("damaged data")
            }
        }
    }
}
