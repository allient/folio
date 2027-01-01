package com.allient.folio

import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Videos and moving pictures play on the page where they stand (issue #60). Nothing here uses the internet. */
class NoteVideoTest : WebPanelScreen() {
    private val made = mutableListOf<File>()
    private fun sample(name: String) = File(context.cacheDir, name).also { file -> made += file; instrumentation.context.assets.open("video/$name").use { from -> file.outputStream().use { from.copyTo(it) } } }
    private val files by lazy { NotebookFiles(context) }
    @After fun removeFiles() { made.forEach(File::delete) }

    private fun video(): InkImage = files.importVideo(Uri.fromFile(sample("clip.mp4"))).single().images.single().copy(layerId = "ink", x = .2f, y = .2f, width = .6f, height = .21f).also { made += File(it.path); made += File(it.video) }
    private fun at(view: InkCanvasView, x: Float, y: Float): Pair<Float, Float> { val at = IntArray(2); instrumentation.runOnMainSync { view.getLocationOnScreen(at) }; return view.inView(x, y).let { at[0] + it.x to at[1] + it.y } }
    private fun tapAt(at: Pair<Float, Float>, tool: Int = MotionEvent.TOOL_TYPE_STYLUS) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }); val coordinates = arrayOf(MotionEvent.PointerCoords().apply { x = at.first; y = at.second; pressure = .6f; size = .1f })
            MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, properties, coordinates, 0, 0, 1f, 1f, 0, 0, if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0).let { instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
        }
        Thread.sleep(500)
    }
    private fun box(view: InkCanvasView): VideoBox? { var found: VideoBox? = null; instrumentation.runOnMainSync { for (i in 0 until view.childCount) (view.getChildAt(i) as? VideoBox)?.let { found = it } }; return found }
    private fun center(view: View): Pair<Float, Float> { val at = IntArray(2); instrumentation.runOnMainSync { view.getLocationOnScreen(at) }; return at[0] + view.width / 2f to at[1] + view.height / 2f }
    private fun colour(at: Pair<Float, Float>) = instrumentation.uiAutomation.takeScreenshot().copy(android.graphics.Bitmap.Config.ARGB_8888, false).getPixel(at.first.toInt(), at.second.toInt())
    private fun yellow(c: Int) = android.graphics.Color.red(c) > 200 && android.graphics.Color.blue(c) < 190

    private fun plays(layout: String) {
        val image = video()
        notebook(layout, listOf(NotebookPage(images = listOf(image)))) {
            val view = pages().first(); val middle = at(view, .5f, .305f); val side = at(view, .3f, .36f)
            assertNull("nothing plays by itself", box(view)); assertFalse(yellow(colour(side)))
            tapAt(middle); await("the video") { box(view) != null }; assertEquals("no dot", 0, view.strokes.size)
            await("the second half, which is yellow") { yellow(colour(side)) }
            val cross = box(view)!!.findViewWithTag<View>("video-close"); val play = box(view)!!.findViewWithTag<View>("video-play")
            tapAt(side, MotionEvent.TOOL_TYPE_FINGER); assertEquals("a tap pauses", View.VISIBLE, play.visibility)
            val from = at(view, .2f, .6f); write(from, from.first + 120f to from.second); await("writing beside it") { view.strokes.size == 1 }; assertNotNull(box(view))
            tapAt(center(cross)); await("its end") { box(view) == null }; assertEquals(1, view.strokes.size); assertEquals(image, view.images.single())
        }
    }
    @Test fun aVideoPlaysOnThePage() = plays("Single Page")
    @Test fun alsoInTheScrollLayout() = plays("Scroll")

    @Test fun aMovingPictureMovesWhenAsked() {
        val gif = files.importImages(Uri.fromFile(sample("ball.gif"))).single().images.single().copy(layerId = "ink", x = .2f, y = .2f, width = .6f, height = .21f).also { made += File(it.path) }
        assertTrue(gif.path, gif.plays)
        notebook("Single Page", listOf(NotebookPage(images = listOf(gif)))) {
            val view = pages().first(); val start = at(view, .3f, .305f); tapAt(at(view, .5f, .305f)); await("the picture") { box(view) != null }
            val seen = mutableSetOf<Boolean>(); repeat(12) { seen += yellow(colour(start)); Thread.sleep(70) }; assertEquals("the ball comes and goes", 2, seen.size)
        }
    }

    @Test fun youTubePlaysInItsOwnPlayerAndGoesNowhereElse() {
        val picture = files.importVideoLink(Uri.EMPTY, VideoLink("aBcDeFgH-_1", 90).address).single().images.single().also { made += File(it.path) }
        assertTrue("a wide picture", picture.width / picture.height > 2.5f)
        instrumentation.runOnMainSync {
            val box = VideoBox(context, picture, false, {}, {}); val web = (0 until box.childCount).firstNotNullOf { box.getChildAt(it) as? WebView }
            assertEquals("https://www.youtube-nocookie.com/embed/aBcDeFgH-_1?autoplay=1&playsinline=1&rel=0&fs=0&start=90", web.url)
            assertFalse(web.settings.allowFileAccess); assertFalse(web.settings.allowContentAccess); box.end()
        }
    }

    @Test fun aVideoThatIsNoneIsRefusedAndLeavesNothing() {
        val folder = File(context.filesDir, "media"); val before = folder.list()!!.size
        val fake = File(context.cacheDir, "fake.mp4").apply { writeText("not a video"); made += this }
        try { files.importVideo(Uri.fromFile(fake)); error("taken") } catch (_: UserInputException) { }
        assertEquals(before, folder.list()!!.size)
    }

    @Test fun aFolioFileAndABackupTakeTheVideoAlong() {
        val image = video(); val note = Notebook(title = "Video", pages = listOf(NotebookPage(images = listOf(image, image.copy(id = "link", video = "", link = VideoLink("aBcDeFgH-_1").address)))))
        val archive = files.exportBackup(note).also { made += it }; val library = files.exportLibraryBackup(listOf(note), com.allient.folio.home.LibrarySettings()).also { made += it }
        files.verifyLibraryBackup(library, listOf(note))
        val bytes = File(image.video).readBytes()
        val back = files.importBackup(Uri.fromFile(archive)).pages.single().images; back.forEach { made += File(it.path); if (it.video.isNotEmpty()) made += File(it.video) }
        assertTrue(back[0].video != image.video && bytes.contentEquals(File(back[0].video).readBytes())); assertEquals(VideoLink("aBcDeFgH-_1").address, back[1].link); assertEquals("", back[1].video)
    }
}
