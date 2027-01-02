package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.graphics.PointF
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.*
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ReaderTest {
    private lateinit var directory:File
    private lateinit var context:Context
    @Before fun setup() {
        val real=InstrumentationRegistry.getInstrumentation().targetContext
        directory=File(real.cacheDir,"reader-test-${UUID.randomUUID()}").apply{mkdirs()}
        context=object:ContextWrapper(real){
            override fun getApplicationContext():Context=this
            override fun getFilesDir()=File(directory,"files").apply{mkdirs()}
            override fun getDatabasePath(name:String)=File(directory,"db/$name").apply{parentFile!!.mkdirs()}
            override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?):SQLiteDatabase=SQLiteDatabase.openDatabase(getDatabasePath(name).path,factory,SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?,errorHandler:DatabaseErrorHandler?):SQLiteDatabase=SQLiteDatabase.openDatabase(getDatabasePath(name).path,factory,SQLiteDatabase.CREATE_IF_NECESSARY,errorHandler)
        }
        PDFBoxResourceLoader.init(context)
    }
    @After fun cleanup(){directory.deleteRecursively()}
    private fun pdf():File=File(directory,"source.pdf").also { file->
        PDDocument().use{doc->
            repeat(2){index->val page=PDPage();doc.addPage(page)
                PDPageContentStream(doc,page).use{stream->stream.beginText();stream.setFont(PDType1Font.HELVETICA,20f);stream.newLineAtOffset(40f,700f);stream.showText("Reading with Knotes page ${index+1}");stream.endText()}
            };doc.save(file)
        }
    }
    private fun annotation(document:ReaderDocument,anchor:String)=ReaderAnnotation(UUID.randomUUID().toString(),document.id,AnnotationKind.HIGHLIGHT,anchor,"Reading with Knotes","Remember this",createdAt=123L)
    @Test fun originalPdfIsPreservedAndImportsAreDeduplicated()=runBlocking {
        val original=pdf();val bytes=original.readBytes()
        ReaderStore(context).use{store->
            val imported=store.importDocument(Uri.fromFile(original))
            assertEquals(2,imported.pageCount);assertEquals("pdf",imported.format)
            assertArrayEquals(bytes,File(imported.path).readBytes())
            assertEquals(imported.id,store.importDocument(Uri.fromFile(original)).id)
            assertEquals(1,store.documents().size)
        }
    }
    @Test fun pdfContentsPreservesChapterTitlesChildrenAndDestinations() {
        val file = pdf()
        PDDocument.load(file).use { document ->
            val outline = com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline()
            val chapter = com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                title = "Introduction"; setDestination(document.getPage(0))
            }
            chapter.addLast(com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem().apply {
                title = "Getting started"; setDestination(document.getPage(1))
            })
            outline.addLast(chapter); document.documentCatalog.documentOutline = outline
            document.save(File(directory, "outlined.pdf"))
        }
        PdfReaderSession(File(directory, "outlined.pdf")).use { session ->
            val chapter = session.contents().single()
            assertEquals("Introduction", chapter.title); assertEquals(0, chapter.pageIndex)
            assertEquals("Getting started", chapter.children.single().title); assertEquals(1, chapter.children.single().pageIndex)
        }
        PdfReaderSession(file).use { assertTrue(it.contents().isEmpty()) }
    }
    @Test fun pdfTextSelectionAndAnnotationsSurviveReadingPositionUpdates()=runBlocking {
        val doc=ReaderStore(context).use{it.importDocument(Uri.fromFile(pdf()))}
        val selection=PdfReaderSession(File(doc.path)).use{session->
            assertEquals(1,session.searchPage(0,"Knotes").size)
            assertTrue(session.textLines(0).any { it.selection.text.contains("Knotes") })
            assertTrue(session.searchPage(0,"not present").isEmpty())
            session.select(0,PointF(.08f,.11f),PointF(.35f,.11f))!!
        }
        assertTrue(selection.text.isNotBlank())
        ReaderStore(context).use{store->
            store.saveAnnotation(annotation(doc,selection.anchor))
            store.updatePosition(doc.id,"{\"page\":1}",1.0)
        }
        ReaderStore(context).use{store->
            assertEquals("Remember this",store.annotations(doc.id).single().note)
            assertEquals(1.0,store.document(doc.id)!!.progress,0.001)
            store.deleteDocument(doc.id);assertTrue(store.annotations(doc.id).isEmpty())
        }
    }
    /** The pages lie under two nodes, one of which gives its pages their size and turns them. */
    @Test fun theExportedPdfHasThePagesInThePersonsOrder() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        fun name(of: String) = com.tom_roush.pdfbox.cos.COSName.getPDFName(of)
        val source = File(directory, "nested.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { book ->
            repeat(4) { number ->
                val page = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(300f, 400f)); book.addPage(page)
                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(book, page).use { it.beginText(); it.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 20f); it.newLineAtOffset(40f, 300f); it.showText("File$number"); it.endText() }
            }
            val root = book.pages.cosObject; val sheets = (0..3).map { book.getPage(it).cosObject }
            val node = com.tom_roush.pdfbox.cos.COSDictionary().apply {
                setItem(name("Type"), name("Pages")); setItem(name("Parent"), root); setInt(name("Count"), 2); setInt(name("Rotate"), 90)
                setItem(name("MediaBox"), com.tom_roush.pdfbox.pdmodel.common.PDRectangle(500f, 700f).cosArray)
                setItem(name("Kids"), com.tom_roush.pdfbox.cos.COSArray().apply { add(sheets[2]); add(sheets[3]) })
            }
            sheets.drop(2).forEach { it.setItem(name("Parent"), node); it.removeItem(name("MediaBox")) }
            root.setItem(name("Kids"), com.tom_roush.pdfbox.cos.COSArray().apply { add(sheets[0]); add(sheets[1]); add(node) })
            book.save(source)
        }
        val bytes = source.readBytes()
        val doc = ReaderDocument("ordered", "Ordered", format = "pdf", path = source.path, contentHash = "ordered", pageCount = 4, pageOrder = listOf(2, 0, 3, 1))
        val output = ReaderExport.annotatedPdf(context, doc, listOf(ReaderAnnotation("n", doc.id, AnnotationKind.NOTE, "{\"page\":3}", "", "on the last", 0xFFFFD85A.toInt(), 1)), File(directory, "ordered.pdf"))
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(output).use { book ->
            assertEquals(4, book.numberOfPages)
            val words = (1..4).map { place -> com.tom_roush.pdfbox.text.PDFTextStripper().apply { startPage = place; endPage = place }.getText(book).filterNot(Char::isWhitespace) }
            assertEquals(listOf("File2", "File0", "File3", "File1"), words)
            assertEquals(listOf(90, 0, 90, 0), (0..3).map { book.getPage(it).rotation })
            assertEquals(listOf(500f, 300f, 500f, 300f), (0..3).map { book.getPage(it).mediaBox.width })
            assertEquals(listOf(0, 0, 1, 0), (0..3).map { book.getPage(it).annotations.size })
        }
        PdfReaderSession(output).use { assertEquals(4, it.pageCount) }
        assertTrue("The book itself is untouched", bytes.contentEquals(source.readBytes()))
    }

    @Test fun annotatedPdfRetainsTextAndStandardEditableHighlights()=runBlocking {
        val source=pdf();val original=source.readBytes()
        ReaderStore(context).use{store->
            val doc=store.importDocument(Uri.fromFile(source))
            val anchor=PdfReaderSession(File(doc.path)).use{it.searchPage(0,"Knotes").single().anchor}
            val output=ReaderExport.annotatedPdf(context,doc,listOf(annotation(doc,anchor)),File(directory,"annotated.pdf"))
            PDDocument.load(output).use{exported->
                assertEquals("Highlight",exported.getPage(0).annotations.single().subtype)
                assertEquals("Remember this",exported.getPage(0).annotations.single().contents)
                assertTrue(com.tom_roush.pdfbox.text.PDFTextStripper().getText(exported).contains("Knotes"))
            }
            assertArrayEquals(original,source.readBytes());assertArrayEquals(original,File(doc.path).readBytes())
        }
    }
    @Test fun exportedInkKeepsItsShapeWithAFractionOfThePoints() = runBlocking {
        val source = pdf()
        val doc = ReaderStore(context).use { it.importDocument(Uri.fromFile(source)) }
        // 3,000 pen samples: along a flat line with a tiny wobble, then straight up. Only the ends and the corner shape it.
        val points = org.json.JSONArray()
        for (i in 0 until 2000) points.put(org.json.JSONArray().put(50.0 + i * .125).put(100.0 + if (i % 2 == 0) .04 else -.04))
        for (i in 0 until 1000) points.put(org.json.JSONArray().put(300.0).put(100.0 + i * .2))
        val anchor = JSONObject().put("page", 0).put("width", 2.0).put("points", points).toString()
        val ink = ReaderAnnotation("ink-1", doc.id, AnnotationKind.INK, anchor, color = 0xFF2F7A68.toInt(), createdAt = 1L)
        val output = ReaderExport.annotatedPdf(context, doc, listOf(ink), File(directory, "ink.pdf"))
        PDDocument.load(output).use { exported ->
            val exportedInk = exported.getPage(0).annotations.single() as com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
            assertEquals("Ink", exportedInk.subtype)
            val stroke = exportedInk.inkList.single()
            assertTrue("3,000 samples became ${stroke.size / 2} points", stroke.size / 2 in 3..6)
            assertEquals(50f, stroke[0], .01f); assertEquals(100f, stroke[1], .1f)
            assertEquals(300f, stroke[stroke.size - 2], .01f); assertEquals(299.8f, stroke[stroke.size - 1], .01f)
            assertTrue("the corner at (300, 100) is kept", (0 until stroke.size / 2).any { kotlin.math.abs(stroke[it * 2] - 300f) < .2f && kotlin.math.abs(stroke[it * 2 + 1] - 100f) < .2f })
            assertTrue("the stroke has an appearance, so every viewer draws it", exportedInk.normalAppearanceStream != null)
        }
        // And it is really drawn: the page, rendered by the reader's own engine at one pixel per PDF point, is green on the line and white away from it.
        val pageHeight = PDDocument.load(output).use { it.getPage(0).mediaBox.height.toInt() }
        PdfReaderSession(output).use { session ->
            val bitmap = session.render(0, 612)
            assertEquals(pageHeight, bitmap.height)
            fun inked(x: Int, y: Int) = (-3..3).any { dy -> (-3..3).any { dx -> bitmap.getPixel(x + dx, pageHeight - y + dy).let { c -> android.graphics.Color.green(c) > android.graphics.Color.red(c) + 40 } } }
            assertTrue("the flat part is drawn", inked(175, 100))
            assertTrue("the rising part is drawn", inked(300, 200))
            assertTrue("nothing is drawn away from the stroke", !inked(100, 400))
        }
    }
    @Test fun aBookWithAHugeAmountOfInkExportsWithoutRunningOutOfMemory() = runBlocking {
        val source = pdf()
        val doc = ReaderStore(context).use { it.importDocument(Uri.fromFile(source)) }
        // 3,000 strokes of 600 pen samples (1.8 million points): smooth handwriting read at the digitizer's pixel grid (~0.4 pt).
        // Before ink was thinned and drawn into the shared stream, this ran the app out of its 512 MB.
        val random = java.util.Random(42)
        val strokes = (0 until 3000).map { n ->
            val anchor = StringBuilder("{\"page\":0,\"width\":2.0,\"points\":[")
            for (i in 0 until 600) {
                val x = Math.round((50.0 + i * .4) / .4) * .4
                val y = Math.round((100.0 + (n % 40) * 12 + 30 * Math.sin(i * .05) + random.nextGaussian() * .05) / .4) * .4
                if (i > 0) anchor.append(',')
                anchor.append('[').append(x).append(',').append(y).append(']')
            }
            ReaderAnnotation("stress-$n", doc.id, AnnotationKind.INK, anchor.append("]}").toString(), color = 0xFF2F7A68.toInt(), createdAt = n.toLong())
        }
        val output = ReaderExport.annotatedPdf(context, doc, strokes, File(directory, "stress.pdf"))
        PDDocument.load(output).use { exported -> assertEquals(3000, exported.getPage(0).annotations.count { it.subtype == "Ink" }) }
    }
    @Test fun underlineStylesSurviveReopeningAndExportAsEditableAnnotations() = runBlocking {
        val source = pdf()
        val original = source.readBytes()
        val doc = ReaderStore(context).use { it.importDocument(Uri.fromFile(source)) }
        val anchor = PdfReaderSession(File(doc.path)).use { it.searchPage(0, "Knotes").single().anchor }
        val styles = listOf("solid", "dashed", "wavy")
        ReaderStore(context).use { store ->
            styles.forEachIndexed { index, style ->
                store.saveAnnotation(ReaderAnnotation(
                    id = "underline-$style", documentId = doc.id, kind = AnnotationKind.UNDERLINE,
                    anchor = JSONObject(anchor).put("underlineStyle", style).toString(),
                    quote = "Knotes", color = 0xFF2F7A68.toInt(), createdAt = index.toLong(),
                ))
            }
        }
        ReaderStore(context).use { store ->
            val saved = store.annotations(doc.id)
            assertEquals(styles, saved.map { JSONObject(it.anchor).getString("underlineStyle") })
            val output = ReaderExport.annotatedPdf(context, doc, saved, File(directory, "underlines.pdf"))
            PDDocument.load(output).use { exported ->
                val annotations = exported.getPage(0).annotations
                assertEquals(listOf("Underline", "Underline", "Squiggly"), annotations.map { it.subtype })
                assertTrue(annotations.all { it.normalAppearanceStream != null })
                val dashed = annotations[1] as com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
                assertEquals("D", dashed.borderStyle.style)
                assertTrue(com.tom_roush.pdfbox.text.PDFTextStripper().getText(exported).contains("Knotes"))
            }
            assertArrayEquals(original, File(doc.path).readBytes())
            saved.forEach { store.deleteAnnotation(it.id) }
            assertTrue(store.annotations(doc.id).isEmpty())
        }
    }

    @Test fun libraryBackupRestoresReaderReferencesWithoutBookBytesAndReconnectsOnReimport()=runBlocking {
        val source=pdf()
        val originalFolderId=UUID.randomUUID().toString()
        ReaderStore(context).use{store->
            val doc=store.importDocument(Uri.fromFile(source),originalFolderId)
            val anchor=PdfReaderSession(File(doc.path)).use{it.searchPage(0,"Knotes").single().anchor}
            store.saveAnnotation(annotation(doc,anchor));store.updatePosition(doc.id,"{\"page\":1}",.9)
            val order=(0 until doc.pageCount).reversed().toList();assertTrue(order.size>1)
            store.saveDocument(store.document(doc.id)!!.copy(pageOrder=order))
            val backup=NotebookFiles(context).exportLibraryBackup(emptyList(),com.allient.folio.home.LibrarySettings(folders=listOf(com.allient.folio.home.NoteFolder(originalFolderId,"Research","lavender","papers"))))
            java.util.zip.ZipFile(backup).use { zip -> assertFalse(zip.entries().asSequence().any { it.name.startsWith("assets/") }) }
            store.deleteDocument(doc.id)
            val imported=NotebookFiles(context).importLibraryBackup(Uri.fromFile(backup))
            val restored=store.documents().single()
            val restoredFolder=imported.settings.folders.single()
            assertEquals("Research",restoredFolder.name);assertNotEquals(originalFolderId,restoredFolder.id);assertEquals(restoredFolder.id,restored.folderId)
            assertEquals("lavender", restoredFolder.color); assertEquals("papers", restoredFolder.style)
            assertEquals(doc.contentHash,restored.contentHash);assertTrue(restored.path.isBlank());assertTrue(restored.sourceUri.isNotBlank())
            assertEquals("Remember this",store.annotations(restored.id).single().note)
            assertEquals(.9,restored.progress,.001)
            val reimported=store.importDocument(Uri.fromFile(source))
            assertEquals(restored.id,reimported.id);assertTrue(File(reimported.path).isFile)
            assertEquals(restoredFolder.id,reimported.folderId)
            assertEquals(order,restored.pageOrder);assertEquals("The order is kept when the file comes back",order,reimported.pageOrder);assertEquals(order,store.document(restored.id)!!.pageOrder)
            assertEquals("Remember this",store.annotations(reimported.id).single().note)
        }
    }
    @Test fun epubImportUsesReadiumAndPreservesLocatorAnchors()=runBlocking {
        val epub=epub()
        ReaderStore(context).use{store->
            val doc=store.importDocument(Uri.fromFile(epub));assertEquals("Knotes Sample",doc.title);assertEquals("epub",doc.format)
            val publication=EpubReaderEngine.open(context,File(doc.path))
            try {
                assertEquals(1,publication.readingOrder.size)
                val locator=publication.locatorFromLink(publication.readingOrder.first())!!.toJSON().toString()
                val note=ReaderAnnotation(UUID.randomUUID().toString(),doc.id,AnnotationKind.BOOKMARK,locator,note="Chapter one",createdAt=1L)
                store.saveAnnotation(note);store.updatePosition(doc.id,locator,.25)
                assertEquals(locator,store.annotations(doc.id).single().anchor)
                assertEquals(locator,store.document(doc.id)!!.locator)
            }finally{publication.close()}
        }
    }
    @Test fun scannedPageOcrProducesPersistentHighlightGeometry()=runBlocking {
        val scanned=File(directory,"scan.pdf")
        val bitmap=android.graphics.Bitmap.createBitmap(1200,1600,android.graphics.Bitmap.Config.ARGB_8888)
        val canvas=android.graphics.Canvas(bitmap);canvas.drawColor(android.graphics.Color.WHITE)
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.BLACK;textSize=64f}
        canvas.drawText("Reading with Knotes",80f,240f,paint)
        PDDocument().use{document->
            val page=PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600f,800f));document.addPage(page)
            val image=com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(document,bitmap)
            PDPageContentStream(document,page).use{it.drawImage(image,0f,0f,600f,800f)};document.save(scanned)
        };bitmap.recycle()
        ReaderStore(context).use{store->
            val doc=store.importDocument(Uri.fromFile(scanned))
            PdfReaderSession(File(doc.path)).use{session->
                assertTrue(session.pageText(0).isBlank())
                assertTrue(session.recognize(0)>0)
                val selection=session.select(0,PointF(.1f,.13f),PointF(.8f,.13f))!!
                assertTrue(selection.text.contains("Reading",ignoreCase=true))
                store.saveAnnotation(annotation(doc,selection.anchor))
                assertTrue(JSONObject(store.annotations(doc.id).single().anchor).getBoolean("ocr"))
            }
        }
    }

    @Test fun readerPensAreEverySavedNotebookPenAndKeepThePenInUseVisible() {
        val yellow=android.graphics.Color.argb(80,255,200,0); val green=android.graphics.Color.argb(80,60,200,90)
        val presets=brushes.filterNot{it.eraser}.map{if(it.name=="Highlighter")it.copy(color=yellow,width=20f,presetId="my-highlighter") else it}
        val greenHighlighter=presets.first{it.presetId=="my-highlighter"}.copy(presetId="green-highlighter",color=green)
        val saved=presets+greenHighlighter
        val pen=saved.first{it.name=="Pen"}
        val slots=readerBrushes(saved,pen)
        assertEquals("Every saved pen is offered, in the saved order",saved.map{it.presetId},slots.map{it.brush.presetId})
        assertEquals("The highlighter label is shortened",2,slots.count{it.label=="Highlight"})
        assertEquals("The user's own highlighter colour and width carry over",yellow,slots.first{it.brush.presetId=="my-highlighter"}.brush.color)
        assertEquals("Several highlighters in different colours stay ready to use",green,slots.first{it.brush.presetId=="green-highlighter"}.brush.color)
        val outsider=pen.copy(presetId="outsider",label="Outsider")
        assertEquals("The pen in use stays visible when it is not saved",outsider,readerBrushes(saved,outsider).last().brush)
        assertFalse("Erasers are not pens",readerBrushes(brushes,pen).any{it.brush.eraser})
        assertEquals("Without any saved pen the catalog defaults stand in",listOf("Pen","Highlight","Pencil"),readerBrushes(emptyList(),pen).map{it.label})
        assertEquals("The bar hides at the first stroke by default",true,ReaderGesturePreferences().hideBarWhileWriting)
    }
    @Test fun projectingAnchorsMatchesPdfiumsMappingOnRotatedPages() {
        val file=File(directory,"rotated.pdf")
        PDDocument().use{doc->
            for(rotation in listOf(0,90,180,270)){
                val page=com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4); page.rotation=rotation; doc.addPage(page)
            }
            doc.save(file)
        }
        PdfReaderSession(file).use{session->
            val points=listOf(android.graphics.PointF(.1f,.2f),android.graphics.PointF(.9f,.1f),android.graphics.PointF(.5f,.5f),android.graphics.PointF(.2f,.95f))
            for(index in 0..3){
                // The anchor is built with PDFium's own device-to-page mapping; projecting must bring the points back.
                val anchor=session.inkAnchor(index,points,.01f)
                val back=session.projectAll(index,listOf(anchor,anchor)).also{assertEquals(2,it.size)}.first().single()
                points.zip(back).forEach{(wanted,got)->assertEquals("page $index x",wanted.x,got.x,3e-4f); assertEquals("page $index y",wanted.y,got.y,3e-4f)}
                assertEquals(back,session.project(index,anchor).single())
            }
        }
    }
    @Test fun rejectsEpubPathTraversalWithoutAddingDocument()=runBlocking {
        val file=File(directory,"bad.epub")
        ZipOutputStream(file.outputStream()).use{zip->listOf("META-INF/container.xml","../escape").forEach{zip.putNextEntry(ZipEntry(it));zip.write("bad".toByteArray());zip.closeEntry()}}
        ReaderStore(context).use{store->
            try{store.importDocument(Uri.fromFile(file));fail("Expected rejection")}catch(expected:Exception){assertTrue(expected is IllegalArgumentException || expected is java.util.zip.ZipException)}
            assertTrue(store.documents().isEmpty());assertFalse(File(directory,"escape").exists())
        }
    }
    private fun epub():File=File(directory,"sample.epub").also{file->
        val entries=linkedMapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "EPUB/package.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="id" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:uuid:sample</dc:identifier><dc:title>Knotes Sample</dc:title><dc:language>en</dc:language><dc:creator>Knotes</dc:creator><meta property="dcterms:modified">2026-10-16T00:00:00Z</meta></metadata><manifest><item id="chapter" href="chapter.xhtml" media-type="application/xhtml+xml"/><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="chapter"/></spine></package>""",
            "EPUB/chapter.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Chapter one</title></head><body><h1>Chapter one</h1><p>Reading and highlighting with Knotes.</p></body></html>""",
            "EPUB/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol><li><a href="chapter.xhtml">Chapter one</a></li></ol></nav></body></html>"""
        )
        ZipOutputStream(file.outputStream()).use{zip->entries.forEach{(name,text)->zip.putNextEntry(ZipEntry(name));zip.write(text.toByteArray());zip.closeEntry()}}
    }
}
