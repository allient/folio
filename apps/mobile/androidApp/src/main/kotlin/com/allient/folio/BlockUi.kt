package com.allient.folio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.focusRequester
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.util.UUID

/** Tables, sticky notes and emoji stickers. Geometry lives in InkBlock; see docs/tables-stickers-notes.md. */
internal data class TableDraft(
    val rows: Int = 3, val columns: Int = 3, val headerRow: Boolean = true, val headerColumn: Boolean = true,
    val borderWidth: Float = 3f, val borderColor: Int = 0xFF8E8E93.toInt(), val fill: Int = 0,
)

internal val TableBorderColors = listOf(0xFF1C1C1E.toInt(), 0xFF8E8E93.toInt(), 0xFFD32F2F.toInt(), 0xFF1976D2.toInt(), 0xFF2E7D32.toInt(), 0xFF7B1FA2.toInt())
internal val TableFillColors = listOf(0, 0xFFFFFFFF.toInt(), 0xFFFFF4C2.toInt(), 0xFFDDEBFF.toInt(), 0xFFDFF5E1.toInt(), 0xFFFFE1E1.toInt())
internal val StickyColors = listOf(0xFFFDDC8C.toInt(), 0xFFA8D8FF.toInt(), 0xFFFFA6D2.toInt(), 0xFFB6EBB0.toInt(), 0xFFD9C7FF.toInt(), 0xFFFFC9A0.toInt(),
    0xFF9FE3D9.toInt(), 0xFFE6E6E1.toInt())

internal fun equalFractions(count: Int) = List(count.coerceAtLeast(1)) { 1f / count.coerceAtLeast(1) }

/** Grow or shrink a list of fractions (summing to 1) to [count], keeping existing proportions. */
internal fun resizeFractions(old: List<Float>, count: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }
    val target = count.coerceIn(1, 20)
    if (target == current.size) return current
    return if (target > current.size) {
        val added = target - current.size
        current.map { it * (target - added) / target } + List(added) { 1f / target }
    } else current.take(target).let { kept -> val sum = kept.sum().coerceAtLeast(.001f); kept.map { it / sum } }
}

internal fun newTable(draft: TableDraft, x: Float, y: Float, width: Float, height: Float, layerId: String) = InkBlock(
    kind = InkBlock.Table, x = x, y = y, width = width, height = height, layerId = layerId, fill = draft.fill,
    rows = equalFractions(draft.rows), columns = equalFractions(draft.columns), headerRow = draft.headerRow, headerColumn = draft.headerColumn,
    borderWidth = draft.borderWidth, borderColor = draft.borderColor,
)

internal fun newSticky(x: Float, y: Float, width: Float, height: Float, layerId: String, color: Int = StickyColors.first()) =
    InkBlock(kind = InkBlock.Sticky, x = x, y = y, width = width, height = height, layerId = layerId, fill = color, textSize = 12f)

/** Render an emoji to a transparent PNG inside the notebook media folder so it behaves like any inserted image. */
internal fun renderStickerFile(context: Context, emoji: String): File {
    val size = 512
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * .78f; textAlign = Paint.Align.CENTER }
    canvas.drawText(emoji, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
    val media = File(context.filesDir, "media").apply { mkdirs() }
    return File(media, "sticker-${UUID.randomUUID()}.png").also { file ->
        try { file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } } catch (error: Throwable) { file.delete(); throw error } finally { bitmap.recycle() }
    }
}

