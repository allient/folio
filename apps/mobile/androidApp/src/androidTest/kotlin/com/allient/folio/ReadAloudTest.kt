package com.allient.folio

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator

/** Read aloud: the sentences of a page or a chapter, where they are marked, and the voice that is picked. */
@RunWith(AndroidJUnit4::class)
class ReadAloudTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var folder: File

    @Before fun open() { folder = File(context.cacheDir, "read-aloud-test").apply { deleteRecursively(); mkdirs() } }
    @After fun close() { folder.deleteRecursively() }

    private fun pdf(vararg pages: List<String>) = File(folder, "book.pdf").also { file ->
        val document = PdfDocument(); val paint = Paint().apply { textSize = 14f }
        pages.forEachIndexed { index, lines ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
            lines.forEachIndexed { row, line -> page.canvas.drawText(line, 60f, 100f + row * 20f, paint) }
            document.finishPage(page)
        }
        file.outputStream().use(document::writeTo); document.close()
    }

    @Test fun aSentenceIsMarkedOnTheLinesItStandsOn() = runBlocking {
        val file = pdf(listOf("The heart is a muscular organ found in most", "animals. It pumps blood through the vessels."), emptyList(), listOf("Another page."))
        PdfReaderSession(file).use { session ->
            val book = SpokenPdf(session); val lines = book.part(0)!!
            assertEquals(listOf("The heart is a muscular organ found in most animals.", "It pumps blood through the vessels."), lines.map { it.text })
            val first = session.project(0, lines[0].anchor!!); val second = session.project(0, lines[1].anchor!!)
            assertEquals("on two lines", 2, first.size); assertEquals("on one line", 1, second.size)
            assertTrue("the second sentence starts after the first one's last word", second[0].minOf { it.x } > first[1].maxOf { it.x } - .01f)
            assertEquals("a page without text is passed over", emptyList<SpokenLine>(), book.part(1))
            assertEquals(listOf("Another page."), book.part(2)!!.map { it.text })
            assertNull("the end of the book", book.part(3))
        }
    }

    @Test fun anEpubIsReadByChapterFromWhereItIsOpen() = runBlocking {
        val publication = EpubReaderEngine.open(context, epub())
        try {
            val start = publication.locatorFromLink(publication.readingOrder[0])!!
            val book = SpokenEpub(publication, start)
            assertEquals("en", book.language)
            val lines = book.part(0)!!
            assertEquals(listOf("One", "First sentence.", "Second sentence.", "New paragraph."), lines.map { it.text })
            assertEquals("sentences of one paragraph move the page once", lines[1].paragraph, lines[2].paragraph)
            assertNotEquals(lines[2].paragraph, lines[3].paragraph)
            assertEquals(listOf("Two", "The end."), book.part(1)!!.map { it.text })
            assertNull(book.part(2))
        } finally { publication.close() }
    }

    @Test fun onlyInstalledOfflineVoicesAreUsed() {
        fun voice(name: String, tag: String, network: Boolean = false, quality: Int = Voice.QUALITY_NORMAL, installed: Boolean = true) =
            Voice(name, Locale.forLanguageTag(tag), quality, Voice.LATENCY_NORMAL, network, if (installed) emptySet() else setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        val online = voice("online", "es-ES", network = true, quality = Voice.QUALITY_VERY_HIGH); val missing = voice("missing", "es-ES", installed = false)
        assertNull("a voice that sends the text away is never used", ReadAloud.offlineVoice(listOf(online, missing), online, Locale.forLanguageTag("es")))
        val spain = voice("spain", "es-ES"); val better = voice("better", "es-ES", quality = Voice.QUALITY_HIGH); val mexico = voice("mexico", "es-MX", quality = Voice.QUALITY_HIGH); val english = voice("english", "en-US")
        val all = listOf(online, missing, spain, better, mexico, english)
        assertEquals("better", ReadAloud.offlineVoice(all, english, Locale.forLanguageTag("es-ES"))?.name)
        assertEquals("the voice chosen in Android's settings", "spain", ReadAloud.offlineVoice(all, spain, Locale.forLanguageTag("es"))?.name)
        assertEquals("mexico", ReadAloud.offlineVoice(all, english, Locale.forLanguageTag("es-MX"))?.name)
        assertNull(ReadAloud.offlineVoice(all, english, Locale.forLanguageTag("hi")))
        assertEquals("one of each, only what can be used", setOf("es", "en"), ReadAloud.offlineLanguages(all + voice("german", "de-DE", network = true)).map { it.language }.also { assertEquals(2, it.size) }.toSet())
    }

    @Test fun readingGoesOnToTheNextPageAndStopsAtTheEnd() = runBlocking {
        val file = pdf(listOf("One is here."), listOf("Two is here."))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        PdfReaderSession(file).use { session ->
            val voice = withContext(Dispatchers.Main) { ReadAloud(context, scope) }
            try {
                withContext(Dispatchers.Main) { voice.start(SpokenPdf(session), 0) }
                withTimeout(20_000) { while (voice.line == null && voice.problem == null) delay(50) }
                if (voice.problem != null) return@use // no offline voice on this device: the bar says so
                withContext(Dispatchers.Main) { voice.pause(); voice.step(1) }
                withTimeout(5_000) { while (voice.line?.part != 1) delay(50) }
                withContext(Dispatchers.Main) { voice.step(-1) }
                withTimeout(5_000) { while (voice.line?.part != 0) delay(50) }
                assertFalse(voice.playing)
                withContext(Dispatchers.Main) { voice.toggle() }
                withTimeout(40_000) { while (voice.playing) delay(100) }
                assertEquals("Two is here.", voice.line?.text)
            } finally { withContext(Dispatchers.Main) { voice.close() }; scope.cancel() }
        }
    }

    @Test fun theLanguagePickedForABookIsRemembered() = runBlocking {
        val file = pdf(listOf("Tervetuloa kirjastoon, meillä on paljon hyviä kirjoja lapsille ja aikuisille."), listOf("Two is here."))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main); val id = "read-aloud-test"
        val saved = context.getSharedPreferences("reader-preferences", android.content.Context.MODE_PRIVATE)
        PdfReaderSession(file).use { session ->
            val voice = withContext(Dispatchers.Main) { ReadAloud(context, scope, id) }
            try {
                withContext(Dispatchers.Main) { voice.start(SpokenPdf(session), 0) }
                withTimeout(20_000) { while (voice.line == null && voice.problem == null) delay(50) }
                assertEquals("fi", voice.found?.language)
                // Few devices have a Finnish voice, so this is also the way out of "no offline voice".
                val other = voice.languages.firstOrNull { it.language != "fi" } ?: return@use // no voices on this device
                println("read-aloud: problem=${voice.problem} other=${other.language}")
                withContext(Dispatchers.Main) { voice.speakIn(other) }
                withTimeout(5_000) { while (voice.line == null || voice.language != other.getDisplayLanguage(Locale.getDefault())) delay(50) }
                assertNull(voice.problem); assertEquals(0, voice.line?.part)
                assertEquals(other.language, withContext(Dispatchers.Main) { ReadAloud(context, scope, id) }.picked)
                assertNull("other books keep their own", withContext(Dispatchers.Main) { ReadAloud(context, scope, "another") }.picked)
                withContext(Dispatchers.Main) { voice.speakIn(null) }
                assertNull(voice.picked); assertFalse(saved.contains("readAloudLanguage.$id"))
            } finally { withContext(Dispatchers.Main) { voice.close() }; scope.cancel(); saved.edit().remove("readAloudLanguage.$id").commit() }
        }
    }

    private fun epub() = File(folder, "book.epub").also { file ->
        fun page(title: String, body: String) = """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>$title</title></head><body><h1>$title</h1>$body</body></html>"""
        val files = listOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "EPUB/package.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="id" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">read-aloud</dc:identifier><dc:title>Aloud</dc:title><dc:language>en</dc:language><meta property="dcterms:modified">2026-01-01T00:00:00Z</meta></metadata><manifest><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/><item id="two" href="two.xhtml" media-type="application/xhtml+xml"/><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>""",
            "EPUB/one.xhtml" to page("One", "<p>First sentence. Second sentence.</p><p>New paragraph.</p>"),
            "EPUB/two.xhtml" to page("Two", "<p>The end.</p>"),
            "EPUB/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol><li><a href="one.xhtml">One</a></li></ol></nav></body></html>""",
        )
        ZipOutputStream(file.outputStream()).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }
}
