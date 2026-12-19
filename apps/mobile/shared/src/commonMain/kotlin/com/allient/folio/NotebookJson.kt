package com.allient.folio

import com.allient.folio.home.NoteFolder
import kotlin.math.abs
import kotlin.math.floor

/**
 * Writes notebooks, pages and folders as JSON text, the same bytes on every platform: no spaces, keys in the order
 * written, numbers and strings spelled the way `org.json` always spelled them. The notebook backup signature, the
 * `.folio` archives and the SQLite payloads depend on those bytes staying put, so a test compares this writer with the
 * `org.json` one it replaced (`LegacyNotebookJson` in the Android tests).
 *
 * Text goes straight into one buffer, never through a tree of objects: a JSONObject per stroke point ran a page with a
 * few hundred thousand points out of memory while saving (1.0.23).
 */
object NotebookJson {
    /** One notebook as the text `{...,"pages":[...],"version":2}`. */
    fun notebook(note: Notebook): String {
        val out = StringBuilder()
        notebook(note, { out.append(it) })
        return out.toString()
    }

    /**
     * Hands [emit] the text of `notebook(note)` in pieces: the note's own fields, then one page at a time ([page] writes
     * one; a caller may rewrite the file paths in it). Building the whole of a heavy notebook as one string ran the app out of memory.
     */
    fun notebook(note: Notebook, emit: (String) -> Unit, page: (NotebookPage) -> String = ::page) {
        emit(fields(note).also { it.name("pages") }.out.append('[').toString())
        note.pages.forEachIndexed { index, item -> if (index > 0) emit(","); emit(page(item)) }
        emit("],\"version\":2}")
    }

    /** The note's own fields as an object without its pages or version: what the notebook's row in SQLite holds. */
    fun metadata(note: Notebook): String = fields(note).endObject().out.toString()

    /** One page. */
    fun page(page: NotebookPage): String {
        var points = 0L
        page.strokes.forEach { points += it.points.size }
        // A point takes up to about 80 characters (79.4 measured with large infinite-canvas coordinates), so 96 leaves room: room for them all up front, because a buffer that grows asks for twice its size at once.
        val json = Json(StringBuilder((4_096L + points * 96L).coerceAtMost(200_000_000L).toInt()))
        writePage(json, page)
        return json.out.toString()
    }

    /** A library folder. `deletedAt` is written only for folders in Trash, `parentId` only for folders inside another folder. */
    fun folder(folder: NoteFolder): String {
        val json = Json(StringBuilder())
        json.beginObject().field("id", folder.id).field("name", folder.name).field("color", folder.color).field("style", folder.style)
        if (folder.deletedAt > 0) json.field("deletedAt", folder.deletedAt)
        folder.parentId?.let { json.field("parentId", it) }
        return json.endObject().out.toString()
    }

    /** `{"id":…, … ,"attachments":[…]` with the object left open for what follows. */
    private fun fields(note: Notebook): Json {
        val json = Json(StringBuilder())
        json.beginObject().field("id", note.id).field("title", note.title).field("updatedAt", note.updatedAt)
        json.field("lastViewedPageId", note.lastViewedPageId ?: "")
        json.field("infiniteCanvas", note.infiniteCanvas)
        json.field("canvasVersion", note.canvasVersion)
        json.field("createdAt", note.createdAt).field("deletedAt", note.deletedAt)
        note.widePageAspect?.let { json.field("pageAspect", it.toDouble()) }
        json.name("pins").beginArray()
        for (pin in note.pins) json.beginObject().field("id", pin.id).field("name", pin.name).field("x", pin.x).field("y", pin.y).field("zoom", pin.zoom).endObject()
        json.endArray()
        json.field("folderId", note.folderId ?: "").field("favorite", note.favorite).field("openedAt", note.openedAt)
        json.name("tags").beginArray(); note.tags.forEach { json.string(it) }; json.endArray()
        json.name("attachments").beginArray()
        for (item in note.attachments) {
            json.beginObject().field("id", item.id).field("name", item.name).field("path", item.path).field("mimeType", item.mimeType)
            if (item.inkTimes.isNotEmpty()) {
                json.name("inkTimes").beginObject()
                item.inkTimes.forEach { (id, at) -> json.field(id, at) }
                json.endObject()
            }
            json.endObject()
        }
        json.endArray()
        return json
    }

