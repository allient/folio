package com.allient.folio

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Height of the row with the pens and tools. */
internal val EditorBarHeight = 60.dp
internal val PenSlot = 44.dp
private val ToolSlot = 56.dp
private val ColourSlot = 38.dp

/** A pen standing in the bar: the one in use stands taller, the others wait lower. */
@Composable
internal fun StandingPen(name: String, color: Color, inUse: Boolean, lifted: Boolean = false, modifier: Modifier = Modifier) {
    val top by animateDpAsState(if (lifted) 0.dp else if (inUse) 5.dp else 20.dp, spring(dampingRatio = .7f, stiffness = Spring.StiffnessMediumLow), label = "pen")
    Box(modifier.width(PenSlot).height(EditorBarHeight).clipToBounds(), contentAlignment = Alignment.TopCenter) {
        PenArt(name, color, Modifier.offset(y = top).width(25.dp).height(EditorBarHeight))
        if (inUse) Box(Modifier.align(Alignment.BottomCenter).width(28.dp).height(3.dp).background(FolioColors.SageStrong, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
    }
}

/** The eraser stands beside the pens and works like one: tap to use it, tap again for its settings. */
@Composable
internal fun StandingEraser(inUse: Boolean, tag: String, onClick: () -> Unit) {
    val label = stringResource(R.string.editor_eraser)
    StandingPen("Eraser", Color.White, inUse, modifier = Modifier.testTag("action-${stableControlSlug(tag)}")
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick).semantics { contentDescription = label; selected = inUse })
}

/**
 * The tools that fit, in the person's order, and All tools for the rest. A tool that is on ([RailItem.active]) is always
 * among them, so it can be turned off where it is seen.
 */
@Composable
internal fun ToolStrip(items: List<RailItem>, order: List<String>, allOpen: Boolean, onAll: () -> Unit, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val room = ((maxWidth / ToolSlot).toInt() - 1).coerceIn(0, 6)
    val sorted = items.sortedBy { order.indexOf(it.id) }
    val on = sorted.filter { it.active }.take(room)
    val shown = (on + sorted.filterNot { it in on }.take(room - on.size)).sortedBy { order.indexOf(it.id) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { item -> androidx.compose.runtime.key(item.id) { item.content() } }
        InkRailButton(InkIcon.Add, stringResource(R.string.editor_all_tools), onAll, allOpen)
    }
}

private val PenColours = listOf(0x252525, 0x2A4B9B, 0xC23B2F, 0x2F7A68, 0x7A4B9B)
private val MarkColours = listOf(0xF7D33B, 0x8FD694, 0xF7A1B8, 0x8EC5F4, 0xF9B45C)

/** Two colours nobody tells apart as dots: the pens have several blacks of their own. */
private fun alike(a: Int, b: Int) = listOf(16, 8, 0).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) < 20 }

/** How many colours [QuickStyle] shows in [room], after its three widths when they fit too. 0 hides it. */
internal fun quickColours(room: Dp): Int = (room / ColourSlot).toInt().coerceIn(0, 5)

/** The pen in use, changed in one tap: three widths ([widths]) and [colours] colours. Everything else is behind the last button. */
@Composable
internal fun QuickStyle(brush: BrushStyle, widths: Boolean, colours: Int, onChange: (BrushStyle) -> Unit, onMore: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    if (widths) {
        val range = BrushCatalog.widthRange(brush.name)
        val usual = brushes.firstOrNull { it.name == brush.name }?.width ?: brush.width
        val steps = listOf(usual * .6f, usual, usual * 1.8f).map { it.coerceIn(range) }.distinct()
        steps.forEachIndexed { index, width ->
            val on = abs(brush.width - width) < .06f
            val label = stringResource(R.string.editor_quick_width, index + 1)
            Box(Modifier.size(40.dp, 48.dp).testTag("quick-width-${index + 1}").clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { onChange(brush.copy(width = width)) }
                .semantics { contentDescription = label; selected = on }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp).background(if (on) FolioColors.Well else Color.Transparent, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(18.dp).height((2 + index * 3).dp).background(ChromeInk, CircleShape))
                }
            }
        }
        ChromeDivider()
    }
    val base = if (brush.name == "Highlighter" || brush.name == "Marker") MarkColours else PenColours
    val rgb = brush.color and 0xFFFFFF
    // A pen in another colour shows it first, so the colour in use is always in the row, in place of one that looks the same.
    val shown = (if (rgb in base.take(colours)) base else listOf(rgb) + base.filterNot { alike(it, rgb) }).take(colours)
    shown.forEachIndexed { index, colour ->
        val on = colour == rgb
        val label = stringResource(R.string.editor_quick_colour, index + 1)
        Box(Modifier.size(ColourSlot, 48.dp).testTag("quick-colour-${index + 1}").clip(CircleShape).clickable(role = Role.RadioButton) { onChange(brush.copy(color = (brush.color and 0xFF000000.toInt()) or colour)) }
            .semantics { contentDescription = label; selected = on }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(30.dp).then(if (on) Modifier.border(2.5.dp, ChromeInk, CircleShape) else Modifier).padding(if (on) 5.dp else 3.dp)
                .background(Color(colour or 0xFF000000.toInt()), CircleShape).border(1.dp, Color.Black.copy(alpha = .1f), CircleShape))
        }
    }
    val more = stringResource(R.string.editor_quick_more)
    InkToolButton(InkIcon.Tools, more, onMore, buttonSize = 40.dp, iconSize = 18.dp, tag = "pen options")
}

