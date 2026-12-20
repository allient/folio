package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class NativeStrokeMergeTest {
    private fun points(vararg x: Float) = x.map { InkPoint(it, it, 1f) }
    private val shape = InkStroke("Fineliner", 1, 3f, points(.1f, .2f), layerId = "top", filled = true, engine = "shape-v1", fillColor = 7)
    private val pen = InkStroke("Fountain pen", 2, 4f, points(.5f, .6f, .7f), engine = "jetpack-ink-v5")

    @Test fun strokesTheSurfaceDidNotTouchKeepEverythingAndOneItDrewIsAdded() {
        val drawn = NativeStroke("Highlighter", 3, 9f, points(.8f, .9f))
        val result = listOf(shape, pen).updatedFrom(listOf(shape.toNative(), NativeStroke("Pen", 0, 1f, points(.50001f, .6f, .7f)), drawn))
        assertSame(shape, result[0])
        assertSame(pen, result[1])
        assertEquals("Highlighter", result[2].brush)
        assertEquals(3, result.size)
    }

    @Test fun anErasedStrokeGoesAndAMovedOneIsSavedWhereItNowIs() {
        val result = listOf(shape, pen).updatedFrom(listOf(NativeStroke("Pen", 2, 4f, points(.2f, .3f, .4f))))
        assertEquals(points(.2f, .3f, .4f), result.single().points)
    }

    @Test fun twinStrokesKeepOneIdEachAndAStrokeNeverShownSurvives() {
        val twin = shape.copy(id = "twin")
        val empty = shape.copy(id = "empty", points = emptyList())
        val result = listOf(shape, twin, empty).updatedFrom(listOf(shape.toNative(), shape.toNative()))
        assertEquals(listOf("empty", shape.id, "twin"), result.map { it.id })
    }
}
