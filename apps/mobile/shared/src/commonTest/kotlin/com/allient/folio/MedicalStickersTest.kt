package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MedicalStickersTest {
    @Test fun diagramsHaveUniqueIdsAndStayInTheirBox() {
        assertEquals(AnatomyDiagrams.ids.size, AnatomyDiagrams.ids.toSet().size)
        assertEquals(listOf("body-front", "body-back", "lungs", "heart", "kidney", "tooth"), AnatomyDiagrams.ids)
        AnatomyDiagrams.all.forEach { diagram ->
            assertTrue(diagram.strokes.isNotEmpty(), diagram.id)
            diagram.strokes.forEach { stroke ->
                assertEquals(0, stroke.points.size % 2, "${diagram.id}: points come in x, y pairs")
                assertTrue(stroke.points.size >= 4, "${diagram.id}: a stroke has at least two points")
                stroke.points.forEach { assertTrue(it in 0f..100f, "${diagram.id}: $it is outside the 100 x 100 box") }
            }
            diagram.dots.forEach { (x, y, r) -> assertTrue(x - r >= 0f && x + r <= 100f && y - r >= 0f && y + r <= 100f, diagram.id) }
        }
    }

    @Test fun theBodyOutlineIsSymmetricAndClosed() {
        val outline = AnatomyDiagrams.byId("body-front")!!.strokes.first()
        assertTrue(outline.closed)
        val p = outline.points; val n = p.size / 2
        // Every point has a mirror image about x = 50 at the same height.
        for (i in 0 until n) {
            val x = p[i * 2]; val y = p[i * 2 + 1]
            assertTrue((0 until n).any { j -> kotlin.math.abs(p[j * 2] - (100f - x)) < .001f && kotlin.math.abs(p[j * 2 + 1] - y) < .001f }, "($x, $y) has no mirror")
        }
    }

    @Test fun byIdTakesThePickerPrefixAndRejectsEmoji() {
        assertNotNull(AnatomyDiagrams.byId("diagram:heart"))
        assertNotNull(AnatomyDiagrams.byId("lungs"))
        assertNull(AnatomyDiagrams.byId("🫀"))
        assertNull(AnatomyDiagrams.byId("diagram:spleen"))
    }

    @Test fun smoothedCurvesPassThroughTheEndsOfAnOpenStroke() {
        val stroke = AnatomyDiagrams.Stroke(floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 20f, 10f))
        val commands = AnatomyDiagrams.smoothed(stroke)
        assertEquals(AnatomyDiagrams.MOVE, commands.first()[0]); assertEquals(0f, commands.first()[1])
        val last = commands.last()
        assertEquals(AnatomyDiagrams.LINE, last[0]); assertEquals(20f, last[1]); assertEquals(10f, last[2])
        assertEquals(2, commands.count { it[0] == AnatomyDiagrams.QUAD })
    }

    @Test fun smoothedClosedStrokesEndClosed() {
        val commands = AnatomyDiagrams.smoothed(AnatomyDiagrams.Stroke(floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f), closed = true))
        assertEquals(AnatomyDiagrams.CLOSE, commands.last()[0])
        assertEquals(3, commands.count { it[0] == AnatomyDiagrams.QUAD })
    }

    @Test fun symbolsGoInAtTheCaretOrReplaceTheSelection() {
        assertEquals("BP ↑" to 4, ClinicalSymbols.insert("BP ", 3, 3, "↑"))
        assertEquals("↓ Na" to 1, ClinicalSymbols.insert(" Na", 0, 0, "↓"))
        assertEquals("pt c̄ fever" to 5, ClinicalSymbols.insert("pt with fever", 3, 7, "c̄"))
        // A selection made backwards, or past the end, still lands inside the text.
        assertEquals("a×" to 2, ClinicalSymbols.insert("abc", 3, 1, "×"))
        assertEquals("x°" to 2, ClinicalSymbols.insert("x", 5, 9, "°"))
    }

    @Test fun symbolsAreDistinct() {
        assertEquals(ClinicalSymbols.all.size, ClinicalSymbols.all.toSet().size)
        assertTrue("℞" in ClinicalSymbols.all && "Δ" in ClinicalSymbols.all)
    }
}
