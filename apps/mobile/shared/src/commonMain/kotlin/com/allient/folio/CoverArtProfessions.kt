package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/* More covers of the fields; the same rules as CoverArtFields.kt. */

/** Draws [name] and says so, or returns false when it is no drawing of this file. */
internal fun DrawScope.drawProfessionCover(name: String): Boolean {
    when (name) {
        "backpack" -> backpack(); "graduation" -> graduation(); "owl" -> owl(); "ruler-set" -> rulerSet(); "paper-planes" -> paperPlanes()
        "week" -> week(); "sun-moon" -> sunMoon(); "hourglass" -> hourglass(); "goal" -> goal(); "moon-phases" -> moonPhases()
        "quill" -> quill(); "ink-bottle" -> inkBottle(); "open-book" -> openBook(); "speech-bubbles" -> speechBubbles(); "book-spines" -> bookSpines()
        "skyline" -> skyline(); "desk" -> desk(); "donut-chart" -> donutChart(); "gears" -> gears(); "team" -> team()
        "lungs" -> lungs(); "brain" -> brain(); "bandages" -> bandages(); "teeth" -> teeth(); "first-aid" -> firstAid()
        "palette" -> palette(); "golden-spiral" -> goldenSpiral(); "layer-stack" -> layerStack(); "tiles" -> tiles(); "colour-wheel" -> colourWheel()
        "terminal" -> terminal(); "robot" -> robot(); "circuit" -> circuit(); "key-caps" -> keyCaps(); "pixel-heart" -> pixelHeart()
        "compass" -> compass(); "columns" -> columns(); "stairs" -> stairs(); "bridge" -> bridge(); "house" -> house()
        "school" -> school(); "pencil-cup" -> pencilCup(); "gold-stars" -> goldStars(); "school-bus" -> schoolBus(); "puzzle" -> puzzle()
        "microscope" -> microscope(); "molecules" -> molecules(); "orbits" -> orbits(); "magnet" -> magnet(); "cells" -> cells()
        "guitar" -> guitar(); "headphones" -> headphones(); "cassette" -> cassette(); "equalizer" -> equalizer(); "drums" -> drums()
        else -> return drawScienceCover(name)
    }
    return true
}

private val Dark = c(0x24292B)
private val Paper = c(0xFFFDF8)

private fun Path.circle(x: Float, y: Float, rx: Float, ry: Float = rx) = addOval(Rect(x - rx, y - ry, x + rx, y + ry))
private fun Path.points(vararg xy: Float) { moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1]); close() }
private fun Path.star(x: Float, y: Float, r: Float) { for (i in 0 until 10) { val a = (i * 36 - 90) * PI.toFloat() / 180f; val k = if (i % 2 == 0) r else r * .48f; if (i == 0) moveTo(x + k * cos(a), y + k * sin(a)) else lineTo(x + k * cos(a), y + k * sin(a)) }; close() }

// ---- Learn ----

private fun DrawScope.backpack() {
    fill(c(0xF7DDB0)); dot(c(0xFBEBCD), 57f, 68f, 41f)
    stroke(c(0x1F4E63), 4f) { moveTo(47f, 38f); cubicTo(47f, 24f, 67f, 24f, 67f, 38f) }
    for (s in listOf(-1f, 1f)) box(c(0x235A72), 57f + s * 29f - 6f, 74f, 12f, 28f, 5f)
    shape(c(0x2F7A94)) { moveTo(30f, 108f); lineTo(30f, 58f); cubicTo(30f, 28f, 84f, 28f, 84f, 58f); lineTo(84f, 108f); quadraticTo(84f, 112f, 80f, 112f); lineTo(34f, 112f); quadraticTo(30f, 112f, 30f, 108f) }
    stroke(c(0x1F4E63), 1.4f) { moveTo(36f, 66f); lineTo(36f, 58f); cubicTo(36f, 38f, 78f, 38f, 78f, 58f); lineTo(78f, 66f) }
    box(c(0xE98A3B), 37f, 76f, 40f, 30f, 4f); box(c(0xD0722A), 37f, 76f, 40f, 9f, 3f); box(c(0xF6E7D0), 54f, 82f, 6f, 8f, 2f)
    shape(c(0xF6D061)) { star(57f, 55f, 7f) }
}

private fun DrawScope.graduation() {
    fill(c(0x243B63)); val scatter = Scatter(17); val confetti = listOf(0xF0BF36L, 0xE2673AL, 0x7DB8B0L, 0xF3EEE4L)
    repeat(46) { val x = scatter.between(4f, 98f); val y = scatter.between(4f, 138f); at(x, y, 1f, scatter.between(0f, 180f)) { box(c(confetti[it % 4]).copy(alpha = .8f), -1.6f, -.7f, 3.2f, 1.4f, .4f) } }
    dot(c(0x2F4B7C), 57f, 68f, 35f)
    shape(c(0x10192B)) { moveTo(40f, 66f); lineTo(40f, 82f); quadraticTo(57f, 93f, 74f, 82f); lineTo(74f, 66f); close() }
    shape(c(0x1B2740)) { points(57f, 45f, 92f, 60f, 57f, 75f, 22f, 60f) }; stroke(c(0x465A83), .8f) { points(57f, 45f, 92f, 60f, 57f, 75f, 22f, 60f) }
    stroke(c(0xF0BF36), 1.4f) { moveTo(57f, 60f); lineTo(83f, 65f); lineTo(83f, 82f) }; dot(c(0xF0BF36), 57f, 60f, 1.8f); shape(c(0xF0BF36)) { points(81.4f, 81f, 84.6f, 81f, 86f, 92f, 80f, 92f) }
}

private fun DrawScope.owl() {
    fill(c(0xDCE7D5)); dot(c(0xEDF3E8), 57f, 64f, 38f); line(c(0x7A5236), 14f, 106f, W, 106f, 4f)
    shape(c(0x8A5A3C)) { moveTo(33f, 34f); quadraticTo(57f, 46f, 81f, 34f); cubicTo(90f, 60f, 88f, 104f, 57f, 104f); cubicTo(26f, 104f, 24f, 60f, 33f, 34f) }
    shape(c(0xE9CDA5)) { circle(57f, 84f, 16f, 19f) }
    for (row in 0..2) for (i in 0..(3 - row % 2)) { val x = 57f + (i - (3 - row % 2) / 2f) * 7f; stroke(c(0xB98A5E), 1.1f) { moveTo(x - 2.4f, 78f + row * 7f); quadraticTo(x, 82f + row * 7f, x + 2.4f, 78f + row * 7f) } }
    for (s in listOf(-1f, 1f)) { shape(c(0x6E4329)) { moveTo(57f + s * 27f, 60f); cubicTo(57f + s * 36f, 78f, 57f + s * 28f, 96f, 57f + s * 17f, 99f); quadraticTo(57f + s * 24f, 78f, 57f + s * 27f, 60f) }
        dot(Paper, 57f + s * 11.5f, 56f, 11f); ring(c(0x2B3E58), 57f + s * 11.5f, 56f, 11f, 1.8f); dot(Dark, 57f + s * 10.5f, 56f, 5f); dot(Color.White, 57f + s * 10.5f - 1.6f, 54.2f, 1.6f)
        for (k in 0..2) line(c(0xE98A3B), 57f + s * 8f + (k - 1) * 2.8f, 103f, 57f + s * 8f + (k - 1) * 2.8f, 107f, 1.8f) }
    shape(c(0xE98A3B)) { points(53.6f, 63f, 60.4f, 63f, 57f, 70f) }
}

private fun DrawScope.rulerSet() {
    fill(c(0xF2A98C))
    at(44f, 70f, 1f, -16f) { box(Color.Black.copy(alpha = .08f), -7f, -53f, 17f, 110f, 1.6f); box(c(0xF6D061), -8.5f, -55f, 17f, 110f, 1.6f); for (i in 0..26) line(Dark.copy(alpha = .75f), 8f, -52f + i * 4f, if (i % 5 == 0) 0f else 4f, -52f + i * 4f, .8f) }
    at(70f, 52f, 1f, 12f) { val triangle: Path.() -> Unit = { points(-22f, 24f, 24f, 24f, -22f, -34f); points(-14f, 16f, 7f, 16f, -14f, -11f); fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd }; shape(c(0x3E8E94).copy(alpha = .88f), triangle); stroke(c(0x2B6B70), .8f, triangle) }
    at(74f, 106f, 1f, -10f) { val half: Path.() -> Unit = { moveTo(-22f, 8f); arcTo(Rect(-22f, -14f, 22f, 30f), 180f, 180f, false); close() }; shape(Paper.copy(alpha = .92f), half); stroke(c(0xB5443A), 1f, half); for (i in 1..11) at(0f, 8f, 1f, i * 15f - 90f) { line(c(0xB5443A), 0f, -21f, 0f, if (i % 3 == 0) -15f else -18f, .8f) }; ring(c(0xB5443A), 0f, 8f, 5f, .8f) }
}

private fun DrawScope.paperPlanes() {
    sky(c(0x7DC1DC), c(0xBFE3EA), c(0xF7EFD9))
    fun plane(x: Float, y: Float, k: Float, turn: Float) = at(x, y, k, turn) { shape(c(0xD5DEE2)) { points(-14f, 3f, 18f, -10f, -4f, 14f) }; shape(Paper) { points(-20f, -2f, 18f, -10f, -8f, 6f) }; shape(c(0xB4C2C9)) { points(-8f, 6f, 18f, -10f, -4f, 14f) } }
    fun trail(x: Float, y: Float) { for (i in 0..7) { val t = i / 7f; dot(Color.White, x - 6f - t * 40f, y + 6f + 26f * sin(t * 3f), .9f) } }
    trail(68f, 40f); plane(68f, 40f, 1.35f, -8f); trail(50f, 88f); plane(50f, 88f, .95f, -20f); plane(84f, 108f, .7f, 6f); plane(26f, 26f, .55f, -14f)
}

