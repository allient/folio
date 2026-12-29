package com.allient.folio

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.reader.ReaderDocument
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/** Zoom → Fit in landscape and beside a book, and the page's shape there (Galaxy Tab A8 report, 1.0.57). */
class PageFitDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    private val reader = context.getSharedPreferences("reader-preferences", Context.MODE_PRIVATE)
    private val savedEditor = editor.all.toMap()
    private val savedReader = reader.all.toMap()
    /** Asked for its activity each time: the reader is made anew when the tablet turns. */
    private lateinit var screen: ActivityScenario<out Activity>
    private val id = "page-fit-${UUID.randomUUID()}"

    @Before fun setUp() {
        editor.edit().remove(PageFitChoice.KEY).putBoolean("penSeen", true).putBoolean("liveBeautify", false).commit()
        portrait()
    }

    @After fun tearDown() {
        portrait()
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id })
        restore(editor, savedEditor); restore(reader, savedReader)
    }

    @Test fun everyFitWorksInLandscape() = notebook("Single Page") {
        val full = pages().single().pageAspect
        // The whole page, which may be narrower than the view: its shape is kept when the bars change.
        val portrait = pages().single().zoom
        landscape()
        val usual = pages().single()
        assertTrue("The page scrolls by default", drawnHeight(usual) > usual.height + 1f)
        assertEquals("The shape is the portrait page's", full, usual.pageAspect, .01f)

        openZoom()
        pick("screen"); assertWhole(pages().single())
        pick("width"); assertEquals(1f, pages().single().zoom, .001f)
        pick("height"); assertWhole(pages().single())
        // From a zoom of one's own the same choice still fits.
        pick("height"); assertTrue("A second tap goes back", drawnHeight(pages().single()) > usual.height + 1f)
        pages().single().let { view -> instrumentation.runOnMainSync { view.setZoom(2f) } }
        pick("screen"); assertWhole(pages().single())
        closeZoom()

        // Turning the tablet follows the choice both ways.
        portrait(); assertEquals(portrait, pages().single().zoom, .001f)
        landscape(); assertWhole(pages().single())
    }

    @Test fun everyFitWorksInTheScrollLayout() = notebook("Scroll") {
        landscape()
        val area = pages().first().let { view -> Rect().also { rect -> instrumentation.runOnMainSync { view.getGlobalVisibleRect(rect) } } }
        assertTrue(pages().first().height > area.height())
        openZoom()
        pick("screen"); assertTrue("One page fits: ${pages().first().height} in ${area.height()}", pages().first().height <= area.height())
        assertTrue("Not smaller than needed", pages().first().height > area.height() * .9f)
        pick("width"); assertEquals(1f, pages().first().zoom, .001f)
        pick("height"); assertTrue(pages().first().height <= area.height())
        closeZoom()
        portrait()
        pages().first().let { view ->
            val shown = Rect().also { rect -> instrumentation.runOnMainSync { view.getGlobalVisibleRect(rect) } }
            assertEquals("The whole page in portrait too", view.height.toFloat(), shown.height().toFloat(), 2f)
            assertTrue("Not smaller than needed: ${view.zoom}", view.zoom > .85f)
        }
        landscape(); assertTrue(pages().first().height <= area.height())
    }

    @Test fun besideABookThePageKeepsItsShapeAndFits() {
        var full = 0f
        notebook("Single Page") { full = pages().single().pageAspect }
        val saved = FullPageShape.read(editor, context)
        val file = File.createTempFile("page-fit-", ".pdf", context.cacheDir)
        val pdf = PdfDocument()
        pdf.finishPage(pdf.startPage(PdfDocument.PageInfo.Builder(600, 900, 1).create()))
        file.outputStream().use(pdf::writeTo); pdf.close()
        val store = ReaderStore(context)
        store.saveDocument(ReaderDocument(id = id, title = "Page fit book", format = "pdf", path = file.path, contentHash = id, pageCount = 1))
        reader.edit().putBoolean("splitActive", true).putString("splitOwner", id).putString("splitContent", "Handwritten Notes")
            .putString("splitNotebookId", id).putBoolean("splitHorizontal", true).commit()
        try {
            ActivityScenario.launch<ReaderActivity>(Intent(context, ReaderActivity::class.java).putExtra("documentId", id)).use { scenario ->
                screen = scenario
                await("notebook pane") { pages().size == 1 }
                Thread.sleep(1500)
                assertEquals("Portrait: the page is not squashed into the pane", full, pages().single().pageAspect, .01f)
                assertEquals("The pane is not saved as the full page", saved, FullPageShape.read(editor, context))
                landscape()
                await("notebook pane in landscape") { pages().size == 1 }; Thread.sleep(1500)
                assertEquals("Landscape keeps the shape", full, pages().single().pageAspect, .01f)
                assertTrue(drawnHeight(pages().single()) > pages().single().height)
                openZoom(); pick("screen"); assertWhole(pages().single()); closeZoom()
                assertEquals(saved, FullPageShape.read(editor, context))
            }
        } finally {
            runBlocking { ReaderWrites.ordered { store.deleteDocument(id) } }
            store.close(); file.delete()
        }
    }

    @Test fun aShapeAnOlderVersionSavedFromAPaneIsIgnored() {
        editor.edit().remove("full-page-aspect").remove("full-page-width")
            .putFloat("page-aspect-portrait", 3.256f).putInt("page-width-portrait", context.displaySides().first * 4 / 10).commit()
        assertEquals(null, FullPageShape.read(editor, context))
        val (short, long) = context.displaySides()
        editor.edit().putFloat("page-aspect-portrait", long.toFloat() / short).putInt("page-width-portrait", short * 9 / 10).commit()
        assertEquals(short * 9 / 10, FullPageShape.read(editor, context)?.second)
    }

    @Test fun aLowWideViewStillShowsTheWholePage() = instrumentation.runOnMainSync {
        val view = InkCanvasView(context) {}
        view.documentAspect = 1.6f
        view.pageWidthPx = PageFit.pageWidth(PageFit.SCREEN, 1800, 300, 1.6f, 0)
        view.measure(View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1800, 300)
        assertWhole(view)
        view.setZoom(1f); view.resetViewport(); assertWhole(view)
    }

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun aPageAlmostAsTallAsTheViewStandsAtTheTop() {
        // Bars that became lower leave a little room: paper goes on under the page, with no grey bands.
        fun view(aspect: Float): InkCanvasView {
            lateinit var view: InkCanvasView
            instrumentation.runOnMainSync {
                view = InkCanvasView(context) {}
                view.documentAspect = aspect; view.layout(0, 0, 1000, 1640); view.resetViewport()
            }
            return view
        }
        fun edges(view: InkCanvasView) = drawnByGpu(view).let { listOf(it.getPixel(500, 3), it.getPixel(500, 1636)) }
        fun place(view: InkCanvasView) = view.onScreen(android.graphics.RectF(0f, 0f, 1f, 1f))
        val snug = view(1.6f); val short = view(1.3f)
        assertEquals("At the top", 0f, place(snug).top, 1f)
        assertEquals("Its shape is kept", 1600f, place(snug).bottom, 1f)
        assertEquals(List(2) { PagePaper.argb(snug.paperColor) }, edges(snug))
        assertEquals("A much shorter page is centred", 170f, place(short).top, 1f)
        assertEquals(List(2) { PAGE_DESK_COLOR }, edges(short))
    }

    private fun drawnHeight(view: InkCanvasView) = view.width * view.pageAspect * view.zoom
    private fun assertWhole(view: InkCanvasView) {
        assertTrue("Whole page: ${drawnHeight(view)} in ${view.height}", drawnHeight(view) <= view.height + 1f)
        assertTrue("As big as it can be: ${drawnHeight(view)} in ${view.height}", drawnHeight(view) > view.height * .98f || view.zoom > .99f)
    }

    private fun notebook(layout: String, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Page fit probe", updatedAt = System.currentTimeMillis() + 100_000,
            pages = List(3) { NotebookPage(texts = listOf(InkText(text = "$it", x = .05f, y = .02f, size = 12f))) }))
        editor.edit().putString("pageLayout", layout).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            screen = scenario
            tap("notebook-$id")
            await("editor") { pages().isNotEmpty() }
            Thread.sleep(1500)
            block()
        }
    }

    private fun pages(): List<InkCanvasView> {
        val found = mutableListOf<InkCanvasView>()
        fun walk(view: View) { if (view is InkCanvasView && view.isShown && view.width > 0) found += view; if (view is ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        screen.onActivity { walk(it.window.decorView) }
        return found
    }

    private fun openZoom() {
        // Zoom is among All tools ("rail-add"), which may have to scroll to show it.
        tap("rail-add"); await("all tools") { node("rail-lasso") != null }; Thread.sleep(500)
        repeat(6) { if (node("rail-zoom")?.let { bounds(it).height() > 30 } != true) { node("more-tools")?.let { all ->
            val list = bounds(all); swipe(list.exactCenterX(), list.bottom - 40f, list.top + 20f) }; Thread.sleep(600) } }
        tap("rail-zoom"); await("zoom panel") { node("page-fit-screen") != null }
        Thread.sleep(500)
    }
    private fun closeZoom() { tap("action-close-zoom"); Thread.sleep(800) }
    private fun pick(fit: String) {
        repeat(4) { if (node("page-fit-$fit")?.let { bounds(it).height() > 30 } != true) { node("page-fit-screen")?.let { val b = bounds(it); swipe(b.exactCenterX(), b.exactCenterY(), b.exactCenterY() - 250f) }; Thread.sleep(500) } }
        tap("page-fit-$fit"); Thread.sleep(900)
    }

    private fun portrait() = rotate(landscape = false)
    private fun landscape() = rotate(landscape = true)
    private fun rotate(landscape: Boolean) {
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            instrumentation.uiAutomation.setRotation(rotation); Thread.sleep(1800)
            val display = context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)
            @Suppress("DEPRECATION") val size = android.graphics.Point().also(display::getRealSize)
            if ((size.x > size.y) == landscape) return
        }
        error("The display does not turn")
    }

    private fun node(tag: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            // Before Android 14 the cache can't be cleared, and a row that moved keeps its old place there.
            node.viewIdResourceName?.endsWith(tag) == true -> node.also { it.refresh() }
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        // A scrolled list can stay in the cache as it was.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
    private fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(200) }
    }
    private fun tap(tag: String) {
        await(tag) { node(tag) != null }
        val at = bounds(requireNotNull(node(tag)))
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
    }
    private fun swipe(x: Float, from: Float, to: Float) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, x, from)
        for (step in 1..12) { Thread.sleep(16); touch(down, MotionEvent.ACTION_MOVE, x, from + (to - from) * step / 12) }
        touch(down, MotionEvent.ACTION_UP, x, to)
    }
    private fun touch(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }
    private fun restore(preferences: android.content.SharedPreferences, saved: Map<String, *>) = preferences.edit().clear().apply {
        saved.forEach { (key, value) -> when (value) {
            is String -> putString(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value)
            is Float -> putFloat(key, value); is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        } }
    }.commit()
}
