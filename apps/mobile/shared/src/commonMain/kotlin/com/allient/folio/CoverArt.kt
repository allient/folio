package com.allient.folio

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntSize
import com.allient.folio.CoverTools.H
import com.allient.folio.CoverTools.Scatter
import com.allient.folio.CoverTools.W
import com.allient.folio.CoverTools.box
import com.allient.folio.CoverTools.c
import com.allient.folio.CoverTools.dot
import com.allient.folio.CoverTools.fill
import com.allient.folio.CoverTools.line
import com.allient.folio.CoverTools.oval
import com.allient.folio.CoverTools.shape
import com.allient.folio.CoverTools.sky
import com.allient.folio.CoverTools.stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Folio's own cover drawings. Like paper, a cover belongs to the notebook and not to the interface, so its colours are the
 * same in both themes. Everything is drawn on a sheet 100 units wide and 141.42 tall, scaled to the size it is shown at.
 */

/** The cloth of a stored colour; anything that is no colour is the brand's green. */
fun coverCloth(cover: String): Color = when (cover) {
    "blue" -> c(0x2C4A7C); "lavender" -> c(0x6B3F69); "rose" -> c(0xB5443A); "peach" -> c(0xB0602E); "sand" -> c(0xC0831B)
    else -> if (PagePaper.isHex(cover)) c(cover.drop(1).toLong(16)) else c(0x2F7A68)
}

/** Draws [cover] over the whole area: a drawing, a cloth with a label, or the [painting] the caller has read ([NotebookCovers.PAINTINGS]). */
fun DrawScope.drawCoverArt(cover: String, painting: ImageBitmap? = null) {
    if (painting != null) return drawImage(painting, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.High)
    val unit = size.width / W
    clipRect {
        scale(unit, unit, Offset.Zero) {
            val art = NotebookCovers.artOf(cover)
            if (art == null || !drawFieldCover(art)) when (art) {
                "linen" -> linen(); "kraft" -> kraft(); "stripes" -> stripes(); "dots" -> dots(); "gingham" -> gingham(); "composition" -> composition()
                "strawberries" -> strawberries(); "citrus" -> citrus(); "avocado" -> avocado(); "coffee" -> coffee(); "watermelon" -> watermelon(); "cherries" -> cherries()
                "mountains" -> mountains(); "waves" -> waves(); "leaves" -> leaves(); "desert" -> desert(); "night" -> night(); "meadow" -> meadow()
                "shapes" -> shapes(); "cutouts" -> cutouts(); "terrazzo" -> terrazzo(); "arches" -> arches(); "blocks" -> blocks(); "brushwork" -> brushwork()
                "cat" -> cat(); "rocket" -> rocket(); "balloon" -> balloon(); "whale" -> whale(); "planet" -> planet(); "plant" -> plant()
                else -> cloth(coverCloth(cover))
            }
        }
    }
}

// ---- General ----

/** A blank label in the upper third, for the look of stationery. */
private fun DrawScope.label(paper: Color, ink: Color) {
    box(paper, 24f, 30f, 56f, 30f, 2.5f)
    drawRoundRect(ink, Offset(26.5f, 32.5f), Size(51f, 25f), CornerRadius(1.5f), Stroke(.7f))
    line(ink.copy(alpha = .55f), 34f, 43f, 70f, 43f, .8f)
    line(ink.copy(alpha = .55f), 40f, 49.5f, 64f, 49.5f, .8f)
}

/** Fine threads both ways. */
private fun DrawScope.weave(light: Color, dark: Color, step: Float = 1.6f) {
    var y = 0f
    while (y < H) { drawLine(light, Offset(0f, y), Offset(W, y), .35f); y += step }
    var x = 0f
    while (x < W) { drawLine(dark, Offset(x, 0f), Offset(x, H), .35f); x += step }
}

private fun DrawScope.cloth(color: Color) {
    fill(color)
    weave(Color.White.copy(alpha = .10f), Color.Black.copy(alpha = .07f))
    label(c(0xFFFDF7), color)
}

private fun DrawScope.linen() {
    fill(c(0xE8E0D0)); weave(Color.White.copy(alpha = .5f), c(0x8A7B5F).copy(alpha = .16f), 1.3f)
    val leaf = c(0x2F7A68)
    stroke(leaf, 1.1f) { moveTo(52f, 104f); cubicTo(50f, 88f, 54f, 72f, 51f, 46f) }
    for (i in 0..4) for (side in listOf(-1f, 1f)) {
        val y = 95f - i * 10f; val x = 51.5f
        shape(leaf) { moveTo(x, y); quadraticTo(x + side * 8f, y - 12f + i, x + side * (17f - i * 1.8f), y - 10f); quadraticTo(x + side * 11f, y + 1f, x, y) }
    }
    shape(leaf) { moveTo(51f, 50f); quadraticTo(44f, 40f, 51f, 30f); quadraticTo(58f, 40f, 51f, 50f) }
}

private fun DrawScope.kraft() {
    fill(c(0xC49A6C))
    val scatter = Scatter(7)
    repeat(260) {
        val x = scatter.between(0f, W); val y = scatter.between(0f, H); val turn = scatter.between(0f, 6.28f); val length = scatter.between(.6f, 2.4f)
        line(if (it % 2 == 0) c(0xE0BE94).copy(alpha = .6f) else c(0x8C6239).copy(alpha = .3f), x, y, x + cos(turn) * length, y + sin(turn) * length, .3f)
    }
    label(c(0xF7EEDD), c(0x6B4526))
    box(c(0x2B2622), 86f, 0f, 3.6f, H)
}

