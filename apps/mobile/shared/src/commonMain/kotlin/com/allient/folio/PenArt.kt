package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The pens as objects: each type is drawn as the real thing, standing with its tip up and its ink on the body, so a pen is
 * told by its shape and its colour instead of by a label. Drawn lying flat, 200 by 32 with the tip at the right.
 */
private class PenPart(data: String, val color: Color?, val alpha: Float = 1f) {
    val path: Path = PathParser().parsePathString(data).toPath()
}

private val Body = Color(0xFF26302D)
private val Metal = Color(0xFFC7CECB)
private val MetalDark = Color(0xFF8D9894)
private val White = Color(0xFFF4F6F3)

private fun box(x: Float, y: Float, w: Float, h: Float) = "M$x,$y h$w v$h h${-w} Z"

/** Light along the top of a barrel and shade along its bottom. */
private fun shade(y: Float, h: Float, w: Float) = arrayOf(PenPart(box(0f, y + h * .14f, w, h * .16f), Color.White, .28f), PenPart(box(0f, y + h * .72f, w, h * .28f), Color.Black, .18f))

/** [name] is the stored English pen type; a part without a colour takes the ink's. */
private fun penParts(name: String): List<PenPart> = when (name) {
    "Pencil" -> listOf(PenPart(box(0f, 5f, 142f, 22f), null), PenPart(box(0f, 5f, 142f, 7f), Color.White, .26f), PenPart(box(0f, 20f, 142f, 7f), Color.Black, .2f),
        PenPart("M142,5 C146,7 146,10 142,12 C147,14 147,18 142,20 C146,22 146,25 142,27 L184,17.6 L184,14.4 Z", Color(0xFFE8C99B)),
        PenPart("M142,20 C146,22 146,25 142,27 L184,17.6 L184,16 Z", Color(0xFFC9A26E)), PenPart("M178,13.2 L196,16 L178,18.8 Z", null))
    "Fountain pen" -> listOf(PenPart(box(0f, 3f, 118f, 26f), null), PenPart(box(118f, 3f, 7f, 26f), Color(0xFFD9B45A)), *shade(3f, 26f, 125f),
        PenPart("M125,6 L150,8 L150,24 L125,26 Z", Body), PenPart("M150,7 C168,7 184,12 198,16 C184,20 168,25 150,25 Z", Color(0xFFE6E9E8)),
        PenPart("M150,16 L198,16 C184,20 168,25 150,25 Z", Color(0xFFB9C0BE)), PenPart("M161,16 a3,3 0 1,0 6,0 a3,3 0 1,0 -6,0 Z M166,15.3 H196 V16.7 H166 Z", Body))
    "Calligraphy" -> listOf(PenPart(box(0f, 3f, 118f, 26f), null), PenPart(box(118f, 3f, 7f, 26f), Metal), *shade(3f, 26f, 125f),
        PenPart("M125,6 L148,8 L148,24 L125,26 Z", Body), PenPart("M148,6 H172 L190,9 V23 L172,26 H148 Z", Color(0xFFE6E9E8)),
        PenPart("M148,16 H190 V23 L172,26 H148 Z", Color(0xFFB9C0BE)), PenPart("M160,15.3 H190 V16.7 H160 Z", Body))
    "Fineliner" -> listOf(PenPart(box(0f, 5f, 138f, 22f), Body), PenPart(box(104f, 5f, 26f, 22f), null), *shade(5f, 22f, 138f),
        PenPart("M138,7 L164,12 V20 L138,25 Z", Color(0xFF3A4642)), PenPart(box(164f, 13f, 17f, 6f), Metal), PenPart(box(164f, 16.4f, 17f, 2.6f), MetalDark), PenPart(box(181f, 14.2f, 10f, 3.6f), null))
    "Gel pen" -> listOf(PenPart(box(0f, 4f, 96f, 24f), White), PenPart(box(96f, 4f, 44f, 24f), null),
        PenPart(box(102f, 4f, 1.8f, 24f) + box(109f, 4f, 1.8f, 24f) + box(116f, 4f, 1.8f, 24f) + box(123f, 4f, 1.8f, 24f) + box(130f, 4f, 1.8f, 24f), Color.Black, .22f), *shade(4f, 24f, 140f),
        PenPart("M140,6 L172,12.6 V19.4 L140,26 Z", Color(0xFFD5DBD8)), PenPart("M140,16 H172 V19.4 L140,26 Z", Color(0xFFA3ADA9)), PenPart("M172,13.6 L190,15 V17 L172,18.4 Z", null))
    "Brush pen" -> listOf(PenPart(box(0f, 5f, 134f, 22f), Body), PenPart(box(104f, 5f, 24f, 22f), null), *shade(5f, 22f, 134f),
        PenPart("M134,8 L152,11 V21 L134,24 Z", Color(0xFF3A4642)), PenPart("M152,11 C168,7 186,13 198,16 C186,19 168,25 152,21 Z", null))
    "Marker" -> listOf(PenPart(box(0f, 2f, 134f, 28f), White), PenPart(box(92f, 2f, 42f, 28f), null), *shade(2f, 28f, 134f),
        PenPart("M134,5 L158,9 V23 L134,27 Z", Body), PenPart("M158,10 H174 Q186,11 186,16 Q186,21 174,22 H158 Z", null))
    "Highlighter" -> listOf(PenPart(box(0f, 1f, 134f, 30f), null), *shade(1f, 30f, 134f),
        PenPart("M134,4 L158,8 V24 L134,28 Z", Body), PenPart("M158,8 H176 L190,24 H158 Z", null), PenPart("M158,17 H184 L190,24 H158 Z", Color.Black, .14f))
    "Paint brush" -> listOf(PenPart(box(0f, 6f, 116f, 20f), Color(0xFF7B4A2C)), PenPart(box(116f, 5f, 32f, 22f), Color(0xFFCBD2CF)), PenPart(box(122f, 5f, 1.6f, 22f) + box(141f, 5f, 1.6f, 22f), MetalDark), *shade(5f, 22f, 148f),
        PenPart("M148,6 C164,3 180,8 198,17 C182,22 166,30 148,26 Z", null), PenPart("M148,20 C166,22 184,19 198,17 C182,22 166,30 148,26 Z", Color.Black, .18f))
    "Chalk" -> listOf(PenPart("M0,4 H178 Q190,5 190,12 V21 Q189,28 178,28 H0 Z", null), PenPart("M0,8 H182 V12 H0 Z", Color.White, .3f), PenPart("M0,22 H188 Q187,28 178,28 H0 Z", Color.Black, .14f))
    "Spray" -> listOf(PenPart(box(0f, 0f, 142f, 32f), null), *shade(0f, 32f, 142f), PenPart("M142,0 Q158,3 160,9 V23 Q158,29 142,32 Z", Metal), PenPart(box(160f, 10f, 20f, 12f), White), PenPart(box(168f, 7f, 7f, 5f), Body))
    // Ballpoint.
    else -> listOf(PenPart(box(0f, 4f, 138f, 24f), null), *shade(4f, 24f, 138f), PenPart(box(130f, 4f, 8f, 24f), Metal),
        PenPart("M138,6 L176,13 V19 L138,26 Z", Color(0xFFD5DBD8)), PenPart("M138,16 H176 V19 L138,26 Z", Color(0xFFA3ADA9)), PenPart("M176,14 L190,15 V17 L176,18 Z", Body))
}

