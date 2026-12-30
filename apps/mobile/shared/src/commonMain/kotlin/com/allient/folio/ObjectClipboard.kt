package com.allient.folio


/**
 * Pictures, text boxes, ink and notes copied or cut in the editor. A pasted picture shares its image file with the original, like a
 * duplicated page: deleting a picture never deletes its file.
 */
data class ObjectClipboard(
    val images: List<InkImage> = emptyList(), val texts: List<InkText> = emptyList(),
    val strokes: List<InkStroke> = emptyList(), val blocks: List<InkBlock> = emptyList(),
) {
    val size: Int get() = images.size + texts.size + strokes.size + blocks.size
    fun isEmpty() = size == 0

    /**
     * Copies to paste: new ids, on [layerId], stacked at [z], and moved down and right by up to 3% of the page so they
     * don't hide the original. On a page they never move past its right or bottom edge.
     */
    fun pasted(layerId: String, z: Float, infiniteCanvas: Boolean, fixedWidth: Boolean = false): ObjectClipboard {
        fun shift(start: Float, extent: Float, free: Boolean) = if (free) OFFSET else minOf(OFFSET, 1f - (start + extent)).coerceAtLeast(0f)
        fun shiftX(start: Float, extent: Float) = shift(start, extent, infiniteCanvas && !fixedWidth)
        fun shiftY(start: Float, extent: Float) = shift(start, extent, infiniteCanvas)
        return ObjectClipboard(
            images = images.map { it.copy(id = newId(), layerId = layerId, z = z,
                x = it.x + shiftX(it.x, it.width), y = it.y + shiftY(it.y, it.height)) },
            texts = texts.map { it.copy(id = newId(), layerId = layerId, z = z,
                x = it.x + shiftX(it.x, it.boxWidth), y = it.y + shiftY(it.y, TEXT_HEIGHT)) },
            strokes = strokes.map { stroke ->
                val dx = shiftX(stroke.points.maxOfOrNull { it.x } ?: 0f, 0f); val dy = shiftY(stroke.points.maxOfOrNull { it.y } ?: 0f, 0f)
                stroke.copy(id = newId(), layerId = layerId, points = stroke.points.map { it.copy(x = it.x + dx, y = it.y + dy) })
            },
            blocks = blocks.map { it.copy(id = newId(), layerId = layerId, z = z,
                x = it.x + shiftX(it.x, it.width), y = it.y + shiftY(it.y, it.height)) },
        )
    }

    private companion object {
        const val OFFSET = .03f
        /** A text box's height isn't stored; keep about one line's room below it. */
        const val TEXT_HEIGHT = .05f
    }
}
