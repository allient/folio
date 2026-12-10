package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Drawing the same ink again reuses what was built for it, however much of it there is (issue 22). */
class InkMeshCacheTest {
    private fun scribbles(count: Int, points: Int): List<InkStroke> {
        val random = Random(11)
        return List(count) {
            var x = random.nextFloat(); var y = random.nextFloat()
            InkStroke("Pen", android.graphics.Color.BLACK, 2f, List(points) { x += (random.nextFloat() - .5f) * .01f; y += (random.nextFloat() - .5f) * .01f; InkPoint(x, y, .5f, it * 8L) }, engine = JetpackInkEngine.FORMAT)
        }
    }

    @Test fun aSecondDrawOfManyStrokesReusesTheirMeshes() {
        val engine = JetpackInkEngine()
        val strokes = scribbles(1200, 60)
        val canvas = Canvas(Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888))
        fun pass(): Long { val start = SystemClock.uptimeMillis(); strokes.forEach { engine.draw(canvas, it, 1200f, 1920f) }; return SystemClock.uptimeMillis() - start }
        val cold = pass()
        val warm = pass()
        assertTrue("The first draw took $cold ms and the second $warm ms: the meshes were built again", warm * 3 < cold)
    }

    @Test fun aSecondEngineFindsTheMeshesTheFirstBuilt() {
        val strokes = scribbles(400, 60)
        val canvas = Canvas(Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888))
        val first = JetpackInkEngine()
        val start = SystemClock.uptimeMillis(); strokes.forEach { first.draw(canvas, it, 1200f, 1920f) }; val cold = SystemClock.uptimeMillis() - start
        val second = JetpackInkEngine()
        val again = SystemClock.uptimeMillis(); strokes.forEach { second.draw(canvas, it, 1200f, 1920f) }; val warm = SystemClock.uptimeMillis() - again
        assertTrue("Another page view of the same ink took $warm ms after $cold ms", warm * 3 < cold)
    }
}
