package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class PagePaperTest {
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
    fun nearBlackInkWritesLightOnDarkPaperOnly() {
        for (ink in listOf(0xFF000000, 0xFF252525, 0xFF232927, 0xFF192A45).map { it.toInt() }) {
            assertEquals(PagePaper.LIGHT_INK, PagePaper.inkOn("dark", ink))
            assertEquals(ink, PagePaper.inkOn("", ink))
            assertEquals(ink, PagePaper.inkOn("beige", ink))
        }
        // Chosen colours and light inks stay; transparency is kept.
        for (ink in listOf(0xFFD32F2F, 0xFF1E88E5, 0xFFFFFFFF, 0x5AF7D33B).map { it.toInt() }) assertEquals(ink, PagePaper.inkOn("dark", ink))
        assertEquals((PagePaper.LIGHT_INK and 0xFFFFFF) or (0x80 shl 24), PagePaper.inkOn("dark", 0x80000000.toInt()))
    }
}
