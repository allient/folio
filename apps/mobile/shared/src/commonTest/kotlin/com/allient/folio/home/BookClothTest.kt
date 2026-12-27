package com.allient.folio.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals

class BookClothTest {
    @Test fun aStoredColourIsAnIdOrAHex() {
        assertEquals("rose", BookCloth.stored("rose")); assertEquals("#12AB34", BookCloth.stored("#12ab34"))
        for (bad in listOf("", "neon", "#12AB3", "12AB34", "#12AB3G")) assertEquals("", BookCloth.stored(bad))
        assertEquals(Color(0xFF12AB34), BookCloth.of("#12AB34")); assertEquals(BookCloth.Red, BookCloth.of("rose")); assertEquals(BookCloth.Green, BookCloth.of("neon"))
    }

    @Test fun everyOfferedColourIsStoredAsItselfAndDiffersFromTheOthers() {
        assertEquals(BookCloth.palette, BookCloth.palette.map(BookCloth::stored))
        assertEquals(BookCloth.palette, BookCloth.palette.map { BookCloth.fromArgb(BookCloth.of(it).toArgb()) })
        assertEquals("#0000FF", BookCloth.fromArgb(0x800000FF.toInt()))
    }

    @Test fun aFolderKeepsItsNameEvenWhenAnotherHasIt() {
        val one = NoteFolder("1", "Work"); val two = NoteFolder("2", "Work"); val home = NoteFolder("3", "Home"); val all = listOf(one, two, home)
        assertEquals(false, folderNameTaken("work ", one, all)); assertEquals(false, folderNameTaken("Trips", one, all))
        assertEquals(true, folderNameTaken("work", home, all)); assertEquals(true, folderNameTaken("Home", null, all))
    }

    @Test fun theCheckShowsOnLightAndDeepColours() {
        assertEquals(Color.White, BookCloth.markOn(BookCloth.Blue)); assertEquals(Color(0xFF1E2B28), BookCloth.markOn(BookCloth.of("#E9D48E")))
    }
}
