package com.allient.folio

import android.graphics.Color
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/**
 * Measuring tool, not a check: times one eraser move and one shape-drag move on a page of 10,000 strokes of 60 points
 * without and with the R-tree (`StrokeIndex`). Results go to logcat under `StrokeIndexProbe`. Remove @Ignore to run.
 */
@Ignore("Measuring tool; run by hand")
@RunWith(AndroidJUnit4::class)
class StrokeIndexProbe {
    private val tag = "StrokeIndexProbe"

    private fun page(count: Int): List<InkStroke> {
        val random = Random(7)
        return List(count) { i ->
            val x = random.nextFloat(); val y = random.nextFloat()
            InkStroke("Pen", Color.BLACK, 2f, List(60) { k -> InkPoint(x + k * .0004f, y + random.nextFloat() * .004f, .5f) },
                id = "s$i", engine = "jetpack-ink-v5")
        }
    }

    private fun median(samples: List<Long>) = samples.sorted()[samples.size / 2] / 1_000_000.0

    @Test fun eraserMove() {
        val strokes = page(10_000)
        val random = Random(1)
        val sweeps = List(200) { Offset(random.nextFloat(), random.nextFloat()).let { it to Offset(it.x + .003f, it.y + .002f) } }
        val editable = { _: InkStroke -> true }
        // Like the canvas, each move erases from the page the previous move left.
        fun erase(index: StrokeIndex?): List<Long> {
            var current = strokes
            return sweeps.map { (from, to) ->
                val start = System.nanoTime()
                current = InkGeometry.erase(current, from, to, 12f, 1200f, 1920f, false, index = index, editable = editable)
                System.nanoTime() - start
            }
        }
        // 1.0.38 also worked out every stroke's box again on each move: its cache held 40,000 points, a page holds 600,000.
        val legacy = sweeps.map { (from, to) ->
            val start = System.nanoTime()
            for (s in strokes) { s.points.minOf { it.x }; s.points.minOf { it.y }; s.points.maxOf { it.x }; s.points.maxOf { it.y }; s.points.maxOf { it.pressure } }
            InkGeometry.erase(strokes, from, to, 12f, 1200f, 1920f, false, editable = editable)
            System.nanoTime() - start
        }
        val fresh = page(10_000)
        val boxesStart = System.nanoTime(); fresh.forEach { it.bounds }; val boxes = System.nanoTime() - boxesStart
        val scan = erase(null)
        val index = StrokeIndex()
        val build = System.nanoTime().also { index.sync(strokes) }.let { System.nanoTime() - it }
        val tree = erase(index)
        val queryOnly = sweeps.map { (from, to) ->
            val start = System.nanoTime()
            index.near(from.x - .02f, from.y - .02f, to.x + .02f, to.y + .02f)
            System.nanoTime() - start
        }
        val copyOnly = sweeps.map {
            val start = System.nanoTime()
            val copy = ArrayList<InkStroke>(strokes.size); for (stroke in strokes) copy.add(stroke)
            System.nanoTime() - start
        }
        // Keeping the tree in step after writing one stroke, and closing a lasso, without and with the tree.
        var current = strokes
        val appendSync = List(100) { i ->
            current = current + strokes[i].copy(id = "new$i")
            val start = System.nanoTime(); index.sync(current); System.nanoTime() - start
        }
        val polygons = sweeps.map { (from, _) -> listOf(from, Offset(from.x + .1f, from.y + .03f), Offset(from.x + .05f, from.y + .1f)) }
        val lassoScan = polygons.map { polygon ->
            val start = System.nanoTime(); current.filter { InkGeometry.intersects(it, polygon) }; System.nanoTime() - start
        }
        val lassoTree = polygons.map { polygon ->
            val start = System.nanoTime()
            index.near(current, polygon.minOf { it.x }, polygon.minOf { it.y }, polygon.maxOf { it.x }, polygon.maxOf { it.y }, .00001f).filter { InkGeometry.intersects(it, polygon) }
            System.nanoTime() - start
        }
        Log.i(tag, "keeping the tree in step after a new stroke %.3f ms; closing a lasso: scan %.2f ms, R-tree %.2f ms"
            .format(median(appendSync), median(lassoScan), median(lassoTree)))
        Log.i(tag, "eraser parts: tree query %.3f ms, copying the page list %.3f ms".format(median(queryOnly), median(copyOnly)))
        Log.i(tag, "eraser move, 10000 strokes: 1.0.38 %.2f ms, scan %.2f ms, R-tree %.3f ms; building the tree once %.1f ms; first boxes of a page %.1f ms"
            .format(median(legacy), median(scan), median(tree), build / 1_000_000.0, boxes / 1_000_000.0))
    }

    @Test fun shapeDragMove() {
        val box = InkStroke("Fineliner", Color.BLACK, 2f, listOf(.5f to .3f, .7f to .3f, .7f to .4f, .5f to .4f, .5f to .3f)
            .map { InkPoint(it.first, it.second, SolidPen.EDGE) }, id = "box", engine = "shape-v1")
        val arrow = InkStroke("Fineliner", Color.BLACK, 2f, listOf(InkPoint(.1f, .35f, SolidPen.EDGE), InkPoint(.5f, .35f, SolidPen.EDGE)),
            id = "arrow", engine = "shape-v1")
        val baseline = page(10_000) + box + arrow
        val selected = setOf("box")
        val editable = { _: InkStroke -> true }
        val moves = List(100) { it * .001f }
        fun moved(dy: Float) = baseline.map { if (it.id == "box") it.copy(points = it.points.map { p -> p.copy(y = p.y + dy) }) else it }
        val movedPages = moves.map(::moved)
        // Before: the connectors were looked for again on every move.
        val perMove = moves.indices.map { i ->
            val start = System.nanoTime()
            StickyConnectors.follow(baseline, movedPages[i], selected, 0f, moves[i], 1200f, 1920f, 20f, false, editable)
            System.nanoTime() - start
        }
        val index = StrokeIndex().apply { sync(baseline) }
        val attachStart = System.nanoTime()
        val attachments = StickyConnectors.attach(baseline, selected, 1200f, 1920f, 20f, index, editable)
        val attach = System.nanoTime() - attachStart
        val follow = moves.indices.map { i ->
            val start = System.nanoTime()
            StickyConnectors.follow(movedPages[i], attachments, 0f, moves[i], 1200f, 1920f, false)
            System.nanoTime() - start
        }
        Log.i(tag, "drag move, 10000 strokes: looked up every move %.2f ms, once per drag %.3f ms (looking them up once through the R-tree %.1f ms)"
            .format(median(perMove), median(follow), attach / 1_000_000.0))
    }
}
