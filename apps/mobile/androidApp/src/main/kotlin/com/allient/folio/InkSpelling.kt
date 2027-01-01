package com.allient.folio

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF

/** A word on the page that looks misspelled: written in ink ([strokes]) or typed in the text box [typed], from [start]. */
internal class FoundWord(val word: String, val suggestions: List<String>, val box: RectF, val strokes: List<InkStroke> = emptyList(), val typed: InkText? = null, val start: Int = 0) {
    val id: String = java.util.UUID.randomUUID().toString()
    /** What a word of ink says with the punctuation written against it. */
    var written: String = word

    /** Whether the word is still on [page], whose strokes are [ink] by id, where it was read. */
    fun isOn(page: NotebookPage, ink: Map<String, InkStroke>): Boolean = if (typed != null) page.texts.any { it == typed }
        else strokes.all { stroke -> ink[stroke.id]?.let { it === stroke || it.bounds.sameAs(stroke.bounds) } == true }
}

private fun StrokeBounds.sameAs(other: StrokeBounds) = left == other.left && top == other.top && right == other.right && bottom == other.bottom

internal sealed interface SpellingResult {
    class Found(val words: List<FoundWord>) : SpellingResult
    data object NothingWritten : SpellingResult
    class NotChecked(val why: SpellingAnswer) : SpellingResult
}

/** Reads the writing of a page and finds the words that look misspelled. */
internal object InkSpelling {
    /** A written word: what it was read as, and its ink. */
    class Written(val text: String, val strokes: List<InkStroke>)

    /**
     * The words of a written line that was read as [text]. Ink is cut into words by its gaps; when that gives another
     * number of words than the reading, [read] reads each piece alone, and a piece of several words is cut at its widest gaps.
     */
    suspend fun words(line: List<InkStroke>, text: String, read: suspend (List<InkStroke>) -> String?): List<Written> {
        val spoken = SpellingText.tokens(text).map { text.substring(it) }
        val pieces = HandwritingLayout.words(line)
        if (pieces.size == spoken.size) return pieces.zip(spoken) { ink, word -> Written(word, ink) }
        return (if (pieces.size == 1) listOf(line to text) else pieces.map { it to read(it).orEmpty() }).flatMap { (ink, said) ->
            val parts = SpellingText.tokens(said).map { said.substring(it) }
            val cut = SpellingText.cut(ink.map { s -> s.points.minOf { it.x } to s.points.maxOf { it.x } }, parts.size)
            // Words that can't be told apart in the ink can't be underlined or replaced on their own.
            cut?.mapIndexed { index, indices -> Written(parts[index], indices.map(ink::get)) }.orEmpty()
        }
    }

