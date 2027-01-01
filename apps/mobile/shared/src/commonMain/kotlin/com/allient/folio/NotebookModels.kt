package com.allient.folio

data class InkPoint(val x: Float, val y: Float, val pressure: Float, val elapsedMillis: Long = 0)

data class InkStroke(
    val brush: String,
    val color: Int,
    val width: Float,
    val points: List<InkPoint>,
    val id: String = newId(),
    val layerId: String = "ink",
    val tags: List<String> = emptyList(),
    val filled: Boolean = false,
    val engine: String = "legacy",
    val lineStyle: String = "solid",
    val fillColor: Int? = null,
    val texture: Float = .65f,
    val grain: Float = 1f,
    val angle: Float = 0f,
    val variant: String = "",
) {
    /** Where the stroke is on the page, worked out once and kept with the stroke: drawing skips what is out of view. */
    val bounds: StrokeBounds by lazy(LazyThreadSafetyMode.PUBLICATION) { StrokeBounds.of(points) }
}

/** The smallest box around a stroke's points, in page fractions. */
class StrokeBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    companion object {
        fun of(points: List<InkPoint>): StrokeBounds {
            if (points.isEmpty()) return StrokeBounds(0f, 0f, 0f, 0f)
            var left = Float.MAX_VALUE; var top = Float.MAX_VALUE; var right = -Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
            for (p in points) { if (p.x < left) left = p.x; if (p.x > right) right = p.x; if (p.y < top) top = p.y; if (p.y > bottom) bottom = p.y }
            return StrokeBounds(left, top, right, bottom)
        }
    }
}

data class InkLayer(
    val id: String = newId(),
    val name: String,
    val visible: Boolean = true,
    val locked: Boolean = false,
)

data class InkText(
    val id: String = newId(),
    val text: String,
    val x: Float = .15f,
    val y: Float = .15f,
    val size: Float = 22f,
    val color: Int = 0xFF252525.toInt(),
    val layerId: String = "ink",
    val font: String = "Sans",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val alignment: String = "Start",
    val lineSpacing: Float = 1f,
    val kind: String = "plain",
    val target: String = "",
    val boxWidth: Float = .32f,
    val rotation: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 3f,
    /**
     * Font files under the app's media folder that draw this text (an imported document's own faces): the first is the
     * primary face, the rest are fallbacks for characters it lacks. Empty means the built-in [font]. [font] stays a
     * built-in name and is used when the files are missing and by versions that don't know this field.
     */
    val fontFiles: List<String> = emptyList(),
    /** The background of a link, file or recording card; 0 = white. JSON `fill`, written only when set; see [CardColours]. */
    val fill: Int = 0,
    /** Bold, italics and headings of parts of [text] ([TextStyles]). JSON `styles`, written only when set; older versions show plain words. */
    val styles: String = "",
) {
    val runs: List<TextRun> by lazy(LazyThreadSafetyMode.PUBLICATION) { TextStyles.runs(styles, text) }
}

data class InkImage(
    val id: String = newId(),
    val path: String,
    val x: Float = .1f,
    val y: Float = .1f,
    val width: Float = .6f,
    val height: Float = .4f,
    val layerId: String = "ink",
    val rotation: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 0f,
    /** The file of the video this is a picture of. JSON `video` with a `path`, written only when set; older versions show the picture. */
    val video: String = "",
    /** The address of the YouTube video this is a picture of ([VideoLink]). JSON `link`, written only when set. */
    val link: String = "",
)

/**
 * Tables, sticky notes and study covers ([StudyCovers]). Geometry is page-normalised like images; a table's rows and columns
 * are fractions of its height and width. A cover is stored with no header row or column and a border, so a version that
 * does not know covers draws it as a plain filled box.
 */
data class InkBlock(
    val id: String = newId(),
    val kind: String,
    val x: Float = .2f,
    val y: Float = .2f,
    val width: Float = .5f,
    val height: Float = .3f,
    val layerId: String = "ink",
    /** Table body fill (0 = none) or sticky-note colour. */
    val fill: Int = 0,
    val text: String = "",
    val textSize: Float = 16f,
    val rows: List<Float> = emptyList(),
    val columns: List<Float> = emptyList(),
    val headerRow: Boolean = true,
    val headerColumn: Boolean = true,
    val borderWidth: Float = 3f,
    val borderColor: Int = 0xFF8E8E93.toInt(),
    val headerFill: Int = 0xFFC0C0C3.toInt(),
    /** Merged cell ranges as [firstRow, firstColumn, lastRow, lastColumn]. */
    val merges: List<List<Int>> = emptyList(),
    /** Stacking order within the layer; see PageOrder. */
    val z: Float = 1f,
    /** A sticky note's text colour; 0 = the default dark ink. JSON `textColor`, written only when set. */
    val textColor: Int = 0,
    /** A study cover's flashcard schedule (SpacedRepetition.encode); JSON `review`, written only when set. */
    val review: String = "",
    /** A sticky note shown as a code block (monospace, line numbers, coloured keywords); JSON `code`, written only when set. Older versions show a plain note. */
    val code: Boolean = false,
    /** A folded sticky note's size and the layer with what was on it ([StickyFold]); JSON `folded`, written only when set. */
    val folded: String = "",
    /** Bold, italics and headings of parts of a note's [text] ([TextStyles]). JSON `styles`, written only when set. */
    val styles: String = "",
) {
    val runs: List<TextRun> by lazy(LazyThreadSafetyMode.PUBLICATION) { TextStyles.runs(styles, text) }
    companion object { const val Table = "table"; const val Sticky = "sticky"; const val Cover = StudyCovers.KIND }
}

