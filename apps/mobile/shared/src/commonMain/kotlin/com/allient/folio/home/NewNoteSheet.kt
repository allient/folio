package com.allient.folio.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.SplitButtonShapes
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import com.composables.icons.lucide.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.FolioBrand
import com.allient.folio.InfinitePaper
import com.allient.folio.NewNotePage
import com.allient.folio.NotebookTemplateCatalog
import com.allient.folio.PagePaper
import com.allient.folio.infinitePaperColorName
import com.allient.folio.penPressureFilter
import com.allient.folio.templateCategoryName
import com.allient.folio.templateName
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Draws a template on a page of [paperColor] ("" white, "beige", "dark") and [pageAspect] (0 = the portrait page). */
typealias PagePreview = @Composable (template: String, paperColor: String, pageAspect: Float, modifier: Modifier) -> Unit

/**
 * The user's own templates, when the host can keep them (a picture each, shown through the page preview as
 * `custom:<id>`). [ids] are newest first; [onAdd] gets "camera", "gallery" or "pdf"; the host reports the result by
 * changing [ids].
 */
class OwnTemplates(val ids: List<String>, val onAdd: (String) -> Unit, val onDelete: (String) -> Unit)

private class Choice(val id: String, val label: String, val leading: (@Composable () -> Unit)? = null)

/**
 * The New note sheet for pages: a live preview and the name on top, paper colour, size and orientation in one row,
 * then the template shelves. Infinite canvases have their own, simpler screen ([CreateCanvasScreen]).
 */
