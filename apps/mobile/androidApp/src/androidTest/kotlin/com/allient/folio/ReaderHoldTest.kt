package com.allient.folio

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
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

/** Holding a word selects it and opens Folio's toolbar, in PDFs and EPUBs, whether or not the reader's bars show. */
class ReaderHoldTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val metrics get() = context.resources.displayMetrics
    private lateinit var directory: File

    @Before fun setUp() { directory = File(context.cacheDir, "reader-hold").apply { deleteRecursively(); mkdirs() } }
    @After fun tearDown() { directory.deleteRecursively() }

    @Test fun aPdfWordIsSelectedWhileTheBarsShow() = reading(pdf()) { holdSelects() }

    @Test fun anEpubWordIsSelectedWhileTheBarsShow() = reading(epub()) { holdSelects() }

    @Test fun anEpubWordIsSelectedWhileTheBarsAreHidden() = reading(epub()) {
        touch(60)
        await("The tap hides the bars") { !shown("reader-contents") }
        holdSelects()
    }

    @Test fun aShortTapHidesTheBarsAndSelectsNothing() = reading(pdf()) {
        touch(60)
        await("The tap hides the bars") { !shown("reader-contents") }
        assertTrue("Nothing is selected", !toolbar())
    }

    /** Holding a bare part of a page once opened a dialog about OCR in books that need none. */
    @Test fun holdingBetweenTheWordsSaysNothing() = reading(pdf(words = 4)) {
        touch(900); Thread.sleep(1_500)
        assertTrue("No word, no toolbar", !toolbar())
        assertTrue("Nothing to recognize either", !shown("reader-page-is-picture") && !any { it.text?.toString() == context.getString(R.string.reader_dismiss) })
    }

    @Test fun aPageWithoutWordsOffersToRecognizeIt() = reading(pdf(words = 0)) {
        touch(900)
        await("The bars offer it") { shown("reader-page-is-picture") }
        assertTrue("With its button", any { it.text?.toString() == context.getString(R.string.reader_recognize) })
        if (InstrumentationRegistry.getArguments().getString("pictures") == "true") File(context.cacheDir, "translate-nav-picture-page.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun holdSelects() {
        touch(900)
        await("The toolbar opens") { toolbar() }
        Thread.sleep(600)
        assertTrue("It stays after the finger lifts", toolbar())
        assertTrue("The bars make room for it", !shown("reader-contents"))
    }

    private fun touch(ms: Long) {
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, metrics.widthPixels * .4f, metrics.heightPixels * .465f, 0) // On a line: WebView selects nothing between two.
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
            if (action == MotionEvent.ACTION_DOWN) Thread.sleep(ms)
        }
    }

    private fun toolbar() = context.getString(R.string.reader_move_toolbar).let { label -> any { it.contentDescription == label } }
    private fun shown(id: String) = any { it.viewIdResourceName?.endsWith(id) == true }

    private fun any(test: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val automation = instrumentation.uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun look(node: AccessibilityNodeInfo?): Boolean = node != null && (test(node) || (0 until node.childCount).any { look(node.getChild(it)) })
        return automation.windows.any { look(it.root) }
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (!condition()) { assertTrue(what, SystemClock.uptimeMillis() < deadline); Thread.sleep(100) }
    }

    private fun reading(file: File, block: () -> Unit) {
        val store = ReaderStore(context)
        val book = runBlocking { store.importDocument(Uri.fromFile(file)) }
        try {
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("showReaderControls", true)).use {
                await("The bars show") { shown("reader-contents") }
                Thread.sleep(2_000)
                block()
                it.onActivity { activity -> assertEquals(false, activity.isFinishing) }
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }
            store.close()
        }
    }

    private fun pdf(words: Int = 30) = File(directory, "hold.pdf").also { file ->
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create())
        if (words == 0) page.canvas.drawRect(100f, 100f, 500f, 700f, Paint().apply { color = 0xFF88AACC.toInt() })
        for (line in 0 until words) page.canvas.drawText("Folioreader holdselects wordsinline number$line", 30f, 60f + line * 28f, Paint().apply { textSize = 24f })
        pdf.finishPage(page)
        file.outputStream().use(pdf::writeTo); pdf.close()
    }

    private fun epub() = File(directory, "hold.epub").also { file ->
        val words = (1..60).joinToString(" ", "<p>", "</p>") { "Holding any of these words selects the word under the finger, and nothing else on the page." } // One paragraph: no gap under the finger
        ZipOutputStream(file.outputStream()).use { zip ->
            val type = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
            zip.write(type); zip.closeEntry()
            mapOf(
                "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "EPUB/package.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">hold-test</dc:identifier><dc:title>Hold</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="one"/></spine></package>""",
                "EPUB/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol><li><a href="one.xhtml">One</a></li></ol></nav></body></html>""",
                "EPUB/one.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body>$words</body></html>""",
            ).forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }
}
