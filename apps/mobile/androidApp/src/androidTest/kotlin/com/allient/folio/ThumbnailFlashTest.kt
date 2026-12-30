package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.allient.folio.home.HomePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Issue #55: every folder opened showed its thumbnails blank and white for a frame, a flash in the dark theme. */
@RunWith(AndroidJUnit4::class)
class ThumbnailFlashTest {
    private val dark = NotebookPage(id = "flash", template = "blank", paperColor = "dark", strokes = listOf(InkStroke("Pen", Color.RED, 60f,
        List(20) { InkPoint(.1f + it * .04f, .5f, .8f) }, engine = "jetpack-ink-v5")))

    /** The middle and a corner of the thumbnail in each frame drawn from the one it first shows in. */
    private fun frames(page: NotebookPage): List<Pair<Int, Int>> {
        val seen = mutableListOf<Pair<Int, Int>>()
        var shown by mutableStateOf(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent { FolioTheme(HomePreferences()) { Box(Modifier.fillMaxSize()) { if (shown) NotebookPageThumbnail(page, Modifier.fillMaxSize()) } } }
            }
            Thread.sleep(500)
            scenario.onActivity { activity ->
                val view = activity.window.decorView
                view.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                    override fun onDraw() {
                        if (!shown || seen.size > 200) return
                        view.post {
                            // The same content once more, in software: what this frame showed.
                            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888); view.draw(Canvas(bitmap))
                            seen += bitmap.getPixel(view.width / 2, view.height / 2) to bitmap.getPixel(view.width / 4, view.height / 4); bitmap.recycle()
                        }
                    }
                })
                shown = true
            }
            val end = SystemClock.uptimeMillis() + 2_500
            while (SystemClock.uptimeMillis() < end) Thread.sleep(50)
        }
        return seen
    }

    @Test fun aThumbnailNeverShowsBlankWhitePaper() {
        val first = frames(dark)
        assertTrue("It was drawn", first.isNotEmpty())
        for ((_, paper) in first) assertEquals("The page's own paper from its first frame", Integer.toHexString(PagePaper.argb("dark")), Integer.toHexString(paper))
        assertTrue("Its ink came after", Color.red(first.last().first) > 150)
        // Seen before, as when a folder is opened again: whole at once.
        val again = frames(dark)
        assertTrue("With its ink from its first frame: ${again.map { Integer.toHexString(it.first) }}", Color.red(again.first().first) > 150)
    }
}
