package com.allient.folio.assistant

import com.allient.folio.InkBlock
import com.allient.folio.InkStroke
import com.allient.folio.InkText
import com.allient.folio.NotebookPage
import com.allient.folio.PagePaper
import com.allient.folio.TEMPLATE_LAYER
import com.allient.folio.blankLike
import com.allient.folio.brokenLines
import com.allient.folio.foot
import com.allient.folio.newId

/** What the assistant writes on pages and reads from them. */
object AssistantPages {
    /** Under the bars that lie over the top of a page. */
    const val TOP = .075f
    private const val LEFT = .08f
    private const val GAP = .025f
    private const val LINE = 1.25f

    /** The layer new things go on, or null when none can be changed. */
    fun layer(page: NotebookPage): String? = (page.layers.firstOrNull { it.id == "ink" && it.visible && !it.locked } ?: page.layers.firstOrNull { it.visible && !it.locked && it.id != TEMPLATE_LAYER })?.id

    /** Where something new goes: under what is there. */
    fun start(page: NotebookPage, aspect: Float, widthOf: (String, InkText) -> Float) = maxOf(TOP, (page.foot(aspect, widthOf) ?: 0f) + GAP)

    /**
     * [page] with [text] under what is there, and as many pages after it as it takes; the first one is [page] itself, unchanged
     * when it has no room. Null when no layer can be written on.
     */
    fun write(page: NotebookPage, text: String, like: InkText, aspect: Float, endless: Boolean, widthOf: (String, InkText) -> Float): List<NotebookPage>? {
        val layer = layer(page) ?: return null
        val style = like.copy(layerId = layer); val letters = style.size / 600f / aspect; val line = letters * LINE
        val left = brokenLines(plain(text), 1f - LEFT * 2) { widthOf(it, style) }.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }.toMutableList()
        val pages = mutableListOf<NotebookPage>(); var on = page; var top = start(page, aspect, widthOf)
        while (left.isNotEmpty()) {
            val room = if (endless) left.size else ((1f - .04f - top) / line).toInt()
            // Two lines alone at the foot of a page are better on the next one.
            if (room >= minOf(left.size, 3)) {
                val lines = left.take(room); repeat(lines.size) { left.removeAt(0) }; while (left.firstOrNull()?.isBlank() == true) left.removeAt(0)
                on = on.copy(texts = on.texts + style.copy(id = newId(), text = lines.joinToString("\n"), x = LEFT, y = top + letters, color = PagePaper.inkOn(on.paperColor, style.color),
                    boxWidth = (lines.maxOf { widthOf(it, style) } + .02f).coerceIn(.08f, 1f)))
            }
            pages += on
            if (left.isNotEmpty()) { on = page.blankLike(); top = TOP }
        }
        return pages.ifEmpty { listOf(page) }
    }

    /** [text] without the marks of Markdown, which a page would show as they are. */
    fun plain(text: String) = text.trim().lines().joinToString("\n") { line ->
        line.trimEnd().replace(Regex("^#{1,6}\\s+"), "").replace(Regex("^(\\s*)[*-]\\s+"), "$1• ").replace(Regex("(\\*\\*|__)(.+?)\\1"), "$2").replace(Regex("`([^`]+)`"), "$1")
    }

    /** A thing on a page the assistant can name: [handle] stands for [ids], and [line] says what it is. */
    class Part(val handle: String, val line: String, val ids: Set<String>)

    /**
     * What is on [page], from top to bottom. [ink] are its written lines with what they say, read by the caller; other strokes
     * are told by their number. Handles are short and only count until the page changes.
     */
    fun parts(page: NotebookPage, ink: List<Pair<List<InkStroke>, String>>): List<Part> {
        class Found(val y: Float, val letter: Char, val line: String, val ids: Set<String>)
        val hidden = page.layers.filterNot { it.visible }.map { it.id }.toSet(); val found = mutableListOf<Found>()
        page.texts.filter { it.layerId !in hidden }.forEach { found += Found(it.y, 't', when (it.kind) { "plain" -> it.text; else -> "(${it.kind} card) ${it.text}" }, setOf(it.id)) }
        page.blocks.filter { it.layerId !in hidden }.forEach { block ->
            found += when (block.kind) {
                InkBlock.Cover -> Found(block.y, 'c', "(cover: a study card hides what is here)", setOf(block.id))
                InkBlock.Sticky -> Found(block.y, 'n', "(sticky note) ${block.text}", setOf(block.id))
                else -> Found(block.y, 'b', "(table, ${block.rows.size} x ${block.columns.size}; its words are texts of their own)", setOf(block.id))
            }
        }
        page.images.filter { it.layerId !in hidden && it.layerId != TEMPLATE_LAYER }.forEach { found += Found(it.y, 'p', "(picture)", setOf(it.id)) }
        ink.filter { it.first.isNotEmpty() }.forEach { (strokes, words) -> found += Found(strokes.minOf { it.bounds.top }, 'w', "(handwriting) $words", strokes.map { it.id }.toSet()) }
        val read = ink.flatMap { line -> line.first.map { it.id } }.toSet(); val drawn = page.strokes.filter { it.layerId !in hidden && it.id !in read && it.points.isNotEmpty() }
        if (drawn.isNotEmpty()) found += Found(drawn.minOf { it.bounds.top }, 'd', "(drawing: ${drawn.size} strokes or shapes)", drawn.map { it.id }.toSet())
        val counts = mutableMapOf<Char, Int>()
        return found.sortedBy { it.y }.map { part -> val number = (counts[part.letter] ?: 0) + 1; counts[part.letter] = number; Part("${part.letter}$number", part.line, part.ids) }
    }

    /** [page] without the things with [ids], leaving what lies on a locked or hidden layer. */
    fun without(page: NotebookPage, ids: Set<String>): NotebookPage {
        val open = page.layers.filter { it.visible && !it.locked }.map { it.id }.toSet()
        return page.copy(strokes = page.strokes.filterNot { it.id in ids && it.layerId in open }, texts = page.texts.filterNot { it.id in ids && it.layerId in open },
            images = page.images.filterNot { it.id in ids && it.layerId in open }, blocks = page.blocks.filterNot { it.id in ids && it.layerId in open })
    }
}