    /** Checks [page], or only its strokes in [only]. [shape] is the page's height over its width. The handwriting model must be here. */
    suspend fun check(context: Context, page: NotebookPage, only: Set<String>?, shape: Float, tallest: Float, ignored: Set<String>): SpellingResult {
        val visible = page.layers.filter { it.visible }.map { it.id }.toSet()
        val ink = writingStrokes(page).filter { it.layerId in visible && (only == null || it.id in only) }
        val typed = if (only != null) emptyList() else page.texts.filter { it.kind == "plain" && it.layerId in visible && it.text.isNotBlank() && it.rotation == 0f && !it.flipX && !it.flipY }
        val first = HandwritingRecognizer.language(context); val second = HandwritingRecognizer.secondLanguage(context)
        suspend fun read(strokes: List<InkStroke>, language: String) = HandwritingRecognizer.recognize(strokes, language).firstOrNull()
        val lines = beautifyLines(ink, tallest).mapNotNull { line ->
            val text = readLine(line, first, second, ::read)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            words(line, text) { piece -> readMixed(first, second) { read(piece, it) } }.takeIf { it.isNotEmpty() }
        }
        if (lines.isEmpty() && typed.isEmpty()) return SpellingResult.NothingWritten
        // A sentence goes on from line to line, and checkers judge a word by its sentence: the ink is one text.
        val written = lines.flatten()
        val texts = listOfNotNull(written.joinToString(" ") { it.text }.takeIf { written.isNotEmpty() }) + typed.map { it.text }
        val answer = SpellChecker.check(context, texts, first)
        // With a second language a word is wrong only when it is wrong in both.
        val other = if (second.isEmpty()) null else SpellChecker.check(context, texts, second) as? SpellingAnswer.Checked
        val mistakes = (answer as? SpellingAnswer.Checked)?.mistakes ?: other?.mistakes ?: return SpellingResult.NotChecked(answer)
        fun wrong(index: Int) = mistakes[index].filter { mistake ->
            val word = texts[index].substring(mistake.start, mistake.start + mistake.length)
            SpellingText.checkable(word) && SpellingText.key(word) !in ignored && (other == null || other.mistakes[index].any { it.start < mistake.start + mistake.length && mistake.start < it.start + it.length })
        }
        val found = (if (written.isEmpty()) emptyList() else wrong(0).mapNotNull { mistake ->
            val place = SpellingText.tokenAt(texts[0], mistake.start) ?: return@mapNotNull null
            val at = SpellingText.tokens(texts[0])[place]
            // A mistake over several words is not one word to replace.
            if (mistake.start + mistake.length - 1 !in at) return@mapNotNull null
            val strokes = written[place].strokes
            FoundWord(texts[0].substring(mistake.start, mistake.start + mistake.length), mistake.suggestions,
                RectF(strokes.minOf { it.bounds.left }, strokes.minOf { it.bounds.top }, strokes.maxOf { it.bounds.right }, strokes.maxOf { it.bounds.bottom }), strokes, start = mistake.start - at.first)
                .also { it.written = written[place].text }
        }) + typed.flatMapIndexed { index, text ->
            wrong(texts.size - typed.size + index).map { mistake -> FoundWord(text.text.substring(mistake.start, mistake.start + mistake.length), mistake.suggestions, typedBox(text, mistake.start, mistake.length, shape), typed = text, start = mistake.start) }
        }
        return SpellingResult.Found(found.sortedWith(compareBy({ it.box.top }, { it.box.left })))
    }

    /** Where [length] characters from [start] of a text box are drawn, in parts of the page. */
    fun typedBox(text: InkText, start: Int, length: Int, shape: Float): RectF {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = text.size * 2f; typeface = InkTextTypefaces.typeface(text) } // a 1200 px page
        val row = text.text.take(start).count { it == '\n' }
        val rowStart = text.text.lastIndexOf('\n', start - 1) + 1
        val line = text.text.lines()[row]
        fun wide(until: Int) = StyledWords.width(text, rowStart, rowStart + until, paint)
        val from = start - rowStart; val to = (from + length).coerceAtMost(line.length)
        val left = text.x * 1200f - when (text.alignment) { "Center" -> wide(line.length) / 2f; "End" -> wide(line.length); else -> 0f }
        val baseline = text.y * 1200f * shape + row * paint.fontSpacing * text.lineSpacing.coerceIn(.6f, 2.5f)
        return RectF((left + wide(from)) / 1200f, (baseline + paint.ascent()) / (1200f * shape),
            (left + wide(to)) / 1200f, (baseline + paint.descent() * .6f) / (1200f * shape))
    }

    /**
     * [page] with [found] written as [suggestion]: a word of ink becomes letters of ink in the same place, size, colour and
     * layer; a typed one changes in its text box. Also gives the ids of the new letters, and [others] of the same text box
     * where they are now.
     */
    fun replace(context: Context, page: NotebookPage, found: FoundWord, suggestion: String, others: List<FoundWord>, infinite: Boolean, shape: Float): Triple<NotebookPage, Set<String>, List<FoundWord>> {
        val typed = found.typed
        if (typed != null) {
            val words = SpellingText.replace(typed.text, found.start, found.word.length, suggestion)
            val changed = typed.copy(text = words, styles = TextStyles.adjusted(typed.styles, typed.text, words))
            val shift = suggestion.length - found.word.length
            val moved = others.map { other ->
                if (other.typed != typed) other else (if (other.start > found.start) other.start + shift else other.start).let { FoundWord(other.word, other.suggestions, typedBox(changed, it, other.word.length, shape), typed = changed, start = it) }
            }
            return Triple(page.copy(texts = page.texts.map { if (it == typed) changed else it }), emptySet(), moved)
        }
        val text = SpellingText.replace(found.written, found.start, found.word.length, suggestion)
        val box = handwritingTextBox(context, found.strokes, text, below = false, fontCovering(context, text, HandFont.saved(context)), infinite, shape)
        val (changed, letters) = replaceHandwriting(page, found.strokes, box, true, shape)
        return Triple(changed, letters, others)
    }
}
