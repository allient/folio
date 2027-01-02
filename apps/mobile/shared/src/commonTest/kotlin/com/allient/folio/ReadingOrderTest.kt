package com.allient.folio

import com.allient.folio.reader.ReaderDocument
import com.allient.folio.reader.ReaderJson
import com.allient.folio.reader.ReadingOrder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadingOrderTest {
    private fun ReadingOrder.all() = (0 until count).map(::at)

    @Test fun theOrderOfTheFileIsNotStored() {
        val order = ReadingOrder(4)
        assertFalse(order.changed); assertEquals(emptyList(), order.stored); assertEquals(listOf(0, 1, 2, 3), order.all())
        assertFalse(ReadingOrder(4, listOf(0, 1, 2, 3)).changed)
    }

    @Test fun aPageMovesAndTheOthersCloseUp() {
        val order = ReadingOrder(5).moved(4, 1)
        assertEquals(listOf(0, 4, 1, 2, 3), order.stored); assertEquals(1, order.of(4)); assertEquals(4, order.at(1))
        assertFalse(order.moved(4, 4).changed, "moved back, it is the file's order again")
    }

    @Test fun turningFollowsTheOrderAndStopsAtTheEnds() {
        val order = ReadingOrder(3, listOf(2, 0, 1))
        assertEquals(0, order.next(2, 1)); assertNull(order.next(2, -1)); assertNull(order.next(1, 1))
        assertEquals(2, order.turn(2, -1)); assertEquals(1, order.turn(0, 1))
        assertEquals(0.0, order.progress(2)); assertEquals(1.0, order.progress(1)); assertEquals(1.0, ReadingOrder(1).progress(0))
    }

    @Test fun aDamagedOrderIsIgnored() {
        for (bad in listOf(listOf(0, 1), listOf(0, 0, 1), listOf(0, 1, 3), listOf(-1, 0, 1), listOf(2, 1, 0, 3))) assertFalse(ReadingOrder(3, bad).changed, "$bad")
        assertEquals(-1, ReadingOrder(3, listOf(2, 1, 0)).of(-1)); assertEquals(9, ReadingOrder(3, listOf(2, 1, 0)).at(9))
        assertFalse(ReadingOrder(0).changed)
    }

    @Test fun anyMovesKeepEveryPageOnce() {
        val random = Random(7); var order = ReadingOrder(20)
        repeat(300) {
            val page = random.nextInt(20); val place = random.nextInt(20)
            order = order.moved(page, place)
            assertEquals(place, order.of(page)); assertEquals((0 until 20).toSet(), order.all().toSet())
            order.all().forEachIndexed { at, shown -> assertEquals(at, order.of(shown)) }
        }
    }

    @Test fun aBookKeepsItsOrderOnlyWhenItHasOne() {
        val book = ReaderDocument("b", "T", format = "pdf", path = "p", contentHash = "h", pageCount = 3)
        assertFalse("pageOrder" in ReaderJson.document(book))
        val ordered = book.copy(pageOrder = listOf(2, 0, 1)); val reader = NotebookJsonReader()
        assertTrue(ReaderJson.document(ordered).endsWith("\"deletedAt\":0,\"pageOrder\":[2,0,1]}"))
        assertEquals(ordered, ReaderJson.readDocument(reader.metadata(ReaderJson.document(ordered))))
        assertEquals(listOf(2, 0, 1), ReaderJson.readDocument(reader.metadata(ReaderJson.backupDocument(ordered))).pageOrder)
        for (bad in listOf("\"x\"", "[\"a\",0,1]", "{}", "[0,0,1]"))
            assertEquals(emptyList(), ReaderJson.readDocument(reader.metadata(ReaderJson.document(ordered).replace("[2,0,1]", bad))).pageOrder, bad)
    }
}
