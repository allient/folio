package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.allient.folio.CoverTools.H
import com.allient.folio.CoverTools.Scatter
import com.allient.folio.CoverTools.W
import com.allient.folio.CoverTools.at
import com.allient.folio.CoverTools.box
import com.allient.folio.CoverTools.c
import com.allient.folio.CoverTools.dot
import com.allient.folio.CoverTools.fill
import com.allient.folio.CoverTools.frame
import com.allient.folio.CoverTools.line
import com.allient.folio.CoverTools.oval
import com.allient.folio.CoverTools.ring
import com.allient.folio.CoverTools.shape
import com.allient.folio.CoverTools.sky
import com.allient.folio.CoverTools.stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* AI and technology (the Code shelf), universe, earth and physics (the Science shelf); the same rules as CoverArtFields.kt. */

/** Draws [name] and says so, or returns false when it is no drawing of this file. */
internal fun DrawScope.drawScienceCover(name: String): Boolean {
    when (name) {
        "neural-net" -> neuralNet(); "ai-chat" -> aiChat(); "ai-mind" -> aiMind(); "cloud" -> cloud(); "headset" -> headset(); "drone" -> drone(); "satellite" -> satellite()
        "galaxy" -> galaxy(); "planets" -> planets(); "black-hole" -> blackHole(); "telescope" -> telescope(); "earth-layers" -> earthLayers(); "volcano" -> volcano()
        "crystals" -> crystals(); "strata" -> strata(); "contours" -> contours(); "cradle" -> cradle(); "prism" -> prism()
        else -> return false
    }
    return true
}

private val Paper = c(0xFFFDF8)
private fun Path.points(vararg xy: Float) { moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1]); close() }
private fun Path.circle(x: Float, y: Float, rx: Float, ry: Float = rx) = addOval(Rect(x - rx, y - ry, x + rx, y + ry))
/** The four-pointed spark. */
private fun Path.spark(x: Float, y: Float, r: Float) { moveTo(x, y - r); quadraticTo(x + r * .16f, y - r * .16f, x + r, y); quadraticTo(x + r * .16f, y + r * .16f, x, y + r); quadraticTo(x - r * .16f, y + r * .16f, x - r, y); quadraticTo(x - r * .16f, y - r * .16f, x, y - r); close() }
private fun DrawScope.stars(count: Int, seed: Int) { val scatter = Scatter(seed); repeat(count) { dot(Color.White.copy(alpha = scatter.between(.25f, .9f)), scatter.between(1f, 99f), scatter.between(1f, H - 1f), scatter.between(.2f, .7f)) } }

// ---- AI and technology ----

private fun DrawScope.neuralNet() {
    fill(c(0x191D3A)); val layers = listOf(3, 5, 5, 2); val colors = listOf(0x6FE0D2L, 0x8B7BF0L, 0xF07FB0L, 0xF6CF5FL)
    fun place(layer: Int, i: Int) = Offset(24f + layer * 22f, 70f + (i - (layers[layer] - 1) / 2f) * 19f)
    for (layer in 0..2) for (i in 0 until layers[layer]) for (k in 0 until layers[layer + 1]) { val a = place(layer, i); val b = place(layer + 1, k); val strong = (i * 3 + k * 5 + layer) % 4 == 0; line(c(colors[layer]).copy(alpha = if (strong) .9f else .25f), a.x, a.y, b.x, b.y, if (strong) 1.2f else .6f) }
    for (layer in 0..3) for (i in 0 until layers[layer]) { val p = place(layer, i); dot(c(colors[layer]).copy(alpha = .22f), p.x, p.y, 7.4f); dot(c(colors[layer]), p.x, p.y, 4.8f); dot(Color.White.copy(alpha = .7f), p.x - 1.4f, p.y - 1.4f, 1.2f) }
}