/** What the tool in use is set to, such as "Rectangle · Outline", or null for one with nothing to set. */
@Composable
internal fun activeToolLabel(mode: CanvasMode, erasing: Boolean, shape: ShapeKind, filled: Boolean, lasso: LassoKind, eraser: EraserMode, activeLayerOnly: Boolean): String? = when (mode) {
    CanvasMode.MoveSelection -> stringResource(R.string.editor_chip_move)
    CanvasMode.Shape -> stringResource(R.string.editor_chip_pair, stringResource(shape.labelRes), stringResource(if (filled && shape.closed) R.string.editor_chip_filled else R.string.editor_chip_outline))
    CanvasMode.Lasso -> stringResource(when (lasso) { LassoKind.Smart -> R.string.editor_lasso_smart; LassoKind.Rectangle -> R.string.editor_chip_rectangle_selection; else -> R.string.editor_chip_freehand_lasso })
    CanvasMode.Fill -> stringResource(R.string.editor_rail_fill)
    CanvasMode.Write -> if (!erasing) null else stringResource(R.string.editor_chip_pair, stringResource(eraser.labelRes), stringResource(if (activeLayerOnly) R.string.editor_chip_active_layer else R.string.editor_chip_editable_layers))
    else -> null
}

/** The panel behind [activeToolLabel]. */
internal fun activeToolSheet(mode: CanvasMode): String = when (mode) {
    CanvasMode.Shape -> "shapes"
    CanvasMode.Lasso -> "lasso"
    CanvasMode.MoveSelection -> "selection"
    CanvasMode.Fill -> "fill"
    else -> "eraser"
}

@Composable
internal fun ColourDot(colour: Int) =
    Box(Modifier.padding(end = 8.dp).size(20.dp).background(Color(colour), CircleShape).border(1.dp, Color.Black.copy(alpha = .1f), CircleShape))

