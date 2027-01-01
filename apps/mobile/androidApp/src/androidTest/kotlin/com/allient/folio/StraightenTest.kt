package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Writing in the lasso set straight (issue #60), with letters written by hand. */
class StraightenTest : WebPanelScreen() {
    private fun slanted(text: String, top: Float, degrees: Float): List<InkStroke> {
        val a = Math.toRadians(degrees.toDouble()).toFloat(); val x0 = .1f * 600f; val y0 = top * 960f
        return WrittenInk.write(text, 60f, top * 960f, 40f).map { s -> s.copy(id = newId(), points = s.points.map { p -> val x = p.x * 600f - x0; val y = p.y * 960f - y0
            p.copy(x = (x0 + x * cos(a) - y * sin(a)) / 600f, y = (y0 + x * sin(a) + y * cos(a)) / 960f) }) }
    }
    private val page = NotebookPage(strokes = slanted("the quick brown fox", .22f, -9f) + slanted("jumps over my lazy dog", .32f, -4f) + slanted("and plays happily", .4f, 7f))


    private fun picture(page: NotebookPage, name: String) = File(context.cacheDir, name).outputStream().use { out ->
        Bitmap.createBitmap(600, 960, Bitmap.Config.ARGB_8888).also { NotebookRenderer.drawPage(Canvas(it), page, 600, 960, context.filesDir, true) }.compress(Bitmap.CompressFormat.PNG, 100, out)
    }

    /** How much the right half of a line stands lower than its left half. */
    private fun drop(line: List<InkStroke>): Float { val middle = line.map { it.bounds.left }.average(); fun low(s: List<InkStroke>): Float { val all = s.map { it.bounds.bottom * 960f }.sorted(); return all[all.size / 2] }
        return low(line.filter { it.bounds.left > middle }) - low(line.filter { it.bounds.left <= middle }) }

    @Test fun theWritingInTheLassoBecomesStraight() = notebook("Single Page", listOf(page)) {
        val view = pages().first(); val box = Rect(); instrumentation.runOnMainSync { view.getGlobalVisibleRect(box) }
        tap("rail-lasso"); await("the lasso") { view.mode == CanvasMode.Lasso }
        instrumentation.runOnMainSync { view.onSelectionChanged(view.strokes.map { it.id }.toSet()) }; Thread.sleep(700)
        val before = view.strokes; assertTrue(abs(drop(before.take(before.size / 3))) > 15f)
        picture(page, "straight-before.png")
        instrumentation.runOnMainSync { view.onCanvasAction(CanvasAction.Straighten) }; await("straight writing") { view.strokes != before }
        picture(page.copy(strokes = view.strokes), "straight-after.png")
        val sizes = listOf("the quick brown fox", "jumps over my lazy dog", "and plays happily").map { WrittenInk.write(it, 60f, 100f, 40f).size }
        var from = 0
        for (size in sizes) { val line = view.strokes.subList(from, from + size); from += size; assertTrue("${drop(line)}", abs(drop(line)) < 7f) }
        assertEquals(before.map { it.id }, view.strokes.map { it.id }); assertEquals("still selected", before.size, view.selectedStrokeIds.size)
        tap("action-undo"); await("the writing as it was") { view.strokes == before }
    }
}
