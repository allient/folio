package com.allient.folio

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit

/**
 * One-tap symbols for the text box editor, in sets by field ([SymbolSets]): the person's field first ([Professions]),
 * then the last set used. [onPick] puts the symbol at the caret. Symbols the device's fonts cannot draw are left out.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SymbolPicker(onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sets = remember { Professions.symbolSets(HomePreferencesStore.profession(context)) }
    val preferences = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    var set by rememberSaveable { mutableStateOf(preferences.getString(SYMBOL_SET, null)?.takeIf { it in sets } ?: sets.first()) }
    val symbols = remember(set) { drawable(SymbolSets.symbols(set)) }
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sets.forEach { id ->
                FilterChip(selected = id == set, onClick = { set = id; preferences.edit { putString(SYMBOL_SET, id) } },
                    label = { Text(symbolSetName(id), maxLines = 1) }, modifier = Modifier.heightIn(min = 48.dp).testTag("symbol-set-$id"))
            }
        }
        // As many columns as fit, every cell the same share of the width: the grid fills the dialog and sits centred,
        // with the last row keeping the cell size instead of stretching.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 6.dp
            val columns = ((maxWidth + gap) / (52.dp + gap)).toInt().coerceIn(3, 12)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
                symbols.chunked(columns).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEachIndexed { column, symbol ->
                            val index = rowIndex * columns + column
                            val description = stringResource(R.string.editor_insert_symbol, symbol)
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(FolioColors.Surface)
                                    .border(1.dp, ChromeLine, RoundedCornerShape(12.dp))
                                    .clickable(role = Role.Button) { onPick(symbol) }.semantics { contentDescription = description }.testTag("symbol-$index"),
                                contentAlignment = Alignment.Center,
                            ) { Text(symbol, fontSize = if (symbol.length > 3) 13.sp else if (symbol.length > 1) 18.sp else 22.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
                    }
                }
            }
        }
    }
}

private const val SYMBOL_SET = "symbolSet"

/** [symbols] without single characters the fonts cannot draw (musical symbols are missing on some phones). */
private fun drawable(symbols: List<String>): List<String> {
    val paint = Paint()
    return symbols.filter { it.codePointCount(0, it.length) > 1 || paint.hasGlyph(it) }
}

@Composable
private fun symbolSetName(id: String): String = stringResource(when (id) {
    SymbolSets.CLINICAL -> R.string.symbols_clinical
    SymbolSets.MATH -> R.string.symbols_math
    SymbolSets.CODE -> R.string.symbols_code
    SymbolSets.DESIGN -> R.string.symbols_design
    SymbolSets.ARCHITECTURE -> R.string.symbols_architecture
    SymbolSets.ELECTRICAL -> R.string.symbols_electrical
    SymbolSets.MUSIC -> R.string.symbols_music
    else -> R.string.symbols_arrows
})
