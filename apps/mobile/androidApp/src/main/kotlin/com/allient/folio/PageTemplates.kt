package com.allient.folio

import java.util.UUID

/**
 * The layer that holds a page's own template picture. It is an ordinary locked layer named "Page", like an imported
 * document's; only this id makes new pages repeat it. No stored format change.
 */
internal const val TEMPLATE_LAYER = "template-page"

internal fun NotebookPage.templatePictures(): List<InkImage> = images.filter { it.layerId == TEMPLATE_LAYER }

/** [picture] as the page's background, replacing an earlier one; everything written stays above it. */
internal fun NotebookPage.withTemplatePicture(picture: InkImage): NotebookPage {
    val cleared = withoutTemplatePicture()
    return cleared.copy(
        layers = listOf(InkLayer(TEMPLATE_LAYER, "Page", locked = true)) + cleared.layers,
        images = listOf(picture.copy(id = UUID.randomUUID().toString(), layerId = TEMPLATE_LAYER)) + cleared.images,
    )
}

internal fun NotebookPage.withoutTemplatePicture(): NotebookPage {
    if (layers.none { it.id == TEMPLATE_LAYER }) return this
    // Anything else moved onto that layer by hand is kept, on the first other layer.
    val rest = layers.filterNot { it.id == TEMPLATE_LAYER }.ifEmpty { listOf(InkLayer(id = "ink", name = "Layer 1")) }
    val home = rest.first().id
    fun moved(layer: String) = if (layer == TEMPLATE_LAYER) home else layer
    return copy(
        layers = rest,
        images = images.filterNot { it.layerId == TEMPLATE_LAYER },
        strokes = strokes.map { it.copy(layerId = moved(it.layerId)) },
        texts = texts.map { it.copy(layerId = moved(it.layerId)) },
        blocks = blocks.map { it.copy(layerId = moved(it.layerId)) },
    )
}

/** The empty page added next to this one: the same paper, and the same own template. */
internal fun NotebookPage.blankLike(): NotebookPage {
    val blank = NotebookPage(template = template, paperColor = paperColor)
    val layer = layers.firstOrNull { it.id == TEMPLATE_LAYER } ?: return blank
    return blank.copy(layers = listOf(layer) + blank.layers, images = templatePictures().map { it.copy(id = UUID.randomUUID().toString()) })
}
