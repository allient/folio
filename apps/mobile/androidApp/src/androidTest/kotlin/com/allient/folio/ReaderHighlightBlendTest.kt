package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** A highlight tints the paper and leaves the words under it as dark as they were, on the screen and in the exported PDF. */
class ReaderHighlightBlendTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val directory by lazy { File(context.cacheDir, "highlight-blend").apply { mkdirs() } }
    private val yellow = 0x66FFEB3B
    private val highlighter = BrushStyle("Highlighter", 60f, yellow)

    @Before fun blends() = org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 29)
    @After fun clean() { directory.deleteRecursively() }

    /** A 600 x 800 page with a line of "text" from 395 to 405. */
    private fun page(paper: Int = Color.WHITE, text: Int = Color.BLACK) = File(directory, "page.pdf").also { file -> PdfDocument().apply {
        val page = startPage(PdfDocument.PageInfo.Builder(600, 800, 1).create())
        page.canvas.drawColor(paper); page.canvas.drawRect(50f, 395f, 550f, 405f, Paint().apply { color = text }); finishPage(page)
        file.outputStream().use(::writeTo); close()
    } }
    private fun stroke(pen: BrushStyle = highlighter, id: String = "ink"): ReaderAnnotation {
        val points = JSONArray().apply { for (i in 0..20) put(JSONArray().put(100.0 + i * 20).put(400.0)) }
        val anchor = ReaderInk.withBrush(JSONObject().put("page", 0).put("width", pen.width.toDouble()).put("points", points), pen, List(21) { .6f }, List(21) { it * 16L })
        return ReaderAnnotation(id, "book", AnnotationKind.INK, anchor.toString(), color = pen.color, createdAt = 1L)
    }
    private val passage get() = ReaderAnnotation("mark", "book", AnnotationKind.HIGHLIGHT,
        JSONObject().put("page", 0).put("rects", JSONArray().put(JSONArray(listOf(100, 370, 500, 430)))).toString(), color = 0xFFFFD85A.toInt(), createdAt = 1L)

    private fun shown(file: File, marks: List<ReaderAnnotation>, night: Boolean = false, writing: Boolean = false): Bitmap = PdfReaderSession(file).use { session ->
        ActivityScenario.launch(PenButtonTestActivity::class.java).use { scenario ->
            lateinit var view: PdfPageReaderView; val image = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
            scenario.onActivity { host ->
                view = PdfPageReaderView(host).apply { brush = highlighter; tool = if (writing) "Pen" else "Read"; nightPages = night }
                host.setContentView(view, android.view.ViewGroup.LayoutParams(600, 800)); view.show(session, 0, marks)
            }
            SystemClock.sleep(1200)
            if (writing) scenario.onActivity {
                val down = SystemClock.uptimeMillis()
                for (i in 0..20) MotionEvent.obtain(down, down + i * 16, if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, 1,
                    arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
                    arrayOf(MotionEvent.PointerCoords().apply { x = 100f + i * 20; y = 400f; pressure = .6f; size = 1f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0).let { view.dispatchTouchEvent(it); it.recycle() }
            }
            scenario.onActivity { view.draw(Canvas(image)) }
            image
        }
    }
    private fun light(color: Int) = (Color.red(color) * 2126 + Color.green(color) * 7152 + Color.blue(color) * 722) / 10_000
    private fun Bitmap.assertReadable(what: String) {
        val text = getPixel(300, 400); val paper = getPixel(300, 385)
        assertTrue("$what: the words stay black, not ${Integer.toHexString(text)}", light(text) < 25)
        assertTrue("$what: the paper is yellow, not ${Integer.toHexString(paper)}", Color.red(paper) > 220 && Color.blue(paper) < 215)
    }

    @Test fun theHighlighterLeavesTheWordsBlack() = shown(page(), listOf(stroke())).assertReadable("highlighter")
    @Test fun aMarkedPassageToo() = shown(page(), listOf(passage)).assertReadable("passage")
    @Test fun alsoWhileItIsDrawnOverAnother() {
        shown(page(), emptyList(), writing = true).assertReadable("being drawn")
        shown(page(), listOf(passage, stroke(BrushStyle("Pen", 2f, Color.BLUE), "pen")), writing = true).run { assertTrue(Color.red(getPixel(300, 385)) > 220 && Color.blue(getPixel(300, 385)) < 190) }
    }
    /** Multiplied with black, a highlight would be gone. */
    @Test fun onDarkPagesTheHighlightStillShows() {
        for (marks in listOf(listOf(stroke()), listOf(passage))) {
            shown(page(), marks, night = true).let { assertTrue("dark theme: ${Integer.toHexString(it.getPixel(300, 385))}", light(it.getPixel(300, 385)) > light(it.getPixel(20, 385)) + 25) }
            shown(page(Color.BLACK, Color.WHITE), marks).let { assertTrue("dark book: ${Integer.toHexString(it.getPixel(300, 385))}", light(it.getPixel(300, 385)) > 25) }
        }
        shown(page(Color.BLACK, Color.WHITE), listOf(stroke()), night = true).run { assertTrue("a dark book shown light", light(getPixel(300, 400)) < 60 && Color.blue(getPixel(300, 385)) < 215) }
    }
    @Test fun theExportedPdfKeepsTheWords() {
        val file = page(); val book = ReaderDocument(id = "book", title = "Page", format = "pdf", path = file.path, contentHash = "x")
        for ((name, mark) in listOf("highlighter" to stroke(), "passage" to passage)) {
            val output = ReaderExport.annotatedPdf(context, book, listOf(mark), File(directory, "$name.pdf"))
            PdfReaderSession(output).use { it.render(0, 600) }.assertReadable("exported $name")
        }
    }
}
