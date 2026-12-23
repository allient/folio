package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

/** The colours a person adds to the pen palette. */
class InkColoursTest {
    @Test fun aNewColourGoesLastWithoutItsOpacity() =
        assertEquals(listOf(0x112233, 0xABCDEF), InkColours.add(listOf(0x112233), 0x80ABCDEF.toInt()))

    @Test fun aColourThatIsThereAlreadyKeepsItsPlace() {
        assertEquals(listOf(1, 2), InkColours.add(listOf(1, 2), 0xFF000001.toInt()))
        assertEquals(listOf(1, 2), InkColours.add(listOf(1, 2), 0x252525, listOf(0xFF252525.toInt())))
    }

    @Test fun aFullListLosesItsOldest() {
        val full = (1..InkColours.MAX).toList()
        assertEquals((2..InkColours.MAX + 1).toList(), InkColours.add(full, InkColours.MAX + 1))
    }

    @Test fun removingTakesOnlyThatColour() = assertEquals(listOf(1, 3), InkColours.remove(listOf(1, 2, 3), 0xFF000002.toInt()))

    @Test fun reorderingLeavesTheColoursThatAreNotShownWhereTheyAre() {
        assertEquals(listOf(4, 2, 1, 3), InkColours.reorder(listOf(1, 2, 3, 4), listOf(4, 1, 3)))
        assertEquals(listOf(1, 2), InkColours.reorder(listOf(1, 2), listOf(2, 9)))
        assertEquals(listOf(1, 2), InkColours.reorder(listOf(1, 2), listOf(2, 2)))
    }

    @Test fun savedTextReadsBackAndDamagedPartsAreLeftOut() {
        val colours = listOf(0x00000A, 0xFFFFFF, 0x2F7A68)
        assertEquals(colours, InkColours.decode(InkColours.encode(colours)))
        assertEquals(listOf(0x2F7A68), InkColours.decode("2F7A68,,zzzzzz,-00001,123,2f7a68"))
        assertEquals(emptyList(), InkColours.decode(""))
    }
}