@Composable
internal fun NewNoteSheet(
    name: String, onName: (String) -> Unit, template: String, onTemplate: (String) -> Unit,
    paperColor: String, onPaperColor: (String) -> Unit, sizeId: String, onSize: (String) -> Unit,
    landscape: Boolean, onLandscape: (Boolean) -> Unit, tab: String, onTab: (String) -> Unit,
    preview: PagePreview?, own: OwnTemplates?, onClose: () -> Unit, onCreate: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = NewNotePage.shape(sizeId, landscape)
    val aspect = NewNotePage.pageAspect(sizeId, landscape)
    val stored = PagePaper.stored(paperColor)
    val draw: PagePreview = preview ?: { id, _, _, modifier -> PaperPreview(id, modifier) }
    val tabs = if (own != null) NewNotePage.tabs else NewNotePage.tabs.filter { it != "Custom" }
    val activeTab = tab.takeIf { it in tabs } ?: "Recommended"
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    // A template just added is picked at once; a deleted one is not kept as the choice.
    var known by remember { mutableStateOf(own?.ids.orEmpty().toSet()) }
    LaunchedEffect(own?.ids) {
        val ids = own?.ids.orEmpty()
        ids.firstOrNull { it !in known }?.let { onTemplate(NewNotePage.CUSTOM_PREFIX + it) }
        if (template.startsWith(NewNotePage.CUSTOM_PREFIX) && template.removePrefix(NewNotePage.CUSTOM_PREFIX) !in ids) onTemplate("blank")
        known = ids.toSet()
    }
    val orientation = stringResource(if (landscape) Res.string.new_note_horizontal else Res.string.new_note_vertical)
    deleting?.let { id ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.custom_template_delete_title)) }, text = { Text(stringResource(Res.string.custom_template_delete_detail)) },
            confirmButton = { TextButton(onClick = { own?.onDelete(id); deleting = null }, modifier = Modifier.testTag("confirm-delete-custom-template")) { Text(stringResource(Res.string.custom_template_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.custom_template_cancel)) } })
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioBrand.Cream), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 600.dp
        val pinned = maxHeight >= 560.dp
        // A tablet on its side is short: the preview, name and selects go in a column beside the tabs and grid.
        val sideBySide = wide && !pinned
        Column(Modifier.widthIn(max = if (sideBySide) 900.dp else 640.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeIconButton(Symbol.Close, stringResource(Res.string.new_note_close), false, onClose, tag = "back")
                Text(stringResource(Res.string.new_note_title), Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = HomeInk, textAlign = TextAlign.Center)
                Button(onClick = onCreate, enabled = name.isNotBlank(), modifier = Modifier.height(48.dp).testTag("confirm-create-notebook"), shape = RoundedCornerShape(24.dp)) {
                    Text(stringResource(Res.string.home_create), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            val shown = if (activeTab == "Custom") emptyList() else NotebookTemplateCatalog.inCategory(activeTab)
            val controlChips: @Composable () -> Unit = {
                        SelectChip("new-note-colour", stringResource(Res.string.new_note_colour), infinitePaperColorName(paperColor.ifEmpty { "white" }),
                            { Box(Modifier.size(18.dp).clip(CircleShape).background(Color(PagePaper.argb(stored))).border(1.dp, HomeLine, CircleShape)) },
                            InfinitePaper.colors.map { (id, _) -> Choice(id, infinitePaperColorName(id)) { Box(Modifier.size(18.dp).clip(CircleShape).background(Color(PagePaper.argb(PagePaper.stored(id)))).border(1.dp, HomeLine, CircleShape)) } },
                            paperColor.ifEmpty { "white" }, onPaperColor)
                        SelectChip("new-note-size", stringResource(Res.string.new_note_size), sizeId, null, NewNotePage.sizes.map { Choice(it.id, it.id) }, sizeId, onSize)
                        OrientationSplit(landscape, onLandscape)
            }
            val controls: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { controlChips() }
            }
            @OptIn(ExperimentalLayoutApi::class)
            val sideBand: @Composable () -> Unit = {
                val description = stringResource(Res.string.new_note_preview)
                Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).border(1.dp, FolioBrand.Hairline, RoundedCornerShape(6.dp)).testTag("new-note-preview").semantics { contentDescription = description }) {
                        draw(template, stored, aspect, Modifier.fillMaxSize())
                    }
                }
                OutlinedTextField(name, onName, Modifier.fillMaxWidth().testTag("new-notebook-name"), singleLine = true,
                    placeholder = { Text(stringResource(Res.string.home_notebook_name)) }, shape = RoundedCornerShape(12.dp),
                    trailingIcon = { if (name.isNotEmpty()) HomeIconButton(Symbol.Close, stringResource(Res.string.home_clear_name), false, { onName("") }, tag = "clear-name") })
                val size = NewNotePage.size(sizeId)
                Text(stringResource(Res.string.new_note_shape_detail, size.id, if (landscape) size.heightMm else size.widthMm, if (landscape) size.widthMm else size.heightMm, orientation), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { controlChips() }
            }
            val topBand: @Composable () -> Unit = {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val boxWidth: Dp = if (wide) 130.dp else 112.dp
                        Box(Modifier.size(boxWidth, if (wide) 124.dp else 136.dp), contentAlignment = Alignment.Center) {
                            val description = stringResource(Res.string.new_note_preview)
                            Box(Modifier.aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).border(1.dp, FolioBrand.Hairline, RoundedCornerShape(6.dp)).testTag("new-note-preview").semantics { contentDescription = description }) {
                                draw(template, stored, aspect, Modifier.fillMaxSize())
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            OutlinedTextField(name, onName, Modifier.fillMaxWidth().testTag("new-notebook-name"), singleLine = true,
                                placeholder = { Text(stringResource(Res.string.home_notebook_name)) }, shape = RoundedCornerShape(12.dp),
                                trailingIcon = { if (name.isNotEmpty()) HomeIconButton(Symbol.Close, stringResource(Res.string.home_clear_name), false, { onName("") }, tag = "clear-name") })
                            val size = NewNotePage.size(sizeId)
                            Text(stringResource(Res.string.new_note_shape_detail, size.id, if (landscape) size.heightMm else size.widthMm, if (landscape) size.widthMm else size.heightMm, orientation), Modifier.padding(top = 8.dp, bottom = if (wide) 12.dp else 0.dp), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted)
                            if (wide) controls()
                        }
                    }
            }
            val tabsBand: @Composable () -> Unit = {
                    Column {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            tabs.forEach { id ->
                                val on = id == activeTab
                                Box(Modifier.height(48.dp).clickable(role = Role.Tab) { onTab(id) }.semantics { selected = on }.padding(horizontal = 14.dp).testTag("new-note-tab-$id"), contentAlignment = Alignment.Center) {
                                    Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(templateCategoryName(id), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, color = if (on) primary else HomeMuted, maxLines = 1)
                                        // A short sage line under the chosen tab: inset from the label's edges, rounded ends.
                                        Box(Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(if (on) primary else Color.Transparent).then(if (on) Modifier.testTag("new-note-tab-underline") else Modifier))
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = FolioBrand.Hairline)
                    }
            }
            val grid: @Composable () -> Unit = {
            // The columns (tiles and gaps) are centred as a group, with equal side margins; a last row keeps the same columns.
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val gap = if (wide) 22.dp else 14.dp
            val columns = if (wide) ((this.maxWidth - 32.dp + gap) / (110.dp + gap)).toInt().coerceAtLeast(1) else 3
            val side = if (wide) (this.maxWidth - (110.dp * columns + gap * (columns - 1))) / 2 else 20.dp
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = side, end = side, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(if (wide) 22.dp else 16.dp),
            ) {
                if (!pinned && !sideBySide) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "top") { topBand() }
                    if (!wide) item(span = { GridItemSpan(maxLineSpan) }, key = "controls") { controls() }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") { tabsBand() }
                }
                if (activeTab == "Custom" && own != null) {
                    item(key = "custom-add") { AddOwnTemplate(shape, own.onAdd) }
                    items(own.ids, key = { "custom-$it" }) { id ->
                        val value = NewNotePage.CUSTOM_PREFIX + id
                        val on = template == value
                        val label = stringResource(Res.string.custom_template_name, own.ids.size - own.ids.indexOf(id))
                        val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
                        Column(Modifier.clickable { onTemplate(value) }.testTag("select-template-$value").semantics { contentDescription = description }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).border(if (on) 2.dp else 1.dp, if (on) primary else FolioBrand.Hairline, RoundedCornerShape(6.dp))) {
                                draw(value, stored, aspect, Modifier.fillMaxSize())
                                val delete = stringResource(Res.string.custom_template_delete_named, label)
                                IconButton({ deleting = id }, Modifier.align(Alignment.TopEnd).size(48.dp).testTag("delete-custom-$id").semantics { contentDescription = delete }) {
                                    Box(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = .9f)).border(1.dp, FolioBrand.Hairline, CircleShape), contentAlignment = Alignment.Center) {
                                        HomeSymbol(Symbol.Trash, Modifier.size(18.dp), tint = HomeInk)
                                    }
                                }
                            }
                            Text(label, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                color = if (on) primary else HomeInk, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                        }
                    }
                    if (own.ids.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "custom-empty") {
                        Text(stringResource(Res.string.custom_template_empty), Modifier.padding(top = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, color = HomeMuted)
                    }
                }
                items(shown, key = { it.id }) { paper ->
                    val on = template == paper.id
                    val label = templateName(paper)
                    val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
                    Column(Modifier.clickable { onTemplate(paper.id) }.testTag("select-template-${paper.id}").semantics { contentDescription = description }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).border(if (on) 2.dp else 1.dp, if (on) primary else FolioBrand.Hairline, RoundedCornerShape(6.dp))) {
                            draw(paper.id, stored, aspect, Modifier.fillMaxSize())
                        }
                        Text(label, Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = if (on) primary else HomeInk, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
            }
            }
            if (sideBySide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(260.dp).padding(start = 16.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sideBand()
                    }
                    Column(Modifier.weight(1f).padding(end = 0.dp)) {
                        Box(Modifier.padding(horizontal = 16.dp)) { tabsBand() }
                        Spacer(Modifier.height(10.dp))
                        grid()
                    }
                }
            } else {
            // The bands stay put and only the grid scrolls; on a short window (a phone on its side) they scroll with it.
            if (pinned) {
                Column(Modifier.padding(horizontal = 16.dp)) { topBand(); if (!wide) Box(Modifier.padding(top = 10.dp)) { controls() }; tabsBand() }
                Spacer(Modifier.height(14.dp))
            }
                grid()
            }
        }
    }
}

