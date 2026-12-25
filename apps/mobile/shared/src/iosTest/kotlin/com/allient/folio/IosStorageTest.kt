package com.allient.folio

import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import com.allient.folio.home.LibrarySettings
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.PdfMarkRect
import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderAnnotation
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

    // A library saves on its own queue, which may still be writing: the scratch directory is left to the system then.
    @AfterTest fun clean() { runCatching { FileSystem.SYSTEM.deleteRecursively(directory.toPath()) } }

    @Test fun anImportedBookItsPageAndItsMarksSurviveReopening() {
        val first = books()
        assertTrue(first.import(sourcePdf(), "Anatomy", 5, null))
        val id = first.documents.single().id
        first.progress(id, 2, 5)
        first.toggleBookmark(id, 2, "Page 3")
        first.mark(id, 1, listOf(PdfMarkRect(72f, 712f, 180f, 690f)), "Anatomy", underline = false, color = -10150, style = "solid")
        first.mark(id, 2, listOf(PdfMarkRect(72f, 712f, 180f, 690f)), "Wave", underline = true, color = -7354381, style = "wavy")
        first.annotations(id).first { it.quote == "Wave" }.let { wave ->
            assertEquals("wavy", first.underlineStyle(wave))
            assertEquals(-7354381, wave.color)
            assertEquals(1, first.rects(wave).size)
            first.removeAnnotation(wave.id)
        }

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

    @Test fun aRestoredBookGetsItsFileBackWhenTheSameFileIsImported() {
        val books = books()
        val hash = "d9ed31d8c7b1c5c9a04e5d0e74c2a8a0b0c3b3c0f2a1a1f0a5b5b1c2d3e4f506"
        val source = sourcePdf()
        // The hash Android would have written for these bytes.
        books.import(source, "Probe", 1, null)
        val real = books.documents.single().contentHash
        assertEquals(64, real.length)
        books.trash(books.documents.single().id)
        books.deleteForever(books.documents.map { it.id })

        val book = ReaderDocument(id = "a", title = "Anatomy", format = "pdf", path = "", contentHash = real, locator = "{\"page\":3}", progress = .75)
        val mark = ReaderAnnotation("m", "a", AnnotationKind.BOOKMARK, "{\"page\":3}", createdAt = 1, updatedAt = 1)
        val other = book.copy(id = "b", contentHash = hash)
        books.restore(listOf(ImportedBook(book, listOf(mark)), ImportedBook(other, emptyList())))
        books.restore(listOf(ImportedBook(book, listOf(mark))))

        assertEquals(2, books.documents.size, "Restoring twice must not duplicate a book")
        val restored = books.documents.first { it.contentHash == real }
        assertNull(books.filePath(restored.id))
        assertTrue(books.import(source, "Renamed", 5, null))

        assertEquals(2, books.documents.size)
        assertEquals("Anatomy", books.documents.first { it.contentHash == real }.title)
        assertTrue(books.filePath(restored.id) != null)
        assertEquals(3, books.savedPage(restored.id))
        assertEquals(1, books.annotations(restored.id).size)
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

    @Test fun writingOnAPageKeepsItsShapesNotesAndTables() {
        val library = IosLibrary("$directory/objects.db", books())
        library.start()
        // The load finishes on the main queue, which a test has to turn itself.
        repeat(100) { if (library.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = library.createNotebook("Objects", null, "ruled")
        fun page() = library.notebook(id)!!.pages.single()
        library.addShape(id, page().id, "Cube", 1)
        library.addSticky(id, page().id, "note")
        library.addTable(id, page().id, 2, 3)
        library.saveStrokes(id, page().id, listOf(NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .1f, 1f), InkPoint(.2f, .2f, 1f)))))
        assertEquals(1, library.strokes(id, page().id).size)
        assertEquals(2, page().strokes.size)
        library.saveStrokes(id, page().id, emptyList())
        assertEquals("shape-v1", page().strokes.single().engine)
        library.setText(id, page().id, page().blocks.first().id, "edited")
        assertEquals("edited", page().blocks.first().text)
        library.removeObject(id, page().id, page().strokes.single().id)
        assertEquals(0, page().strokes.size)
        assertEquals(2, page().blocks.size)
    }

    @Test fun stampsCoversGradesAndImportedTextBecomeSavedPages() {
        val library = IosLibrary("$directory/study.db", books())
        library.start()
        repeat(100) { if (library.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = library.createTextNotebook("Book", "no-such-folder", listOf(listOf("a", "b", "c"), listOf("d")), 2, .1f)!!
        val note = library.notebook(id)!!
        assertEquals(listOf("a\nb", "c", "d"), note.pages.map { it.texts.single().text })
        assertNull(note.folderId)
        val page = note.pages.first().id
        fun first() = library.notebook(id)!!.pages.first()
        library.addStamp(id, page, "heart")
        assertEquals("shape-v1", first().strokes.single().engine)
        library.addCover(id, page, .5f, .5f, .5f, .5f)
        assertTrue(first().blocks.isEmpty(), "A tap adds no cover")
        library.addCover(id, page, .1f, .1f, .5f, .3f)
        library.gradeCover(id, page, first().blocks.single().id, 2, 100)
        assertTrue(first().blocks.single().review.isNotEmpty())
        // Graded Good on day 100: asked again the next day, not before.
        assertTrue(library.dueCards(id, 100).isEmpty())
        assertEquals(first().blocks.single().id, library.dueCards(id, 101).single().id)
        // A dimension line says its length (240 of the page's 600 units of 210 mm), label lines number themselves.
        fun labels() = first().texts.map { it.text }.drop(1)
        library.addShape(id, page, "Dimension", 1)
        library.addShape(id, page, "Leader", 1)
        library.addShape(id, page, "Leader", 1)
        assertEquals(listOf("84 mm", "1", "2"), labels())
        assertNull(library.createTextNotebook("Empty", null, listOf(emptyList()), 2, .1f))
    }

    @Test fun recordingsTimeInkWritingBecomesTextAndGroupsMoveTogether() {
        val library = IosLibrary("$directory/more.db", books())
        library.start()
        repeat(100) { if (library.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = library.createNotebook("More", null, "ruled")
        fun page() = library.notebook(id)!!.pages.single()
        val line = NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .2f, 1f), InkPoint(.3f, .25f, 1f)))
        library.recordingStarted()
        NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05))
        library.saveStrokes(id, page().id, listOf(line))
        val source = "$directory/take.m4a"
        FileSystem.SYSTEM.write(source.toPath()) { writeUtf8("x") }
        library.addRecording(id, source, "take")
        val recording = library.recordings(id).single()
        assertEquals(1, library.unwritten(id, page().id, recording.id, 0).size)
        assertTrue(library.unwritten(id, page().id, recording.id, 600_000).isEmpty())
        FileSystem.SYSTEM.delete(recording.path.toPath())

        val ids = library.writingIds(id, page().id)
        assertTrue(library.replaceWriting(id, page().id, ids, "Heart", 0f).isNotEmpty())
        assertTrue(page().strokes.isEmpty())
        assertEquals("Heart", page().texts.single().text)
        library.undoReplace()
        assertEquals(ids, page().strokes.map { it.id })
        assertTrue(page().texts.isEmpty())

        library.addSticky(id, page().id, "a")
        library.addShape(id, page().id, "Cube", 1)
        val chosen = listOf(page().blocks.single().id, page().strokes.last().id)
        val x = page().blocks.single().x
        library.moveObjects(id, page().id, chosen, .1f, 0f)
        assertEquals(x + .1f, page().blocks.single().x, .001f)
        library.removeObjects(id, page().id, chosen)
        assertTrue(page().blocks.isEmpty())
        assertEquals(ids, page().strokes.map { it.id })
    }

    @Test fun objectsLeaveTheFirstPageOnlyOnACanvas() {
        val core = IosLibrary("$directory/edges.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        for (endless in listOf(false, true)) {
            val id = core.createNotebook("Edges", null, "ruled")
            core.editNote(id) { it.copy(infiniteCanvas = endless) }
            fun block() = core.notebook(id)!!.pages.single().blocks.single()
            core.addSticky(id, core.notebook(id)!!.pages.single().id, "")
            val start = block()
            core.moveObjects(id, core.notebook(id)!!.pages.single().id, listOf(start.id), -2f, 3f)
            assertEquals(if (endless) start.x - 2 else 0f, block().x, .001f)
            assertEquals(if (endless) start.y + 3 else 1 - start.height, block().y, .001f)
        }
    }

    @Test fun objectMenusStyleReorderPasteAndUndo() {
        val core = IosLibrary("$directory/menus.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = core.createNotebook("Menus", null, "ruled")
        fun page() = core.notebook(id)!!.pages.single()
        val steps = mutableListOf<Pair<NotebookPage, NotebookPage>>()
        core.onPageEdited = { _, before, after -> steps += before to after }
        fun undo() = steps.removeAt(steps.lastIndex).let { (before, after) -> core.undoPageEdit(id, before, after); steps.removeAt(steps.lastIndex); Unit }

        val text = core.addText(id, page().id, "Hi")
        core.styleText(id, page().id, text, 30f, -1, true, false, true, "Center", 1.5f)
        page().texts.single().let { assertTrue(it.bold && it.underline && !it.italic); assertEquals("Center", it.alignment); assertEquals(30f, it.size) }

        core.addTable(id, page().id, 2, 2)
        val table = page().blocks.single().id
        core.changeCells(id, page().id, table, "row-below", 1, 0, 1, 1)
        core.changeCells(id, page().id, table, "merge", 0, 0, 1, 1)
        assertEquals(3, page().blocks.single().rows.size)
        assertEquals(listOf(listOf(0, 0, 1, 1)), page().blocks.single().merges)
        undo()
        assertTrue(page().blocks.single().merges.isEmpty(), "Undo takes back only the last change")

        core.reorder(id, page().id, text, "Back")
        assertEquals(text, (PageOrder.objects(page(), "ink").first() as InkText).id)

        core.addShape(id, page().id, "Rectangle", 1)
        val shape = page().strokes.single().id
        core.styleShape(id, page().id, shape, 0xFFFF0000.toInt(), 5f, "dashed", false, false, 0xFF00FF00.toInt())
        page().strokes.single().let { assertTrue(it.filled, "No border leaves the fill on"); assertEquals("dashed", it.lineStyle); assertEquals(0, it.color ushr 24) }

        core.clipObjects(id, page().id, listOf(text, shape))
        val pasted = core.pasteObjects(id, page().id)
        assertEquals(2, pasted.size)
        assertEquals(2, page().texts.size)
        core.removeObjects(id, page().id, pasted)
        undo()
        assertEquals(2, page().texts.size)

        // Ink written after a page was cleared stays when the clearing is undone.
        fun line(y: Float) = NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, y, 1f), InkPoint(.3f, y, 1f)))
        core.saveStrokes(id, page().id, listOf(line(.1f)))
        core.clearPage(id, page().id, "")
        assertTrue(core.strokes(id, page().id).isEmpty() && page().texts.isEmpty() && page().blocks.isNotEmpty())
        core.saveStrokes(id, page().id, listOf(line(.5f)))
        undo()
        assertEquals(2, core.strokes(id, page().id).size)
        assertEquals(2, page().texts.size)
    }

    @Test fun penInkIsChosenTaggedScaledAndTurnedTogether() {
        val core = IosLibrary("$directory/ink.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = core.createNotebook("Ink", null, "ruled")
        fun page() = core.notebook(id)!!.pages.single()
        fun line(y: Float) = NativeStroke("Pen", -1, 2f, listOf(InkPoint(.2f, y, 1f), InkPoint(.4f, y, 1f)))
        core.saveStrokes(id, page().id, listOf(line(.2f), line(.4f), line(.8f)))
        core.addShape(id, page().id, "Rectangle", 1)

        assertEquals(3, core.allPenInk(id, page().id).size, "Drawn shapes are objects, not ink")
        val chosen = core.penInkInside(id, page().id, floatArrayOf(.1f, .1f, .5f, .1f, .5f, .5f, .1f, .5f))
        assertEquals(page().strokes.take(2).map { it.id }, chosen)
        assertTrue(core.penInkInside(id, page().id, floatArrayOf(.1f, .1f)).isEmpty())
        assertTrue(loopHolds(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), .2f, .2f) && !loopHolds(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f), .8f, .8f))

        core.tagInk(id, page().id, chosen, " exam ")
        core.tagInk(id, page().id, chosen, "exam")
        assertEquals(listOf(listOf("exam"), listOf("exam"), emptyList()), page().strokes.take(3).map { it.tags })

        core.scaleGroup(id, page().id, chosen, 2f, .3f, .3f)
        page().strokes[0].let { assertEquals(.1f, it.points[0].x, .001f); assertEquals(.1f, it.points[0].y, .001f); assertEquals(4f, it.width, .001f) }
        assertEquals(.8f, page().strokes[2].points[0].y, .001f)

        // Half a turn about the middle of both lines swaps them; each about its own middle would leave them in place.
        core.turn(id, page().id, chosen, 180f)
        assertEquals(.5f, page().strokes[0].points[0].y, .001f)
        assertEquals(.1f, page().strokes[1].points[0].y, .001f)
        core.mirror(id, page().id, chosen, true)
        assertEquals(.1f, page().strokes[0].points[0].y, .001f)
    }

    @Test fun aStickyNoteMovesToTheNextPageWithWhatRestsOnIt() {
        val core = IosLibrary("$directory/move.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Move", null, "ruled")
        core.addPage(noteId)
        fun pages() = core.notebook(noteId)!!.pages
        val first = pages().first().id
        core.addSticky(noteId, first, "note")
        val block = pages().first().blocks.single()
        core.saveStrokes(noteId, first, listOf(NativeStroke("Pen", -1, 2f,
            listOf(InkPoint(block.x + .01f, block.y + .01f, 1f), InkPoint(block.x + .02f, block.y + .02f, 1f)))))
        assertTrue(!core.moveToPage(noteId, first, listOf(block.id), -1))
        assertTrue(core.moveToPage(noteId, first, listOf(block.id), 1))
        assertTrue(pages().first().blocks.isEmpty() && pages().first().strokes.isEmpty())
        assertEquals(block.id, pages()[1].blocks.single().id)
        assertEquals(1, pages()[1].strokes.size)
    }

    @Test fun writingBecomesLettersOfInkAndComesBackOnUndo() {
        val core = IosLibrary("$directory/letters.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Letters", null, "ruled")
        val page = { core.notebook(noteId)!!.pages.single() }
        core.saveStrokes(noteId, page().id, listOf(NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .1f, 1f), InkPoint(.3f, .2f, 1f)))))
        val written = page().strokes.map { it.id }
        fun square(a: Float, b: Float) = listOf(InkPoint(a, a, 1f), InkPoint(b, a, 1f), InkPoint(b, b, 1f), InkPoint(a, b, 1f))
        assertTrue(core.replaceWithLetters(noteId, page().id, written, listOf(listOf(square(.1f, .4f), square(.2f, .3f)))))
        val letter = page().strokes.single()
        assertEquals("fill-cut-v1", letter.engine)
        assertTrue(letter.filled)
        assertEquals(12, letter.points.size)
        core.undoReplace()
        assertEquals(written, page().strokes.map { it.id })
    }

    @Test fun fillColoursTheClosedShapeUnderTheTapOnly() {
        val core = IosLibrary("$directory/fill.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Fill", null, "ruled")
        val page = { core.notebook(noteId)!!.pages.single() }
        val closed = listOf(InkPoint(.1f, .1f, 1f), InkPoint(.4f, .1f, 1f), InkPoint(.4f, .4f, 1f), InkPoint(.1f, .4f, 1f), InkPoint(.1f, .101f, 1f))
        val open = listOf(InkPoint(.6f, .6f, 1f), InkPoint(.9f, .6f, 1f), InkPoint(.9f, .9f, 1f))
        core.saveStrokes(noteId, page().id, listOf(NativeStroke("Pen", -1, 2f, closed), NativeStroke("Pen", -1, 2f, open)))
        assertFalse(core.fillAt(noteId, page().id, .5f, .2f, 0x7F00FF00))
        assertFalse(core.fillAt(noteId, page().id, .85f, .7f, 0x7F00FF00))
        assertTrue(core.fillAt(noteId, page().id, .2f, .2f, 0x7F00FF00))
        val (square, line) = page().strokes
        assertTrue(square.filled)
        assertEquals(0x7F00FF00, square.fillColor)
        assertFalse(line.filled)
    }

    @Test fun findPagesReadsTextNotesAndOutline() {
        val core = IosLibrary("$directory/find.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Find", null, "ruled")
        val page = core.notebook(noteId)!!.pages.first().id
        core.addSticky(noteId, page, "Check the aorta")
        core.setOutline(noteId, page, "Valves")
        assertEquals(listOf(page), core.findPages(noteId, "AORTA"))
        assertEquals(listOf(page), core.findPages(noteId, "valves"))
        assertTrue(core.findPages(noteId, "liver").isEmpty())
        core.addTag(noteId, " exam ")
        core.addTag(noteId, "exam")
        assertEquals(listOf("exam"), core.notebook(noteId)!!.tags.toList())
        core.removeTag(noteId, "exam")
        assertTrue(core.notebook(noteId)!!.tags.isEmpty())
    }

    @Test fun lockedAndHiddenLayersSurviveTheCanvas() {
        val core = IosLibrary("$directory/layers.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Layers", null, "ruled")
        fun current() = core.notebook(noteId)!!.pages.first()
        val page = current().id
        core.saveStrokes(noteId, page, listOf(NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .1f, 1f), InkPoint(.2f, .2f, 1f)))))
        core.addLayer(noteId, page)
        val top = current().layers.last().id
        core.addText(noteId, page, "on top")
        assertEquals(top, current().texts.single().layerId)
        core.setLayer(noteId, page, "ink", "Base", visible = true, locked = true)
        assertTrue(core.strokes(noteId, page).isEmpty())
        assertEquals(1, core.visibleStrokes(noteId, page).size)
        core.saveStrokes(noteId, page, emptyList())
        assertEquals(1, current().strokes.size)
        core.setLayer(noteId, page, top, "Top", visible = false, locked = false)
        assertTrue(current().layers.last().visible)
        core.deleteLayer(noteId, page, top)
        assertEquals(2, current().layers.size)
        core.setLayer(noteId, page, "ink", "Base", visible = false, locked = false)
        assertTrue(core.visibleStrokes(noteId, page).isEmpty())
        core.deleteLayer(noteId, page, "ink")
        assertEquals(listOf(top), current().layers.map { it.id })
        assertTrue(current().strokes.isEmpty())
    }

    @Test fun erasedPiecesKeepTheirLayerAndNewInkGoesOnTheActiveOne() {
        val core = IosLibrary("$directory/pieces.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val noteId = core.createNotebook("Pieces", null, "ruled")
        fun current() = core.notebook(noteId)!!.pages.first()
        fun line(y: Float, end: Float = .8f) = NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, y, 1f), InkPoint(end, y, 1f)))
        val page = current().id
        core.saveStrokes(noteId, page, listOf(line(.1f)))
        core.addLayer(noteId, page)
        val top = current().layers.last().id
        assertEquals("ink", core.strokes(noteId, page).single().layerId)

        val piece = line(.1f, end = .3f).also { it.layerId = "ink" }
        core.saveStrokes(noteId, page, listOf(piece, line(.5f)))
        assertEquals(listOf("ink", top), current().strokes.sortedBy { it.points.first().y }.map { it.layerId })
    }

    @Test fun timePausedIsNotCountedInARecording() {
        val core = IosLibrary("$directory/paused.db", books())
        core.start()
        fun wait(seconds: Double) = NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(seconds))
        repeat(100) { if (core.loading) wait(.05) }
        val id = core.createNotebook("Paused", null, "ruled")
        val page = core.notebook(id)!!.pages.single().id
        core.recordingStarted()
        core.recordingPaused(true)
        wait(1.0)
        core.recordingPaused(false)
        core.saveStrokes(id, page, listOf(NativeStroke("Pen", -1, 2f, listOf(InkPoint(.1f, .2f, 1f), InkPoint(.3f, .25f, 1f)))))
        val source = "$directory/paused.m4a"
        FileSystem.SYSTEM.write(source.toPath()) { writeUtf8("x") }
        core.addRecording(id, source, "take")
        val recording = core.recordings(id).single()
        assertTrue(recording.inkTimes.values.single() < 900)
        FileSystem.SYSTEM.delete(recording.path.toPath())
    }

    @Test fun aNoteOnAPlaceIsSavedAndExportedWithTheBooksMarks() {
        val books = books()
        books.import(sourcePdf(), "Anatomy", 5, null)
        val id = books.documents.single().id
        books.epubMark(id, "{\"href\":\"a.xhtml\"}", "The heart", "Ask", underline = false, color = 0xFF112233.toInt())
        books.addNote(id, "{\"page\":3}", "Read again")
        books.addNote(id, "{\"page\":3}", "  ")
        assertEquals(2, books.annotations(id).size)
        assertEquals(0xFF112233.toInt(), books.annotations(id).first { it.quote.isNotEmpty() }.color)
        assertEquals(3, books.annotations(id).first { it.note == "Read again" }.page)
        val text = books.readingNotes(id)
        assertTrue(text.startsWith("# Anatomy\n\n") && "## Highlight\n\n> The heart\n\nAsk\n\n" in text && "## Note\n\nRead again\n\n" in text)
    }

    @Test fun theNotebookForABookIsMadeOnceAndGetsAPageForEachPlace() {
        val core = IosLibrary("$directory/reading.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = core.readingNotebook("Notas · A", "Notes · A", "From A · PDF page 1")
        assertEquals(id, core.readingNotebook("Notas · A", "Notes · A", "From A · PDF page 1"))
        assertEquals(1, core.notebook(id)!!.pages.size)
        assertEquals(id, core.readingNotebook("Notizen · A", "Notas · A", "From A · PDF page 2"))
        assertEquals(listOf("From A · PDF page 1", "From A · PDF page 2"), core.notebook(id)!!.pages.map { it.outline })
        assertEquals(core.notebook(id)!!.pages.last().id, core.notebook(id)!!.lastViewedPageId)
        assertEquals(1, core.lastPage(id))
        val changed = core.notebook(id)!!.updatedAt
        core.pageSeen(id, core.notebook(id)!!.pages.first().id)
        assertEquals(0, core.lastPage(id))
        core.pageSeen(id, "gone")
        assertEquals(0, core.lastPage(id))
        assertEquals(changed, core.notebook(id)!!.updatedAt)
    }

    @Test fun picturesBecomePagesAndSeveralPagesAreColouredOrDeletedAtOnce() {
        val core = IosLibrary("$directory/several.db", books())
        core.start()
        repeat(100) { if (core.loading) NSRunLoop.mainRunLoop().runUntilDate(NSDate.dateWithTimeIntervalSinceNow(.05)) }
        val id = core.createNotebook("Several", null, "ruled")
        fun pages() = core.notebook(id)!!.pages
        val source = "$directory/one.jpg"
        FileSystem.SYSTEM.write(source.toPath()) { writeUtf8("x") }
        val first = core.addPicturePages(id, listOf(source, source), listOf(1f, .5f), listOf(.4f, 1f))
        assertEquals(3, pages().size)
        assertEquals(first, pages()[1].id)
        val pictures = pages().drop(1).map { it.images.single() }
        assertTrue(pictures.all { it.path.endsWith(".jpg") && FileSystem.SYSTEM.exists(it.path.toPath()) })
        assertEquals(.25f, pictures[1].x)
        pictures.forEach { FileSystem.SYSTEM.delete(it.path.toPath()) }

        core.colourPages(id, pages().drop(1).map { it.id }, "#e4f2e4")
        assertEquals(listOf("", "#E4F2E4", "#E4F2E4"), pages().map { it.paperColor })
        core.deletePages(id, pages().map { it.id })
        assertEquals(3, pages().size)
        core.deletePages(id, pages().drop(1).map { it.id })
        assertEquals(1, pages().size)
        assertNull(core.addPicturePages(id, emptyList(), emptyList(), emptyList()))
    }
}
