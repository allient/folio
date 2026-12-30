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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlin.math.roundToInt
import java.util.Locale

/** Twelve hues in nine lightnesses under a row of greys: any of them in one tap. */
private val ColourGrid: List<List<Int>> = listOf(List(12) { Color.hsl(0f, 0f, 1f - it / 11f).toArgb() }) +
    listOf(.13f, .19f, .26f, .34f, .43f, .53f, .66f, .79f, .91f).map { light -> listOf(194f, 217f, 257f, 285f, 340f, 6f, 21f, 36f, 45f, 58f, 70f, 100f).map { Color.hsl(it, .86f, light).toArgb() } }

/** Any colour: from a grid, or from a field and a strip of hues (the choice is kept), or typed. With [opacity] the pen's own can be changed too; without it the alpha of [initial] is kept. */
@Composable
internal fun BrushColorPicker(initial: Int, onDismiss: () -> Unit, onApply: (Int) -> Unit, onPickFromPage: (() -> Unit)? = null, paper: Boolean = false, onNamedApply: ((Int, String) -> Unit)? = null, opacity: Boolean = false) {
    val preferences = LocalContext.current.let { context -> remember(context) { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) } }
    val hsv = remember(initial) { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    // Saved, so a rotation keeps the colour being chosen.
    var hue by rememberSaveable(initial) { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable(initial) { mutableFloatStateOf(hsv[1]) }
    var brightness by rememberSaveable(initial) { mutableFloatStateOf(hsv[2]) }
    var alpha by rememberSaveable(initial) { mutableFloatStateOf((initial ushr 24) / 255f) }
    var hex by rememberSaveable(initial) { mutableStateOf(String.format(Locale.US, "%06X", initial and 0xFFFFFF)) }
    var spectrum by rememberSaveable { mutableStateOf(preferences.getBoolean("colourSpectrum", false)) }
    // Only a picker that can name its colour (the paper colour menus) shows the field; saved, so a rotation keeps the typed name.
    var name by rememberSaveable(initial) { mutableStateOf("") }
    val valid = hex.matches(Regex("[0-9a-fA-F]{6}"))
    fun mixed() = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    fun updateHex() { hex = String.format(Locale.US, "%06X", mixed() and 0xFFFFFF) }
    val rgb = if (valid) hex.toInt(16) else mixed() and 0xFFFFFF
    fun take(colour: Int) {
        val next = FloatArray(3); android.graphics.Color.colorToHSV(colour, next)
        // A grey has no hue of its own: the strip stays where it was.
        if (next[1] > 0f) hue = next[0]
        saturation = next[1]; brightness = next[2]
    }
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.semantics { testTagsAsResourceId = true }, title = { Text(stringResource(if (paper) R.string.paper_colour_title else R.string.tools_custom_color), fontSize = 18.sp) }, text = {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().height(230.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (spectrum) {
                    ColourField(hue, saturation, brightness, Modifier.weight(1f)) { s, b -> saturation = s; brightness = b; updateHex() }
                    Strip(hue / 360f, stringResource(R.string.brush_hue_description), Modifier.width(44.dp).fillMaxHeight(), vertical = true, { hue = it * 360f; updateHex() }) { at ->
                        drawRoundRect(HueStrip, cornerRadius = CornerRadius(8.dp.toPx()))
                        val y = (1f - at) * (size.height - 10.dp.toPx())
                        drawRoundRect(Color.Black.copy(alpha = .45f), Offset(3.dp.toPx(), y), Size(size.width - 6.dp.toPx(), 10.dp.toPx()), CornerRadius(4.dp.toPx()))
                        drawRoundRect(Color.White, Offset(4.dp.toPx(), y + 1.dp.toPx()), Size(size.width - 8.dp.toPx(), 8.dp.toPx()), CornerRadius(3.dp.toPx()))
                    }
                } else ColourGridField(rgb) { colour -> take(colour); hex = String.format(Locale.US, "%06X", colour and 0xFFFFFF) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (paper) PaperSample(rgb or 0xFF000000.toInt())
                else Canvas(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, ChromeLine, RoundedCornerShape(12.dp))) { checks(); drawRect(Color(rgb).copy(alpha = if (opacity) alpha else 1f)) }
                OutlinedTextField(hex, { value ->
                    hex = value.removePrefix("#").take(6)
                    if (hex.matches(Regex("[0-9a-fA-F]{6}"))) take(0xFF000000.toInt() or hex.toInt(16))
                }, label = { Text(stringResource(R.string.brush_hex_color)) }, prefix = { Text("#") }, singleLine = true,
                    isError = !valid, modifier = Modifier.weight(1f))
            }
            if (!valid) Text(stringResource(R.string.brush_hex_error), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            if (opacity) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Strip((alpha - .1f) / .9f, stringResource(R.string.brush_opacity_description), Modifier.weight(1f).height(44.dp), vertical = false, { alpha = .1f + it * .9f }) { at ->
                    val high = 18.dp.toPx(); val top = (size.height - high) / 2; val ink = Color(rgb).copy(alpha = 1f)
                    clipPath(Path().apply { addRoundRect(RoundRect(0f, top, size.width, top + high, CornerRadius(high / 2))) }) { checks(); drawRect(Brush.horizontalGradient(listOf(ink.copy(alpha = .1f), ink))) }
                    val radius = 13.dp.toPx(); val centre = Offset(radius + at * (size.width - radius * 2), size.height / 2)
                    drawCircle(Color.Black.copy(alpha = .3f), radius + 1.dp.toPx(), centre); drawCircle(Color.White, radius, centre); drawCircle(ink, radius - 4.dp.toPx(), centre)
                }
                Text(stringResource(R.string.tools_percent, (alpha * 100).roundToInt()), Modifier.width(44.dp), fontSize = 13.sp, textAlign = TextAlign.End)
            }
            if (onNamedApply != null) OutlinedTextField(name, { name = it.replace('\n', ' ').take(24) }, label = { Text(stringResource(R.string.paper_colour_name_optional)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("paper-colour-picker-name"))
            Row(Modifier.align(Alignment.CenterHorizontally).background(FolioColors.Well, CircleShape).padding(3.dp).selectableGroup()) {
                for (fine in listOf(false, true)) {
                    val on = spectrum == fine
                    Box(Modifier.testTag(if (fine) "colour-spectrum" else "colour-grid").widthIn(min = 104.dp).height(42.dp).clip(CircleShape).background(if (on) FolioColors.Surface else Color.Transparent)
                        .selectable(on, role = Role.Tab) { spectrum = fine; preferences.edit().putBoolean("colourSpectrum", fine).apply() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(if (fine) R.string.brush_colour_spectrum else R.string.brush_colour_grid), fontSize = 14.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, color = ChromeInk)
                    }
                }
            }
            if (onPickFromPage != null) OutlinedButton(onClick = onPickFromPage, modifier = Modifier.fillMaxWidth()) {
                InkSymbol(InkIcon.Eyedropper, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.tools_pick_from_page))
            }
        }
    }, confirmButton = { TextButton(enabled = valid, onClick = {
        val argb = (if (opacity) (alpha * 255).roundToInt() shl 24 else initial and 0xFF000000.toInt()) or rgb
        if (onNamedApply != null) onNamedApply(argb, name.trim()) else onApply(argb)
    }) { Text(stringResource(R.string.brush_use_color)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.tools_cancel)) } }, shape = RoundedCornerShape(24.dp))
}