internal val StickerCategories: List<Pair<String, List<String>>> = listOf(
    "😀" to "😀😃😄😁😆😅😂🤣😊😇🙂😉😍🥰😘😋😎🤓🤔😴🥳😭😡🤯😱🤗🙄😬🤩".chunkedEmoji(),
    "🐶" to "🐶🐱🐭🐹🐰🦊🐻🐼🐨🐯🦁🐮🐷🐸🐵🐔🐧🐦🦉🦄🐝🦋🐢🐙🐬🐳🦒🐾".chunkedEmoji(),
    "🍎" to "🍎🍊🍋🍌🍉🍇🍓🍒🥑🍕🍔🍟🌮🍣🍦🍩🍪🎂☕🍵🥤🍷".chunkedEmoji(),
    "📚" to "📚📖✏️🖊️📝📎📌✂️📏🧮💡🔬🔭🧪🎒🎓🏆🥇⏰📅💻📱🎧🎨🎸🎯".chunkedEmoji(),
    "⭐" to "⭐🌟✨💫🔥💥💯✅❌❗❓💬💭🚀🌈☀️🌙⚡❄️🌸🌻🍀❤️🧡💛💚💙💜🖤👍👏🙌".chunkedEmoji(),
)

/** Splits a string of emoji into grapheme-ish units (a base character plus any variation selectors). */
private fun String.chunkedEmoji(): List<String> {
    val result = mutableListOf<String>(); var i = 0
    while (i < length) {
        var end = i + Character.charCount(codePointAt(i))
        while (end < length && (codePointAt(end) == 0xFE0F || codePointAt(end) == 0x200D)) end += Character.charCount(codePointAt(end))
        result += substring(i, end); i = end
    }
    return result
}


// --- Table structure: insert/delete rows and columns, merge cells. Merges are [firstRow, firstColumn, lastRow, lastColumn]. ---
private fun insertFraction(old: List<Float>, index: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }; val n = current.size + 1
    return current.map { it * (n - 1) / n }.toMutableList().also { it.add(index.coerceIn(0, current.size), 1f / n) }
}
private fun deleteFraction(old: List<Float>, index: Int): List<Float> {
    val current = old.ifEmpty { listOf(1f) }
    if (current.size <= 1) return current
    return current.filterIndexed { i, _ -> i != index }.let { kept -> val sum = kept.sum().coerceAtLeast(.001f); kept.map { it / sum } }
}
private fun List<List<Int>>.cleaned() = filter { (r0, c0, r1, c1) -> r1 > r0 || c1 > c0 }

/** Insert a row so it becomes row [index] (0 = above the first row, rows.size = after the last). */
internal fun InkBlock.insertRow(index: Int): InkBlock = copy(rows = insertFraction(rows, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index <= r0 -> listOf(r0 + 1, c0, r1 + 1, c1); index <= r1 -> listOf(r0, c0, r1 + 1, c1); else -> listOf(r0, c0, r1, c1) } })
internal fun InkBlock.insertColumn(index: Int): InkBlock = copy(columns = insertFraction(columns, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index <= c0 -> listOf(r0, c0 + 1, r1, c1 + 1); index <= c1 -> listOf(r0, c0, r1, c1 + 1); else -> listOf(r0, c0, r1, c1) } })
internal fun InkBlock.deleteRow(index: Int): InkBlock = if (rows.size <= 1) this else copy(rows = deleteFraction(rows, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index < r0 -> listOf(r0 - 1, c0, r1 - 1, c1); index <= r1 -> listOf(r0, c0, r1 - 1, c1); else -> listOf(r0, c0, r1, c1) } }.filter { it[2] >= it[0] }.cleaned())
internal fun InkBlock.deleteColumn(index: Int): InkBlock = if (columns.size <= 1) this else copy(columns = deleteFraction(columns, index), merges = merges.map { (r0, c0, r1, c1) ->
    when { index < c0 -> listOf(r0, c0 - 1, r1, c1 - 1); index <= c1 -> listOf(r0, c0, r1, c1 - 1); else -> listOf(r0, c0, r1, c1) } }.filter { it[3] >= it[1] }.cleaned())

