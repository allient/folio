package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

/** What the New note sheet remembers: the last colour, size and orientation, and up to eight custom colours, newest first. */
class NewNoteMemoryTest {
    @Test fun aFirstRunKeepsTodaysDefaults() {
        val first = NewNoteMemory()
        assertEquals("white", first.colour); assertEquals(NewNotePage.DEFAULT_SIZE, first.sizeId); assertEquals(false, first.landscape); assertEquals(emptyList(), first.recents)
    }

    @Test fun recentColoursAreNewestFirstWithoutDuplicatesAndCappedAtEight() {
        var recents = emptyList<String>()
        for (n in 1..10) recents = NewNoteMemory.pushRecent(recents, "#00000$n".let { if (n == 10) "#0000AA" else it })
        assertEquals(8, recents.size)
        assertEquals("#0000AA", recents.first())
        assertEquals(listOf("#0000AA", "#000009", "#000008"), recents.take(3))
        assertEquals(listOf("#000005", "#0000AA", "#000009"), NewNoteMemory.pushRecent(listOf("#0000AA", "#000009", "#000005"), "#000005").take(3))
    }

    @Test fun aPresetOrMalformedColourIsNotKeptAsARecent() {
        assertEquals(emptyList(), NewNoteMemory.pushRecent(emptyList(), "beige"))
        assertEquals(emptyList(), NewNoteMemory.pushRecent(emptyList(), "#ECECEC"))
        assertEquals(emptyList(), NewNoteMemory.pushRecent(emptyList(), "#12"))
        assertEquals(listOf("#123456"), NewNoteMemory.pushRecent(emptyList(), "#123456"))
    }

    @Test fun savedTextRoundTripsAndDropsWhatIsNotAColour() {
        val memory = NewNoteMemory("#123456", "B5", true, listOf("#ABCDEF", "#123456"))
        assertEquals(memory, NewNoteMemory.decode(NewNoteMemory.encode(memory)))
        val damaged = NewNoteMemory.decode("colour=javascript:1;size=Z9;landscape=maybe;recents=#ABCDEF,nonsense,#ABCDEF,#00112")
        assertEquals("white", damaged.colour); assertEquals(NewNotePage.DEFAULT_SIZE, damaged.sizeId); assertEquals(false, damaged.landscape); assertEquals(listOf("#ABCDEF"), damaged.recents)
    }
}
