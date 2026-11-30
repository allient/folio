package com.allient.folio

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Fixtures: `textutil.doc` written by macOS textutil, `powerpoint.ppt` saved by PowerPoint as 97–2003. */
class LegacyOfficeTest {
    private fun fixture(name: String) = File("src/androidHostTest/fixtures/$name").readBytes()

    @Test
    fun wordDocumentGivesItsParagraphs() {
        assertEquals(
            listOf("Folio legacy title", "First paragraph with café and naïve “quotes”.", "Second paragraph."),
            legacyWordParagraphs(fixture("textutil.doc")),
        )
    }

    @Test
    fun powerPointGivesEachSlideInOrder() {
        assertEquals(
            listOf(listOf("Folio slide one", "Subtitle with café"), listOf("Second slide", "Bullet one", "Bullet two")),
            legacyPowerPointSlides(fixture("powerpoint.ppt")),
        )
    }

    @Test
    fun wordFieldsKeepOnlyTheirResult() {
        val raw = "Page \u0013 PAGE \u00143\u0015 of \u0013NUMPAGES \u0013 nested \u0014x\u0015\u00149\u0015\rNext\u000Bline\u0007cell"
        assertEquals(listOf("Page 3 of 9", "Next", "line", "cell"), wordParagraphs(raw))
    }

    @Test
    fun nonOfficeFilesAreRejected() {
        val error = assertFailsWith<LegacyOfficeException> { legacyWordParagraphs("not a document".encodeToByteArray() + ByteArray(600)) }
        assertEquals(LegacyOfficeException.Reason.NotOffice, error.reason)
        assertFailsWith<LegacyOfficeException> { legacyPowerPointSlides(fixture("textutil.doc")) }
        assertFailsWith<LegacyOfficeException> { legacyWordParagraphs(fixture("powerpoint.ppt")) }
    }

    @Test
    fun truncatedFilesFailCleanly() {
        val word = fixture("textutil.doc")
        for (length in listOf(512, 1024, 4096, word.size / 2)) {
            assertFailsWith<LegacyOfficeException> { legacyWordParagraphs(word.copyOf(length)) }
        }
    }
}
