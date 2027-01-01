package com.allient.folio

/** What a study cover is stored with, for versions that draw it as a plain box. */
val CoverFill = 0xFF6F9F92.toInt()

/**
 * A page of the notebook of mistakes: the exercise at the top, room for what went wrong and for the solution under it, and
 * one cover over both. The cover is a card like any other, so the review shows the exercise alone and asks for the rest.
 */
object MistakePage {
    private const val SIDE = .07f
    private const val TOP = .09f
    private const val EXERCISE_BOTTOM = .43f
    /** Room under the exercise, and for what went wrong before the solution. */
    private const val GAP = .05f
    private const val WRONG = .145f

    /**
     * The page for [exercise], taken from a page [from] times as tall as wide and put on one [to] times as tall as wide.
     * It keeps its shape, never grows past its own size and starts at the top left; the rest begins right under it. [source] says where it is from.
     */
    fun of(exercise: ObjectClipboard, from: Float, to: Float, wrong: String, solution: String, source: InkText?): NotebookPage {
        val (placed, bottom) = placed(exercise, from, to)
        val under = bottom + GAP
        return NotebookPage(strokes = placed.strokes, images = placed.images, blocks = placed.blocks + cover(under - .025f),
            texts = placed.texts + listOfNotNull(source?.copy(id = newId(), x = SIDE, y = .015f, layerId = "ink", boxWidth = .5f)) +
                InkText(text = wrong, x = SIDE, y = under, size = 18f, bold = true) + InkText(text = solution, x = SIDE, y = under + WRONG, size = 18f, bold = true))
    }

    private fun cover(top: Float) = InkBlock(kind = InkBlock.Cover, x = .04f, y = top, width = .92f, height = .96f - top, fill = CoverFill, headerRow = false, headerColumn = false, borderColor = CoverFill, z = PageOrder.INK + 1f)

    private fun placed(all: ObjectClipboard, from: Float, to: Float): Pair<ObjectClipboard, Float> {
        val lefts = all.strokes.map { it.bounds.left } + all.texts.map { it.x } + all.images.map { it.x } + all.blocks.map { it.x }
        if (lefts.isEmpty()) return all to TOP
        val left = lefts.min()
        val top = (all.strokes.map { it.bounds.top } + all.texts.map { it.y } + all.images.map { it.y } + all.blocks.map { it.y }).min()
        val right = (all.strokes.map { it.bounds.right } + all.texts.map { it.x + it.boxWidth } + all.images.map { it.x + it.width } + all.blocks.map { it.x + it.width }).max()
        val bottom = (all.strokes.map { it.bounds.bottom } + all.texts.map { it.y + it.size * it.text.lines().size * 1.4f / (600f * from) } +
            all.images.map { it.y + it.height } + all.blocks.map { it.y + it.height }).max()
        // Widths are parts of the page's width; heights become that too, by the shape of the page they are on.
        val wide = (right - left).coerceAtLeast(.001f); val tall = ((bottom - top) * from).coerceAtLeast(.001f)
        val scale = minOf(1f, (1f - 2 * SIDE) / wide, (EXERCISE_BOTTOM - TOP) * to / tall)
        fun x(at: Float) = SIDE + (at - left) * scale
        fun y(at: Float) = TOP + (at - top) * from * scale / to
        val height = from * scale / to
        return ObjectClipboard(
            images = all.images.map { it.copy(id = newId(), layerId = "ink", x = x(it.x), y = y(it.y), width = it.width * scale, height = it.height * height) },
            texts = all.texts.map { it.copy(id = newId(), layerId = "ink", x = x(it.x), y = y(it.y), size = (it.size * scale).coerceAtLeast(6f), boxWidth = (it.boxWidth * scale).coerceIn(.08f, 1f)) },
            strokes = all.strokes.map { s -> s.copy(id = newId(), layerId = "ink", width = (s.width * scale).coerceAtLeast(.01f), points = s.points.map { it.copy(x = x(it.x), y = y(it.y)) }) },
            blocks = all.blocks.map { it.copy(id = newId(), layerId = "ink", x = x(it.x), y = y(it.y), width = it.width * scale, height = it.height * height) }) to y(bottom)
    }
}

/**
 * Solving a page again. Each round's answers are on a layer of their own ("Round 1", "Round 2"…): a new round hides the ones
 * before, so the page is clean again and nothing is lost. The names are stored in English, as "Layer 1" is.
 */
