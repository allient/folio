package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import java.util.Locale

/** RGB selection preserves the brush's independently configured opacity. */
@Composable
internal fun BrushColorPicker(initial: Int, onDismiss: () -> Unit, onApply: (Int) -> Unit, onPickFromPage: (() -> Unit)? = null, paper: Boolean = false, onNamedApply: ((Int, String) -> Unit)? = null, opacityKept: Boolean = !paper) {
    val hsv = remember(initial) { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    // Saved, so a rotation keeps the colour being chosen.
    var hue by rememberSaveable(initial) { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable(initial) { mutableFloatStateOf(hsv[1]) }
    var brightness by rememberSaveable(initial) { mutableFloatStateOf(hsv[2]) }
    var hex by rememberSaveable(initial) { mutableStateOf(String.format(Locale.US, "%06X", initial and 0xFFFFFF)) }
    // Only a picker that can name its colour (the paper colour menus) shows the field; saved, so a rotation keeps the typed name.
    var name by rememberSaveable(initial) { mutableStateOf("") }
    fun rgb() = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    fun updateHex() { hex = String.format(Locale.US, "%06X", rgb() and 0xFFFFFF) }
    val valid = hex.matches(Regex("[0-9a-fA-F]{6}"))
    val currentHue by rememberUpdatedState(hue)
    val fieldDescription = stringResource(R.string.brush_saturation_description)
    val hueDescription = stringResource(R.string.brush_hue_description)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(if (paper) R.string.paper_colour_title else R.string.tools_custom_color)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.brush_saturation_hint), fontSize = 12.sp)
            Canvas(Modifier.fillMaxWidth().height(170.dp)
                .semantics { contentDescription = fieldDescription }
                .pointerInput(Unit) { awaitEachGesture {
                    val down = awaitFirstDown()
                    fun choose(point: Offset) {
                        hue = currentHue
                        saturation = (point.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        brightness = 1f - (point.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        updateHex()
                    }
                    choose(down.position); down.consume()
                    do { val event = awaitPointerEvent(); val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        choose(change.position); change.consume()
                    } while (event.changes.any { it.id == down.id && it.pressed })
                } }) {
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f))))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val center = Offset(saturation * size.width, (1f - brightness) * size.height)
                drawCircle(Color.Black, 8.dp.toPx(), center, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, 8.dp.toPx(), center, style = Stroke(1.5f.dp.toPx()))
            }
            Text(stringResource(R.string.brush_hue), fontSize = 12.sp)
            Box(Modifier.fillMaxWidth().height(8.dp).background(Brush.horizontalGradient(
                listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), RoundedCornerShape(4.dp)))
            Slider(hue, { hue = it; updateHex() }, valueRange = 0f..360f,
                modifier = Modifier.semantics { contentDescription = hueDescription })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (paper) PaperSample(rgb() or 0xFF000000.toInt())
                else Box(Modifier.size(52.dp).background(Color(rgb()), RoundedCornerShape(12.dp)).border(1.dp, ChromeLine, RoundedCornerShape(12.dp)))
                OutlinedTextField(hex, { value ->
                    hex = value.removePrefix("#").take(6)
                    if (hex.matches(Regex("[0-9a-fA-F]{6}"))) {
                        val parsed = (0xFF000000.toInt() or hex.toInt(16))
                        val next = FloatArray(3); android.graphics.Color.colorToHSV(parsed, next)
                        hue = next[0]; saturation = next[1]; brightness = next[2]
                    }
                }, label = { Text(stringResource(R.string.brush_hex_color)) }, prefix = { Text("#") }, singleLine = true,
                    isError = !valid, modifier = Modifier.weight(1f))
            }
            if (onNamedApply != null) OutlinedTextField(name, { name = it.replace('\n', ' ').take(24) }, label = { Text(stringResource(R.string.paper_colour_name_optional)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("paper-colour-picker-name"))
            if (!valid) Text(stringResource(R.string.brush_hex_error), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            if (opacityKept) Text(stringResource(R.string.brush_opacity_kept), fontSize = 11.sp, color = ChromeMuted)
            if (onPickFromPage != null) OutlinedButton(onClick = onPickFromPage, modifier = Modifier.fillMaxWidth()) {
                InkSymbol(InkIcon.Eyedropper, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.tools_pick_from_page))
            }
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = { val argb = (initial and 0xFF000000.toInt()) or (rgb() and 0xFFFFFF); if (onNamedApply != null) onNamedApply(argb, name.trim()) else onApply(argb) }) { Text(stringResource(R.string.brush_use_color)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.tools_cancel)) } }, shape = RoundedCornerShape(24.dp))
}

/** A live sample of a paper colour: a small page in it with ruling and a stroke of the default ink, as they will read. */
@Composable
private fun PaperSample(argb: Int) {
    val stored = PagePaper.fromArgb(argb)
    val rule = Color(PagePaper.ruleColour(stored, true)); val ink = Color(PagePaper.inkOn(stored, 0xFF232927.toInt()))
    Canvas(Modifier.size(width = 52.dp, height = 68.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, ChromeLine, RoundedCornerShape(8.dp))) {
        drawRect(Color(argb))
        for (i in 1..4) drawLine(rule, Offset(size.width * .1f, size.height * (.18f + i * .17f)), Offset(size.width * .9f, size.height * (.18f + i * .17f)), 1.dp.toPx())
        val path = androidx.compose.ui.graphics.Path().apply { moveTo(size.width * .14f, size.height * .6f); cubicTo(size.width * .35f, size.height * .2f, size.width * .5f, size.height * .9f, size.width * .84f, size.height * .38f) }
        drawPath(path, ink, style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}