private fun DrawScope.aiChat() {
    sky(c(0x6A5AE0), c(0x9A6BE0), c(0xF09AB5))
    shape(Color.Black.copy(alpha = .12f)) { points(36f, 94f, 50f, 94f, 34f, 110f) }; box(Color.Black.copy(alpha = .12f), 24f, 45f, 68f, 52f, 13f); shape(Paper) { points(34f, 90f, 50f, 90f, 32f, 107f) }; box(Paper, 22f, 42f, 68f, 52f, 13f)
    shape(c(0x6A5AE0)) { spark(52f, 69f, 18f) }; shape(c(0xF07FA8)) { spark(74f, 56f, 8f) }; shape(c(0xF6B93B)) { spark(75f, 81f, 5.6f) }
    for ((x, y, r) in listOf(Triple(28f, 24f, 4f), Triple(86f, 26f, 2.6f), Triple(84f, 118f, 4.4f), Triple(60f, 122f, 2.4f))) shape(Color.White.copy(alpha = .75f)) { spark(x, y, r) }
}

private fun DrawScope.aiMind() {
    fill(c(0x0E3A4A)); val glow = c(0x7FE0D0); val head: Path.() -> Unit = { moveTo(44f, 118f); lineTo(44f, 100f); cubicTo(24f, 88f, 24f, 34f, 58f, 34f); cubicTo(82f, 34f, 86f, 52f, 84f, 62f); lineTo(91f, 76f); quadraticTo(92f, 79f, 88f, 80f); lineTo(85f, 80f); lineTo(84f, 94f); quadraticTo(83f, 100f, 76f, 99f); lineTo(70f, 98f); lineTo(70f, 118f); close() }
    shape(c(0x17566B), head); stroke(glow, 1.6f, head)
    val nodes = listOf(Offset(44f, 56f), Offset(56f, 45f), Offset(70f, 50f), Offset(58f, 62f), Offset(74f, 65f), Offset(46f, 74f), Offset(62f, 79f)); val links = listOf(0 to 1, 1 to 2, 1 to 3, 0 to 3, 2 to 4, 3 to 4, 3 to 5, 0 to 5, 5 to 6, 3 to 6, 4 to 6)
    for ((a, b) in links) line(glow.copy(alpha = .6f), nodes[a].x, nodes[a].y, nodes[b].x, nodes[b].y, 1f); for ((i, p) in nodes.withIndex()) dot(c(listOf(0xF6CF5F, 0xF08A6A, 0x7FE0D0)[i % 3].toLong()), p.x, p.y, if (i == 3) 5f else 3.4f)
    stroke(glow, 1.2f) { moveTo(57f, 98f); lineTo(57f, 128f); lineTo(76f, 128f) }; dot(glow, 78f, 128f, 1.8f)
}

private fun DrawScope.cloud() {
    fill(c(0xD9E8F6)); val link = c(0x4A73A8)
    for ((i, x) in listOf(34f, 57f, 80f).withIndex()) { stroke(link, 1.5f) { moveTo(57f + (i - 1) * 8f, 70f); lineTo(57f + (i - 1) * 8f, 80f + if (i == 1) 0f else 4f); lineTo(x, 80f + if (i == 1) 0f else 4f); lineTo(x, 94f) }; box(c(0x2B3E5E), x - 9f, 94f, 18f, 27f, 2.4f); for (k in 0..2) { box(c(0x45608A), x - 6.6f, 97.4f + k * 7.6f, 13.2f, 5f, 1f); dot(c(if ((i + k) % 3 == 0) 0xF6CF5F else 0x6FE0B0), x + 4f, 99.9f + k * 7.6f, 1f) } }
    fun puff(color: Color) { dot(color, 40f, 58f, 13f); dot(color, 54f, 46f, 17f); dot(color, 72f, 54f, 14f); box(color, 40f, 54f, 33f, 17f); dot(color, 73f, 58f, 13f) }
    at(0f, 2.4f) { puff(c(0xB4CDE6)) }; puff(Color.White); stroke(link, 2.6f) { moveTo(57f, 65f); lineTo(57f, 48f); moveTo(50f, 55f); lineTo(57f, 48f); lineTo(64f, 55f) }
}

