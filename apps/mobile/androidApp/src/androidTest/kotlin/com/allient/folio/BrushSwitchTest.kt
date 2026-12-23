package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Changing a pen's style or type in its settings keeps what the person chose for it. */
@RunWith(AndroidJUnit4::class)
class BrushSwitchTest {
    private fun preset(variant: String, type: String) = BrushCatalog.forType(type).first { it.variant == variant }
    private fun rgb(brush: BrushStyle) = brush.color and 0xFFFFFF
    private fun alpha(brush: BrushStyle) = brush.color ushr 24
    private fun BrushStyle.painted(rgb: Int) = copy(color = (color and 0xFF000000.toInt()) or rgb)

    @Test fun aChosenColourStaysWithEveryStyleAndType() {
        for (from in BrushCatalog.presets) for (to in BrushCatalog.presets) {
            val next = BrushCatalog.switchTo(from.copy(presetId = "mine").painted(0x8296B4), to)
            assertEquals("${from.label} to ${to.label}", 0x8296B4, rgb(next))
            assertEquals("${to.label} keeps its opacity", alpha(to), alpha(next))
            assertEquals("mine", next.presetId); assertEquals(to.variant, next.variant); assertEquals(to.width, next.width)
        }
    }

    @Test fun aColourThatAnotherPenComesWithSurvivesGoingThereAndBack() {
        val pen = BrushCatalog.default("Pen").painted(0x345C91)
        val marker = BrushCatalog.switchTo(pen, BrushCatalog.default("Marker"))
        assertEquals(0x345C91, rgb(BrushCatalog.switchTo(marker, BrushCatalog.default("Pen"))))
    }

    @Test fun aPensOwnBlackBecomesTheNextPensInkButNeverABlackHighlighter() {
        val pen = BrushCatalog.default("Pen"); val highlighter = BrushCatalog.default("Highlighter")
        assertEquals(highlighter.color, BrushCatalog.switchTo(pen, highlighter).color)
        assertEquals("Each pencil has its own grey", preset("2h", "Pencil").color, BrushCatalog.switchTo(preset("hb", "Pencil"), preset("2h", "Pencil")).color)
        assertEquals("Black stays black in a marker", rgb(pen), rgb(BrushCatalog.switchTo(pen, BrushCatalog.default("Marker"))))
    }

    @Test fun aChosenOpacityStaysWithAnotherStyleOfTheSamePen() {
        val (from, to) = BrushCatalog.forType("Pencil").let { it[0] to it[1] }
        val faint = from.copy(color = (0x66 shl 24) or 0x8296B4)
        assertEquals(0x66, alpha(BrushCatalog.switchTo(faint, to)))
        val highlighter = BrushCatalog.default("Highlighter")
        assertEquals("Another type has its own", alpha(highlighter), alpha(BrushCatalog.switchTo(faint, highlighter)))
    }
}
