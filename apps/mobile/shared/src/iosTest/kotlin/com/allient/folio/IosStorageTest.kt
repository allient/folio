package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.PdfMarkRect
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSTemporaryDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosStorageTest {
    private val directory = NSTemporaryDirectory() + "folio-test-" + newId()
    private val database = "$directory/knotes-reader.db"

    private fun books(): IosBooks {
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        return IosBooks("$directory/books", database)
    }

    private fun sourcePdf() = "$directory/source.pdf".also { FileSystem.SYSTEM.write(it.toPath()) { writeUtf8("%PDF-1.4") } }

    @AfterTest fun clean() = FileSystem.SYSTEM.deleteRecursively(directory.toPath())

    @Test fun anImportedBookItsPageAndItsMarksSurviveReopening() {
        val first = books()
        assertTrue(first.import(sourcePdf(), "Anatomy", 5, null))
        val id = first.documents.single().id
        first.progress(id, 2, 5)
        first.toggleBookmark(id, 2, "Page 3")
        first.mark(id, 1, listOf(PdfMarkRect(72f, 712f, 180f, 690f)), "Anatomy", underline = false)

        val reopened = books()
        assertEquals(2, reopened.savedPage(id))
        assertEquals(.5, reopened.documents.single().progress)
        assertEquals(listOf(AnnotationKind.BOOKMARK, AnnotationKind.HIGHLIGHT), reopened.annotations(id).map { it.kind })
        assertEquals(PdfMarkRect(72f, 712f, 180f, 690f), reopened.rects(reopened.annotations(id)[1]).single())
    }

    @Test fun togglingABookmarkTwiceRemovesItAndDeletingForeverTakesTheFileAndMarks() {
        val books = books()
        books.import(sourcePdf(), "Anatomy", 5, null)
        val id = books.documents.single().id
        books.toggleBookmark(id, 0, "Page 1")
        books.toggleBookmark(id, 0, "Page 1")
        assertTrue(books.annotations(id).isEmpty())
        books.toggleBookmark(id, 1, "Page 2")
        val path = books.filePath(id)!!

        books.deleteForever(listOf(id))
        assertEquals(1, books.documents.size, "Only a book in Trash can be deleted for good")
        books.trash(id)
        books.deleteForever(listOf(id))
        assertTrue(books.documents.isEmpty())
        assertTrue(books.annotations(id).isEmpty())
        assertFalse(FileSystem.SYSTEM.exists(path.toPath()))
        assertNull(books.filePath(id))
    }

    @Test fun aMissingSourceImportsNothing() {
        val books = books()
        assertFalse(books.import("$directory/absent.pdf", "Gone", 1, null))
        assertTrue(books.documents.isEmpty())
    }

    @Test fun notebookRowsKeepPagesTextAndPaperAcrossReopening() {
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        val backend = IosLibraryBackend("$directory/knotes.db")
        val page = NotebookPage(template = "grid", paperColor = "beige", texts = listOf(InkText(text = "Heart", x = .2f, y = .3f)))
        val note = Notebook(title = "Notes", pages = listOf(page, NotebookPage()))
        assertTrue(backend.adopt(backend.read()!!), "A library is saved only after it was read")
        backend.submit(listOf(note), LibrarySettings())
        assertNull(backend.flush())

        val loaded = IosLibraryBackend("$directory/knotes.db").read()!!.notebooks.single()
        assertEquals(listOf(page.id, note.pages[1].id), loaded.pages.map { it.id })
        assertEquals("beige", loaded.pages[0].paperColor)
        assertEquals("Heart", loaded.pages[0].texts.single().text)
    }
}
