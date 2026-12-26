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
}