// ---- Planner ----

private fun DrawScope.week() {
    fill(c(0xF7F2E7)); val colors = listOf(0xE2673AL, 0xF0A93BL, 0xF0D35EL, 0x8DBB7AL, 0x4F9C93L, 0x4A73A8L, 0x7D5BA0L); val done = listOf(5, 4, 6, 3, 5, 2, 1)
    for (day in 0..6) { val y = 22f + day * 15f; dot(c(colors[day]), 25f, y, 4.6f); for (i in 0..6) { val x = 37f + i * 8.6f; if (i < done[day]) box(c(colors[day]), x - 3.2f, y - 3.2f, 6.4f, 6.4f, 1.8f) else frame(c(0xD3CCBC), x - 2.8f, y - 2.8f, 5.6f, 5.6f, .8f, 1.6f) } }
}

private fun DrawScope.sunMoon() {
    fill(c(0xF6C667)); shape(c(0x27305E)) { points(W, 0f, W, H, 0f, H) }
    for (i in 0 until 12) at(40f, 46f, 1f, i * 30f) { box(c(0xFFF3D6), -1.3f, -27f, 2.6f, if (i % 2 == 0) 8f else 5f, 1.3f) }; dot(c(0xFFF3D6), 40f, 46f, 15f)
    val moon = Path().apply { circle(70f, 100f, 14f) }; clipPath(moon) { fill(c(0xF3E8C6)); dot(c(0x27305E), 77f, 95f, 12.4f) }
    for ((x, y, r) in listOf(Triple(90f, 62f, 2.6f), Triple(46f, 124f, 2.4f), Triple(90f, 122f, 1.8f), Triple(84f, 80f, 1.6f), Triple(62f, 130f, 1.4f))) shape(c(0xF3E8C6)) { star(x, y, r) }
}

private fun DrawScope.hourglass() {
    fill(c(0x7E3F4F)); dot(c(0x91505F), 57f, 70f, 40f); val sand = c(0xF2C879)
    val glass = Path().apply { moveTo(38f, 38f); cubicTo(38f, 58f, 54f, 62f, 54f, 70f); cubicTo(54f, 78f, 38f, 82f, 38f, 102f); lineTo(76f, 102f); cubicTo(76f, 82f, 60f, 78f, 60f, 70f); cubicTo(60f, 62f, 76f, 58f, 76f, 38f); close() }
    drawPath(glass, Color.White.copy(alpha = .22f)); clipPath(glass) { box(sand, 30f, 51f, 54f, 21f); shape(sand) { moveTo(34f, 103f); quadraticTo(57f, 74f, 80f, 103f) }; line(sand, 57f, 68f, 57f, 96f, 1.4f) }
    drawPath(glass, c(0xF6E9E2), style = Stroke(1.8f)); for (y in listOf(31f, 101f)) box(c(0xE2B354), 32f, y, 50f, 7.5f, 3f); for (x in listOf(35f, 76f)) box(c(0xC99334), x, 38f, 3f, 64f, 1.4f)
}

private fun DrawScope.goal() {
    sky(c(0xBCE0E3), c(0xF8EBD0)); dot(c(0xF6C667), 28f, 32f, 8f)
    shape(c(0x7FA9A6)) { points(0f, 104f, 28f, 66f, 58f, 108f, 40f, H, 0f, H) }; shape(c(0x35706C)) { points(10f, H, 64f, 44f, W + 18f, H) }; shape(Paper) { points(64f, 44f, 54.5f, 61f, 60f, 58f, 64f, 64f, 69f, 58f, 74.5f, 61f) }
    line(c(0x5B3A24), 64f, 45f, 64f, 24f, 1.6f); shape(c(0xE2573F)) { points(64.6f, 24f, 82f, 30f, 64.6f, 36f) }
    for (i in 0..9) { val t = i / 9f; dot(c(0xF6E3B4), 46f + 14f * sin(t * 7f) * (1.2f - t) + t * 16f, 134f - t * 66f, 1.6f - t * .6f) }
}

private fun DrawScope.moonPhases() {
    fill(c(0x171B33)); val scatter = Scatter(11); repeat(40) { dot(Color.White.copy(alpha = scatter.between(.2f, .8f)), scatter.between(2f, 98f), scatter.between(2f, 139f), scatter.between(.2f, .6f)) }
    for (i in 0..6) { val a = (-90f + (i - 3) * 27f) * PI.toFloat() / 180f; val x = 57f + 33f * cos(a); val y = 92f + 50f * sin(a); val disc = Path().apply { circle(x, y, 6.6f) }
        clipPath(disc) { box(c(0xF1E6C8), x - 8f, y - 8f, 16f, 16f); if (i != 3) dot(c(0x2A3054), x + (if (i < 3) -1f else 1f) * (3.4f + (if (i < 3) i else 6 - i) * 3f), y, 7.4f) } }
    dot(c(0xF1E6C8), 57f, 92f, 15f); for ((x, y, r) in listOf(Triple(52f, 88f, 3f), Triple(62f, 95f, 3.8f), Triple(55f, 99f, 1.8f), Triple(63f, 85f, 1.6f))) dot(c(0xD9CBA5), x, y, r)
}

// ---- Write ----

private fun DrawScope.quill() {
    fill(c(0xEFE2C8)); at(60f, 62f, 1.1f, 28f) {
        val feather: Path.() -> Unit = { moveTo(0f, 34f); cubicTo(-16f, 16f, -15f, -22f, 3f, -48f); cubicTo(17f, -22f, 14f, 16f, 0f, 34f) }
        shape(c(0x2F6E8C), feather); val vane = Path().apply(feather); clipPath(vane) { box(c(0x3F88A8), 0f, -50f, 20f, 90f); for (i in 0..8) for (s in listOf(-1f, 1f)) line(c(0xEFE2C8).copy(alpha = .35f), 0f, 26f - i * 8f, s * 15f, 14f - i * 8f, .6f) }
        shape(c(0xEFE2C8)) { points(12f, -4f, 3f, 5f, 14f, 2f) }; shape(c(0xEFE2C8)) { points(-14f, 8f, -4f, 14f, -12f, 13f) }; stroke(c(0xF7F0DF), 1.5f) { moveTo(2f, -42f); quadraticTo(1f, 0f, 0f, 34f) }; line(c(0x5B4A2E), 0f, 34f, -1f, 54f, 1.8f)
    }
    stroke(c(0x24395A), 1.5f) { moveTo(29f, 114f); cubicTo(42f, 102f, 40f, 128f, 53f, 116f); cubicTo(64f, 106f, 62f, 128f, 75f, 118f); quadraticTo(82f, 113f, 88f, 117f) }
}

private fun DrawScope.inkBottle() {
    fill(c(0xE7B7A5)); box(c(0xCC8F7B), 0f, 106f, W, H - 106f)
    box(c(0x1D2340), 44f, 42f, 26f, 14f, 3f); box(c(0x33406E), 48f, 55f, 18f, 7f)
    box(c(0x2B3A78), 30f, 60f, 54f, 48f, 9f); shape(c(0x3E51A0)) { moveTo(30f, 78f); quadraticTo(44f, 73f, 57f, 78f); quadraticTo(70f, 83f, 84f, 77f); lineTo(84f, 69f); quadraticTo(84f, 60f, 75f, 60f); lineTo(39f, 60f); quadraticTo(30f, 60f, 30f, 69f) }
    box(Paper, 39f, 82f, 36f, 18f, 1.5f); shape(c(0x2B3A78)) { moveTo(57f, 84.6f); cubicTo(63f, 92f, 61f, 97f, 57f, 97f); cubicTo(53f, 97f, 51f, 92f, 57f, 84.6f) }; box(Color.White.copy(alpha = .3f), 34f, 66f, 3f, 34f, 1.5f)
    for ((x, y, r) in listOf(Triple(82f, 122f, 5f), Triple(90f, 116f, 1.8f), Triple(73f, 126f, 1.4f))) oval(c(0x2B3A78), x, y, r * 1.3f, r * .7f)
}

private fun DrawScope.openBook() {
    fill(c(0x2C4A44)); val shine = listOf(0xF6D061L, 0xF2A98CL, 0xBFE3D0L)
    for (i in 0..8) at(57f, 88f, 1f, -52f + i * 13f) { val r = 34f + (i * 7 % 4) * 7f; if (i % 3 == 1) shape(c(shine[i % 3])) { star(0f, -r, 3.4f) } else dot(c(shine[i % 3]), 0f, -r, 1.7f); if (i % 2 == 0) line(c(shine[(i + 1) % 3]).copy(alpha = .7f), 0f, -22f, 0f, -27f, 1f) }
    for (s in listOf(-1f, 1f)) { shape(c(0xB5443A)) { moveTo(57f, 116f); quadraticTo(57f + s * 18f, 106f, 57f + s * 37f, 113f); lineTo(57f + s * 37f, 80f); quadraticTo(57f + s * 18f, 74f, 57f, 84f) }
        shape(if (s < 0) Paper else c(0xF1E9DA)) { moveTo(57f, 111f); quadraticTo(57f + s * 17f, 100f, 57f + s * 33f, 107f); lineTo(57f + s * 33f, 74f); quadraticTo(57f + s * 17f, 68f, 57f, 79f) }
        for (i in 0..3) stroke(c(0xB9B1A1), .9f) { moveTo(57f + s * 5f, 84f + i * 6f); quadraticTo(57f + s * 17f, 76.5f + i * 6f, 57f + s * 28f, 80f + i * 6f) } }
}

