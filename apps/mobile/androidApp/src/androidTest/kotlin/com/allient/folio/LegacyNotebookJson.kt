package com.allient.folio

import org.json.JSONArray
import org.json.JSONObject

/**
 * The `org.json` writer that [NotebookJson] replaced, kept as the reference for what the bytes must be: the backup
 * signature, `.folio` archives and SQLite payloads were all made with it. Do not change it; a test compares both.
 */
object LegacyNotebookJson {
    fun notebook(note: Notebook): String = writeNote(note).put("version", 2).toString()

    fun metadata(note: Notebook): String = writeNote(note.copy(pages = emptyList())).also { it.remove("pages") }.toString()

    fun page(page: NotebookPage): String = writeNote(Notebook(title = "", pages = listOf(page))).getJSONArray("pages").getJSONObject(0).toString()

    fun folder(folder: com.allient.folio.home.NoteFolder): String = JSONObject().put("id", folder.id).put("name", folder.name)
        .put("color", folder.color).put("style", folder.style).apply { if (folder.deletedAt > 0) put("deletedAt", folder.deletedAt); folder.parentId?.let { put("parentId", it) } }.toString()

    /** Not of the old writer: the calendar came later, and its fields are written only when set. */
    private fun writeEvent(event: CalendarEvent): JSONObject = JSONObject().put("id", event.id).put("day", event.day).put("title", event.title)
        .apply { if (event.minute >= 0) put("minute", event.minute); if (event.remind >= 0) put("remind", event.remind); if (event.repeat.isNotEmpty()) put("repeat", event.repeat); if (event.edited > 0) put("edited", event.edited); if (event.todo) put("todo", true); if (event.done) put("doneOn", event.doneOn); if (event.length > 0) put("length", event.length) }