/** Grow a cell range until it no longer cuts through a merged range. */
internal fun InkBlock.expandToMerges(range: List<Int>): List<Int> {
    var r0 = minOf(range[0], range[2]); var c0 = minOf(range[1], range[3]); var r1 = maxOf(range[0], range[2]); var c1 = maxOf(range[1], range[3])
    var changed = true
    while (changed) {
        changed = false
        for ((mr0, mc0, mr1, mc1) in merges) if (mr0 <= r1 && mr1 >= r0 && mc0 <= c1 && mc1 >= c0 && (mr0 < r0 || mr1 > r1 || mc0 < c0 || mc1 > c1)) {
            r0 = minOf(r0, mr0); r1 = maxOf(r1, mr1); c0 = minOf(c0, mc0); c1 = maxOf(c1, mc1); changed = true
        }
    }
    return listOf(r0, c0, r1, c1)
}
internal fun InkBlock.mergeRange(range: List<Int>): InkBlock {
    val area = expandToMerges(range)
    if (area[2] == area[0] && area[3] == area[1]) return this
    val kept = merges.filterNot { (r0, c0, r1, c1) -> r0 >= area[0] && r1 <= area[2] && c0 >= area[1] && c1 <= area[3] }
    return copy(merges = kept + listOf(area))
}
internal fun InkBlock.mergeContaining(row: Int, column: Int): List<Int>? = merges.firstOrNull { (r0, c0, r1, c1) -> row in r0..r1 && column in c0..c1 }
internal fun InkBlock.unmerge(row: Int, column: Int): InkBlock = copy(merges = merges.filterNot { it == mergeContaining(row, column) })

/** The cell under a page-normalised point, or null outside the table. */
internal fun InkBlock.cellAt(x: Float, y: Float): Pair<Int, Int>? {
    if (x < this.x || x > this.x + width || y < this.y || y > this.y + height) return null
    fun index(fractions: List<Float>, position: Float): Int {
        val list = fractions.ifEmpty { listOf(1f) }; val sum = list.sum().coerceAtLeast(.001f); var edge = 0f
        list.forEachIndexed { i, f -> edge += f / sum; if (position <= edge + 1e-4f) return i }
        return list.lastIndex
    }
    return index(rows, (y - this.y) / height) to index(columns, (x - this.x) / width)
}

@Composable
private fun ColorDot(color: Int, selected: Boolean, label: String, diameter: Int = 28, onClick: () -> Unit) {
    Box(Modifier.size(diameter.dp).clip(CircleShape).background(if (color == 0) Color.White else Color(color))
        .border(if (selected) 3.dp else 1.5.dp, if (selected) Color(0xFF1976D2) else Color(0xFF9A9AA0), CircleShape)
        .clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (color == 0) Canvas(Modifier.fillMaxSize()) { drawLine(Color(0xFFD32F2F), Offset(size.width * .2f, size.height * .8f), Offset(size.width * .8f, size.height * .2f), 3f, StrokeCap.Round) }
    }
}

@Composable
internal fun ColorMenuDot(color: Int, label: String, options: List<Int>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ColorDot(color, false, label) { open = true }
        DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option -> ColorDot(option, option == color, stringResource(R.string.block_color_option, label, option.toUInt().toString(16))) { onPick(option); open = false } }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, fewer: String, more: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        FilledTonalIconButton({ onChange((value - 1).coerceIn(range)) }, Modifier.size(36.dp).semantics { contentDescription = fewer }) { Text("−", fontSize = 18.sp) }
        Text("$value", Modifier.width(44.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton({ onChange((value + 1).coerceIn(range)) }, Modifier.size(36.dp).semantics { contentDescription = more }) { Text("+", fontSize = 18.sp) }
    }
}