private fun DrawScope.speechBubbles() {
    fill(c(0xF6CF5F))
    fun bubble(x: Float, y: Float, w: Float, h: Float, color: Color, side: Float, ink: Color, lines: Int) { shape(color) { val px = x + w / 2 + side * w * .28f; points(px - 5f, y + h - 2f, px + 5f, y + h - 2f, px + side * 6f, y + h + 9f) }; box(color, x, y, w, h, 7f)
        if (lines == 0) for (i in -1..1) dot(ink, x + w / 2 + i * 8f, y + h / 2, 2.2f) else for (i in 0 until lines) line(ink, x + 8f, y + 8f + i * 6.4f, x + w - if (i == lines - 1) w * .45f else 8f, y + 8f + i * 6.4f, 1.6f) }
    bubble(20f, 20f, 52f, 29f, c(0x2B4C73), -1f, Color.White.copy(alpha = .85f), 3); bubble(50f, 60f, 42f, 21f, Paper, 1f, c(0xE2573F), 0); bubble(20f, 92f, 58f, 29f, c(0xE2573F), -1f, Color.White.copy(alpha = .85f), 3)
}

private fun DrawScope.bookSpines() {
    fill(c(0x3B2A22)); val colors = listOf(0xB5443AL, 0x2F6E69L, 0xE0A458L, 0x33507EL, 0xEADFC9L, 0x7B4B6AL, 0x6E8B4AL, 0xD3764DL)
    for (shelf in 0..2) { val floor = 45f + shelf * 47f; var x = 2f; var n = shelf * 3
        while (x < 98f) { val w = 6f + (n * 5 % 4) * 1.5f; val h = 30f + (n * 7 % 5) * 2.4f; val color = c(colors[n % 8]); box(color, x, floor - h, w, h, .8f); box(Color.White.copy(alpha = .18f), x + .8f, floor - h, 1f, h)
            val gold = if (n % 8 == 4) c(0x8C6239) else c(0xF3DFA9); box(gold, x, floor - h + 4f, w, 1f); box(gold, x, floor - 6f, w, 1f); if (n % 3 == 0) dot(gold, x + w / 2, floor - h / 2, 1.4f) else box(gold, x + w / 2 - .6f, floor - h * .66f, 1.2f, h * .3f, .6f); x += w + .7f; n++ }
        box(c(0x8C6239), 0f, floor, W, 4f); box(c(0x6B4526), 0f, floor + 4f, W, 1.4f) }
}

// ---- Work ----

private fun DrawScope.skyline() {
    sky(c(0x2B3A67), c(0xB8627A), c(0xF6B77B)); dot(c(0xFBE0AE), 34f, 50f, 11f)
    for ((i, h) in listOf(44f, 60f, 50f, 72f, 54f, 66f, 48f).withIndex()) box(c(0x6B4A78), i * 15f - 2f, H - h - 8f, 13f, h + 8f)
    val lit = c(0xF8D888)
    for ((i, tower) in listOf(16f to 42f, 18f to 70f, 15f to 50f, 20f to 84f, 16f to 46f, 19f to 60f).withIndex()) { val x = listOf(0f, 16f, 34f, 49f, 69f, 85f)[i]; val (w, h) = tower; box(c(0x232A4A), x, H - h, w, h); if (i == 3) line(c(0x232A4A), x + w / 2, H - h, x + w / 2, H - h - 12f, 1.4f)
        var y = H - h + 5f; var n = i; while (y < H - 4f) { for (k in 0..2) if ((n++ * 5 + i) % 3 != 0) box(lit.copy(alpha = if (n % 2 == 0) .95f else .5f), x + 2.6f + k * (w - 5f) / 3f, y, 2.4f, 3.2f, .3f); y += 6.6f } }
}

private fun DrawScope.desk() {
    fill(c(0xE4C9A6)); shape(Color.Black.copy(alpha = .08f)) { points(20f, 26f, W, 26f, W, 98f, 20f, 98f) }
    box(c(0x39424A), 24f, 22f, 60f, 40f, 3f); box(c(0xBFDCE6), 27f, 25f, 54f, 34f, 1f); box(c(0xC9CED2), 22f, 62f, 64f, 26f, 3f); box(c(0x2F7A68), 32f, 31f, 26f, 4f, 2f); for (i in 0..2) box(Color.White, 32f, 39f + i * 5f, 38f - i * 8f, 2f, 1f)
    for (row in 0..2) for (i in 0..9) box(Paper, 26.4f + i * 5.6f, 65f + row * 4.6f, 4.6f, 3.6f, .7f); box(c(0xAEB6BB), 45f, 80f, 18f, 6.5f, 1f)
    dot(Color.Black.copy(alpha = .10f), 79f, 112f, 13f); dot(Paper, 78f, 110f, 13f); dot(c(0x6B4526), 78f, 110f, 9.6f); dot(c(0xD9A06C), 77f, 109f, 4f); stroke(Paper, 3f) { moveTo(88f, 118f); quadraticTo(97f, 124f, 95f, 114f) }
    at(40f, 114f, 1f, -7f) { box(c(0xF6D061), -17f, -13f, 34f, 27f, 1f); for (i in 0..2) line(c(0xB98F1F), -12f, -6f + i * 6f, if (i == 2) 2f else 12f, -6f + i * 6f, 1f) }; at(60f, 124f, 1f, 68f) { box(c(0xD8573F), -1.5f, -16f, 3f, 27f, 1f); shape(Dark) { points(-1.5f, 11f, 1.5f, 11f, 0f, 15f) } }
}

private fun DrawScope.donutChart() {
    fill(c(0x1E2F45)); val parts = listOf(0xF0BF36L to 130f, 0xE2673AL to 95f, 0x4FB3A5L to 80f, 0xEDE6D8L to 55f); var from = -90f
    for ((i, part) in parts.withIndex()) { drawArc(c(part.first), from + 2f, part.second - 4f, false, Offset(32f, 30f), Size(50f, 50f), style = Stroke(if (i == 0) 17f else 13f)); from += part.second }
    for (i in 0..3) { val y = 106f + i * 7f; dot(c(parts[i].first), 27f, y, 2f); box(Color.White.copy(alpha = .16f), 33f, y - 1.5f, 54f, 3f, 1.5f); box(c(parts[i].first), 33f, y - 1.5f, parts[i].second * .4f, 3f, 1.5f) }
}

private fun DrawScope.gears() {
    fill(c(0xEFE9DD))
    fun gear(x: Float, y: Float, r: Float, teeth: Int, color: Long, start: Float) { for (i in 0 until teeth) at(x, y, 1f, start + i * 360f / teeth) { box(c(color), -r * .16f, -r * 1.22f, r * .32f, r * .5f, r * .05f) }; dot(c(color), x, y, r); ring(Color.White.copy(alpha = .35f), x, y, r * .72f, r * .07f); dot(c(0xEFE9DD), x, y, r * .34f) }
    gear(46f, 50f, 22f, 12, 0x2F7A68, 0f); gear(79f, 84f, 17f, 10, 0xE98A3B, 9f); gear(41f, 106f, 14f, 8, 0x33507E, 12f); gear(86f, 25f, 9f, 8, 0xB5443A, 6f)
}

private fun DrawScope.team() {
    fill(c(0xCFE3E6)); val link = c(0x6F8F99)
    stroke(link, 1.6f) { moveTo(57f, 48f); lineTo(57f, 66f); moveTo(30f, 84f); lineTo(30f, 66f); lineTo(84f, 66f); lineTo(84f, 84f); moveTo(57f, 66f); lineTo(57f, 84f) }
    fun person(x: Float, y: Float, r: Float, back: Long, skin: Long, hair: Long, top: Long) { val disc = Path().apply { circle(x, y, r) }; dot(c(back), x, y, r); clipPath(disc) { oval(c(top), x, y + r, r * .78f, r * .56f); dot(c(hair), x, y - r * .2f, r * .5f); oval(c(skin), x, y - r * .06f, r * .39f, r * .46f) }; ring(Paper, x, y, r, 1.8f) }
    person(57f, 36f, 15f, 0xF6D061, 0xD99B70, 0x3A2A22, 0x2F7A68); person(30f, 92f, 12f, 0xF2A98C, 0x8D5B3E, 0x1F1916, 0x33507E); person(57f, 92f, 12f, 0xA9D3B4, 0xF1C9A5, 0xB5642E, 0xB5443A); person(84f, 92f, 12f, 0xC9BCE6, 0xE3B088, 0x2B2622, 0xE0A030)
    for (x in listOf(30f, 57f, 84f)) line(link.copy(alpha = .6f), x - 7f, 111f, x + 7f, 111f, 1.6f)
}

// ---- Medical ----

