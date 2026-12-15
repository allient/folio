package com.allient.folio

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/** The R-tree of a page's strokes must change what tools find, never what they do. */
@RunWith(AndroidJUnit4::class)
class StrokeIndexTest {
    private val brushes = listOf("Pen", "Pencil", "Fountain pen", "Brush pen", "Marker", "Highlighter")

    private fun page(count: Int, seed: Int): List<InkStroke> {
        val random = Random(seed)
        return List(count) { i ->
            val x = random.nextFloat(); val y = random.nextFloat()
            val length = if (i % 17 == 0) 1 else 2 + random.nextInt(30)
            val points = List(length) { InkPoint(x + random.nextFloat() * .08f, y + random.nextFloat() * .08f, random.nextFloat()) }
            InkStroke(brushes[i % brushes.size], Color.BLACK, if (i % 50 == 0) 40f else 1f + random.nextFloat() * 6f, points,
                id = "s$i", layerId = if (i % 9 == 0) "locked" else "ink", engine = "jetpack-ink-v5")
        }
    }

    /** New pieces get random ids; everything else must match. */
    private fun shape(strokes: List<InkStroke>) = strokes.map { it.copy(id = if (it.id.startsWith("s")) it.id else "") }

    @Test fun erasingThroughTheIndexLeavesThePageAsAFullScanDoes() {
        val random = Random(1)
        val index = StrokeIndex()
        for (wholeStroke in listOf(false, true)) {
            var scanned = page(1500, 2)
            var indexed = scanned
            index.sync(indexed)
            repeat(400) {
                val from = Offset(random.nextFloat(), random.nextFloat())
                val to = Offset(from.x + random.nextFloat() * .05f, from.y + random.nextFloat() * .05f)
                val radius = 2f + random.nextFloat() * 30f
                val editable = { s: InkStroke -> s.layerId != "locked" }
                scanned = InkGeometry.erase(scanned, from, to, radius, 1200f, 1920f, wholeStroke, editable = editable)
                val before = indexed
                indexed = InkGeometry.erase(indexed, from, to, radius, 1200f, 1920f, wholeStroke, index = index, editable = editable)
                assertEquals(shape(scanned), shape(indexed))
                if (shape(before) == shape(indexed)) assertSame("an untouched page stays the same list", before, indexed)
            }
        }
    }

    @Test fun syncFollowsAddsAndRemovals() {
        val random = Random(3)
        val index = StrokeIndex()
        var strokes = page(800, 4)
        var next = 800
        repeat(60) { round ->
            val at = random.nextInt(strokes.size.coerceAtLeast(1))
            strokes = when (round % 8) {
                0 -> strokes.filterIndexed { i, _ -> (i + round) % 5 != 0 } // a few gone
                1 -> strokes + page(20, 100 + round).map { it.copy(id = "s${next++}") }
                2 -> page(300, 200 + round) // another page entirely
                3 -> strokes.shuffled(random)
                4 -> strokes.take(at) + page(3, 300 + round).map { it.copy(id = "s${next++}") } + strokes.drop(at) // in the middle
                5 -> strokes.drop(1 + round % 3) // from the front
                6 -> strokes.mapIndexed { i, s -> if (i == at) s.copy(id = "s${next++}") else s } // one replaced
                else -> strokes + strokes.take(2) // the same stroke twice
            }
            index.sync(strokes)
            repeat(20) {
                val x = random.nextFloat(); val y = random.nextFloat(); val size = random.nextFloat() * .3f
                val expected = strokes.filter { it.bounds.left <= x + size && it.bounds.top <= y + size && it.bounds.right >= x && it.bounds.bottom >= y }
                assertEquals(expected.map { it.id }.toSet(), index.near(x, y, x + size, y + size).map { it.id }.toSet())
                // In page order, through the tree or (not built yet) by walking the page.
                assertEquals(expected, index.near(strokes, x + .01f, y + .01f, x + size - .01f, y + size - .01f, .01f))
                assertEquals(expected, StrokeIndex().near(strokes, x + .01f, y + .01f, x + size - .01f, y + size - .01f, .01f))
            }
        }
    }

