package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import java.util.Locale
import kotlin.math.roundToInt

/** Brush preset editor (type, variant, size, opacity, pressure, texture, colour); [onPickFromPage] null hides page picking. */
@Composable
internal fun BrushSettings(brush: BrushStyle, presets: List<BrushStyle>, onChange: (BrushStyle) -> Unit,
    onAdd: () -> Unit, onDelete: () -> Unit, onPickFromPage: (((Int) -> Unit) -> Unit)? = null,
    editHint: String = stringResource(R.string.brush_edit_hint_default)) {
    val widthPx = brush.width
    val label = brushLabel(brush)
    // "Paint brush" is the stored type id; only the text shown is translated.
    val paint = brush.name == "Paint brush"
    var moreOpen by remember { mutableStateOf(false) }
    var showColorPicker by remember(brush.presetId) { mutableStateOf(false) }
    val palette = listOf(0xFF252525, 0xFF555555, 0xFF888888, 0xFFBBBBBB, 0xFFFFFFFF, 0xFFB33E3E, 0xFF446C50, 0xFF345C91,
        0xFF7BB9B2, 0xFF9966A1, 0xFFB9916B, 0xFFEAC243, 0xFF344F41, 0xFF68537E, 0xFF76A9C0, 0xFFC48787)
    val context = LocalContext.current
    val myColours = remember(context) { InkColourStore(context) }
    /** Gives the brush [color], keeping its opacity; [own] also adds it after the palette. */
    fun choose(color: Int, own: Boolean) {
        if (own) myColours.add(color, palette.map { it.toInt() })
        onChange(brush.copy(color = (brush.color and 0xFF000000.toInt()) or (color and 0xFFFFFF)))
    }
    if (showColorPicker) BrushColorPicker(brush.color, { showColorPicker = false }, { color ->
        choose(color, own = true); showColorPicker = false
    }, onPickFromPage?.let { pick -> { showColorPicker = false; pick { choose(it, own = true) } } })
    val styles = BrushCatalog.forType(brush.name)
    val opacity = android.graphics.Color.alpha(brush.color) * 100 / 255
    val pressure = BrushCatalog.pressureResponsive(brush.name)
    val natural = NaturalMediaRenderer.supports(brush.name)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            brushes.filterNot { it.eraser }.chunked(6).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { type ->
                        val chosen = brush.name == type.name
                        val typeName = brushTypeLabel(type.name)
                        val typeDescription = stringResource(R.string.brush_type_description, typeName)
                        Column(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (chosen) FolioColors.AccentSoft else FolioColors.SurfaceRaised)
                            .border(if (chosen) 2.dp else 1.dp, if (chosen) FolioColors.SageStrong else ChromeLine, RoundedCornerShape(6.dp))
                            .selectable(selected = chosen, role = Role.RadioButton,
                                onClick = { onChange(BrushCatalog.switchTo(brush, BrushCatalog.default(type.name))) })
                            .semantics { contentDescription = typeDescription }.padding(horizontal = 1.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                             BrushGlyph(type.name, brush.color, Modifier.size(16.dp, 20.dp))
                             Text(typeName,fontSize = 8.sp, maxLines = 2, lineHeight = 9.sp, textAlign = TextAlign.Center)
                        }
                    }
                    repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (styles.size > 1) PenStyles(styles, brush.variant) { onChange(BrushCatalog.switchTo(brush, it)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BrushPreview(brush) }
            InkToolButton(InkIcon.Add, stringResource(R.string.brush_add), onAdd, buttonSize = 48.dp, tag = "Add brush preset")
        }
        val range = BrushCatalog.widthRange(brush.name)
        val step = BrushCatalog.widthStep(brush.name)
        fun setWidth(value: Float) = onChange(brush.copy(width = ((value / step).roundToInt() * step).coerceIn(range)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            InkToolButton(InkIcon.Previous, stringResource(R.string.brush_decrease_width), { setWidth(widthPx - step) }, Modifier.offset(x = (-10).dp), buttonSize = 44.dp, enabled = widthPx > range.start, tag = "Decrease brush width")
            VariableWidthSlider(widthPx.coerceIn(range), range.start, range.endInclusive, Modifier.weight(1f).height(44.dp)) { setWidth(it) }
            InkToolButton(InkIcon.Next, stringResource(R.string.brush_increase_width), { setWidth(widthPx + step) }, buttonSize = 44.dp, enabled = widthPx < range.endInclusive, tag = "Increase brush width")
            Text(stringResource(R.string.brush_px, widthPx), fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
        }
        palette.chunked(8).forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { value ->
                val ink = (value.toInt() and 0x00FFFFFF) or (brush.color and 0xFF000000.toInt())
                val inkDescription = stringResource(R.string.brush_ink_color, String.format(Locale.US, "#%06X", value and 0xFFFFFF))
                Box(Modifier.size(30.dp).clip(CircleShape).background(Color(value))
                    .border(if (brush.color == ink) 3.dp else 1.dp, if (brush.color == ink) ChromeInk else FolioColors.SwatchLine, CircleShape)
                    .clickable { onChange(brush.copy(color = ink)) }
                    .semantics { contentDescription = inkDescription })
            }
        } }
        val custom = stringResource(R.string.tools_custom_color); val fromPage = stringResource(R.string.tools_pick_from_page)
        MyInkColours(myColours, palette.map { it.toInt() }, brush.color, 8, listOfNotNull(
            { ColourButton(InkIcon.Add, custom, "my-colors-custom") { showColorPicker = true } },
            onPickFromPage?.let { pick -> { ColourButton(InkIcon.Eyedropper, fromPage, "my-colors-from-page") { pick { choose(it, own = true) } } } },
        )) { choose(it, own = false) }
        HorizontalDivider(color = ChromeLine)
        // Set once and left alone by most: closed, the row still says what they are.
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { moreOpen = !moreOpen }.testTag("pen-more"), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.brush_more), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (!moreOpen) Text(if (pressure) stringResource(R.string.brush_more_summary_pressure, opacity, (brush.sensitivity * 100).toInt()) else stringResource(R.string.brush_more_summary, opacity),
                    fontSize = 11.sp, lineHeight = 14.sp, color = ChromeMuted)
            }
            OpenMark(moreOpen)
        }
        if (moreOpen) {
            PenSlider(stringResource(R.string.brush_opacity), stringResource(R.string.tools_percent, opacity)) {
                LineSlider(android.graphics.Color.alpha(brush.color) / 255f, .1f..1f, stringResource(R.string.brush_opacity_description)) { onChange(brush.copy(color = (brush.color and 0x00FFFFFF) or ((it * 255).toInt() shl 24))) }
            }
            if (pressure) PenSlider(stringResource(R.string.brush_pressure_response), stringResource(R.string.tools_percent, (brush.sensitivity * 100).toInt())) {
                LineSlider(brush.sensitivity, 0f..1f, stringResource(R.string.brush_pressure_sensitivity, label)) { onChange(brush.copy(sensitivity = it)) }
            }
            if (natural) {
                val texture = (brush.texture * 100).toInt()
                Text(if (paint) stringResource(R.string.brush_dryness_value, texture) else stringResource(R.string.brush_grain_strength_value, texture), fontSize = 11.sp)
                LineSlider(brush.texture, 0f..1f, stringResource(R.string.brush_grain_strength)) { onChange(brush.copy(texture = it)) }
                Text(if (paint) stringResource(R.string.brush_coarseness_value, brush.grain) else stringResource(R.string.brush_grain_scale_value, brush.grain), fontSize = 11.sp)
                LineSlider(brush.grain, .4f..4f, stringResource(R.string.brush_grain_scale)) { onChange(brush.copy(grain = it)) }
            }
            if (BrushCatalog.angled(brush.name)) {
                val angle = brush.angle.toInt()
                Text(if (natural) stringResource(R.string.brush_texture_angle_value, angle) else stringResource(R.string.brush_nib_angle_value, angle), fontSize = 11.sp)
                LineSlider(brush.angle, -90f..90f, stringResource(R.string.brush_angle)) { onChange(brush.copy(angle = it)) }
            }
            Text(stringResource(if (pressure) R.string.brush_pressure_hint else R.string.brush_constant_width), fontSize = 11.sp, lineHeight = 14.sp, color = ChromeMuted)
            Text(stringResource(R.string.brush_sizes_note), fontSize = 11.sp, lineHeight = 14.sp, color = ChromeMuted)
            Text(stringResource(R.string.brush_edit_hint, editHint), fontSize = 11.sp, lineHeight = 14.sp, color = ChromeMuted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PenAction(InkIcon.Rotate, stringResource(R.string.brush_action_reset), stringResource(R.string.brush_reset), "Reset brush to preset defaults", Modifier.weight(1f)) { onChange(BrushCatalog.reset(brush)) }
                PenAction(InkIcon.Trash, stringResource(R.string.brush_action_delete), stringResource(R.string.brush_delete), "Delete brush preset", Modifier.weight(1f), presets.size > 1, onDelete)
            }
        }
    }
}