private fun DrawScope.stripes() {
    fill(c(0xFBF4E6))
    for (i in 0 until 10) box(if (i % 2 == 0) c(0x2C4A7C) else c(0xFBF4E6), i * 10f, 0f, 10f, H)
    label(c(0xFFFDF7), c(0xB5443A))
}

private fun DrawScope.dots() {
    fill(c(0xF4C9C4))
    for (row in 0..11) for (column in 0..8) dot(if ((row + column) % 5 == 0) c(0xB5443A) else c(0xFFFAF3), column * 13f + if (row % 2 == 0) 0f else 6.5f, row * 12.8f + 2f, 2.7f)
}

private fun DrawScope.gingham() {
    fill(c(0xFDFBF5))
    val green = c(0x2F7A68).copy(alpha = .42f)
    for (i in 0..5) box(green, i * 20f, 0f, 10f, H)
    for (i in 0..7) box(green, 0f, i * 20f, W, 10f)
    label(c(0xFFFDF7), c(0x2F7A68))
}

private fun DrawScope.composition() {
    fill(c(0x1D2321))
    val scatter = Scatter(31)
    repeat(330) {
        val x = scatter.between(-2f, W + 2f); val y = scatter.between(-2f, H + 2f); val r = scatter.between(.8f, 3.2f)
        shape(c(0xF3F1EA)) {
            for (corner in 0..5) {
                val turn = corner / 6f * 2 * PI.toFloat(); val reach = r * scatter.between(.45f, 1.2f)
                if (corner == 0) moveTo(x + cos(turn) * reach, y + sin(turn) * reach) else lineTo(x + cos(turn) * reach, y + sin(turn) * reach)
            }
            close()
        }
    }
    box(c(0x1D2321), 0f, 0f, 15f, H)
    label(c(0xFFFDF7), c(0x1D2321))
}

// ---- Food ----

private fun DrawScope.strawberry(x: Float, y: Float, k: Float, turn: Float) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
    shape(c(0xDE4B45)) { moveTo(0f, 13f); cubicTo(-9f, 8f, -13f, -2f, -9f, -7f); cubicTo(-6f, -10f, -2f, -9f, 0f, -8f); cubicTo(2f, -9f, 6f, -10f, 9f, -7f); cubicTo(13f, -2f, 9f, 8f, 0f, 13f) }
    listOf(-5f to -3f, 0f to -2f, 5f to -3f, -3f to 2.5f, 3f to 2.5f, 0f to 7f).forEach { (sx, sy) -> oval(c(0xFBE3A8), sx, sy, .65f, 1.05f) }
    shape(c(0x3E7D4F)) {
        moveTo(0f, -10f); lineTo(-9f, -9f); lineTo(-5f, -6f); lineTo(-5.5f, -2.5f); lineTo(-1.5f, -5.5f); lineTo(0f, -2f); lineTo(1.5f, -5.5f); lineTo(5.5f, -2.5f); lineTo(5f, -6f); lineTo(9f, -9f); close()
    }
    line(c(0x3E7D4F), 0f, -9f, 1.5f, -14f, 1.3f)
} } }

private fun DrawScope.strawberries() {
    fill(c(0xFCE9E4))
    val turns = listOf(-14f, 12f, 20f, -22f, 8f, -10f, 16f, -18f)
    var n = 0
    for (row in 0..4) for (column in 0..2) strawberry(18f + column * 36f - if (row % 2 == 0) 0f else 18f, 14f + row * 29f, 1.05f, turns[n++ % turns.size])
}

private fun DrawScope.slice(x: Float, y: Float, r: Float, rind: Color, flesh: Color, turn: Float) {
    dot(rind, x, y, r); dot(c(0xFFF9E8), x, y, r * .88f)
    for (i in 0 until 8) rotate(turn + i * 45f, Offset(x, y)) {
        shape(flesh) { moveTo(x, y - r * .08f); lineTo(x - r * .25f, y - r * .62f); quadraticTo(x, y - r * .95f, x + r * .25f, y - r * .62f); close() }
    }
}

private fun DrawScope.citrus() {
    fill(c(0xFFF3CF))
    slice(28f, 30f, 25f, c(0xF29A2E), c(0xF7B14C), 10f); slice(84f, 58f, 21f, c(0xE9C62B), c(0xF6DB5A), 25f)
    slice(24f, 88f, 18f, c(0x8DB53B), c(0xB6D35F), 0f); slice(70f, 114f, 27f, c(0xE8664A), c(0xF2896B), 18f)
    fun leaf(x: Float, y: Float, turn: Float) = rotate(turn, Offset(x, y)) { shape(c(0x4B8A57)) { moveTo(x - 8f, y); quadraticTo(x, y - 7f, x + 8f, y); quadraticTo(x, y + 7f, x - 8f, y) } }
    leaf(66f, 20f, -30f); leaf(50f, 68f, 40f); leaf(20f, 122f, -50f)
}

