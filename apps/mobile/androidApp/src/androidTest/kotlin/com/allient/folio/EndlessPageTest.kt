package com.allient.folio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The endless page: an infinite canvas as wide as a page, that grows downward only. */
class EndlessPageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val paper = InfinitePaper("lines", "white", 3, fixedWidth = true).template

    private fun onPage(width: Int = 1200, height: Int = 1920, template: String = paper, block: (InkCanvasView) -> Unit) = instrumentation.runOnMainSync {
        val canvas = InkCanvasView(context) {}
        canvas.infiniteCanvas = true; canvas.template = template
        canvas.layout(0, 0, width, height); canvas.threshold = .1f
        block(canvas)
    }

    private fun InkCanvasView.pen(vararg at: Pair<Float, Float>) {
        val start = SystemClock.uptimeMillis()
        at.toList().plus(at.last()).forEachIndexed { i, (x, y) ->
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .5f; size = 1f }
            val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i == at.size) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            val event = MotionEvent.obtain(start, start + i * 8L, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            onTouchEvent(event); event.recycle()
        }
    }

    @Test fun itScrollsDownWithoutEndAndNeverSidewaysOrAboveItsTop() = onPage { canvas ->
        canvas.jumpTo(5f, 40f)
        assertEquals("It stays between its sides", .5f, canvas.viewportCenterX, .001f)
        assertEquals("There is always more page below", 40f, canvas.viewportCenterY, .001f)
        canvas.pen(200f to 300f, 500f to 340f)
        assertTrue("Writing far down stays there", canvas.strokes.single().points.all { it.y > 39f && it.x in 0f..1f })
        canvas.jumpTo(.5f, -30f)
        assertEquals("The top is the top", .5f, canvas.viewportCenterY, .001f)
    }

    @Test fun zoomedOutItStandsInTheMiddleAndTakesNoInkBesideIt() = onPage { canvas ->
        canvas.setZoom(.5f)
        assertEquals(.5f, canvas.viewportCenterX, .001f)
        canvas.pen(50f to 400f, 150f to 420f) // the desk at the left
        assertEquals(0, canvas.strokes.size)
        canvas.pen(500f to 400f, 600f to 420f)
        assertEquals(1, canvas.strokes.size)
        canvas.setZoom(.01f)
        assertEquals("No smaller than a page may be", .25f, canvas.zoom, .001f)
        val shown = Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888)
        canvas.draw(Canvas(shown))
        assertTrue("The desk shows beside it", shown.getPixel(20, 900) != Color.WHITE)
        shown.recycle()
    }

    @Test fun whatIsDraggedStaysBetweenItsSides() = onPage { canvas ->
        canvas.blocks = listOf(InkBlock(id = "note", kind = InkBlock.Sticky, x = .6f, y = 2f, width = .3f, height = .1f, text = "a"))
        canvas.jumpTo(.5f, 2f)
        canvas.mode = CanvasMode.Lasso; canvas.selectedBlockId = "note"
        val y = 1920f / 2f + 80f
        canvas.pen(900f to y, 1000f to y, 1190f to y - 100f)
        val note = canvas.blocks.single()
        assertTrue("$note", note.x > .6f && note.x + note.width <= 1.0001f && note.y < 2f)
    }

    @Test fun anOrdinaryCanvasStillGrowsEveryWay() = onPage(template = "inf-lines:white:3") { canvas ->
        canvas.jumpTo(5f, -30f)
        assertEquals(5f, canvas.viewportCenterX, .001f); assertEquals(-30f, canvas.viewportCenterY, .001f)
        canvas.setZoom(.01f); assertEquals(MIN_INFINITE_ZOOM, canvas.zoom, .001f)
    }

    @Test fun onAWideScreenItKeepsThePagesWidth() = onPage(1920, 1200) { canvas ->
        canvas.pageWidthPx = 1200
        assertEquals(1200f / 1920f, canvas.zoom, .001f)
        assertEquals(.5f, canvas.viewportCenterX, .001f)
    }

    @Test fun itsPdfHasASheetForEachPartAndItsPictureHoldsAll() {
        fun line(y: Float) = InkStroke("Pen", Color.BLACK, 6f, listOf(InkPoint(.2f, y, .8f), InkPoint(.8f, y, .8f)), engine = JetpackInkEngine.FORMAT)
        val note = Notebook(title = "Endless", infiniteCanvas = true, pages = listOf(NotebookPage(template = InfinitePaper("blank", fixedWidth = true).template, strokes = listOf(line(.5f), line(2.5f)))))
        val files = NotebookFiles(context)
        val pdf = files.exportPdf(note)
        PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { reader ->
            assertEquals(3, reader.pageCount)
            val dark = (0..2).map { index -> reader.openPage(index).use { page ->
                assertEquals(1200 to 1920, page.width to page.height)
                val shown = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                page.render(shown, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                (470..490).any { Color.red(shown.getPixel(300, it)) < 128 }.also { shown.recycle() }
            } }
            assertEquals(listOf(true, false, true), dark)
        }
        val png = files.exportPng(note, note.pages.single())
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(png.path, it) }
        assertEquals(1200 to 5760, size.outWidth to size.outHeight)
        pdf.delete(); png.delete()
    }
}
