package com.allient.folio

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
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

    @Test fun anOrderNobodyChangedFollowsTheNewOneAndAChosenOneStays() {
        val order = listOf("Eraser", "History", "Bookmark", "Select", "Note", "Listen", "Notebook", "Ask", "Laser", "Gestures")
        for (saved in listOf("", "Eraser,History,Bookmark,Laser,Gestures,Doc")) assertEquals(order, savedBarToolOrder(saved))
        assertEquals(listOf("Laser", "Eraser", "History", "Bookmark", "Select", "Note", "Listen", "Notebook", "Ask", "Gestures"), savedBarToolOrder("Laser,Eraser"))
    }

    @Test fun aPdfHasItsPensAndWhatIsDoneWithTheBook() = reading(pdf()) {
        for (tool in listOf("reader-read", "edit-pens", "action-reader-eraser", "reader-notebook", "reader-note", "reader-select")) await("$tool shows") { shown(tool) } // The rest is reached by scrolling where the bar is narrow.
    }

    @Test fun anEpubHasABarOfItsOwnWithoutPens() = reading(epub()) {
        for (tool in listOf("reader-notebook", "reader-note", "reader-listen")) await("$tool shows") { shown(tool) }
        assertTrue("Books and Export are in More", !shown("reader-doc") && !shown("reader-export"))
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

    // A word is too short to tell its language, so the rest of the page does. With the Spanish model on the device it is translated.
    @Test fun aSelectedWordIsTranslatedOrSearchedOnTheWeb() {
        val target = settings.getString("translateTarget", null)
        settings.edit().putString("translateTarget", "es").commit()
        try {
            reading(printed("The house stands beside the water and the old garden.")) {
                selectWord(); picture("bar")
                click("reader-selection-translate")
                await("The window opens for English to Spanish") { any { "Translate from: English" in "${it.contentDescription}" } && any { "Translate to: Español" in "${it.contentDescription}" } }
                assertTrue("It says that it found the language itself", any { "English (detected)" in "${it.contentDescription}" })
                await("It is translated, or the model is offered") { shown("translation-result") || shown("translation-download") }
                picture("before")
                val load = InstrumentationRegistry.getArguments().getString("download") == "true" && shown("translation-download")
                if (load) { click("translation-download"); await("The model comes", 60_000) { shown("translation-result") } }
                assertTrue("The whole word is taken", any { it.text?.toString() in "The house stands beside the water and the old garden.".split(" ") })
                if (shown("translation-result")) { await("With Google's badge") { shown("translation-badge") }; picture("after") }
                click("translation-web")
                await("The web opens beside the book") { shown("web-panel") && !shown("translation") }
                await("On Google's translator, with nothing else asked", 20_000) { any { "translate.google" in "${it.text}" } }
                Thread.sleep(4_000); picture("web")
                click("action-web-close")
                await("The book has the room again") { !shown("web-panel") }
                if (StarDictionaries(context).all().isEmpty()) {
                    selectWord(); click("reader-selection-look-up")
                    await("Without a dictionary the word is translated at once") { shown("word-translation") || shown("word-download") }
                    picture("translate-word-es")
                }
            }
        } finally { settings.edit().apply { if (target == null) remove("translateTarget") else putString("translateTarget", target) }.commit() }
    }

    @Test fun aPassageOfAPdfIsMarkedChangedAndTakenOff() = marksOf(printed("The house stands beside the water and the old garden."))

    @Test fun aPassageOfAnEpubIsMarkedChangedAndTakenOff() = marksOf(epub((1..60).joinToString(" ", "<p>", "</p>") { "Everysentencewithnumber$it sayssomethingdifferent$it aboutwhatstands$it writtenhere$it." }))

    /** One tap marks and the bar stays, so the next tap changes that mark; nothing is marked before. */
    private fun marksOf(file: File) = reading(file) { book ->
        val store = ReaderStore(context)
        fun marks() = runBlocking { store.annotations(book.id) }
        try {
            selectWord()
            assertTrue("Nothing is marked by selecting", marks().isEmpty())
            click("reader-selection-underline")
            await("The word is underlined") { marks().singleOrNull()?.markStyle == MarkStyle.Solid }
            val first = marks().single()
            for ((tag, style) in listOf("wavy-underline" to MarkStyle.Wavy, "dashed-underline" to MarkStyle.Dashed, "inverse" to MarkStyle.Inverse, "cover" to MarkStyle.Cover, "highlight" to MarkStyle.Highlight)) {
                Thread.sleep(400); click("reader-selection-$tag")
                await("It is now $style") { marks().singleOrNull()?.markStyle == style }
                assertEquals("The same mark", first.id, marks().single().id); assertEquals(first.quote, marks().single().quote)
                picture("$tag-${book.format}")
            }
            assertTrue("No trace of the styles before", "Style" !in marks().single().anchor)
            click("reader-selection-highlight"); await("A second tap shows its colours") { shown("reader-selection-colors") }
            picture("colours-${book.format}")
            click("reader-selection-dismiss-selection"); await("The bar is gone") { !shown("reader-selection-copy") }
            Thread.sleep(600); tapWord(); await("A tap on the mark brings it back") { shown("reader-selection-copy") }
            click("reader-selection-cover"); await("Covered") { marks().single().markStyle == MarkStyle.Cover }
            click("reader-selection-dismiss-selection"); Thread.sleep(700)
            tapWord(); Thread.sleep(900); assertTrue("A tap on a cover only shows the words", !shown("reader-selection-copy") && !shown("reader-contents")); picture("shown-${book.format}")
            tapWord(); Thread.sleep(700); selectWord("reader-selection-remove-marks")
            assertEquals("Holding a cover is for the whole of it", first.quote, marks().single().quote)
            click("reader-selection-link"); await("The link window") { shown("passage-link") }
            any { node -> (node.viewIdResourceName?.endsWith("link-tab-web") == true).also { if (it) node.performAction(AccessibilityNodeInfo.ACTION_CLICK) } }
            await("An address") { shown("link-address") }
            any { node -> (node.viewIdResourceName?.endsWith("link-address") == true).also { if (it) node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "example.com") }) } }
            Thread.sleep(300); click("link-save")
            await("It is kept, and the cover stays") { marks().single().let { it.link == "https://example.com" && it.markStyle == MarkStyle.Cover } }
            await("The bar offers it") { shown("reader-selection-open-link") }; picture("link-${book.format}")
            click("reader-selection-remove-marks"); await("It is taken off") { marks().isEmpty() }
        } finally { store.close() }
    }

    @Test fun aNoteOfAPdfIsReadWhereItStands() = noteOf(printed("The house stands beside the water and the old garden."))

    @Test fun aNoteOfAnEpubIsReadWhereItStands() = noteOf(epub((1..60).joinToString(" ", "<p>", "</p>") { "Everysentencewithnumber$it sayssomethingdifferent$it aboutwhatstands$it writtenhere$it." }))

    /** The passage gets a bubble; a tap shows what was written, over the bar. */
    private fun noteOf(file: File) = reading(file) { book ->
        val store = ReaderStore(context)
        try {
            selectWord(); click("reader-selection-add-note")
            await("The note is written") { any { it.isEditable && it.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Ask about this") }) } }
            Thread.sleep(300)
            any { node -> (node.text?.toString() == context.getString(R.string.reader_save_note)).also { if (it) (if (node.isClickable) node else node.parent).performAction(AccessibilityNodeInfo.ACTION_CLICK) } }
            await("It is kept") { runBlocking { store.annotations(book.id) }.singleOrNull()?.note == "Ask about this" }
            Thread.sleep(900); assertTrue("Only the bubble", !shown("reader-selection-note")); picture("bubble-${book.format}")
            tapWord(); await("The note shows") { shown("reader-selection-note") && any { it.text?.toString() == "Ask about this" } }; picture("note-${book.format}")
            click("reader-selection-note"); await("A tap on it edits it") { any { it.isEditable && it.text?.toString() == "Ask about this" } }
        } finally { store.close() }
    }

    @Test fun aLinkOpensAnotherBookBesideThisOne() {
        val store = ReaderStore(context); val other = runBlocking { store.importDocument(Uri.fromFile(pdf())) }
        try {
            reading(printed("The house stands beside the water and the old garden.")) { book ->
                selectWord(); click("reader-selection-link"); await("The link window") { shown("passage-link") }
                click("link-tab-book"); await("The other books are offered") { shown("link-choice") }
                click("link-choice")
                await("The passage is underlined and linked") { runBlocking { store.annotations(book.id) }.singleOrNull()?.let { it.markStyle == MarkStyle.Solid && it.link != null } == true }
                click("reader-selection-open-link"); await("The bar closes for the book beside it") { !shown("reader-selection-copy") }
                Thread.sleep(2_000); picture("beside")
            }
        } finally { runBlocking { ReaderWrites.ordered { store.deleteDocument(other.id) } }; store.close() }
    }

    @Test fun aPassageBecomesACard() = reading(printed("The house stands beside the water and the old garden.")) {
        selectWord(); click("reader-selection-card"); await("The card is drawn") { shown("card-picture") }
        for (design in CardDesign.entries) { click("card-design-${design.name.lowercase()}"); Thread.sleep(300); picture("card-${design.name}") }
        click("action-close-card"); await("Back at the passage") { shown("reader-selection-copy") }
    }

    @Test fun theDictionaryTranslatesAWordAndOffersToAddOne() = reading(printed("The house stands beside the water and the old garden.")) {
        selectWord(); click("reader-selection-look-up"); await("The window") { shown("dictionary-word") }
        assertTrue("With the word", any { it.viewIdResourceName?.endsWith("dictionary-word") == true && it.text?.toString() in "The house stands beside the water and the old garden".split(" ") })
        if (StarDictionaries(context).all().isEmpty()) {
            await("The word is translated, or the language offered") { shown("word-translation") || shown("word-download") || shown("word-choose") }
            picture("translate-word")
            click("dictionary-manage"); await("One can be added") { shown("dictionary-add") }; click("word-tab-definition"); await("Back at the word") { !shown("dictionary-add") }
        }
        picture("dictionary")
    }

    @Test fun aWordOfAPdfIsSavedAndOpensTheDictionaryAgain() = "The house stands beside the water and the old garden.".let { vocabularyOf(printed(it), it) }

    @Test fun aWordOfAnEpubIsSavedAndOpensTheDictionaryAgain() = (1..60).joinToString(" ") { "Everysentencewithnumber$it sayssomethingdifferent$it aboutwhatstands$it writtenhere$it." }.let { vocabularyOf(epub("<p>$it</p>"), it) }

    /** Two dictionaries that know every word of [text], for as long as [block] runs. */
    private fun withDictionaries(text: String, block: () -> Unit) {
        val store = StarDictionaries(context); val before = store.all().map { it.folder.name }.toSet()
        val words = text.replace(".", "").split(" ").map { it.lowercase() }.distinct().sorted()
        try {
            for (name in listOf("Test Alpha", "Test Beta")) {
                val articles = java.io.ByteArrayOutputStream(); val index = java.io.ByteArrayOutputStream(); val out = java.io.DataOutputStream(index)
                for (word in words) { val article = "$name says $word.\n1 first sense\n2 second sense".toByteArray(); out.write(word.toByteArray()); out.write(0); out.writeInt(articles.size()); out.writeInt(article.size); articles.write(article) }
                val files = mapOf("ifo" to "StarDict's dict ifo file\nversion=2.4.2\nbookname=$name\nwordcount=${words.size}\nsametypesequence=m\n".toByteArray(), "idx" to index.toByteArray(), "dict" to articles.toByteArray())
                store.add(files.map { (end, bytes) -> Uri.fromFile(File(directory, "test.$end").apply { writeBytes(bytes) }) }) { }
            }
            block()
        } finally { store.all().filter { it.folder.name !in before }.forEach(store::remove) }
    }

    /** A word is saved with its meaning, underlined twice, and a tap on it opens the dictionary, from which it is taken off. */
    private fun vocabularyOf(file: File, text: String) = withDictionaries(text) { reading(file) { book ->
        val store = ReaderStore(context)
        fun marks() = runBlocking { ReaderWrites.ordered { store.annotations(book.id) } }
        try {
            selectWord(); click("reader-selection-look-up")
            await("What a dictionary says") { shown("dictionary-text") }; picture("word-panel-${book.format}")
            click("word-save"); await("It is saved") { marks().singleOrNull()?.markStyle == MarkStyle.Word }
            val saved = marks().single()
            assertTrue("With its meaning: ${saved.meaning}", " says ${saved.quote.lowercase()}." in saved.meaning && !saved.meaningTranslated)
            click("action-close-dictionary"); await("Back at the bar") { shown("reader-selection-copy") }
            click("reader-selection-dismiss-selection"); await("The bar is gone") { !shown("reader-selection-copy") }
            Thread.sleep(700); picture("word-saved-${book.format}")
            tapWord(); await("A tap on it opens the dictionary") { shown("dictionary-text") && shown("word-forget") }
            click("word-full"); await("The whole dictionary") { shown("word-field") && shown("dictionary-text") }; picture("word-full-${book.format}")
            click("dictionary-choice"); await("Both dictionaries") { any { it.text?.toString() == "Test Beta" } }
            any { node -> (node.text?.toString() == "Test Beta").also { if (it) (node.takeIf { n -> n.isClickable } ?: node.parent).performAction(AccessibilityNodeInfo.ACTION_CLICK) } }
            await("The other one is shown") { any { it.text?.toString().orEmpty().startsWith("Test Beta says") } }
            click("word-tab-translation"); await("Its translation, or a way to it") { shown("word-translation") || shown("word-download") || shown("word-choose") }; picture("word-translation-${book.format}")
            click("word-tab-vocabulary"); await("It is in the list") { any { it.text?.toString() == saved.quote } && shown("vocabulary-remove") }; picture("word-list-${book.format}")
            click("vocabulary-word"); await("A tap looks it up") { shown("dictionary-text") }
            click("action-close-dictionary"); await("Back beside the word") { !shown("word-field") && shown("dictionary-text") }
            click("word-forget"); await("It is taken off") { marks().isEmpty() }
            click("action-close-dictionary"); await("Nothing is left open") { !shown("dictionary-text") && !shown("reader-selection-copy") }
        } finally { store.close(); context.getSharedPreferences("reader-preferences", 0).edit().remove("dictionary").commit() }
    } }

    @Test fun aPassageIsReadAlone() = reading(printed("The house stands beside the water and the old garden.")) {
        selectWord(); click("reader-selection-listen")
        await("The player") { shown("read-aloud") }
        // Without an offline voice the player says so instead.
        await("It stops after the word and offers to go on, or has no voice", 25_000) { shown("read-aloud-go-on") || shown("read-aloud-voices") }
        picture("listen")
        if (shown("read-aloud-go-on")) { click("read-aloud-go-on"); await("The book goes on") { !shown("read-aloud-go-on") && shown("read-aloud-back") } }
        click("read-aloud-close")
    }

    private fun tapWord() {
        val x = metrics.widthPixels * .35f; val y = metrics.heightPixels * .5f; val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            instrumentation.uiAutomation.injectInputEvent(MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN }, true); Thread.sleep(60)
        }
    }

    private fun selectWord(expect: String = "reader-selection-highlight") {
        if (shown("reader-contents")) { instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); Thread.sleep(500) }
        val x = metrics.widthPixels * .35f; val y = metrics.heightPixels * .5f; val start = SystemClock.uptimeMillis()
        fun touch(action: Int) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
        touch(MotionEvent.ACTION_DOWN); Thread.sleep(900); touch(MotionEvent.ACTION_UP)
        await("The word is selected") { shown(expect) }
    }

    /** Kept only when asked for with `-e pictures true`, to look at. */
    private fun picture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("pictures") != "true") return
        Thread.sleep(500)
        File(context.cacheDir, "translate-$name.png").outputStream().use { instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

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

    private fun pdf() = File(directory, "hold.pdf").also { file ->
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create())
        for (line in 0 until 30) page.canvas.drawText("Folioreader holdselects wordsinline number$line", 30f, 60f + line * 28f, Paint().apply { textSize = 24f })
        pdf.finishPage(page)
        file.outputStream().use(pdf::writeTo); pdf.close()
    }

    /** Written as a book's is. The PDF Android's own [PdfDocument] makes gives every letter as a line of its own. */
    private fun printed(text: String) = File(directory, "printed.pdf").also { file ->
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(context)
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { book ->
            val page = com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle(600f, 900f)); book.addPage(page)
            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(book, page).use { content ->
                content.beginText(); content.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 22f); content.setLeading(28f); content.newLineAtOffset(30f, 840f)
                repeat(29) { content.showText(text); content.newLine() }
                content.endText()
            }
            book.save(file)
        }
    }

    private fun epub(words: String = (1..60).joinToString(" ", "<p>", "</p>") { "Holding any of these words selects the word under the finger, and nothing else on the page." }) = File(directory, "hold.epub").also { file -> // One paragraph: no gap under the finger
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