private fun DrawScope.lungs() {
    fill(c(0xF9E3DC)); dot(c(0xFCEFEA), 57f, 70f, 40f); box(c(0xE7B0A5), 54f, 28f, 6f, 30f, 3f); for (i in 0..5) line(c(0xC97F74), 54.6f, 32f + i * 4f, 59.4f, 32f + i * 4f, .8f)
    for (s in listOf(-1f, 1f)) { val x = { v: Float -> 57f + s * v }
        shape(c(if (s < 0) 0xDC6B62 else 0xE57D72)) { moveTo(x(6f), 62f); cubicTo(x(8f), 44f, x(18f), 40f, x(24f), 50f); cubicTo(x(34f), 66f, x(36f), 92f, x(32f), 103f); cubicTo(x(28f), 108f, x(14f), 102f, x(7f), 94f); close() }
        stroke(c(0xF9E3DC), 1.7f) { moveTo(57f, 57f); quadraticTo(x(6f), 62f, x(14f), 70f); lineTo(x(24f), 88f); moveTo(x(14f), 70f); lineTo(x(22f), 64f); moveTo(x(19f), 79f); lineTo(x(28f), 78f); moveTo(x(17f), 75f); lineTo(x(14f), 88f) } }
}

private fun DrawScope.brain() {
    fill(c(0x3E4A7A)); dot(c(0x4C5A90), 57f, 68f, 40f); val pink = c(0xF2A7A6); val fold = c(0xC96F7B)
    for ((x, y, r) in listOf(Triple(38f, 66f, 13f), Triple(46f, 53f, 13f), Triple(60f, 48f, 14f), Triple(74f, 56f, 13f), Triple(79f, 70f, 12f), Triple(66f, 74f, 14f), Triple(48f, 74f, 13f), Triple(57f, 63f, 12f))) dot(pink, x, y, r)
    shape(c(0xD98088)) { moveTo(60f, 84f); quadraticTo(66f, 96f, 62f, 108f); lineTo(70f, 107f); quadraticTo(74f, 94f, 72f, 84f) }; oval(c(0xE18C93), 77f, 84f, 10f, 6.6f)
    stroke(fold, 1.6f) { moveTo(30f, 62f); cubicTo(38f, 56f, 40f, 66f, 48f, 60f); moveTo(42f, 46f); cubicTo(48f, 54f, 56f, 44f, 58f, 56f); moveTo(66f, 40f); cubicTo(62f, 50f, 74f, 50f, 70f, 60f); moveTo(34f, 76f); cubicTo(44f, 68f, 52f, 80f, 62f, 70f); cubicTo(70f, 64f, 76f, 72f, 88f, 64f); moveTo(54f, 84f); cubicTo(58f, 78f, 66f, 84f, 72f, 78f); moveTo(80f, 52f); quadraticTo(76f, 58f, 82f, 61f) }
    for (i in 0..2) line(Color.White.copy(alpha = .3f), 70f, 87f - i * .1f + i * 2f, 84f, 84f + i * 2.2f, .7f)
}

private fun DrawScope.bandages() {
    fill(c(0x8FC7C2)); val colors = listOf(0xF0C49AL, 0xF6E1C8L, 0xE98A7AL); var n = 0
    for (row in 0..5) for (column in 0..2) { at(16f + column * 36f + if (row % 2 == 0) 0f else 18f, 13f + row * 24f, 1f, if (n % 2 == 0) 35f else -35f) { box(Color.Black.copy(alpha = .07f), -14f, -4f, 30f, 11f, 5.5f); box(c(colors[n % 3]), -15f, -5.5f, 30f, 11f, 5.5f); box(Color.White.copy(alpha = .55f), -5f, -5.5f, 10f, 11f); for (s in listOf(-1f, 1f)) for (i in 0..1) for (k in 0..1) dot(Color.Black.copy(alpha = .16f), s * (8f + i * 3f), -1.6f + k * 3.2f, .6f) }; n++ }
}

private fun DrawScope.teeth() {
    fill(c(0xBFE0F0)); val tooth: Path.() -> Unit = { moveTo(0f, -10f); cubicTo(8f, -16f, 16f, -8f, 12f, 3f); cubicTo(10f, 9f, 9f, 17f, 6f, 17f); cubicTo(3f, 17f, 4f, 6f, 0f, 6f); cubicTo(-4f, 6f, -3f, 17f, -6f, 17f); cubicTo(-9f, 17f, -10f, 9f, -12f, 3f); cubicTo(-16f, -8f, -8f, -16f, 0f, -10f) }
    var n = 0
    for (row in 0..4) for (column in 0..2) { at(20f + column * 34f + if (row % 2 == 0) 0f else 17f, 14f + row * 29f, .78f, if (n % 2 == 0) -10f else 12f) { at(1f, 1.6f) { shape(Color.Black.copy(alpha = .06f), tooth) }; shape(Color.White, tooth); if (n % 3 == 0) { for (s in listOf(-1f, 1f)) { dot(Dark, s * 4f, -3f, 1.2f); dot(c(0xF2A7A6), s * 7.4f, -.6f, 1.6f) }; stroke(Dark, 1f) { moveTo(-2f, -.6f); quadraticTo(0f, 1.8f, 2f, -.6f) } } else stroke(c(0xCFE3EC), 1.4f) { moveTo(-7f, -6f); quadraticTo(-9f, -2f, -7.4f, 2f) } }; n++ }
}

private fun DrawScope.firstAid() {
    fill(c(0xF3EEE4)); for (i in -4..12) line(c(0xE7DFD0), i * 14f, 0f, i * 14f - 40f, H, 4f)
    stroke(c(0x1E5A4B), 4f) { moveTo(44f, 50f); lineTo(44f, 43f); quadraticTo(44f, 38f, 49f, 38f); lineTo(65f, 38f); quadraticTo(70f, 38f, 70f, 43f); lineTo(70f, 50f) }
    box(Color.Black.copy(alpha = .10f), 24f, 52f, 70f, 56f, 7f); box(c(0x2F8C6E), 22f, 49f, 70f, 56f, 7f); box(c(0x247058), 22f, 72f, 70f, 2.4f); for (x in listOf(30f, 78f)) box(c(0xF0E9DC), x, 69f, 7f, 8f, 1.4f)
    dot(c(0x247058), 57f, 77f, 17f); box(Color.White, 53f, 66f, 8f, 22f, 1.4f); box(Color.White, 46f, 73f, 22f, 8f, 1.4f)
}

// ---- Design ----

private fun DrawScope.palette() {
    fill(c(0x3F7F86)); val board: Path.() -> Unit = { moveTo(54f, 38f); cubicTo(82f, 36f, 95f, 58f, 90f, 78f); cubicTo(86f, 92f, 74f, 82f, 68f, 90f); cubicTo(62f, 100f, 70f, 106f, 56f, 107f); cubicTo(34f, 108f, 21f, 90f, 22f, 70f); cubicTo(23f, 52f, 36f, 39f, 54f, 38f) }
    at(1.5f, 2.5f) { shape(Color.Black.copy(alpha = .14f), board) }; shape(c(0xE8C79A), board); dot(c(0x3F7F86), 55f, 91f, 5.6f)
    for ((x, y, color) in listOf(Triple(35f, 84f, 0xD8432FL), Triple(32f, 68f, 0xE98A3BL), Triple(39f, 54f, 0xF0BF36L), Triple(54f, 48f, 0x6FAE75L), Triple(70f, 52f, 0x3A64A8L), Triple(80f, 65f, 0x7A4F9CL))) { dot(c(color), x, y, 5.6f); dot(Color.White.copy(alpha = .35f), x - 1.8f, y - 1.8f, 1.5f) }
    at(66f, 74f, 1f, 38f) { box(c(0x8A4B2C), -2f, -52f, 4f, 40f, 2f); box(c(0xD5D9DB), -2.6f, -14f, 5.2f, 9f, .8f); shape(c(0xD8432F)) { moveTo(-2.6f, -5f); quadraticTo(-4.6f, 4f, 0f, 12f); quadraticTo(4.6f, 4f, 2.6f, -5f) } }
}

private fun DrawScope.goldenSpiral() {
    fill(c(0xF4EEE1)); val colors = listOf(0xE2673AL, 0xF0BF36L, 0x7DB8B0L, 0x33507EL, 0xE9A6A0L, 0xB9CBA0L, 0x7B4B6AL)
    // Golden rectangle, tall: squares are cut from the bottom, left, top and right in turn.
    var x = 20f; var y = 14f; var w = 70f; var h = 70f * 1.618f; val arcs = Path()
    for (i in 0..6) { val s = minOf(w, h); val left = if (i % 4 == 3) x + w - s else x; val top = if (i % 4 == 0) y + h - s else y
        box(c(colors[i]), left, top, s, s); frame(c(0xF4EEE1), left, top, s, s, .9f)
        val (cx, cy) = when (i % 4) { 0 -> left + s to top; 1 -> left + s to top + s; 2 -> left to top + s; else -> left to top }
        val arc = Rect(cx - s, cy - s, cx + s, cy + s); arcs.arcTo(arc, listOf(90f, 180f, 270f, 0f)[i % 4], 90f, i == 0)
        when (i % 4) { 0 -> h -= s; 1 -> { x += s; w -= s }; 2 -> { y += s; h -= s }; else -> w -= s } }
    drawPath(arcs, Dark, style = Stroke(1.7f))
}

private fun DrawScope.layerStack() {
    fill(c(0xF0D9E4)); for ((i, color) in listOf(0x33507EL, 0x3E8E94L, 0xF0BF36L, 0xE2573FL).withIndex()) { val y = 98f - i * 16f; shape(Color.Black.copy(alpha = .10f)) { points(57f, y - 16f + 3f, 91f, y + 3f, 57f, y + 19f, 23f, y + 3f) }; shape(c(color).copy(alpha = .93f)) { points(57f, y - 17f, 91f, y, 57f, y + 17f, 23f, y) }; stroke(Color.White.copy(alpha = .5f), .8f) { points(57f, y - 17f, 91f, y, 57f, y + 17f, 23f, y) } }
    for (s in listOf(-1f, 1f)) line(c(0x8A5670), 57f + s * 34f, 30f, 57f + s * 34f, 40f, .9f); line(c(0x8A5670), 23f, 35f, 91f, 35f, .9f)
}

