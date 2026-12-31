package com.allient.folio

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.link.ViewAsk
import com.allient.folio.link.ViewReply
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What **Show in a browser** gives to a browser, which can ask for anything. */
@RunWith(AndroidJUnit4::class)
class BrowserShareTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val books = mutableListOf<String>()
    private val changes = mutableListOf<LibraryChange>()
    private val notebooks = mutableListOf<String>()
    private val folders = mutableListOf<String?>()
    private val share = BrowserShare(context, { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }, NotebookFiles(context), { changes += it; true }, importNotebook = { file, editable, folder -> notebooks += "${file.name} $editable $folder"; if (file.name.startsWith("whole")) ReceivedFile.WholeLibrary else ReceivedFile.Added }) { file, folder -> books += file.name; folders += folder; true }
    private val shown = Notebook(id = "shown", title = "Shown \"one\"", folderId = "inner", pages = listOf(NotebookPage(id = "a", outline = "Birds"), NotebookPage(id = "b")), lastViewedPageId = "b")
    private val other = Notebook(id = "other", title = "Other")
    private val trashed = Notebook(id = "trashed", title = "Trashed", deletedAt = 5)
    private val library = LibrarySettings(listOf(NoteFolder("outer", "Outer"), NoteFolder("inner", "Inner", parentId = "outer")))

    @After fun stop() = InstrumentationRegistry.getInstrumentation().runOnMainSync { share.stop() }

    private fun ViewReply.text() = String(body().use { it.readBytes() })
    private fun news() = share.news().associate { it.kind to JSONObject(it.text()) }
    private fun ask(kind: Int, body: String = "") = share.answer(kind, body.toByteArray())
    private fun page(index: Int) = share.answer(ViewAsk.PAGE, byteArrayOf(0, index.toByte()))!!
    private fun JSONObject.ids() = getJSONArray("notes").let { list -> (0 until list.length()).map { list.getJSONObject(it).getString("id") } }

    @Test fun oneNoteIsAllABrowserGetsWhenOnlyThatIsShown() {
        share.update(listOf(shown, other), library, "shown"); share.show("shown"); share.watching("Chrome")
        val list = news().getValue(ViewReply.LIBRARY)
        assertFalse(list.getBoolean("all")); assertEquals(listOf("shown"), list.ids()); assertEquals(0, list.getJSONArray("folders").length())
        for (kind in listOf(ViewAsk.THUMB, ViewAsk.PDF)) assertEquals(ViewReply.NONE, ask(kind, "other")!!.kind)
        ask(ViewAsk.OPEN, "other")
        assertNull(news()[ViewReply.NOTE]); assertEquals(ViewReply.NONE, page(0).kind)
        assertEquals("[]", ask(ViewAsk.SEARCH, "other")!!.text())
        assertNull(share.expectBook("a.pdf", 10))
    }

    @Test fun aNoteIsSentAgainOnlyWhereItChanged() {
        share.update(listOf(shown), library, "shown"); share.show("shown"); share.watching("Chrome"); ask(ViewAsk.OPEN, "shown")
        val first = news().getValue(ViewReply.NOTE)
        assertEquals("Shown \"one\"", first.getString("title")); assertEquals(1, first.getInt("current"))
        assertTrue(share.news().isEmpty())
        val picture = page(0)
        assertEquals(first.getJSONArray("pages").getJSONArray(0).getInt(0), picture.revision)
        val size = picture.body().use { it.readBytes() }.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(1.6f, size.height.toFloat() / size.width, .01f)
        assertEquals(ViewReply.NONE, page(2).kind)
        share.update(listOf(shown.copy(pages = listOf(shown.pages[0], shown.pages[1].copy(outline = "New")))), library, "shown")
        val second = news().getValue(ViewReply.NOTE).getJSONArray("pages")
        fun JSONArray.revision(at: Int) = getJSONArray(at).getInt(0)
        assertEquals(first.getJSONArray("pages").revision(0), second.revision(0)); assertNotEquals(first.getJSONArray("pages").revision(1), second.revision(1))
    }

    @Test fun allNotesComeWithFoldersAndSearchButNeverFromTrash() {
        share.update(listOf(shown, other, trashed), library, null); share.show(null); share.watching("Chrome")
        val list = news().getValue(ViewReply.LIBRARY)
        assertTrue(list.getBoolean("all")); assertEquals(setOf("shown", "other"), list.ids().toSet())
        val folders = list.getJSONArray("folders")
        assertEquals(listOf("Outer 0 [\"shown\"]", "Inner 1 [\"shown\"]"), (0 until 2).map { folders.getJSONObject(it).run { "${getString("title")} ${getInt("depth")} ${getJSONArray("notes")}" } })
        assertEquals("[\"shown\"]", ask(ViewAsk.SEARCH, "bird")!!.text())
        assertEquals(ViewReply.NONE, ask(ViewAsk.PDF, "trashed")!!.kind)
        assertEquals(ViewReply.THUMB, ask(ViewAsk.THUMB, "other")!!.kind)
        val pdf = ask(ViewAsk.PDF, "shown")!!
        assertEquals(pdf.size, pdf.body().use { it.readBytes() }.also { assertEquals("%PDF", String(it, 0, 4)) }.size.toLong())
    }

    /** Issue #37: some pages of a notebook as a PDF. */
    @Test fun theBrowserGetsOnlyThePagesItTicked() {
        share.update(listOf(shown.copy(pages = shown.pages + NotebookPage(id = "c", template = "dots")), other), library, "shown"); share.show("shown"); share.watching("Chrome")
        assertTrue(news().getValue(ViewReply.LIBRARY).getBoolean("pick"))
        fun pages(asked: String): Int? = ask(ViewAsk.FILE, asked)!!.takeIf { it.kind == ViewReply.FILE }?.let { reply ->
            val file = File.createTempFile("some", ".pdf", context.cacheDir)
            try {
                reply.body().use { from -> file.outputStream().use(from::copyTo) }
                android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { android.graphics.pdf.PdfRenderer(it).use { pdf -> pdf.pageCount } }
            } finally { file.delete() }
        }
        assertEquals(3, pages("pdf\nshown")); assertEquals(2, pages("pdf\nshown\n0,2")); assertEquals(1, pages("pdf\nshown\n1"))
        for (wrong in listOf("3", "-1", "", "0,x", "0,9")) assertNull(wrong, pages("pdf\nshown\n$wrong"))
        assertNull(pages("pdf\nother\n0"))
        assertEquals(ViewReply.THUMB, ask(ViewAsk.THUMB, "shown\n2")!!.kind)
        for (wrong in listOf("shown\n3", "shown\nx", "other\n0")) assertEquals(wrong, ViewReply.NONE, ask(ViewAsk.THUMB, wrong)!!.kind)
    }

    @Test fun anEndlessPageGoesOverSheetBySheet() {
        val down = Notebook(id = "down", title = "Down", infiniteCanvas = true, pages = listOf(NotebookPage(template = "inf-lines:white:3:page",
            strokes = listOf(InkStroke("Pen", 0xFF1E2B28.toInt(), 3f, listOf(InkPoint(.2f, .2f, 1f), InkPoint(.8f, 2.4f, 1f)), engine = "jetpack-ink-v5")))))
        val free = down.copy(id = "free", pages = listOf(down.pages[0].copy(template = "inf-lines:white:3")))
        share.update(listOf(down, free), library, "down"); share.show(null); share.watching("Chrome")
        val notes = news().getValue(ViewReply.LIBRARY).getJSONArray("notes").let { list -> (0 until list.length()).map(list::getJSONObject).associateBy { it.getString("id") } }
        assertTrue(notes.getValue("down").getBoolean("endless")); assertFalse(notes.getValue("free").has("endless"))
        ask(ViewAsk.OPEN, "down")
        val note = news().getValue(ViewReply.NOTE)
        assertTrue(note.getBoolean("endless")); assertEquals(3, note.getJSONArray("pages").length())
        val sheets = (0..2).map { index -> page(index).body().use { BitmapFactory.decodeStream(it) } }
        assertEquals(1, sheets.map { it.width to it.height }.toSet().size)
        assertFalse("each sheet shows its own part", sheets[0].sameAs(sheets[1]))
        assertEquals(ViewReply.NONE, page(3).kind)
    }

    @Test fun aNotebookWithACoverShowsItAsABook() {
        val folder = File(context.filesDir, "media/browser-share-test").apply { mkdirs() }
        try {
            val own = File(folder, "secret-name.png").apply { outputStream().use { out -> android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out) } }
            fun told(note: Notebook): JSONObject {
                share.update(listOf(note), library, null); share.show(null)
                val text = share.news().first { it.kind == ViewReply.LIBRARY }.text(); assertFalse("secret" in text)
                return JSONObject(text).getJSONArray("notes").getJSONObject(0)
            }
            fun picture() = ask(ViewAsk.COVER, "shown")!!.let { assertEquals(ViewReply.THUMB, it.kind); val bytes = it.body().use { from -> from.readBytes() }; android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            assertFalse(told(shown).has("cover")); assertEquals(ViewReply.NONE, ask(ViewAsk.COVER, "shown")!!.kind)
            val drawn = told(shown.copy(cover = "art:coffee")).getString("cover")
            picture().run { assertEquals(360, width); assertEquals(509, height); assertEquals("a round corner", 0, android.graphics.Color.alpha(getPixel(width - 1, 0))) }
            assertTrue(drawn != told(shown.copy(coverImage = own.path)).getString("cover"))
            picture().getPixel(200, 250).let { assertTrue(android.graphics.Color.red(it) > 200 && android.graphics.Color.green(it) < 60) }
            assertFalse(told(shown.copy(cover = "art:coffee", infiniteCanvas = true)).has("cover")); assertEquals(ViewReply.NONE, ask(ViewAsk.COVER, "shown")!!.kind)
        } finally { folder.deleteRecursively() }
    }

    @Test fun onlyBooksAreTakenAndTheirNamesNeverLeaveTheFolder() {
        share.update(listOf(shown), library, null); share.show(null)
        for (name in listOf("photo.png", "book.pdf.exe", "pdf")) assertNull(name, share.expectBook(name, 10))
        assertNull(share.expectBook("huge.pdf", Long.MAX_VALUE / 4))
        val received = File(context.cacheDir, "exports/received").canonicalPath
        val file = share.expectBook("../../../databases/knotes.pdf", 3)!!
        assertTrue(file.canonicalPath.startsWith(received)); assertEquals("knotes.pdf", file.name)
        file.writeText("abc"); assertTrue(share.takeBook(file))
        assertEquals(listOf("knotes.pdf"), books); assertFalse(file.parentFile!!.exists())
    }

    @Test fun aFileBecomesWhatTheBrowserAskedForInItsFolder() {
        share.update(listOf(shown), library, null); share.show(null)
        fun about(name: String, how: String, folder: String? = null) = JSONObject().put("name", name).put("as", how).apply { if (folder != null) put("folder", folder) }.toString()
        fun add(about: String): Int { val file = share.expectFile(about, 3)!!; file.writeText("abc"); return share.takeFile(about, file).also { assertFalse(file.parentFile!!.exists()) } }
        assertTrue(JSONObject(share.news().first { it.kind == ViewReply.LIBRARY }.text()).getBoolean("add"))
        assertEquals(1, add(about("a.pdf", "book", "inner"))); assertEquals(1, add(about("a.pdf", "book", "gone")))
        assertEquals(listOf("inner", null), folders)
        assertEquals(1, add(about("a.docx", "notebook", "outer"))); assertEquals(1, add(about("b.pptx", "editable"))); assertEquals(1, add(about("c.folio", "folio"))); assertEquals(2, add(about("whole.folio", "folio")))
        assertEquals(listOf("a.docx false outer", "b.pptx true null", "c.folio false null", "whole.folio false null"), notebooks)
        for (wrong in listOf(about("a.docx", "book"), about("a.pdf", "folio"), about("a.exe", "notebook"), about("a.pdf", "other"), "{}", "a.pdf", "")) assertNull(wrong, share.expectFile(wrong, 3))
        val late = share.expectFile(about("late.docx", "notebook"), 3)!!.apply { writeText("abc") }
        share.update(listOf(shown), library, "shown"); share.changeAll(false)
        assertNull(share.expectFile(about("a.pdf", "book"), 3)); assertEquals(0, share.takeFile(about("late.docx", "notebook"), late)); assertEquals(4, notebooks.size)
    }

    private fun change(text: String) = ask(ViewAsk.CHANGE, text)!!.let { assertEquals(ViewReply.CHANGED, it.kind); it.index == 1 }

    @Test fun booksComeWithAllNotesOnly() {
        val folder = File(context.filesDir, "browser-share-test").apply { mkdirs() }
        try {
            val file = File(folder, "dune.pdf").apply { writeText("%PDF dune") }; val cover = File(folder, "dune.jpg").apply { writeText("cover") }
            val outside = File(context.cacheDir, "outside.pdf").apply { writeText("no") }
            fun book(id: String, path: String) = com.allient.folio.reader.ReaderDocument(id = id, title = "Dune", author = "Herbert", format = "pdf", path = path, coverPath = cover.path, contentHash = id, folderId = "inner", favorite = true, progress = .5)
            val all = listOf(book("dune", file.path), book("odd", outside.path), book("gone", file.path).copy(deletedAt = 4))
            share.update(listOf(shown), library, "shown", all); share.show(null); share.watching("Chrome")
            val list = news().getValue(ViewReply.LIBRARY)
            assertTrue(list.getBoolean("edit"))
            val told = list.getJSONArray("books"); assertEquals(2, told.length())
            told.getJSONObject(0).run { assertEquals("Herbert", getString("author")); assertEquals("inner", getString("folder")); assertTrue(getBoolean("favorite")); assertTrue(getBoolean("cover")); assertEquals(9, getLong("size")) }
            assertFalse(list.toString().contains(context.filesDir.path))
            assertEquals("cover", ask(ViewAsk.COVER, "dune")!!.text()); assertEquals("%PDF dune", ask(ViewAsk.FILE, "book\ndune")!!.text()); assertTrue(file.exists())
            assertEquals("[\"dune\",\"odd\"]", ask(ViewAsk.SEARCH, "herbert")!!.text())
            for (id in listOf("odd", "gone", "none")) assertEquals(id, ViewReply.NONE, ask(ViewAsk.FILE, "book\n$id")!!.kind)
            assertEquals("PK", ask(ViewAsk.FILE, "folio\nshown")!!.text().take(2)); assertEquals("%PDF", ask(ViewAsk.FILE, "pdf\nshown")!!.text().take(4))
            share.changeAll(false)
            assertFalse(news().getValue(ViewReply.LIBRARY).run { has("books") || has("edit") })
            for (what in listOf(ViewAsk.COVER to "dune", ViewAsk.FILE to "book\ndune", ViewAsk.FILE to "pdf\nother")) assertEquals(ViewReply.NONE, ask(what.first, what.second)!!.kind)
        } finally { folder.deleteRecursively() }
    }

    @Test fun aBrowserChangesTheLibraryOnlyWhenItSeesAllOfIt() {
        onMain { share.update(listOf(shown, other), library, "shown"); share.show("shown"); share.start() }
        val move = """{"do":"move","notes":["shown"]}"""
        assertFalse(change(move)); assertTrue(changes.isEmpty())
        onMain { share.changeAll(true) }
        assertTrue(change(move)); assertEquals(1, changes.size)
        assertFalse(change("{")); assertFalse(change("")); assertEquals(1, changes.size)
        onMain { share.stop() }
        assertFalse(change(move)); assertEquals(1, changes.size)
    }

    @Test fun aServerNobodyUsesEndsByItself() {
        val short = BrowserShare(context, { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }, NotebookFiles(context), idleMs = 700) { _, _ -> false }
        onMain { short.update(listOf(shown), library, null); short.show(null); short.start() }
        short.watching("Chrome"); Thread.sleep(1200); onMain { assertTrue(short.running) }
        short.left("Chrome"); Thread.sleep(300); onMain { assertTrue(short.running) }
        Thread.sleep(900); onMain { assertFalse(short.running) }
    }

    @Test fun aBrowserThatLeavesDuringAnotherOnesQuestionIsNotTakenForWatching() {
        val short = BrowserShare(context, { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }, NotebookFiles(context), idleMs = 700) { _, _ -> false }
        onMain { short.update(listOf(shown), library, null); short.show(null); short.start() }
        short.watching("First")
        val second = ask("Second", short); short.left("First")
        onMain { short.dismiss() }
        assertFalse(second.get(3, java.util.concurrent.TimeUnit.SECONDS))
        Thread.sleep(200); onMain { assertEquals(ShareState.Waiting, short.state) }
        Thread.sleep(1500); onMain { assertFalse(short.running) }
    }

    @Test fun closingTheOnlyNoteShownEndsTheSharing() = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        share.update(listOf(shown, other), library, "shown"); share.show("shown"); share.start()
        assertTrue(share.running)
        share.update(listOf(shown, other), library, "other")
        assertFalse(share.running)
    }

    private fun onMain(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)
    private fun ask(name: String, share: BrowserShare = this.share): java.util.concurrent.Future<Boolean> {
        val answer = java.util.concurrent.Executors.newSingleThreadExecutor().submit(java.util.concurrent.Callable { share.approve(name, "123456") { false } })
        val until = System.currentTimeMillis() + 3000
        while ((share.state as? ShareState.Asking)?.question?.computer != name && System.currentTimeMillis() < until) Thread.sleep(5)
        return answer
    }
    private fun tapYes() = onMain { (share.state as? ShareState.Asking)?.let { share.answer(it.question, true) } }

    @Test fun aSecondTapNeverAnswersTheNextQuestion() {
        onMain { share.update(listOf(shown), library, null); share.show(null); share.start() }
        val mine = ask("Mine"); tapYes(); Thread.sleep(300); assertFalse(mine.isDone)
        Thread.sleep(BrowserShare.READING_MS); tapYes(); assertTrue(mine.get(3, java.util.concurrent.TimeUnit.SECONDS))
        val stranger = ask("Stranger"); tapYes(); Thread.sleep(400); tapYes(); Thread.sleep(300)
        assertFalse(stranger.isDone)
        onMain { share.dismiss() }
        assertFalse(stranger.get(3, java.util.concurrent.TimeUnit.SECONDS)); assertTrue(share.running)
    }

    @Test fun aQuestionAfterTheEndStartsNothing() {
        onMain { share.update(listOf(shown), library, null); share.show(null); share.start(); share.stop() }
        assertFalse(share.approve("Late", "123456") { false }); assertFalse(share.open); assertFalse(share.running)
    }

    @Test fun callsThatWereDroppedDoNotHideWhoIsWatching() {
        onMain { share.update(listOf(shown), library, null); share.show(null); share.start() }
        share.watching("Chrome"); share.blocked()
        onMain { assertEquals(ShareState.Watching("Chrome"), share.state) }
    }

    @Test fun aLongBookNameKeepsItsKindAndNarrowingStopsABookOnItsWay() {
        share.update(listOf(shown), library, "shown"); share.show(null)
        val file = share.expectBook("b".repeat(140) + ".PDF", 3)!!
        assertTrue(file.name.endsWith(".pdf")); assertTrue(file.name.length <= 104)
        for (letter in listOf("क", "书", "😀")) share.expectBook(letter.repeat(140) + ".epub", 3)!!.let { it.writeText("abc"); assertTrue(it.name.endsWith(".epub")); assertTrue(share.takeBook(it)) }
        books.clear()
        file.writeText("abc"); share.changeAll(false)
        assertFalse(share.takeBook(file)); assertTrue(books.isEmpty()); assertFalse(file.exists())
    }

    @Test fun turningTheReaderKeepsSharingAndLeavingFolioEndsIt() {
        onMain { share.update(listOf(shown), library, null); share.show(null) }
        val screen = androidx.test.core.app.ActivityScenario.launch(ReaderActivity::class.java)
        onMain { share.start() }
        screen.recreate(); onMain { assertTrue(share.running) }
        screen.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); onMain { assertFalse(share.running) }
        screen.close()
    }
}
