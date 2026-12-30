package com.allient.folio

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Moving through a book: chapters, the way back after a jump, the pages in small and a page read by parts. */
class ReaderNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var directory: File
    private val settings get() = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    private var saved: Map<String, *> = emptyMap<String, Any>()
    private val keys = listOf("splitActive", "pdfScroll", "pdfSpread", "pdfCrop", "pdfContentFit", "pdfFitWidth", "pdfMargin", "pdfZoom", "pdfRtl")

    @Before fun setUp() {
        directory = File(context.cacheDir, "reader-navigation").apply { deleteRecursively(); mkdirs() }
        saved = settings.all.filterKeys(keys::contains)
        settings.edit().apply { keys.forEach(::remove) }.commit()
    }
    @After fun tearDown() {
        directory.deleteRecursively()
        settings.edit().apply {
            keys.forEach(::remove)
            saved.forEach { (key, value) -> when (value) { is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Float -> putFloat(key, value) } }
        }.commit()
    }

    @Test fun chaptersAndTheWayBackInAPdf() = reading(paper()) {
        assertTrue("Nothing to go back to yet", !shown("reader-way-back"))
        click("reader-next-chapter"); at(11)
        click("reader-next-chapter"); at(21)
        picture("way")
        click("reader-way-back"); at(11)
        click("reader-way-back"); at(1)
        assertTrue("The trail ends where it began", !shown("reader-way-back"))
        click("reader-way-forward"); at(11)
        click("reader-previous-chapter"); at(1)
        await("A new jump forgets what was ahead") { shown("reader-way-back") && !shown("reader-way-forward") }
        if (shown("action-next-page")) { click("action-next-page"); at(2) } // A phone has no room for it.
        click("reader-way-back"); at(11)
    }

    @Test fun chaptersAndTheWayBackInAnEpub() = reading(epub()) {
        await("The first chapter") { said("reader-chapter", "One") }
        click("reader-next-chapter"); await("The second chapter") { said("reader-chapter", "Two") }
        click("reader-next-chapter"); await("The third chapter") { said("reader-chapter", "Three") }
        picture("epub")
        click("reader-way-back"); await("Back in the second") { said("reader-chapter", "Two") }
        click("reader-way-forward"); await("Forward again") { said("reader-chapter", "Three") }
        click("reader-previous-chapter"); await("The one before") { said("reader-chapter", "Two") }
    }

    @Test fun aPageIsFoundAmongAllInSmall() = reading(paper()) {
        click("reader-contents"); click("reader-pages")
        await("The pages show") { shown("reader-page-0") && shown("reader-page-3") }
        Thread.sleep(3_000); picture("pages")
        click("reader-page-3")
        click("reader-contents-full"); Thread.sleep(2_500); picture("pages-full")
        click("reader-page-4"); await("The page has the screen") { !shown("reader-pages-grid") && status().startsWith("5/30") }
        tap(.5f, .5f); await("The bars are back") { shown("reader-way-back") }
        click("reader-way-back"); at(4)
    }

    // As in NeoReader: down the left column, down the right one, then the next page; the left side goes back the same way.
    @Test fun anArticleIsReadPartByPart() = reading(paper()) { book ->
        click("reader-format"); await("The row shows") { shown("reader-parts-article") }; picture("row")
        click("reader-parts-article"); Thread.sleep(500)
        assertEquals("0.5|0.5|Columns", settings.getString("parts.${book.id}", null))
        click("reader-close-display"); tap(.5f, .5f)
        await("The first part") { status() == "1/30 (1/4)" }; Thread.sleep(1_000); picture("part-1")
        for (step in 2..4) { tap(.95f, .5f); await("Part $step") { status() == "1/30 ($step/4)" }; if (step < 4) { Thread.sleep(700); picture("part-$step") } }
        tap(.95f, .5f); await("The next page from its first part") { status() == "2/30 (1/4)" }
        tap(.05f, .5f); await("And back to the last one") { status() == "1/30 (4/4)" }
        tap(.5f, .5f); click("reader-format"); click("reader-parts-off"); click("reader-close-display"); tap(.5f, .5f)
        await("The whole page again") { status() == "1/30" }
        assertEquals(null, settings.getString("parts.${book.id}", null))
    }

    @Test fun ownPartsAreChosenOnThePage() = reading(paper()) { book ->
        click("reader-format"); click("reader-parts-custom")
        await("The page shows") { shown("parts-page") }
        click("parts-3-2"); click("parts-order-RowsFromRight"); Thread.sleep(700); picture("custom")
        click("parts-2-1")
        val page = bounds("parts-page")
        drag(page.exactCenterX(), page.exactCenterY() * 1.05f, page.exactCenterX() - page.width() * .15f, page.exactCenterY() * 1.05f)
        picture("dragged")
        click("parts-done"); Thread.sleep(500)
        val stored = com.allient.folio.reader.PageParts.of(settings.getString("parts.${book.id}", null))!!
        assertEquals(1, stored.across.size); assertTrue("The line moved: ${stored.across}", stored.across[0] in .2f..0.45f); assertEquals("RowsFromRight", stored.order.name)
        click("reader-close-display"); tap(.5f, .5f)
        await("A tall column is read in windows") { Regex("1/30 \\(1/[4-9]\\)").matches(status()) }
        Thread.sleep(700); picture("column")
    }

    private fun at(page: Int) = await("Page $page") { any { "$page / 30" == it.text?.toString() || "Page $page of 30" == it.contentDescription?.toString() } }

    private fun said(id: String, words: String) = any { it.viewIdResourceName?.endsWith(id) == true && words == it.text?.toString() }

    /** The line under the page: `5/30`, or `5/30 (2/4)` by parts. */
    private fun status(): String { var found = ""; any { node -> node.text?.toString()?.takeIf { Regex("\\d+/30( \\(\\d+/\\d+\\))?").matches(it) }?.let { found = it } != null }; return found }

    private fun bounds(id: String): android.graphics.Rect {
        val box = android.graphics.Rect()
        await("$id is there") { any { (it.viewIdResourceName?.endsWith(id) == true).also { found -> if (found) it.getBoundsInScreen(box) } } }
        return box
    }

    private fun touch(action: Int, x: Float, y: Float, down: Long) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).also {
        it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle()
    }

    private fun tap(x: Float, y: Float) {
        Thread.sleep(400)
        val size = instrumentation.uiAutomation.takeScreenshot(); val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, size.width * x, size.height * y, down); Thread.sleep(40); touch(MotionEvent.ACTION_UP, size.width * x, size.height * y, down)
        Thread.sleep(400)
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val down = SystemClock.uptimeMillis(); touch(MotionEvent.ACTION_DOWN, fromX, fromY, down)
        for (i in 1..20) { Thread.sleep(16); touch(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * i / 20, fromY + (toY - fromY) * i / 20, down) }
        touch(MotionEvent.ACTION_UP, toX, toY, down); Thread.sleep(300)
    }

    /** Kept only when asked for (`-e pictures true`), to look at. */
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("pictures") != "true") return
        Thread.sleep(500)
        File(context.cacheDir, "translate-nav-$name.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun click(id: String) {
        var node: AccessibilityNodeInfo? = null
        await("$id is there") { any { (it.viewIdResourceName?.endsWith(id) == true).also { found -> if (found) node = it } } }
        assertTrue(node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun shown(id: String) = any { it.viewIdResourceName?.endsWith(id) == true }

    private fun any(test: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun look(node: AccessibilityNodeInfo?): Boolean = node != null && (test(node) || (0 until node.childCount).any { look(node.getChild(it)) })
        return automation.windows.any { look(it.root) }
    }

    private fun await(what: String, millis: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + millis
        while (!condition()) { assertTrue(what, SystemClock.uptimeMillis() < deadline); Thread.sleep(100) }
    }

    private fun reading(file: File, block: (com.allient.folio.reader.ReaderDocument) -> Unit) {
        val store = ReaderStore(context)
        val book = runBlocking { store.importDocument(Uri.fromFile(file)) }
        try {
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("showReaderControls", true)).use {
                await("The bars show") { shown("reader-contents") }
                Thread.sleep(2_000)
                block(book)
                it.onActivity { activity -> assertEquals(false, activity.isFinishing) }
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }
            store.close()
        }
    }

    /** Thirty pages in two columns, with chapters on pages 1, 11 and 21. */
    private fun paper() = File(directory, "paper.pdf").also { file ->
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        PDDocument().use { book ->
            val outline = PDDocumentOutline(); book.documentCatalog.documentOutline = outline
            for (number in 1..30) {
                val page = PDPage(PDRectangle(600f, 850f)); book.addPage(page)
                PDPageContentStream(book, page).use { content ->
                    listOf(60f to "Left", 315f to "Right").forEach { (x, side) ->
                        content.beginText(); content.setFont(PDType1Font.TIMES_ROMAN, 11f); content.setLeading(15f); content.newLineAtOffset(x, 780f)
                        for (line in 1..48) { content.showText("$side column of page $number, line number $line"); content.newLine() }
                        content.endText()
                    }
                }
                if (number % 10 == 1) outline.addLast(PDOutlineItem().apply { title = listOf("A quiet beginning", "The middle of the matter", "What follows from it")[number / 10]; setDestination(page) })
            }
            book.save(file)
        }
    }

    private fun epub() = File(directory, "chapters.epub").also { file ->
        val names = listOf("One", "Two", "Three")
        ZipOutputStream(file.outputStream()).use { zip ->
            val type = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
            zip.write(type); zip.closeEntry()
            (mapOf(
                "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "EPUB/package.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">chapters-test</dc:identifier><dc:title>Chapters</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>${names.joinToString("") { """<item id="$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" }}</manifest><spine>${names.joinToString("") { """<itemref idref="$it"/>""" }}</spine></package>""",
                "EPUB/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>${names.joinToString("") { """<li><a href="$it.xhtml">$it</a></li>""" }}</ol></nav></body></html>""",
            ) + names.associate { name -> "EPUB/$name.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>$name</title></head><body><h1>$name</h1>${(1..40).joinToString("") { "<p>Paragraph $it of chapter $name, long enough to fill the page with several lines of quiet words.</p>" }}</body></html>""" })
                .forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }
}