/** Pen [name] standing with its tip up, its barrel as long as there is room below and round at its end. [color] is its ink, drawn opaque. */
@Composable
fun PenArt(name: String, color: Color, modifier: Modifier = Modifier) {
    val parts = remember(name) { penParts(name) }
    Canvas(modifier) {
        // Shorter than life, so the tip and the coloured body both show in a bar.
        val across = size.width / 32f
        val along = across * .72f
        // Whole objects, as the eraser: a barrel cut off flat looked sunk into what is under it.
        val barrel = parts[0].path.getBounds()
        val left = barrel.top * across; val right = barrel.bottom * across; val end = minOf(200f * along, size.height); val round = (right - left) * .28f
        val whole = Path().apply {
            addRect(Rect(-across, 0f, size.width + across, end - round))
            addRoundRect(RoundRect(left, end - round * 3, right, end, CornerRadius(round)))
        }
        clipPath(whole) { withTransform({
            translate(0f, 200f * along)
            rotate(-90f, Offset.Zero)
            scale(along, across, Offset.Zero)
        }) { parts.forEach { drawPath(it.path, it.color ?: color.copy(alpha = 1f), alpha = it.alpha) } } }
    }
}

/**
 * One pen's part of the holder the pens stand in, seen a little from above: its top with a hole, and its front, which hides the
 * end of the [pen]. [edge] is the room below it. It is pale canvas, so the pens carry the colour, and the part of the pen in use has a sage line; [first] and [last] close the holder.
 */