private fun DrawScope.avocado() {
    fill(c(0xDCE8C8))
    fun half(x: Float, y: Float, k: Float, turn: Float, stone: Boolean) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
        fun pear(color: Color, s: Float) = scale(s, s, Offset(0f, 6f)) { shape(color) { moveTo(0f, -34f); cubicTo(13f, -34f, 11f, -14f, 19f, -2f); cubicTo(31f, 16f, 18f, 36f, 0f, 36f); cubicTo(-18f, 36f, -31f, 16f, -19f, -2f); cubicTo(-11f, -14f, -13f, -34f, 0f, -34f) } }
        pear(c(0x3F5B34), 1f); pear(c(0xA9C65F), .92f); pear(c(0xE9EDA9), .8f)
        if (stone) { dot(c(0x7A4A2B), 0f, 12f, 11.5f); dot(c(0xA06A43), -3.5f, 8.5f, 3f) } else dot(c(0xD3DC8A), 0f, 12f, 11.5f)
    } } }
    half(35f, 46f, .95f, -14f, true); half(70f, 100f, .95f, 18f, false)
}

private fun DrawScope.coffee() {
    fill(c(0xE9D9C5))
    oval(c(0xCDB597), 50f, 108f, 40f, 9f); oval(c(0xFFFDF7), 50f, 105f, 38f, 8.5f); oval(c(0xEFE6D8), 50f, 104f, 27f, 5f)
    stroke(c(0xFFFDF7), 5f) { moveTo(75f, 74f); cubicTo(92f, 70f, 92f, 92f, 71f, 93f) }
    shape(c(0xFFFDF7)) { moveTo(22f, 66f); lineTo(78f, 66f); cubicTo(78f, 92f, 68f, 104f, 50f, 104f); cubicTo(32f, 104f, 22f, 92f, 22f, 66f) }
    shape(c(0xF1E8DB)) { moveTo(62f, 66f); lineTo(78f, 66f); cubicTo(78f, 92f, 68f, 104f, 50f, 104f); cubicTo(60f, 98f, 64f, 84f, 62f, 66f) }
    oval(c(0xFFFDF7), 50f, 66f, 28f, 6.5f); oval(c(0x6B4226), 50f, 66.4f, 25f, 5f); oval(c(0xC79A6B), 50f, 66.6f, 11f, 2.2f)
    for (i in -1..1) stroke(c(0xB89572), 2f) { val x = 50f + i * 12f; moveTo(x, 54f); cubicTo(x - 7f, 46f, x + 7f, 40f, x, 30f + if (i == 0) -5f else 0f) }
}

private fun DrawScope.watermelon() {
    fill(c(0xFFE1D9))
    fun wedge(x: Float, y: Float, k: Float, turn: Float) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
        shape(c(0x3E7D4F)) { moveTo(-30f, 0f); quadraticTo(0f, 24f, 30f, 0f); lineTo(27f, -5f); lineTo(-27f, -5f); close() }
        shape(c(0xE3F0C8)) { moveTo(-27.5f, -4f); quadraticTo(0f, 17f, 27.5f, -4f); lineTo(25f, -8f); lineTo(-25f, -8f); close() }
        shape(c(0xE9565B)) { moveTo(-25.5f, -7f); quadraticTo(0f, 12f, 25.5f, -7f); lineTo(0f, -46f); close() }
        listOf(0f to -28f, -7f to -16f, 7f to -16f, -13f to -6f, 0f to -6f, 13f to -6f).forEach { (sx, sy) -> oval(c(0x3A2420), sx, sy, 1.1f, 1.9f) }
    } } }
    wedge(34f, 56f, .92f, -14f); wedge(68f, 116f, 1.05f, 12f); wedge(88f, 38f, .6f, 28f); wedge(12f, 112f, .55f, -30f)
}

private fun DrawScope.cherries() {
    fill(c(0xF7F1E3))
    fun pair(x: Float, y: Float, k: Float) = translate(x, y) { scale(k, k, Offset.Zero) {
        stroke(c(0x5C7A3D), 1.4f) { moveTo(-7f, 6f); quadraticTo(-4f, -8f, 5f, -16f); quadraticTo(9f, -6f, 9f, 8f) }
        shape(c(0x5F9450)) { moveTo(5f, -16f); quadraticTo(-1f, -25f, -12f, -21f); quadraticTo(-6f, -12f, 5f, -16f) }
        dot(c(0xB9233A), -8f, 11f, 7.2f); dot(c(0xCF3049), 9f, 13f, 7.2f); dot(c(0xF29AA5), -10.5f, 8f, 1.5f); dot(c(0xF29AA5), 6.5f, 10f, 1.5f)
    } }
    for (row in 0..4) for (column in 0..2) pair(14f + column * 36f + if (row % 2 == 0) 0f else 18f, 18f + row * 30f, .78f)
}

// ---- Nature ----

