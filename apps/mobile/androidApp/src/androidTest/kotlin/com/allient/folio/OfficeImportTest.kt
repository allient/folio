package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Word and PowerPoint files import as notebooks: the bundled renderer lays them out offline in a WebView,
 * prints them to a PDF, and each page or slide becomes a page picture.
 */
@RunWith(AndroidJUnit4::class)
class OfficeImportTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var files: NotebookFiles

    @Before
    fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        sandbox = File(target.cacheDir, "office-tests-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        }
        files = NotebookFiles(context)
    }

    @After
    fun tearDown() { sandbox.deleteRecursively() }

    @Test
    fun docxImportsOnePicturePerPageWithEditableText() {
        val docx = File(sandbox, "two-pages.docx").also { writeZip(it, docxParts()) }
        val pages = files.importOfficePages(Uri.fromFile(docx), OfficeRenderer.Kind.Docx)
        assertEquals(2, pages.size)
        assertEditableText(pages[0], "First page in Calibri", bold = true)
        assertEditableText(pages[1], "Second page", bold = true)
        assertTrue("temporary files are removed", context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("office-import-") || it.name.startsWith("pdf-import-") || it.name.startsWith("office-face-") })
    }

    @Test
    fun exactPictureImportKeepsTheTextInThePicture() {
        val docx = File(sandbox, "static.docx").also { writeZip(it, docxParts()) }
        val pages = files.importOfficePages(Uri.fromFile(docx), OfficeRenderer.Kind.Docx, editableText = false)
        assertEquals(2, pages.size)
        pages.forEachIndexed { index, page ->
            assertEquals("no text blocks", emptyList<InkText>(), page.texts)
            assertEquals("one layer, as a PDF page", listOf("ink"), page.layers.map { it.id })
            assertPagePicture(page, "docx-static-${index + 1}")
        }
    }

    @Test
    fun pptxImportsOnePicturePerSlide() {
        val pptx = File(sandbox, "two-slides.pptx").also { writeZip(it, pptxParts()) }
        val pages = files.importOfficePages(Uri.fromFile(pptx), OfficeRenderer.Kind.Pptx)
        assertEquals(2, pages.size)
        pages.forEachIndexed { index, page -> assertPagePicture(page, "pptx-slide-${index + 1}") }
        assertEditableText(pages[0], "First slide", bold = true)
        assertEditableText(pages[1], "Second slide", bold = true)
        // Widescreen slides make a notebook of wide pages that each slide fills.
        assertEquals(9f / 16f, pages.pageAspect, .01f)
        val picture = pages.first().images.single()
        assertEquals(1f, picture.width, .01f); assertEquals(1f, picture.height, .01f)
    }

    /** A paragraph holding only a space between two lines used to make the editable import fail (issue #18). */
    @Test
    fun aSpaceOnlyParagraphDoesNotStopAnEditableImport() {
        val title = "Hello</a:t></a:r></a:p><a:p><a:r><a:t xml:space=\"preserve\"> </a:t></a:r></a:p><a:p><a:r><a:t>World"
        val pptx = File(sandbox, "blank-line.pptx").also { writeZip(it, pptxParts(listOf(title, "Second slide"))) }
        val pages = files.importOfficePages(Uri.fromFile(pptx), OfficeRenderer.Kind.Pptx, editableText = true)
        val text = pages.first().texts.joinToString("\n") { it.text }
        assertTrue(text, "Hello" in text && "World" in text)
    }

    private fun pptx(name: String, size: String = """cx="12192000" cy="6858000""""): Uri {
        val parts = pptxParts().toMutableMap()
        parts["ppt/presentation.xml"] = parts.getValue("ppt/presentation.xml").replace("""<p:sldSz cx="12192000" cy="6858000"/>""", "<p:sldSz $size/>")
        return Uri.fromFile(File(sandbox, name).also { writeZip(it, parts) })
    }

    @Test
    fun aSlideDecksOwnOrientationIsReadForTheImportChoice() {
        assertEquals(true, files.pptxIsLandscape(pptx("wide.pptx")))
        assertEquals(false, files.pptxIsLandscape(pptx("tall.pptx", """cx="6858000" cy="9144000"""")))
        assertEquals(false, files.pptxIsLandscape(pptx("square.pptx", """cy="6858000" cx="6858000"""")))
        assertEquals(null, files.pptxIsLandscape(Uri.fromFile(File(sandbox, "broken.pptx").apply { writeText("not a zip") })))
        assertTrue("temporary files are removed", context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("office-") })
    }

    /** Issue #18: portrait keeps the normal notebook page, with the slide across it and room to write. */
    @Test
    fun aLandscapeDeckImportedAsPortraitGetsNormalPages() {
        for (editable in listOf(false, true)) {
            val pages = files.importOfficePages(pptx("deck-$editable.pptx"), OfficeRenderer.Kind.Pptx, editableText = editable, landscape = false)
            assertEquals(2, pages.size)
            assertEquals(0f, pages.pageAspect, 0f)
            val picture = pages.first().images.single()
            assertEquals(1f, picture.width, .01f)
            assertEquals(1200f * 9f / 16f / 1920f, picture.height, .01f)
            assertEquals((1f - picture.height) / 2f, picture.y, .01f)
            if (editable) pages.first().texts.forEach { assertTrue("text stays on the slide: ${it.y}", it.y in picture.y..picture.y + picture.height) }
            if (editable) assertEditableText(pages.first(), "First slide", bold = true)
        }
    }

    @Test
    fun aLandscapeChoiceMakesWidePagesEvenForAPortraitDeck() {
        val tall = pptx("tall-to-wide.pptx", """cx="6858000" cy="9144000"""")
        val pages = files.importOfficePages(tall, OfficeRenderer.Kind.Pptx, editableText = false, landscape = true)
        assertEquals(.75f, pages.pageAspect, .01f)
        val picture = pages.first().images.single()
        assertEquals(1f, picture.height, .01f)
        assertTrue(picture.width < .6f)
        val own = files.importOfficePages(pptx("deck-wide.pptx"), OfficeRenderer.Kind.Pptx, editableText = false, landscape = true)
        assertEquals(9f / 16f, own.pageAspect, .01f)
    }

    @Test
    fun rendererMakesNoNetworkRequest() {
        for ((kind, parts) in listOf(OfficeRenderer.Kind.Docx to docxParts(), OfficeRenderer.Kind.Pptx to pptxParts())) {
            val source = File(sandbox, "doc.${kind.extension}").also { writeZip(it, parts) }
            val pdf = File(sandbox, "out-${kind.extension}.pdf")
            val renderer = OfficeRenderer(context)
            renderer.renderToPdf(source, kind, pdf)
            assertTrue(pdf.length() > 0)
            assertEquals("blocked requests: ${renderer.blockedRequests}", emptyList<String>(), renderer.blockedRequests)
        }
    }

    @Test
    fun hindiSlidesGetADevanagariFontAndStayOffline() {
        val pptx = File(sandbox, "hindi.pptx").also { writeZip(it, pptxParts(listOf("कुटजः कूटजः कीटो वत्सको", "इन्द्रयवं त्रिदोषघ्नं"))) }
        val fonts = OfficeFonts(context).forDocument(pptx)
        assertTrue("fonts: ${fonts.map { it.origin }}", fonts.any { it.family == "Noto Sans Devanagari" && it.weight == 400 })
        fonts.forEach { font -> font.open().use { assertTrue("${font.origin} is a font file", isFontFile(it.readNBytes(4))) } }
        val pdf = File(sandbox, "hindi.pdf")
        val renderer = OfficeRenderer(context)
        renderer.renderToPdf(pptx, OfficeRenderer.Kind.Pptx, pdf)
        assertTrue(pdf.length() > 0)
        assertEquals("blocked requests: ${renderer.blockedRequests}", emptyList<String>(), renderer.blockedRequests)
    }

    @Test
    fun latinDocumentsNeedNoExtraFonts() {
        val docx = File(sandbox, "latin.docx").also { writeZip(it, docxParts()) }
        assertEquals(emptyList<OfficeFonts.Font>(), OfficeFonts(context).forDocument(docx))
    }

    @Test
    fun latinAndHindiDocumentsAskForNoDownload() {
        val docx = File(sandbox, "latin-ask.docx").also { writeZip(it, docxParts()) }
        assertEquals(emptySet<WritingSystem>(), OfficeFonts(context).downloadsNeeded(docx))
        // Devanagari has Folio's bundled backup, so Hindi never asks.
        val pptx = File(sandbox, "hindi-ask.pptx").also { writeZip(it, pptxParts(listOf("कुटजः कूटजः कीटो वत्सको", "इन्द्रयवं"))) }
        assertEquals(emptySet<WritingSystem>(), OfficeFonts(context).downloadsNeeded(pptx))
    }

    @Test
    fun scriptWithoutAnyFontAsksForADownload() {
        // A phone without Noto fonts: Tibetan has no font unless downloaded, Devanagari keeps the bundled backup.
        val noPhoneFonts = File(sandbox, "no-system-fonts").apply { mkdirs() }
        val fonts = OfficeFonts(context, noPhoneFonts)
        val pptx = File(sandbox, "tibetan.pptx").also { writeZip(it, pptxParts(listOf("བཀྲ་ཤིས་བདེ་ལེགས།", "नमस्ते"))) }
        assertEquals(setOf(WritingSystem.Tibetan), fonts.downloadsNeeded(pptx))
        // Without consent nothing is downloaded: Tibetan gets no font, Devanagari the bundled one.
        val chosen = fonts.forDocument(pptx)
        assertTrue("fonts: ${chosen.map { it.origin }}", chosen.none { it.family == WritingSystem.Tibetan.notoFamily })
        assertTrue("fonts: ${chosen.map { it.origin }}", chosen.any { it.origin.startsWith("bundled:") })
    }

    @Test
    fun missingFontDownloadsFromGoogleFonts() {
        // Needs Google Play services and a network connection (or a font Play services already cached).
        val fonts = OfficeFonts(context).downloadedFonts(WritingSystem.Devanagari)
        org.junit.Assume.assumeTrue("font provider unavailable", fonts.isNotEmpty())
        assertTrue(fonts.all { it.family == "Noto Sans Devanagari" && it.origin.startsWith("downloaded:") })
        fonts.forEach { font -> font.open().use { assertTrue("${font.origin} is a font file", isFontFile(it.readNBytes(4))) } }
    }

    private fun isFontFile(head: ByteArray) =
        head.contentEquals(byteArrayOf(0, 1, 0, 0)) || String(head, Charsets.ISO_8859_1) in setOf("OTTO", "true", "ttcf")

    @Test
    fun damagedFileIsAUserError() {
        val broken = File(sandbox, "broken.docx").apply { writeText("not a zip") }
        val error = runCatching { files.importOfficePages(Uri.fromFile(broken), OfficeRenderer.Kind.Docx) }.exceptionOrNull()
        assertTrue("$error", error is UserInputException && error.messageRes == R.string.error_office_unreadable)
    }

    /**
     * The page's text is an editable block over the design picture: the picture sits on the locked "Page" layer, the
     * block on the "Text" layer inside the picture, drawn with the document's font file (Carlito for Calibri).
     */
    private fun assertEditableText(page: NotebookPage, text: String, bold: Boolean) {
        assertEquals(listOf(NotebookFiles.OFFICE_PAGE_LAYER, NotebookFiles.OFFICE_TEXT_LAYER, "ink"), page.layers.map { it.id })
        assertTrue("the design layer is locked", page.layers.first().locked)
        val picture = page.images.single()
        assertEquals(NotebookFiles.OFFICE_PAGE_LAYER, picture.layerId)
        val block = page.texts.singleOrNull { it.text == text } ?: error("no block \"$text\" in ${page.texts.map { it.text }}")
        assertEquals(NotebookFiles.OFFICE_TEXT_LAYER, block.layerId)
        assertEquals(bold, block.bold)
        assertTrue("block inside the picture: ${block.x},${block.y}", block.x in picture.x..(picture.x + picture.width) && block.y in picture.y..(picture.y + picture.height))
        assertTrue("block has a size: ${block.size}", block.size > 4f)
        val font = File(block.fontFiles.firstOrNull() ?: error("block has no font file"))
        assertTrue("font file stored in media: $font", font.isFile && font.parentFile == File(context.filesDir, "media") && font.name.startsWith("font-"))
        assertTrue("font file is a font", isFontFile(font.inputStream().use { it.readNBytes(4) }))
    }

    private fun assertPagePicture(page: NotebookPage, name: String) {
        val image = page.images.single()
        val bitmap = requireNotNull(BitmapFactory.decodeFile(image.path)) { "page picture is missing" }
        try {
            var ink = 0
            for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
                val pixel = bitmap.getPixel(x, y)
                if (Color.red(pixel) < 200 || Color.green(pixel) < 200 || Color.blue(pixel) < 200) ink++
            }
            assertTrue("$name has content ($ink dark samples)", ink > 20)
            // Kept for a visual check: adb shell run-as com.allient.folio.dev ls cache/office-test-output
            val output = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "office-test-output").apply { mkdirs() }
            File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { bitmap.recycle() }
    }

    private fun writeZip(target: File, parts: Map<String, String>) {
        ZipOutputStream(target.outputStream()).use { zip ->
            parts.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }

    private fun docxParts(): Map<String, String> {
        fun paragraph(text: String, pageBreakBefore: Boolean = false) =
            """<w:p>${if (pageBreakBefore) "<w:pPr><w:pageBreakBefore/></w:pPr>" else ""}<w:r><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri"/><w:b/><w:sz w:val="96"/></w:rPr><w:t>$text</w:t></w:r></w:p>"""
        return linkedMapOf(
            "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""",
            "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""",
            "word/document.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""" +
                paragraph("First page in Calibri") + paragraph("Second page", pageBreakBefore = true) +
                """<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>""",
        )
    }

    private fun pptxParts(titles: List<String> = listOf("First slide", "Second slide")): Map<String, String> {
        val ns = """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main""""
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        fun rels(vararg items: Pair<String, String>) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            items.mapIndexed { i, (type, target) -> """<Relationship Id="rId${i + 1}" Type="$rel/$type" Target="$target"/>""" }.joinToString("") + "</Relationships>"
        fun slide(title: String, color: String) = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><p:sld $ns><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>""" +
            """<p:sp><p:nvSpPr><p:cNvPr id="2" name="Box"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="914400" y="914400"/><a:ext cx="4572000" cy="2286000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:solidFill><a:srgbClr val="$color"/></a:solidFill></p:spPr></p:sp>""" +
            """<p:sp><p:nvSpPr><p:cNvPr id="3" name="Title"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="914400" y="3657600"/><a:ext cx="9144000" cy="1371600"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="4800" b="1"><a:solidFill><a:srgbClr val="1E2B28"/></a:solidFill><a:latin typeface="Calibri"/></a:rPr><a:t>$title</a:t></a:r></a:p></p:txBody></p:sp>""" +
            """</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"""
        val emptyTree = """<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>"""
        val theme = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Office"><a:themeElements><a:clrScheme name="Office">""" +
            """<a:dk1><a:srgbClr val="000000"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="44546A"/></a:dk2><a:lt2><a:srgbClr val="E7E6E6"/></a:lt2>""" +
            """<a:accent1><a:srgbClr val="4472C4"/></a:accent1><a:accent2><a:srgbClr val="ED7D31"/></a:accent2><a:accent3><a:srgbClr val="A5A5A5"/></a:accent3><a:accent4><a:srgbClr val="FFC000"/></a:accent4><a:accent5><a:srgbClr val="5B9BD5"/></a:accent5><a:accent6><a:srgbClr val="70AD47"/></a:accent6>""" +
            """<a:hlink><a:srgbClr val="0563C1"/></a:hlink><a:folHlink><a:srgbClr val="954F72"/></a:folHlink></a:clrScheme>""" +
            """<a:fontScheme name="Office"><a:majorFont><a:latin typeface="Calibri Light"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont></a:fontScheme>""" +
            """<a:fmtScheme name="Office"><a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>""" +
            """<a:lnStyleLst><a:ln w="6350"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln><a:ln w="12700"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln><a:ln w="19050"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>""" +
            """<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>""" +
            """<a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"""
        return linkedMapOf(
            "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""" +
                """<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""" +
                """<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""" +
                """<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""" +
                """<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""" +
                """<Override PartName="/ppt/slides/slide1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""" +
                """<Override PartName="/ppt/slides/slide2.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/></Types>""",
            "_rels/.rels" to rels("officeDocument" to "ppt/presentation.xml"),
            "ppt/presentation.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><p:presentation $ns><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId3"/></p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to rels("slideMaster" to "slideMasters/slideMaster1.xml", "slide" to "slides/slide1.xml", "slide" to "slides/slide2.xml", "theme" to "theme/theme1.xml"),
            "ppt/slideMasters/slideMaster1.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><p:sldMaster $ns>$emptyTree<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>""",
            "ppt/slideMasters/_rels/slideMaster1.xml.rels" to rels("slideLayout" to "../slideLayouts/slideLayout1.xml", "theme" to "../theme/theme1.xml"),
            "ppt/slideLayouts/slideLayout1.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><p:sldLayout $ns type="blank">$emptyTree<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>""",
            "ppt/slideLayouts/_rels/slideLayout1.xml.rels" to rels("slideMaster" to "../slideMasters/slideMaster1.xml"),
            "ppt/theme/theme1.xml" to theme,
            "ppt/slides/slide1.xml" to slide(titles[0], "2F7A68"),
            "ppt/slides/_rels/slide1.xml.rels" to rels("slideLayout" to "../slideLayouts/slideLayout1.xml"),
            "ppt/slides/slide2.xml" to slide(titles[1], "ED7D31"),
            "ppt/slides/_rels/slide2.xml.rels" to rels("slideLayout" to "../slideLayouts/slideLayout1.xml"),
        )
    }
}