data class NoteAttachment(
    val id: String = newId(),
    val name: String,
    val path: String,
    val mimeType: String,
    /** A recording's ink: stroke id to the milliseconds into the recording at which it was begun. Written only when set. */
    val inkTimes: Map<String, Long> = emptyMap(),
    /** What is said in a recording, a line for each stretch of speech. Written only when set. */
    val transcript: String = "",
)

/** The stroke the pen just added: [after] is [before] with one stroke on the end. Erasing, moving and pasting are not writing. */
fun appendedStroke(before: List<InkStroke>, after: List<InkStroke>): InkStroke? =
    after.lastOrNull()?.takeIf { after.size == before.size + 1 && after.getOrNull(after.size - 2) === before.lastOrNull() }

data class NotebookPage(
    val id: String = newId(),
    val strokes: List<InkStroke> = emptyList(),
    val template: String = "blank",
    val layers: List<InkLayer> = listOf(InkLayer(id = "ink", name = "Layer 1")),
    val texts: List<InkText> = emptyList(),
    val images: List<InkImage> = emptyList(),
    val outline: String = "",
    val blocks: List<InkBlock> = emptyList(),
    /** "beige", "dark" or a "#RRGGBB" ([com.allient.folio.PagePaper]); empty is white, and so is anything else. Written only when set. */
    val paperColor: String = "",
    /** The day this page stands on in the calendar ([CalendarDays]), 0 for none. Written only when set. */
    val day: Int = 0,
)

data class Notebook(
    val id: String = newId(),
    val title: String,
    val updatedAt: Long = nowMillis(),
    val pages: List<NotebookPage> = listOf(NotebookPage()),
    val tags: List<String> = emptyList(),
    val attachments: List<NoteAttachment> = emptyList(),
    val folderId: String? = null,
    val favorite: Boolean = false,
    val openedAt: Long = 0,
    val lastViewedPageId: String? = null,
    /** Fixed at creation: one unbounded surface, distinct from paged notebooks. */
    val infiniteCanvas: Boolean = false,
    val canvasVersion: Int = 1,
    val pins: List<CanvasPin> = emptyList(),
    val createdAt: Long = updatedAt,
    /** Soft delete: > 0 means the notebook is in Trash. Pages and media are kept until it is deleted permanently. */
    val deletedAt: Long = 0,
    /**
     * Page height / width for every page, set when a landscape document is imported ([WIDE_PAGE_ASPECT_RANGE]).
     * 0 means the device's own portrait page. Written only when set, so older versions read a normal notebook.
     */
    val pageAspect: Float = 0f,
    /** The cover's id ([NotebookCovers]): a cloth colour or one of Folio's drawings, "" for none. Written only when set. */
    val cover: String = "",
    /** The note's own copy of a picture the person uses as its cover; it wins over [cover]. "" for none. Written only when set. */
    val coverImage: String = "",
    /** The year whose days this notebook holds as pages, 0 for every other note. Written only when set. */
    val calendar: Int = 0,
    /** What is on the calendar; only calendar notebooks have any. Written only when set. */
    val events: List<CalendarEvent> = emptyList(),
)

/** Page shapes a notebook may have besides the default portrait one: wide pages, from 1:4 to square. */
val WIDE_PAGE_ASPECT_RANGE = .25f..1f

/** Page height / width in the reference page units imports and exports use: 1920 / 1200 for the portrait page. */
fun pageHeightRatio(pageAspect: Float): Float = if (pageAspect in WIDE_PAGE_ASPECT_RANGE) pageAspect else 1.6f

/** The wide page shape for a document page of [width] × [height], or 0 when the page is portrait (normal pages). */
fun landscapePageAspect(width: Int, height: Int): Float =
    if (width > height && width > 0 && height > 0) (height.toFloat() / width).coerceIn(WIDE_PAGE_ASPECT_RANGE) else 0f

/** Imported pages and the page shape they were laid out for ([Notebook.pageAspect], 0 = portrait). */
class ImportedPages(val pages: List<NotebookPage>, val pageAspect: Float = 0f) : List<NotebookPage> by pages

/** The notebook's own page shape, or null for the device's portrait page. */
val Notebook.widePageAspect: Float? get() = pageAspect.takeIf { !infiniteCanvas && it in WIDE_PAGE_ASPECT_RANGE }

data class CanvasPin(val id: String = newId(), val name: String, val x: Float, val y: Float, val zoom: Float = 1f)
