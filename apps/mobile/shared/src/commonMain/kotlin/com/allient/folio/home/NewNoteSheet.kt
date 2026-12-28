package com.allient.folio.home

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import com.allient.folio.Professions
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
class OwnTemplates(val items: List<OwnTemplateItem>, val onAdd: (source: String, sizeId: String, landscape: Boolean) -> Unit, val onDelete: (String) -> Unit) {
    companion object {
        /** What the Custom shelf lists: only the templates of the chosen orientation, in the order given (newest first). */
        fun matching(items: List<OwnTemplateItem>, landscape: Boolean): List<OwnTemplateItem> = items.filter { it.landscape == landscape }
    }
}

/** One saved template: its id and whether its picture is a horizontal (wide) page. */
class OwnTemplateItem(val id: String, val landscape: Boolean)

class Choice(val id: String, val label: String, val leading: (@Composable () -> Unit)? = null, val description: String? = null, val actions: List<ChoiceAction> = emptyList(), val actionsLabel: String = "")

/** One entry of a menu row's ⋯ menu; [id] makes its test tag `paper-colour-<id>`-style (see [FlatSelect]). */
class ChoiceAction(val id: String, val label: String, val onClick: () -> Unit)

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
    /** The saved custom paper colours with their names, and how to change them; [colourPicker] is the host's picker, without it the menu has no "Custom…". */
    colourBook: PaperColourBook = PaperColourBook(), colourPicker: ColourPicker? = null,
    /** What the person uses Folio for ([Professions]): its shelf comes first and its templates lead Recommended. */
    profession: String = "",
    /** The cover ([com.allient.folio.NotebookCovers]) and which of the two books on top is chosen, the cover or the paper. */
    covers: NewNoteCovers? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = NewNotePage.shape(sizeId, landscape)
    val aspect = NewNotePage.pageAspect(sizeId, landscape)
    val stored = PagePaper.stored(paperColor)
    val draw: PagePreview = preview ?: { id, _, _, modifier -> PaperPreview(id, modifier) }
    val tabs = Professions.shelves(if (own != null) NewNotePage.tabs else NewNotePage.tabs.filter { it != "Custom" }, profession)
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
    // The shelf lists only the chosen orientation, so a chosen template of the other one is dropped when the orientation changes.
    LaunchedEffect(landscape) {
        val chosen = own?.items?.firstOrNull { template == NewNotePage.CUSTOM_PREFIX + it.id }
        if (chosen != null && chosen.landscape != landscape) onTemplate("blank")
    }
    val orientation = stringResource(if (landscape) Res.string.new_note_horizontal else Res.string.new_note_vertical)
    deleting?.let { id -> DeleteOwnTemplateDialog(onConfirm = { own?.onDelete(id); deleting = null }, onDismiss = { deleting = null }) }
    val caption = NewNotePage.size(sizeId).let { stringResource(Res.string.new_note_shape_detail, it.id, if (landscape) it.heightMm else it.widthMm, if (landscape) it.widthMm else it.heightMm, orientation) }
    val shown = when (activeTab) {
        "Custom" -> emptyList()
        "Recommended" -> Professions.recommended(NotebookTemplateCatalog.inCategory("Recommended").map { it.id }, profession) { id -> NotebookTemplateCatalog.all.any { it.id == id } }
            .mapNotNull { id -> NotebookTemplateCatalog.all.firstOrNull { it.id == id } }
        else -> NotebookTemplateCatalog.inCategory(activeTab)
    }
    var deletingCover by rememberSaveable { mutableStateOf<String?>(null) }
    val choosingCover = covers?.open == true
    if (covers != null) {
        ChooseNewCover(covers.own, covers.onChoice)
        deletingCover?.let { path -> DeleteOwnCoverDialog({ if (OwnCovers.isChosen(covers.choice, path)) covers.onChoice(""); covers.own?.onDelete(path); deletingCover = null }, { deletingCover = null }) }
    }
    val coverShelf = covers?.shelf?.takeIf { it in coverShelves(covers.own) } ?: "general"
    SheetScaffold(
        coverTile = covers?.let { { SideTile(stringResource(Res.string.cover_tile), choosingCover, "new-note-cover", stringResource(Res.string.cover_tile), { it.onOpen(true) }) {
            if (it.choice.isEmpty()) NoCoverYet(Modifier.matchParentSize()) else NotebookCover(it.choice, Modifier.matchParentSize(), it.picture)
        } } },
        paperChosen = !choosingCover, onPaper = { covers?.onOpen?.invoke(false) },
        title = stringResource(Res.string.new_note_title), name = name, onName = onName, onClose = onClose, onCreate = onCreate,
        previewShape = shape, previewTag = "new-note-preview", previewDescription = stringResource(Res.string.new_note_preview),
        caption = caption,
        preview = { draw(template, stored, aspect, Modifier.fillMaxSize()) },
        bar = { flow ->
            if (!choosingCover) FlatBar(flow) {
                val colour = paperMenuId(paperColor)
                val vertical = stringResource(Res.string.new_note_vertical); val horizontal = stringResource(Res.string.new_note_horizontal)
                fun page(id: String): @Composable () -> Unit = { Icon(if (id == "horizontal") Lucide.RectangleHorizontal else Lucide.RectangleVertical, null, Modifier.size(18.dp), tint = HomeMuted) }

                PaperColourField("new-note-colour", stringResource(Res.string.new_note_colour), colour, colourBook, colourPicker, false, onPaperColor)
                FlatSelect("new-note-size", stringResource(Res.string.new_note_size), NewNotePage.sizes.map { Choice(it.id, it.id) }, sizeId, onSize, null)
                FlatSelect("new-note-orientation", stringResource(Res.string.new_note_orientation), listOf(Choice("vertical", vertical, page("vertical")), Choice("horizontal", horizontal, page("horizontal"))),
                            if (landscape) "horizontal" else "vertical", { onLandscape(it == "horizontal") }, page(if (landscape) "horizontal" else "vertical"))

            }
        },
        tabs = { if (covers != null && choosingCover) CoverTabs(coverShelf, covers.own, profession, covers.onShelf) else SheetTabs(tabs.map { it to templateCategoryName(it) }, activeTab, onTab, "new-note-tab") },
    ) {
                if (covers != null && choosingCover) { coverTiles(coverShelf, covers.choice, covers.own, covers.picture, covers.onChoice) { deletingCover = it }; return@SheetScaffold }
                if (activeTab == "Custom" && own != null) {
                    item(key = "custom-add") { AddOwnTemplateTile(shape) { source -> own.onAdd(source, sizeId, landscape) } }
                    ownTemplateTiles(OwnTemplates.matching(own.items, landscape), own.items, { NewNotePage.shape(sizeId, it.landscape) }, { template == NewNotePage.CUSTOM_PREFIX + it.id },
                        { onTemplate(NewNotePage.CUSTOM_PREFIX + it.id) }, { deleting = it }) { item -> draw(NewNotePage.CUSTOM_PREFIX + item.id, stored, NewNotePage.pageAspect(sizeId, item.landscape), Modifier.fillMaxSize()) }
                }
                items(shown, key = { it.id }) { paper ->
                    val on = template == paper.id
                    val label = templateName(paper)
                    val description = if (on) stringResource(Res.string.home_selected_suffix, label) else label
                    SheetTile(label, on, shape, "select-template-${paper.id}", description, { onTemplate(paper.id) }) { draw(paper.id, stored, aspect, Modifier.fillMaxSize()) }
                }
    }
}

