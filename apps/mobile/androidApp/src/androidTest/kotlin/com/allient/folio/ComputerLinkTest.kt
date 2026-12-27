package com.allient.folio

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.link.LinkAsk
import com.allient.folio.link.LinkBlob
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkRefusedException
import com.allient.folio.link.LinkReply
import com.allient.folio.link.PairedDevice
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** **Show on a computer** on the device itself, called by the computer's own code. */
@RunWith(AndroidJUnit4::class)
class ComputerLinkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val main = Handler(Looper.getMainLooper())
    private val before = PairedComputers(context).all().map { it.id }
    private val books = mutableListOf<String>()
    private val notebooks = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** The notes suggestions are for, instead of the person's library. */
    private val library = object : SuggestedNotes {
        @Volatile var ready = true
        var notes = listOf(Notebook(id = "n", title = "Heart", pages = listOf(NotebookPage(id = "p"), NotebookPage(id = "locked", layers = listOf(InkLayer("ink", "Layer 1", locked = true))))))
        var puts = 0
        override fun ready() = ready
        override fun note(id: String) = notes.firstOrNull { it.id == id }
        override fun with(note: Notebook, page: NotebookPage, suggestion: Suggestion) = page.withSuggestion(suggestion, 1.6f, note.infiniteCanvas) { line, like -> HandwritingLayout.width(line, like) }
        override fun put(note: Notebook, page: NotebookPage) { puts++; notes = notes.map { if (it.id == note.id) it.copy(pages = it.pages.map { old -> if (old.id == page.id) page else old }) else it } }
    }
    private lateinit var marked: (List<SharedBook>) -> Unit
    private val link = ComputerLink(context, { main.post(it) }, books = { marked = it; AutoCloseable { } }, notes = library, importNotebook = { file, editable, _ -> notebooks += "${file.name} $editable"; ReceivedFile.Added }) { file, _ -> books += file.name; true }
    private val worker = Executors.newSingleThreadExecutor()
    private val calls = mutableListOf<LinkCall>()
    private val codes = mutableListOf<String>(); private val pairings = mutableListOf<PairedDevice>()
    private val picture = File(context.cacheDir, "link-test.png").apply { writeBytes(ByteArray(100_000) { (it * 31).toByte() }) }
    private val shown = Notebook(id = "shown", title = "Shown", pages = listOf(NotebookPage(id = "a", images = listOf(InkImage(path = picture.path, x = 0f, y = 0f, width = 1f, height = 1f))), NotebookPage(id = "b")), lastViewedPageId = "b")
    private val trashed = Notebook(id = "trashed", title = "Trashed", deletedAt = 5)

    @After fun clean() {
        calls.forEach { it.close() }; onMain { link.stop() }; worker.shutdownNow(); picture.delete()
        PairedComputers(context).run { all().filter { it.id !in before }.forEach { forget(it.id) } }
    }

    private fun onMain(work: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(work)
    private fun waitFor(what: String, check: () -> Boolean) {
        repeat(100) { var done = false; onMain { done = check() }; if (done) return; Thread.sleep(50) }
        throw AssertionError("$what never came; the state is ${link.state}")
    }
    private fun call(paired: List<PairedDevice> = emptyList(), name: String = "Test computer") = port().let { port -> worker.submit(Callable {
        LinkCall().also { calls += it; it.connect("127.0.0.1", port, name, paired, { _, code -> codes += code; java.util.concurrent.CompletableFuture.completedFuture(true) }, { device -> pairings += device }) }
    }) }
    private fun port() = link.address!!.substringAfterLast(':').toInt()
    private fun LinkCall.reply(): LinkBlob { while (true) next()?.let { return it } }
    /** Everything the device has to say now. */
    private fun LinkCall.news(): Map<Int, String> { val all = LinkedHashMap<Int, String>(); while (true) { val blob = reply(); all[blob.kind] = String(blob.bytes(1_000_000)); if (blob.kind == FeedNews.DONE) return all } }
    private fun yes() { waitFor("the question") { link.state is LinkState.Asking }; Thread.sleep(BrowserShare.READING_MS + 100); onMain { link.answer(link.state as LinkState.Asking, true) } }

    @Test fun aComputerIsAskedAboutOnceAndGetsTheNotesAndWhatChanges() {
        onMain { link.update(listOf(shown, trashed), LibrarySettings(), "shown"); link.show() }
        val first = call()
        waitFor("the question") { link.state is LinkState.Asking }
        val question = link.state as LinkState.Asking
        onMain { link.answer(question, true) }; Thread.sleep(200)
        assertFalse("a tap before the question can be read is no answer", question.reply.isDone)
        yes()
        assertEquals(codes.single(), question.code)
        val computer = first.get(20, TimeUnit.SECONDS)
        val news = computer.news()
        assertEquals(listOf("shown"), FeedHead(news.getValue(FeedNews.HEAD)).notes)
        FeedLive(news.getValue(FeedNews.LIVE)).let { assertEquals("shown" to "b", it.note to it.page) }
        val outline = FeedOutline(news.getValue(FeedNews.NOTE))
        computer.ask(LinkAsk.PAGE, "shown\na")
        val files = mutableListOf<String>()
        assertEquals("a", outline.page(computer.reply().bytes(1_000_000), "/media") { files += it }.id)
        computer.ask(LinkAsk.FILE, files.single()); assertArrayEquals(picture.readBytes(), computer.reply().bytes(1_000_000))
        for (no in listOf("trashed\n", picture.path, "../../databases/knotes.db", "")) { computer.ask(LinkAsk.FILE, no); assertEquals(no, LinkReply.NONE, computer.reply().kind); computer.ask(LinkAsk.PAGE, no); assertEquals(no, LinkReply.NONE, computer.reply().kind) }
        // Sharing goes on without its screen, and what is written there is told.
        waitFor("connected") { link.state == LinkState.Connected("Test computer") }
        onMain { link.hide(); assertTrue(link.running && ComputerLink.current === link); link.update(listOf(shown.copy(title = "Changed")), LibrarySettings(), null) }
        assertEquals("Changed", FeedOutline(computer.news().getValue(FeedNews.NOTE)).note.title)
        // A computer nobody knows is not let in while nobody looks; the known one comes back without a code.
        assertTrue(runCatching { call().get(20, TimeUnit.SECONDS) }.exceptionOrNull()?.cause is LinkRefusedException)
        val shownCodes = codes.size
        val again = call(pairings.toList()).get(20, TimeUnit.SECONDS); again.news()
        assertEquals(shownCodes, codes.size)
        waitFor("connected") { link.state is LinkState.Connected && link.computers.any { it.id == pairings.single().id } }
        onMain { link.forget(pairings.single().id) }
        assertTrue("a forgotten computer is cut off", runCatching { again.reply() }.isFailure)
    }

    @Test fun booksArriveInTheLibraryAndNothingElseDoes() {
        onMain { link.update(listOf(shown), LibrarySettings(), null); link.show() }
        val first = call(); yes()
        val computer = first.get(20, TimeUnit.SECONDS); computer.news()
        for ((name, taken) in listOf("../../databases/knotes.pdf" to 1, "photo.png" to 0, "b".repeat(140) + ".EPUB" to 1)) {
            computer.sendFile(uploadAbout(name, "book", null), 200_000, ByteArray(200_000).inputStream()) { }
            assertEquals(name, LinkReply.ADDED to taken, computer.reply().let { it.kind to it.index })
        }
        assertEquals("knotes.pdf", books[0]); assertTrue(books.size == 2 && books[1].endsWith(".epub"))
        computer.sendFile(uploadAbout("Plan \"A\".docx", "editable", "gone"), 3, byteArrayOf(1, 2, 3).inputStream()) { }
        assertEquals(LinkReply.ADDED to 1, computer.reply().let { it.kind to it.index }); assertTrue(notebooks.single().endsWith(".docx true"))
        assertTrue(File(context.cacheDir, "exports/received").list().orEmpty().isEmpty())
    }

    private fun connected(): LinkCall { onMain { link.update(listOf(shown), LibrarySettings(), null); link.show() }; val first = call(); yes(); return first.get(20, TimeUnit.SECONDS).also { it.news(); waitFor("connected") { link.state is LinkState.Connected } } }
    private fun LinkCall.suggest(text: String, note: String = "n", page: String = "p", id: String = "s"): SuggestionEnd {
        ask(LinkAsk.SUGGEST, Suggestion.of(id, note, page, false, text)!!.json())
        return reply().let { assertEquals(LinkReply.SUGGESTED, it.kind); SuggestionEnd.at(it.index) }
    }
    private fun LinkCall.end(): SuggestionEnd = reply().let { assertEquals(FeedNews.SUGGESTION, it.kind); SuggestionAnswer.read(String(it.bytes(1000))).end }
    private fun question(): SuggestionQuestion { waitFor("the question") { link.desk!!.question != null }; return link.desk!!.question!! }

    @Test fun nothingIsAddedWithoutAYesOnThisDevice() {
        val computer = connected(); val before = library.notes
        assertEquals(SuggestionEnd.Asked, computer.suggest("Hello"))
        val asked = question(); assertEquals(listOf("Test computer", "Heart", 1, "Hello"), listOf(asked.computer, asked.title, asked.number, asked.suggestion.text))
        onMain { link.desk!!.answer(asked, true) }; assertTrue("a tap before it can be read is no answer", link.desk!!.question === asked && library.puts == 0)
        // Another one neither waits in a queue nor takes the place of the first.
        assertEquals(SuggestionEnd.Asked, computer.suggest("Other", id = "t")); assertEquals(SuggestionEnd.NotNow, computer.end()); assertTrue(link.desk!!.question === asked)
        assertEquals(0, library.puts); assertEquals(before, library.notes)
        Thread.sleep(BrowserShare.READING_MS); onMain { link.desk!!.answer(asked, true) }
        assertEquals(SuggestionEnd.Added, computer.end()); assertEquals(1, library.puts)
        assertEquals("Hello", library.notes[0].pages[0].texts.single().text); assertEquals(before[0].pages[1], library.notes[0].pages[1])
        onMain { link.desk!!.answer(asked, true) }; assertEquals("one yes is one addition", 1, library.puts)
        // What can't be asked about.
        for ((bad, end) in listOf(("none" to "p") to SuggestionEnd.Gone, ("n" to "none") to SuggestionEnd.Gone, ("n" to "locked") to SuggestionEnd.NoRoom)) { computer.suggest("x", bad.first, bad.second); assertEquals(end, computer.end()) }
        library.ready = false; computer.suggest("x"); assertEquals(SuggestionEnd.NotNow, computer.end()); library.ready = true
        for (bad in listOf("", "{}", "[1]", """{"id":"s","note":"n","page":"p","text":"${"x".repeat(5000)}"}""", """{"id":"s","note":"n","page":"p","text":"a\u202eb"}""")) { computer.ask(LinkAsk.SUGGEST, bad); assertEquals(SuggestionEnd.Refused.ordinal, computer.reply().index) }
        assertEquals(1, library.puts); assertNull(link.desk!!.question)
    }

    @Test fun aComputerCannotNagAndItsQuestionGoesWithIt() {
        val computer = connected()
        repeat(SuggestionDesk.MAX_REFUSED) { computer.suggest("Hello"); val asked = question(); onMain { link.desk!!.answer(asked, false) }; assertEquals(SuggestionEnd.Declined, computer.end()) }
        computer.suggest("Hello"); assertEquals(SuggestionEnd.NoMore, computer.end()); assertNull(link.desk!!.question)
        onMain { link.stop(); link.show() }
        val again = call(pairings.toList()).get(20, TimeUnit.SECONDS); again.news(); waitFor("connected") { link.state is LinkState.Connected }
        again.suggest("Hello"); val asked = question()
        again.close(); waitFor("the question is gone") { link.desk!!.question == null }
        Thread.sleep(BrowserShare.READING_MS); onMain { link.desk!!.answer(asked, true) }; assertEquals(0, library.puts)
        // The next computer hears nothing of it.
        val next = call(pairings.toList()).get(20, TimeUnit.SECONDS); assertFalse(FeedNews.SUGGESTION in next.news())
    }

    @Test fun aQuestionTheComputerTakesBackGoes() {
        val computer = connected(); computer.suggest("Hello"); val asked = question()
        computer.ask(LinkAsk.WITHDRAW, "other"); assertEquals(LinkReply.NONE, computer.reply().kind); onMain { assertTrue(link.desk!!.question === asked) }
        computer.ask(LinkAsk.WITHDRAW, "s"); assertEquals(LinkReply.NONE, computer.reply().kind); assertEquals(SuggestionEnd.Unanswered, computer.end())
        Thread.sleep(BrowserShare.READING_MS); onMain { assertNull(link.desk!!.question); link.desk!!.answer(asked, true) }; assertEquals(0, library.puts)
    }

    @Test fun booksAreToldWithWhatIsMarkedInThem() {
        val computer = connected(); val text = """{"id":"b","title":"Anatomy","marks":[]}"""; val name = LibraryFeed.pageName(text.toByteArray())
        onMain { marked(listOf(SharedBook("b", name) { text })) }
        assertEquals(listOf("b" to name), FeedHead(computer.news().getValue(FeedNews.HEAD)).books)
        computer.ask(LinkAsk.BOOK, "b"); assertEquals("Anatomy", computer.reply().let { assertEquals(LinkReply.BOOK, it.kind); BookMarks(String(it.bytes(1000))).title })
        computer.ask(LinkAsk.BOOK, "other"); assertEquals(LinkReply.NONE, computer.reply().kind)
    }

    @Test fun refusingAndClosingTheScreenSendNothing() {
        onMain { link.show() }
        val refused = call()
        waitFor("the question") { link.state is LinkState.Asking }
        onMain { link.answer(link.state as LinkState.Asking, false) }
        assertTrue(runCatching { refused.get(20, TimeUnit.SECONDS) }.exceptionOrNull()?.cause is LinkRefusedException)
        val left = call()
        waitFor("the question") { link.state is LinkState.Asking }
        val port = port()
        onMain { link.hide(); assertFalse(link.running) }
        assertTrue(runCatching { left.get(20, TimeUnit.SECONDS) }.isFailure)
        assertTrue("nothing answers once the screen is closed", runCatching { java.net.Socket("127.0.0.1", port).close() }.isFailure)
        assertTrue(pairings.isEmpty()); assertNull(PairedComputers(context).all().firstOrNull { it.id !in before })
        onMain { assertFalse(link.running) }
    }

    @Test fun turningTheReaderKeepsSharingAndLeavingFolioEndsIt() {
        val screen = ActivityScenario.launch(ReaderActivity::class.java)
        onMain { link.show() }
        screen.recreate(); onMain { assertTrue(link.running) }
        screen.moveToState(Lifecycle.State.CREATED); onMain { assertFalse(link.running) }
        screen.close()
    }

    @Test fun forgettingAComputerThatChangedItsNameCutsItOff() {
        onMain { link.update(listOf(shown), LibrarySettings(), null); link.show() }
        val first = call(); yes(); first.get(20, TimeUnit.SECONDS).use { it.news() }
        waitFor("it left") { link.state == LinkState.Waiting }
        val again = call(pairings.toList(), "Another name").get(20, TimeUnit.SECONDS); again.news()
        waitFor("connected") { link.state is LinkState.Connected }
        onMain { link.forget(pairings.single().id) }
        waitFor("a forgotten computer is cut off") { link.state == LinkState.Waiting && link.running }
        assertTrue(runCatching { while (true) again.reply() }.isFailure)
    }

    @Test fun whatAStoppedSharingStillSaysIsNotHeard() {
        onMain { link.update(listOf(shown), LibrarySettings(), null); link.show() }
        val first = call(); yes(); first.get(20, TimeUnit.SECONDS).news()
        repeat(5) {
            onMain { link.stop(); link.show() }
            call(pairings.toList()).get(20, TimeUnit.SECONDS).news(); waitFor("connected") { link.state is LinkState.Connected }
            repeat(10) { Thread.sleep(20); onMain { assertTrue(link.state is LinkState.Connected && link.running) } }
        }
    }

    @Test fun stoppingAndSharingAgainStillEndsWithLeavingFolio() {
        onMain { link.show() }
        val screen = ActivityScenario.launch(ReaderActivity::class.java)
        onMain { link.stop(); link.show(); assertTrue(link.running) }
        screen.moveToState(Lifecycle.State.CREATED); onMain { assertFalse(link.running) }
        screen.close()
    }
}
