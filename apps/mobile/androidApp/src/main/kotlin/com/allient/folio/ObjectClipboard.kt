package com.allient.folio

import java.util.UUID

/**
 * Pictures and text boxes copied or cut in the editor. A pasted picture shares its image file with the original, like a
 * duplicated page: deleting a picture never deletes its file.
 */
internal data class ObjectClipboard(val images: List<InkImage> = emptyList(), val texts: List<InkText> = emptyList()) {
    val size: Int get() = images.size + texts.size
    fun isEmpty() = size == 0

    /**
     * Copies to paste: new ids, on [layerId], stacked at [z], and moved down and right by up to 3% of the page so they
     * don't hide the original. On a page they never move past its right or bottom edge.
     */
    fun pasted(layerId: String, z: Float, infiniteCanvas: Boolean): ObjectClipboard {
        fun shift(start: Float, extent: Float) = if (infiniteCanvas) OFFSET else minOf(OFFSET, 1f - (start + extent)).coerceAtLeast(0f)
        return ObjectClipboard(
            images = images.map { it.copy(id = UUID.randomUUID().toString(), layerId = layerId, z = z,
                x = it.x + shift(it.x, it.width), y = it.y + shift(it.y, it.height)) },
            texts = texts.map { it.copy(id = UUID.randomUUID().toString(), layerId = layerId, z = z,
                x = it.x + shift(it.x, it.boxWidth), y = it.y + shift(it.y, TEXT_HEIGHT)) },
        )
    }

    private companion object {
        const val OFFSET = .03f
        /** A text box's height isn't stored; keep about one line's room below it. */
        const val TEXT_HEIGHT = .05f
    }
}