@Composable
internal fun TableSheet(draft: TableDraft, onDraft: (TableDraft) -> Unit, onInsert: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFF4F4F6)).testTag("table-preview")) {
            val block = newTable(draft, 0f, 0f, 1f, 1f, "ink")
            val inset = 14.dp.toPx(); val w = size.width - inset * 2; val h = size.height - inset * 2
            val xs = block.columns.runningFold(0f) { a, f -> a + f }; val ys = block.rows.runningFold(0f) { a, f -> a + f }
            val header = Color(block.headerFill)
            if (block.fill != 0) drawRect(Color(block.fill), Offset(inset, inset), androidx.compose.ui.geometry.Size(w, h))
            if (block.headerRow) drawRect(header, Offset(inset, inset), androidx.compose.ui.geometry.Size(w, h * ys[1]))
            if (block.headerColumn) drawRect(header, Offset(inset, inset), androidx.compose.ui.geometry.Size(w * xs[1], h))
            val stroke = (block.borderWidth * .7f).dp.toPx().coerceAtLeast(1f); val line = Color(block.borderColor)
            ys.forEach { drawLine(line, Offset(inset, inset + h * it), Offset(inset + w, inset + h * it), stroke) }
            xs.forEach { drawLine(line, Offset(inset + w * it, inset), Offset(inset + w * it, inset + h), stroke) }
        }
        ToolToggle(stringResource(R.string.block_header_column), stringResource(R.string.block_header_column_hint), draft.headerColumn) { onDraft(draft.copy(headerColumn = it)) }
        ToolToggle(stringResource(R.string.block_header_row), stringResource(R.string.block_header_row_hint), draft.headerRow) { onDraft(draft.copy(headerRow = it)) }
        Stepper(stringResource(R.string.block_columns), stringResource(R.string.block_fewer_columns), stringResource(R.string.block_more_columns), draft.columns, 1..12) { onDraft(draft.copy(columns = it)) }
        Stepper(stringResource(R.string.block_rows), stringResource(R.string.block_fewer_rows), stringResource(R.string.block_more_rows), draft.rows, 1..20) { onDraft(draft.copy(rows = it)) }
        HorizontalDivider()
        val borderWidth = stringResource(R.string.block_border_width)
        val borderColor = stringResource(R.string.block_border_color)
        val fillColor = stringResource(R.string.block_fill_color)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(borderWidth, Modifier.weight(1f), fontSize = 14.sp); Text("${draft.borderWidth.toInt()}", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Slider(draft.borderWidth, { onDraft(draft.copy(borderWidth = it.toInt().toFloat())) }, valueRange = 0f..8f, steps = 7, modifier = Modifier.semantics { contentDescription = borderWidth })
        Row(verticalAlignment = Alignment.CenterVertically) { Text(borderColor, Modifier.weight(1f), fontSize = 14.sp); ColorMenuDot(draft.borderColor, borderColor, TableBorderColors) { onDraft(draft.copy(borderColor = it)) } }
        Row(verticalAlignment = Alignment.CenterVertically) { Text(fillColor, Modifier.weight(1f), fontSize = 14.sp); ColorMenuDot(draft.fill, fillColor, TableFillColors) { onDraft(draft.copy(fill = it)) } }
        Button(onInsert, Modifier.fillMaxWidth().testTag("insert-table"), shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.block_insert_table)) }
    }
}

@Composable
internal fun StickerSheet(onPick: (String) -> Unit) {
    var category by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StickerCategories.forEachIndexed { index, (icon, _) ->
                val categoryDescription = stringResource(R.string.block_sticker_category, index + 1)
                Surface(onClick = { category = index }, shape = RoundedCornerShape(20.dp), color = if (category == index) Color(0xFFE5EFEC) else Color.White,
                    border = BorderStroke(if (category == index) 2.dp else 1.dp, if (category == index) Color(0xFF357568) else Color(0xFFCCCCCC)),
                    modifier = Modifier.semantics { contentDescription = categoryDescription }) { Text(icon, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontSize = 24.sp) }
            }
        }
        StickerCategories[category].second.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { emoji -> val stickerDescription = stringResource(R.string.block_sticker, emoji)
                    Box(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick(emoji) }.semantics { contentDescription = stickerDescription }, contentAlignment = Alignment.Center) { Text(emoji, fontSize = 30.sp) } }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ToolChip(label: String, selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(16.dp), color = if (selected) Color(0xFFDCEBFF) else Color(0xFFF2F2F5),
        border = BorderStroke(1.dp, if (selected) Color(0xFF1976D2) else Color.Transparent)) {
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 12.sp, color = if (enabled) Color(0xFF222226) else Color(0xFFAAAAAA))
    }
}