private fun DrawScope.mountains() {
    sky(c(0xF6B98C), c(0xF7D9B4), c(0xF3E4CF))
    dot(c(0xFFF3DC), 66f, 42f, 13f)
    shape(c(0xB98AA0)) { moveTo(0f, 84f); lineTo(20f, 58f); lineTo(34f, 74f); lineTo(56f, 48f); lineTo(80f, 78f); lineTo(100f, 60f); lineTo(100f, H); lineTo(0f, H) }
    shape(c(0x7A668F)) { moveTo(0f, 100f); lineTo(28f, 74f); lineTo(48f, 96f); lineTo(74f, 70f); lineTo(100f, 98f); lineTo(100f, H); lineTo(0f, H) }
    shape(c(0x46507A)) { moveTo(0f, 112f); quadraticTo(24f, 96f, 46f, 110f); quadraticTo(74f, 124f, 100f, 106f); lineTo(100f, H); lineTo(0f, H) }
    fun pine(x: Float, y: Float, k: Float) { for (i in 0..2) shape(c(0x273154)) { moveTo(x, y - (18f - i * 5f) * k); lineTo(x - (4f + i * 1.6f) * k, y - (8f - i * 4.5f) * k); lineTo(x + (4f + i * 1.6f) * k, y - (8f - i * 4.5f) * k) } }
    shape(c(0x273154)) { moveTo(0f, 128f); quadraticTo(40f, 116f, 100f, 130f); lineTo(100f, H); lineTo(0f, H) }
    pine(12f, 126f, 1f); pine(22f, 125f, .75f); pine(78f, 127f, 1.1f); pine(89f, 129f, .8f); pine(68f, 126f, .7f)
}

private fun DrawScope.waves() {
    fill(c(0xF5E9D3))
    dot(c(0xE5674B), 50f, 44f, 17f)
    val blues = listOf(c(0x1F4E79), c(0x2C6A98), c(0x4E8FB8), c(0x8DBCD3), c(0xCFE3E6))
    for (row in 0..7) {
        val y = 72f + row * 11f
        for (column in -1..5) {
            val x = column * 22f + if (row % 2 == 0) 0f else 11f
            for ((i, blue) in blues.withIndex()) dot(blue, x, y + 11f, 12.4f - i * 2.5f)
        }
    }
}

private fun DrawScope.leaves() {
    fill(c(0x1F4B40))
    fun frond(x: Float, y: Float, turn: Float, k: Float, color: Color) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
        shape(color) { moveTo(0f, 0f); cubicTo(-26f, -14f, -24f, -48f, 0f, -66f); cubicTo(24f, -48f, 26f, -14f, 0f, 0f) }
        line(Color.White.copy(alpha = .28f), 0f, 6f, 0f, -60f, 1f)
        for (i in 0..4) for (side in listOf(-1f, 1f)) line(Color.White.copy(alpha = .22f), 0f, -8f - i * 10f, side * (15f - i * 1.6f), -18f - i * 10f, .7f)
    } } }
    frond(8f, 74f, 28f, .95f, c(0x3E7D5E)); frond(96f, 62f, -34f, .95f, c(0x5E9A6B)); frond(52f, 60f, 4f, .75f, c(0x8DB987))
    frond(-2f, 146f, 38f, 1f, c(0x79AE7E)); frond(104f, 148f, -36f, 1.05f, c(0x3E7D5E)); frond(52f, 150f, -4f, .95f, c(0xB9D2A0))
}

private fun DrawScope.desert() {
    sky(c(0xF7D9A8), c(0xF3B98A), c(0xE99A73))
    dot(c(0xFFF1CF), 30f, 36f, 14f)
    shape(c(0xD9805A)) { moveTo(0f, 92f); quadraticTo(30f, 76f, 58f, 92f); quadraticTo(80f, 102f, 100f, 88f); lineTo(100f, H); lineTo(0f, H) }
    shape(c(0xBF6446)) { moveTo(0f, 112f); quadraticTo(44f, 96f, 100f, 116f); lineTo(100f, H); lineTo(0f, H) }
    fun cactus(x: Float, y: Float, k: Float) {
        val green = c(0x3F6B4E)
        line(green, x, y, x, y - 40f * k, 9f * k)
        stroke(green, 6f * k) { moveTo(x, y - 14f * k); lineTo(x - 13f * k, y - 14f * k); lineTo(x - 13f * k, y - 28f * k) }
        stroke(green, 6f * k) { moveTo(x, y - 20f * k); lineTo(x + 13f * k, y - 20f * k); lineTo(x + 13f * k, y - 34f * k) }
        for (i in -1..1) line(c(0x6E9A70), x + i * 2.2f * k, y - 4f * k, x + i * 2.2f * k, y - 39f * k, .5f * k)
        dot(c(0xF4C9C4), x, y - 45.5f * k, 2.4f * k)
    }
    cactus(68f, 116f, 1.15f); cactus(24f, 112f, .6f)
}

private fun DrawScope.night() {
    sky(c(0x141B3C), c(0x27356B), c(0x4C5E98))
    val scatter = Scatter(11)
    repeat(46) { dot(Color.White.copy(alpha = scatter.between(.35f, .95f)), scatter.between(3f, 97f), scatter.between(3f, 92f), scatter.between(.25f, .85f)) }
    clipPath(Path().apply { addOval(Rect(55.8f, 20.3f, 82.2f, 46.7f)) }, ClipOp.Difference) { dot(c(0xF9E9B8), 62f, 38f, 15f) }
    shape(c(0x1C2750)) { moveTo(0f, 108f); quadraticTo(26f, 90f, 52f, 106f); quadraticTo(78f, 120f, 100f, 100f); lineTo(100f, H); lineTo(0f, H) }
    shape(c(0x10173A)) { moveTo(0f, 124f); quadraticTo(40f, 110f, 100f, 126f); lineTo(100f, H); lineTo(0f, H) }
    shape(c(0x0C1230)) { moveTo(24f, 118f); lineTo(24f, 108f); lineTo(32f, 101f); lineTo(40f, 108f); lineTo(40f, 118f) }
    box(c(0xF9D77E), 29.5f, 109f, 5f, 5f, .5f)
}