/** The cover part of the New note sheet: the [choice], whether the cover is the chosen book ([open]) and the shelf below it. */
internal class NewNoteCovers(val choice: String, val onChoice: (String) -> Unit, val open: Boolean, val onOpen: (Boolean) -> Unit, val shelf: String, val onShelf: (String) -> Unit, val own: OwnCovers?, val picture: CoverPicture?)

/**
 * The frame both the New note and the New canvas sheets are built in, so they cannot drift apart: header (close, title,
 * Create), a preview tile in the shape of the page with the name and a one-line caption, the flat [bar], the [tabs] and
 * a centred grid. The bands stay put and only the grid scrolls; on a short tablet the preview, name and bar move to a
 * column beside the tabs and grid, and on a short phone everything scrolls together. [bar] gets whether it should wrap.
 */
@Composable
internal fun SheetScaffold(
    title: String, name: String, onName: (String) -> Unit, onClose: () -> Unit, onCreate: () -> Unit,
    previewShape: Float, previewTag: String, previewDescription: String, caption: String, preview: @Composable () -> Unit,
    /** The cover beside the preview, which is then the paper: one of the two is chosen and a tap on the preview is [onPaper]. */
    coverTile: (@Composable () -> Unit)? = null, paperChosen: Boolean = true, onPaper: () -> Unit = {},
    bar: @Composable (flow: Boolean) -> Unit, tabs: @Composable () -> Unit, grid: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioBrand.Cream), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 600.dp
        val pinned = maxHeight >= 560.dp
        val sideBySide = wide && !pinned
        val previewTile: @Composable () -> Unit = {
            Box(Modifier.aspectRatio(1f / previewShape).clip(RoundedCornerShape(6.dp)).border(1.dp, FolioBrand.Hairline, RoundedCornerShape(6.dp)).testTag(previewTag).semantics { contentDescription = previewDescription }) { preview() }
        }
        val books: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                coverTile?.invoke()
                SideTile(stringResource(Res.string.cover_paper_tile), paperChosen, "new-note-paper", stringResource(Res.string.cover_paper_tile), onPaper) { previewTile() }
            }
        }
        val nameBlock: @Composable ColumnScope.() -> Unit = {
            OutlinedTextField(name, onName, Modifier.fillMaxWidth().testTag("new-notebook-name"), singleLine = true,
                placeholder = { Text(stringResource(Res.string.home_notebook_name)) }, shape = RoundedCornerShape(12.dp),
                trailingIcon = { if (name.isNotEmpty()) HomeIconButton(Symbol.Close, stringResource(Res.string.home_clear_name), false, { onName("") }, tag = "clear-name") })
            Text(caption, Modifier.padding(top = 8.dp), fontSize = 12.sp, lineHeight = 16.sp, color = HomeMuted)
        }
        val topBand: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (coverTile != null) books() else Box(Modifier.size(if (wide) 130.dp else 112.dp, if (wide) 124.dp else 136.dp), contentAlignment = Alignment.Center) { previewTile() }
                Column(Modifier.weight(1f)) { nameBlock() }
            }
        }
        val gridContent: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit = {
            if (!pinned && !sideBySide) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "top") { topBand() }
                item(span = { GridItemSpan(maxLineSpan) }, key = "bar") { bar(false) }
                item(span = { GridItemSpan(maxLineSpan) }, key = "tabs") { Box(Modifier.padding(horizontal = 0.dp)) { tabs() } }
            }
            grid()
        }
        Column(Modifier.widthIn(max = if (sideBySide) 1000.dp else 640.dp).fillMaxSize()) {
            SheetHeader(title, name.isNotBlank(), onClose, onCreate)
            if (sideBySide) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(350.dp).padding(start = 16.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) { if (coverTile != null) books() else previewTile() }
                        nameBlock()
                        bar(true)
                    }
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.padding(horizontal = 16.dp)) { tabs() }
                        Spacer(Modifier.height(10.dp))
                        TemplateGrid(wide, gridContent)
                    }
                }
            } else {
                if (pinned) {
                    Column {
                        Box(Modifier.padding(horizontal = 16.dp)) { topBand() }
                        Spacer(Modifier.height(10.dp)); bar(false)
                        Box(Modifier.padding(horizontal = 16.dp)) { tabs() }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                TemplateGrid(wide, gridContent)
            }
        }
    }
}

