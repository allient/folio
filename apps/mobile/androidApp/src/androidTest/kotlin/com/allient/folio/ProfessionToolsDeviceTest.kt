package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tools for fields of study and work: stamps as editable ink, dimension and label lines, lines that stay attached,
 * flashcards from a selection, code blocks and their storage.
 */
@RunWith(AndroidJUnit4::class)
class ProfessionToolsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun onCanvas(block: (InkCanvasView) -> Unit) = instrumentation.runOnMainSync {
        val canvas = InkCanvasView(instrumentation.targetContext) {}
        canvas.layout(0, 0, 1200, 1920)
        canvas.threshold = .1f
        canvas.layers = listOf(InkLayer("ink", "Layer 1"))
        canvas.activeLayerId = "ink"
        block(canvas)
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event); event.recycle()
    }

    private fun InkCanvasView.drag(x0: Float, y0: Float, x1: Float, y1: Float) {
        send(MotionEvent.ACTION_DOWN, x0, y0)
        for (i in 1..8) send(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / 8f, y0 + (y1 - y0) * i / 8f)
        send(MotionEvent.ACTION_UP, x1, y1)
    }

    private fun shape(id: String, vararg xy: Float) = InkStroke("Fineliner", Color.BLACK, 2f,
        (0 until xy.size / 2).map { InkPoint(xy[it * 2], xy[it * 2 + 1], SolidPen.EDGE) }, id = id, engine = "shape-v1")

    @Test fun aDimensionLineWritesItsRealLengthAtTheDrawingScale() = onCanvas { canvas ->
        var texts: List<InkText> = emptyList()
        canvas.onBlocksChanged = { _, _, t, _ -> texts = t }
        canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Dimension; canvas.drawingScale = 100
        // 600 px on a 1200 px wide page is 105 mm of an A4 short side; at 1:100 that is 10.5 m.
        canvas.drag(300f, 900f, 900f, 900f)
        assertEquals(1, canvas.strokes.size)
        val label = texts.single()
        assertEquals("10.5 m", label.text.replace(',', '.'))
        assertEquals(.5f, label.x, .01f)
        assertTrue("the label sits above the line", label.y < 900f / 1920f)
    }

    @Test fun labelLinesNumberThemselves() = onCanvas { canvas ->
        var texts: List<InkText> = emptyList()
        canvas.onBlocksChanged = { _, _, t, _ -> texts = t; canvas.texts = t }
        canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Leader
        canvas.drag(300f, 300f, 700f, 200f)
        canvas.drag(300f, 800f, 100f, 700f)
        assertEquals(listOf("1", "2"), texts.map { it.text })
        assertEquals("Start", texts[0].alignment); assertEquals("End", texts[1].alignment)
        assertEquals(2, canvas.strokes.count { it.engine == "shape-v1" })
    }

    @Test fun anArrowTouchingAMovedBoxKeepsHoldOfIt() = onCanvas { canvas ->
        val box = shape("box", .5f, .3f, .7f, .3f, .7f, .4f, .5f, .4f, .5f, .3f)
        // An arrow from the left whose tip touches the box's left edge.
        val arrowPoints = ShapeGeometry.coded(ShapeKind.Arrow, androidx.compose.ui.geometry.Offset(.1f, .35f), androidx.compose.ui.geometry.Offset(.5f, .35f), 1200f, 1920f)
        val arrow = InkStroke("Fineliner", Color.BLACK, 2f, arrowPoints.map { InkPoint(it.first.x, it.first.y, it.second) }, id = "arrow", engine = "shape-v1")
        assertEquals(StickyConnectors.Kind.Arrow, StickyConnectors.kind(arrow))
        assertEquals(null, StickyConnectors.kind(box))
        canvas.strokes = listOf(box, arrow)
        canvas.mode = CanvasMode.Lasso
        canvas.selectedStrokeIds = setOf("box")
        // Drag the box down by 0.1 of the page.
        canvas.drag(.6f * 1200, .35f * 1920, .6f * 1200, .45f * 1920)
        val moved = canvas.strokes.first { it.id == "arrow" }
        assertEquals(.1f, moved.points[0].x, .002f); assertEquals(.35f, moved.points[0].y, .002f)
        assertEquals(.5f, moved.points[1].x, .01f); assertEquals(.45f, moved.points[1].y, .01f)
        assertEquals(StickyConnectors.Kind.Arrow, StickyConnectors.kind(moved))
    }

    @Test fun shapesSnapToEachOther() {
        val result = ShapeSnap.snap(floatArrayOf(103f, 400f, 203f, 500f), listOf(floatArrayOf(100f, 100f, 300f, 200f)), 8f)
        assertEquals(-3f, result.dx, .001f); assertEquals(listOf(100f), result.guidesX)
        assertEquals(0f, result.dy, .001f); assertTrue(result.guidesY.isEmpty())
    }

    @Test fun aSelectionBecomesAFlashcard() = onCanvas { canvas ->
        var blocks: List<InkBlock> = emptyList()
        canvas.onBlocksChanged = { b, _, _, _ -> blocks = b }
        canvas.drag(240f, 480f, 600f, 960f)
        val stroke = canvas.strokes.single()
        canvas.mode = CanvasMode.Lasso
        canvas.selectedStrokeIds = setOf(stroke.id)
        assertTrue(canvas.coverSelection())
        val cover = blocks.single()
        assertEquals(InkBlock.Cover, cover.kind)
        assertTrue("covers the writing", cover.x <= .2f && cover.y <= .25f && cover.x + cover.width >= .5f && cover.y + cover.height >= .5f)
        assertTrue(canvas.selectedStrokeIds.isEmpty())
    }

    /** [stamp] as the editor adds it, centred on the page. */
    private fun placed(stamp: String, size: Float = 700f) = Stamps.placed(Stamps.byId(stamp)!!, .5f, .5f, size, 1200f, 1920f).let { line ->
        InkStroke("Fineliner", Color.BLACK, 2f, (0 until line.size / 3).map { InkPoint(line[it * 3], line[it * 3 + 1], line[it * 3 + 2]) },
            id = "stamp", layerId = "ink", engine = "shape-v1")
    }

    private fun picture(strokes: List<InkStroke>) = Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888).also { bitmap ->
        bitmap.eraseColor(Color.WHITE)
        val canvas = Canvas(bitmap); strokes.forEach { NotebookRenderer.drawStroke(canvas, it, 1200f, 1920f) }
    }

    /** Issue #34: a stamp took a fill colour and showed nothing. */
    @Test fun aFilledStampShowsItsColour() = onCanvas { canvas ->
        canvas.strokes = listOf(placed("heart")); canvas.mode = CanvasMode.Fill; canvas.fillColor = Color.RED
        // Outside every outline the tool does nothing.
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f); canvas.send(MotionEvent.ACTION_UP, 100f, 100f)
        assertEquals(false, canvas.strokes.single().filled)
        canvas.send(MotionEvent.ACTION_DOWN, 560f, 1050f); canvas.send(MotionEvent.ACTION_UP, 560f, 1050f)
        val filled = canvas.strokes.single()
        assertTrue(filled.filled); assertEquals(Color.RED, filled.fillColor)
        val image = picture(listOf(filled))
        assertEquals(Color.RED, image.getPixel(560, 1050))
        assertEquals("only the inside is painted", Color.WHITE, image.getPixel(100, 100))
        // The lines stay on top in their own colour.
        val edge = filled.points.first { it.pressure == SolidPen.EDGE }
        assertEquals(Color.BLACK, image.getPixel((edge.x * 1200).toInt(), (edge.y * 1920).toInt()))
    }

    @Test fun erasingPartOfAFilledStampKeepsTheRest() {
        val stamp = placed("heart").copy(filled = true, fillColor = Color.RED)
        val before = picture(listOf(stamp))
        fun erase(x: Float, y: Float, whole: Boolean) = androidx.compose.ui.geometry.Offset(x / 1200f, y / 1920f).let {
            InkGeometry.erase(listOf(stamp), it, it, 30f, 1200f, 1920f, whole) { true } }
        assertEquals("beside it nothing changes", listOf(stamp), erase(100f, 100f, false))
        assertTrue(erase(560f, 1050f, true).isEmpty())
        val after = picture(erase(560f, 1050f, false))
        assertEquals(Color.WHITE, after.getPixel(560, 1050))
        // Away from the hole the picture is the same but for the edges' smoothing.
        var different = 0
        for (y in 0 until 1920 step 3) for (x in 0 until 1200 step 3) {
            if (kotlin.math.hypot(x - 560f, y - 1050f) < 40f) continue
            val a = before.getPixel(x, y); val b = after.getPixel(x, y)
            if (kotlin.math.abs(Color.red(a) - Color.red(b)) + kotlin.math.abs(Color.green(a) - Color.green(b)) > 200) different++
        }
        assertTrue("$different points changed", different < 60)
    }

    @Test fun aStampBecomesOneEditableShapeStroke() {
        val stamp = assertNotNull(Stamps.byId("heart-chambers")).let { Stamps.byId("heart-chambers")!! }
        val line = Stamps.placed(stamp, .5f, .5f, 400f, 1200f, 1920f)
        val stroke = InkStroke("Fineliner", Color.BLACK, 2.2f, (0 until line.size / 3).map { InkPoint(line[it * 3], line[it * 3 + 1], line[it * 3 + 2]) }, engine = "shape-v1")
        assertTrue(SolidPen.isCoded(stroke))
        val bitmap = Bitmap.createBitmap(300, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        NotebookRenderer.drawStroke(Canvas(bitmap), stroke, 300f, 480f)
        var inked = 0
        for (y in 0 until 480 step 2) for (x in 0 until 300 step 2) if (bitmap.getPixel(x, y) != Color.WHITE) inked++
        bitmap.recycle()
        assertTrue("the stamp draws ($inked)", inked > 100)
        // Every stamp places inside a page when centred.
        for (each in Stamps.all) {
            val placed = Stamps.placed(each, .5f, .5f, 300f, 1200f, 1920f)
            assertTrue(each.id, placed.size >= 6)
        }
    }

    @Test fun aCodeBlockDrawsAsCodeAndIsStored() {
        val code = InkBlock(id = "k1", kind = InkBlock.Sticky, x = .1f, y = .1f, width = .8f, height = .3f, code = true, fill = CodeFill,
            text = "fun main() {\n    return 42\n}", textSize = 14f, review = "")
        val page = NotebookPage(template = "blank", blocks = listOf(code))
        val bitmap = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888)
        NotebookRenderer.drawPage(Canvas(bitmap), page, 600, 960, instrumentation.targetContext.filesDir)
        // The panel is the code grey, not a sticky note's yellow.
        assertEquals(CodeFill, bitmap.getPixel(590 - 60, 960 * 3 / 10 + 96 - 10))
        bitmap.recycle()
        val note = Notebook(title = "code", pages = listOf(page))
        val back = deserializeNotebook(serializeNotebook(note)).pages.single().blocks.single()
        assertTrue(back.code); assertEquals(code.text, back.text)
        assertTrue(NotebookJson.page(page).contains("\"code\":true"))
        // A note that is not code writes no code field.
        assertTrue(!NotebookJson.page(page.copy(blocks = listOf(code.copy(code = false)))).contains("\"code\""))
    }

    @Test fun aFlashcardScheduleIsStoredOnItsCover() {
        val review = SpacedRepetition.encode(SpacedRepetition.next(null, SpacedRepetition.Grade.Good, 20_000))
        val cover = InkBlock(id = "c1", kind = InkBlock.Cover, x = .1f, y = .1f, width = .2f, height = .1f, headerRow = false, headerColumn = false, review = review)
        val note = Notebook(title = "cards", pages = listOf(NotebookPage(blocks = listOf(cover))))
        val back = deserializeNotebook(serializeNotebook(note)).pages.single().blocks.single()
        assertEquals(review, back.review)
        assertEquals(20_001, SpacedRepetition.decode(back.review)!!.due)
        assertEquals(listOf<String>(), dueFlashcards(note, 20_000))
        assertEquals(listOf("c1"), dueFlashcards(note, 20_001))
        assertNotEquals("", NotebookJson.page(note.pages.single()).substringAfter("\"review\":\"", ""))
    }
}
