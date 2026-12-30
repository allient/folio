package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus

/** Highlight and underline colours (name resource to value); the first four are the original palette, so saved marks keep their swatch. */
internal val ReaderMarkColors = listOf(
    R.string.reader_color_yellow to 0xFFFFD85A.toInt(), R.string.reader_color_orange to 0xFFFFB870.toInt(),
    R.string.reader_color_coral to 0xFFFF9C94.toInt(), R.string.reader_color_pink to 0xFFF0A6BD.toInt(),
    R.string.reader_color_purple to 0xFFC9AEF2.toInt(), R.string.reader_color_blue to 0xFF8FC7F4.toInt(),
    R.string.reader_color_cyan to 0xFF86DDE6.toInt(), R.string.reader_color_green to 0xFF93D9AF.toInt(),
    R.string.reader_color_lime to 0xFFD5E88A.toInt(), R.string.reader_color_sand to 0xFFE8D5A3.toInt(),
    R.string.reader_color_gray to 0xFFC9CED6.toInt(),
)

/** Lines, and colours words stand on or are hidden by, are strong: a pale one is hard to see on paper. */
private val DeepMarkColors = listOf(
    R.string.reader_color_ink to 0xFF1E2B28.toInt(), R.string.reader_color_gray to 0xFF3E4A47.toInt(),
    R.string.reader_color_deep_green to 0xFF2F7A68.toInt(), R.string.reader_color_deep_blue to 0xFF3B78C2.toInt(),
    R.string.reader_color_deep_purple to 0xFF6B4FA0.toInt(), R.string.reader_color_red to 0xFFD9534A.toInt(),
    R.string.reader_color_brown to 0xFF7A5A3A.toInt(), R.string.reader_color_orange to 0xFFFFB870.toInt(),
)

/** Swatch grid plus a "+" swatch that opens the full colour picker. A colour outside the palette shows as its own selected swatch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderColors(selected: Int, modifier: Modifier = Modifier, swatch: Int = 40, deep: Boolean = false, onSelect: (Int) -> Unit) {
    val palette = if (deep) DeepMarkColors else ReaderMarkColors
    var picker by remember { mutableStateOf(false) }
    val custom = selected.takeIf { value -> palette.none { it.second == value } }
    val ink = MaterialTheme.colorScheme.onSurface
    @Composable fun dot(name: Int, color: Int) {
        val chosen = selected == color
        val label = stringResource(name)
        val description = stringResource(R.string.reader_swatch_description, label)
        val selectLabel = stringResource(R.string.reader_swatch_select, label)
        Box(Modifier.size(swatch.dp).semantics { contentDescription = description; this.selected = chosen }
            .clip(CircleShape).background(Color(color)).border(if (chosen) 2.dp else 1.dp, if (chosen) ink else ink.copy(alpha = .18f), CircleShape)
            .clickable(onClickLabel = selectLabel, role = Role.Button) { onSelect(color) },
            contentAlignment = Alignment.Center) { if (chosen) InkSymbol(InkIcon.Saved, Modifier.size((swatch * .5f).dp), Color(wordsOn(color))) }
    }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        palette.forEach { (label, color) -> dot(label, color) }
        custom?.let { dot(R.string.reader_color_custom, it) }
        val customColor = stringResource(R.string.reader_custom_color)
        val pickCustom = stringResource(R.string.reader_pick_custom_color)
        Box(Modifier.size(swatch.dp).testTag("reader-color-custom").semantics { contentDescription = customColor }.clip(CircleShape)
            .background(Brush.sweepGradient(FolioColors.ColourWheel))
            .border(1.dp, ink.copy(alpha = .18f), CircleShape).clickable(onClickLabel = pickCustom, role = Role.Button) { picker = true },
            contentAlignment = Alignment.Center) {
            Box(Modifier.size((swatch * .5f).dp).clip(CircleShape).background(FolioColors.Page), contentAlignment = Alignment.Center) {
                LucideGlyph(Lucide.Plus, Modifier.size((swatch * .36f).dp), FolioColors.OnPage)
            }
        }
    }
    if (picker) BrushColorPicker(selected, onDismiss = { picker = false }, onApply = { value -> picker = false; onSelect(value or 0xFF000000.toInt()) })
}
