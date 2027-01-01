package com.allient.folio.home

import com.allient.folio.PenReach
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioBrand
import com.composables.icons.lucide.*
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The first tile of the Custom shelf: a dashed page with a plus, which opens a sheet with the places a template, or a cover, can come from. [tile] draws it another way. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddOwnTemplateTile(shape: Float, tag: String = "custom-template", withPdf: Boolean = true, tile: (@Composable (label: String, onClick: () -> Unit) -> Unit)? = null, onAdd: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val add = stringResource(Res.string.custom_template_add)
    if (tile != null) tile(add) { open = true } else Column {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).clickable { open = true }.testTag("$tag-add").semantics { contentDescription = add }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(HomeLine, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(22.dp), tint = com.allient.folio.FolioColors.OnAccent) }
        }
        Text(add, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = HomeInk)
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, containerColor = FolioBrand.Cream, modifier = Modifier.testTag("$tag-sheet")) { PenReach {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 20.dp)) {
            Text(add, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, color = HomeMuted)
            listOf(Triple("camera", Res.string.custom_template_camera, Lucide.Camera), Triple("gallery", Res.string.custom_template_gallery, Lucide.Image), Triple("pdf", Res.string.custom_template_pdf, Lucide.FileText)).filter { withPdf || it.first != "pdf" }.forEach { (source, label, icon) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable { open = false; onAdd(source) }.padding(horizontal = 12.dp).testTag("$tag-$source"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(icon, null, Modifier.size(22.dp), tint = primary)
                    Text(stringResource(label), fontSize = 16.sp, lineHeight = 22.sp, color = HomeInk)
                }
            }
            TextButton(onClick = { open = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("$tag-cancel")) { Text(stringResource(Res.string.custom_template_cancel), fontSize = 16.sp) }
        }
    } }
}

/**
 * The tiles of the user's own templates, shared by the New note sheet and the editor's Templates dialog: [items] in the
 * order shown (newest first), each in the shape [shapeOf] gives it and top-aligned in the grid's columns, with a trash
 * button. [all] is the whole library, which numbers the names ("Your template 3"). [draw] draws a template's picture.
 */
fun LazyGridScope.ownTemplateTiles(
    items: List<OwnTemplateItem>, all: List<OwnTemplateItem>, shapeOf: (OwnTemplateItem) -> Float, selected: (OwnTemplateItem) -> Boolean,
    onPick: (OwnTemplateItem) -> Unit, onDelete: (String) -> Unit, draw: @Composable BoxScope.(OwnTemplateItem) -> Unit,
) {
    items(items, key = { "custom-${it.id}" }) { item ->
        val value = "custom:${item.id}"
        val on = selected(item)
        val label = stringResource(Res.string.custom_template_name, all.size - all.indexOf(item))
        val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
        SheetTile(label, on, shapeOf(item), "select-template-$value", description, { onPick(item) }) {
            draw(item)
            val delete = stringResource(Res.string.custom_template_delete_named, label)
            IconButton({ onDelete(item.id) }, Modifier.align(Alignment.TopEnd).size(48.dp).testTag("delete-custom-${item.id}").semantics { contentDescription = delete }) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(com.allient.folio.FolioColors.Surface.copy(alpha = .9f)).border(1.dp, FolioBrand.Hairline, CircleShape), contentAlignment = Alignment.Center) {
                    HomeSymbol(Symbol.Trash, Modifier.size(18.dp), tint = HomeInk)
                }
            }
        }
    }
}

/** "Delete this template?": notes already made from it keep their copy. */
@Composable
fun DeleteOwnTemplateDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.custom_template_delete_title)) }, text = { Text(stringResource(Res.string.custom_template_delete_detail)) },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm-delete-custom-template")) { Text(stringResource(Res.string.custom_template_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.custom_template_cancel)) } })
}
