package com.allient.folio.desktop

import com.allient.folio.InkPoint
import com.allient.folio.InkStroke
import com.allient.folio.NotebookPage
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** Compares every pen with the picture Android drew of the same strokes (`DesktopReferenceTest` in androidApp makes it). */
class AndroidLookTest {
    private val brushes = listOf("Pen", "Gel pen", "Fineliner", "Fountain pen", "Calligraphy", "Brush pen", "Marker", "Highlighter", "Pencil", "Chalk", "Spray", "Paint brush")
    private val pens = brushes.mapIndexed { i, brush ->
        InkStroke(brush, if (brush == "Highlighter" || brush == "Marker") 0x801E2B28.toInt() else 0xFF1E2B28.toInt(), 14f,
            (0..60).map { InkPoint(.1f + .8f * it / 60f, .06f + i * .08f + .02f * sin(it / 4f), .25f + .7f * (.5f + .5f * sin(it / 9f)), it * 8L) }, engine = "jetpack-ink-v5")
    }

    @Test fun pensLookAsOnAndroid() {
        val android = Bitmap.makeFromImage(Image.makeFromEncoded(javaClass.getResourceAsStream("/android-pens.png")!!.readBytes()))
        val surface = Surface.makeRasterN32Premul(1200, 1920)
        PagePainter(PageImages()).drawPage(surface.canvas, NotebookPage(strokes = pens), 1200f, 1920f)
        val image = surface.makeImageSnapshot(); val desktop = Bitmap.makeFromImage(image)
        File("build/screens").apply { mkdirs() }.resolve("desktop-pens.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)

        val report = brushes.mapIndexed { i, brush ->
            // The band of the page this pen is in: how much darkness differs, as a share of the darkness Android put there.
            val middle = (1920 * (.06f + i * .08f)).toInt()
            var dark = 0L; var differs = 0L; var total = 0L
            for (y in (middle - 76).coerceAtLeast(0) until middle + 76) for (x in 0 until 1200) {
                val a = 255 - Color.getG(android.getColor(x, y)); val d = 255 - Color.getG(desktop.getColor(x, y))
                dark += a; total += d; differs += abs(a - d)
            }
            Triple(brush, differs.toFloat() / dark, total.toFloat() / dark)
        }
        report.forEach { (brush, differs, amount) -> println("LOOK $brush: ${(differs * 100).toInt()} % of the ink differs, amount ${(amount * 100).toInt()} %") }
        val far = report.filter { (_, differs, amount) -> differs > .1f || amount !in .95f..1.05f }
        assertTrue(far.isEmpty(), "too far from Android: $far")
    }
}