private fun DrawScope.meadow() {
    fill(c(0xF8EFDC))
    val stems = listOf(16f to 58f, 32f to 36f, 50f to 62f, 67f to 30f, 84f to 54f)
    val petals = listOf(c(0xE58B6B), c(0xE9B949), c(0x8768AE), c(0xD9596B), c(0x4F86B8))
    stems.forEachIndexed { i, (x, y) ->
        stroke(c(0x4B7D56), 1.4f) { moveTo(x + if (i % 2 == 0) 5f else -5f, H); quadraticTo(x - 3f, (y + H) / 2, x, y) }
        for (side in listOf(-1f, 1f)) shape(c(0x6FA073)) { val ly = y + 44f + side * 6f; moveTo(x, ly); quadraticTo(x + side * 5f, ly - 13f, x + side * 14f, ly - 11f); quadraticTo(x + side * 9f, ly, x, ly) }
        for (petal in 0 until 7) rotate(petal * 360f / 7f + i * 9f, Offset(x, y)) { oval(petals[i], x, y - 7.6f, 3.7f, 6.2f) }
        dot(c(0xFCE7A6), x, y, 3.9f); dot(c(0xB5793A), x, y, 1.8f)
    }
    shape(c(0x7FAE7C)) { moveTo(0f, 128f); quadraticTo(50f, 118f, 100f, 130f); lineTo(100f, H); lineTo(0f, H) }
}

// ---- Art ----

private fun DrawScope.shapes() {
    fill(c(0xF3EAD7))
    dot(c(0xD8432F), 34f, 38f, 24f)
    box(c(0x23508A), 50f, 50f, 50f, 34f)
    shape(c(0xEDB72E)) { moveTo(0f, 118f); lineTo(44f, 118f); lineTo(0f, 70f) }
    drawArc(c(0x1E2B28), 180f, 180f, true, Offset(46f, 88f), Size(44f, 44f))
    for (i in 0..4) line(c(0x1E2B28), 8f, 126f + i * 3.4f, 40f, 126f + i * 3.4f, 1.1f)
    dot(c(0xF3EAD7), 75f, 67f, 9f); line(c(0x1E2B28), 62f, 14f, 92f, 44f, 2f); line(c(0x1E2B28), 92f, 14f, 62f, 44f, 2f)
}

private fun DrawScope.cutouts() {
    fill(c(0xF7F0E2))
    fun coral(x: Float, y: Float, turn: Float, k: Float, color: Color) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
        line(color, 0f, 26f, 0f, -20f, 8f)
        for (i in 0..2) for (side in listOf(-1f, 1f)) stroke(color, 6.4f) { val by = 16f - i * 14f; moveTo(0f, by); quadraticTo(side * 13f, by, side * 14f, by - 11f) }
    } } }
    box(c(0x2C5AA0), 0f, 0f, 52f, 66f); box(c(0xEFA23A), 52f, 66f, 48f, 76f); box(c(0xD9596B), 52f, 0f, 48f, 66f); box(c(0x2F7A68), 0f, 66f, 52f, 76f)
    coral(26f, 34f, -8f, .95f, c(0xF7F0E2)); coral(76f, 34f, 12f, .95f, c(0xF9D77E)); coral(26f, 104f, 10f, .95f, c(0xF4B8A0)); coral(76f, 104f, -10f, .95f, c(0x2C3F6B))
}

private fun DrawScope.terrazzo() {
    fill(c(0xF1ECE2))
    val scatter = Scatter(77)
    val chips = listOf(c(0xD98B73), c(0x2F7A68), c(0xE0B354), c(0x3E5C86), c(0xB9ADA0), c(0xE7B9B0), c(0x7E9F8B))
    for (row in 0..13) for (column in 0..9) {
        val x = column * 11.2f + scatter.between(-3f, 3f); val y = row * 11f + scatter.between(-3f, 3f); val r = scatter.between(1.4f, 5.2f)
        val sides = 5; val start = scatter.between(0f, 6f)
        shape(chips[(scatter.next() * 6.99f).toInt()]) {
            for (i in 0 until sides) {
                val turn = start + i * 2 * PI.toFloat() / sides; val reach = r * scatter.between(.65f, 1.15f)
                if (i == 0) moveTo(x + cos(turn) * reach, y + sin(turn) * reach) else lineTo(x + cos(turn) * reach, y + sin(turn) * reach)
            }
            close()
        }
    }
}

private fun DrawScope.arches() {
    fill(c(0xF6E7D6))
    val bands = listOf(c(0xC4553D), c(0xE08E5A), c(0xEFC07B), c(0x7FA08E), c(0x3E6C66))
    for ((i, band) in bands.withIndex()) {
        val r = 42f - i * 8f
        shape(band) { moveTo(50f - r, H); lineTo(50f - r, 78f); arcTo(Rect(50f - r, 78f - r, 50f + r, 78f + r), 180f, 180f, false); lineTo(50f + r, H); close() }
    }
    shape(c(0xF6E7D6)) { moveTo(44f, H); lineTo(44f, 78f); arcTo(Rect(44f, 72f, 56f, 84f), 180f, 180f, false); lineTo(56f, H); close() }
    dot(c(0xC4553D), 78f, 22f, 8f)
}

