package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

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
    // The end of a wooden pencil: the rubber and its bright ring both show while it waits, the wood when it is in use.
    "Eraser" -> listOf(PenPart(box(0f, 2f, 142f, 28f), Color(0xFF8A5A3C)), PenPart(box(0f, 6f, 142f, 4f), Color.White, .2f), PenPart(box(0f, 21f, 142f, 9f), Color.Black, .22f),
        PenPart("M166,2 H184 Q198,3 198,13 V19 Q198,29 184,30 H166 Z", Color(0xFFE9BE92)), PenPart("M166,21 H198 Q197,29 184,30 H166 Z", Color(0xFFC99566)), PenPart("M170,6 H186 V11 H170 Z", Color.White, .45f),
        PenPart(box(140f, 1f, 29f, 30f), Color(0xFFC6E01E)), PenPart(box(140f, 5f, 29f, 5f), Color.White, .5f), PenPart(box(140f, 22f, 29f, 9f), Color(0xFF8FA60F)),
        PenPart(box(145f, 1f, 1.8f, 30f) + box(149f, 1f, 1.8f, 30f) + box(158f, 1f, 1.8f, 30f) + box(162f, 1f, 1.8f, 30f), Color(0xFF4F5C0A), .8f))
    // Ballpoint.
    else -> listOf(PenPart(box(0f, 4f, 138f, 24f), null), *shade(4f, 24f, 138f), PenPart(box(130f, 4f, 8f, 24f), Metal),
        PenPart("M138,6 L176,13 V19 L138,26 Z", Color(0xFFD5DBD8)), PenPart("M138,16 H176 V19 L138,26 Z", Color(0xFFA3ADA9)), PenPart("M176,14 L190,15 V17 L176,18 Z", Body))
}

/** Pen [name] standing with its tip up; what does not fit below is cut off. [color] is its ink, drawn opaque. */
@Composable
fun PenArt(name: String, color: Color, modifier: Modifier = Modifier) {
    val parts = remember(name) { penParts(name) }
    Canvas(modifier) {
        // Shorter than life, so the tip and the coloured body both show in a bar.
        val across = size.width / 32f
        val along = across * .72f
        withTransform({
            translate(0f, 200f * along)
            rotate(-90f, Offset.Zero)
            scale(along, across, Offset.Zero)
        }) { parts.forEach { drawPath(it.path, it.color ?: color.copy(alpha = 1f), alpha = it.alpha) } }
    }
}
