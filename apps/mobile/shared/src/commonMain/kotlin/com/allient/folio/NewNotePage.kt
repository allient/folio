package com.allient.folio

/** A paper size in millimetres, portrait. */
data class PaperSize(val id: String, val widthMm: Int, val heightMm: Int)

/**
 * What the New note sheet offers for pages, and how it lands on the page model that already exists: a vertical page is
 * the device's own portrait page (`Notebook.pageAspect` 0), a horizontal one a wide page whose shape is the size's
 * short side over its long side. Nothing new is stored. The sizes of one series share a proportion, so what separates
 * them on screen is the label and the millimetres, not the shape.
 */
object NewNotePage {
    val sizes = listOf(
        PaperSize("A3", 297, 420), PaperSize("A4", 210, 297), PaperSize("A5", 148, 210),
        PaperSize("B3", 353, 500), PaperSize("B4", 250, 353), PaperSize("B5", 176, 250),
    )
    const val DEFAULT_SIZE = "A4"

    /** The shelves, in the order the sheet shows them. "Custom" holds the user's own templates. */
    val tabs = listOf("Custom", "Recommended", "General", "Learn", "Planner", "Write", "Work", "Art", "Medical", "Design", "Code", "Architecture", "Teaching", "Science", "Music")

    /** A template id that names one of the user's own pictures: `custom:<id>`. The first page of a note made from it carries the picture. */
    const val CUSTOM_PREFIX = "custom:"

    /** Page height / width of the portrait page in the reference page units. */
    const val PORTRAIT_SHAPE = 1.6f

    fun size(id: String): PaperSize = sizes.firstOrNull { it.id == id } ?: sizes.first { it.id == DEFAULT_SIZE }

    /** The value for `Notebook.pageAspect`: 0 for vertical pages. */
    fun pageAspect(sizeId: String, landscape: Boolean): Float =
        if (landscape) size(sizeId).let { it.widthMm.toFloat() / it.heightMm } else 0f

    /** Page height / width as drawn, for previews. */
    fun shape(sizeId: String, landscape: Boolean): Float = pageAspect(sizeId, landscape).takeIf { it > 0f } ?: PORTRAIT_SHAPE
}