private fun DrawScope.headset() {
    sky(c(0x2A1B5C), c(0x7A3B9C), c(0xF2789A)); val grid = c(0x7FE8F0)
    for (i in -7..7) line(grid.copy(alpha = .5f), 57f + i * 4f, 104f, 57f + i * 20f, H, .7f); for (i in 0..5) line(grid.copy(alpha = .5f), 0f, 104f + i * i * 1.5f, W, 104f + i * i * 1.5f, .7f)
    dot(c(0xF8C35A), 57f, 58f, 33f); for (i in 0..4) box(c(0x9E4C98).copy(alpha = .7f), 20f, 66f + i * 5.4f, 74f, 1f + i * .5f)
    stroke(c(0x1C1838), 7f) { moveTo(28f, 66f); cubicTo(28f, 30f, 86f, 30f, 86f, 66f) }; box(c(0xF3F1F8), 25f, 54f, 64f, 34f, 12f); box(c(0x1C1838), 30f, 58.6f, 54f, 24f, 9f); shape(c(0x1C1838)) { points(49f, 89f, 65f, 89f, 57f, 80f) }
    shape(Color.White.copy(alpha = .28f)) { points(38f, 60f, 50f, 60f, 42f, 81f, 33f, 77f) }; for ((x, color) in listOf(52f to 0x6FE0D2L, 62f to 0xF6CF5FL, 72f to 0xF07FB0L)) dot(c(color), x + 2f, 70.6f, 2.6f)
}

private fun DrawScope.drone() {
    sky(c(0xF6D8B8), c(0xF9EBD5)); shape(c(0xC9D6B5)) { moveTo(0f, 116f); quadraticTo(30f, 98f, 60f, 112f); quadraticTo(82f, 120f, W, 104f); lineTo(W, H); lineTo(0f, H) }; shape(c(0xE2573F).copy(alpha = .16f)) { points(57f, 72f, 84f, 122f, 30f, 122f) }
    for (s in listOf(-1f, 1f)) { line(c(0x39424A), 57f, 60f, 57f + s * 30f, 50f, 4f); box(c(0x39424A), 57f + s * 30f - 2.6f, 42f, 5.2f, 12f, 2f); oval(c(0x8791A6).copy(alpha = .55f), 57f + s * 30f, 41f, 15f, 1.9f); dot(c(0x24292B), 57f + s * 30f, 41f, 1.6f); stroke(c(0x39424A), 2f) { moveTo(57f + s * 9f, 68f); lineTo(57f + s * 15f, 80f); moveTo(57f + s * 10f, 80f); lineTo(57f + s * 20f, 80f) } }
    box(c(0xE2573F), 41f, 51f, 32f, 18f, 8f); box(Color.White.copy(alpha = .3f), 46f, 54f, 18f, 3f, 1.5f); dot(c(0x24292B), 57f, 71f, 6.6f); dot(c(0x6FB8D8), 57f, 71f, 3.8f); dot(Color.White, 55.6f, 69.6f, 1.1f)
    for (i in 0..1) for (s in listOf(-1f, 1f)) drawArc(c(0x39424A).copy(alpha = .5f), if (s > 0) -30f else 150f, 60f, false, Offset(57f - 8f - i * 6f, 24f - 8f - i * 6f), Size(16f + i * 12f, 16f + i * 12f), style = Stroke(1.4f)); dot(c(0x39424A).copy(alpha = .7f), 57f, 24f, 2f)
}

