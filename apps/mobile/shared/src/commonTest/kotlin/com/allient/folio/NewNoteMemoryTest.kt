package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    private fun memory(vararg hex: String) = hex.fold(NewNoteMemory()) { m, h -> m.withRecent(h) }

    @Test fun aColourCanBeNamedAndTheNameIsTrimmedAndCapped() {
        val m = memory("#C22323").rename("#c22323", "  Brick red  ")
        assertEquals("Brick red", m.nameOf("#C22323"))
        assertEquals("#C22323", memory("#C22323").nameOf("#C22323"))
        assertEquals("A".repeat(24), memory("#C22323").rename("#C22323", "A".repeat(40)).nameOf("#C22323"))
        assertEquals("Same", m.withRecent("#123ABC").rename("#123ABC", "Same").rename("#C22323", "Same").nameOf("#123ABC"))
    }

    @Test fun anEmptyNameGoesBackToTheHex() {
        val m = memory("#C22323").rename("#C22323", "Brick").rename("#C22323", "   ")
        assertEquals("#C22323", m.nameOf("#C22323")); assertEquals(emptyMap(), m.names); assertEquals(listOf("#C22323"), m.recents)
    }

    @Test fun deleteOnlyRemovesFromTheList() {
        val m = memory("#123ABC", "#456DEF").rename("#123ABC", "One").delete("#123ABC")
        assertEquals(listOf("#456DEF"), m.recents); assertEquals(emptyMap(), m.names)
        assertEquals(m, m.delete("#999999")); assertEquals(m, m.delete("beige"))
    }

    @Test fun aNamedColourIsPinnedAndListedFirst() {
        var m = memory("#000001").rename("#000001", "Pinned")
        for (n in 2..12) m = m.withRecent("#0000" + n.toString(16).uppercase().padStart(2, '0'))
        assertEquals(8 + 1, m.recents.size.coerceAtMost(9)); assertEquals(true, "#000001" in m.recents)
        assertEquals("#000001", m.saved.first())
        assertEquals(8, m.saved.size - 1)
    }

    @Test fun namedColoursRaiseTheCapToTwelve() {
        var m = NewNoteMemory()
        for (n in 1..12) m = m.withRecent("#0000" + n.toString(16).uppercase().padStart(2, '0')).let { it.rename("#0000" + n.toString(16).uppercase().padStart(2, '0'), "C$n") }
        assertEquals(12, m.saved.size)
        val full = m.withRecent("#ABCDEF")
        assertEquals(12, full.saved.size); assertEquals(false, "#ABCDEF" in full.saved)
        assertEquals(m, m.rename("#ABCDEF", "Thirteen"))
        val some = memory("#000001", "#000002", "#000003", "#000004", "#000005", "#000006").rename("#000001", "A").rename("#000002", "B")
        assertEquals(6, some.saved.size)
    }

    @Test fun anUnsavedColourCanBeNamedDirectly() {
        val m = NewNoteMemory().rename("#ABCDEF", "Sky")
        assertEquals(listOf("#ABCDEF"), m.saved); assertEquals("Sky", m.nameOf("#ABCDEF"))
        assertEquals(NewNoteMemory(), NewNoteMemory().rename("beige", "Nope"))
    }

    @Test fun namesSurviveEncodingEvenWithSeparators() {
        val m = memory("#123ABC", "#456DEF").rename("#123ABC", "a;b,c=d:e%f").rename("#456DEF", "Día 日本")
        assertEquals(m, NewNoteMemory.decode(NewNoteMemory.encode(m)))
        assertEquals("a;b,c=d:e%f", NewNoteMemory.decode(NewNoteMemory.encode(m)).nameOf("#123ABC"))
    }

    @Test fun anOldHexOnlyListStillReadsAndKeepsEveryEntry() {
        val old = NewNoteMemory.decode("colour=#123456;size=B5;landscape=true;recents=#AAAAAA,#BBBBBB,#CCCCCC")
        assertEquals(listOf("#AAAAAA", "#BBBBBB", "#CCCCCC"), old.recents); assertEquals(emptyMap(), old.names)
        assertEquals("#AAAAAA", old.nameOf("#AAAAAA"))
        val damaged = NewNoteMemory.decode("recents=#AAAAAA;names=#ZZZZZZ:Bad,#AAAAAA:Ok,#BBBBBB:Orphan,#AAAAAA")
        assertEquals(mapOf("#AAAAAA" to "Ok"), damaged.names)
    }

    @Test fun theThemesPaperIsNeverKeptAsAChoice() {
        val first = NewNoteMemory()
        assertEquals("#1E2B28", first.startColour(dark = true))
        assertEquals("white", first.startColour(dark = false))
        val after = NewNoteMemory.decode(NewNoteMemory.encode(first.created(null, "A5", true)))
        assertEquals("white", after.startColour(dark = false))
        assertEquals("A5", after.sizeId); assertTrue(after.landscape); assertEquals(emptyList(), after.recents)
    }

    @Test fun aPickedPaperIsKeptInBothThemes() {
        for (colour in listOf("white", "beige", "#1E2B28", "#AABBCC")) {
            val after = NewNoteMemory.decode(NewNoteMemory.encode(NewNoteMemory().created(colour, "A4", false)))
            assertEquals(colour, after.startColour(dark = false)); assertEquals(colour, after.startColour(dark = true))
        }
    }

    @Test fun theDarkPaperKeptByOlderVersionsIsLetGo() {
        assertEquals("white", NewNoteMemory.decode("colour=#1E2B28;size=A4;landscape=false;recents=#1E2B28").startColour(dark = false))
        assertEquals("beige", NewNoteMemory.decode("colour=beige;size=A4;landscape=false;recents=").startColour(dark = true))
    }
}
