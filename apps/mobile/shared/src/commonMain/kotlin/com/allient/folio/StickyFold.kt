package com.allient.folio

/**
 * Sticky notes folded to a strip (issue #60). A folded note is a small block that remembers its size ([InkBlock.folded]); what was
 * on it waits on a hidden layer of its own, so nothing that draws, exports or selects has to know about it, and an older version
 * shows a small note and a hidden layer, with nothing lost.
 */
object StickyFold {
    const val LAYER = "folded-"
    private const val LAYER_NAME = "Folded note"
    /** How much of the page's width a strip takes, with words and without. */
    private const val WIDE = .34f
    private const val NARROW = .2f

    private class Kept(val x: Float, val y: Float, val width: Float, val height: Float, val layer: String)

    private fun kept(block: InkBlock): Kept? {
        val parts = block.folded.split(' ', limit = 5)
        if (block.kind != InkBlock.Sticky || parts.size != 5 || !parts[4].startsWith(LAYER)) return null
        val (x, y, width, height) = parts.take(4).map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return null }
        return Kept(x, y, width.coerceIn(.01f, 4f), height.coerceIn(.01f, 4f), parts[4])
    }

    fun isFolded(block: InkBlock): Boolean = block.folded.isNotEmpty() && kept(block) != null

    /** [id] folded to a strip [tall] (part of the page's height), or open again. [sides] and [bottom]: the page ends there, so the note stays inside. */
    fun toggled(page: NotebookPage, id: String, tall: Float, sides: Boolean = true, bottom: Boolean = true): NotebookPage {
        val note = page.blocks.firstOrNull { it.id == id && it.kind == InkBlock.Sticky } ?: return page
        return if (isFolded(note)) open(page, id, sides, bottom) else fold(page, note, tall)
    }

    private fun fold(page: NotebookPage, note: InkBlock, tall: Float): NotebookPage {
        val layer = LAYER + newId()
        val free = page.layers.filter { it.visible && !it.locked }.map { it.id }.toSet()
        fun on(x: Float, y: Float) = x in note.x..note.x + note.width && y in note.y..note.y + note.height
        fun rests(item: String, x: Float, y: Float) = item in free && on(x, y)
        val strokes = page.strokes.map { s -> if (s.points.isNotEmpty() && s.bounds.let { rests(s.layerId, (it.left + it.right) / 2f, (it.top + it.bottom) / 2f) }) s.copy(layerId = layer) else s }
        val texts = page.texts.map { if (rests(it.layerId, it.x, it.y)) it.copy(layerId = layer) else it }
        val images = page.images.map { if (rests(it.layerId, it.x + it.width / 2f, it.y + it.height / 2f)) it.copy(layerId = layer) else it }
        val strip = note.copy(width = minOf(note.width, if (note.text.isBlank()) NARROW else WIDE), height = minOf(note.height, tall),
            folded = listOf(note.x, note.y, note.width, note.height).joinToString(" ") + " " + layer)
        return page.copy(strokes = strokes, texts = texts, images = images, blocks = page.blocks.map { if (it.id == note.id) strip else it },
            layers = page.layers + InkLayer(id = layer, name = LAYER_NAME, visible = false))
    }

    fun open(page: NotebookPage, id: String, sides: Boolean = true, bottom: Boolean = true): NotebookPage {
        val strip = page.blocks.firstOrNull { it.id == id } ?: return page
        val kept = kept(strip) ?: return page
        // Folded near an edge and moved there, it opens inside the page.
        val x = if (sides) strip.x.coerceIn(0f, (1f - kept.width).coerceAtLeast(0f)) else strip.x
        val y = if (bottom) strip.y.coerceIn(0f, (1f - kept.height).coerceAtLeast(0f)) else strip.y
        val content = moved(page, kept, strip.layerId, x - kept.x, y - kept.y)
        return content.copy(blocks = page.blocks.map { if (it.id == id) it.copy(x = x, y = y, width = kept.width, height = kept.height, folded = "") else it },
            layers = page.layers.filterNot { it.id == kept.layer })
    }

    private fun moved(page: NotebookPage, kept: Kept, layer: String, dx: Float, dy: Float) = page.copy(
        strokes = page.strokes.map { s -> if (s.layerId == kept.layer) s.copy(layerId = layer, points = if (dx == 0f && dy == 0f) s.points else s.points.map { it.copy(x = it.x + dx, y = it.y + dy) }) else s },
        texts = page.texts.map { if (it.layerId == kept.layer) it.copy(layerId = layer, x = it.x + dx, y = it.y + dy) else it },
        images = page.images.map { if (it.layerId == kept.layer) it.copy(layerId = layer, x = it.x + dx, y = it.y + dy) else it })

    /** The ids of what waits with the folded note [id]. */
    fun contentOf(page: NotebookPage, id: String): Set<String> {
        val layer = page.blocks.firstOrNull { it.id == id }?.let(::kept)?.layer ?: return emptySet()
        return (page.strokes.filter { it.layerId == layer }.map { it.id } + page.texts.filter { it.layerId == layer }.map { it.id } + page.images.filter { it.layerId == layer }.map { it.id }).toSet()
    }

    /** [items] of [page] with the folded notes among them whole, and what waits with them. */
    fun whole(items: ObjectClipboard, page: NotebookPage): ObjectClipboard {
        val folded = items.blocks.filter(::isFolded).ifEmpty { return items }
        return folded.fold(items) { all, note ->
            val content = contentOf(page, note.id); val open = open(page, note.id, sides = false, bottom = false)
            all.copy(blocks = all.blocks.map { if (it.id == note.id) open.blocks.first { block -> block.id == note.id } else it }, strokes = all.strokes + open.strokes.filter { it.id in content },
                texts = all.texts + open.texts.filter { it.id in content }, images = all.images + open.images.filter { it.id in content })
        }
    }

    /** What waits with notes that are gone goes too. */
    fun tidy(page: NotebookPage): NotebookPage {
        if (page.layers.none { it.id.startsWith(LAYER) }) return page
        val used = page.blocks.mapNotNull { kept(it)?.layer }.toSet()
        val gone = page.layers.map { it.id }.filter { it.startsWith(LAYER) && it !in used }.toSet()
        return if (gone.isEmpty()) page else page.copy(layers = page.layers.filterNot { it.id in gone }, strokes = page.strokes.filterNot { it.layerId in gone },
            texts = page.texts.filterNot { it.layerId in gone }, images = page.images.filterNot { it.layerId in gone })
    }

    /** The layers the person made and sees in the list. */
    fun listed(page: NotebookPage): NotebookPage = if (page.layers.none { it.id.startsWith(LAYER) }) page else page.copy(layers = page.layers.filterNot { it.id.startsWith(LAYER) })
}