/** The settings of the tool in use, in the place where a pen shows its widths and colours. */
@Composable
private fun ToolOptions(label: String, colour: Int?, onClick: () -> Unit) {
    val description = stringResource(R.string.editor_tool_options_description)
    Row(Modifier.padding(end = 4.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).testTag("tool-options").clickable(role = Role.Button, onClickLabel = description, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        colour?.let { ColourDot(it) }
        Text(label, Modifier.widthIn(max = 220.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(10.dp))
        InkSymbol(InkIcon.Tools, Modifier.size(18.dp))
    }
}

/** What each tool is for, in the order they are shown; the last group also takes a tool named in none. */
private val ToolGroups = listOf(
    R.string.editor_tools_write to listOf("Lasso", "Shapes", "Fill", "Ruler", "Laser", "Beautify", "Pan"),
    R.string.editor_tools_add to listOf("Text", "Insert", "Sticky", "Table", "Stickers", "Stamps"),
    R.string.editor_tools_page to listOf("Pages", "Page +", "Template", "Paper", "Pins", "Layers", "Page layout", "Zoom"),
    R.string.editor_tools_more to listOf("Study", "Web", "Timer", "Share", "Gestures", "Pressure"),
)

/** Tools as tiles under the name of their group. Empty groups are left out. */
@Composable
internal fun ToolTiles(groups: List<Pair<Int, List<RailItem>>>, onChosen: () -> Unit = {}, modifier: Modifier = Modifier) =
    androidx.compose.runtime.CompositionLocalProvider(LocalAfterRailTool provides onChosen, LocalRailAsTile provides true) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 380.dp) 4 else 6
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                groups.filter { it.second.isNotEmpty() }.forEachIndexed { index, (title, tools) ->
                    ToolGroup(title, first = index == 0)
                    tools.chunked(columns).forEach { row ->
                        Row {
                            row.forEach { tool -> Box(Modifier.weight(1f)) { tool.content() } }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

/** Every tool, grouped by what it is for. */
@Composable
internal fun AllTools(items: List<RailItem>, beautify: Boolean, onBeautify: () -> Unit, onChosen: () -> Unit, onCustomize: () -> Unit) {
    // Beautify keeps its menu and its setup in the bar, where it shows as soon as it is on; here it is only a switch.
    val all = items + RailItem("Beautify") { InkRailButton(InkIcon.Beautify, stringResource(R.string.editor_beautify_short), onBeautify, beautify) }
    val named = ToolGroups.flatMap { it.second }.toSet()
    ToolTiles(ToolGroups.mapIndexed { index, (title, ids) ->
        title to all.filter { it.id in ids }.sortedBy { ids.indexOf(it.id) } + if (index == ToolGroups.lastIndex) all.filter { it.id !in named } else emptyList()
    }, onChosen, Modifier.testTag("more-tools"))
    HorizontalDivider(Modifier.padding(top = 8.dp), color = ChromeLine)
    ToolAction(InkIcon.Tools, stringResource(R.string.editor_customize_toolbar), onClick = onCustomize)
}

/** The English label behind a control's test tag, whatever the app language. */
@Composable
private fun Bar(icon: InkIcon, label: Int, enabled: Boolean = true, tint: Color = ChromeInk, onClick: () -> Unit) =
    InkToolButton(icon, stringResource(label), onClick, enabled = enabled, buttonSize = 48.dp, tint = tint, tag = rememberEnglishResources().getString(label))

@Composable
private fun History(undo: (() -> Unit)?, redo: (() -> Unit)?) {
    Bar(InkIcon.Undo, R.string.editor_undo, undo != null) { undo?.invoke() }
    Bar(InkIcon.Redo, R.string.editor_redo, redo != null) { redo?.invoke() }
}

/** The first row, where you are: back, the open notes ([tabs]) or the title, the page, and everything about the notebook. [page] is -1 on an infinite canvas. */
@Composable
internal fun EditorPlaceBar(compact: Boolean, title: String, tabs: (@Composable () -> Unit)?, backLabel: String, onBack: () -> Unit, undo: (() -> Unit)?, redo: (() -> Unit)?,
    page: Int, pageCount: Int, onPage: (Int) -> Unit, onPages: () -> Unit, onAddPage: () -> Unit, onPins: () -> Unit, saveFailed: Boolean, onSaveAgain: () -> Unit, onMore: () -> Unit,
) = Row(Modifier.fillMaxWidth().height(48.dp).background(if (compact) FolioColors.Surface else FolioColors.SurfaceRaised), verticalAlignment = Alignment.CenterVertically) {
    InkToolButton(InkIcon.Back, backLabel, onBack, buttonSize = 48.dp)
    if (compact) { History(undo, redo); Spacer(Modifier.weight(1f)) }
    else if (tabs != null) Box(Modifier.weight(1f)) {
        MaterialTheme(colorScheme = lightColorScheme(primary = ChromeInk, onSurface = ChromeInk, surface = FolioColors.Surface, secondaryContainer = FolioBrand.SageSoft,
            surfaceVariant = FolioColors.SurfaceRaised, surfaceContainerHigh = FolioColors.SurfaceRaised, onSurfaceVariant = ChromeMuted), content = tabs)
    }
    else Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (page < 0) Bar(InkIcon.Tag, R.string.editor_canvas_pins, onClick = onPins)
    else {
        val label = stringResource(R.string.editor_page_manager_position, page + 1, pageCount)
        Bar(InkIcon.Previous, R.string.editor_previous_page, page > 0) { onPage(page - 1) }
        Box(Modifier.widthIn(min = 44.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onPages).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Text("${page + 1} / $pageCount", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1)
        }
        if (page < pageCount - 1) Bar(InkIcon.Next, R.string.editor_next_page) { onPage(page + 1) }
        else Bar(InkIcon.PlusSmall, R.string.editor_add_page, onClick = onAddPage)
    }
    if (saveFailed) Bar(InkIcon.Save, R.string.editor_save_failed_retry, tint = FolioColors.Danger, onClick = onSaveAgain)
    Bar(InkIcon.More, R.string.editor_more, onClick = onMore)
}

/** The second row, what you write with: the pens ([pens], told how many may show), the eraser, a few tools and the look of the pen in use. */
@Composable
internal fun EditorWriteBar(penCount: Int, compact: Boolean, writing: Boolean, brush: BrushStyle, erasing: Boolean, undo: (() -> Unit)?, redo: (() -> Unit)?, onEraser: () -> Unit, scribbleSign: @Composable () -> Unit,
    tools: List<RailItem>?, order: List<String>, allOpen: Boolean, onAll: () -> Unit, onBrush: (BrushStyle) -> Unit, onBrushMore: () -> Unit,
    options: String?, optionsColour: Int?, onOptions: () -> Unit, pens: @Composable (Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth().height(EditorBarHeight).background(FolioColors.Surface)) {
    val roomy = maxWidth >= 1080.dp
    val colours = if (!writing || compact) 0 else if (roomy) 5 else quickColours(maxWidth - 660.dp)
    val eraserTag = rememberEnglishResources().getString(R.string.editor_eraser)
    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!compact) { History(undo, redo); ChromeDivider() }
        pens(penCount.coerceAtMost(if (roomy) 6 else if (compact) 3 else 4))
        StandingEraser(erasing, eraserTag, onEraser)
        scribbleSign()
        ChromeDivider()
        if (tools == null) Spacer(Modifier.weight(1f)) else ToolStrip(tools, order, allOpen, onAll, Modifier.weight(1f))
        if (colours > 0) QuickStyle(brush, roomy, colours, onBrush, onBrushMore)
        else if (options != null && !compact) ToolOptions(options, optionsColour, onOptions)
    }
}
