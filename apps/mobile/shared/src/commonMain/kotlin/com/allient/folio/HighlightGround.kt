package com.allient.folio

/**
 * Whether highlighter ink is multiplied with what lies under it, so dark words stay as dark as they were, or painted over it.
 *
 * On light ground it is multiplied. On dark ground (dark paper, a picture of a dark slide, a dark note) multiplied ink
 * would be gone, so it is painted there, as on paper of a middle tone. What counts is where the stroke begins, so a stroke
 * does not change while it is drawn. [dark] says whether a picture is mostly dark.
 */
class HighlightGround(page: NotebookPage, private val dark: (InkImage) -> Boolean) {
    private val paper = InfinitePaper.parse(page.template)?.background ?: PagePaper.argb(page.paperColor)
    private val lightPaper = page.template != CLEAR && light(paper)
    // The one on top last.
    private val grounds by lazy(LazyThreadSafetyMode.NONE) {
        page.layers.filter { it.visible }.flatMap { PageOrder.objects(page, it.id) }.filter { it is InkImage || it is InkBlock && it.kind == InkBlock.Sticky }
    }

    fun multiplies(stroke: InkStroke): Boolean = stroke.brush == HIGHLIGHTER && stroke.points.isNotEmpty() && multipliesAt(stroke.points[0].x, stroke.points[0].y)

    fun multipliesAt(x: Float, y: Float): Boolean = when (val ground = grounds.lastOrNull { it.holds(x, y) }) {
        is InkImage -> !dark(ground)
        is InkBlock -> ground.fill == 0 || light(ground.fill)
        else -> lightPaper
    }

    private fun Any.holds(x: Float, y: Float) = when (this) {
        is InkImage -> x in this.x..this.x + width && y in this.y..this.y + height
        is InkBlock -> x in this.x..this.x + width && y in this.y..this.y + height
        else -> false
    }

    companion object {
        const val HIGHLIGHTER = "Highlighter"
        /** The template of a page without paper, which lies over something else. */
        const val CLEAR = "clear"
        /** From here on ink looks the same on the paper multiplied or painted, to within a few steps of 255. */
        private const val LIGHT = .7f
        private fun light(argb: Int) = PagePaper.luminance(argb) >= LIGHT
        /** Whether pixels of a picture, each on white where it is see-through, are mostly dark. */
        fun mostlyDark(pixels: IntArray): Boolean = pixels.isNotEmpty() && pixels.sumOf { c ->
            val alpha = (c ushr 24) / 255.0
            (((c shr 16) and 255) * .2126 + ((c shr 8) and 255) * .7152 + (c and 255) * .0722) * alpha + 255 * (1 - alpha)
        } / pixels.size < 90
    }
}
