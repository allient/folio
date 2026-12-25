package com.allient.folio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.sin

/**
 * Draws every pen as Android does and saves the picture the desktop app compares itself with
 * (`desktopApp/src/test/resources/android-pens.png`, `AndroidLookTest`). The strokes are those of `AndroidLookTest.pens`:
 * change both together. After a change of the ink engine, run this and copy `files/android-pens.png` there.
 */
@RunWith(AndroidJUnit4::class)
class DesktopReferenceTest {
    @Test fun drawEveryPen() {
        val brushes = listOf("Pen", "Gel pen", "Fineliner", "Fountain pen", "Calligraphy", "Brush pen", "Marker", "Highlighter", "Pencil", "Chalk", "Spray", "Paint brush")
        val bitmap = Bitmap.createBitmap(1200, 1920, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.WHITE) }
        val engine = JetpackInkEngine()
        try {
            brushes.forEachIndexed { i, brush ->
                val points = (0..60).map { InkPoint(.1f + .8f * it / 60f, .06f + i * .08f + .02f * sin(it / 4f), .25f + .7f * (.5f + .5f * sin(it / 9f)), it * 8L) }
                val color = if (brush == "Highlighter" || brush == "Marker") 0x801E2B28.toInt() else 0xFF1E2B28.toInt()
                engine.draw(canvas, InkStroke(brush, color, 14f, points, engine = JetpackInkEngine.FORMAT), 1200f, 1920f)
            }
        } finally { engine.release() }
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "android-pens.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
