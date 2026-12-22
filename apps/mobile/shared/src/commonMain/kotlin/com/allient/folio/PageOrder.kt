package com.allient.folio

/**
 * Stacking order of a layer's images, notes/tables and text. Each has a z; ink is drawn at [INK].
 * Defaults keep the original order: images (0) and notes (1) under the ink, text (3) over it.
 */
object PageOrder {
    const val INK = 2f
    fun z(item: Any): Float = when (item) { is InkImage -> item.z; is InkBlock -> item.z; is InkText -> item.z; else -> INK }
    /** The layer's objects from back to front. Ties keep images, then notes, then text. */
    fun objects(page: NotebookPage, layerId: String): List<Any> =
        (page.images.filter { it.layerId == layerId } + page.blocks.filter { it.layerId == layerId } + page.texts.filter { it.layerId == layerId })
            .sortedBy { z(it) }

    enum class Move { Front, Forward, Backward, Back }

    /**
     * Moves one image, note or text box in its layer's stack. The ink level counts as a step, so
     * "forward" from under the ink lands just above it. Every object in the layer is renumbered.
     */
    fun reorder(page: NotebookPage, id: String, move: Move): NotebookPage {
        val layerId = page.images.firstOrNull { it.id == id }?.layerId ?: page.blocks.firstOrNull { it.id == id }?.layerId
            ?: page.texts.firstOrNull { it.id == id }?.layerId ?: return page
        val ink = Any()
        val stack = (objects(page, layerId).filter { z(it) < INK } + ink + objects(page, layerId).filter { z(it) >= INK }).toMutableList()
        val index = stack.indexOfFirst { idOf(it) == id }
        if (index < 0) return page
        val item = stack.removeAt(index)
        val target = when (move) { Move.Front -> stack.size; Move.Back -> 0; Move.Forward -> (index + 1).coerceAtMost(stack.size); Move.Backward -> (index - 1).coerceAtLeast(0) }
        stack.add(target, item)
        val inkAt = stack.indexOf(ink)
        val zs = stack.withIndex().filter { it.value !== ink }.associate { (i, value) -> idOf(value) to INK + (i - inkAt) }
        return page.copy(
            images = page.images.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it },
            blocks = page.blocks.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it },
            texts = page.texts.map { zs[it.id]?.let { z -> it.copy(z = z) } ?: it })
    }
    private fun idOf(item: Any) = when (item) { is InkImage -> item.id; is InkBlock -> item.id; is InkText -> item.id; else -> "" }
}