private fun DrawScope.tiles() {
    val a = c(0xF5EBD7); val inks = listOf(0x24507AL, 0xD8573FL, 0xE9AE3FL, 0x2F7A68L); fill(a); val s = 20f
    for (row in 0..7) for (column in 0..4) { val x = column * s; val y = row * s; val color = c(inks[(row * 3 + column * 2 + row / 3) % 4]); val tile = Path().apply { addRect(Rect(x, y, x + s, y + s)) }
        clipPath(tile) { when ((row * 5 + column * 3) % 6) { 0 -> dot(color, x, y, s); 1 -> { box(color, x, y, s, s); dot(a, x + s / 2, y + s / 2, s * .3f) }; 2 -> shape(color) { points(x, y, x + s, y, x, y + s) }; 3 -> { dot(color, x + s, y + s, s); dot(a, x + s, y + s, s * .5f) }; 4 -> for (i in 0..2) box(color, x, y + i * s / 3f, s, s / 6f); else -> { shape(color) { circle(x + s / 2, y, s / 2) }; shape(color) { circle(x + s / 2, y + s, s / 2) } } } } }
}

private fun DrawScope.colourWheel() {
    fill(c(0x262930)); for (i in 0 until 12) for (k in 0..2) drawArc(Color.hsv(i * 30f, .72f - k * .2f, .92f - (2 - k) * .06f), i * 30f - 104f, 28.4f, false, Offset(57f - 33f + k * 9f, 66f - 33f + k * 9f), Size(66f - k * 18f, 66f - k * 18f), style = Stroke(8f))
    dot(Color.White.copy(alpha = .9f), 57f, 66f, 5f); for (i in 0..4) box(Color.hsv(i * 72f, .6f, .92f), 25f + i * 13.4f, 118f, 10.4f, 6f, 3f)
}

// ---- Code ----

private fun DrawScope.terminal() {
    fill(c(0x10201B)); val green = c(0x59E0A0); frame(green.copy(alpha = .35f), 18f, 12f, 76f, H - 24f, 1f, 3f)
    stroke(green, 5f) { moveTo(30f, 48f); lineTo(46f, 62f); lineTo(30f, 76f) }; box(green, 52f, 72f, 24f, 5f, 1f)
    val lengths = listOf(30f, 44f, 22f, 38f); for (i in 0..3) { line(green.copy(alpha = .55f), 27f, 96f + i * 6.4f, 29f, 96f + i * 6.4f, 1.2f); line(green.copy(alpha = .32f), 34f, 96f + i * 6.4f, 34f + lengths[i], 96f + i * 6.4f, 1.4f) }
    for (i in 0..47) line(Color.Black.copy(alpha = .18f), 0f, i * 3f, W, i * 3f, .8f)
}

private fun DrawScope.robot() {
    fill(c(0xF6C35E)); dot(c(0xFAD68A), 57f, 66f, 40f); line(c(0x4A5A66), 57f, 40f, 57f, 28f, 2f); dot(c(0xE2573F), 57f, 26f, 4f)
    for (s in listOf(-1f, 1f)) { box(c(0x5F7785), 57f + s * 28f - 3.5f, 53f, 7f, 14f, 3f); stroke(c(0x5F7785), 4f) { moveTo(57f + s * 20f, 92f); quadraticTo(57f + s * 33f, 95f, 57f + s * 32f, 108f) }; dot(c(0x4A5A66), 57f + s * 32f, 110f, 4.4f) }
    box(c(0x8FA8B5), 31f, 39f, 52f, 40f, 10f); box(c(0x22303A), 37f, 46f, 40f, 24f, 7f); for (s in listOf(-1f, 1f)) dot(c(0x6FE0D2), 57f + s * 9.5f, 56f, 4f); stroke(c(0x6FE0D2), 1.8f) { moveTo(51f, 63f); quadraticTo(57f, 67f, 63f, 63f) }
    box(c(0x5F7785), 51f, 79f, 12f, 5f); box(c(0x8FA8B5), 37f, 84f, 40f, 34f, 7f); box(Paper, 45f, 91f, 24f, 14f, 2f); for ((i, color) in listOf(0xE2573FL, 0xF0BF36L, 0x4FB38AL).withIndex()) dot(c(color), 50f + i * 7f, 98f, 2.2f)
    for (s in listOf(-1f, 1f)) box(c(0x4A5A66), 57f + s * 10f - 5f, 118f, 10f, 8f, 2f)
}

private fun DrawScope.circuit() {
    fill(c(0x0F5A4C)); val copper = c(0xE3B75C)
    for (i in 0..5) { val v = 48f + i * 8f; stroke(copper, 1.3f) { moveTo(40f, v); lineTo(30f - i % 3 * 4f, v); lineTo(22f - i % 3 * 3f, v + if (i < 3) -10f else 10f); lineTo(22f - i % 3 * 3f, if (i < 3) v - 26f else v + 26f) }; dot(copper, 22f - i % 3 * 3f, if (i < 3) v - 26f else v + 26f, 2.2f)
        stroke(copper, 1.3f) { moveTo(74f, v); lineTo(82f + i % 3 * 3f, v); lineTo(87f + i % 3 * 3f, v + if (i < 3) -8f else 8f); lineTo(87f + i % 3 * 3f, if (i < 3) v - 20f else v + 20f) }; dot(copper, 87f + i % 3 * 3f, if (i < 3) v - 20f else v + 20f, 2f) }
    for (i in 0..3) { val x = 45f + i * 8f; stroke(copper, 1.3f) { moveTo(x, 44f); lineTo(x, 24f - i % 2 * 9f); moveTo(x, 92f); lineTo(x, 112f + i % 2 * 10f) }; dot(copper, x, 24f - i % 2 * 9f, 2.2f); dot(copper, x, 112f + i % 2 * 10f, 2.2f) }
    box(c(0x1B2126), 39f, 45f, 36f, 46f, 2f); frame(c(0x3A444B), 43f, 49f, 28f, 38f, .9f, 1f); dot(c(0x3A444B), 46.5f, 52.6f, 1.4f); box(c(0x4FD0B4), 51f, 62f, 12f, 12f, 1.6f)
}

private fun DrawScope.keyCaps() {
    fill(c(0xCFC6E8)); val colors = listOf(0xFFFDF8L, 0xF2A98CL, 0x6B5BB5L, 0xF6D061L, 0x7DC1B4L); val s = 24f
    for (row in 0..5) for (column in 0..4) { val x = column * 26f - if (row % 2 == 0) 6f else 18f; val y = row * 25f - 3f; val n = (row * 3 + column * 2) % 5; val color = c(colors[n]); box(Color.Black.copy(alpha = .16f), x + .6f, y + 2.4f, s, s - 1f, 4f); box(color, x, y, s, s, 4f); box(Color.Black.copy(alpha = .10f), x, y, s, s, 4f); box(color, x + 3f, y + 1.8f, s - 6f, s - 7f, 3f)
        val ink = if (n == 2) Color.White else Dark.copy(alpha = .75f); val cx = x + s / 2; val cy = y + 10.4f
        stroke(ink, 1.4f) { when ((row * 5 + column) % 7) { 0 -> { moveTo(cx + 2f, cy - 4f); lineTo(cx - 3f, cy); lineTo(cx + 2f, cy + 4f) }; 1 -> { moveTo(cx - 2f, cy - 4f); lineTo(cx + 3f, cy); lineTo(cx - 2f, cy + 4f) }; 2 -> { moveTo(cx - 2f, cy + 4f); lineTo(cx + 2f, cy - 4f) }; 3 -> { moveTo(cx - 4f, cy); lineTo(cx + 4f, cy); moveTo(cx, cy - 4f); lineTo(cx, cy + 4f) }; 4 -> { moveTo(cx - 3.6f, cy - 1.6f); lineTo(cx + 3.6f, cy - 1.6f); moveTo(cx - 3.6f, cy + 1.8f); lineTo(cx + 3.6f, cy + 1.8f) }; 5 -> { moveTo(cx - 3.6f, cy + 1.6f); lineTo(cx, cy - 2.4f); lineTo(cx + 3.6f, cy + 1.6f) }; else -> circle(cx, cy, 2.8f) } } }
}

private fun DrawScope.pixelHeart() {
    fill(c(0x2A2350)); for (i in 0..14) line(Color.White.copy(alpha = .05f), 0f, i * 10f, W, i * 10f, .5f); for (i in 0..10) line(Color.White.copy(alpha = .05f), i * 10f, 0f, i * 10f, H, .5f)
    val rows = listOf("..##...##..", ".#oo#.#oo#.", "#owoo#ooox#", "#owoooooox#", "#oooooooox#", ".#oooooox#.", "..#oooox#..", "...#oox#...", "....#x#....", ".....#.....")
    val p = 6f; for ((y, row) in rows.withIndex()) for ((x, cell) in row.withIndex()) { val color = when (cell) { '#' -> 0xFFF4E3L; 'o' -> 0xF0506AL; 'w' -> 0xFFC2CBL; 'x' -> 0xB52E58L; else -> continue }; drawRect(c(color), Offset(24f + x * p, 34f + y * p), Size(p + .05f, p + .05f)) }
    for (i in 0..4) for (k in 0..1) box(if (i < 3) c(0x6FE0D2) else Color.White.copy(alpha = .18f), 33f + i * 10f, 112f + k * 4f, 8f, 4.05f)
}

