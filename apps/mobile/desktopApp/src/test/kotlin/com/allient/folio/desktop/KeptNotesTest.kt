package com.allient.folio.desktop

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
import kotlin.test.assertNull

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
        })))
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

    @Test fun aDamagedPieceIsRefusedAndAskedForAgain() {
        val library = library("a"); kept.save(library)
        val page = stored.listFiles()!!.single { it.name != "index" }
        page.writeBytes(page.readBytes().also { it[40] = (it[40] + 1).toByte() })
        assertNull(kept.page(library.notes.single().outline.pages.single().second))
        assertFailsWith<IOException> { kept.load(media) }
    }
}
