package com.allient.folio

import android.graphics.Rect
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** What a big infinite canvas draws: only the ink near the view, and tiny ink in a simple way (issue 22). */
class CanvasCullingTest {
    private fun stroke(vararg xy: Float, width: Float = 2f) = InkStroke("Pen", 0, width, List(xy.size / 2) { InkPoint(xy[it * 2], xy[it * 2 + 1], .5f) })

    @Test fun aStrokeKnowsItsBoxAndOnlyWorksItOutOnce() {
        val s = stroke(.2f, .5f, .4f, .1f, .3f, .9f)
        assertEquals(listOf(.2f, .1f, .4f, .9f), s.bounds.let { listOf(it.left, it.top, it.right, it.bottom) })
        assertSame(s.bounds, s.bounds)
        // A changed stroke is a new object with its own box.
        assertEquals(.8f, s.copy(points = listOf(InkPoint(.8f, .8f, .5f))).bounds.left, 0f)
    }

    @Test fun contentBoundsAreWhatTheyWereBeforeTheCache() {
        val random = Random(3)
        val strokes = List(40) { stroke(*FloatArray(10) { random.nextFloat() * 8f - 4f }, width = 1f + random.nextFloat() * 6f) }
        val page = NotebookPage(strokes = strokes)
        val expected = android.graphics.RectF().also { box ->
            strokes.forEachIndexed { i, s ->
                val pad = s.width * 3f
                val r = RectF(s.points.minOf { it.x } - pad / 600f, s.points.minOf { it.y } - pad / 960f, s.points.maxOf { it.x } + pad / 600f, s.points.maxOf { it.y } + pad / 960f)
                if (i == 0) box.set(r) else box.union(r)
            }
        }
        val got = worldContentBounds(page)
        assertEquals(expected.left, got.left, 1e-5f); assertEquals(expected.top, got.top, 1e-5f)
        assertEquals(expected.right, got.right, 1e-5f); assertEquals(expected.bottom, got.bottom, 1e-5f)
    }

    @Test fun onlyStrokesInTheViewAreInView() {
        val clip = Rect(0, 0, 1200, 1920)
        assertTrue(strokeInView(stroke(.2f, .2f, .4f, .3f), clip, 1200f, 1920f))
        assertFalse(strokeInView(stroke(2f, 2f, 2.2f, 2.1f), clip, 1200f, 1920f))
        assertFalse(strokeInView(stroke(-3f, .5f, -2f, .6f), clip, 1200f, 1920f))
        assertTrue("A stroke crossing the edge is in view", strokeInView(stroke(.9f, .5f, 1.5f, .6f), clip, 1200f, 1920f))
        assertTrue("A thick stroke just outside reaches in", strokeInView(stroke(1.01f, .5f, 1.02f, .6f, width = 60f), clip, 1200f, 1920f))
    }

    @Test fun theOnScreenSizeOfAStrokeFollowsTheZoom() {
        val s = stroke(0f, 0f, .1f, 0f, width = 2f)
        assertEquals(120f + 2f * 1200f / 600f, strokeScreenSize(s, 1200f, 1920f, 1f), 1e-3f)
        assertEquals((120f + 4f) * .01f, strokeScreenSize(s, 1200f, 1920f, .01f), 1e-3f)
    }

    @Test fun theRecordedWindowOnlyMovesWhenTheViewLeavesIt() {
        val view = RectF(100f, 100f, 1300f, 2020f)
        val window = recordingWindow(view, null)
        assertTrue("The window holds the view with room around it", window.contains(view) && window.width() > view.width() * 1.5f)
        assertSame("Panning inside it changes nothing", window, recordingWindow(RectF(300f, 400f, 1500f, 2320f), window))
        val moved = recordingWindow(RectF(2000f, 100f, 3200f, 2020f), window)
        assertTrue(moved !== window && moved.contains(RectF(2000f, 100f, 3200f, 2020f)))
    }

    @Test fun everythingGetsFullDetailWhenThereIsLittleOfIt() {
        assertEquals(SIMPLE_PIXELS, detailCutoff(List(100) { 30f + it }, 1500), 0f)
        assertEquals(SIMPLE_PIXELS, detailCutoff(emptyList(), 1500), 0f)
    }

    @Test fun withTooMuchOnlyTheBiggestKeepFullDetail() {
        val sizes = List(5000) { 25f + it * .1f }
        val cutoff = detailCutoff(sizes, 1500)
        assertEquals(1500, sizes.count { it >= cutoff })
        assertTrue(cutoff > SIMPLE_PIXELS)
    }

    @Test fun strokesTooSmallForFullDetailDoNotCountAgainstTheBudget() {
        val sizes = List(4000) { 5f } + List(1000) { 50f }
        assertEquals(SIMPLE_PIXELS, detailCutoff(sizes, 1500), 0f)
    }
}
