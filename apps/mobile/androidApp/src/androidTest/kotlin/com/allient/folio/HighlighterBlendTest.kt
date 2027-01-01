package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The highlighter in notebooks: words under it stay as dark as they were, and on bare paper it looks as it always did. */
@SdkSuppress(minSdkVersion = 29)
class HighlighterBlendTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val w = 600
    private val h = 960
    private val yellow = 0x66FFEB3B
    private fun line(brush: String, color: Int, width: Float, layer: String = "ink", y: Float = .5f) =
        InkStroke(brush, color, width, List(21) { InkPoint(.2f + it * .03f, y, .5f, it * 8L) }, layerId = layer, engine = JetpackInkEngine.FORMAT)
    private val word = line("Fineliner", Color.BLACK, 12f)
    private val mark = line("Highlighter", yellow, 70f)

    private fun view(zoom: Float = 1f, infinite: Boolean = false, set: InkCanvasView.() -> Unit): InkCanvasView {
        lateinit var view: InkCanvasView
        instrumentation.runOnMainSync {
            view = InkCanvasView(context) {}; view.infiniteCanvas = infinite; view.layout(0, 0, w, h); view.set()
            if (zoom != 1f) { view.setZoom(zoom); view.jumpTo(.5f, .5f) }
        }
        return view
    }
    private fun hex(color: Int) = Integer.toHexString(color)
    private fun Bitmap.assertReadable(what: String, paper: Int = getPixel(300, 480 - 18), word: Int = getPixel(300, 480)) {
        assertTrue("$what: the word stays black, not ${hex(word)}", Color.red(word) < 12 && Color.green(word) < 12)
        // 40 % of yellow on white, as it was painted.
        assertEquals("$what: the paper, ${hex(paper)}", 177f, Color.blue(paper).toFloat(), 4f); assertTrue(Color.red(paper) > 250)
    }

    @Test fun wordsStayBlackAtEveryZoom() {
        drawnByGpu(view { strokes = listOf(word, mark) }).assertReadable("page")
        drawnByGpu(view(2f) { strokes = listOf(word, mark) }).assertReadable("zoomed in")
        drawnByGpu(view(.5f) { strokes = listOf(word, mark) }).run { assertReadable("zoomed out", paper = getPixel(300, 480 - 10)) }
        drawnByGpu(view(infinite = true) { strokes = listOf(word, mark) }).assertReadable("canvas")
        drawnByGpu(view(2f, infinite = true) { strokes = listOf(word, mark) }).assertReadable("canvas zoomed in")
    }

    /** Highlights close together are laid down as one, and a pen that crosses them keeps its place in the order. */
    @Test fun manyMarksAndInkBetweenThem() {
        val lines = List(8) { .3f + it * .05f }
        val ink = lines.flatMap { y -> listOf(line("Fineliner", Color.BLACK, 12f, y = y), line("Highlighter", yellow, 40f, y = y)) } +
            InkStroke("Fineliner", Color.BLUE, 12f, List(21) { InkPoint(.35f, .28f + it * .02f, .5f, it * 8L) }, engine = JetpackInkEngine.FORMAT)
        for (zoom in listOf(1f, 2f)) drawnByGpu(view(zoom) { strokes = ink }).run {
            for (y in lines.map { ((it - .5f) * h * zoom + 480).toInt() }.filter { it in 40..920 }) assertReadable("line at $y, $zoom", paper = getPixel(300, y - (10 * zoom).toInt()), word = getPixel(300, y))
            val crossing = getPixel(((.35f - .5f) * w * zoom + 300).toInt(), ((.45f - .5f) * h * zoom + 480 - 10 * zoom).toInt())
            assertTrue("a pen over the highlight keeps its colour: ${hex(crossing)}", Color.blue(crossing) > 250 && Color.red(crossing) < 8)
        }
    }

    @Test fun onALayerOverTheOneBeingWrittenOn() {
        val both = listOf(InkLayer("ink", "One"), InkLayer("top", "Two"))
        for (active in listOf("ink", "top")) for (zoom in listOf(1f, 2f)) {
            val view = view(zoom) { layers = both; activeLayerId = active; strokes = listOf(word, line("Highlighter", yellow, 70f, "top"), line("Pen", Color.RED, 4f, "top", .9f)) }
            drawnByGpu(view).assertReadable("writing on $active at $zoom")
            // Drawn again after another change: what is kept between two drawings is still whole.
            instrumentation.runOnMainSync { view.strokes = view.strokes + line("Pen", Color.BLUE, 4f, "ink", .1f) }
            drawnByGpu(view).assertReadable("then again on $active at $zoom")
            drawnByGpu(view).assertReadable("and once more")
        }
    }

    @Test fun onDarkPaperItStillShowsAndColouredPaperLooksAsBefore() {
        for (infinite in listOf(false, true)) {
            val dark = drawnByGpu(view(infinite = infinite) { if (infinite) template = "inf-plain:dark" else paperColor = "#111111"; strokes = listOf(mark) }).getPixel(300, 480)
            assertTrue("dark paper: ${hex(dark)}", Color.red(dark) > 90)
        }
        for (paper in listOf("beige", "#E4F2E4", "#FBE6EA", "#88AACC")) {
            val shown = drawnByGpu(view { paperColor = paper; strokes = listOf(mark) }).getPixel(300, 480); val under = PagePaper.argb(paper)
            for (part in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) assertEquals("$paper: ${hex(shown)}", .4f * part(yellow) + .6f * part(under), part(shown).toFloat(), 14f)
        }
    }

    /** An imported PDF page is a picture: its words stay black, and on a dark slide the highlighter still shows. */
    @Test fun onPictures() {
        fun picture(paper: Int, words: Int) = File(File(context.filesDir, "media").apply { mkdirs() }, "blend-${hex(paper)}.png").also { file ->
            val image = Bitmap.createBitmap(300, 480, Bitmap.Config.ARGB_8888)
            Canvas(image).apply { drawColor(paper); drawRect(0f, 236f, 300f, 244f, Paint().apply { color = words }) }; file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val page = picture(Color.WHITE, Color.BLACK); val slide = picture(Color.rgb(20, 20, 30), Color.WHITE)
        try {
            for (zoom in listOf(1f, 2f)) {
                fun shown(file: File) = view(zoom) { images = listOf(InkImage(path = file.path, x = 0f, y = 0f, width = 1f, height = 1f)); strokes = listOf(mark) }.let { view -> SystemClock.sleep(700); drawnByGpu(view) }
                shown(page).run { assertReadable("PDF page at $zoom", paper = getPixel(300, 480 - 27)) }
                shown(slide).getPixel(300, 480 - 18).let { assertTrue("dark slide: ${hex(it)}", Color.red(it) > 90) }
            }
        } finally { page.delete(); slide.delete() }
    }

    @Test fun whileItIsDrawnItLooksAsAfterwards() {
        for (zoom in listOf(1f, 2f)) {
            val view = view(zoom) { strokes = listOf(word); brush = BrushStyle("Highlighter", 70f, yellow) }
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, x: Float, at: Int) = instrumentation.runOnMainSync {
                MotionEvent.obtain(down, down + at * 16, action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                    arrayOf(MotionEvent.PointerCoords().apply { this.x = x; y = 480f; pressure = .6f; size = 1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0).let { view.onTouchEvent(it); it.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, 130f, 0); for (i in 1..20) send(MotionEvent.ACTION_MOVE, 130f + i * 17, i)
            val live = drawnByGpu(view); live.assertReadable("being drawn at $zoom")
            send(MotionEvent.ACTION_UP, 470f, 21); assertEquals(2, view.strokes.size)
            val saved = drawnByGpu(view); saved.assertReadable("drawn at $zoom")
        }
    }

    @Test fun inThumbnailsAndExports() {
        val page = NotebookPage(strokes = listOf(word, mark)); val note = Notebook(title = "Blend", pages = listOf(page)); val files = NotebookFiles(context)
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { NotebookRenderer.drawPage(Canvas(it), page, w, h) }
        picture.assertReadable("thumbnail")
        val png = files.exportPng(note, page); val pdf = files.exportPdf(note)
        try {
            val image = android.graphics.BitmapFactory.decodeFile(png.path)
            Bitmap.createScaledBitmap(image, w, h, true).assertReadable("PNG")
            PdfReaderSession(pdf).use { it.render(0, w) }.let { Bitmap.createScaledBitmap(it, w, h, true) }.assertReadable("PDF")
        } finally { png.delete(); pdf.delete() }
    }
}
