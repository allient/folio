package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The templates drawn for the New note sheet: visible at thumbnail size, on dark paper, and not just ruled lines. */
@RunWith(AndroidJUnit4::class)
class NewTemplatesTest {
    private val ids = listOf(
        "cornell-square", "reading-journal", "error-book", "class-schedule", "yearly", "task-planner", "time-matrix",
        "legal-ruled", "essay", "field-grid", "four-line", "meeting-minutes", "swot", "guitar-tab",
        "court-football", "court-basketball", "court-tennis",
        "ecg", "soap", "history-physical", "drug-cards", "differential", "anatomy-labels", "lab-fishbones", "rotation-log",
        "wireframe-phone", "wireframe-tablet", "wireframe-desktop", "wireframe-watch", "crazy-8s", "journey-map", "persona",
        "user-flow", "usability-test", "design-critique",
        "system-design", "database-tables", "api-sheet", "bug-report", "standup", "retrospective",
        "perspective-one", "perspective-two", "scale-grid", "title-block", "elevation-sheet", "site-analysis",
        "lesson-plan", "seating-chart", "grading-grid",
        "engineering-paper", "log-graph", "polar-graph", "coordinate-plane",
        "chord-boxes", "drum-staff",
        "case-notes", "client-intake", "action-items",
    )

    private fun render(template: String, paper: String, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        NotebookRenderer.drawPage(Canvas(bitmap), NotebookPage(template = template, paperColor = paper), width, height, dir)
        return bitmap
    }

    private fun Bitmap.same(other: Bitmap): Boolean {
        val a = IntArray(width * height); val b = IntArray(width * height)
        getPixels(a, 0, width, 0, 0, width, height); other.getPixels(b, 0, width, 0, 0, width, height)
        return a.contentEquals(b)
    }

    /** Share of pixels that differ from the paper by at least [delta] in luminance. */
    private fun Bitmap.marked(paper: Int, delta: Int): Double {
        val pixels = IntArray(width * height); getPixels(pixels, 0, width, 0, 0, width, height)
        fun lum(c: Int) = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
        val base = lum(paper)
        return pixels.count { kotlin.math.abs(lum(it) - base) >= delta }.toDouble() / pixels.size
    }

    @Test fun eachOneIsDrawnAndIsNotThePlainRuledFallback() {
        val ruled = render("lined", "", 1200, 1920)
        ids.forEach { id ->
            val page = render(id, "", 1200, 1920)
            assertTrue("$id looks like plain ruled paper", !page.same(ruled))
            assertTrue("$id draws nothing", page.marked(Color.WHITE, 20) > .002)
        }
    }

    @Test fun eachOneReadsAtThumbnailSizeOnWhiteBeigeAndDarkPaper() {
        ids.forEach { id ->
            listOf("" to Color.WHITE, "beige" to PagePaper.argb("beige"), "dark" to PagePaper.argb("dark")).forEach { (paper, color) ->
                val thumb = render(id, paper, 150, 240)
                val share = thumb.marked(color, 28)
                assertTrue("$id on '$paper' is too faint at thumbnail size ($share)", share > .004)
                assertTrue("$id on '$paper' is too dense ($share)", share < .35)
            }
        }
    }

    @Test fun darkPaperGetsLightLinesNotDarkOnes() {
        val dark = PagePaper.argb("dark")
        ids.forEach { id ->
            val page = render(id, "dark", 600, 960)
            val pixels = IntArray(600 * 960); page.getPixels(pixels, 0, 600, 0, 0, 600, 960)
            val lighter = pixels.count { Color.red(it) > Color.red(dark) + 20 }
            val darker = pixels.count { Color.red(it) < Color.red(dark) - 20 }
            assertTrue("$id draws dark lines on dark paper", lighter > darker * 3)
        }
    }

    @Test fun wideAndTallPagesAreDrawnWithoutCrashing() {
        ids.forEach { id -> render(id, "", 1920, 1357).recycle(); render(id, "dark", 300, 212).recycle() }
    }
}