// ---- Architecture ----

private fun DrawScope.compass() {
    fill(c(0xE9DFCB)); drawArc(c(0x33507E), 20f, 140f, false, Offset(23f, 40f), Size(68f, 68f), style = Stroke(1.6f)); ring(c(0x33507E).copy(alpha = .35f), 57f, 74f, 34f, .8f); line(c(0x33507E).copy(alpha = .5f), 15f, 74f, 97f, 74f, .7f); line(c(0x33507E).copy(alpha = .5f), 57f, 34f, 57f, 116f, .7f)
    for (s in listOf(-1f, 1f)) { shape(c(if (s < 0) 0x5E6B73 else 0x7C8A92)) { points(57f + s * 1f, 30f, 57f + s * 7f, 32f, 57f + s * 25f, 98f, 57f + s * 22f, 99f) }; shape(if (s < 0) Dark else c(0xE2573F)) { points(57f + s * 25f, 98f, 57f + s * 22f, 99f, 57f + s * 25.6f, 107f) } }
    stroke(c(0xC99334), 2.4f) { moveTo(46f, 66f); quadraticTo(57f, 71f, 68f, 66f) }; box(c(0x3C464D), 54f, 13f, 6f, 14f, 2f); dot(c(0xE2B354), 57f, 31f, 7.4f); dot(c(0x8C6239), 57f, 31f, 2.6f)
}

private fun DrawScope.columns() {
    sky(c(0x86BCD6), c(0xDDEBE6), c(0xF6E7C9)); val stone = c(0xF7F0E2); val shade = c(0xD5C8B1)
    shape(stone) { points(15f, 54f, 57f, 30f, 99f, 54f) }; shape(shade) { points(27f, 50.6f, 57f, 34.4f, 87f, 50.6f) }; dot(stone, 57f, 45f, 3.6f); box(stone, 15f, 54f, 84f, 7f); box(shade, 15f, 60f, 84f, 1.6f)
    for (i in 0..4) { val x = 21f + i * 16.2f; box(stone, x - 1.6f, 61.6f, 11f, 3.4f, .8f); box(stone, x, 65f, 7.8f, 42f); for (k in 0..2) box(shade, x + 1.4f + k * 2.2f, 66f, .8f, 40f); box(stone, x - 1.6f, 106f, 11f, 3.4f, .8f) }
    for (i in 0..2) { box(if (i % 2 == 0) stone else shade, 16f - i * 4f, 109.4f + i * 5f, 82f + i * 8f, 5.1f) }; box(c(0x8DAA6B), 0f, 124f, W, H - 124f)
}

private fun DrawScope.stairs() {
    fill(c(0xDB7452)); val light = c(0xF6E2C8); val side = c(0x9E4430)
    for (i in 0..7) { val x = 22f + i * 11f; val y = 118f - i * 12f; box(side, x, y, W - x, H - y); box(light, x, y, W - x, 3f); box(c(0xC25E40), x, y + 3f, 11f, 9f) }
    dot(c(0xF6C667), 34f, 34f, 12f); stroke(c(0x33211B), 1.4f) { moveTo(22f, 100f); lineTo(99f, 16f) }; for (i in 0..7) line(c(0x33211B), 27f + i * 11f, 118f - i * 12f, 27f + i * 11f, 94.5f - i * 12f, .9f)
}

private fun DrawScope.bridge() {
    sky(c(0xF3B08A), c(0xF8D7B0), c(0xF9E7CF)); dot(c(0xFDF1D8), 72f, 48f, 13f); shape(c(0xC58C84)) { moveTo(0f, 92f); quadraticTo(24f, 74f, 48f, 90f); quadraticTo(76f, 74f, W, 92f); lineTo(W, 110f); lineTo(0f, 110f) }
    val steel = c(0xA3372B); for (x in listOf(30f, 78f)) { box(steel, x - 4f, 34f, 3f, 78f); box(steel, x + 1f, 34f, 3f, 78f); for (y in listOf(38f, 54f, 70f)) box(steel, x - 4f, y, 8f, 2.4f) }
    fun cable(x: Float) = when { x < 30f -> 36f + 52f * ((30f - x) / 30f); x < 78f -> 86f - 50f * (abs(x - 54f) / 24f).let { it * it }; else -> 36f + 52f * ((x - 78f) / 30f) }
    stroke(steel, 1.4f) { moveTo(0f, cable(0f)); var x = 1f; while (x <= W) { lineTo(x, cable(x)); x += 1f } }; for (i in 0..24) { val x = 2f + i * 4f; line(steel, x, cable(x), x, 90f, .5f) }
    box(steel, 0f, 89f, W, 3.6f); box(c(0x2F6E8C), 0f, 110f, W, H - 110f); for (row in 0..3) for (i in 0..3) line(Color.White.copy(alpha = .3f), 6f + i * 26f + row * 7f, 116f + row * 6f, 16f + i * 26f + row * 7f, 116f + row * 6f, 1f)
}

private fun DrawScope.house() {
    fill(c(0x263238)); val ink = c(0xF3EFE6)
    box(c(0xE98A3B), 25f, 62f, 28f, 42f); box(c(0x4F9C93), 53f, 78f, 37f, 26f)
    box(c(0xBFE0EA), 58f, 83f, 20f, 21f); line(c(0x263238), 68f, 83f, 68f, 104f, .9f); box(c(0xF8D888), 31f, 70f, 16f, 11f); box(c(0x263238), 34f, 87f, 9f, 17f); dot(ink, 41f, 96f, .8f)
    stroke(ink, 1.6f) { points(25f, 104f, 25f, 62f, 53f, 50f, 53f, 104f); moveTo(53f, 78f); lineTo(94f, 78f); moveTo(90f, 78f); lineTo(90f, 104f); moveTo(14f, 104f); lineTo(100f, 104f) }
    shape(c(0xE98A3B)) { points(25f, 62.6f, 53f, 50.6f, 53f, 64f, 25f, 64f) }; stroke(ink, 1.6f) { moveTo(21f, 63.8f); lineTo(57f, 48.3f) }
    
    for (x in listOf(25f, 53f, 90f)) line(ink.copy(alpha = .6f), x, 111f, x, 117f, .8f); line(ink.copy(alpha = .6f), 25f, 114f, 90f, 114f, .8f); dot(ink, 80f, 32f, 7f)
}

// ---- Teaching ----

private fun DrawScope.school() {
    sky(c(0xA9D8E8), c(0xE6F1E4)); oval(Color.White, 26f, 32f, 11f, 4f); oval(Color.White, 88f, 44f, 10f, 3.6f); val brick = c(0xC9553D); val pane = c(0xF6E3A8)
    line(c(0x5B5148), 57f, 38f, 57f, 18f, 1.2f); shape(c(0xF0BF36)) { points(57.6f, 18f, 70f, 22f, 57.6f, 26f) }
    box(brick, 14f, 76f, 86f, 40f); box(c(0x8C3527), 14f, 73f, 86f, 4f); box(c(0xDB6A50), 42f, 54f, 30f, 62f); shape(c(0x8C3527)) { points(38f, 55f, 57f, 38f, 76f, 55f) }
    dot(Paper, 57f, 64f, 6.4f); ring(c(0x33211B), 57f, 64f, 6.4f, 1f); line(c(0x33211B), 57f, 64f, 57f, 60f, 1f); line(c(0x33211B), 57f, 64f, 60f, 65.4f, 1f)
    for (x in listOf(18f, 30f, 76f, 88f)) for (y in listOf(82f, 98f)) { box(pane, x, y, 8f, 11f, .8f); line(brick, x + 4f, y, x + 4f, y + 11f, .7f); line(brick, x, y + 5.5f, x + 8f, y + 5.5f, .7f) }
    box(c(0x33507E), 49f, 92f, 16f, 24f, 1f); line(c(0xDB6A50), 57f, 92f, 57f, 116f, .8f); box(c(0x7FB28C), 0f, 116f, W, H - 116f); shape(c(0xEAD9B8)) { points(49f, 116f, 65f, 116f, 76f, H, 38f, H) }
}

private fun DrawScope.pencilCup() {
    fill(c(0xF4D9D3)); box(c(0xD99E90), 0f, 114f, W, H - 114f)
    fun pencil(x: Float, turn: Float, length: Float, color: Long) = at(x, 84f, 1f, turn) { box(c(color), -3.2f, -length, 6.4f, length); box(Color.Black.copy(alpha = .10f), 1f, -length, 2.2f, length); shape(c(0xF5DDB8)) { points(-3.2f, -length, 3.2f, -length, 0f, -length - 8f) }; shape(c(color)) { points(-1.2f, -length - 5f, 1.2f, -length - 5f, 0f, -length - 8f) } }
    pencil(46f, -14f, 38f, 0xF0BF36); pencil(68f, 14f, 36f, 0x2F7A68); pencil(53f, -4f, 48f, 0xD8573F); pencil(62f, 5f, 43f, 0x4A73A8)
    at(73f, 82f, 1f, 26f) { box(c(0x8A97A0), -4.5f, -34f, 9f, 34f, 1f); for (i in 0..5) line(Color.White.copy(alpha = .8f), -4f, -31f + i * 5f, 0f, -31f + i * 5f, .7f) }
    shape(c(0x3E8E94)) { moveTo(34f, 74f); lineTo(80f, 74f); lineTo(77f, 116f); quadraticTo(76.6f, 119f, 73f, 119f); lineTo(41f, 119f); quadraticTo(37.4f, 119f, 37f, 116f); close() }; box(c(0x2F7076), 33f, 73f, 48f, 4.4f, 2.2f)
    shape(c(0xF6E7D0)) { moveTo(57f, 108f); cubicTo(38f, 96f, 45f, 84f, 57f, 92f); cubicTo(69f, 84f, 76f, 96f, 57f, 108f) }
}

