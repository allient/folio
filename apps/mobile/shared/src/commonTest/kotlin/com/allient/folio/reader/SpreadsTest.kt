package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals

class SpreadsTest {
    @Test fun pagesPairFromTheFirst() {
        val spreads = Spreads(5, cover = false)
        assertEquals(3, spreads.count)
        assertEquals(listOf<Int?>(0, 1), spreads.pages(0)); assertEquals(listOf(4, null), spreads.pages(2))
        assertEquals(2, spreads.turn(0, true)); assertEquals(2, spreads.turn(1, true)); assertEquals(0, spreads.turn(3, false))
        assertEquals(4, spreads.turn(4, true)); assertEquals(1, spreads.turn(1, false))
    }

    @Test fun aCoverStandsAlone() {
        val spreads = Spreads(5, cover = true)
        assertEquals(3, spreads.count)
        assertEquals(listOf(null, 0), spreads.pages(0)); assertEquals(listOf<Int?>(1, 2), spreads.pages(1)); assertEquals(listOf<Int?>(3, 4), spreads.pages(2))
        assertEquals(1, spreads.turn(0, true)); assertEquals(3, spreads.turn(2, true)); assertEquals(0, spreads.turn(2, false))
    }

    @Test fun everyPageIsInItsOwnSpreadOnce() {
        for (count in 0..9) for (cover in listOf(false, true)) {
            val spreads = Spreads(count, cover)
            assertEquals((0 until count).toList(), (0 until spreads.count).flatMap { spreads.pages(it) }.filterNotNull())
            for (page in 0 until count) assertEquals(true, page in spreads.pages(spreads.of(page)))
        }
    }
}
