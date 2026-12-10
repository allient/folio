package com.allient.folio

/**
 * Whether the point ([x], [y], fractions of the page) of this page is its bare paper. Pictures (the template included),
 * sticky notes, tables, cards and light filled shapes are surfaces of their own, where dark ink must stay dark.
 * [aspect] is the page's height / width.
 */
internal fun NotebookPage.barePaperAt(x: Float, y: Float, aspect: Float): Boolean {
    val visible = layers.filter { it.visible }.mapTo(hashSetOf()) { it.id }
    fun inside(left: Float, top: Float, width: Float, height: Float) = x >= left && x <= left + width && y >= top && y <= top + height
    val onPicture = images.any { image ->
        if (image.layerId !in visible) return@any false
        // Turned pictures are tested in their own axes, in page widths.
        val angle = Math.toRadians(-image.rotation.toDouble())
        val dx = (x - (image.x + image.width / 2f)).toDouble()
        val dy = ((y - (image.y + image.height / 2f)) * aspect).toDouble()
        kotlin.math.abs(dx * kotlin.math.cos(angle) - dy * kotlin.math.sin(angle)) <= image.width / 2f &&
            kotlin.math.abs(dx * kotlin.math.sin(angle) + dy * kotlin.math.cos(angle)) <= image.height * aspect / 2f
    }
    if (onPicture) return false
    // A study cover is laid over the page, not written on: what is under it decides.
    if (blocks.any { it.kind != InkBlock.Cover && it.layerId in visible && inside(it.x, it.y, it.width, it.height) }) return false
    // Link, recording and date cards are white.
    if (texts.any { it.layerId in visible && it.kind != "plain" && inside(it.x, it.y, it.boxWidth, (.055f * it.size / 22f).coerceIn(.035f, .16f)) }) return false
    return strokes.none { stroke ->
        stroke.filled && stroke.layerId in visible && stroke.points.isNotEmpty() && lightSurface(stroke.fillColor ?: stroke.color) &&
            x >= stroke.points.minOf { it.x } && x <= stroke.points.maxOf { it.x } && y >= stroke.points.minOf { it.y } && y <= stroke.points.maxOf { it.y }
    }
}

/** An opaque enough, light enough fill for dark ink to read on. */
internal fun lightSurface(color: Int): Boolean = (color ushr 24) >= 0x80 &&
    (.299f * (color shr 16 and 0xFF) + .587f * (color shr 8 and 0xFF) + .114f * (color and 0xFF)) > 127f

/** The colour new ink takes where it starts: the default dark ink turns light on bare dark paper only. */
internal fun NotebookPage.inkAt(x: Float, y: Float, aspect: Float, color: Int): Int =
    com.allient.folio.PagePaper.inkOn(paperColor, color).let { if (it != color && barePaperAt(x, y, aspect)) it else color }
