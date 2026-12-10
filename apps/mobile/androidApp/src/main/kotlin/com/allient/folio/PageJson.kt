package com.allient.folio

import org.json.JSONObject

/**
 * Writes one notebook page as JSON text straight into a single buffer. It writes exactly what the JSONObject writer in
 * [NotebookStorage] makes (same keys, order, number and string text; a test compares them), but without first building a
 * JSONObject for every stroke point, which took several hundred bytes per point on top of the text: a page with a few
 * hundred thousand points ran the app out of its heap while saving (1.0.23).
 */
internal object PageJson {
    fun write(page: NotebookPage): String {
        var points = 0L
        page.strokes.forEach { points += it.points.size }
        // A point takes up to about 80 characters (79.4 measured with large infinite-canvas coordinates), so 96 leaves room: room for them all up front, because a buffer that grows asks for twice its size at once.
        val json = Json(StringBuilder((4_096L + points * 96L).coerceAtMost(200_000_000L).toInt()))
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
        return json.out.toString()
    }

    private fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default

    /** Stroke points rounded to 5 decimals, as [NotebookStorage] has always stored them. */
    private fun compact(value: Float): Double {
        val number = finite(value).toDouble()
        return if (kotlin.math.abs(number) < 1e9) Math.round(number * 100_000.0) / 100_000.0 else number
    }

    /** Just enough JSON writing for a page: no spaces, keys in the order written, numbers and strings spelled like org.json does. */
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
        /** Spelled by org.json itself, so a Float, Double, Int or Long reads the same as before; a NaN or infinite number throws like before. */
        fun number(value: Number) = apply { prefix(); out.append(JSONObject.numberToString(value)); comma = true }
        fun nullValue() = apply { prefix(); out.append("null"); comma = true }

        fun field(key: String, value: String) = name(key).string(value)
        fun field(key: String, value: Number) = name(key).number(value)
        fun field(key: String, value: Boolean) = apply { name(key); prefix(); out.append(if (value) "true" else "false"); comma = true }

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
                    else -> if (c.code <= 0x1F) out.append("\\u").append(String.format("%04x", c.code)) else out.append(c)
                }
            }
            out.append('"')
        }
    }
}