private fun DrawScope.goldStars() {
    fill(c(0x3B6B9C)); val colors = listOf(0xF6CF4FL, 0xF6CF4FL, 0xF2F2EAL, 0xF08A6AL, 0x8ED0B8L); var n = 0; val sizes = listOf(8f, 5f, 6.6f, 4.4f)
    for (row in 0..6) for (column in 0..4) { val x = 6f + column * 23f + if (row % 2 == 0) 0f else 11.5f; val y = 10f + row * 20.4f; at(x, y, 1f, n * 37f % 50f - 25f) { shape(Color.Black.copy(alpha = .12f)) { star(.7f, 1f, sizes[n % 4]) }; shape(c(colors[n % 5])) { star(0f, 0f, sizes[n % 4]) } }; n++ }
}

private fun DrawScope.schoolBus() {
    sky(c(0xBFE3EA), c(0xF5F0DC)); box(c(0x8FB878), 0f, 92f, W, 14f); box(c(0x4A4F55), 0f, 104f, W, H - 104f); for (i in 0..4) box(c(0xF0D35E), 4f + i * 24f, 121f, 13f, 2f, 1f)
    for ((x, r) in listOf(16f to 11f, 90f to 13f)) { line(c(0x7A5236), x, 94f, x, 76f, 2.4f); dot(c(0x5E9A63), x, 68f, r) }
    box(c(0xF2B632), 19f, 58f, 58f, 44f, 6f); box(c(0xF2B632), 70f, 76f, 25f, 26f, 5f); box(c(0x2B2F33), 19f, 84f, 76f, 2.2f); box(c(0x2B2F33), 19f, 90f, 76f, 1.4f)
    for (i in 0..2) { box(c(0xDDF0F4), 24f + i * 13.6f, 64f, 11f, 13f, 2f); val x = 29.5f + i * 13.6f; dot(c(listOf(0x8D5B3E, 0xF1C9A5, 0xD99B70)[i].toLong()), x, 73f, 3.4f); shape(c(listOf(0x1F1916, 0xB5642E, 0x3A2A22)[i].toLong())) { moveTo(x - 3.6f, 72.4f); quadraticTo(x, 65.6f, x + 3.6f, 72.4f) } }; box(c(0xDDF0F4), 65f, 64f, 9f, 20f, 2f)
    dot(c(0xFFF3C4), 92f, 93f, 2.2f); for (x in listOf(34f, 81f)) { dot(c(0x24292B), x, 103f, 8f); dot(c(0xC9CED2), x, 103f, 3.6f) }; box(c(0xD8432F), 26f, 55f, 5f, 3f, 1f); box(c(0xD8432F), 64f, 55f, 5f, 3f, 1f)
}

private fun DrawScope.puzzle() {
    val colors = listOf(0xE2673AL, 0xF0BF36L, 0x4F9C93L, 0x4A73A8L, 0xE9A6A0L); fill(c(colors[0])); val s = 25f
    for (row in 0..5) for (column in 0..3) box(c(colors[(row * 2 + column) % 5]), column * s, row * s, s, s)
    for (row in 0..5) for (column in 0..3) { val x = column * s; val y = row * s; val color = c(colors[(row * 2 + column) % 5]); if (column < 3) { val out = (row + column) % 2 == 0; dot(if (out) color else c(colors[(row * 2 + column + 1) % 5]), x + s + if (out) 3f else -3f, y + s / 2, 4.6f) }; if (row < 5) { val out = (row + column) % 2 == 1; dot(if (out) color else c(colors[(row * 2 + 2 + column) % 5]), x + s / 2, y + s + if (out) 3f else -3f, 4.6f) } }
    val seam = c(0xFFF8EC); for (row in 0..5) for (column in 0..3) { val x = column * s; val y = row * s
        if (column < 3) { val d = if ((row + column) % 2 == 0) 1f else -1f; stroke(seam, .9f) { moveTo(x + s, y); lineTo(x + s, y + s / 2 - 3.5f); arcTo(Rect(x + s + d * 3f - 4.6f, y + s / 2 - 4.6f, x + s + d * 3f + 4.6f, y + s / 2 + 4.6f), if (d > 0) -131f else -49f, d * 262f, false); lineTo(x + s, y + s) } }
        if (row < 5) { val d = if ((row + column) % 2 == 1) 1f else -1f; stroke(seam, .9f) { moveTo(x, y + s); lineTo(x + s / 2 - 3.5f, y + s); arcTo(Rect(x + s / 2 - 4.6f, y + s + d * 3f - 4.6f, x + s / 2 + 4.6f, y + s + d * 3f + 4.6f), d * -139f, d * -262f, false); lineTo(x + s, y + s) } } }
}

// ---- Science ----

private fun DrawScope.microscope() {
    fill(c(0xD5E5DC)); dot(c(0xE8F1EB), 57f, 66f, 40f); val body = c(0x2C4A6E)
    stroke(body, 7f) { moveTo(62f, 48f); cubicTo(88f, 54f, 88f, 92f, 66f, 104f) }; box(body, 30f, 103f, 54f, 9f, 4.5f); box(c(0x5E7A98), 32f, 85f, 34f, 5f, 2f); box(body, 60f, 88f, 6f, 17f)
    at(52f, 56f, 1f, 24f) { box(c(0xE2673A), -6f, -20f, 12f, 28f, 2f); box(body, -7.5f, -26f, 15f, 7f, 2f); box(c(0x5E7A98), -4f, 8f, 8f, 9f, 1f); box(body, -2.6f, 17f, 5.2f, 6f, 1f); box(Color.White.copy(alpha = .35f), -4f, -17f, 2f, 22f, 1f) }
    dot(c(0xF0BF36), 78f, 80f, 5f); dot(c(0xC99334), 78f, 80f, 2f); box(c(0x4FD0B4), 38f, 82.4f, 13f, 2.6f, .8f)
}

private fun DrawScope.molecules() {
    fill(c(0x3C2A57)); val bond = c(0xCDBDE6); val atoms = listOf(0xF0BF36L, 0xE2573FL, 0x4FD0B4L)
    fun hexagon(x: Float, y: Float, r: Float, start: Int) { for (i in 0..5) { val a = (i * 60 - 90) * PI.toFloat() / 180f; val b = (i * 60 - 30) * PI.toFloat() / 180f; line(bond, x + r * cos(a), y + r * sin(a), x + r * cos(b), y + r * sin(b), 1.8f); if (i % 2 == 0) line(bond, x + r * .74f * cos(a), y + r * .74f * sin(a), x + r * .74f * cos(b), y + r * .74f * sin(b), 1f) }
        for (i in 0..5) { val a = (i * 60 - 90) * PI.toFloat() / 180f; dot(c(atoms[(i + start) % 3]), x + r * cos(a), y + r * sin(a), 3.6f) } }
    line(bond, 45f, 60.4f, 66f, 72f, 1.8f); line(bond, 58f, 30f, 72f, 22f, 1.8f); dot(c(0xF6EEDF), 74f, 21f, 4.6f); line(bond, 81f, 100f, 81f, 118f, 1.8f); dot(c(0xF6EEDF), 81f, 121f, 4.6f); line(bond, 52f, 98f, 38f, 107f, 1.8f); dot(c(0xE2573F), 35f, 109f, 5.4f)
    hexagon(43f, 40f, 18f, 0); hexagon(66f, 88f, 17f, 1)
}

private fun DrawScope.orbits() {
    fill(c(0x0F1C36)); val scatter = Scatter(29); repeat(34) { dot(Color.White.copy(alpha = scatter.between(.2f, .8f)), scatter.between(2f, 98f), scatter.between(2f, 139f), scatter.between(.2f, .6f)) }
    dot(c(0xF6B93B), 57f, H, 20f); dot(c(0xFBD77E), 57f, H, 14f); val planets = listOf(Triple(0xB9A48CL, 2f, 215f), Triple(0xE9A25EL, 3.4f, 305f), Triple(0x5AA9D6L, 3.8f, 240f), Triple(0xD8573FL, 3f, 285f), Triple(0xE3BE92L, 7f, 254f), Triple(0xE8D28CL, 5.4f, 281f))
    for ((i, planet) in planets.withIndex()) { val r = 30f + i * 17f; ring(Color.White.copy(alpha = .22f), 57f, H, r, .6f); val a = planet.third * PI.toFloat() / 180f; val x = 57f + r * cos(a); val y = H + r * sin(a); dot(c(planet.first), x, y, planet.second)
        if (i == 4) { line(c(0xB98A5E), x - 6.4f, y - 1.6f, x + 6.4f, y - 1.6f, 1.2f); line(c(0xB98A5E), x - 6f, y + 2f, x + 6f, y + 2f, 1.2f) }; if (i == 5) at(x, y, 1f, -18f) { stroke(c(0xF6EEDF), 1.2f) { circle(0f, 0f, 9.4f, 2.8f) }; clipPath(Path().apply { addRect(Rect(-6f, -6f, 6f, 0f)) }) { dot(c(planet.first), 0f, 0f, planet.second) } } }
}

