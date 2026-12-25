package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class NativeSurfacesTest {
    @Test fun aNativeStrokeBecomesAPlainInkStrokeThatEveryVersionCanDraw() {
        val native = NativeStroke("Pen", 0xFF123456.toInt(), 2.5f, listOf(InkPoint(.1f, .2f, .5f, 3), InkPoint(.3f, .4f, 1f, 9)))
        val stroke = native.toInkStroke("s1")
        // The "legacy" engine is a plain line: Android and older versions draw it, so ink written on iPad opens everywhere.
        assertEquals("legacy", stroke.engine)
        assertEquals("s1", stroke.id)
        assertEquals(native.points, stroke.points)
        val back = stroke.toNative()
        assertEquals(native.color, back.color); assertEquals(native.width, back.width); assertEquals(native.points, back.points)
    }

    @Test fun inkWrittenOnIPadSurvivesTheNotebookFile() {
        val stroke = NativeStroke("Pen", -1, 3f, listOf(InkPoint(.25f, .5f, .75f, 12))).toInkStroke("s1")
        val note = Notebook(id = "n", title = "N", pages = listOf(NotebookPage(id = "p", strokes = listOf(stroke))), createdAt = 1, updatedAt = 1, openedAt = 1)
        assertEquals(listOf(stroke), NotebookJsonReader().parse(NotebookJson.notebook(note)).pages.single().strokes)
    }
}
