package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** On any paper colour the ruling, the canvas patterns and the strong marks of the templates show; none of them vanish on a mid-tone. */
@RunWith(AndroidJUnit4::class)
class CustomPaperRenderTest {
    private val papers = listOf("#2F7A68", "#707070", "#0F69EB", "#C8C8C8", "#C4C9CE", "#848C92", "#5B8DEF", "#808080", "#7C7C7C", "#1996BE", "#F50000", "#FFFFFF", "#000000")

    /** The strongest contrast any pixel has with the paper. */
    private fun strongest(bitmap: Bitmap, paper: Int): Float {
        var best = 1f
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width) best = maxOf(best, PagePaper.contrast(bitmap.getPixel(x, y), paper))
        return best
    }

    /** How many rows or columns carry a mark clearly lighter or darker than the paper: a pattern, not a stray pixel. */
    private fun markedRows(bitmap: Bitmap, paper: Int, min: Float): Int =
        (0 until bitmap.height).count { y -> (0 until bitmap.width step 3).any { x -> PagePaper.contrast(bitmap.getPixel(x, y), paper) >= min } }

    @Test fun canvasPatternsShowOnEveryPaper() {
        for (hex in papers) for (pattern in listOf("lines", "graph", "grid", "sheet", "dots")) {
            val bitmap = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888)
            NotebookRenderer.drawInfinitePattern(Canvas(bitmap), InfinitePaper(pattern, hex, 3).template, 600f, 0f, 0f, 600f, 960f, 1f)
            val paper = PagePaper.argb(hex)
            assertTrue("$pattern on $hex has no marks", markedRows(bitmap, paper, 1.12f) > 20)
            assertTrue("$pattern on $hex only reaches ${strongest(bitmap, paper)}", strongest(bitmap, paper) >= if (pattern == "dots") 1.3f else 1.2f)
        }
    }

    @Test fun templatesKeepTheirStrongMarksOnMidTonePapers() {
        for (hex in papers) for (template in listOf("cornell", "margin-ruled", "english", "swot", "court-football", "court-basketball", "essay", "meeting-minutes", "weekly", "four-line", "field-grid", "guitar-tab", "lined", "grid")) {
            val bitmap = Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888)
            NotebookRenderer.drawPage(Canvas(bitmap), NotebookPage(template = template, paperColor = hex), 600, 960)
            val paper = PagePaper.argb(hex)
            val ruling = template in listOf("lined", "grid", "english", "margin-ruled")
            assertTrue("$template on $hex only reaches ${strongest(bitmap, paper)}", strongest(bitmap, paper) >= if (ruling) 1.15f else 1.3f)
        }
    }
}
