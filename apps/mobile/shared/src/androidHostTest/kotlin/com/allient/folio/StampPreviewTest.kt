package com.allient.folio

import java.awt.BasicStroke
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Draws every stamp into build/stamp-previews: one contact sheet per group (`<group>.png`, each stamp labelled with its id),
 * to look at the drawings while making them. Runs with the host tests and asserts nothing.
 */
class StampPreviewTest {
    @Test fun writePreviews() {
        val dir = File("build/stamp-previews").apply { mkdirs() }
        val cell = 220; val columns = 6
        for (group in Stamps.groups) {
            val stamps = Stamps.inGroup(group)
            if (stamps.isEmpty()) continue
            val rows = (stamps.size + columns - 1) / columns
            val image = BufferedImage(cell * columns, (cell + 24) * rows, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color.WHITE; g.fillRect(0, 0, image.width, image.height)
            stamps.forEachIndexed { index, stamp ->
                val ox = (index % columns) * cell; val oy = (index / columns) * (cell + 24)
                g.color = Color(0xDDDDDD); g.stroke = BasicStroke(1f); g.drawRect(ox + 10, oy + 10, cell - 20, cell - 20)
                val scale = (cell - 20) / 100f
                val line = Stamps.outline(stamp)
                val solid = Path2D.Float(); val dashed = Path2D.Float()
                var previous: Pair<Float, Float>? = null; var run = -1f
                for (i in 0 until line.size / 3) {
                    val x = ox + 10 + line[i * 3] * scale; val y = oy + 10 + line[i * 3 + 1] * scale; val code = line[i * 3 + 2]
                    val from = previous
                    if (from != null && code != Stamps.LIFT) {
                        // Runs stay one path, as in the app, so dashes flow around curves.
                        val path = if (code == Stamps.HIDDEN) dashed else solid
                        if (run != code) path.moveTo(from.first, from.second)
                        path.lineTo(x, y)
                    }
                    run = code; previous = x to y
                }
                g.color = Color(0x232927)
                g.stroke = BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(solid)
                g.stroke = BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(8f, 6f), 0f); g.draw(dashed)
                g.color = Color(0x2F7A68); g.drawString(stamp.id, ox + 12, oy + cell + 14)
            }
            g.dispose()
            ImageIO.write(image, "png", File(dir, "$group.png"))
        }
    }
}
