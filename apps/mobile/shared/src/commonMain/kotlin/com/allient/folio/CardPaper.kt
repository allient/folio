package com.allient.folio

/**
 * The paper to write cards on by hand: each card has room for a question and, under a dashed line, for its answer. What is
 * written in the answer's room becomes a card by being covered ([covered]); nothing has to be drawn or typed. A card on it is
 * an ordinary cover, so older versions review it as well (they draw the paper as plain ruled).
 */
object CardPaper {
    const val ID = "study-cards"
    const val CARDS = 4

    const val LEFT = .06f
    const val RIGHT = .94f
    /** Under the bars that lie over the top of a page. */
    private const val TOP = .075f
    private const val STEP = .225f
    private const val QUESTION = .08f
    private const val CARD = .205f

    /** Where a card's question and answer go, as fractions of the page. */
    class Room(val top: Float, val line: Float, val bottom: Float) {
        fun asks(x: Float, y: Float) = x in LEFT..RIGHT && y >= top && y < line
        fun answers(x: Float, y: Float) = x in LEFT..RIGHT && y >= line && y <= bottom
    }

    val rooms = List(CARDS) { index -> (TOP + index * STEP).let { Room(it, it + QUESTION, it + CARD) } }

    /** The card [cover] hides the answer of, or null on any other page. */
    fun room(page: NotebookPage, cover: InkBlock): Room? = if (page.template != ID) null else rooms.firstOrNull { cover.y < it.bottom && cover.y + cover.height > it.line }

    /** Paper that shows around a card asked on its own, as a fraction of the page's height. */
    const val AROUND = .009f

    private class Mark(val x: Float, val y: Float, val layer: String)

    /** The middle of everything written on the page. A text starts at its anchor and stands above it. */
    private fun marks(page: NotebookPage): List<Mark> =
        page.strokes.filter { it.points.isNotEmpty() }.map { s -> s.bounds.let { Mark((it.left + it.right) / 2, (it.top + it.bottom) / 2, s.layerId) } } +
            page.texts.map { Mark(it.x.coerceIn(LEFT, RIGHT), it.y - .01f, it.layerId) } +
            page.images.filter { it.layerId != TEMPLATE_LAYER }.map { Mark(it.x + it.width / 2, it.y + it.height / 2, it.layerId) }

    /** The rooms with an answer nobody covered yet, and the layer the answer is on. */
    private fun waiting(page: NotebookPage): List<Pair<Room, String>> {
        if (page.template != ID) return emptyList()
        val marks = marks(page); val covers = page.blocks.filter { it.kind == InkBlock.Cover }
        return rooms.mapNotNull { room ->
            val answer = marks.firstOrNull { room.answers(it.x, it.y) } ?: return@mapNotNull null
            if (covers.any { it.y < room.bottom && it.y + it.height > room.line }) null else room to answer.layer
        }
    }

    /** How many answers on [page] are written and not covered yet. */
    fun ready(page: NotebookPage): Int = waiting(page).size

    /** [page] with a cover over every answer that has none. The same page when there is nothing to cover. */
    fun covered(page: NotebookPage): NotebookPage {
        val found = waiting(page).ifEmpty { return page }
        val z = maxOf(PageOrder.INK, page.blocks.maxOfOrNull { it.z } ?: 0f) + 1f
        return page.copy(blocks = page.blocks + found.map { (room, layer) -> InkBlock(kind = InkBlock.Cover, x = LEFT + .01f, y = room.line + .005f, width = RIGHT - LEFT - .02f, height = room.bottom - room.line - .01f,
            layerId = layer, fill = CoverFill, headerRow = false, headerColumn = false, borderColor = CoverFill, z = z) })
    }

    /**
     * Pages of cards from [cards] (question to answer), four on each, their answers covered. [like] is the look of the words
     * and [widthOf] measures a line of them as a fraction of the page's width; [aspect] is the page's height / width.
     */
    fun written(cards: List<Pair<String, String>>, paper: String, like: InkText, aspect: Float, widthOf: (String, InkText) -> Float): List<NotebookPage> = cards.chunked(CARDS).map { four ->
        val page = NotebookPage(template = ID, paperColor = paper); val layer = page.layers.first().id
        fun fitted(text: String, from: Float, to: Float, largest: Float): InkText {
            val left = LEFT + .055f; val room = RIGHT - left - .02f
            // The smallest size takes what is left, however long: a card is never cut.
            for (size in listOf(largest, 18f, 16f, 14f, 12f, 10f, 8f)) {
                val style = like.copy(id = newId(), size = size, layerId = layer, color = PagePaper.inkOn(paper, like.color)); val letters = size / 600f / aspect; val line = letters * 1.25f
                val lines = brokenLines(text.trim(), room) { widthOf(it, style) }; val high = lines.size * line
                if (high <= to - from || size == 8f) return style.copy(text = lines.joinToString("\n"), x = left, y = from + ((to - from - high) / 2f).coerceAtLeast(0f) + letters,
                    boxWidth = (lines.maxOf { widthOf(it, style) } + .02f).coerceIn(.08f, 1f))
            }
            error("no size")
        }
        covered(page.copy(texts = four.flatMapIndexed { index, (question, answer) -> rooms[index].let { listOf(fitted(question, it.top + .008f, it.line - .006f, 20f), fitted(answer, it.line + .012f, it.bottom - .012f, 20f)) } }))
    }

    fun covered(note: Notebook): Notebook = if (note.pages.none { ready(it) > 0 }) note else note.copy(pages = note.pages.map(::covered))

    /** True while a card on [page] has neither a question nor an answer. */
    fun hasRoom(page: NotebookPage): Boolean = page.template == ID && marks(page).let { marks -> rooms.any { room -> marks.none { room.asks(it.x, it.y) || room.answers(it.x, it.y) } } }

    /** [note], or a new one called [title], with a page to write the next card on, and that page. */
    fun next(note: Notebook?, title: String, paper: String, folderId: String? = null): Pair<Notebook, NotebookPage> {
        val blank = NotebookPage(template = ID, paperColor = paper)
        if (note == null) return Notebook(title = title, folderId = folderId, pages = listOf(blank)) to blank
        val last = note.pages.lastOrNull { it.template == ID }
        if (last != null && hasRoom(last)) return note to last
        // The next page is like the one before, whatever the theme is now.
        return (last?.blankLike() ?: blank).let { note.copy(pages = note.pages + it) to it }
    }
}