private fun DrawScope.satellite() {
    fill(c(0x101B38)); stars(60, 19); dot(c(0x2E6FA8), 40f, 168f, 62f); clipPath(Path().apply { circle(40f, 168f, 62f) }) { shape(c(0x5FA777)) { moveTo(10f, 118f); quadraticTo(34f, 104f, 44f, 120f); quadraticTo(56f, 130f, 40f, H); lineTo(0f, H) }; shape(c(0x5FA777)) { moveTo(66f, 116f); quadraticTo(84f, 120f, 86f, H); lineTo(64f, H) } }; ring(c(0x8FD0F0).copy(alpha = .35f), 40f, 168f, 64f, 2.4f)
    at(60f, 52f, 1f, -28f) { for (s in listOf(-1f, 1f)) { line(c(0xC9CED2), 0f, 0f, s * 14f, 0f, 2f); box(c(0x3F78C0), if (s < 0) -38f else 13f, -9f, 25f, 18f, 1f); for (i in 1..4) line(Color.White.copy(alpha = .5f), (if (s < 0) -38f else 13f) + i * 5f, -9f, (if (s < 0) -38f else 13f) + i * 5f, 9f, .6f); line(Color.White.copy(alpha = .5f), if (s < 0) -38f else 13f, 0f, if (s < 0) -13f else 38f, 0f, .6f) }
        box(c(0xE3B75C), -8f, -11f, 16f, 22f, 2f); box(c(0xF4D48A), -8f, -11f, 5f, 22f, 2f); line(c(0xC9CED2), 0f, 11f, 0f, 17f, 1.6f); shape(c(0xF1F5F6)) { moveTo(-9f, 24f); quadraticTo(0f, 9f, 9f, 24f); close() }; line(c(0xE2573F), 0f, 22f, 0f, 28f, 1.2f); dot(c(0xE2573F), 0f, 28.6f, 1.5f) }
    for (i in 0..2) drawArc(c(0x6FE0D2).copy(alpha = .9f - i * .25f), 40f, 50f, false, Offset(75f - 8f - i * 6f, 80f - 8f - i * 6f), Size(16f + i * 12f, 16f + i * 12f), style = Stroke(1.5f))
}

// ---- Universe ----

private fun DrawScope.galaxy() {
    fill(c(0x120F2E)); stars(70, 7); val scatter = Scatter(53); val colors = listOf(0xF6D8F0L, 0xA98BF0L, 0x6FA8F0L, 0xF07FB0L, 0xFFF3D0L)
    at(56f, 70f, 1f, -28f) { drawOval(Brush.radialGradient(listOf(c(0x7A4FB0).copy(alpha = .75f), Color.Transparent), Offset.Zero, 46f), Offset(-46f, -30f), Size(92f, 60f))
        for (arm in 0..1) for (i in 0..230) { val t = i / 230f; val a = arm * PI.toFloat() + t * 7.4f; val r = 5f + t * 41f; val spread = 1f + t * 4.6f; dot(c(colors[i % 5]).copy(alpha = scatter.between(.45f, 1f)), r * cos(a) + scatter.between(-spread, spread), r * .6f * sin(a) + scatter.between(-spread, spread) * .7f, scatter.between(.35f, 1.25f)) }
        drawCircle(Brush.radialGradient(listOf(Color.White, c(0xFFE9B8), c(0xF0A0C0).copy(alpha = .5f), Color.Transparent), Offset.Zero, 14f), 14f, Offset.Zero) }
}

