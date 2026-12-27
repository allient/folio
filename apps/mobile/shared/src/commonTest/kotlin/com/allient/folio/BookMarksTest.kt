package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookMarksTest {
    private val book = ReaderDocument("b", "Anatomy", "Vesalius", "pdf", path = "/data/secret.pdf", contentHash = "h", pageCount = 9)
    private fun mark(kind: AnnotationKind, anchor: String, quote: String = "", note: String = "") = ReaderAnnotation("a", "b", kind, anchor, quote, note, createdAt = 7)
    private fun write(marks: List<ReaderAnnotation>, ink: List<Int> = emptyList()) = BookMarks.write(book, ink) { marks.forEach(it) }

    @Test fun marksTravelWithTheirPlaceAndInkOnlyAsPages() {
        val text = write(listOf(mark(AnnotationKind.HIGHLIGHT, """{"page":2,"rects":[[0.125,0,1,1]]}""", "the \"heart\"", "why?"), mark(AnnotationKind.INK, """{"page":4,"points":[[0.75,0.5]]}"""),
            mark(AnnotationKind.BOOKMARK, """{"href":"c.xhtml","title":"Chapter 1","locations":{"position":12}}"""), mark(AnnotationKind.NOTE, "broken", note = "x")), listOf(4, 1, 4))
        assertFalse("0.75" in text || "0.125" in text || "/data/" in text)
        val read = BookMarks(text)
        assertEquals(listOf("b", "Anatomy", "Vesalius", "pdf", 9), listOf(read.id, read.title, read.author, read.format, read.pages))
        assertEquals(listOf("highlight", "bookmark", "note"), read.marks.map { it.kind })
        read.marks[0].run { assertEquals(listOf("the \"heart\"", "why?", 3, 7L), listOf(quote, note, page, at)) }
        read.marks[1].run { assertEquals(listOf<Any>("Chapter 1", 12, 0), listOf(chapter, position, page)) }
        assertEquals(listOf(2, 5), read.ink); assertFalse(read.more)
    }

    @Test fun aBookWithTooMuchIsCutAndSaysSo() {
        val long = BookMarks(write(listOf(mark(AnnotationKind.HIGHLIGHT, """{"page":0}""", "q".repeat(100_000)))))
        assertTrue(long.marks.single().run { cut && quote.length == BookMarks.MAX_TEXT })
        val many = BookMarks(write(List(BookMarks.MAX_MARKS + 1) { mark(AnnotationKind.HIGHLIGHT, """{"page":0}""", "q") }))
        assertTrue(many.more && many.marks.size == BookMarks.MAX_MARKS)
        val text = write(List(BookMarks.MAX_MARKS) { mark(AnnotationKind.HIGHLIGHT, """{"page":0}""", "\u0001".repeat(8000)) })
        assertTrue(BookMarks(text).more && text.length < BookMarks.MAX_BYTES)
    }

    /** As Folio 1.0.62 on a computer reads [FeedNews.HEAD], copied from it. */
    private class OldFeedHead(val text: String) {
        val folders: List<NoteFolder> = LibrarySettingsJson.read(text).folders
        val notes: List<String> = NotebookJsonReader().metadata(text).optArray("notes")?.let { ids -> List(ids.length) { ids.getString(it) } }.orEmpty()
    }

    @Test fun anOlderComputerIsToldNothingItDoesNotKnow() {
        val feed = LibraryFeed { null }
        var marks = "one"; val note = Notebook(id = "n", title = "N")
        fun library() = SharedLibrary(listOf(note), LibrarySettings(listOf(NoteFolder("f", "F"))), "n", books = listOf(marks.let { now -> SharedBook("b", LibraryFeed.pageName(now.encodeToByteArray())) { now } }), suggestions = true)
        val first = library()
        val news = generateSequence { feed.next(first) }.toList()
        // It hangs up on any other kind.
        assertTrue(news.all { it.kind in FeedNews.HEAD..FeedNews.DONE })
        OldFeedHead(news.first().text).let { assertEquals(listOf("f") to listOf("n"), it.folders.map { folder -> folder.id } to it.notes) }
        FeedHead(news.first().text).let { assertEquals("b" to LibraryFeed.pageName("one".encodeToByteArray()), it.books!!.single()); assertTrue(it.suggestions) }
        assertEquals("one", feed.book(first, "b")!!.decodeToString()); assertNull(feed.book(first, "other"))
        marks = "two"; val second = library()
        assertEquals(listOf(FeedNews.HEAD, FeedNews.DONE), generateSequence { feed.next(second) }.map { it.kind }.toList())
    }

    @Test fun anOlderTabletHasNoBooksAndTakesNoSuggestions() {
        FeedHead("""{"folders":[],"notes":["n"]}""").let { assertNull(it.books); assertFalse(it.suggestions) }
        val feed = LibraryFeed { null }
        assertEquals("""{"folders":[],"notes":[]}""", feed.next(SharedLibrary(emptyList(), LibrarySettings(), null))!!.text)
    }
}
