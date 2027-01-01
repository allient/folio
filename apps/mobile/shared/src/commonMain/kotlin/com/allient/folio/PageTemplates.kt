package com.allient.folio


/**
 * The layer that holds a page's own template picture. It is an ordinary locked layer named "Page", like an imported
 * document's. No stored format change.
 */
const val TEMPLATE_LAYER = "template-page"

/**
 * The stacking value that marks the template picture itself among whatever else is on its layer. `z` is stored, copied
 * with a duplicated page and kept by backups, while picture ids are not. Restacking that layer by hand loses the mark:
 * the picture then stays as an ordinary one.
 */
private const val TEMPLATE_Z = -1000f

fun NotebookPage.templatePictures(): List<InkImage> = images.filter { it.layerId == TEMPLATE_LAYER && it.z == TEMPLATE_Z }

/**
 * False when a template could not be seen or added: a picture that fills the page (an imported PDF, Word or PowerPoint
 * page) would cover it, or it would need a layer past the limit.
 */
fun NotebookPage.canTakeTemplate(): Boolean {
    if (layers.none { it.id == TEMPLATE_LAYER } && layers.size >= MAX_NOTEBOOK_LAYERS) return false
    val visible = layers.filter { it.visible }.mapTo(hashSetOf()) { it.id }
    // Imports fit a page's picture to the page: centred, and as wide or as tall as it.
    fun centred(start: Float, size: Float) = kotlin.math.abs(start - (1f - size) / 2f) < .001f
    return images.none { image ->
        image.layerId != TEMPLATE_LAYER && image.layerId in visible && centred(image.x, image.width) && centred(image.y, image.height) &&
            (image.width > .999f || image.height > .999f)
    }
}

/** [picture] as the page's background, replacing an earlier template picture. Unchanged where [canTakeTemplate] is false. */
fun NotebookPage.withTemplatePicture(picture: InkImage): NotebookPage {
    if (!canTakeTemplate()) return this
    val added = picture.copy(id = newId(), layerId = TEMPLATE_LAYER, z = TEMPLATE_Z)
    return copy(
        layers = if (layers.any { it.id == TEMPLATE_LAYER }) layers else listOf(InkLayer(TEMPLATE_LAYER, "Page", locked = true)) + layers,
        images = listOf(added) + images - templatePictures().toSet(),
    )
}

/** Removes the template picture only. Its layer goes too, unless something else was put on it. */
fun NotebookPage.withoutTemplatePicture(): NotebookPage {
    val template = templatePictures()
    if (template.isEmpty()) return this
    val rest = images - template.toSet()
    val used = rest.any { it.layerId == TEMPLATE_LAYER } || strokes.any { it.layerId == TEMPLATE_LAYER } ||
        texts.any { it.layerId == TEMPLATE_LAYER } || blocks.any { it.layerId == TEMPLATE_LAYER }
    val kept = if (used) layers else layers.filterNot { it.id == TEMPLATE_LAYER }.ifEmpty { listOf(InkLayer(id = "ink", name = "Layer 1")) }
    return copy(layers = kept, images = rest)
}

/** The empty page added next to this one: the same paper, and the same template picture. */
fun NotebookPage.blankLike(): NotebookPage {
    val blank = NotebookPage(template = if (calendarSheet) "blank" else template, paperColor = paperColor)
    val pictures = templatePictures()
    val layer = layers.firstOrNull { it.id == TEMPLATE_LAYER }
    if (pictures.isEmpty() || layer == null) return blank
    return blank.copy(layers = listOf(layer.copy(locked = true)) + blank.layers, images = pictures.map { it.copy(id = newId()) })
}

/** A month or a week of the calendar, which is told by its template: there is one of each, so it is neither repeated nor given other paper lines. */
val NotebookPage.calendarSheet get() = MonthSheet.of(template) != null || WeekSheet.of(template) != null
