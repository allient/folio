package com.allient.folio

import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint

/** Where what was searched for stands on a page (issue #60), in parts of the page: what was typed, sticky notes, tags and handwriting. */
internal object SearchMarks {
    private const val PAGE = 1200f

    /** What is there without reading any ink. [shape] is the page's height over its width. */
    fun typed(page: NotebookPage, query: String, shape: Float): List<RectF> {
        val shown = page.layers.filter { it.visible }.map { it.id }.toSet()
        val texts = page.texts.filter { it.layerId in shown }.flatMap { text ->
            val places = searchPlaces(text.text, query)
            when {
                places.isEmpty() -> emptyList()
                text.kind != "plain" -> listOf(RectF(text.x, text.y, text.x + text.boxWidth, text.y + .055f * (text.size / 22f)))
                // A turned text is marked as a whole, where it starts.
                text.rotation != 0f || text.flipX || text.flipY -> listOf(InkSpelling.typedBox(text, 0, text.text.lineSequence().first().length, shape))
                else -> places.flatMap { place -> rows(text.text, place).map { InkSpelling.typedBox(text, it.first, it.last - it.first + 1, shape) } }
            }
        }
        val notes = page.blocks.filter { it.kind == InkBlock.Sticky && it.layerId in shown }.flatMap { note(it, query, shape) }
        val tags = page.strokes.filter { it.layerId in shown && it.tags.any { tag -> matchesSearch(query, tag) } }
        return texts + notes + listOfNotNull(around(tags).takeIf { query.isNotBlank() })
    }

    /** The handwriting, read a line at a time as the search index reads it; the whole line when its words cannot be told apart. */
    suspend fun written(page: NotebookPage, query: String, read: suspend (List<InkStroke>) -> String?): List<RectF> {
        val shown = page.layers.filter { it.visible }.map { it.id }.toSet()
        return HandwritingLayout.lines(writingStrokes(page).filter { it.layerId in shown }).flatMap { line ->
            val text = read(line).orEmpty()
            if (searchPlaces(text, query).isEmpty()) return@flatMap emptyList()
            val words = InkSpelling.words(line, text, read)
            val said = StringBuilder(); val at = words.map { word -> if (said.isNotEmpty()) said.append(' '); (said.length until said.length + word.text.length).also { said.append(word.text) } }
            val found = searchPlaces(said.toString(), query).mapNotNull { place -> around(words.filterIndexed { index, _ -> at[index].first <= place.last && place.first <= at[index].last }.flatMap { it.strokes }) }
            found.ifEmpty { listOfNotNull(around(line)) }
        }
    }

    private fun around(strokes: List<InkStroke>): RectF? = if (strokes.isEmpty()) null else
        RectF(strokes.minOf { it.bounds.left }, strokes.minOf { it.bounds.top }, strokes.maxOf { it.bounds.right }, strokes.maxOf { it.bounds.bottom })

    /** [place] cut at the line breaks in it. */
    private fun rows(text: String, place: IntRange): List<IntRange> {
        val rows = mutableListOf<IntRange>(); var from = place.first
        for (at in place) if (text[at] == '\n') { if (at > from) rows += from until at; from = at + 1 }
        if (from <= place.last) rows += from..place.last
        return rows
    }

    /** Laid out as [NotebookRenderer] draws the note; words past its end are marked as the note. */
    private fun note(block: InkBlock, query: String, shape: Float): List<RectF> {
        val places = searchPlaces(block.text, query)
        val whole = RectF(block.x, block.y, block.x + block.width, block.y + block.height)
        if (places.isEmpty()) return emptyList()
        if (block.code) return listOf(whole)
        val pad = PAGE * .018f; val height = PAGE * shape
        val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = block.textSize * PAGE / 600f }
        val layout = StaticLayout.Builder.obtain(StyledWords.spanned(block), 0, block.text.length, paint, (block.width * PAGE - pad * 2).toInt().coerceAtLeast(1)).build()
        return places.flatMap { place ->
            val first = layout.getLineForOffset(place.first); val last = layout.getLineForOffset(place.last)
            (first..last).map { row ->
                val from = if (row == first) layout.getPrimaryHorizontal(place.first) else layout.getLineLeft(row)
                val to = if (row == last && layout.getLineForOffset(place.last + 1) == row) layout.getPrimaryHorizontal(place.last + 1) else layout.getLineRight(row)
                RectF(block.x + (pad + minOf(from, to)) / PAGE, block.y + (pad + layout.getLineTop(row)) / height, block.x + (pad + maxOf(from, to)) / PAGE, block.y + (pad + layout.getLineBottom(row)) / height)
            }
        }.filter { it.bottom <= whole.bottom + .01f }.ifEmpty { listOf(whole) }
    }
}
