package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioColors
import com.allient.folio.InkColours
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The colours a person made for folders and covers (0xRRGGBB, oldest first), how to keep a changed list, and the host's picker for a new one. */
class CoverColourBook(val own: List<Int> = emptyList(), val picker: ColourPicker? = null, val change: (List<Int>) -> Unit = {})

/**
 * The colours of a folder or a notebook's cover: Folio's own ([BookCloth.palette]), then **My colors**. Every swatch is painted
 * in the very colour the folder or spine gets. [chosen] and what [onChosen] gets are stored values: a folder colour id or
 * "#RRGGBB"; with [automatic] the first choice is "", shown in that colour. Tags are "[tag]-<value>".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverColours(tag: String, chosen: String, book: CoverColourBook, modifier: Modifier = Modifier, automatic: Color? = null, onChosen: (String) -> Unit) = Column(modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val own = book.own.map(BookCloth::hex).filter { it !in BookCloth.palette }
    // A colour made on another device, or taken off the list, is still the one in use. A drawn cover or a picture is no colour.
    val stray = chosen.takeIf { BookCloth.stored(it).isNotEmpty() && it !in BookCloth.palette && it !in own }
    Column(Modifier.selectableGroup()) {
        if (automatic != null) {
            val label = stringResource(Res.string.home_cover_automatic)
            Row(Modifier.testTag("$tag-automatic").clip(CircleShape).selectable(chosen.isEmpty(), role = Role.RadioButton) { onChosen("") }
                .height(48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Swatch(automatic, chosen.isEmpty())
                Text(label, Modifier.padding(start = 8.dp, end = 6.dp), fontSize = 13.sp)
            }
        }
        // Whole rows of the palette's six (nine where there is room), so no colour is left alone on a line.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 432.dp) 9 else 6
            Column(Modifier.widthIn(max = 48.dp * columns)) {
                (BookCloth.palette + listOfNotNull(stray)).chunked(columns).forEach { row ->
                    Row {
                        row.forEach { value -> Choice(tag, value, chosen == value, Modifier.weight(1f)) { onChosen(value) } }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
    if (own.isEmpty() && book.picker == null) return@Column
    Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.home_my_colors), Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (own.isNotEmpty()) Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button) { editing = !editing }.testTag("$tag-edit").padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (editing) Res.string.home_my_colors_done else Res.string.home_my_colors_edit), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = FolioColors.SageStrong)
        }
    }
    FlowRow {
        own.forEach { value ->
            if (editing) {
                val remove = stringResource(Res.string.home_my_colors_remove, value)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { book.change(InkColours.remove(book.own, BookCloth.of(value).toArgb())); if (own.size == 1) editing = false }
                    .testTag("$tag-remove-${value.drop(1)}").semantics { contentDescription = remove }, contentAlignment = Alignment.Center) {
                    Swatch(BookCloth.of(value), false)
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp).background(FolioColors.Ink, CircleShape), contentAlignment = Alignment.Center) {
                        HomeSymbol(Symbol.Close, Modifier.size(11.dp), tint = FolioColors.Surface)
                    }
                }
            } else Choice(tag, value, chosen == value) { onChosen(value) }
        }
        if (book.picker != null && !editing) {
            Row(Modifier.height(48.dp).clip(CircleShape).clickable(role = Role.Button) { picking = true }.testTag("$tag-new").padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).padding(4.dp).border(1.5.dp, FolioColors.Muted, CircleShape), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(16.dp)) }
                Text(stringResource(Res.string.home_new_color), Modifier.padding(start = 8.dp, end = 10.dp), fontSize = 13.sp)
            }
        }
    }
    if (picking) book.picker?.invoke((if (chosen.isEmpty()) automatic ?: BookCloth.Green else BookCloth.of(chosen)).toArgb(), { picking = false }) { argb, _ ->
        picking = false
        val value = BookCloth.fromArgb(argb)
        if (value !in BookCloth.palette) book.change(InkColours.add(book.own, argb))
        onChosen(value)
    }
}

/** What a stored folder or cover colour is called: its name, or the "#RRGGBB" itself. */
@Composable
internal fun coverColourName(value: String): String = if (value in FolderColorIds) folderColorName(value) else value

@Composable
private fun Choice(tag: String, value: String, on: Boolean, modifier: Modifier = Modifier.width(48.dp), onClick: () -> Unit) {
    val label = coverColourName(value)
    Box(modifier.height(48.dp).testTag("$tag-${value.removePrefix("#")}").clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Swatch(BookCloth.of(value), on) }
}

@Composable
private fun Swatch(cloth: Color, on: Boolean) = Box(Modifier.size(36.dp).then(if (on) Modifier.border(2.dp, FolioColors.Ink, CircleShape) else Modifier)
    .padding(4.dp).background(cloth, CircleShape), contentAlignment = Alignment.Center) {
    if (on) HomeSymbol(Symbol.Check, Modifier.size(16.dp), tint = BookCloth.markOn(cloth))
}