private fun DrawScope.planets() {
    fill(c(0x1C2340)); stars(46, 31)
    fun ball(x: Float, y: Float, r: Float, base: Long, bands: DrawScope.() -> Unit = {}) { val disc = Path().apply { circle(x, y, r) }; dot(c(base), x, y, r); clipPath(disc) { bands(); shape(Color.Black.copy(alpha = .20f)) { circle(x, y, r * 1.02f); circle(x - r * .34f, y - r * .22f, r * 1.02f); fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd } } }
    ball(24f, 20f, 5f, 0xB9A48C); ball(48f, 24f, 8f, 0xE8B060) { box(c(0xF3CB8C), 38f, 21f, 20f, 3f) }; ball(80f, 26f, 9.4f, 0x3F8FCB) { shape(c(0x6DB574)) { circle(76f, 22f, 5f, 3.6f); circle(84f, 31f, 4f, 3f) } }; ball(24f, 50f, 6.6f, 0xD8573F) { box(c(0xB8432E), 16f, 51f, 16f, 2f) }
    ball(62f, 64f, 21f, 0xE3BE92) { for ((i, color) in listOf(0xC98A5EL, 0xF1DDBFL, 0xB9764CL, 0xF1DDBFL, 0xC98A5EL).withIndex()) box(c(color), 38f, 48f + i * 7f, 48f, 3.4f); oval(c(0xC4553D), 70f, 73f, 5f, 2.8f) }
    at(37f, 107f, 1f, -16f) { stroke(c(0xD9BE86), 3f) { circle(0f, 0f, 24f, 6f) }; dot(c(0xEBCF8E), 0f, 0f, 13f); box(c(0xD3AE6A), -12f, 1f, 24f, 2.6f); clipPath(Path().apply { addRect(Rect(-30f, 0f, 30f, 12f)) }) { stroke(c(0xF3E3BC), 3f) { circle(0f, 0f, 24f, 6f) } } }
    ball(82f, 101f, 9.4f, 0x9ADBDD); ball(76f, 126f, 9f, 0x4566C8) { box(c(0x6F8DE0), 66f, 122f, 20f, 2f) }
}

private fun DrawScope.blackHole() {
    fill(c(0x0A0A14)); stars(64, 43)
    at(56f, 68f, 1f, -14f) { for (i in 0..13) { val t = i / 13f; stroke(Color.hsv(18f + 28f * t, .92f - .5f * t, 1f).copy(alpha = .18f + .5f * t), 2.3f) { circle(0f, 0f, 44f - t * 20f, (44f - t * 20f) * .24f) } }
        for (i in 0..5) ring(Color.hsv(24f + i * 5f, .8f - i * .11f, 1f).copy(alpha = .25f + i * .13f), 0f, 0f, 27f - i * 1.5f, 1.8f); dot(Color.Black, 0f, 0f, 18.6f); ring(c(0xFFF1CC), 0f, 0f, 18.8f, .9f)
        clipPath(Path().apply { addRect(Rect(-50f, 0f, 50f, 20f)) }) { for (i in 0..13) { val t = i / 13f; stroke(Color.hsv(18f + 28f * t, .92f - .5f * t, 1f).copy(alpha = .3f + .6f * t), 2.3f) { circle(0f, 0f, 44f - t * 20f, (44f - t * 20f) * .24f) } } } }
}

private fun DrawScope.telescope() {
    sky(c(0x16204A), c(0x3B4A86), c(0x9A78A8)); stars(44, 61); for ((x, y, r) in listOf(Triple(84f, 22f, 5f), Triple(66f, 14f, 2.8f), Triple(92f, 44f, 3f))) shape(c(0xFBE7B0)) { spark(x, y, r) }
    shape(c(0x10152E)) { moveTo(0f, 122f); quadraticTo(50f, 104f, W, 120f); lineTo(W, H); lineTo(0f, H) }; for (s in listOf(-1f, 0f, 1f)) line(c(0xB98A5E), 50f, 80f, 50f + s * 17f, 121f, 2.8f)
    at(52f, 72f, 1f, -38f) { box(c(0xE2B354), 28f, -10f, 6f, 20f, 1.6f); box(c(0xD8573F), 0f, -8.6f, 29f, 17.2f, 1f); box(c(0xB8432E), 0f, 2f, 29f, 6.6f, 1f); box(c(0xE2B354), -2f, -8.6f, 4f, 17.2f, 1f); box(c(0xF1EDE4), -22f, -6f, 20f, 12f, 1f); box(c(0xCFC7B6), -22f, 1.6f, 20f, 4.4f, 1f); box(c(0x24292B), -30f, -3.8f, 9f, 7.6f, 1.6f); box(c(0xE2B354), -12f, -12f, 20f, 3.4f, 1.7f) }; dot(c(0xE2B354), 50f, 80f, 4f)
}