/** A slim flat bar: plain dropdown triggers on a faint band with hairlines above and below; it wraps when [flow] (a narrow column). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlatBar(flow: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(com.allient.folio.FolioColors.SurfaceRaised)) {
        HorizontalDivider(color = FolioBrand.Hairline)
        if (flow) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
        HorizontalDivider(color = FolioBrand.Hairline)
    }
}

/** The tab row under the bar: the chosen tab is sage with a short rounded underline, and a hairline runs below. Tags are "[tagPrefix]-id". */
@Composable
fun SheetTabs(tabs: List<Pair<String, String>>, active: String, onTab: (String) -> Unit, tagPrefix: String) {
    val primary = MaterialTheme.colorScheme.primary
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            tabs.forEach { (id, label) ->
                val on = id == active
                // The chosen tab is always in sight, also when the sheet opens on one far along the row.
                val sight = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                LaunchedEffect(on) { if (on) sight.bringIntoView() }
                Box(Modifier.bringIntoViewRequester(sight).height(48.dp).clickable(role = Role.Tab) { onTab(id) }.semantics { selected = on }.padding(horizontal = 14.dp).testTag("$tagPrefix-$id"), contentAlignment = Alignment.Center) {
                    Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal, color = if (on) primary else HomeMuted, maxLines = 1)
                        // A short sage line under the chosen tab: inset from the label's edges, rounded ends.
                        Box(Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(if (on) primary else Color.Transparent).then(if (on) Modifier.testTag("$tagPrefix-underline") else Modifier))
                    }
                }
            }
        }
        HorizontalDivider(color = FolioBrand.Hairline)
    }
}