@Composable
fun PenHolder(edge: Dp, inUse: Boolean, first: Boolean, last: Boolean, modifier: Modifier = Modifier, pen: @Composable BoxScope.() -> Unit) = Box(
    modifier.drawBehind {
        val foot = size.height - edge.toPx(); val rim = foot - HolderFront.toPx(); val back = rim - HolderTop.toPx()
        val inset = 4.dp.toPx(); val round = CornerRadius(3.dp.toPx())
        val left = if (first) inset else -1f; val right = if (last) size.width - inset else size.width + 1f
        fun side(top: Float, bottom: Float, above: Boolean, below: Boolean) = Path().apply {
            val none = CornerRadius.Zero
            addRoundRect(RoundRect(left, top, right, bottom, if (first && above) round else none, if (last && above) round else none, if (last && below) round else none, if (first && below) round else none))
        }
        clipRect {
            drawPath(side(back, foot, above = true, below = true), FolioColors.HolderFront)
            drawPath(side(back, rim, above = true, below = false), FolioColors.HolderTop)
            drawPath(side(back, foot, above = true, below = true), FolioColors.HolderEdge, style = Stroke(1.dp.toPx()))
            val hole = holderHole(size, edge)
            drawOval(FolioColors.HolderHole, hole.topLeft, hole.size)
            if (inUse) drawRoundRect(FolioColors.Sage, Offset(size.width / 2 - 8.dp.toPx(), rim + (foot - rim) / 2 - 1.dp.toPx()), Size(16.dp.toPx(), 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
    }.drawWithContent {
        // The pen goes into the hole: below its middle only what is inside its near edge shows.
        val hole = holderHole(size, edge)
        clipPath(Path().apply { addRect(Rect(0f, 0f, size.width, hole.center.y)); addArc(hole, 0f, 180f) }) { this@drawWithContent.drawContent() }
    }, contentAlignment = Alignment.TopCenter, content = pen)

private fun Density.holderHole(size: Size, edge: Dp): Rect {
    val middle = size.height - (edge + HolderFront + HolderTop / 2).toPx()
    return Rect(Offset(size.width / 2, middle).let { Offset(it.x - 9.5.dp.toPx(), it.y - 2.6.dp.toPx()) }, Size(19.dp.toPx(), 5.2.dp.toPx()))
}
private val HolderTop = 7.dp
private val HolderFront = 6.dp

/** The eraser's block seen from its front, 100 by 100 and upright: its outline is drawn with a wide round line, so every corner is as round as the front's. */
private object EraserShape {
    const val CORNER = 9f
    private fun path(data: String) = PathParser().parsePathString(data).toPath()
    val block = path("M33,21 L45,14 L68,14 L68,78 L56,85 L33,85 Z")
    val front = path("M33,12 H56 Q65,12 65,21 V85 Q65,94 56,94 H33 Q24,94 24,85 V21 Q24,12 33,12 Z")
    val sleeve = path("M23.4,33 H65 V74 H23.4 Z")
    val sleeveSide = path("M64.5,33.3 L77.6,25.7 V66.7 L64.5,74.3 Z")
}

/** The eraser as an object of its own: a rubber block in a sage sleeve, lying at a slant. It is no pen, so it does not stand among them. */
@Composable
fun EraserArt(modifier: Modifier = Modifier) = Spacer(modifier.drawWithCache {
    val unit = size.minDimension / 100f
    // The shapes themselves are turned and sized, not the canvas: a small path on a turned canvas gets ragged edges.
    val turn = Matrix().apply { scale(unit, unit); translate(50.5f, 49.5f); rotateZ(30f); translate(-50.5f, -49.5f) }
    fun Path.placed() = Path().also { it.addPath(this); it.transform(turn) }
    val block = EraserShape.block.placed(); val front = EraserShape.front.placed()
    val sleeve = EraserShape.sleeve.placed(); val sleeveSide = EraserShape.sleeveSide.placed()
    fun round(line: Float) = Stroke(2 * (EraserShape.CORNER + line) * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val outline = round(3.4f); val edge = round(0f); val shade = Color(0xFFC3CBC7)
    onDrawBehind {
        drawPath(block, Body); drawPath(block, Body, style = outline)
        drawPath(block, shade); drawPath(block, shade, style = edge)
        drawPath(front, White)
        drawPath(sleeveSide, Color(0xFF1F5548)); drawPath(sleeve, Color(0xFF2F7A68))
    }
})

/** One of the pens in [PenCupArt], drawn upright and turned about a point inside the cup. */
private class CupPen(val turn: Float, val x: Float, vararg val parts: Pair<String, Color>)

/** A round brush standing at [x]: its wooden handle, the metal band and the hairs, [wide] and [high]. */
private fun cupBrush(turn: Float, x: Float, wide: Float, high: Float, wood: Long, hairs: Long, tips: Long): CupPen {
    val half = wide / 2; val band = 24f
    return CupPen(turn, x, box(x - 2.6f, band + 6f, 5.2f, 44f) to Color(wood), "M${x - half * .8f},${band - 3f} H${x + half * .8f} L${x + 3f},${band + 9f} H${x - 3f} Z" to Color(0xFFB9C0C3),
        "M${x - half * .8f},${band - 2f} C${x - half * 1.3f},${band - high * .5f} ${x - half * .8f},${band - high} $x,${band - high} C${x + half * .8f},${band - high} ${x + half * 1.3f},${band - high * .5f} ${x + half * .8f},${band - 2f} Z" to Color(hairs),
        "M${x - half * .86f},${band - high * .55f} C${x - half * .9f},${band - high * .9f} ${x - half * .4f},${band - high} $x,${band - high} C${x + half * .4f},${band - high} ${x + half * .9f},${band - high * .9f} ${x + half * .86f},${band - high * .55f} Z" to Color(tips))
}

private val CupPens = listOf(
    cupBrush(-13f, 43f, 9f, 17f, 0xFFCDB899, 0xFFE2C48F, 0xFFF0DDB6),
    cupBrush(14f, 57f, 9f, 18f, 0xFFD9A35F, 0xFFC78A45, 0xFF7A4E30),
    cupBrush(-27f, 38f, 12f, 19f, 0xFFB79C7C, 0xFF9A623A, 0xFF5E3A26),
    cupBrush(28f, 62f, 11f, 20f, 0xFFCDB899, 0xFF4A352B, 0xFF2E211B),
    cupBrush(0f, 50f, 14f, 22f, 0xFFD18A3A, 0xFF7A4E30, 0xFF4A3024),
)

/** Stoneware: off-white with a darker edge, so it stands on a white bar, and speckles. */
private val Cup = listOf(
    "M25,51 Q25,47 29,47 H71 Q75,47 75,51 V84 Q75,100 60,100 H40 Q25,100 25,84 Z" to Color(0xFFBDBBB5),
    "M27,51 Q27,49 29,49 H71 Q73,49 73,51 V84 Q73,98 60,98 H40 Q27,98 27,84 Z" to Color(0xFFF1F0EC),
    "M65,49 H71 Q73,49 73,51 V84 Q73,98 60,98 H56 Q65,96 65,84 Z" to Color(0xFFDCDAD4),
) + listOf(Triple(34f, 58f, 2f), Triple(45f, 64f, 1.6f), Triple(58f, 56f, 1.8f), Triple(67f, 67f, 1.7f), Triple(37f, 75f, 1.7f), Triple(52f, 77f, 2.1f), Triple(62f, 84f, 1.7f), Triple(41f, 88f, 1.8f), Triple(52f, 92f, 1.5f))
    .map { (x, y, r) -> "M${x - r},$y A$r,$r 0 1 1 ${x + r},$y A$r,$r 0 1 1 ${x - r},$y Z" to Color(0xFF5B5853) }

/** A speckled cup full of brushes: all the pens, to put in order. */
@Composable
fun PenCupArt(modifier: Modifier = Modifier) = Spacer(modifier.drawWithCache {
    val unit = size.minDimension / 100f
    // The shapes are turned, not the canvas, as in [EraserArt].
    fun placed(data: String, turn: Float, x: Float) = PathParser().parsePathString(data).toPath().also {
        it.transform(Matrix().apply { scale(unit, unit); translate(x, 72f); rotateZ(turn); translate(-x, -72f) })
    }
    val shapes = CupPens.flatMap { pen -> pen.parts.map { (data, color) -> placed(data, pen.turn, pen.x) to color } } + Cup.map { (data, color) -> placed(data, 0f, 50f) to color }
    onDrawBehind { shapes.forEach { (path, color) -> drawPath(path, color) } }
})
