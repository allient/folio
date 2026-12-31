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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Hide and reveal: drawing covers, revealing them while studying, how they are drawn and stored. */
@RunWith(AndroidJUnit4::class)
class StudyCoversDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun onCanvas(block: (InkCanvasView) -> Unit) = instrumentation.runOnMainSync {
        val canvas = InkCanvasView(instrumentation.targetContext) {}
        canvas.layout(0, 0, 1200, 1920)
        canvas.threshold = .1f
        canvas.layers = listOf(InkLayer("ink", "Layer 1"))
        canvas.activeLayerId = "ink"
        block(canvas)
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float, finger: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0,
            if (finger) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event); event.recycle()
    }

    private fun InkCanvasView.drag(x0: Float, y0: Float, x1: Float, y1: Float, finger: Boolean = false) {
        send(MotionEvent.ACTION_DOWN, x0, y0, finger)
        for (i in 1..6) send(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * i / 6f, y0 + (y1 - y0) * i / 6f, finger)
        send(MotionEvent.ACTION_UP, x1, y1, finger)
    }

    @Test fun draggingInCoverModeAddsACoverWhereTheDragWas() = onCanvas { canvas ->
        var reported: List<InkBlock>? = null
        canvas.onBlocksChanged = { blocks, _, _, _ -> reported = blocks }
        canvas.mode = CanvasMode.Cover
        canvas.drag(600f, 960f, 120f, 480f)
        val cover = reported!!.single()
        assertEquals(InkBlock.Cover, cover.kind)
        assertEquals(.1f, cover.x, .01f); assertEquals(.25f, cover.y, .01f)
        assertEquals(.4f, cover.width, .01f); assertEquals(.25f, cover.height, .01f)
        assertEquals("ink", cover.layerId)
        assertTrue("a cover sits above the ink", cover.z > PageOrder.INK)
        assertTrue("no ink was written", canvas.strokes.isEmpty())
    }

    @Test fun aTapCoversTheAnswerUnderItAndTakesTheCoverOffAgain() = onCanvas { canvas ->
        var blocks = emptyList<InkBlock>()
        canvas.onBlocksChanged = { all, _, _, _ -> blocks = all }
        canvas.texts = listOf(InkText(text = "Mercury", x = .2f, y = .4f, size = 22f))
        canvas.mode = CanvasMode.Cover
        canvas.drag(260f, 760f, 261f, 760f)
        val cover = blocks.single()
        assertTrue("it holds the word", cover.x < .2f && cover.x + cover.width > .28f && cover.width < .3f && cover.y < .39f && cover.y + cover.height > .4f)
        canvas.drag(260f, 760f, 261f, 760f)
        assertEquals("a cover without a review comes off", 0, blocks.size)
    }

    @Test fun aTapInCoverModeAddsNothingAndALockedLayerRefuses() = onCanvas { canvas ->
        var changes = 0; var refused = 0
        canvas.onBlocksChanged = { _, _, _, _ -> changes++ }
        canvas.onCoverRefused = { refused++ }
        canvas.mode = CanvasMode.Cover
        canvas.drag(600f, 600f, 604f, 603f)
        assertEquals(0, changes)
        canvas.layers = listOf(InkLayer("ink", "Layer 1", locked = true))
        canvas.drag(100f, 100f, 500f, 500f)
        assertEquals(0, changes); assertEquals(1, refused)
    }

    @Test fun whileStudyingATapOnACoverRevealsItAndWritesNothing() = onCanvas { canvas ->
        val cover = InkBlock(id = "c1", kind = InkBlock.Cover, x = .2f, y = .2f, width = .3f, height = .1f, layerId = "ink", z = 3f)
        canvas.blocks = listOf(cover)
        val tapped = mutableListOf<String>()
        canvas.onCoverTapped = { tapped += it }
        canvas.studying = true
        // A finger tap first: right after the pen, a finger would be taken for the palm (PenProximity) and ignored.
        canvas.send(MotionEvent.ACTION_DOWN, 420f, 480f, finger = true); canvas.send(MotionEvent.ACTION_UP, 420f, 480f, finger = true)
        assertEquals(listOf("c1"), tapped)
        canvas.send(MotionEvent.ACTION_DOWN, 420f, 480f); canvas.send(MotionEvent.ACTION_UP, 421f, 481f)
        assertEquals(listOf("c1", "c1"), tapped)
        assertTrue(canvas.strokes.isEmpty())
        // A stroke beside the cover is ordinary ink.
        canvas.drag(200f, 1400f, 800f, 1500f)
        assertEquals(1, canvas.strokes.size)
        // Not studying: the cover takes no taps.
        canvas.studying = false
        canvas.send(MotionEvent.ACTION_DOWN, 420f, 480f); canvas.send(MotionEvent.ACTION_UP, 421f, 481f)
        assertEquals(2, tapped.size)
    }

    @Test fun aHiddenCoverIsSolidARevealedOneShowsThePageAndOldVersionsSeeABox() {
        val dir = instrumentation.targetContext.filesDir
        val cover = InkBlock(id = "c1", kind = InkBlock.Cover, x = .25f, y = .25f, width = .5f, height = .5f, layerId = "ink", fill = CoverFill, headerRow = false, headerColumn = false, z = 3f)
        val page = NotebookPage(template = "blank", blocks = listOf(cover))
        fun centre(studying: Boolean, revealed: Set<String>): Int {
            val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            NotebookRenderer.drawPage(canvas, page, 400, 400, dir, covers = false)
            NotebookRenderer.drawCovers(canvas, page, 400f, 400f, studying, revealed)
            // Off the question mark, inside the cover.
            return bitmap.getPixel(150, 140).also { bitmap.recycle() }
        }
        assertEquals("hidden: the cover's own colour", CoverFill, centre(true, emptySet()))
        assertEquals("revealed: the paper shows", Color.WHITE, centre(true, setOf("c1")))
        val editing = centre(false, emptySet())
        assertNotEquals(Color.WHITE, editing); assertNotEquals(CoverFill, editing)
        // Thumbnails and exports draw it the editing way; drawBlock leaves it to drawCovers.
        val thumb = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        NotebookRenderer.drawPage(Canvas(thumb), page, 400, 400, dir)
        assertEquals(editing, thumb.getPixel(150, 140)); thumb.recycle()
    }

    @Test fun aCoverIsSavedAndReadBackAsACover() {
        val cover = InkBlock(id = "c1", kind = InkBlock.Cover, x = .1f, y = .2f, width = .3f, height = .05f, layerId = "ink", fill = CoverFill, headerRow = false, headerColumn = false, z = 4f)
        val note = Notebook(title = "covers", pages = listOf(NotebookPage(blocks = listOf(cover))))
        val back = deserializeNotebook(serializeNotebook(note)).pages.single().blocks.single()
        assertEquals(cover.copy(x = back.x, y = back.y, width = back.width, height = back.height), back)
        assertEquals(.1f, back.x, 1e-4f); assertEquals(.05f, back.height, 1e-4f)
        assertEquals(NotebookJson.page(note.pages.single()).contains("\"kind\":\"cover\""), true)
    }
}
