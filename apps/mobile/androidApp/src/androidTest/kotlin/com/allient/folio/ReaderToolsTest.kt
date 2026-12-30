package com.allient.folio

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.SystemClock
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

/** What the reader's second bar offers for a book: everything the pages allow, and for an EPUB a notebook beside it to write by hand. */
class ReaderToolsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val metrics get() = context.resources.displayMetrics
    private lateinit var directory: File

    @Before fun setUp() { directory = File(context.cacheDir, "reader-tools").apply { deleteRecursively(); mkdirs() } }
    @After fun tearDown() { directory.deleteRecursively() }

    private val settings get() = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    private var saved: Map<String, *> = emptyMap<String, Any>()
    private val keys = listOf("hiddenBarTools", "barToolOrder", "splitActive", "splitOwner", "splitContent", "splitNotebookId", "theme")

    @Before fun plainBar() { saved = settings.all.filterKeys(keys::contains); settings.edit().apply { keys.forEach(::remove) }.commit() }
    @After fun restore() {
        settings.edit().apply {
            keys.forEach(::remove)
            saved.forEach { (key, value) -> when (value) { is String -> putString(key, value); is Boolean -> putBoolean(key, value); is Set<*> -> putStringSet(key, value.map { it as String }.toSet()) } }
        }.commit()
    }

    @Test fun aPdfHasItsPensAndWhatIsDoneWithTheBook() = reading(pdf()) {
        for (tool in listOf("reader-read", "edit-pens", "action-reader-eraser", "reader-notebook", "reader-note", "reader-select")) await("$tool shows") { shown(tool) } // The rest is reached by scrolling where the bar is narrow.
    }

    @Test fun anEpubHasABarOfItsOwnWithoutPens() = reading(epub()) {
        for (tool in listOf("reader-notebook", "reader-note", "reader-listen")) await("$tool shows") { shown(tool) }
        assertTrue("An EPUB page has no pens", !shown("reader-read") && !shown("reader-select"))
    }

    @Test fun aNoteIsAddedFromTheBar() = reading(epub()) {
        click("reader-note")
        await("The note dialog opens") { any { it.isEditable } }
    }

    // The notebook of the book read before stayed the notebook of every other one.
    @Test fun theNotebookBesideABookIsItsOwn() {
        settings.edit().putString("splitOwner", "another book").putString("splitNotebookId", "its notebook").commit()
        reading(epub()) {
            assertTrue("Not the other book's", settings.getString("splitNotebookId", null) != "its notebook")
        }
    }

    // The library behind asked for its own light theme all the time, so the reader's screen flashed between the two.
    @Test fun aDarkBookStaysDarkOverALightLibrary() = themeOver(epub(), dark = true)

    @Test fun theDarkBookThemeLeavesAPdfAlone() = themeOver(pdf(), dark = false)

    private fun themeOver(file: File, dark: Boolean) {
        val home = HomePreferencesStore(context).read()
        val night = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        org.junit.Assume.assumeTrue("The library is light", home.theme == "light" || (home.theme != "dark" && !night))
        settings.edit().putString("theme", "Dark").commit()
        val store = ReaderStore(context); val book = runBlocking { store.importDocument(Uri.fromFile(file)) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { library ->
                Thread.sleep(1_500)
                library.onActivity { it.startActivity(Intent(it, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("format", book.format).putExtra("showReaderControls", true)) }
                await("The bars show") { shown("reader-contents") }
                Thread.sleep(1_000)
                val seen = mutableSetOf<Boolean>(); val end = SystemClock.uptimeMillis() + 2_000
                while (SystemClock.uptimeMillis() < end) { seen += FolioColors.dark; Thread.sleep(3) }
                assertEquals("One theme all the time", setOf(dark), seen)
                instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) // Closes the bars, then the book.
                Thread.sleep(500)
                if (shown("reader-contents") || FolioColors.dark) instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                if (dark) await("The library is light again") { !FolioColors.dark }
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(book.id) } }
            store.close()
        }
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

    private fun pdf() = File(directory, "hold.pdf").also { file ->
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create())
        for (line in 0 until 30) page.canvas.drawText("Folioreader holdselects wordsinline number$line", 30f, 60f + line * 28f, Paint().apply { textSize = 24f })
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