/** The ready-made styles of the chosen pen type, in one row that scrolls and starts at the one in use. */
@Composable
private fun PenStyles(styles: List<BrushStyle>, variant: String, onPick: (BrushStyle) -> Unit) {
    val list = rememberLazyListState(styles.indexOfFirst { it.variant == variant }.coerceAtLeast(0))
    LazyRow(Modifier.fillMaxWidth().horizontalFadeEdges(list, list.canScrollBackward || list.canScrollForward, fade = 18.dp).testTag("pen-styles"), state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(styles, key = { it.variant }) { style ->
            val name = brushLabel(style)
            val description = stringResource(R.string.brush_preset_description, name)
            val chosen = style.variant == variant
            FilterChip(chosen, { onPick(style) }, { Text(name, fontSize = 12.sp, maxLines = 1) }, Modifier.semantics { contentDescription = description }, shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(containerColor = FolioColors.SurfaceRaised, labelColor = ChromeInk, selectedContainerColor = FolioColors.AccentSoft, selectedLabelColor = ChromeInk),
                border = FilterChipDefaults.filterChipBorder(true, chosen, borderColor = ChromeLine, selectedBorderColor = FolioColors.SageStrong, selectedBorderWidth = 2.dp))
        }
    }
}

@Composable
private fun OpenMark(open: Boolean) = LucideGlyph(if (open) Lucide.ChevronUp else Lucide.ChevronDown, Modifier.size(18.dp), ChromeMuted)

/** A round button the size of a swatch that adds a colour to the person's own. */
@Composable
private fun ColourButton(icon: InkIcon, description: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.size(30.dp).testTag(tag).clip(CircleShape).border(1.dp, ChromeMuted, CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) { InkSymbol(icon, Modifier.size(16.dp)) }
}

@Composable
private fun PenSlider(name: String, value: String, slider: @Composable () -> Unit) = Column {
    Row { Text(name, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text(value, fontSize = 12.sp) }
    slider()
}

@Composable
private fun PenAction(icon: InkIcon, text: String, description: String, tag: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp).testTag("action-${stableControlSlug(tag)}").semantics { contentDescription = description }, enabled = enabled,
        shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
        InkSymbol(icon, Modifier.size(16.dp), if (enabled) ChromeInk else ChromeMuted); Spacer(Modifier.width(6.dp)); Text(text, fontSize = 12.sp, color = if (enabled) ChromeInk else ChromeMuted)
    }
}