private fun DrawScope.blocks() {
    fill(c(0xFBF8F0))
    box(c(0xD13A2C), 0f, 0f, 62f, 52f); box(c(0x23508A), 62f, 96f, 38f, 46f); box(c(0xF0BF36), 0f, 112f, 26f, 30f); box(c(0xE3E0D7), 82f, 0f, 18f, 30f); box(c(0xF0BF36), 82f, 30f, 18f, 22f)
    val ink = c(0x1E2220)
    for (x in listOf(26f to 52f, 62f to 0f, 82f to 0f)) box(ink, x.first - 1.4f, x.second, 2.8f, if (x.first == 82f) 52f else H)
    for (y in listOf(52f, 96f)) box(ink, 0f, y - 1.4f, W, 2.8f)
    box(ink, 0f, 110.6f, 26f, 2.8f); box(ink, 82f, 28.6f, 18f, 2.8f)
}

private fun DrawScope.brushwork() {
    fill(c(0xF9F3E8))
    fun sweep(y: Float, color: Color, seed: Int) {
        val scatter = Scatter(seed)
        repeat(26) {
            val dy = scatter.between(-10f, 10f); val start = scatter.between(2f, 12f) + kotlin.math.abs(dy) * .5f; val end = scatter.between(80f, 97f) - kotlin.math.abs(dy) * .8f
            stroke(color.copy(alpha = scatter.between(.35f, .85f)), scatter.between(1f, 2.6f)) { moveTo(start, y + dy + 6f); cubicTo(34f, y + dy - 10f, 60f, y + dy + 12f, end, y + dy - 4f) }
        }
    }
    sweep(28f, c(0xE58B6B), 3); sweep(56f, c(0xE9B949), 5); sweep(84f, c(0x4F9C8B), 9); sweep(112f, c(0x3E5C98), 13)
}

// ---- Illustration ----

private fun DrawScope.cat() {
    fill(c(0xF2B8A6))
    val fur = c(0x33302E)
    dot(c(0xF8D9CC), 50f, 70f, 40f)
    shape(fur) { moveTo(22f, H); cubicTo(16f, 104f, 28f, 88f, 50f, 88f); cubicTo(72f, 88f, 84f, 104f, 78f, H); close() }
    shape(fur) { moveTo(25f, 66f); lineTo(24f, 34f); quadraticTo(26f, 31f, 30f, 34f); lineTo(43f, 46f); lineTo(57f, 46f); lineTo(70f, 34f); quadraticTo(74f, 31f, 76f, 34f); lineTo(75f, 66f); close() }
    oval(fur, 50f, 68f, 28f, 24f)
    shape(c(0xE08E7F)) { moveTo(28.5f, 50f); lineTo(28f, 40f); lineTo(37f, 48f) }; shape(c(0xE08E7F)) { moveTo(71.5f, 50f); lineTo(72f, 40f); lineTo(63f, 48f) }
    for (side in listOf(-1f, 1f)) {
        oval(c(0xF4D35E), 50f + side * 11.5f, 66f, 6f, 6.6f); oval(c(0x17120F), 50f + side * 11.5f, 66f, 2.3f, 5.4f); dot(Color.White, 48.8f + side * 11.5f, 63.4f, 1.1f)
        for (i in 0..2) line(c(0xEFE6DC), 50f + side * 14f, 77f + i * 2.4f, 50f + side * 31f, 74f + i * 4f, .6f)
        stroke(c(0xEFE6DC), 1f) { moveTo(50f, 78f); quadraticTo(50f + side * 1f, 82f, 50f + side * 5f, 81f) }
    }
    shape(c(0xE08E7F)) { moveTo(47f, 74.5f); lineTo(53f, 74.5f); lineTo(50f, 78f) }
    stroke(c(0xD8432F), 4f) { moveTo(33f, 93f); quadraticTo(50f, 101f, 67f, 93f) }; dot(c(0xF0BF36), 50f, 101f, 4f)
}

private fun DrawScope.rocket() {
    sky(c(0x232B5C), c(0x4A4E95), c(0x8C6BA8))
    val scatter = Scatter(5)
    repeat(34) { dot(Color.White.copy(alpha = scatter.between(.4f, .95f)), scatter.between(3f, 97f), scatter.between(3f, 120f), scatter.between(.3f, .9f)) }
    dot(c(0xF4C9A0), 80f, 28f, 9f); dot(c(0xE3AE83), 77f, 26f, 2f); dot(c(0xE3AE83), 83f, 31f, 1.4f)
    rocketAt(46f, 74f, 1f, 14f)
    for ((x, y, r) in listOf(Triple(8f, 138f, 14f), Triple(28f, 143f, 15f), Triple(50f, 146f, 14f), Triple(72f, 142f, 15f), Triple(94f, 138f, 15f))) dot(c(0xF3E8F2), x, y, r)
}

