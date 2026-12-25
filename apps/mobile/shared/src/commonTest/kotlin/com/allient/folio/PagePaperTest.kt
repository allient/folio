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
            for (small in listOf(true, false)) assertTrue(shown(PagePaper.ruleColour(paper, small), PagePaper.argb(paper), .5f) >= 1.19f, "rule on $paper")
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
        for (ink in listOf(0xFF232927, 0xFF252525, 0xFF242629, 0xFF292623, 0xFF25221F).map { it.toInt() }) {
            assertEquals(PagePaper.LIGHT_INK, PagePaper.inkOn("dark", ink))
            assertEquals(ink, PagePaper.inkOn("", ink))
            assertEquals(ink, PagePaper.inkOn("beige", ink))
        }
        // Anything the user picked stays, black included.
        for (ink in listOf(0xFF000000, 0xFF192A45, 0xFF555555, 0xFFD32F2F, 0xFFFFFFFF, 0x5AF7D33B).map { it.toInt() }) assertEquals(ink, PagePaper.inkOn("dark", ink))
        assertEquals((PagePaper.LIGHT_INK and 0xFFFFFF) or (0x80 shl 24), PagePaper.inkOn("dark", 0x80232927.toInt()))
    }

    private fun grid(block: (String) -> Unit) {
        for (r in 0..255 step 51) for (g in 0..255 step 51) for (b in 0..255 step 51) block("#" + ((r shl 16) or (g shl 8) or b).toString(16).uppercase().padStart(6, '0'))
        for (hex in listOf("#2F7A68", "#707070", "#0F69EB", "#C8C8C8", "#C4C9CE", "#848C92", "#5B8DEF", "#808080", "#7C7C7C", "#1996BE", "#F50000")) block(hex)
    }

    /** Contrast of a mark that covers [coverage] of a pixel. */
    private fun shown(mark: Int, paper: Int, coverage: Float) = PagePaper.contrast(PagePaper.blend(paper, mark, coverage), paper)

    @Test
    fun canvasMarksShowOnEveryCustomPaperEvenWhenOnlyHalfAPixelIsCovered() {
        grid { paper ->
            val marks = PagePaper.canvasMarks(paper)
            val argb = PagePaper.argb(paper)
            assertTrue(shown(marks.rule, argb, .5f) >= 1.24f, "rule on $paper")
            assertTrue(shown(marks.dot, argb, .7f) >= 1.48f, "dot on $paper")
            assertTrue(shown(marks.major, argb, .5f) >= 1.58f, "major on $paper")
            assertTrue(PagePaper.contrast(marks.major, argb) >= PagePaper.contrast(marks.rule, argb), "major stronger on $paper")
        }
    }

    @Test
    fun theOldCanvasPapersKeepTheirExactMarks() {
        for (light in listOf("white", "beige", "")) PagePaper.canvasMarks(light).let { assertEquals(0xFFC4C9CE.toInt(), it.rule); assertEquals(0xFFA6ACB1.toInt(), it.major); assertEquals(0xFFA6ACB1.toInt(), it.dot) }
        PagePaper.canvasMarks("dark").let { assertEquals(0xFF707070.toInt(), it.rule); assertEquals(0xFF929292.toInt(), it.major); assertEquals(0xFF929292.toInt(), it.dot) }
        PagePaper.canvasMarks("white", preview = true).let { assertEquals(0xFFD6DADE.toInt(), it.rule); assertEquals(0xFFBEC3C7.toInt(), it.dot) }
        PagePaper.canvasMarks("dark", preview = true).let { assertEquals(0xFF626262.toInt(), it.rule); assertEquals(0xFF808080.toInt(), it.dot) }
    }

    @Test
    fun aFixedColourIsStrengthenedOnlyWhereItWouldNotShow() {
        // Readable already: unchanged. Invisible: pushed towards ink until it reads.
        assertEquals(0xFF000000.toInt(), PagePaper.legible("", 0xFF000000.toInt(), 3f))
        grid { paper ->
            for (fixed in listOf(0xFFA0A7AC.toInt(), 0xFFD98080.toInt(), 0xFF484C4E.toInt(), 0xFFDEDEDA.toInt())) {
                val result = PagePaper.legible(paper, fixed, 2f)
                assertTrue(PagePaper.contrast(result, PagePaper.argb(paper)) >= 2f, "$fixed on $paper")
                if (PagePaper.contrast(fixed, PagePaper.argb(paper)) >= 2f) assertEquals(fixed, result)
            }
        }
    }

    @Test
    fun onlyTheThreeOldPapersAreLegacy() {
        for (id in listOf("", "white", "beige", "dark")) assertTrue(PagePaper.isLegacy(id), id)
        for (id in listOf("#FFFFFF", "#ECECEC", "#4A4A4A")) assertFalse(PagePaper.isLegacy(id), id)
    }

    @Test
    fun aSampleOfWritingAlwaysShows() {
        assertEquals(PagePaper.argb("dark"), PagePaper.under(PagePaper.LIGHT_INK, "dark"))
        assertEquals(PagePaper.argb(""), PagePaper.under(0xFF232927.toInt(), ""))
        grid { paper -> for (ink in listOf(PagePaper.LIGHT_INK, 0xFF232927.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFE066.toInt(), 0xFF2F7A68.toInt()))
            assertTrue(PagePaper.contrast(ink, PagePaper.under(ink, paper)) >= 2f, "$ink on $paper") }
    }
}