/** How a grid tile is being touched: a light tint when pressed or hovered, an outline when it has keyboard focus. */
class TileHighlight(val tinted: Boolean, val focused: Boolean)

/** Reads the pressed, hovered and focused state of a tile from [source]. The tile itself uses no ripple (`indication = null`). */
@Composable
fun rememberTileHighlight(source: MutableInteractionSource): TileHighlight {
    val pressed by source.collectIsPressedAsState(); val hovered by source.collectIsHoveredAsState(); val focused by source.collectIsFocusedAsState()
    return TileHighlight(pressed || hovered, focused)
}

/**
 * The look of a tile's picture in every state, one rule for the template, canvas, own-template and PDF page grids: the
 * picture is never dimmed; selected has a 2 dp outline in the accent, keyboard focus a lighter 2 dp one, otherwise a
 * hairline. Pressed or hovered adds a very light tint clipped to the picture only, never behind the name under it.
 */
@Composable
fun Modifier.tileFrame(selected: Boolean, highlight: TileHighlight, accent: Color = MaterialTheme.colorScheme.primary): Modifier {
    val shape = RoundedCornerShape(6.dp)
    val edge = when { selected -> accent; highlight.focused -> accent.copy(alpha = .6f); else -> FolioBrand.Hairline }
    return clip(shape).border(if (selected || highlight.focused) 2.dp else 1.dp, edge, shape)
}

/** The tint over a tile's picture while it is pressed or hovered; put it last inside the picture's box. */
@Composable
fun BoxScope.TileTint(highlight: TileHighlight, accent: Color = MaterialTheme.colorScheme.primary) {
    if (highlight.tinted) Box(Modifier.matchParentSize().background(accent.copy(alpha = .08f)))
}

/** A tile of the grid: a page-shaped picture with the sage outline when [selected] and its name under it, two lines at most. [content] draws the picture. */
@Composable
fun SheetTile(label: String, selected: Boolean, shape: Float, tag: String, description: String, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    val highlight = rememberTileHighlight(source)
    Column(Modifier.clickable(interactionSource = source, indication = null, onClick = onClick).testTag(tag).semantics { contentDescription = description }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / shape).tileFrame(selected, highlight)) { content(); TileTint(highlight) }
        Text(label, Modifier.fillMaxWidth().padding(top = 4.dp), fontSize = 11.sp, lineHeight = 14.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = if (selected) primary else HomeInk, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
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
fun TemplateGrid(wide: Boolean, content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) {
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
fun FlatSelect(tag: String, description: String, choices: List<Choice>, selected: String, onPick: (String) -> Unit, currentIcon: (@Composable () -> Unit)?, triggerLabel: ((Choice) -> String)? = null) {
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
                DropdownMenuItem(text = { Text(choice.label, color = if (on) primary else HomeInk) }, modifier = Modifier.heightIn(min = 48.dp).testTag("$tag-${choice.id}").semantics { choice.description?.let { contentDescription = it } },
                    leadingIcon = choice.leading,
                    trailingIcon = if (!on && choice.actions.isEmpty()) null else ({
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (on) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = primary)
                            if (choice.actions.isNotEmpty()) RowActions(tag, choice) { open = false }
                        }
                    }),
                    onClick = { onPick(choice.id); open = false })
            }
        }
    }
}

/** The ⋯ button at the end of a menu row (48 dp) and its small menu; [onChosen] closes the parent menu once an entry ran. */
@Composable
private fun RowActions(tag: String, choice: Choice, onChosen: () -> Unit) {
    var open by rememberSaveable("$tag-${choice.id}-actions") { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, Modifier.size(48.dp).testTag("$tag-${choice.id}-more").semantics { contentDescription = choice.actionsLabel }) {
            Icon(Lucide.Ellipsis, null, Modifier.size(20.dp), tint = HomeMuted)
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.penPressureFilter()) {
            choice.actions.forEach { action ->
                DropdownMenuItem(text = { Text(action.label, color = HomeInk) }, modifier = Modifier.heightIn(min = 48.dp).testTag(action.id),
                    onClick = { open = false; onChosen(); action.onClick() })
            }
        }
    }
}