// ---- Earth ----

private fun DrawScope.earthLayers() {
    fill(c(0x1F2E4A)); stars(30, 5); val x = 56f; val y = 68f; val globe = Path().apply { circle(x, y, 38f) }; dot(c(0x3F8FCB), x, y, 38f)
    clipPath(globe) { shape(c(0x6DB574)) { moveTo(20f, 52f); cubicTo(28f, 36f, 44f, 40f, 42f, 54f); cubicTo(40f, 66f, 30f, 62f, 32f, 76f); lineTo(16f, 80f) }; shape(c(0x6DB574)) { moveTo(34f, 84f); cubicTo(46f, 80f, 54f, 88f, 48f, 108f); lineTo(34f, 104f) }; shape(c(0x6DB574)) { moveTo(48f, 28f); quadraticTo(60f, 34f, 74f, 30f); lineTo(70f, 24f) } }
    // A quarter taken out: crust, mantle, outer and inner core.
    for ((r, color) in listOf(38f to 0x8C5A3AL, 35.4f to 0xC4452EL, 28f to 0xE2673AL, 19f to 0xF2A33CL, 10f to 0xFBE08AL)) drawArc(c(color), -52f, 104f, true, Offset(x - r, y - r), Size(r * 2, r * 2))
    for ((i, color) in listOf(0x8C5A3AL, 0xE2673AL, 0xF2A33CL, 0xFBE08AL).withIndex()) dot(c(color), 34f + i * 15f, 119f, 3f)
}

private fun DrawScope.volcano() {
    sky(c(0x4B2A4F), c(0xB5475A), c(0xF6A35C)); for ((x, y, r) in listOf(Triple(50f, 34f, 10f), Triple(62f, 26f, 13f), Triple(76f, 33f, 10f), Triple(60f, 42f, 9f))) dot(c(0x5B4156).copy(alpha = .9f), x, y, r)
    for ((dx, h) in listOf(-15f to 20f, -7f to 29f, 1f to 33f, 9f to 27f, 17f to 18f)) { stroke(c(0xF8B43C), 1.6f) { moveTo(57f + dx * .2f, 62f); quadraticTo(57f + dx * .6f, 62f - h * 1.2f, 57f + dx, 62f - h * .8f) }; dot(c(0xFBE08A), 57f + dx, 62f - h * .8f, 1.7f) }
    shape(c(0x3A2A38)) { moveTo(6f, H - 18f); quadraticTo(38f, 104f, 46f, 60f); lineTo(68f, 60f); quadraticTo(76f, 104f, 108f, H - 18f) }; shape(c(0x553C4C)) { moveTo(57f, 60f); lineTo(68f, 60f); quadraticTo(76f, 104f, 108f, H - 18f); lineTo(70f, H - 18f) }
    oval(c(0xF8B43C), 57f, 60f, 11f, 2.8f); stroke(c(0xF0642E), 5f) { moveTo(55f, 61f); cubicTo(50f, 80f, 64f, 88f, 54f, 106f); quadraticTo(50f, 116f, 56f, 124f) }; stroke(c(0xF8B43C), 1.8f) { moveTo(55f, 61f); cubicTo(50f, 80f, 64f, 88f, 54f, 106f); quadraticTo(50f, 116f, 56f, 124f) }; stroke(c(0xF0642E), 3f) { moveTo(63f, 61f); quadraticTo(66f, 78f, 74f, 90f) }
    box(c(0x241A28), 0f, H - 19f, W, 20f)
}

