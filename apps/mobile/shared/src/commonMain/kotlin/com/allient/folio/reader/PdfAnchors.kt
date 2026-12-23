package com.allient.folio.reader

import com.allient.folio.InkPoint
import com.allient.folio.JArray
import com.allient.folio.JsonWriter
import com.allient.folio.NotebookJsonReader
import kotlin.math.roundToInt

/** A box of a text mark in PDF page space (origin at the bottom left, so [top] is the larger value). */
data class PdfMarkRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The anchor of a PDF page or of marked text on it, in the shape Android writes. */
fun pdfAnchor(page: Int, rects: List<PdfMarkRect> = emptyList()): String =
    if (rects.isEmpty()) """{"page":$page}"""
    else """{"page":$page,"rects":[${rects.joinToString(",") { "[${it.left},${it.top},${it.right},${it.bottom}]" }}]}"""

/** The marked boxes of a PDF anchor; empty for bookmarks, ink, EPUB anchors and anything unreadable. */
fun pdfAnchorRects(anchor: String): List<PdfMarkRect> = try {
    val rects = NotebookJsonReader().metadata(anchor).opt("rects") as? JArray
    if (rects == null) emptyList() else List(rects.length) { index ->
        val r = checkNotNull(rects.optArray(index)?.takeIf { it.length == 4 })
        PdfMarkRect(r.optDouble(0).toFloat(), r.optDouble(1).toFloat(), r.optDouble(2).toFloat(), r.optDouble(3).toFloat())
    }
} catch (_: Exception) {
    emptyList()
}

/**
 * A pen stroke on a PDF page: points in PDF page space (origin bottom left), its width in points and as a fraction of
 * the page's width. [brush] is the notebook pen it was drawn with; empty for the plain lines of early versions.
 */
class PdfInkStroke(val points: List<InkPoint>, val width: Float, val normalizedWidth: Float, val brush: String)

/** The anchor of an ink annotation, the fields Android's reader writes (`ReaderInkStroke.kt`). */
fun pdfInkAnchor(page: Int, stroke: PdfInkStroke): String {
    val json = JsonWriter(StringBuilder()).beginObject().field("page", page).name("points").beginArray()
    stroke.points.forEach { json.raw("[${finite(it.x)},${finite(it.y)}]") }
    json.endArray().field("width", finite(stroke.width).toDouble()).field("normalizedWidth", finite(stroke.normalizedWidth).toDouble())
        .field("brush", stroke.brush).field("engine", "jetpack-ink-v5").field("variant", "")
        .field("texture", .65).field("grain", 1).field("angle", 0).field("sensitivity", .5).name("pressures").beginArray()
    stroke.points.forEach { json.raw(((finite(it.pressure).coerceIn(0f, 1f) * 1000).roundToInt() / 1000.0).toString()) }
    json.endArray().name("times").beginArray()
    stroke.points.forEach { json.raw(it.elapsedMillis.toString()) }
    return json.endArray().endObject().out.toString()
}

fun pdfInkStroke(anchor: String): PdfInkStroke? {
    val json = NotebookJsonReader().metadata(anchor)
    val points = json.opt("points") as? JArray ?: return null
    val pressures = json.opt("pressures") as? JArray
    val times = json.opt("times") as? JArray
    return PdfInkStroke(
        List(points.length) { index ->
            val point = points.get(index) as JArray
            InkPoint(point.optDouble(0, 0.0).toFloat(), point.optDouble(1, 0.0).toFloat(),
                if (pressures != null && index < pressures.length) pressures.optDouble(index, 1.0).toFloat() else 1f,
                if (times != null && times.length == points.length) times.optDouble(index, 0.0).toLong() else index.toLong())
        },
        json.optDouble("width", 2.0).toFloat(), json.optDouble("normalizedWidth", .003).toFloat(), json.optString("brush"),
    )
}

private fun finite(value: Float) = if (value.isFinite()) value else 0f
