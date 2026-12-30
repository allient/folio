package com.allient.folio

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** A loop picks what lies mostly inside it, not everything it touches (issue #36: dots in a box took the box too). */
@RunWith(AndroidJUnit4::class)
class LassoPickTest {
    private fun stroke(id: String, vararg points: Pair<Float, Float>, filled: Boolean = false) = InkStroke("Fineliner", Color.BLACK, 2f,
        points.map { (x, y) -> InkPoint(x, y, .5f, 0) }, id = id, filled = filled, engine = JetpackInkEngine.FORMAT)
    private fun box(filled: Boolean = false) = stroke("box", .1f to .1f, .9f to .1f, .9f to .9f, .1f to .9f, .1f to .1f, filled = filled)
    private val dots = listOf(stroke("dot 1", .4f to .4f), stroke("dot 2", .5f to .5f, .502f to .5f))
    private fun loop(left: Float, top: Float, right: Float, bottom: Float) =
        listOf(Offset(left, top), Offset(right, top), Offset(right, bottom), Offset(left, bottom))
    private fun pick(strokes: List<InkStroke>, loop: List<Offset>) =
        InkGeometry.lassoed(strokes.filter { InkGeometry.intersects(it, loop) }, loop).map { it.id }

    @Test fun dotsInsideABoxLeaveTheBox() {
        assertEquals(listOf("dot 1", "dot 2"), pick(listOf(box()) + dots, loop(.3f, .3f, .6f, .6f)))
        assertEquals(listOf("dot 1", "dot 2"), pick(listOf(box(filled = true)) + dots, loop(.3f, .3f, .6f, .6f)))
    }

    @Test fun aLoopThatBrushesTheBoxStillLeavesIt() =
        assertEquals(listOf("dot 1", "dot 2"), pick(listOf(box()) + dots, loop(.05f, .3f, .6f, .6f)))

    @Test fun aLoopAroundEverythingTakesTheBoxToo() =
        assertEquals(listOf("box", "dot 1", "dot 2"), pick(listOf(box()) + dots, loop(.05f, .05f, .95f, .95f)))

    @Test fun aPieceOfOneLoneStrokeIsEnough() {
        val line = stroke("line", .1f to .5f, .9f to .5f)
        assertEquals(listOf("line"), pick(listOf(line), loop(.2f, .4f, .3f, .6f)))
        assertEquals(listOf("box"), pick(listOf(box(filled = true)), loop(.3f, .3f, .4f, .4f)))
    }

    @Test fun halfAWordOutsideStaysOutside() {
        val inside = stroke("inside", .3f to .5f, .5f to .5f); val leaving = stroke("leaving", .5f to .5f, .9f to .5f)
        assertEquals(listOf("inside"), pick(listOf(inside, leaving), loop(.25f, .4f, .6f, .6f)))
    }

    @Test fun theExactAreaCutsAtTheLoop() {
        val line = stroke("line", .1f to .5f, .5f to .5f, .9f to .5f)
        val (inside, outside) = InkGeometry.cut(line, loop(.3f, .4f, .7f, .6f))
        fun ends(pieces: List<InkStroke>) = pieces.map { piece -> piece.points.first().x to piece.points.last().x }
        assertEquals(1, inside.size); assertEquals(.3f, ends(inside)[0].first, 1e-4f); assertEquals(.7f, ends(inside)[0].second, 1e-4f)
        assertEquals(2, outside.size); assertEquals(.1f, ends(outside)[0].first, 1e-4f); assertEquals(.9f, ends(outside)[1].second, 1e-4f)
        assertEquals("every piece is a stroke of its own", 4, (inside + outside + line).map { it.id }.toSet().size)
        assertEquals("the point in the middle is kept", 3, inside[0].points.size)
    }

    @Test fun whatDoesNotCrossTheLoopIsLeftAsItIs() {
        val area = loop(.3f, .4f, .7f, .6f)
        val within = stroke("within", .4f to .5f, .6f to .5f); val away = stroke("away", .1f to .1f, .2f to .1f)
        assertEquals(listOf(within) to emptyList<InkStroke>(), InkGeometry.cut(within, area))
        assertEquals(emptyList<InkStroke>() to listOf(away), InkGeometry.cut(away, area))
        val dot = stroke("dot", .4f to .5f)
        assertEquals(listOf(dot) to emptyList<InkStroke>(), InkGeometry.cut(dot, area))
    }

    /** Against the slow way: every bit of a wild line, asked alone on which side it lies. */
    @Test fun aWildLineIsCutWhereItCrosses() {
        val random = java.util.Random(7)
        repeat(200) { round ->
            val centre = Offset(.5f, .5f)
            val area = List(24) { val angle = it / 24f * 6.2832f; val far = .1f + random.nextFloat() * .3f; Offset(centre.x + far * kotlin.math.cos(angle), centre.y + far * kotlin.math.sin(angle)) }
            val wild = stroke("wild", *Array(40) { random.nextFloat() to random.nextFloat() })
            val (inside, outside) = InkGeometry.cut(wild, area)
            fun length(strokes: List<InkStroke>) = strokes.sumOf { s -> s.points.zipWithNext { a, b -> kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) }.sum() }
            var expected = 0.0
            wild.points.zipWithNext { a, b -> val steps = 400
                val part = kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()) / steps
                repeat(steps) { val t = (it + .5f) / steps; if (InkGeometry.contains(Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t), area)) expected += part } }
            assertEquals("round $round", expected, length(inside), .05)
            assertEquals("nothing is lost, round $round", length(listOf(wild)), length(inside + outside), .001)
        }
    }

    @Test fun boxesAndStampsAreNotCut() {
        assertEquals(false, InkGeometry.cuttable(box(filled = true)))
        assertEquals(true, InkGeometry.cuttable(box()))
    }
}
