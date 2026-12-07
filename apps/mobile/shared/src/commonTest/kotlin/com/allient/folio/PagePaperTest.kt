package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PagePaperTest {
    @Test
    fun onlyThePresetIdsAndWellFormedHexColoursAreStored() {
        assertEquals("#C0FFEE", PagePaper.stored("#c0ffee"))
        assertEquals("#C0FFEE", PagePaper.stored("#C0FFEE"))
        for (bad in listOf("#FFF", "C0FFEE", "#C0FFEG", "#C0FFEE00", "# C0FFEE", "#", "red", "rgb(1,2,3)")) assertEquals("", PagePaper.stored(bad), bad)
        assertEquals(0xFFC0FFEE.toInt(), PagePaper.argb("#C0FFEE"))
        assertEquals(0xFFFFFFFF.toInt(), PagePaper.argb("#nonsense"))
    }

    @Test
    fun anArgbColourIsStoredAsItsPresetIdOrHex() {
        assertEquals("", PagePaper.fromArgb(0xFFFFFFFF.toInt()))
        assertEquals("beige", PagePaper.fromArgb(InfinitePaper.colorArgb("beige")))
        assertEquals("dark", PagePaper.fromArgb(InfinitePaper.colorArgb("dark")))
        assertEquals("#336699", PagePaper.fromArgb(0x80336699.toInt()))
    }

    @Test
    fun paperIsDarkByLuminanceNotById() {
        assertTrue(PagePaper.dark("dark")); assertTrue(PagePaper.dark("#111111")); assertTrue(PagePaper.dark("#3366CC")); assertTrue(PagePaper.dark("#4A4A4A"))
        assertFalse(PagePaper.dark("")); assertFalse(PagePaper.dark("beige")); assertFalse(PagePaper.dark("#ECECEC")); assertFalse(PagePaper.dark("#FBE6EA")); assertFalse(PagePaper.dark("#808080"))
    }

    @Test
    fun theDefaultInkLightensOnlyOnDarkCustomPaper() {
        assertEquals(PagePaper.LIGHT_INK, PagePaper.inkOn("#111111", 0xFF232927.toInt()))
        assertEquals(0xFF232927.toInt(), PagePaper.inkOn("#FBE6EA", 0xFF232927.toInt()))
        assertEquals(0xFFD32F2F.toInt(), PagePaper.inkOn("#111111", 0xFFD32F2F.toInt()))
    }

    @Test
    fun everyCustomPaperHasReadableInkAndRulingOnIt() {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) {
            val paper = "#" + ((r shl 16) or (g shl 8) or b).toString(16).uppercase().padStart(6, '0')
            val ink = PagePaper.inkOn(paper, 0xFF232927.toInt())
            assertTrue(PagePaper.contrast(ink, PagePaper.argb(paper)) >= 3.4f, "ink on $paper")
            for (small in listOf(true, false)) assertTrue(PagePaper.contrast(PagePaper.ruleColour(paper, small), PagePaper.argb(paper)) >= 1.25f, "rule on $paper")
        }
    }

    @Test
    fun theThreeOldPapersKeepTheirRulingExactly() {
        assertEquals(0xFFC7CCD1.toInt(), PagePaper.ruleColour("", false)); assertEquals(0xFFB2B8BD.toInt(), PagePaper.ruleColour("beige", true))
        assertEquals(0xFF7A7A7A.toInt(), PagePaper.ruleColour("dark", false)); assertEquals(0xFF888888.toInt(), PagePaper.ruleColour("dark", true))
    }

    @Test
    fun presetsAreUniqueAndKeepTheOldIds() {
        assertEquals(listOf("white", "beige", "dark"), PagePaper.presets.take(3).map { it.id })
        assertEquals(PagePaper.presets.size, PagePaper.presets.map { it.id }.toSet().size)
        assertTrue(PagePaper.presets.size >= 9)
        PagePaper.presets.forEach { assertEquals(PagePaper.stored(it.id), PagePaper.fromArgb(it.argb), it.id) }
    }

    @Test
    fun onlyBeigeAndDarkAreStored() {
        assertEquals("", PagePaper.stored("white"))
        assertEquals("", PagePaper.stored("from-a-newer-version"))
        assertEquals("beige", PagePaper.stored("beige"))
        assertEquals("dark", PagePaper.stored("dark"))
        assertEquals(InfinitePaper.colorArgb("dark"), PagePaper.argb("dark"))
        assertEquals(0xFFFFFFFF.toInt(), PagePaper.argb(""))
    }

    @Test
    fun onlyTheDefaultDarkInkWritesLightOnDarkPaper() {
        for (ink in listOf(0xFF232927, 0xFF252525).map { it.toInt() }) {
            assertEquals(PagePaper.LIGHT_INK, PagePaper.inkOn("dark", ink))
            assertEquals(ink, PagePaper.inkOn("", ink))
            assertEquals(ink, PagePaper.inkOn("beige", ink))
        }
        // Anything the user picked stays, black included.
        for (ink in listOf(0xFF000000, 0xFF192A45, 0xFF555555, 0xFFD32F2F, 0xFFFFFFFF, 0x5AF7D33B).map { it.toInt() }) assertEquals(ink, PagePaper.inkOn("dark", ink))
        assertEquals((PagePaper.LIGHT_INK and 0xFFFFFF) or (0x80 shl 24), PagePaper.inkOn("dark", 0x80232927.toInt()))
    }
}