/** From red at the foot round to red at the top. */
private val HueStrip = Brush.verticalGradient(List(13) { Color.hsv((360f - it * 30f) % 360f, 1f, 1f) })

/** What shows through a colour that is not opaque. */
private fun DrawScope.checks() {
    val side = 6.dp.toPx()
    drawRect(FolioColors.Page)
    for (row in 0..(size.height / side).toInt()) for (column in 0..(size.width / side).toInt()) if ((row + column) % 2 == 0) drawRect(FolioColors.OnPage.copy(alpha = .14f), Offset(column * side, row * side), Size(side, side))
}

/** Where the finger or pen is, from the moment it lands until it lifts. */
private fun Modifier.follow(onAt: (Float, Float) -> Unit) = composed {
    val current by rememberUpdatedState(onAt)
    pointerInput(Unit) { awaitEachGesture {
        fun at(point: Offset) = current((point.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f), (point.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
        val down = awaitFirstDown()
        at(down.position); down.consume()
        do { val event = awaitPointerEvent(); val change = event.changes.firstOrNull { it.id == down.id } ?: break
            at(change.position); change.consume()
        } while (event.changes.any { it.id == down.id && it.pressed })
    } }
}

@Composable
private fun ColourGridField(rgb: Int, onPick: (Int) -> Unit) {
    val description = stringResource(R.string.brush_colour_grid)
    Canvas(Modifier.fillMaxSize().testTag("colour-cells").semantics { contentDescription = description }.clip(RoundedCornerShape(10.dp)).follow { x, y ->
        onPick(ColourGrid[(y * ColourGrid.size).toInt().coerceAtMost(ColourGrid.lastIndex)][(x * 12).toInt().coerceAtMost(11)])
    }) {
        val cell = Size(size.width / 12, size.height / ColourGrid.size)
        // A little larger than the cell, so no line of the background shows between two of them.
        ColourGrid.forEachIndexed { row, colours -> colours.forEachIndexed { column, colour -> drawRect(Color(colour), Offset(column * cell.width, row * cell.height), Size(cell.width + 1f, cell.height + 1f)) } }
        ColourGrid.forEachIndexed { row, colours -> colours.forEachIndexed { column, colour -> if (colour and 0xFFFFFF == rgb) {
            val at = Offset(column * cell.width, row * cell.height)
            drawRoundRect(Color.Black.copy(alpha = .5f), at, cell, CornerRadius(4.dp.toPx()), style = Stroke(4.5f.dp.toPx()))
            drawRoundRect(Color.White, at, cell, CornerRadius(4.dp.toPx()), style = Stroke(3.dp.toPx()))
        } } }
    }
}

/** Saturation across and brightness up, in one hue. */
@Composable
private fun ColourField(hue: Float, saturation: Float, brightness: Float, modifier: Modifier, onPick: (Float, Float) -> Unit) {
    val description = stringResource(R.string.brush_saturation_description)
    Canvas(modifier.fillMaxHeight().semantics { contentDescription = description }.clip(RoundedCornerShape(10.dp)).follow { x, y -> onPick(x, 1f - y) }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val center = Offset(saturation * size.width, (1f - brightness) * size.height)
        drawCircle(Color.Black.copy(alpha = .5f), 11.dp.toPx(), center, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 11.dp.toPx(), center, style = Stroke(2.5f.dp.toPx()))
    }
}

/** A slider drawn by [draw], which gets the place of [value], 0 to 1; a vertical one has 1 at the top. */
@Composable
private fun Strip(value: Float, label: String, modifier: Modifier, vertical: Boolean, onChange: (Float) -> Unit, draw: DrawScope.(Float) -> Unit) {
    val at = value.coerceIn(0f, 1f)
    Canvas(modifier.semantics {
        contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
        setProgress { onChange(it.coerceIn(0f, 1f)); true }
    }.follow { x, y -> onChange(if (vertical) 1f - y else x) }) { draw(at) }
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
