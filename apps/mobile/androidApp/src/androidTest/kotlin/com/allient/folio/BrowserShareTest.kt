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
    private val share = BrowserShare(context, { it() }, NotebookFiles(context)) { books += it.name; true }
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

    @Test fun closingTheOnlyNoteShownEndsTheSharing() = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        share.update(listOf(shown, other), library, "shown"); share.show("shown"); share.start()
        assertTrue(share.running)
        share.update(listOf(shown, other), library, "other")
        assertFalse(share.running)
    }
}