/** Rows, columns, headers and merges, opened from the table's selection bar. Selected cells come first. */
@Composable
internal fun TableStructureControls(block: InkBlock, cells: List<Int>?, onChange: (InkBlock) -> Unit, onCells: (List<Int>?) -> Unit) {
    if (cells != null && cells.size == 4) {
        val first = cells[0]; val last = cells[2]; val left = cells[1]; val right = cells[3]
        Text(stringResource(R.string.block_selected_cells), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFF666670))
        // Pairs read as one decision each: where to add, what to delete, merge or split. The flag marks destructive actions.
        val actions: List<TableAction> = listOf(
            TableAction(R.string.block_row_above, true) { onChange(block.insertRow(first)); onCells(listOf(first + 1, left, first + 1, right)) },
            TableAction(R.string.block_row_below, true) { onChange(block.insertRow(last + 1)); onCells(null) },
            TableAction(R.string.block_column_left, true) { onChange(block.insertColumn(left)); onCells(listOf(first, left + 1, last, left + 1)) },
            TableAction(R.string.block_column_right, true) { onChange(block.insertColumn(right + 1)); onCells(null) },
            TableAction(R.string.block_delete_row, block.rows.size > 1, destructive = true) { var next = block; for (r in last downTo first) next = next.deleteRow(r); onChange(next); onCells(null) },
            TableAction(R.string.block_delete_column, block.columns.size > 1, destructive = true) { var next = block; for (c in right downTo left) next = next.deleteColumn(c); onChange(next); onCells(null) },
            TableAction(R.string.block_merge_cells, !(first == last && left == right)) { onChange(block.mergeRange(cells)); onCells(block.expandToMerges(cells)) },
            TableAction(R.string.block_unmerge, block.mergeContaining(first, left) != null) { onChange(block.unmerge(first, left)) },
        )
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.chunked(2).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { action ->
                    OutlinedButton(action.run, Modifier.weight(1f), enabled = action.enabled, shape = RoundedCornerShape(12.dp),
                        colors = if (action.destructive) ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFB3261E)) else ButtonDefaults.outlinedButtonColors()) {
                        Text(stringResource(action.label), fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            } }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Color(0xFFE4E4E8))
    } else Text(stringResource(R.string.block_table_tip),
        fontSize = 12.sp, color = Color(0xFF666670), modifier = Modifier.padding(bottom = 8.dp))
    TableStepper(stringResource(R.string.block_rows), stringResource(R.string.block_fewer_rows), stringResource(R.string.block_more_rows),
        block.rows.size.coerceAtLeast(1), { onChange(block.copy(rows = resizeFractions(block.rows, it))) })
    TableStepper(stringResource(R.string.block_columns), stringResource(R.string.block_fewer_columns), stringResource(R.string.block_more_columns),
        block.columns.size.coerceAtLeast(1), { onChange(block.copy(columns = resizeFractions(block.columns, it))) })
    OutlinedButton({ onChange(block.copy(rows = equalFractions(block.rows.size), columns = equalFractions(block.columns.size))) },
        Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.block_equalize)) }
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color(0xFFE4E4E8))
    ToolToggle(stringResource(R.string.block_header_row), stringResource(R.string.block_header_row_hint), block.headerRow) { onChange(block.copy(headerRow = it)) }
    Spacer(Modifier.height(8.dp))
    ToolToggle(stringResource(R.string.block_header_column), stringResource(R.string.block_header_column_hint), block.headerColumn) { onChange(block.copy(headerColumn = it)) }
}

private class TableAction(@StringRes val label: Int, val enabled: Boolean, val destructive: Boolean = false, val run: () -> Unit)

/** A labelled − count + control. */
@Composable
private fun TableStepper(label: String, fewer: String, more: String, value: Int, onValue: (Int) -> Unit, min: Int = 1, max: Int = 40) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFF2F2F4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ onValue(value - 1) }, enabled = value > min, modifier = Modifier.semantics { contentDescription = fewer }) { Text("−", fontSize = 20.sp) }
                Text("$value", Modifier.widthIn(min = 32.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextButton({ onValue(value + 1) }, enabled = value < max, modifier = Modifier.semantics { contentDescription = more }) { Text("+", fontSize = 20.sp) }
            }
        }
    }
}

