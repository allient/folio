package com.allient.folio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The built-in page backgrounds, as drawn on screen, in thumbnails and in exports (one renderer). */
@RunWith(AndroidJUnit4::class)
class PageTemplateTest {
    private fun render(template: String, width: Int, height: Int) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        NotebookRenderer.drawPage(Canvas(it), NotebookPage(template = template), width, height)
    }

    /** A red line the whole way down, left of centre. */
    private fun assertMarginLine(bitmap: Bitmap) {
        val reddish = (0 until bitmap.width / 2).filter { x ->
            listOf(.02f, .303f, .611f, .98f).all { y ->
                val pixel = bitmap.getPixel(x, (bitmap.height * y).toInt())
                Color.red(pixel) - Color.blue(pixel) > 25
            }
        }
        assertTrue("margin line columns: $reddish", reddish.isNotEmpty() && reddish.all { it in bitmap.width / 10..bitmap.width / 5 })
    }

    @Test
    fun marginRuledHasALeftMarginLineAtPageAndThumbnailSize() {
        assertMarginLine(render("margin-ruled", 1200, 1920))
        assertMarginLine(render("margin-ruled", 200, 320))
        // Its rules cross the margin and reach the page edge, as on school paper.
        val page = render("margin-ruled", 1200, 1920)
        assertTrue((0 until page.height).count { page.getPixel(2, it) != Color.WHITE } > 20)
    }

    @Test
    fun marginRuledIsExportedToPng() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val page = NotebookPage(template = "margin-ruled")
        val file = NotebookFiles(context).exportPng(Notebook(title = "margin export test", pages = listOf(page)), page)
        try { assertMarginLine(BitmapFactory.decodeFile(file.path)) } finally { file.delete() }
    }

    @Test
    fun anUnknownTemplateStillDrawsPlainRules() {
        assertTrue(render("from-a-newer-version", 600, 960).sameAs(render("lined", 600, 960)))
        assertEquals(false, render("margin-ruled", 600, 960).sameAs(render("lined", 600, 960)))
    }
}
