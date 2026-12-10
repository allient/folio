package com.allient.folio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** A page far bigger than one read chunk comes back exactly as saved, multibyte text on the chunk edges included. */
class LargePageRoundTripTest {
    private val storage = NotebookStorage(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun roundTrip(strokes: Int, texts: Int): Pair<NotebookPage, NotebookPage> {
        val random = Random(21)
        val page = NotebookPage(
            strokes = List(strokes) {
                var x = random.nextFloat(); var y = random.nextFloat()
                InkStroke("Pen", android.graphics.Color.BLACK, 2f, List(60) { x += (random.nextFloat() - .5f) * .01f; y += (random.nextFloat() - .5f) * .01f; InkPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), .5f, it * 8L) })
            },
            texts = List(texts) { InkText(text = "日本語 ñandú 😀 $it ".repeat(40), x = .1f, y = .1f) },
        )
        val book = Notebook(id = "large-page-${strokes}", title = "Large page probe $strokes", pages = listOf(page))
        storage.save(storage.load().filterNot { it.title.startsWith("Large page probe") } + book)
        try {
            val loaded = storage.load().first { it.id == book.id }.pages.single()
            return page to loaded
        } finally { storage.save(storage.load().filterNot { it.title.startsWith("Large page probe") }) }
    }

    @Test fun aPageOfSeveralChunksIsReadBackWhole() {
        val (saved, loaded) = roundTrip(strokes = 2200, texts = 300)
        assertEquals(saved.strokes.size, loaded.strokes.size)
        assertEquals(saved.strokes.sumOf { it.points.size }, loaded.strokes.sumOf { it.points.size })
        assertEquals(saved.texts.map { it.text }, loaded.texts.map { it.text })
        assertEquals(saved.strokes.first().points.last().x, loaded.strokes.first().points.last().x, 1e-4f)
        assertEquals(saved.strokes.last().points.last().y, loaded.strokes.last().points.last().y, 1e-4f)
    }

    @Test fun aPageOfOneChunkIsReadBackWhole() {
        val (saved, loaded) = roundTrip(strokes = 20, texts = 3)
        assertEquals(saved.strokes.size, loaded.strokes.size)
        assertEquals(saved.texts.map { it.text }, loaded.texts.map { it.text })
    }
}