    /** Lasso, Fill and scribble look only at the strokes near them: the reach each asks for must never leave one out. */
    @Test fun toolsFindTheStrokesAScanFinds() {
        val strokes = page(2000, 6)
        val index = StrokeIndex().apply { sync(strokes) }
        val random = Random(7)
        val width = 1200f; val height = 1920f
        repeat(300) {
            val p = Offset(random.nextFloat(), random.nextFloat())
            // Fill: the topmost stroke whose padded box holds the point.
            val reach = index.widest(strokes) / 600f
            assertEquals(strokes.lastOrNull { InkGeometry.nearBounds(it, p, it.width / 600f) },
                index.near(strokes, p.x, p.y, p.x, p.y, reach).lastOrNull { InkGeometry.nearBounds(it, p, it.width / 600f) })
            // Lasso: every stroke the polygon meets.
            val size = random.nextFloat() * .2f
            val polygon = listOf(p, Offset(p.x + size, p.y + size / 3), Offset(p.x + size / 2, p.y + size))
            assertEquals(strokes.filter { InkGeometry.intersects(it, polygon) },
                index.near(strokes, polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y }, .00001f)
                    .filter { InkGeometry.intersects(it, polygon) })
            // Scribble: strokes it crosses out, within the tolerance in pixels.
            val scribble = FloatArray(16) { i -> if (i % 2 == 0) (p.x + (i / 2 % 2) * size) * width else (p.y + i / 16f * size) * height }
            val tolerance = 12f
            fun pixels(s: InkStroke) = FloatArray(s.points.size * 2) { i -> s.points[i / 2].let { q -> if (i % 2 == 0) q.x * width else q.y * height } }
            val box = InkStroke("Pen", Color.BLACK, 2f, List(8) { i -> InkPoint(scribble[i * 2] / width, scribble[i * 2 + 1] / height, .5f) }).bounds
            assertEquals(strokes.filter { crossesOut(scribble, pixels(it), tolerance) },
                index.near(strokes, box.left, box.top, box.right, box.bottom, tolerance / minOf(width, height)).filter { crossesOut(scribble, pixels(it), tolerance) })
        }
    }

    @Test fun preparingBuildsTheTreeOnAWorker() {
        val strokes = page(3000, 8)
        val index = StrokeIndex()
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            index.prepare(page(10, 9))
            assertEquals("a small page is not worth a tree", false, index.ready)
            index.prepare(strokes)
        }
        val deadline = System.currentTimeMillis() + 10_000
        var ready = false
        while (!ready && System.currentTimeMillis() < deadline) { Thread.sleep(20); instrumentation.runOnMainSync { ready = index.ready } }
        assertEquals(true, ready)
        instrumentation.runOnMainSync {
            val edited = strokes.drop(5) + page(4, 10).map { it.copy(id = "n${it.id}") }
            assertEquals(edited.filter { it.bounds.left <= .3f && it.bounds.right >= .2f && it.bounds.top <= .3f && it.bounds.bottom >= .2f },
                index.near(edited, .2f, .2f, .3f, .3f))
            // Let go of meanwhile: a build that ends later is dropped.
            index.clear(); index.prepare(strokes); index.clear()
        }
        Thread.sleep(500)
        instrumentation.runOnMainSync { assertEquals(false, index.ready) }
    }

    @Test fun connectorsFoundThroughTheIndexAreTheOnesAScanFinds() {
        val box = InkStroke("Fineliner", Color.BLACK, 2f, listOf(.5f to .3f, .7f to .3f, .7f to .4f, .5f to .4f, .5f to .3f)
            .map { InkPoint(it.first, it.second, SolidPen.EDGE) }, id = "box", engine = "shape-v1")
        val lines = List(200) { i ->
            val y = .2f + i * .001f
            InkStroke("Fineliner", Color.BLACK, 2f, listOf(InkPoint(.1f + i * .002f, y, SolidPen.EDGE), InkPoint(.5f, .35f, SolidPen.EDGE)),
                id = "line$i", engine = "shape-v1")
        }
        val baseline = listOf(box) + page(2000, 5) + lines
        val editable = { _: InkStroke -> true }
        val scan = StickyConnectors.attach(baseline, setOf("box"), 1200f, 1920f, 20f, editable = editable)
        val indexed = StickyConnectors.attach(baseline, setOf("box"), 1200f, 1920f, 20f, StrokeIndex().apply { sync(baseline) }, editable)
        val moved = baseline.map { if (it.id == "box") it.copy(points = it.points.map { p -> p.copy(y = p.y + .1f) }) else it }
        val followed = StickyConnectors.follow(moved, indexed, 0f, .1f, 1200f, 1920f, false)
        assertEquals(StickyConnectors.follow(moved, scan, 0f, .1f, 1200f, 1920f, false), followed)
        assertEquals(StickyConnectors.follow(baseline, moved, setOf("box"), 0f, .1f, 1200f, 1920f, 20f, false, editable), followed)
        assertEquals("every line ending on the box follows it", 200, followed.count { it.id.startsWith("line") && it.points[1].y > .44f })
    }
}