object StudyRounds {
    private val Name = Regex("^Round (\\d+)$")
    fun number(layer: InkLayer): Int? = Name.matchEntire(layer.name)?.groupValues?.get(1)?.toIntOrNull()
    fun rounds(page: NotebookPage): List<InkLayer> = page.layers.filter { number(it) != null }.sortedBy { number(it) }
    /** The round on the screen, or the last one. */
    fun shown(page: NotebookPage): Int = rounds(page).let { all -> (all.lastOrNull { it.visible } ?: all.lastOrNull())?.let(::number) ?: 0 }

    /**
     * [page] ready for a new round. The first time the [answers] go to the first round: the ink, texts, pictures and notes given,
     * or all the ink that can be changed when none is. Answers that can't be moved hide nothing else in their place. After that everything written since the last round began is in its layer already.
     */
    fun start(page: NotebookPage, answers: Set<String> = emptySet()): NotebookPage {
        val done = rounds(page)
        val last = done.lastOrNull()?.let(::number) ?: 0
        // A round nobody wrote in is still the new one.
        if (last > 0 && !written(page, done.last())) return show(page, last)
        if (last > 0) return show(page.copy(layers = page.layers + InkLayer(name = "Round ${last + 1}")), last + 1)
        val open = page.layers.filter { it.visible && !it.locked }.map { it.id }.toSet()
        fun goes(id: String, layer: String) = layer in open && id in answers
        val first = InkLayer(name = "Round 1")
        val next = page.copy(
            strokes = page.strokes.map { if (goes(it.id, it.layerId) || answers.isEmpty() && it.layerId in open) it.copy(layerId = first.id) else it },
            texts = page.texts.map { if (goes(it.id, it.layerId)) it.copy(layerId = first.id) else it },
            images = page.images.map { if (goes(it.id, it.layerId)) it.copy(layerId = first.id) else it },
            blocks = page.blocks.map { if (it.kind != InkBlock.Cover && goes(it.id, it.layerId)) it.copy(layerId = first.id) else it })
        if (!written(next, first)) return page
        return show(next.copy(layers = page.layers + first + InkLayer(name = "Round 2")), 2)
    }

    /** Whether there is anything in the round on [layer]. */
    fun written(page: NotebookPage, layer: InkLayer): Boolean = page.strokes.any { it.layerId == layer.id } || page.texts.any { it.layerId == layer.id } ||
        page.images.any { it.layerId == layer.id } || page.blocks.any { it.layerId == layer.id }

    /** [page] when the person is done: a last round nobody wrote in goes, and with no other left to compare the page is as it was before. */
    fun end(page: NotebookPage): NotebookPage {
        val done = rounds(page); val last = done.lastOrNull() ?: return page
        if (done.size < 2 || written(page, last)) return page
        val without = page.copy(layers = page.layers - last)
        val first = done.first()
        val home = without.layers.firstOrNull { number(it) == null && it.visible && !it.locked }?.id
        if (done.size > 2 || home == null) return show(without, number(done[done.size - 2])!!)
        return without.copy(layers = without.layers - first,
            strokes = without.strokes.map { if (it.layerId == first.id) it.copy(layerId = home) else it }, texts = without.texts.map { if (it.layerId == first.id) it.copy(layerId = home) else it },
            images = without.images.map { if (it.layerId == first.id) it.copy(layerId = home) else it }, blocks = without.blocks.map { if (it.layerId == first.id) it.copy(layerId = home) else it })
    }

    /** Shows only round [number]; what is not part of a round stays as it is. */
    fun show(page: NotebookPage, number: Int): NotebookPage = page.copy(layers = page.layers.map { layer -> number(layer)?.let { layer.copy(visible = it == number) } ?: layer })
}

/** This earlier or later state of a page with its cards as they were rated since ([now]): Undo takes back what was drawn, never a rating. */
fun NotebookPage.withReviewsOf(now: NotebookPage): NotebookPage {
    val rated = now.blocks.filter { it.kind == InkBlock.Cover }.associate { it.id to it.review }
    return if (blocks.none { it.id in rated && rated[it.id] != it.review }) this else copy(blocks = blocks.map { b -> rated[b.id]?.let { b.copy(review = it) } ?: b })
}