/** Border and fill, opened from the table's selection bar. */
@Composable
internal fun TableStyleControls(block: InkBlock, onChange: (InkBlock) -> Unit) {
    val borderColor = stringResource(R.string.block_border_color)
    val fillColor = stringResource(R.string.block_fill_color)
    TableStepper(stringResource(R.string.block_border_width), stringResource(R.string.block_thinner_border), stringResource(R.string.block_thicker_border),
        block.borderWidth.toInt(), { onChange(block.copy(borderWidth = it.toFloat())) }, min = 0, max = 8)
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(borderColor, Modifier.weight(1f), fontSize = 14.sp); ColorMenuDot(block.borderColor, borderColor, TableBorderColors) { onChange(block.copy(borderColor = it)) } }
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(fillColor, Modifier.weight(1f), fontSize = 14.sp); ColorMenuDot(block.fill, fillColor, TableFillColors) { onChange(block.copy(fill = it)) } }
}

/**
 * Everything about a sticky note in one panel (issue #12): the note itself, editable, drawn with its own colour, ink and
 * size so it is also the preview; then note colour, text size (any size from 6 to 96, or a quick size) and text colour.
 * Styles apply at once; the text is handed to [onText] when the panel closes, so typing makes one change, not one per key.
 */
@Composable
internal fun StickyNoteEditor(block: InkBlock, onChange: (InkBlock) -> Unit, onDone: () -> Unit,
                               pagePosition: Pair<Int, Int>? = null, onMovePage: (Int) -> Unit = {}, onText: (id: String, text: String) -> Unit) {
    var text by remember(block.id) { mutableStateOf(block.text) }
    val latestText by rememberUpdatedState(text)
    val latestOnText by rememberUpdatedState(onText)
    DisposableEffect(block.id) { val id = block.id; onDispose { latestOnText(id, latestText) } }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(block.id) { if (block.text.isEmpty()) focus.requestFocus() }
    val ink = Color(if (block.textColor == 0) StickyInk else block.textColor)
    val paper = Color(if (block.fill == 0) StickyColors.first() else block.fill)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        androidx.compose.foundation.text.BasicTextField(text, { text = it },
            Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 220.dp).focusRequester(focus).testTag("sticky-text"),
            textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = (block.textSize * .9f).coerceIn(8f, 34f).sp,
                lineHeight = (block.textSize * 1.15f).coerceIn(10f, 40f).sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(ink),
            decorationBox = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 110.dp).clip(RoundedCornerShape(4.dp, 4.dp, 20.dp, 4.dp)).background(paper)
                    .padding(horizontal = 16.dp, vertical = 14.dp)) {
                    if (text.isEmpty()) Text(stringResource(R.string.block_write_note), color = ink.copy(alpha = .45f), fontSize = 16.sp)
                    field()
                }
            })
        Text(stringResource(R.string.block_note_paper), fontSize = 13.sp, color = ChromeMuted)
        // Both colour rows hold eight swatches spread edge to edge, so neither ends in a gap.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StickyColors.forEach { color -> ColorDot(color, (if (block.fill == 0) StickyColors.first() else block.fill) == color,
                stringResource(R.string.block_note_color, color.toUInt().toString(16)), diameter = 36) { onChange(block.copy(fill = color)) } }
        }
        // Any size from 6 to 96 with − / +; the row below holds quick sizes.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.block_text_size), Modifier.weight(1f), fontSize = 13.sp, color = ChromeMuted)
            SizeStep("−", stringResource(R.string.block_text_smaller), block.textSize > 6f) { onChange(block.copy(textSize = (block.textSize.roundToInt() - 1f).coerceAtLeast(6f))) }
            Text("${block.textSize.roundToInt()}", Modifier.width(40.dp), fontSize = 15.sp, color = ChromeInk, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            SizeStep("+", stringResource(R.string.block_text_larger), block.textSize < 96f) { onChange(block.copy(textSize = (block.textSize.roundToInt() + 1f).coerceAtMost(96f))) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StickyTextSizes.forEach { size ->
                val chosen = block.textSize.roundToInt() == size
                val sizeLabel = stringResource(R.string.block_text_size_value, size)
                Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (chosen) Color(0xFFE3F0EB) else Color.White)
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) Color(0xFF287463) else ChromeLine, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { onChange(block.copy(textSize = size.toFloat())) }
                    .semantics { contentDescription = sizeLabel; selected = chosen },
                    contentAlignment = Alignment.Center) {
                    Text("Aa", fontSize = (10 + size / 3).sp, color = if (chosen) Color(0xFF1E5A4C) else ChromeInk)
                }
            }
        }
        Text(stringResource(R.string.block_text_color), fontSize = 13.sp, color = ChromeMuted)
        var picking by remember { mutableStateOf(false) }
        val current = if (block.textColor == 0) StickyInk else block.textColor
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            StickyInks.forEach { color ->
                ColorDot(color, current == color, stringResource(R.string.block_text_color_named, color.toUInt().toString(16)), diameter = 36) {
                    onChange(block.copy(textColor = if (color == StickyInk) 0 else color))
                }
            }
            // Any other colour: a rainbow ring, filled with that colour once one is chosen.
            val custom = current !in StickyInks
            val customLabel = stringResource(R.string.block_text_custom_color)
            Box(Modifier.size(36.dp).clip(CircleShape)
                .background(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFFE53935), Color(0xFFFDD835), Color(0xFF43A047), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFE53935))))
                .clickable(role = Role.Button) { picking = true }.semantics { contentDescription = customLabel; selected = custom },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(if (custom) 26.dp else 22.dp).clip(CircleShape).background(if (custom) Color(current) else Color.White), contentAlignment = Alignment.Center) {
                    if (!custom) Text("+", fontSize = 16.sp, color = ChromeInk)
                }
            }
        }
        if (picking) BrushColorPicker(current, onDismiss = { picking = false }, onApply = { color ->
            picking = false
            val opaque = color or 0xFF000000.toInt()
            onChange(block.copy(textColor = if (opaque == StickyInk) 0 else opaque))
        })
        // Move the note (with what is written on it) one page back or forward; the text typed here goes with it.
        pagePosition?.let { (index, count) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.block_move_note), fontSize = 13.sp, color = ChromeMuted)
                    Text(stringResource(R.string.block_note_page, index + 1, count), fontSize = 14.sp, color = ChromeInk)
                }
                OutlinedButton(enabled = index > 0, onClick = { latestOnText(block.id, text); onMovePage(-1) }) { Text("‹ " + stringResource(R.string.block_move_previous)) }
                OutlinedButton(enabled = index < count - 1, onClick = { latestOnText(block.id, text); onMovePage(1) }) { Text(stringResource(R.string.block_move_next) + " ›") }
            }
        }
        // Save keeps the text and closes the panel (closing it any other way keeps the text too).
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = { latestOnText(block.id, text); onDone() }, modifier = Modifier.testTag("sticky-save"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF287463), contentColor = Color.White)) {
                Text(stringResource(R.string.tools_save))
            }
        }
    }
}

/** Note text sizes (in the note's 600-unit page width), small to large. */
private val StickyTextSizes = listOf(10, 12, 16, 22, 30)

@Composable
private fun SizeStep(symbol: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White).border(1.dp, ChromeLine, CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(symbol, fontSize = 18.sp, color = if (enabled) ChromeInk else Color(0xFFC4C4C4))
    }
}
/** The default dark ink of note text, and the inks a note can use; all stay readable on every note colour. */
internal val StickyInk = 0xFF3A3326.toInt()
private val StickyInks = listOf(StickyInk, 0xFF000000.toInt(), 0xFF6B6B6B.toInt(), 0xFF1F4E8C.toInt(), 0xFF287463.toInt(), 0xFFA6392B.toInt(), 0xFF6A3E8E.toInt())