    private fun writePage(json: Json, page: NotebookPage) {
        json.beginObject()
        json.field("id", page.id).field("template", page.template).field("outline", page.outline)
        json.name("layers").beginArray()
        for (layer in page.layers) {
            json.beginObject().field("id", layer.id).field("name", layer.name).field("visible", layer.visible).field("locked", layer.locked).endObject()
        }
        json.endArray()
        json.name("strokes").beginArray()
        for (stroke in page.strokes) {
            json.beginObject().field("id", stroke.id).field("layerId", stroke.layerId)
            json.name("tags").beginArray(); stroke.tags.forEach { json.string(it) }; json.endArray()
            json.field("texture", stroke.texture).field("grain", stroke.grain).field("angle", stroke.angle).field("variant", stroke.variant)
            json.field("engine", stroke.engine).field("filled", stroke.filled)
            json.name("fillColor"); stroke.fillColor?.let { json.number(it) } ?: json.nullValue()
            json.field("lineStyle", stroke.lineStyle).field("brush", stroke.brush).field("color", stroke.color).field("width", finite(stroke.width, 3f).toDouble())
            json.name("points").beginArray()
            for (point in stroke.points) {
                json.beginObject().field("x", compact(point.x)).field("y", compact(point.y)).field("pressure", compact(point.pressure)).field("elapsedMillis", point.elapsedMillis).endObject()
            }
            json.endArray().endObject()
        }
        json.endArray()
        json.name("texts").beginArray()
        for (text in page.texts) {
            json.beginObject().field("id", text.id).field("text", text.text).field("x", finite(text.x).toDouble()).field("y", finite(text.y).toDouble())
            json.field("size", finite(text.size, 22f).toDouble()).field("color", text.color).field("layerId", text.layerId)
            json.field("font", text.font).field("bold", text.bold).field("italic", text.italic).field("underline", text.underline)
            json.field("alignment", text.alignment).field("lineSpacing", finite(text.lineSpacing, 1f).toDouble())
            json.field("kind", text.kind).field("target", text.target).field("boxWidth", finite(text.boxWidth, .32f).toDouble())
            json.field("rotation", finite(text.rotation).toDouble()).field("flipX", text.flipX).field("flipY", text.flipY).field("z", finite(text.z, 3f).toDouble())
            // "path" keys are what .folio export bundles and import maps to the restored copy.
            if (text.fontFiles.isNotEmpty()) {
                json.name("fonts").beginArray(); text.fontFiles.forEach { json.beginObject().field("path", it).endObject() }; json.endArray()
            }
            json.endObject()
        }
        json.endArray()
        json.name("images").beginArray()
        for (image in page.images) {
            json.beginObject().field("id", image.id).field("path", image.path).field("x", finite(image.x).toDouble()).field("y", finite(image.y).toDouble())
            json.field("width", finite(image.width, .6f).toDouble()).field("height", finite(image.height, .4f).toDouble()).field("layerId", image.layerId)
            json.field("rotation", finite(image.rotation).toDouble()).field("flipX", image.flipX).field("flipY", image.flipY).field("z", finite(image.z).toDouble()).endObject()
        }
        json.endArray()
        json.name("blocks").beginArray()
        for (block in page.blocks) {
            json.beginObject().field("id", block.id).field("kind", block.kind).field("x", finite(block.x).toDouble()).field("y", finite(block.y).toDouble())
            json.field("width", finite(block.width, .5f).toDouble()).field("height", finite(block.height, .3f).toDouble()).field("layerId", block.layerId)
            json.field("fill", block.fill).field("text", block.text).field("textSize", finite(block.textSize, 16f).toDouble())
            json.name("rows").beginArray(); block.rows.forEach { json.number(finite(it, 1f).toDouble()) }; json.endArray()
            json.name("columns").beginArray(); block.columns.forEach { json.number(finite(it, 1f).toDouble()) }; json.endArray()
            json.field("headerRow", block.headerRow).field("headerColumn", block.headerColumn).field("borderWidth", finite(block.borderWidth, 3f).toDouble())
            json.field("borderColor", block.borderColor).field("headerFill", block.headerFill).field("z", finite(block.z, 1f).toDouble())
            json.name("merges").beginArray()
            for (merge in block.merges) { json.beginArray(); merge.forEach { json.number(it) }; json.endArray() }
            json.endArray()
            if (block.textColor != 0) json.field("textColor", block.textColor)
            if (block.review.isNotEmpty()) json.field("review", block.review)
            if (block.code) json.field("code", true)
            json.endObject()
        }
        json.endArray()
        PagePaper.stored(page.paperColor).let { if (it.isNotEmpty()) json.field("paperColor", it) }
        json.endObject()
    }