    private fun writeNote(note: Notebook): JSONObject = JSONObject()
        .put("id", note.id).put("title", note.title).put("updatedAt", note.updatedAt)
        .put("lastViewedPageId", note.lastViewedPageId ?: "")
        .put("infiniteCanvas", note.infiniteCanvas)
        .put("canvasVersion", note.canvasVersion)
        .put("createdAt", note.createdAt).put("deletedAt", note.deletedAt)
        .apply { note.widePageAspect?.let { put("pageAspect", it.toDouble()) } }
        .apply { if (note.cover.isNotEmpty()) put("cover", note.cover); if (note.coverImage.isNotEmpty()) put("coverPicture", JSONObject().put("path", note.coverImage)) }
        .apply { if (note.calendar > 0) put("calendar", note.calendar); if (note.events.isNotEmpty()) put("events", array(note.events.map(::writeEvent))) }
        .put("pins", array(note.pins.map { JSONObject().put("id", it.id).put("name", it.name).put("x", it.x).put("y", it.y).put("zoom", it.zoom) }))
        .put("folderId", note.folderId ?: "").put("favorite", note.favorite).put("openedAt", note.openedAt)
        .put("tags", array(note.tags)).put("attachments", array(note.attachments.map {
            JSONObject().put("id", it.id).put("name", it.name).put("path", it.path).put("mimeType", it.mimeType)
                .apply { if (it.inkTimes.isNotEmpty()) put("inkTimes", JSONObject().also { times -> it.inkTimes.forEach { (id, at) -> times.put(id, at) } }) }
                .apply { if (it.transcript.isNotEmpty()) put("transcript", it.transcript) }
        })).put("pages", array(note.pages.map { page ->
            JSONObject().put("id", page.id).put("template", page.template).put("outline", page.outline)
                .put("layers", array(page.layers.map { layer ->
                    JSONObject().put("id", layer.id).put("name", layer.name).put("visible", layer.visible).put("locked", layer.locked)
                })).put("strokes", array(page.strokes.map { stroke ->
                    JSONObject().put("id", stroke.id).put("layerId", stroke.layerId).put("tags", array(stroke.tags))
                        .put("texture", stroke.texture).put("grain", stroke.grain).put("angle", stroke.angle).put("variant", stroke.variant)
                        .put("engine", stroke.engine).put("filled", stroke.filled).put("fillColor", stroke.fillColor ?: JSONObject.NULL).put("lineStyle", stroke.lineStyle).put("brush", stroke.brush).put("color", stroke.color).put("width", finite(stroke.width, 3f).toDouble())
                        .put("points", array(stroke.points.map { point ->
                            JSONObject().put("x", compact(point.x)).put("y", compact(point.y)).put("pressure", compact(point.pressure)).put("elapsedMillis", point.elapsedMillis)
                        }))
                })).put("texts", array(page.texts.map { text ->
                    JSONObject().put("id", text.id).put("text", text.text).put("x", finite(text.x).toDouble()).put("y", finite(text.y).toDouble())
                        .put("size", finite(text.size, 22f).toDouble()).put("color", text.color).put("layerId", text.layerId)
                        .put("font", text.font).put("bold", text.bold).put("italic", text.italic).put("underline", text.underline)
                        .put("alignment", text.alignment).put("lineSpacing", finite(text.lineSpacing, 1f).toDouble())
                        .put("kind", text.kind).put("target", text.target).put("boxWidth", finite(text.boxWidth, .32f).toDouble())
                        .put("rotation", finite(text.rotation).toDouble()).put("flipX", text.flipX).put("flipY", text.flipY).put("z", finite(text.z, 3f).toDouble())
                        // "path" keys are what .folio export bundles and import maps to the restored copy.
                        .apply { if (text.fontFiles.isNotEmpty()) put("fonts", array(text.fontFiles.map { JSONObject().put("path", it) })) }
                        .apply { if (text.fill != 0) put("fill", text.fill) }
                        .apply { if (text.styles.isNotEmpty()) put("styles", text.styles) }
                })).put("images", array(page.images.map { image ->
                    JSONObject().put("id", image.id).put("path", image.path).put("x", finite(image.x).toDouble()).put("y", finite(image.y).toDouble())
                        .put("width", finite(image.width, .6f).toDouble()).put("height", finite(image.height, .4f).toDouble()).put("layerId", image.layerId)
                        .put("rotation", finite(image.rotation).toDouble()).put("flipX", image.flipX).put("flipY", image.flipY).put("z", finite(image.z).toDouble())
                        .apply { if (image.video.isNotEmpty()) put("video", JSONObject().put("path", image.video)); if (image.link.isNotEmpty()) put("link", image.link) }
                })).put("blocks", array(page.blocks.map { block ->
                    JSONObject().put("id", block.id).put("kind", block.kind).put("x", finite(block.x).toDouble()).put("y", finite(block.y).toDouble())
                        .put("width", finite(block.width, .5f).toDouble()).put("height", finite(block.height, .3f).toDouble()).put("layerId", block.layerId)
                        .put("fill", block.fill).put("text", block.text).put("textSize", finite(block.textSize, 16f).toDouble())
                        .put("rows", array(block.rows.map { finite(it, 1f).toDouble() })).put("columns", array(block.columns.map { finite(it, 1f).toDouble() }))
                        .put("headerRow", block.headerRow).put("headerColumn", block.headerColumn).put("borderWidth", finite(block.borderWidth, 3f).toDouble())
                        .put("borderColor", block.borderColor).put("headerFill", block.headerFill).put("z", finite(block.z, 1f).toDouble())
                        .put("merges", array(block.merges.map { array(it) }))
                        .apply { if (block.textColor != 0) put("textColor", block.textColor) }
                        .apply { if (block.review.isNotEmpty()) put("review", block.review) }
                        .apply { if (block.code) put("code", true) }
                        .apply { if (block.folded.isNotEmpty()) put("folded", block.folded) }
                        .apply { if (block.styles.isNotEmpty()) put("styles", block.styles) }
                })).apply { PagePaper.stored(page.paperColor).let { if (it.isNotEmpty()) put("paperColor", it) } }.apply { if (page.day > 0) put("day", page.day) }
        }))

    private fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default
    private fun compact(value: Float): Double {
        val number = finite(value).toDouble()
        return if (kotlin.math.abs(number) < 1e9) Math.round(number * 100_000.0) / 100_000.0 else number
    }
    private fun array(items: List<*>): JSONArray = JSONArray().apply { items.forEach { put(it) } }
}
