package com.allient.folio.home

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
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    preview: PagePreview?, onClose: () -> Unit, onCreate: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = NewNotePage.shape(sizeId, landscape)
    val aspect = NewNotePage.pageAspect(sizeId, landscape)
    val stored = PagePaper.stored(paperColor)
    val draw: PagePreview = preview ?: { id, _, _, modifier -> PaperPreview(id, modifier) }
    val orientation = stringResource(if (landscape) Res.string.new_note_horizontal else Res.string.new_note_vertical)
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioBrand.Cream), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 600.dp
        Column(Modifier.widthIn(max = 920.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeIconButton(Symbol.Close, stringResource(Res.string.new_note_close), false, onClose, tag = "back")
                Text(stringResource(Res.string.new_note_title), Modifier.weight(1f), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = HomeInk, textAlign = TextAlign.Center)
                Button(onClick = onCreate, enabled = name.isNotBlank(), modifier = Modifier.height(48.dp).testTag("confirm-create-notebook"), shape = RoundedCornerShape(24.dp)) {
                    Text(stringResource(Res.string.home_create), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            val shown = NotebookTemplateCatalog.inCategory(tab)
            val controls: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip("new-note-colour", stringResource(Res.string.new_note_colour), infinitePaperColorName(paperColor.ifEmpty { "white" }),
                            { Box(Modifier.size(18.dp).clip(CircleShape).background(Color(PagePaper.argb(stored))).border(1.dp, HomeLine, CircleShape)) },
                            InfinitePaper.colors.map { (id, _) -> Choice(id, infinitePaperColorName(id)) { Box(Modifier.size(18.dp).clip(CircleShape).background(Color(PagePaper.argb(PagePaper.stored(id)))).border(1.dp, HomeLine, CircleShape)) } },
                            paperColor.ifEmpty { "white" }, onPaperColor)
                        SelectChip("new-note-size", stringResource(Res.string.new_note_size), sizeId, null, NewNotePage.sizes.map { Choice(it.id, it.id) }, sizeId, onSize)
                        SelectChip("new-note-orientation", stringResource(Res.string.new_note_orientation), orientation, null,
                            listOf(Choice("vertical", stringResource(Res.string.new_note_vertical)), Choice("horizontal", stringResource(Res.string.new_note_horizontal))),
                            if (landscape) "horizontal" else "vertical") { onLandscape(it == "horizontal") }
                    }
            }
            LazyVerticalGrid(
                if (wide) GridCells.Adaptive(150.dp) else GridCells.Fixed(2), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "top") {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val boxWidth: Dp = if (wide) 200.dp else 128.dp
                        Box(Modifier.size(boxWidth, if (wide) 160.dp else 150.dp), contentAlignment = Alignment.Center) {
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
                            Text(stringResource(Res.string.new_note_shape_detail, size.id, size.widthMm, size.heightMm, orientation), Modifier.padding(top = 8.dp, bottom = if (wide) 12.dp else 0.dp), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted)
                            if (wide) controls()
                        }
                    }
                }
                if (!wide) item(span = { GridItemSpan(maxLineSpan) }, key = "controls") { controls() }
                item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") {
                    Column {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            NewNotePage.tabs.forEach { id ->
                                val on = id == tab
                                Box(Modifier.height(48.dp).clickable { onTab(id) }.padding(horizontal = 14.dp).testTag("new-note-tab-$id"), contentAlignment = Alignment.Center) {
                                    Text(templateCategoryName(id), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, color = if (on) primary else HomeMuted, maxLines = 1)
                                    if (on) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(primary))
                                }
                            }
                        }
                        HorizontalDivider(color = FolioBrand.Hairline)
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
                        Text(label, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = if (on) primary else HomeInk, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal)
                    }
                }
            }
        }
    }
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