private fun DrawScope.crystals() {
    fill(c(0xE9DDF0)); oval(c(0xC9B3D6), 57f, 112f, 38f, 6f)
    fun crystal(x: Float, y: Float, w: Float, h: Float, turn: Float, light: Long, middle: Long, dark: Long) = at(x, y, 1f, turn) { shape(c(middle)) { points(-w, 0f, -w, -h, 0f, -h - w * 1.7f, 0f, 4f) }; shape(c(dark)) { points(0f, 4f, 0f, -h - w * 1.7f, w, -h, w, 0f) }; shape(c(light)) { points(-w, -h, 0f, -h - w * 1.7f, w * .3f, -h + w * .5f) }; line(Color.White.copy(alpha = .5f), -w * .6f, -h + w, -w * .6f, -4f, .8f) }
    crystal(40f, 108f, 7f, 30f, -30f, 0xF2C9E8, 0xD98AC4, 0xB05FA0); crystal(75f, 108f, 7.4f, 34f, 27f, 0xC9E4F4, 0x7FB4DC, 0x4F86B8); crystal(57f, 110f, 10.5f, 56f, -2f, 0xDCD0F8, 0xA48BE0, 0x7357BC); crystal(46f, 111f, 6f, 24f, -11f, 0xD0F0E6, 0x7FCFB8, 0x4A9E88); crystal(68f, 111f, 6f, 20f, 12f, 0xF8DDB8, 0xF0B060, 0xC9823A)
    for ((x, y, r) in listOf(Triple(28f, 40f, 4f), Triple(84f, 34f, 5f), Triple(78f, 56f, 2.4f))) shape(Color.White) { spark(x, y, r) }
}

private fun DrawScope.strata() {
    sky(c(0xBFE0EA), c(0xF4EFDC)); dot(c(0xF6C667), 78f, 20f, 8f); val layers = listOf(0x7FA96BL, 0x9A6B45L, 0xD8A868L, 0xB9603CL, 0xE9CFA0L, 0x7D6A66L, 0x55485AL)
    fun top(x: Float, i: Int) = 40f + i * 15f + 5f * sin(x / 100f * 6.6f + i * .32f) - (if (x > 62f) 9f else 0f)
    for ((i, color) in layers.withIndex()) shape(c(color)) { moveTo(0f, H); lineTo(0f, top(0f, i)); var x = 2f; while (x <= W) { lineTo(x, top(x, i)); x += .5f }; lineTo(W, H) }
    val scatter = Scatter(37); for (i in 1..6) repeat(16) { val x = scatter.between(2f, 98f); val y = top(x, i) + scatter.between(3f, 12f); if (i % 2 == 0) dot(Color.Black.copy(alpha = .16f), x, y, scatter.between(.5f, 1.2f)) else line(Color.White.copy(alpha = .22f), x, y, x + 4f, y, .8f) }
    line(c(0x33272B), 62f, 30f + 8f, 62f, H, 1.3f); at(32f, 94f, 1f, 12f) { val shell = Path(); for (i in 0..70) { val a = i * .27f; val r = .6f + i * .115f; if (i == 0) shell.moveTo(r * cos(a), r * sin(a)) else shell.lineTo(r * cos(a), r * sin(a)) }; dot(c(0xF6E9D0), 0f, 0f, 9f); drawPath(shell, c(0x8C6239), style = Stroke(1.3f)) }
}

