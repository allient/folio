package com.allient.folio.desktop

import com.allient.folio.InkBlock
import com.allient.folio.InkImage
import com.allient.folio.InkLayer
import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import com.allient.folio.InkText
import com.allient.folio.NotebookPage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the desktop draws for each kind of ink and object, read back from the pixels of a 600 × 960 page. */
class PagePainterTest {
    private val images = PageImages()

    private fun draw(page: NotebookPage, w: Int = 600, h: Int = 960): Bitmap {
        val surface = Surface.makeRasterN32Premul(w, h)
        PagePainter(images).drawPage(surface.canvas, page, w.toFloat(), h.toFloat())
        return Bitmap.makeFromImage(surface.makeImageSnapshot())
    }
    private fun line(brush: String, color: Int = INK, width: Float = 20f, engine: String = "jetpack-ink-v5", pressure: Float = 1f, variant: String = "") =
        InkStroke(brush, color, width, (0..20).map { InkPoint(.2f + it * .03f, .5f, pressure, it * 8L) }, engine = engine, variant = variant)
    /** Height in pixels of what is not paper in the column [x]. */
    private fun Bitmap.thickness(x: Int) = (0 until height).count { getColor(x, it) != WHITE }

    @Test fun theHighlighterLeavesWordsBlackAndShowsOnDarkPaper() {
        val word = line("Fineliner", 0xFF000000.toInt(), 10f); val mark = line("Highlighter", 0x66FFEB3B, 60f)
        val light = draw(NotebookPage(strokes = listOf(word, mark)))
        assertTrue(Color.getR(light.getColor(300, 480)) < 8, "the word stays black"); assertTrue(Color.getB(light.getColor(300, 465)) in 165..190, "the paper is as yellow as before")
        assertTrue(Color.getR(draw(NotebookPage(paperColor = "#111111", strokes = listOf(mark))).getColor(300, 480)) > 90)
    }

    @Test fun penWidthFollowsPressureAsOnAndroid() {
        assertEquals(20f * 1.45f, draw(NotebookPage(strokes = listOf(line("Pen")))).thickness(300).toFloat(), 2f)
        assertEquals(20f * .28f, draw(NotebookPage(strokes = listOf(line("Pen", pressure = 0f)))).thickness(300).toFloat(), 2f)
        assertEquals(20f, draw(NotebookPage(strokes = listOf(line("Fineliner", pressure = .2f)))).thickness(300).toFloat(), 2f)
    }

    @Test fun aSlantedNibIsThinAlongItsEdge() {
        fun stroke(dx: Float, dy: Float) = InkStroke("Calligraphy", INK, 30f, (0..20).map { InkPoint(.5f + dx * (it - 10) / 600f, .5f + dy * (it - 10) / 960f, .5f) }, engine = "jetpack-ink-v5")
        fun area(stroke: InkStroke) = draw(NotebookPage(strokes = listOf(stroke))).let { map -> (0 until 960).sumOf { y -> (0 until 600).count { x -> map.getColor(x, y) != WHITE } } }
        // The nib's long side leans 35° from upright, so a stroke along it covers far less than one across it.
        assertTrue(area(stroke(5.7f, 8.2f)) * 2 < area(stroke(8.2f, -5.7f)))
        // A nib with an angle of its own: upright, so thin along a vertical line.
        fun upright(stroke: InkStroke) = stroke.copy(variant = "custom", angle = 0f)
        assertTrue(area(upright(stroke(0f, 10f))) * 2 < area(upright(stroke(10f, 0f))))
    }

    @Test fun olderPencilsAreLighterThanTheirColour() {
        fun tone(engine: String) = Color.getR(draw(NotebookPage(strokes = listOf(line("Pencil", 0xFF000000.toInt(), engine = engine, pressure = .4f)))).getColor(300, 480))
        assertTrue(tone("jetpack-ink-v3") in 90..190, "v3 ${tone("jetpack-ink-v3")}")
        assertTrue(tone("jetpack-ink-v2") in 90..190, "v2 ${tone("jetpack-ink-v2")}")
    }