private fun DrawScope.magnet() {
    fill(c(0xF6E3A8)); for (i in 0..4) { val k = 1f + i * .42f; stroke(c(0xD1A94A).copy(alpha = .75f - i * .12f), 1.1f) { moveTo(40f, 46f); cubicTo(40f - 6f * k, 46f - 20f * k, 74f + 6f * k, 46f - 20f * k, 74f, 46f) } }
    val arm = c(0xD8433A); stroke(arm, 1f) { moveTo(40f, 62f); lineTo(40f, 62f) }; drawArc(arm, 0f, 180f, false, Offset(40f, 63f), Size(34f, 34f), style = Stroke(16f)); for (x in listOf(32f, 66f)) { box(arm, x, 56f, 16f, 24.5f); box(c(0xEDEFF0), x, 45f, 16f, 13f, 1f); box(c(0xC6CDD1), x, 55f, 16f, 3f) }
    drawArc(Color.White.copy(alpha = .3f), 110f, 60f, false, Offset(36f, 59f), Size(42f, 42f), style = Stroke(2f)); for ((x, y, turn) in listOf(Triple(30f, 118f, 20f), Triple(52f, 124f, -30f), Triple(84f, 118f, 50f), Triple(70f, 128f, 5f))) at(x, y, 1f, turn) { box(c(0x5E6B73), -5f, -1f, 10f, 2f, 1f) }
}

private fun DrawScope.cells() {
    fill(c(0x2F8C7A)); val tones = listOf(0x8FD0B0L, 0xBFE3C0L, 0x6FBFA0L); val scatter = Scatter(41); var n = 0
    for (row in 0..5) for (column in 0..3) { val x = 6f + column * 30f + if (row % 2 == 0) 0f else 15f; val y = 10f + row * 25f; val turn = scatter.between(-30f, 30f); val dx = scatter.between(-3f, 3f); val dy = scatter.between(-2f, 2f)
        at(x, y, 1f, turn) { val wall: Path.() -> Unit = { moveTo(-13f, 0f); cubicTo(-14f, -11f, -4f, -12f, 2f, -11f); cubicTo(12f, -11f, 15f, -3f, 13f, 3f); cubicTo(12f, 11f, 2f, 11f, -3f, 11f); cubicTo(-11f, 11f, -13f, 7f, -13f, 0f) }; shape(c(tones[n % 3]), wall); stroke(c(0xE8F5E9), 1.2f, wall); dot(c(0xF08A6A), dx, dy, 4.4f); dot(c(0xB5443A), dx + .8f, dy, 1.8f); for ((ox, oy) in listOf(-8f to 3f, 7f to -5f, 6f to 5.6f, -5f to -6.6f)) oval(c(0x2F7A68), ox, oy, 1.7f, 1f) }; n++ }
}

// ---- Music ----

private fun DrawScope.guitar() {
    fill(c(0xEBC89A)); dot(c(0xF3DAB6), 57f, 78f, 42f); at(56f, 76f, 1.04f, 24f) {
        box(c(0x4A2F25), -3f, -62f, 6f, 60f); box(c(0x33211B), -5f, -74f, 10f, 14f, 2f); for (i in 0..2) for (s in listOf(-1f, 1f)) dot(c(0xE9E2D2), s * 6.6f, -71f + i * 4.4f, 1.5f); for (i in 0..8) line(c(0xD9C7A2), -3f, -57f + i * 5.4f, 3f, -57f + i * 5.4f, .6f)
        val body: Path.() -> Unit = { moveTo(0f, -18f); cubicTo(12f, -24f, 21f, -14f, 16f, -2f); cubicTo(14f, 4f, 27f, 9f, 25f, 25f); cubicTo(23f, 42f, -23f, 42f, -25f, 25f); cubicTo(-27f, 9f, -14f, 4f, -16f, -2f); cubicTo(-21f, -14f, -12f, -24f, 0f, -18f) }
        shape(c(0xC56A32), body); stroke(c(0x7E3D1C), 1.8f, body); dot(c(0x33211B), 0f, 6f, 7.4f); ring(c(0xF0D3A0), 0f, 6f, 9f, 1.2f); box(c(0x4A2F25), -9f, 24f, 18f, 4f, 1.4f); for (i in 0..5) line(Color.White.copy(alpha = .7f), -2f + i * .8f, -60f, -2.6f + i * 1.05f, 25f, .3f) }
}

private fun DrawScope.headphones() {
    fill(c(0x5B4B9C)); for (i in 0..3) ring(Color.White.copy(alpha = .08f), 57f, 70f, 22f + i * 14f, 3f)
    stroke(c(0xF6EEDF), 6f) { moveTo(30f, 80f); cubicTo(24f, 24f, 90f, 24f, 84f, 80f) }; stroke(c(0xF0BF36), 1.8f) { moveTo(33f, 62f); cubicTo(35f, 34f, 79f, 34f, 81f, 62f) }
    for (s in listOf(-1f, 1f)) { val x = 57f + s * 26f; box(c(0xF08A6A), x - 8f, 70f, 16f, 32f, 8f); box(c(0x2B2350), if (s < 0) x + 4f else x - 10f, 73f, 6f, 26f, 3f); box(Color.White.copy(alpha = .3f), x - 5f + if (s > 0) 5f else 0f, 75f, 2f, 16f, 1f) }
    for ((i, h) in listOf(6f, 13f, 20f, 11f, 16f, 8f).withIndex()) box(c(0x7FE0D0), 45f + i * 4.4f, 86f - h / 2, 2.4f, h, 1.2f)
}

private fun DrawScope.cassette() {
    fill(c(0xF2B8A6)); for ((i, color) in listOf(0xE2673AL, 0xF0BF36L, 0x4F9C93L).withIndex()) box(c(color), 0f, 112f + i * 6f, W, 6.1f)
    box(Color.Black.copy(alpha = .12f), 21f, 42f, 74f, 50f, 5f); box(c(0x2E3440), 19f, 39f, 74f, 50f, 5f); box(c(0xF6EEDF), 25f, 44f, 62f, 31f, 3f); box(c(0xE2573F), 25f, 50f, 62f, 3f); line(c(0xB9B1A1), 30f, 47.4f, 62f, 47.4f, .9f)
    box(c(0x4F9C93), 33f, 56f, 46f, 14f, 7f); for (x in listOf(43f, 69f)) { dot(c(0x2E3440), x, 63f, 5.4f); dot(c(0xF6EEDF), x, 63f, 3.4f); for (i in 0..5) at(x, 63f, 1f, i * 60f) { box(c(0x2E3440), -.5f, -3.4f, 1f, 1.6f) } }; box(c(0x22303A), 51f, 59f, 10f, 8f, 1f)
    shape(c(0x454D5C)) { points(36f, 89f, 39f, 79f, 73f, 79f, 76f, 89f) }; for (x in listOf(44f, 56f, 68f)) dot(c(0x2E3440), x, 84.6f, 1.5f); for (x in listOf(22.6f, 89.4f)) for (y in listOf(42.4f, 85.6f)) dot(c(0x8791A6), x, y, 1f)
}

private fun DrawScope.equalizer() {
    fill(c(0x15182B)); val heights = listOf(4, 7, 11, 8, 13, 10, 6, 9, 5)
    for ((i, h) in heights.withIndex()) for (k in 0 until h) { val t = k / 12f; box(if (k == h - 1) Color.White else Color.hsv(170f + 160f * t, .62f, .95f), 18f + i * 8.8f, 108f - k * 6.4f, 7f, 4.6f, 1f) }
    for ((i, h) in heights.withIndex()) for (k in 0 until h / 3) box(Color.hsv(170f, .5f, .8f).copy(alpha = .22f - k * .05f), 18f + i * 8.8f, 116f + k * 6.4f, 7f, 4.6f, 1f)
}

private fun DrawScope.drums() {
    fill(c(0x2B5D6E)); oval(Color.Black.copy(alpha = .18f), 57f, 112f, 38f, 6f)
    for (s in listOf(-1f, 1f)) { val x = 57f + s * 31f; line(c(0xC9CED2), x, 46f, x - s * 2f, 112f, 1.4f); at(x, 46f, 1f, s * 12f) { oval(c(0xE2B354), 0f, 0f, 14f, 2.8f); oval(c(0xF6D98C), 0f, -.5f, 9f, 1.4f); dot(c(0x8C6239), 0f, -1.4f, 1.4f) } }
    for (s in listOf(-1f, 1f)) { val x = 57f + s * 12.6f; box(c(0xE98A3B), x - 11f, 52f, 22f, 15f, 1.6f); oval(c(0xE98A3B), x, 67f, 11f, 3f); oval(c(0xC9CED2), x, 52f, 11.4f, 3.4f); oval(Paper, x, 51.6f, 10.2f, 2.7f) }
    dot(c(0xD8573F), 57f, 90f, 22.5f); dot(Paper, 57f, 90f, 18.6f); ring(c(0xC9CED2), 57f, 90f, 22.5f, 1.4f); shape(c(0xF0BF36)) { star(57f, 90.6f, 10f) }
    at(33f, 28f, 1f, 52f) { box(c(0xF3DDB8), -1.2f, -15f, 2.4f, 30f, 1.2f); oval(c(0xF3DDB8), 0f, -15f, 2f, 3f) }; at(80f, 26f, 1f, -52f) { box(c(0xF3DDB8), -1.2f, -15f, 2.4f, 30f, 1.2f); oval(c(0xF3DDB8), 0f, -15f, 2f, 3f) }
}