/** The rocket of the cover and of the What's new banner, about 60 units tall around ([x], [y]). */
internal fun DrawScope.rocketAt(x: Float, y: Float, k: Float, turn: Float) = translate(x, y) { rotate(turn, Offset.Zero) { scale(k, k, Offset.Zero) {
    shape(c(0xF29A2E)) { moveTo(-7f, 22f); quadraticTo(-9f, 36f, 0f, 48f); quadraticTo(9f, 36f, 7f, 22f) }
    shape(c(0xFBE08A)) { moveTo(-3.6f, 22f); quadraticTo(-4.6f, 32f, 0f, 39f); quadraticTo(4.6f, 32f, 3.6f, 22f) }
    shape(c(0xD8432F)) { moveTo(-11f, 4f); quadraticTo(-22f, 12f, -21f, 27f); lineTo(-8f, 20f) }; shape(c(0xB5352A)) { moveTo(11f, 4f); quadraticTo(22f, 12f, 21f, 27f); lineTo(8f, 20f) }
    shape(c(0xFFFDF7)) { moveTo(0f, -38f); cubicTo(17f, -22f, 16f, 6f, 8f, 23f); lineTo(-8f, 23f); cubicTo(-16f, 6f, -17f, -22f, 0f, -38f) }
    shape(c(0xE5DED6)) { moveTo(0f, -38f); cubicTo(17f, -22f, 16f, 6f, 8f, 23f); lineTo(2f, 23f); cubicTo(9f, 4f, 9f, -20f, 0f, -38f) }
    shape(c(0xD8432F)) { moveTo(0f, -38f); cubicTo(6f, -32.5f, 9.6f, -26f, 11.4f, -19f); quadraticTo(0f, -15f, -11.4f, -19f); cubicTo(-9.6f, -26f, -6f, -32.5f, 0f, -38f) }
    dot(c(0x2C4A7C), 0f, -4f, 7f); dot(c(0x9ED0E6), 0f, -4f, 5f); dot(Color.White.copy(alpha = .8f), -1.8f, -6f, 1.3f)
    box(c(0x46507A), -7f, 21.5f, 14f, 3.4f, 1f)
} } }

private fun DrawScope.balloon() {
    sky(c(0xA9D5E5), c(0xD3EAEC), c(0xFBF1DC))
    fun cloud(x: Float, y: Float, k: Float) { oval(Color.White, x, y, 15f * k, 5f * k); dot(Color.White, x - 5f * k, y - 3f * k, 6f * k); dot(Color.White, x + 4f * k, y - 5f * k, 7.5f * k) }
    cloud(16f, 32f, .8f); cloud(88f, 58f, .9f); cloud(14f, 106f, .9f); cloud(80f, 126f, 1.2f)
    val envelope = Path().apply { moveTo(50f, 98f); cubicTo(40f, 88f, 20f, 72f, 20f, 50f); cubicTo(20f, 10f, 80f, 10f, 80f, 50f); cubicTo(80f, 72f, 60f, 88f, 50f, 98f) }
    drawPath(envelope, c(0xE5674B))
    clipPath(envelope) {
        oval(c(0xF0BF36), 50f, 50f, 21f, 60f); oval(c(0xE5674B), 50f, 50f, 12f, 60f); oval(c(0xFFF6E6), 50f, 50f, 5f, 60f)
        shape(Color.White.copy(alpha = .14f)) { moveTo(20f, 20f); lineTo(40f, 20f); quadraticTo(26f, 56f, 44f, 100f); lineTo(10f, 100f) }
    }
    line(c(0x7A5A3C), 45.5f, 92f, 45f, 106f, .8f); line(c(0x7A5A3C), 54.5f, 92f, 55f, 106f, .8f)
    box(c(0xA8703F), 43f, 105f, 14f, 10f, 2f); box(c(0x7D4F2A), 42f, 104f, 16f, 2.6f, 1.2f)
}

private fun DrawScope.whale() {
    sky(c(0xCFE6E8), c(0x9CCAD3), c(0x5E9DB4))
    for (row in 0..2) stroke(Color.White.copy(alpha = .5f), 1.2f) { val y = 22f + row * 9f; moveTo(10f + row * 8f, y); quadraticTo(17f + row * 8f, y - 5f, 24f + row * 8f, y); quadraticTo(31f + row * 8f, y + 5f, 38f + row * 8f, y) }
    val body = c(0x2B4C73)
    shape(body) { moveTo(8f, 82f); cubicTo(8f, 54f, 52f, 50f, 68f, 70f); cubicTo(74f, 78f, 82f, 78f, 85f, 66f); lineTo(90f, 68f); cubicTo(90f, 96f, 70f, 106f, 46f, 106f); cubicTo(22f, 106f, 8f, 100f, 8f, 82f) }
    shape(body) { moveTo(87f, 70f); cubicTo(76f, 66f, 72f, 58f, 74f, 52f); cubicTo(80f, 50f, 86f, 56f, 88f, 62f); cubicTo(90f, 54f, 95f, 50f, 99f, 52f); cubicTo(100f, 60f, 96f, 68f, 87f, 70f) }
    shape(c(0xF1EFE4)) { moveTo(9f, 87f); cubicTo(24f, 94f, 46f, 92f, 60f, 102f); cubicTo(40f, 108f, 12f, 108f, 9f, 87f) }
    for (i in 0..3) stroke(c(0xC4C9C2), .7f) { moveTo(14f + i * 4f, 90f + i * 1.2f); quadraticTo(26f + i * 5f, 95f + i * 2f, 40f + i * 4f, 97f + i * 1.6f) }
    dot(Color.White, 24f, 78f, 2.6f); dot(c(0x10202F), 24.4f, 78.2f, 1.6f); dot(c(0xE58B8B).copy(alpha = .7f), 18f, 84f, 2.6f)
    shape(c(0x203C5E)) { moveTo(42f, 88f); quadraticTo(46f, 106f, 60f, 110f); quadraticTo(60f, 96f, 52f, 87f) }
    stroke(Color.White, 1.8f) { moveTo(36f, 54f); cubicTo(36f, 44f, 26f, 42f, 25f, 48f); moveTo(36f, 54f); cubicTo(36f, 42f, 46f, 40f, 48f, 46f) }
    for ((x, y, r) in listOf(Triple(20f, 124f, 2.4f), Triple(27f, 116f, 1.5f), Triple(78f, 122f, 2.8f), Triple(84f, 113f, 1.6f))) drawCircle(Color.White.copy(alpha = .7f), r, Offset(x, y), style = Stroke(.8f))
}