    @Test fun translucentInkIsEvenAlongAStrokeAndDarkerWhereItGoesBack() {
        val half = 0x80000000.toInt()
        val once = draw(NotebookPage(strokes = listOf(line("Fineliner", half))))
        val tones = (150..450).map { Color.getR(once.getColor(it, 480)) }
        assertEquals(1, tones.toSet().size, "one tone from end to end: ${tones.toSet()}")
        assertEquals(127, tones[0], "half black")
        val back = (0..20).map { InkPoint(.2f + it * .03f, .5f, 1f) } + (1..15).map { InkPoint(.8f - it * .03f, .5f, 1f) }
        val twice = draw(NotebookPage(strokes = listOf(InkStroke("Fineliner", half, 20f, back, engine = "jetpack-ink-v5"))))
        assertTrue(Color.getR(twice.getColor(420, 480)) < 80)
        val old = draw(NotebookPage(strokes = listOf(InkStroke("Fineliner", half, 20f, back, engine = "jetpack-ink-v4"))))
        assertEquals(127, Color.getR(old.getColor(420, 480)), "older ink stays flat")
    }

    @Test fun everyBrushLeavesInkAlongItsWholeLine() {
        val brushes = listOf("Pen", "Gel pen", "Fineliner", "Fountain pen", "Calligraphy", "Brush pen", "Marker", "Highlighter", "Pencil", "Chalk", "Spray", "Paint brush")
        for (engine in listOf("legacy", "jetpack-ink-v1", "jetpack-ink-v2", "jetpack-ink-v3", "jetpack-ink-v4", "jetpack-ink-v5")) for (brush in brushes) {
            val map = draw(NotebookPage(strokes = listOf(line(brush, engine = engine))))
            for (x in 140..460 step 40) assertTrue((x - 4..x + 4).any { map.thickness(it) > 0 }, "$brush $engine at $x")
        }
    }

    @Test fun aFilledShapeKeepsItsBorderAndFillApart() {
        val corners = listOf(.2f to .2f, .8f to .2f, .8f to .8f, .2f to .8f, .2f to .2f).map { InkPoint(it.first, it.second, 1f) }
        val map = draw(NotebookPage(strokes = listOf(InkStroke("Pen", INK, 8f, corners, engine = "shape-v1", filled = true, fillColor = RED))))
        assertEquals(RED, map.getColor(300, 480)); assertEquals(INK, map.getColor(120, 480)); assertEquals(WHITE, map.getColor(50, 480))
    }

    @Test fun aHiddenLayerIsNotDrawn() {
        val page = NotebookPage(strokes = listOf(line("Pen").copy(layerId = "b")), layers = listOf(InkLayer("ink", "Layer 1"), InkLayer("b", "Layer 2", visible = false)))
        assertEquals(0, draw(page).thickness(300))
    }

    @Test fun picturesTextTablesAndNotesAreDrawnWhereTheyAre() {
        val red = Surface.makeRasterN32Premul(40, 40).apply { canvas.clear(RED) }.makeImageSnapshot()
        val file = java.io.File.createTempFile("folio", ".png").apply { deleteOnExit(); writeBytes(red.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        val map = draw(NotebookPage(
            images = listOf(InkImage(path = file.path, x = .1f, y = .1f, width = .2f, height = .1f), InkImage(path = "missing.png")),
            texts = listOf(InkText(text = "Folio नोट", x = .1f, y = .4f, size = 40f)),
            blocks = listOf(InkBlock(kind = InkBlock.Sticky, x = .6f, y = .1f, width = .3f, height = .2f), InkBlock(kind = InkBlock.Table, x = .1f, y = .6f, width = .8f, height = .2f, rows = listOf(.5f, .5f), columns = listOf(.5f, .5f))),
        ))
        assertEquals(RED, map.getColor(120, 140))
        assertEquals(0xFFFDDC8C.toInt(), map.getColor(420, 150))
        assertTrue((60..300).any { x -> (345..390).any { y -> map.getColor(x, y) != WHITE } }, "text")
        assertTrue(map.getColor(300, 730) != WHITE, "the table's middle line")
    }

    @Test fun aWidePageKeepsRoundInkRound() {
        val dot = NotebookPage(strokes = listOf(InkStroke("Fineliner", INK, 60f, listOf(InkPoint(.5f, .5f, 1f)), engine = "jetpack-ink-v5")))
        val map = draw(dot, 600, 300)
        val high = map.thickness(300); val wide = (0 until 600).count { map.getColor(it, 150) != WHITE }
        assertTrue(abs(high - wide) <= 1, "$wide × $high")
    }

    private companion object { val WHITE = 0xFFFFFFFF.toInt(); val INK = 0xFF102030.toInt(); val RED = 0xFFFF0000.toInt() }
}
