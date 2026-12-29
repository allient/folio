package com.allient.folio.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The columns beside the name in the library's list; 0 leaves one out. A phone has none: its lines say it under the name. */
internal data class TableColumns(val date: Dp, val size: Dp, val kind: Dp)

internal fun tableColumns(width: Dp): TableColumns? = when {
    width < 560.dp -> null
    width < 720.dp -> TableColumns(116.dp, 0.dp, 104.dp)
    else -> TableColumns(150.dp, 120.dp, 120.dp)
}

/** What a line of the list shows beside the name. [open] is null for what cannot be unfolded. */
internal data class ListLine(
    val columns: TableColumns?, val date: String, val size: String, val kind: String,
    val depth: Int = 0, val open: Boolean? = null, val striped: Boolean = false, val foldLabel: String = "", val onFold: () -> Unit = {},
)

private val FoldWidth = 48.dp
private val MenuWidth = 48.dp

/** The names of the columns. A tap sorts by one; the arrow tells which one sorts now. */
@Composable
internal fun TableHeader(columns: TableColumns, sort: String?, onSort: (String) -> Unit, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth()) {
    val dated = if (sort == HomeSort.Created) HomeSort.Created else HomeSort.Edited
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(FoldWidth))
        ColumnName(sortName(HomeSort.Name), HomeSort.Name, sort, onSort, Modifier.weight(1f))
        ColumnName(sortName(dated), dated, sort, onSort, Modifier.width(columns.date))
        if (columns.size > 0.dp) ColumnName(stringResource(Res.string.library_column_size), null, sort, onSort, Modifier.width(columns.size))
        if (columns.kind > 0.dp) ColumnName(sortName(HomeSort.Type), HomeSort.Type, sort, onSort, Modifier.width(columns.kind))
        Spacer(Modifier.width(MenuWidth))
    }
    HorizontalDivider(color = HomeHairline)
}

@Composable
private fun ColumnName(name: String, id: String?, sort: String?, onSort: (String) -> Unit, modifier: Modifier) {
    val on = id != null && id == sort
    Row(modifier.height(48.dp).then(if (id == null) Modifier else Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onSort(id) }.testTag("column-$id").semantics { selected = on }),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f, fill = false), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) HomeInk else HomeMuted,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Names and types run from A down, dates from the newest.
        if (on) HomeSymbol(Symbol.ChevronDown, Modifier.padding(horizontal = 6.dp).size(12.dp).rotate(if (id == HomeSort.Name || id == HomeSort.Type) 180f else 0f))
    }
}

/** One line of the list, as in a file manager: an arrow that unfolds a folder in place, a small [thing], the name and its columns. */
@Composable
internal fun LibraryRow(
    line: ListLine, title: String, subtitle: String, menuLabel: String, onMenu: () -> Unit, modifier: Modifier,
    selected: Boolean?, marked: Boolean, subtitleColor: Color, star: Boolean, thing: @Composable (Modifier) -> Unit,
) {
    val style = LocalHomeStyle.current
    val ground = if (marked) style.soft else if (line.striped) FolioColors.Ink.copy(alpha = .045f) else Color.Transparent
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ground).heightIn(min = if (line.columns == null) 60.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
        // Deep folders stop stepping in, or a phone would have no room for the names.
        Spacer(Modifier.width((if (line.columns == null) 14.dp else 26.dp) * line.depth.coerceAtMost(6)))
        Box(Modifier.size(FoldWidth), contentAlignment = Alignment.Center) {
            if (line.open != null) {
                val turn by animateFloatAsState(if (line.open) 0f else -90f, label = "fold")
                Box(Modifier.fillMaxSize().clip(CircleShape).clickable(role = Role.Button, onClick = line.onFold).testTag("fold").semantics { contentDescription = line.foldLabel }, contentAlignment = Alignment.Center) {
                    HomeSymbol(Symbol.ChevronDown, Modifier.size(15.dp).rotate(turn))
                }
            }
        }
        thing(Modifier.size(width = 32.dp, height = 38.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (star) HomeSymbol(Symbol.Star, Modifier.padding(start = 8.dp).size(15.dp), folderFill = true)
            }
            if (line.columns == null) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        line.columns?.let { columns ->
            Fact(line.date, columns.date, subtitleColor)
            Fact(line.size, columns.size, HomeMuted)
            Fact(line.kind, columns.kind, HomeMuted)
        }
        if (selected != null) Box(Modifier.size(MenuWidth), contentAlignment = Alignment.Center) { SelectionMark(selected) }
        // Three dots, not the caret of the grid: here an arrow unfolds a folder.
        else Box(Modifier.size(MenuWidth).clip(CircleShape).clickable(role = Role.Button, onClick = onMenu).semantics { contentDescription = menuLabel }, contentAlignment = Alignment.Center) {
            HomeSymbol(Symbol.Dots, Modifier.size(18.dp), tint = HomeMuted)
        }
    }
}

@Composable
private fun Fact(text: String, width: Dp, color: Color) {
    if (width > 0.dp) Text(text, Modifier.width(width).padding(end = 10.dp), fontSize = 14.sp, lineHeight = 19.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