private fun DrawScope.contours() {
    fill(c(0xE6E2C6)); val tones = listOf(0xD3DBB2L, 0xB9CDA0L, 0x9ABB8CL, 0x7BA57CL, 0x5E8C6CL, 0x47745CL)
    fun hill(x: Float, y: Float, size: Float, seed: Float, from: Int) { for (i in from..5) { val r = size * (1f - (i - from) / (6f - from) * .92f); val outline: Path.() -> Unit = { for (k in 0..72) { val a = k * 5f * PI.toFloat() / 180f; val d = r * (1f + .13f * sin(a * 3f + seed) + .08f * sin(a * 5f + seed * 2f)); if (k == 0) moveTo(x + d * cos(a), y + d * sin(a) * 1.15f) else lineTo(x + d * cos(a), y + d * sin(a) * 1.15f) }; close() }; shape(c(tones[i]), outline); stroke(c(0x3E5F4C).copy(alpha = .55f), .6f, outline) } }
    hill(66f, 48f, 52f, 1.2f, 0); hill(28f, 112f, 36f, 3.4f, 1); hill(88f, 120f, 22f, .4f, 2)
    stroke(c(0x4A8FC0), 2.6f) { moveTo(0f, 66f); cubicTo(22f, 78f, 34f, 74f, 50f, 92f); cubicTo(60f, 104f, 58f, 122f, 66f, H) }; for (i in 0..7) { val t = i / 7f; dot(c(0xD8432F), 24f + t * 40f, 116f - t * 66f + 7f * sin(t * 6f), 1f) }; shape(c(0xD8432F)) { moveTo(65f, 49f); cubicTo(52f, 33f, 58f, 25f, 65f, 25f); cubicTo(72f, 25f, 78f, 33f, 65f, 49f) }; dot(Paper, 65f, 34f, 3.4f)
}

// ---- Physics ----

private fun DrawScope.cradle() {
    fill(c(0xF2D9C6)); box(c(0xE3BFA5), 0f, 112f, W, H - 112f); val rail = c(0x2B3E58)
    box(rail, 24f, 34f, 66f, 4f, 2f); box(rail, 24f, 34f, 3.4f, 74f, 1.7f); box(rail, 86.6f, 34f, 3.4f, 74f, 1.7f); box(c(0x8C5A3A), 19f, 106f, 76f, 8f, 2.4f)
    fun ball(x: Float, y: Float, from: Float) { line(rail.copy(alpha = .7f), from, 38f, x, y, .8f); dot(c(0x7D8A96), x, y, 5.8f); dot(c(0xB9C4CC), x - 1f, y - 1.2f, 4.2f); dot(Color.White, x - 2f, y - 2.4f, 1.4f) }
    for (i in 1..4) ball(38f + i * 11.6f - 4f, 88f, 38f + i * 11.6f - 4f); val a = 34f * PI.toFloat() / 180f; ball(34f - 40f * sin(a) * .55f + 0f, 38f + 45f * cos(a) + 2f, 34f); for (i in 0..1) drawArc(c(0xD8573F).copy(alpha = .8f - i * .35f), 100f + i * 6f, 14f, false, Offset(34f - 50f, 38f - 50f), Size(100f, 100f), style = Stroke(1.4f))
}

private fun DrawScope.prism() {
    fill(c(0xEAF1EC)); for (i in 0..14) line(c(0xD3E0D8), 0f, i * 10f, W, i * 10f, .5f); for (i in 0..10) line(c(0xD3E0D8), i * 10f, 0f, i * 10f, H, .5f); val a = Offset(45f, 66f); shape(c(0xF0BF36)) { points(0f, 87f, 0f, 90f, a.x, a.y + 1f, a.x, a.y - .6f) }
    for ((i, hue) in listOf(0f, 28f, 52f, 130f, 200f, 240f, 280f).withIndex()) { shape(Color.hsv(hue, .62f, .9f)) { points(66f, 62.6f + i * .9f, 66f, 63.6f + i * .9f, W + 1f, 71.4f + i * 6f, W + 1f, 65.4f + i * 6f) }; shape(Color.hsv(hue, .3f, 1f).copy(alpha = .35f)) { points(a.x, a.y - .5f, a.x, a.y + .5f, 66f, 63.6f + i * .9f, 66f, 62.6f + i * .9f) } }
    val glass: Path.() -> Unit = { points(56f, 38f, 84f, 90f, 28f, 90f) }; shape(c(0x6FA8D0).copy(alpha = .30f), glass); stroke(c(0x2B4C73), 2f, glass)
}
