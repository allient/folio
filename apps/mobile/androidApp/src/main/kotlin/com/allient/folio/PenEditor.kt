package com.allient.folio

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The last thing in the strip of pens, of the notebook and of the reader: opens [PenEditor]. */
@Composable
internal fun EditPensButton(pens: BrushPresetsState) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.editor_edit_pens)
    Box(Modifier.width(PenSlot).height(EditorBarHeight).testTag("edit-pens").clickable(interactionSource = null, indication = null, role = Role.Button) { open = true }
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { PenCupArt(Modifier.align(Alignment.BottomCenter).padding(bottom = RackEdge).size(31.dp)) }
    if (open) PenEditor(pens) { open = false }
}

/** The pens of the bar as a list: drag one by its grip to move it, tap it to change it, take it off the bar, or add another. */
@Composable
private fun PenEditor(pens: BrushPresetsState, onDismiss: () -> Unit) {
    // The pens as they were before the last one was taken off, so a slip costs nothing.
    var before by remember { mutableStateOf<List<BrushStyle>?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    fun remove(id: String) { val was = pens.presets; if (pens.remove(id)) before = was }
    // The one pen being changed takes the list's place, in the same window: two would let the page behind flash between them. Back or Done returns to the list.
    val brush = pens.presets.firstOrNull { it.presetId == editing }
    ToolDialog(brush?.let { brushLabel(it) } ?: stringResource(R.string.editor_edit_pens), { if (brush != null) editing = null else onDismiss() }, tag = if (brush != null) "pen" else "edit pens", tall = true, footer = {
        if (brush != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton({ editing = null }, Modifier.testTag("edit-pen-done")) { Text(stringResource(R.string.tools_done)) } }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ before = null; pens.addCopy() }, Modifier.testTag("edit-pens-add")) { Text(stringResource(R.string.editor_add_pen)) }
            before?.let { was -> TextButton({ pens.restore(was); before = null }, Modifier.testTag("edit-pens-undo")) { Text(stringResource(R.string.editor_undo)) } }
        }
    }) {
        // Each has its own scroll position, so a pen's settings start at the top.
        if (brush != null) return@ToolDialog BrushSettings(brush, pens.presets, pens::change, onAdd = { before = null; pens.addCopy(brush); editing = null }, onDelete = { remove(brush.presetId); editing = null })
        val ids = pens.presets.map { it.presetId }
        ReorderableToolList(ids, ids, { before = null; pens.arrange(it) }, {}) { id ->
            val brush = pens.presets.firstOrNull { it.presetId == id } ?: return@ReorderableToolList
            val name = brushLabel(brush)
            Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).testTag("edit-pen-$id").clickable(role = Role.Button) { before = null; editing = id }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(36.dp).height(46.dp).clipToBounds(), contentAlignment = Alignment.Center) { PenArt(brush.name, Color(brush.color), Modifier.size(13.dp, 34.dp)) }
                Text(name, Modifier.weight(1f), fontSize = 15.sp, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.tools_decimal, brush.width), fontSize = 13.sp, color = ChromeMuted)
                Box(Modifier.size(40.dp, 46.dp), contentAlignment = Alignment.Center) { InkSymbol(InkIcon.Rename, Modifier.size(18.dp), ChromeInk) }
            }
            InkToolButton(InkIcon.Trash, stringResource(R.string.editor_remove_pen, name), { remove(id) },
                Modifier.testTag("remove-pen-$id"), enabled = ids.size > 1, buttonSize = 48.dp, iconSize = 20.dp)
        }
    }
}