/** A note written by hand grows with the writing. */
object StickyGrowth {
    /** How far outside the note writing may begin and still belong to it, and the room left around it. */
    private const val NEAR = .02f
    private const val ROOM = .025f

    /**
     * [note] with room for a stroke in [ink], or null when it stays as it is: the stroke is somewhere else, it has enough room, or it
     * only passes by (most of it is outside). Typed notes and code keep their size. [shape] is the page's height over its width.
     */
    fun grown(note: InkBlock, ink: StrokeBounds, shape: Float, sides: Boolean = true, bottom: Boolean = true): InkBlock? {
        if (note.kind != InkBlock.Sticky || note.code || note.text.isNotBlank() || note.folded.isNotEmpty()) return null
        val nearY = NEAR / shape; val roomY = ROOM / shape
        val right = note.x + note.width; val end = note.y + note.height
        val x = (ink.left + ink.right) / 2f; val y = (ink.top + ink.bottom) / 2f
        if (x !in note.x - NEAR..right + NEAR * 2 || y !in note.y - nearY..end + nearY * 2) return null
        // A line across the page or a frame around the note is not writing on it.
        if (ink.right - ink.left > note.width || ink.bottom - ink.top > note.height) return null
        fun before(edge: Float, at: Float, room: Float, limited: Boolean) = if (at >= edge + room / 3f) edge else (at - room).let { if (limited) it.coerceAtLeast(0f) else it }.coerceAtMost(edge)
        fun after(edge: Float, at: Float, room: Float, limited: Boolean) = if (at <= edge - room / 3f) edge else (at + room).let { if (limited) it.coerceAtMost(1f) else it }.coerceAtLeast(edge)
        val left = before(note.x, ink.left, ROOM, sides); val top = before(note.y, ink.top, roomY, sides)
        // Below there is room for the next line too.
        val newRight = after(right, ink.right, ROOM, sides); val newEnd = after(end, ink.bottom, maxOf(roomY, (ink.bottom - ink.top).coerceAtMost(.06f)), bottom)
        if (left == note.x && top == note.y && newRight == right && newEnd == end) return null
        return note.copy(x = left, y = top, width = if (left == note.x && newRight == right) note.width else newRight - left, height = if (top == note.y && newEnd == end) note.height else newEnd - top)
    }
}