    private fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default

    /** Stroke points rounded to 5 decimals (halves up, like Java's `Math.round`), as the notebook has always stored them (full float precision doubled page size). */
    private fun compact(value: Float): Double {
        val number = finite(value).toDouble()
        return if (abs(number) < 1e9) floor(number * 100_000.0 + 0.5) / 100_000.0 else number
    }

    /** Just enough JSON writing: no spaces, keys in the order written. */
    private class Json(val out: StringBuilder) {
        private var comma = false
        private var afterName = false

        private fun prefix() {
            if (afterName) afterName = false else if (comma) out.append(',')
        }

        fun beginObject() = apply { prefix(); out.append('{'); comma = false }
        fun endObject() = apply { out.append('}'); comma = true }
        fun beginArray() = apply { prefix(); out.append('['); comma = false }
        fun endArray() = apply { out.append(']'); comma = true }
        fun name(key: String) = apply { if (comma) out.append(','); quote(key); out.append(':'); comma = false; afterName = true }

        fun string(value: String) = apply { prefix(); quote(value); comma = true }
        fun number(value: Int) = apply { prefix(); out.append(value); comma = true }
        fun number(value: Long) = apply { prefix(); out.append(value); comma = true }
        fun number(value: Float) = apply { prefix(); out.append(spell(value.toDouble(), value.toString())); comma = true }
        fun number(value: Double) = apply { prefix(); out.append(if (value == 0.0 && 1.0 / value < 0) "-0" else spell(value, value.toString())); comma = true }
        fun nullValue() = apply { prefix(); out.append("null"); comma = true }

        fun field(key: String, value: String) = name(key).string(value)
        fun field(key: String, value: Int) = name(key).number(value)
        fun field(key: String, value: Long) = name(key).number(value)
        fun field(key: String, value: Float) = name(key).number(value)
        fun field(key: String, value: Double) = name(key).number(value)
        fun field(key: String, value: Boolean) = apply { name(key); prefix(); out.append(if (value) "true" else "false"); comma = true }

        /**
         * A number the way org.json's `numberToString` spells it: a whole number without a decimal point, anything else
         * as the number's own text. A NaN or infinite number throws, so a broken value fails the save instead of
         * writing broken JSON.
         */
        private fun spell(double: Double, text: String): String {
            require(double.isFinite()) { "Forbidden numeric value: $double" }
            val whole = double.toLong()
            return if (double == whole.toDouble()) whole.toString() else text
        }

        /** The escapes org.json's writer uses: quote, backslash and slash with a backslash, and the control characters. */
        private fun quote(value: String) {
            out.append('"')
            for (c in value) {
                when (c) {
                    '"', '\\', '/' -> out.append('\\').append(c)
                    '\t' -> out.append("\\t")
                    '\b' -> out.append("\\b")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\u000c' -> out.append("\\f")
                    else -> if (c.code <= 0x1F) out.append("\\u").append(c.code.toString(16).padStart(4, '0')) else out.append(c)
                }
            }
            out.append('"')
        }
    }
}
