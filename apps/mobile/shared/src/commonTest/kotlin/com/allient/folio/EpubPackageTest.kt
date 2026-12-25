package com.allient.folio

import com.allient.folio.reader.epubLocator
import com.allient.folio.reader.epubOpfPath
import com.allient.folio.reader.epubPackage
import com.allient.folio.reader.epubPath
import com.allient.folio.reader.epubPosition
import com.allient.folio.reader.epubTitles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EpubPackageTest {
    private val opf = """<package><manifest>
        <item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>
        <item id="one" href="Text/one%20a.xhtml" media-type="application/xhtml+xml"/>
        <item href='Text/two.xhtml' id='two' media-type='application/xhtml+xml'/>
        </manifest><spine><itemref idref="one"/><itemref idref="two"/><itemref idref="gone"/></spine></package>"""

    @Test fun readsTheReadingOrderRelativeToThePackageFile() {
        assertEquals("OEBPS/content.opf", epubOpfPath("""<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""))
        val book = epubPackage("OEBPS/content.opf", opf)
        assertEquals(listOf("OEBPS/Text/one a.xhtml", "OEBPS/Text/two.xhtml"), book.chapters)
        assertEquals("OEBPS/nav.xhtml", book.contents)
    }

    @Test fun linksNeverLeaveTheBook() {
        assertEquals("etc/passwd", epubPath("OEBPS/", "../../../etc/passwd"))
        assertEquals("OEBPS/é.xhtml", epubPath("OEBPS/", "%C3%A9.xhtml#part"))
    }

    @Test fun takesChapterTitlesFromANavOrAnNcx() {
        val nav = """<nav><a href="Text/one%20a.xhtml">The <b>first</b></a><a href="Text/one%20a.xhtml#b">Later</a></nav>"""
        assertEquals(mapOf("OEBPS/Text/one a.xhtml" to "The first"), epubTitles("OEBPS/nav.xhtml", nav))
        val ncx = """<navPoint><navLabel><text>Two</text></navLabel> <content src="Text/two.xhtml"/></navPoint>"""
        assertEquals(mapOf("OEBPS/Text/two.xhtml" to "Two"), epubTitles("OEBPS/toc.ncx", ncx))
    }

    @Test fun theLocatorKeepsThePlaceInTheShapeReadiumReads() {
        val position = epubPosition(epubLocator("OEBPS/Text/two.xhtml", .25, .6))!!
        assertEquals("OEBPS/Text/two.xhtml", position.href)
        assertEquals(.25, position.progression)
        assertNull(epubPosition("{\"page\":2}"))
    }
}
