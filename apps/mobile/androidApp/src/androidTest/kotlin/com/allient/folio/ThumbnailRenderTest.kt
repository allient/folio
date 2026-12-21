package com.allient.folio

import android.graphics.Color
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A page thumbnail drawn inside Compose's draw pass held the main thread for seconds on heavy pages (ANR in the library). */
@RunWith(AndroidJUnit4::class)
class ThumbnailRenderTest {
    private fun page(): NotebookPage {
        val random = java.util.Random(3)
        val strokes = (0 until 200).map { s ->
            val points = (0 until 40).map { i -> InkPoint(.1f + i * .02f, .1f + (s % 50) * .016f + random.nextFloat() * .004f, .8f, i * 8L) }
            InkStroke("Pen", Color.BLACK, 3f, points, engine = JetpackInkEngine.FORMAT)
        }
        return NotebookPage(strokes = strokes)
    }

    @Test fun aPageIsDrawnOffTheMainThreadKeptAndShowsItsInk() {
        val page = page()
        var bitmap: android.graphics.Bitmap? = null
        // Asked from the main thread, as Compose does: the drawing itself must run elsewhere.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            bitmap = runBlocking { ThumbnailCache.render(page, 300, 480, null, emptyMap()) }
        }
        assertNotNull(bitmap)
        assertNotEquals(Looper.getMainLooper().thread, ThumbnailCache.lastRenderThread)
        assertSame("kept for the tile's next draw", bitmap, ThumbnailCache.page(page, 300, 480))
        val pixels = IntArray(300 * 480); bitmap!!.getPixels(pixels, 0, 300, 0, 0, 300, 480)
        assertTrue("the ink must show", pixels.count { Color.red(it) < 100 && Color.green(it) < 100 } > 100)
        // A second request for the same page does not draw it again.
        ThumbnailCache.lastRenderThread = null
        assertSame(bitmap, runBlocking { ThumbnailCache.render(page, 300, 480, null, emptyMap()) })
        assertTrue(ThumbnailCache.lastRenderThread == null)
    }
}