private fun DrawScope.planet() {
    sky(c(0x1B1F45), c(0x332C66))
    val scatter = Scatter(23)
    repeat(50) { dot(Color.White.copy(alpha = scatter.between(.35f, .9f)), scatter.between(3f, 97f), scatter.between(3f, H - 3f), scatter.between(.25f, .85f)) }
    rotate(-18f, Offset(50f, 68f)) {
        fun ring(front: Boolean) = clipRect(0f, if (front) 68f else 30f, 100f, if (front) 110f else 68f) {
            drawOval(c(0xF4D9A6), Offset(6f, 57f), Size(88f, 22f), style = Stroke(4f)); drawOval(c(0xD99B6C), Offset(11f, 59.5f), Size(78f, 17f), style = Stroke(1.6f))
        }
        ring(false)
        val ball = Path().apply { addOval(Rect(24f, 42f, 76f, 94f)) }
        drawPath(ball, c(0xE98B6D))
        clipPath(ball) { box(c(0xF3B08A), 20f, 50f, 60f, 6f); box(c(0xD5705B), 20f, 62f, 60f, 5f); box(c(0xF3B08A), 20f, 76f, 60f, 8f); dot(Color.Black.copy(alpha = .12f), 64f, 78f, 34f) }
        ring(true)
    }
    dot(c(0x9ED0E6), 82f, 22f, 5.5f); dot(c(0x7BB3CF), 84f, 23.5f, 1.4f); dot(c(0xF4D35E), 16f, 116f, 3.6f)
}

private fun DrawScope.plant() {
    fill(c(0xF7E3D0))
    shape(c(0xF2CDB2)) { moveTo(18f, 112f); lineTo(18f, 62f); arcTo(Rect(18f, 30f, 82f, 94f), 180f, 180f, false); lineTo(82f, 112f); close() }
    fun leaf(turn: Float, length: Float, color: Color) = rotate(turn, Offset(50f, 92f)) {
        line(c(0x3A6B50), 50f, 94f, 50f, 92f - length * .5f, 1.6f)
        shape(color) { moveTo(50f, 92f - length * .35f); cubicTo(38f, 92f - length * .5f, 40f, 92f - length * .85f, 50f, 92f - length); cubicTo(60f, 92f - length * .85f, 62f, 92f - length * .5f, 50f, 92f - length * .35f) }
        line(Color.White.copy(alpha = .3f), 50f, 92f - length * .4f, 50f, 92f - length * .92f, .8f)
    }
    leaf(-62f, 44f, c(0x5E9A6B)); leaf(62f, 44f, c(0x4B8A60)); leaf(-34f, 56f, c(0x3E7D5E)); leaf(34f, 56f, c(0x6FA873)); leaf(0f, 64f, c(0x2F7A68)); leaf(-14f, 46f, c(0x8DB987)); leaf(16f, 42f, c(0x5E9A6B))
    shape(c(0xC4633F)) { moveTo(34f, 92f); lineTo(66f, 92f); lineTo(61f, 118f); quadraticTo(60.5f, 120f, 58f, 120f); lineTo(42f, 120f); quadraticTo(39.5f, 120f, 39f, 118f) }
    box(c(0xD9774F), 31.5f, 87f, 37f, 8f, 1.5f)
    box(c(0x8A5A3C), 10f, 120f, 80f, 4f, 1f)
}

/** The fold of the cover beside the spine: a shine, a groove and a soft shadow. Over drawings and own pictures alike. */
fun DrawScope.drawBookFold() {
    fun band(from: Float, to: Float, start: Color, end: Color) =
        drawRect(Brush.horizontalGradient(listOf(start, end), size.width * from, size.width * to), Offset(size.width * from, 0f), Size(size.width * (to - from), size.height))
    band(0f, .035f, Color.Black.copy(alpha = .22f), Color.White.copy(alpha = .22f))
    band(.035f, .065f, Color.White.copy(alpha = .12f), Color.Black.copy(alpha = .30f))
    band(.065f, .13f, Color.Black.copy(alpha = .16f), Color.Transparent)
}
