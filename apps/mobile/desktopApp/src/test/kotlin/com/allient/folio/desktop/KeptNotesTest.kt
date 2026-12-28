package com.allient.folio.desktop

import com.allient.folio.BookMarks
import com.allient.folio.FeedHead
import com.allient.folio.FeedNews
import com.allient.folio.FeedOutline
import com.allient.folio.LibraryFeed
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.SharedLibrary
import com.allient.folio.home.LibrarySettings
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeptNotesTest {
    private val directory = createTempDirectory("folio-notes-test").toFile()
    private val media = File(directory, "media").apply { mkdirs() }
    private val stored = File(directory, "notes")
    private val kept = KeptNotes(stored, Random(3).nextBytes(32))
    @AfterTest fun clean() { directory.deleteRecursively() }

    /** What a tablet with one note would tell, with its pages put in [kept]. */
    private fun library(vararg pages: String): Mirrored {
        val feed = LibraryFeed { null }
        val now = SharedLibrary(listOf(Notebook(id = "n", title = "Secret title", pages = pages.map { NotebookPage(id = it, outline = "Secret $it") })), LibrarySettings(), null)
        val news = generateSequence { feed.next(now) }.toList()
        val outline = FeedOutline(news.first { it.kind == FeedNews.NOTE }.text)
        return Mirrored("Tablet", FeedHead(news[0].text), listOf(MirroredNote(outline, outline.pages.associate { (id, name) ->
            val bytes = feed.page(now, "n", id)!!; kept.putPage(name, bytes)
            name to MirroredPage(outline.page(bytes, media.path) { }, emptySet())
        }, media)))
    }
    private fun ids() = kept.load(media).notes.single().notebook.pages.map { it.id }

    @Test fun anUpdateThatStopsHalfwayLeavesTheOldNotesWhole() {
        kept.save(library("a", "b"))
        val next = library("a", "c") // its pages are written, the index is not
        assertEquals(listOf("a", "b"), ids())
        kept.save(next)
        assertEquals(listOf("a", "c"), ids()); assertEquals(3, stored.list()!!.size, "what is not used is gone")
        assertFalse(stored.walk().any { it.isFile && ("Secret" in it.readText(Charsets.ISO_8859_1) || "Secret" in it.name) })
    }

    private fun version(of: Mirrored, at: Long) = of.notes.single().let { note ->
        val text = note.outline.text.toByteArray(); kept.putPage(LibraryFeed.pageName(text), text)
        KeptVersion("n", at, 1, "Secret title", 1, LibraryFeed.pageName(text), note.names)
    }

    @Test fun earlierVersionsShareTheirPagesAndGoWhenTheyAreNotNeeded() {
        val old = library("a", "b"); val before = version(old, 5)
        val now = library("a", "c")
        assertEquals(1, kept.save(now, versions = listOf(before)).size)
        assertEquals(6, stored.list()!!.size, "index, list, a, b, c and the outline of the version")
        val again = kept.versions().single(); assertEquals(listOf<Any>("n", 5L, "Secret title"), listOf(again.note, again.at, again.title))
        assertEquals(listOf("a", "b"), kept.read(again, File(directory, "old"))!!.notebook.pages.map { it.id })
        assertEquals(listOf("a", "c"), ids())
        assertFalse(stored.walk().any { it.isFile && "Secret" in it.readText(Charsets.ISO_8859_1) })
        kept.save(now)
        assertTrue(kept.versions().isEmpty()); assertEquals(3, stored.list()!!.size); assertNull(kept.read(again, File(directory, "old")))
    }

    @Test fun thereIsRoomForSoManyVersions() {
        val now = library("a"); val one = version(now, 0)
        val many = List(KeptNotes.MAX_VERSIONS + 5) { KeptVersion("n", it.toLong(), 1, "t", 1, one.outline, one.names) }
        assertEquals(List(KeptNotes.MAX_VERSIONS) { it + 5L }, kept.save(now, versions = many).map { it.at })
        File(stored, "versions").writeText("damaged"); assertTrue(kept.versions().isEmpty())
    }

    @Test fun marksOfABookAreKeptAndMayBeMissing() {
        val text = """{"id":"b","title":"Secret book","marks":[]}"""; val name = LibraryFeed.pageName(text.toByteArray())
        val head = FeedHead("""{"folders":[],"notes":[],"books":[["b","$name"]]}""")
        kept.putPage(name, text.toByteArray()); kept.save(Mirrored("Tablet", head, books = mapOf(name to BookMarks(text))))
        assertEquals("Secret book", kept.load(media).books!!.single().title); assertNotNull(kept.book(name))
        assertFalse(stored.walk().any { it.isFile && "Secret" in it.readText(Charsets.ISO_8859_1) })
        stored.listFiles()!!.single { it.name != "index" }.delete()
        assertEquals(emptyList(), kept.load(media).books)
    }

    @Test fun aDamagedPieceIsRefusedAndAskedForAgain() {
        val library = library("a"); kept.save(library)
        val page = stored.listFiles()!!.single { it.name != "index" }
        page.writeBytes(page.readBytes().also { it[40] = (it[40] + 1).toByte() })
        assertNull(kept.page(library.notes.single().outline.pages.single().second))
        assertFailsWith<IOException> { kept.load(media) }
    }
}