/** The first tile of the Custom shelf: a dashed page with a plus, which opens the three places a template can come from. */
@Composable
private fun AddOwnTemplate(shape: Float, onAdd: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val add = stringResource(Res.string.custom_template_add)
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).clickable { open = true }.testTag("custom-template-add").semantics { contentDescription = add }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(HomeLine, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(22.dp), tint = Color.White) }
            DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
                listOf("camera" to Res.string.custom_template_camera, "gallery" to Res.string.custom_template_gallery, "pdf" to Res.string.custom_template_pdf).forEach { (source, label) ->
                    DropdownMenuItem(text = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("custom-template-$source"), onClick = { open = false; onAdd(source) })
                }
            }
        }
        Text(add, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = HomeInk)
    }
}

/**
 * Orientation as a Material 3 split button: the leading part names the page and its orientation and a tap switches to the
 * other one; the chevron opens the two choices (checked), turning over while the menu is open. Same 48 dp height and
 * outlined look as the selects beside it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OrientationSplit(landscape: Boolean, onLandscape: (Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val vertical = stringResource(Res.string.new_note_vertical); val horizontal = stringResource(Res.string.new_note_horizontal)
    val current = if (landscape) horizontal else vertical
    val switchDescription = stringResource(Res.string.new_note_orientation_switch, current, if (landscape) vertical else horizontal)
    val menuDescription = stringResource(Res.string.new_note_orientation_menu)
    val turn by animateFloatAsState(if (open) 180f else 0f)
    val leadingShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 6.dp, bottomEnd = 6.dp)
    val trailingShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 24.dp, bottomEnd = 24.dp)
    val soft = LocalHomeStyle.current.soft
    val line = BorderStroke(1.dp, HomeLine)
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.LeadingButton(
                onClick = { onLandscape(!landscape) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("new-note-orientation").semantics { contentDescription = switchDescription },
                shapes = SplitButtonShapes(leadingShape, leadingShape, leadingShape),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = HomeInk), border = line,
                contentPadding = PaddingValues(start = 14.dp, end = 12.dp),
            ) {
                Icon(if (landscape) Lucide.RectangleHorizontal else Lucide.RectangleVertical, null, Modifier.size(18.dp), tint = primary)
                Spacer(Modifier.width(8.dp))
                Text(current, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
            }
        },
        trailingButton = {
            Box {
                SplitButtonDefaults.TrailingButton(
                    checked = open, onCheckedChange = { open = it },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("new-note-orientation-menu").semantics { contentDescription = menuDescription },
                    shapes = SplitButtonShapes(trailingShape, trailingShape, trailingShape),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if (open) soft else Color.White, contentColor = if (open) primary else HomeInk), border = line,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Icon(Lucide.ChevronDown, null, Modifier.size(20.dp).rotate(turn))
                }
                DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
                    listOf("vertical" to vertical, "horizontal" to horizontal).forEach { (id, label) ->
                        val on = (id == "horizontal") == landscape
                        DropdownMenuItem(text = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp).testTag("new-note-orientation-$id"),
                            leadingIcon = { Icon(if (id == "horizontal") Lucide.RectangleHorizontal else Lucide.RectangleVertical, null, Modifier.size(18.dp), tint = if (on) primary else HomeMuted) },
                            trailingIcon = { if (on) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = primary) },
                            onClick = { onLandscape(id == "horizontal"); open = false })
                    }
                }
            }
        },
    )
}

/** A compact select, as in Preferences: the current value and a chevron, a menu of choices under it. */
@Composable
private fun SelectChip(tag: String, description: String, value: String, leading: (@Composable () -> Unit)?, choices: List<Choice>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).border(1.dp, HomeLine, RoundedCornerShape(24.dp))
                .clickable { open = true }.padding(start = 14.dp, end = 10.dp).testTag(tag).semantics { contentDescription = "$description: $value" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            leading?.invoke()
            Text(value, fontSize = 14.sp, lineHeight = 18.sp, color = HomeInk, maxLines = 1)
            HomeSymbol(Symbol.ChevronDown, Modifier.size(18.dp), tint = HomeMuted)
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.label + if (choice.id == selected) "  ✓" else "") }, leadingIcon = choice.leading,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-${choice.id}"), onClick = { onPick(choice.id); open = false })
            }
        }
    }
}
