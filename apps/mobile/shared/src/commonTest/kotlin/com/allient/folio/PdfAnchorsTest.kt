package com.allient.folio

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
}
