package com.allient.folio

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cache of what handwriting says, with a stand-in for the recognizer. */
class InkSearchIndexTest {
    private val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "ink-index-${UUID.randomUUID()}")
    private val index = InkSearchIndex(directory)

    @After fun remove() { directory.deleteRecursively() }

    private fun stroke(brush: String = "Pen") = InkStroke(brush, -1, 2f, listOf(InkPoint(.1f, .1f, .5f)))

    private fun run(notes: List<Notebook>, language: String = "en-US", read: suspend (List<InkStroke>) -> String): Pair<Map<String, String>, Int> {
        var reads = 0
        var last = emptyMap<String, String>()
        runBlocking { index.update(notes, language, { reads++; read(it) }) { last = it } }
        return last to reads
    }

    @Test fun aPageIsReadAgainOnlyWhenItsWritingOrTheLanguageChanges() {
        val page = NotebookPage(strokes = listOf(stroke()))
        val note = Notebook(title = "Biology", pages = listOf(page, NotebookPage()))
        assertEquals(mapOf(note.id to "mito chondria") to 1, run(listOf(note)) { "mito\nchondria" })
        assertEquals("Nothing changed", mapOf(note.id to "mito chondria") to 0, run(listOf(note)) { "other" })
        val highlighted = note.copy(pages = listOf(page.copy(strokes = page.strokes + stroke("Highlighter")), note.pages[1]))
        assertEquals("Highlighting is not writing", 0, run(listOf(highlighted)) { "other" }.second)
        val more = note.copy(pages = listOf(page.copy(strokes = page.strokes + stroke()), note.pages[1]))
        assertEquals(mapOf(note.id to "cell") to 1, run(listOf(more)) { "cell" })
        assertEquals(1, run(listOf(more), "fr-FR") { "cellule" }.second)
    }

    @Test fun aFailedReadKeepsTheOldTextAndErasedOrDeletedInkIsForgotten() {
        val page = NotebookPage(strokes = listOf(stroke()))
        val note = Notebook(title = "A", pages = listOf(page))
        run(listOf(note)) { "first" }
        val changed = note.copy(pages = listOf(page.copy(strokes = listOf(stroke()))))
        assertEquals("first", run(listOf(changed)) { error("no model") }.first[note.id])
        assertEquals("It is tried again", "second", run(listOf(changed)) { "second" }.first[note.id])
        assertEquals("", run(listOf(note.copy(pages = listOf(NotebookPage(id = page.id))))) { "x" }.first[note.id])
        run(emptyList()) { "x" }
        assertEquals(0, directory.listFiles()?.size)
    }
}
