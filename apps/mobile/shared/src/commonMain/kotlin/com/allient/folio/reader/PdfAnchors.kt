package com.allient.folio.reader

import com.allient.folio.JArray
import com.allient.folio.NotebookJsonReader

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
