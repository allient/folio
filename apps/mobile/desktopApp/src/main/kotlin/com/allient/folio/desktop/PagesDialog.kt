package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.LucideGlyph
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.page_number
import com.allient.folio.desktop.resources.pdf_pages_body
import com.allient.folio.desktop.resources.pdf_pages_save
import com.allient.folio.desktop.resources.pdf_pages_title
import com.allient.folio.desktop.resources.select_all
import com.allient.folio.desktop.resources.select_none
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import org.jetbrains.compose.resources.stringResource

/** Page numbers as people write them: 1-3, 5. [pages] count from 0, in order. */
internal fun pageRanges(pages: List<Int>): String {
    val runs = mutableListOf<IntRange>()
    for (page in pages) if (runs.lastOrNull()?.last == page - 1) runs[runs.lastIndex] = runs.last().first..page else runs += page..page
    return runs.joinToString(", ") { if (it.first == it.last) "${it.first + 1}" else "${it.first + 1}-${it.last + 1}" }
}

/** The pages ticked after a click on [at]: turned over, or, from [last] with Shift held, all in between made like it. */
internal fun tick(ticked: Set<Int>, at: Int, last: Int? = null): Set<Int> {
    val pages = minOf(at, last ?: at)..maxOf(at, last ?: at)
    return if (at in ticked) ticked - pages.toSet() else ticked + pages
}

/** The pages of [note] to tick for a PDF. */
@Composable
internal fun PagesDialog(note: Notebook, pictures: PagePictures, onSave: (List<Int>) -> Unit, onClose: () -> Unit) {
    var ticked by remember(note.id) { mutableStateOf(emptySet<Int>()) }
    var last by remember(note.id) { mutableStateOf<Int?>(null) }
    val keys = LocalWindowInfo.current
    // The note can lose pages on the tablet while this is open.
    val pages = ticked.filter { it in note.pages.indices }.sorted()
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.padding(16.dp).widthIn(max = 680.dp).fillMaxWidth().testTag("pages-dialog")) {
            Column(Modifier.padding(vertical = 24.dp)) {
                Text(stringResource(Res.string.pdf_pages_title), Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = type(20, FontWeight.SemiBold, -.3f))
                Text(stringResource(Res.string.pdf_pages_body), Modifier.padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 12.dp), style = type(14), color = FolioColors.Muted)
                LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.weight(1f, fill = false).heightIn(max = 560.dp).testTag("pages-grid"),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(note.pages.size, { "$it-${note.pages[it].id}" }) { index ->
                        val on = index in ticked
                        val name = stringResource(Res.string.page_number, index + 1)
                        Column(Modifier.pressable(RoundedCornerShape(8.dp), Role.Checkbox) { ticked = tick(ticked, index, last.takeIf { keys.keyboardModifiers.isShiftPressed }); last = index }
                            .semantics { contentDescription = name; toggleableState = if (on) ToggleableState.On else ToggleableState.Off }.testTag("tick-$index").padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            val shape = RoundedCornerShape(4.dp)
                            Box(Modifier.border(if (on) 2.dp else 1.dp, if (on) FolioColors.Sage else FolioColors.Line, shape).clip(shape)) {
                                PageSheet(note, note.pages[index], pictures, 104.dp, "tick-page-$index")
                                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(if (on) FolioColors.Sage else FolioColors.Surface, CircleShape).border(1.5.dp, if (on) FolioColors.Sage else FolioColors.Muted, CircleShape), Alignment.Center) {
                                    if (on) LucideGlyph(Lucide.Check, Modifier.size(14.dp), FolioColors.OnAccent)
                                }
                            }
                            Text("${index + 1}", Modifier.padding(top = 4.dp), style = type(13, if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) FolioColors.Ink else FolioColors.Muted)
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 24.dp).padding(top = 16.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    val all = pages.size == note.pages.size
                    TextButton({ ticked = if (all) emptySet() else note.pages.indices.toSet() }, Modifier.testTag("pages-all")) { Text(stringResource(if (all) Res.string.select_none else Res.string.select_all)) }
                    Box(Modifier.weight(1f))
                    TextButton(onClose, Modifier.testTag("pages-cancel")) { Text(stringResource(Res.string.cancel)) }
                    Button({ onSave(pages) }, Modifier.testTag("pages-save"), enabled = pages.isNotEmpty()) { Text(stringResource(Res.string.pdf_pages_save) + if (pages.isEmpty()) "" else " (${pages.size})") }
                }
            }
        }
    }
}
