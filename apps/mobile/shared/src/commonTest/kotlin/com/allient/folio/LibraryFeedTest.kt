package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryFeedTest {
    private val age = mutableMapOf("/data/a.png" to "1", "/data/f.ttf" to "1")
    private val feed = LibraryFeed { age[it] }
    private val picture = NotebookPage(id = "p1", images = listOf(InkImage(path = "/data/a.png", x = 0f, y = 0f, width = 1f, height = 1f)),
        texts = listOf(InkText(text = "hé", x = 0f, y = 0f, fontFiles = listOf("/data/f.ttf", "/data/gone.ttf"))))
    private val one = Notebook(id = "one", title = "One", updatedAt = 1, pages = listOf(picture, NotebookPage(id = "p2")), attachments = listOf(NoteAttachment(name = "voice", path = "/data/voice.m4a", mimeType = "audio/mp4")))
    private val two = Notebook(id = "two", title = "Two", updatedAt = 2, pages = listOf(NotebookPage(id = "q")))
    private val gone = Notebook(id = "gone", title = "Gone", deletedAt = 3)
    private val settings = LibrarySettings(listOf(NoteFolder("f", "Folder"), NoteFolder("t", "Trashed", deletedAt = 4)))

    private fun library(vararg notes: Notebook, live: String? = null) = SharedLibrary(notes.toList(), settings, live)
    private fun news(now: SharedLibrary) = generateSequence { feed.next(now) }.toList()
    private fun List<FeedNews>.outlines() = filter { it.kind == FeedNews.NOTE }.map { FeedOutline(it.text) }

    @Test fun theFirstTimeEverythingIsToldTheOpenNoteFirstAndNothingFromTrash() {
        val all = news(library(one, two, gone, live = "one"))
        assertEquals(listOf(FeedNews.HEAD, FeedNews.LIVE, FeedNews.NOTE, FeedNews.NOTE, FeedNews.DONE), all.map { it.kind })
        val head = FeedHead(all[0].text)
        assertEquals(listOf("one", "two"), head.notes); assertEquals(listOf("f"), head.folders.map { it.id })
        FeedLive(all[1].text).let { assertEquals("one" to "p1", it.note to it.page) }
        assertEquals(listOf("one", "two"), all.outlines().map { it.note.id })
        assertFalse("voice" in all[2].text || "/data/" in all[2].text)
        assertNull(FeedLive(news(library(one, two, gone, live = "gone")).first { it.kind == FeedNews.LIVE }.text).note)
    }

    @Test fun onlyWhatChangedIsToldAndUnchangedPagesKeepTheirNames() {
        val first = news(library(one, two)).outlines().first { it.note.id == "one" }
        assertTrue(news(library(one, two)).isEmpty())
        val changed = one.copy(updatedAt = 5, pages = listOf(one.pages[0], one.pages[1].copy(outline = "New")))
        val next = news(library(changed, two))
        assertEquals(listOf(FeedNews.NOTE, FeedNews.DONE), next.map { it.kind })
        val second = next.outlines().single()
        assertEquals(first.pages[0], second.pages[0]); assertNotEquals(first.pages[1], second.pages[1])
        assertEquals(listOf("one"), FeedHead(news(library(changed)).first().text).notes)
        // Another device, or the same one later: the names are the same.
        val later = LibraryFeed { age[it] }.let { other -> generateSequence { other.next(library(one)) }.toList() }.outlines().single()
        assertEquals(first.pages, later.pages)
    }

    @Test fun whatTheHandwritingSaysTravelsWithoutItsPages() {
        fun read(vararg pages: Pair<String, String>) = SharedLibrary(listOf(one, two), settings, null, mapOf("one" to mapOf(*pages)))
        val before = news(library(one, two)).outlines().first { it.note.id == "one" }
        assertTrue(before.handwriting.isEmpty())
        val next = news(read("p2" to "buy \"milk\"", "p1" to " ", "old" to "gone")).outlines().single()
        assertEquals(mapOf("p2" to "buy \"milk\""), next.handwriting); assertEquals(before.pages, next.pages, "no page is sent again")
        assertTrue(news(read("p2" to "buy \"milk\"", "p1" to " ", "old" to "gone")).isEmpty())
        assertTrue(news(library(one, two)).outlines().single().handwriting.isEmpty(), "turned off")
    }

    @Test fun pagesComeWholeWithTheirFilesUnderSafeNames() {
        val now = library(one, two)
        val outline = news(now).outlines().first { it.note.id == "one" }
        val bytes = feed.page(now, "one", "p1")!!
        assertEquals(outline.pages[0].second, LibraryFeed.pageName(bytes)); assertFalse("/data/" in bytes.decodeToString())
        val files = mutableListOf<String>()
        val read = outline.page(bytes, "/media") { files += it }
        assertEquals("hé", read.texts.single().text); assertTrue(read.images.single().path.removePrefix("/media/") in files)
        assertEquals(setOf("/data/a.png", "/data/f.ttf"), files.map { feed.file(now, it) }.toSet())
        // The same picture edited in its place gets another name.
        age["/data/a.png"] = "2"
        val again = LibraryFeed { age[it] }.let { other -> generateSequence { other.next(now) }.toList() }.outlines().first { it.note.id == "one" }
        assertNotEquals(outline.pages[0], again.pages[0])
    }

    @Test fun aCoverTravelsAndAnOwnPictureOnlyByItsName() {
        age["/data/cover.jpg"] = "1"
        val own = one.copy(coverImage = "/data/cover.jpg")
        val before = news(library(one, two)).outlines().first { it.note.id == "one" }; assertNull(before.cover)
        val told = news(library(own, two)).also { all -> assertFalse(all.any { "/data/" in it.text }) }.outlines().single()
        assertEquals(before.pages, told.pages, "no page is sent again")
        assertEquals("/data/cover.jpg", feed.file(library(own, two), told.cover!!))
        assertNull(feed.file(library(own.copy(deletedAt = 9), two), told.cover!!))
        // Another cover: the picture is not given any more.
        val drawn = one.copy(cover = "art:coffee"); val next = news(library(drawn, two)).outlines().single()
        assertEquals("art:coffee" to null, next.note.cover to next.cover); assertNull(feed.file(library(drawn, two), told.cover!!))
        assertNull(news(library(one.copy(coverImage = "/data/lost.jpg"), two)).outlines().single().cover)
        assertFails { FeedOutline("""{"note":{"id":"n"},"pages":[],"cover":"../x"}""") }
    }

    @Test fun nothingIsGivenThatIsNotShared() {
        val files = mutableListOf<String>()
        feed.begin()
        news(library(one, two)).outlines().first { it.note.id == "one" }.page(feed.page(library(one), "one", "p1")!!, "/m") { files += it }
        val trashed = library(one.copy(deletedAt = 9), two)
        assertNull(feed.page(trashed, "one", "p1")); assertNull(feed.file(trashed, files.first())); assertNull(feed.page(trashed, "two", "p1"))
        assertNull(feed.file(library(one), "/data/voice.m4a"))
    }

    @Test fun aPathFromTheOtherSideIsNeverUsed() {
        val outline = FeedOutline("""{"note":{"id":"n","title":"x"},"pages":[["p","${"a".repeat(32)}"]]}""")
        val page = outline.page("""{"id":"p","images":[{"path":"../../../etc/passwd"},{"path":"/etc/passwd"}]}""".encodeToByteArray(), "/media") { error("asked for $it") }
        assertTrue(page.images.all { it.path.isEmpty() })
        assertFails { FeedOutline("""{"note":{"id":"n"},"pages":[["p","../x"]]}""") }
    }

    @Test fun hostileNestingIsAnOrdinaryRefusal() {
        for (deep in listOf("{\"a\":" + "[".repeat(300_000), "{\"a\":".repeat(300_000)))
            assertFailsWith<JsonFormatException> { FeedHead(deep) }
        assertEquals(listOf("n"), FeedHead("{\"a\":" + "[".repeat(100) + "]".repeat(100) + ",\"notes\":[\"n\"]}").notes)
    }
}
