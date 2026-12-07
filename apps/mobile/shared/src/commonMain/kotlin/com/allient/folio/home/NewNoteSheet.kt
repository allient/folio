package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
 * `custom:<id>`). [items] are newest first; [onAdd] gets "camera", "gallery" or "pdf" and the size and orientation the
 * sheet has chosen; the host reports the result by changing [items].
 */
class OwnTemplates(val items: List<OwnTemplateItem>, val onAdd: (source: String, sizeId: String, landscape: Boolean) -> Unit, val onDelete: (String) -> Unit)

/** One saved template: its id and whether its picture is a horizontal (wide) page. */
class OwnTemplateItem(val id: String, val landscape: Boolean)

internal class Choice(val id: String, val label: String, val leading: (@Composable () -> Unit)? = null)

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
    var known by remember { mutableStateOf(own?.items.orEmpty().map { it.id }.toSet()) }
    LaunchedEffect(own?.items?.map { it.id }) {
        val items = own?.items.orEmpty()
        // A new one is chosen at once; a note takes the shape of its template when that differs from the sheet's.
        items.firstOrNull { it.id !in known }?.let { onTemplate(NewNotePage.CUSTOM_PREFIX + it.id); if (it.landscape != landscape) onLandscape(it.landscape) }
        if (template.startsWith(NewNotePage.CUSTOM_PREFIX) && items.none { it.id == template.removePrefix(NewNotePage.CUSTOM_PREFIX) }) onTemplate("blank")
        known = items.map { it.id }.toSet()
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
        Column(Modifier.widthIn(max = if (sideBySide) 1000.dp else 640.dp).fillMaxSize()) {
            SheetHeader(stringResource(Res.string.new_note_title), name.isNotBlank(), onClose, onCreate)
            val shown = if (activeTab == "Custom") emptyList() else NotebookTemplateCatalog.inCategory(activeTab)
            val controls: @Composable () -> Unit = {
                val colours = InfinitePaper.colors.map { it.first }
                val colour = paperColor.ifEmpty { "white" }
                fun swatch(id: String): @Composable () -> Unit = { Box(Modifier.size(20.dp).clip(CircleShape).background(Color(PagePaper.argb(PagePaper.stored(id)))).border(1.dp, HomeLine, CircleShape)) }
                val vertical = stringResource(Res.string.new_note_vertical); val horizontal = stringResource(Res.string.new_note_horizontal)
                fun page(id: String): @Composable () -> Unit = { Icon(if (id == "horizontal") Lucide.RectangleHorizontal else Lucide.RectangleVertical, null, Modifier.size(18.dp), tint = HomeMuted) }
                // A slim flat bar: three plain dropdown triggers on a faint band with hairlines above and below.
                Column(Modifier.fillMaxWidth().background(Color(0xFFEEE8D9))) {
                    HorizontalDivider(color = FolioBrand.Hairline)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FlatSelect("new-note-colour", stringResource(Res.string.new_note_colour), colours.map { Choice(it, infinitePaperColorName(it), swatch(it)) }, colour, onPaperColor, swatch(colour))
                        FlatSelect("new-note-size", stringResource(Res.string.new_note_size), NewNotePage.sizes.map { Choice(it.id, it.id) }, sizeId, onSize, null)
                        FlatSelect("new-note-orientation", stringResource(Res.string.new_note_orientation), listOf(Choice("vertical", vertical, page("vertical")), Choice("horizontal", horizontal, page("horizontal"))),
                            if (landscape) "horizontal" else "vertical", { onLandscape(it == "horizontal") }, page(if (landscape) "horizontal" else "vertical"))
                    }
                    HorizontalDivider(color = FolioBrand.Hairline)
                }
            }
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
                controls()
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
                            Text(stringResource(Res.string.new_note_shape_detail, size.id, if (landscape) size.heightMm else size.widthMm, if (landscape) size.widthMm else size.heightMm, orientation), Modifier.padding(top = 8.dp), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted)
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
            TemplateGrid(wide) {
                if (!pinned && !sideBySide) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "top") { topBand() }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "controls") { controls() }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") { tabsBand() }
                }
                if (activeTab == "Custom" && own != null) {
                    item(key = "custom-add") { AddOwnTemplate(shape) { source -> own.onAdd(source, sizeId, landscape) } }
                    items(own.items, key = { "custom-${it.id}" }) { item ->
                        val id = item.id
                        val value = NewNotePage.CUSTOM_PREFIX + id
                        val on = template == value
                        val label = stringResource(Res.string.custom_template_name, own.items.size - own.items.indexOf(item))
                        val itemShape = NewNotePage.shape(sizeId, item.landscape)
                        val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
                        Column(Modifier.clickable { onTemplate(value); if (item.landscape != landscape) onLandscape(item.landscape) }.testTag("select-template-$value").semantics { contentDescription = description }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(1f / itemShape).clip(RoundedCornerShape(6.dp)).border(if (on) 2.dp else 1.dp, if (on) primary else FolioBrand.Hairline, RoundedCornerShape(6.dp))) {
                                draw(value, stored, NewNotePage.pageAspect(sizeId, item.landscape), Modifier.fillMaxSize())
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
                    if (own.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "custom-empty") {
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
            if (sideBySide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(350.dp).padding(start = 16.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Column { Box(Modifier.padding(horizontal = 16.dp)) { topBand() }; Spacer(Modifier.height(10.dp)); controls(); Box(Modifier.padding(horizontal = 16.dp)) { tabsBand() } }
                Spacer(Modifier.height(14.dp))
            }
                grid()
            }
        }
    }
}

/** The first tile of the Custom shelf: a dashed page with a plus, which opens a sheet with the three places a template can come from. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddOwnTemplate(shape: Float, onAdd: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val add = stringResource(Res.string.custom_template_add)
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).clip(RoundedCornerShape(6.dp)).clickable { open = true }.testTag("custom-template-add").semantics { contentDescription = add }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                drawRoundRect(HomeLine, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(primary), contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(22.dp), tint = Color.White) }
        }
        Text(add, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = HomeInk)
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, containerColor = FolioBrand.Cream, modifier = Modifier.testTag("custom-template-sheet")) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 20.dp)) {
            Text(add, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, color = HomeMuted)
            listOf(Triple("camera", Res.string.custom_template_camera, Lucide.Camera), Triple("gallery", Res.string.custom_template_gallery, Lucide.Image), Triple("pdf", Res.string.custom_template_pdf, Lucide.FileText)).forEach { (source, label, icon) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable { open = false; onAdd(source) }.padding(horizontal = 12.dp).testTag("custom-template-$source"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(icon, null, Modifier.size(22.dp), tint = primary)
                    Text(stringResource(label), fontSize = 16.sp, lineHeight = 22.sp, color = HomeInk)
                }
            }
            TextButton(onClick = { open = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("custom-template-cancel")) { Text(stringResource(Res.string.custom_template_cancel), fontSize = 16.sp) }
        }
    }
}

/** The header of a New note or New canvas sheet: close, the title, and Create pinned at the right. */
@Composable
internal fun SheetHeader(title: String, canCreate: Boolean, onClose: () -> Unit, onCreate: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeIconButton(Symbol.Close, stringResource(Res.string.new_note_close), false, onClose, tag = "back")
        Text(title, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = HomeInk, textAlign = TextAlign.Center)
        Button(onClick = onCreate, enabled = canCreate, modifier = Modifier.height(48.dp).testTag("confirm-create-notebook"), shape = RoundedCornerShape(24.dp)) {
            Text(stringResource(Res.string.home_create), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * The grid of tiles under the bar: the columns (110 dp tiles and gaps) are centred as a group with equal side margins on a
 * tablet, three flexible columns on a phone; a last row keeps the same columns.
 */
@Composable
internal fun TemplateGrid(wide: Boolean, content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = if (wide) 22.dp else 14.dp
        val columns = if (wide) ((this.maxWidth - 32.dp + gap) / (110.dp + gap)).toInt().coerceAtLeast(1) else 3
        val side = if (wide) (this.maxWidth - (110.dp * columns + gap * (columns - 1))) / 2 else 20.dp
        LazyVerticalGrid(
            GridCells.Fixed(columns), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(if (wide) 22.dp else 16.dp),
            content = content,
        )
    }
}

/**
 * A plain dropdown trigger for the flat bar: optional swatch or icon, the current choice, a small filled triangle that
 * turns over while the menu is open. One tap opens the menu (a check on the current choice); the 48 dp touch target is
 * invisible padding.
 */
@Composable
internal fun FlatSelect(tag: String, description: String, choices: List<Choice>, selected: String, onPick: (String) -> Unit, currentIcon: (@Composable () -> Unit)?, triggerLabel: ((Choice) -> String)? = null) {
    var open by rememberSaveable(tag) { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val current = choices.firstOrNull { it.id == selected } ?: choices.first()
    val turn by animateFloatAsState(if (open) 180f else 0f)
    Box {
        Row(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.DropdownList) { open = true }.padding(horizontal = 8.dp).testTag(tag).semantics { contentDescription = (triggerLabel?.invoke(current) ?: current.label).let { label -> if (description.isEmpty()) label else "$description: $label" } },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            currentIcon?.invoke()
            Text(triggerLabel?.invoke(current) ?: current.label, fontSize = 14.sp, lineHeight = 18.sp, color = HomeInk, maxLines = 1)
            Canvas(Modifier.size(width = 9.dp, height = 5.dp).rotate(turn)) {
                val triangle = androidx.compose.ui.graphics.Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }
                drawPath(triangle, HomeInk)
            }
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
            choices.forEach { choice ->
                val on = choice.id == current.id
                DropdownMenuItem(text = { Text(choice.label, color = if (on) primary else HomeInk) }, modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-${choice.id}"),
                    leadingIcon = choice.leading, trailingIcon = { if (on) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = primary) },
                    onClick = { onPick(choice.id); open = false })
            }
        }
    }
}
