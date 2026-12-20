package com.allient.folio

import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.pdfInkStroke
import com.allient.folio.reader.pdfInkAnchor
import com.allient.folio.reader.PdfInkStroke
import kotlin.test.assertNull
import com.allient.folio.InkPoint
import com.allient.folio.reader.PdfMarkRect
import com.allient.folio.reader.pdfAnchor
import com.allient.folio.reader.pdfAnchorRects
import kotlin.test.Test
import kotlin.test.assertEquals

class PdfAnchorsTest {
    @Test fun aMarkRoundTripsAndKeepsItsPage() {
        val rects = listOf(PdfMarkRect(72f, 712.5f, 180f, 690f), PdfMarkRect(72f, 680f, 90.25f, 660f))
        val anchor = pdfAnchor(4, rects)
        assertEquals(rects, pdfAnchorRects(anchor))
        assertEquals(4, com.allient.folio.reader.readerAnchorPage(anchor))
    }

    @Test fun aBookmarkAndForeignAnchorsHaveNoBoxes() {
        assertEquals("""{"page":2}""", pdfAnchor(2))
        for (anchor in listOf(pdfAnchor(2), """{"href":"ch1.xhtml"}""", "not json", """{"page":1,"rects":[[1]]}"""))
            assertEquals(emptyList(), pdfAnchorRects(anchor))
    }

    @Test fun anInkStrokeKeepsItsPointsWidthBrushAndTiming() {
        val stroke = PdfInkStroke(listOf(InkPoint(10.5f, 700f, .25f, 0), InkPoint(20f, 690.25f, 1f, 16)), 2.5f, .004f, "Highlighter")
        val anchor = pdfInkAnchor(3, stroke)
        val read = pdfInkStroke(anchor)!!
        assertEquals(stroke.points, read.points)
        assertEquals(2.5f, read.width)
        assertEquals(.004f, read.normalizedWidth)
        assertEquals("Highlighter", read.brush)
        assertEquals(3, ReaderAnnotation("a", "d", AnnotationKind.INK, anchor, createdAt = 0, updatedAt = 0).page)
        assertNull(pdfInkStroke("{\"page\":1}"))
    }
}
