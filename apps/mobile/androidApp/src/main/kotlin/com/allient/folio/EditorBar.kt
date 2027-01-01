package com.allient.folio

import androidx.compose.ui.draw.rotate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Height of the row with the open notes; with the one below it has to match `ReaderChromeBands`. */
internal val PlaceBarHeight = 40.dp
/** Height of the row with the pens and tools. */
internal val EditorBarHeight = 44.dp
/** Room over what stands in that row. The white of the page goes on under it, so what is exactly in the middle looks too high. */
internal val EditorBarTop = 2.dp
internal val PenSlot = 30.dp
private val PenWide = 13.dp
/** How much the pen in use stands above the others. */
private val PenRise = 4.dp
/** The room above the pen in use and below the holder: the same, so the whole stands in the middle. */
internal val RackEdge = 4.dp
private val ToolSlot = 56.dp
/** Tools the page is in: the bar names them with their setting. */
internal val PageModes = setOf("Shapes", "Lasso", "Fill")
/** The room of every icon, colour and width of a writing bar, so they stand evenly at both sides of the pens; a phone gives its icons more. */
internal val BarSlot = 38.dp
/** Undo and redo are a pair, closer together. */
internal val HistorySlot = 32.dp
/** The size icons are drawn at there, beside the round colours. */
internal val BarIcon = 24.dp
/** The most pens a bar shows before its strip scrolls. */
internal const val MOST_PENS = 7

/**
 * A pen in the bar, standing in its hole of the holder ([PenHolder]): the one in use comes up a little. The holder is one piece
 * from the [first] pen to the [last], and pens and holder together stand in the middle of the bar, as the icons beside them.
 */
@Composable
internal fun StandingPen(name: String, color: Color, inUse: Boolean, lifted: Boolean = false, modifier: Modifier = Modifier, first: Boolean = false, last: Boolean = false) =
    HeldPen(name, color, inUse, lifted, modifier.size(PenSlot, EditorBarHeight), first, last)

@Composable
private fun HeldPen(name: String, color: Color, inUse: Boolean, lifted: Boolean, modifier: Modifier, first: Boolean, last: Boolean) {
    val top by animateDpAsState(if (lifted || inUse) RackEdge else RackEdge + PenRise, spring(dampingRatio = .7f, stiffness = Spring.StiffnessMediumLow), label = "pen")
    Box(modifier) {
        PenHolder(RackEdge, inUse, first, last, Modifier.fillMaxSize()) { PenArt(name, color, Modifier.offset(y = top).requiredSize(PenWide, 48.dp)) }
        if (lifted) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(22.dp).background(FolioColors.SageStrong, CircleShape), contentAlignment = Alignment.Center) {
            InkSymbol(InkIcon.MoveSideways, Modifier.size(15.dp), FolioColors.OnAccent)
        }
    }
}

/** [StandingPen] for an upright bar: the same, turned with its tip towards the page, the bar being at the right edge with [fromRight]. */
@Composable
internal fun LyingPen(name: String, color: Color, inUse: Boolean, lifted: Boolean, fromRight: Boolean, modifier: Modifier = Modifier, first: Boolean = false, last: Boolean = false) =
    Box(modifier.size(UprightBar, LyingSlot), contentAlignment = Alignment.Center) {
        HeldPen(name, color, inUse, lifted, Modifier.requiredSize(LyingSlot, UprightBar).rotate(if (fromRight) -90f else 90f), if (fromRight) last else first, if (fromRight) first else last)
    }

internal val UprightBar = 48.dp
internal val LyingSlot = 30.dp

/** The eraser, in the middle of the bar beside the pens. It works like one: tap to use it, tap again for its settings. */
@Composable
internal fun BarEraser(inUse: Boolean, tag: String, width: Dp = 48.dp, onClick: () -> Unit) {
    val label = stringResource(R.string.editor_eraser)
    val size by animateDpAsState(if (inUse) 28.dp else 25.dp, spring(dampingRatio = .7f, stiffness = Spring.StiffnessMediumLow), label = "eraser")
    Box(Modifier.testTag("action-${stableControlSlug(tag)}").width(width).height(EditorBarHeight)
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick).semantics { contentDescription = label; selected = inUse }, contentAlignment = Alignment.Center) {
        EraserArt(Modifier.size(size))
        if (inUse) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).width(20.dp).height(3.dp).background(FolioColors.SageStrong, RoundedCornerShape(3.dp)))
    }
}

/** How many pens a bar shows before its strip scrolls, with [room] for them and what stands after the last: seven wherever they fit. */
internal fun pensShown(room: Dp): Int = (room / PenSlot - 1f).toInt().coerceIn(3, MOST_PENS)

/** How wide the strip of [count] pens is when [visible] may show: all of them and what stands after the last, or half of the next one at a faded edge. */
internal fun penStrip(count: Int, visible: Int): Dp = if (count > visible) PenSlot * visible + PenSlot / 2 else PenSlot * (count + 1)

/**
 * The tools that fit, in the person's order. A tool that is on ([RailItem.active]) is always
 * among them, so it can be turned off where it is seen.
 */
@Composable
internal fun ToolStrip(items: List<RailItem>, order: List<String>, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val room = (maxWidth / ToolSlot).toInt().coerceIn(0, 6)
    val sorted = items.sortedBy { order.indexOf(it.id) }
    val on = sorted.filter { it.active }.take(room)
    val shown = (on + sorted.filterNot { it in on }.take(room - on.size)).sortedBy { order.indexOf(it.id) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        shown.forEach { item -> androidx.compose.runtime.key(item.id) { item.content() } }
    }
}

private val PenColours = listOf(0x252525, 0x2A4B9B, 0xC23B2F, 0x2F7A68, 0x7A4B9B)
private val MarkColours = listOf(0xF7D33B, 0x8FD694, 0xF7A1B8, 0x8EC5F4, 0xF9B45C)

/** Two colours nobody tells apart as dots. */
private fun alike(a: Int, b: Int) = listOf(16, 8, 0).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) < 20 }

/**
 * The pen in use, changed from the bar: its width ([width]) behind a button that shows it, and its two colours: a tap takes
 * the other one, a tap on the one in use opens the palette for it. [onAll] opens everything there is to set. Without [other]
 * (the reader) there is one colour.
 */
@Composable
internal fun QuickStyle(brush: BrushStyle, width: Boolean = true, upright: Boolean = false, other: Boolean = true, onAll: () -> Unit, onChange: (BrushStyle) -> Unit) {
    if (upright) Column(horizontalAlignment = Alignment.CenterHorizontally) { QuickStyleParts(brush, width, other, onAll, onChange) }
    else Row(verticalAlignment = Alignment.CenterVertically) { QuickStyleParts(brush, width, other, onAll, onChange) }
}

@Composable
private fun QuickStyleParts(brush: BrushStyle, width: Boolean, other: Boolean, onAll: () -> Unit, onChange: (BrushStyle) -> Unit) {
    if (width) WidthButton(brush, onAll, onChange)
    val context = LocalContext.current
    val own = remember(context) { InkColourStore(context) }
    val usual = if (brush.name == "Highlighter" || brush.name == "Marker") MarkColours else PenColours
    val rgb = brush.color and 0xFFFFFF
    val inks = (usual + InkPalette.map { it.toInt() and 0xFFFFFF }).distinct()
    // The pens have blacks of their own: the one in use takes the place of the one that looks the same.
    val same = if (rgb in inks) -1 else inks.indexOfFirst { alike(it, rgb) }
    val palette = inks.mapIndexed { index, ink -> if (index == same) rgb else ink }
    // Until a second colour is chosen, the first usual one that looks different.
    val spare = brush.spare ?: usual.first { !alike(it, rgb) }
    var choosing by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    fun ink(colour: Int) = (brush.color and 0xFF000000.toInt()) or (colour and 0xFFFFFF)
    fun choose(colour: Int) { choosing = false; onChange(brush.copy(color = ink(colour), spare = spare)) }
    fun swap() = onChange(brush.copy(color = ink(spare), spare = rgb, onSecond = !brush.onSecond))
    @Composable fun Swatch(colour: Int, tag: String, chosen: Boolean, opens: Boolean = false, onClick: () -> Unit) {
        val label = stringResource(R.string.brush_ink_color, String.format(java.util.Locale.US, "#%06X", colour))
        Box(Modifier.size(BarSlot, 44.dp).testTag(tag).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; selected = chosen }, contentAlignment = Alignment.Center) {
            val fill = Color(colour or 0xFF000000.toInt())
            // A thin ring close to the colour. The one in use has an arrow in the bar, where a tap opens the palette, and a tick in the palette.
            Box(Modifier.size(30.dp).background(if (chosen) FolioColors.SwatchLine else ChromeLine, CircleShape).padding(2.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                if (chosen) Canvas(Modifier.size(12.dp)) {
                    val mark = Path().apply {
                        if (opens) { moveTo(size.width * .12f, size.height * .32f); lineTo(size.width * .5f, size.height * .7f); lineTo(size.width * .88f, size.height * .32f) }
                        else { moveTo(size.width * .1f, size.height * .54f); lineTo(size.width * .4f, size.height * .82f); lineTo(size.width * .92f, size.height * .22f) }
                    }
                    drawPath(mark, if (fill.luminance() > .4f) FolioColors.OnPage else FolioColors.OnAccent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
    if (other && brush.onSecond) Swatch(spare, "pen-colour-other", chosen = false, onClick = ::swap)
    Box {
        Swatch(rgb, "pen-colour", chosen = true, opens = true) { choosing = true }
        DropdownMenu(choosing, { choosing = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            Column(Modifier.padding(horizontal = 12.dp).width(BarSlot * COLOURS_IN_A_ROW)) {
                palette.chunked(COLOURS_IN_A_ROW).forEachIndexed { row, colours -> Row {
                    colours.forEachIndexed { index, colour -> Swatch(colour, "quick-colour-${row * COLOURS_IN_A_ROW + index + 1}", chosen = colour == rgb) { choose(colour) } }
                } }
                // As far in as the dots above, whose places are wider than they are.
                Column(Modifier.padding(horizontal = (BarSlot - 30.dp) / 2)) {
                    MyInkColours(own, inks, brush.color, COLOURS_IN_A_ROW, listOf { ColourWheel { choosing = false; custom = true } }, ::choose)
                }
                AllPenSettings { choosing = false; onAll() }
            }
        }
    }
    if (other && !brush.onSecond) Swatch(spare, "pen-colour-other", chosen = false, onClick = ::swap)
    if (custom) BrushColorPicker(brush.color, { custom = false }, { own.add(it, inks); onChange(brush.copy(color = it, spare = spare)); custom = false }, opacity = true)
}

/** The width of the pen in use, drawn as a line that gets as thick; a tap opens the widths. */
@Composable
private fun WidthButton(brush: BrushStyle, onAll: () -> Unit, onChange: (BrushStyle) -> Unit) {
    val range = BrushCatalog.widthRange(brush.name)
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.brush_width_now, stringResource(R.string.brush_px, brush.width))
    Box {
        Box(Modifier.size(BarSlot, 44.dp).testTag("pen-width").clip(CircleShape).clickable(role = Role.Button) { open = true }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(30.dp).background(FolioColors.Well, CircleShape), contentAlignment = Alignment.Center) {
                // The root spreads the thin widths, which are the usual ones.
                val part = kotlin.math.sqrt(((brush.width - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f))
                Box(Modifier.width(17.dp).height((1.5f + part * 9f).dp).background(ChromeInk, CircleShape))
            }
        }
        DropdownMenu(open, { open = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            Column(Modifier.padding(horizontal = 12.dp).width(300.dp)) {
                val usual = brushes.firstOrNull { it.name == brush.name }?.width ?: brush.width
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(usual * .6f, usual, usual * 1.8f).map { it.coerceIn(range) }.distinct().forEachIndexed { index, width ->
                        val on = abs(brush.width - width) < .06f
                        val step = stringResource(R.string.editor_quick_width, index + 1)
                        Box(Modifier.weight(1f).height(44.dp).testTag("quick-width-${index + 1}").clip(RoundedCornerShape(10.dp)).background(if (on) FolioColors.AccentSoft else FolioColors.SurfaceRaised)
                            .clickable(role = Role.RadioButton) { onChange(brush.copy(width = width)) }.semantics { contentDescription = step; selected = on }, contentAlignment = Alignment.Center) {
                            Box(Modifier.width(36.dp).height((2 + index * 3).dp).background(if (on) FolioColors.SageStrong else ChromeInk, CircleShape))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                PenWidth(brush, onChange)
                AllPenSettings { open = false; onAll() }
            }
        }
    }
}

/** The last line of the small menus of a pen: the panel with all of it. */
@Composable
private fun AllPenSettings(onClick: () -> Unit) = Column(Modifier.padding(top = 8.dp)) {
    HorizontalDivider(color = ChromeLine)
    Row(Modifier.fillMaxWidth().height(48.dp).testTag("pen-all-settings").clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.brush_all_settings), Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
        InkSymbol(InkIcon.Next, Modifier.size(18.dp), ChromeMuted)
    }
}

/** After the person's own colours: makes another one, any there is. */
@Composable
private fun ColourWheel(onClick: () -> Unit) {
    val label = stringResource(R.string.tools_custom_color)
    Box(Modifier.size(30.dp).testTag("pen-colour-wheel").clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }
        .background(HueWheel, CircleShape).background(WheelCentre, CircleShape).border(1.dp, FolioColors.SwatchLine, CircleShape))
}

private const val COLOURS_IN_A_ROW = 7
private val HueWheel = Brush.sweepGradient(List(13) { Color.hsv(it * 30f % 360f, .85f, 1f) })
private val WheelCentre = Color.hsv(0f, 0f, 1f).let { Brush.radialGradient(listOf(it, it.copy(alpha = 0f))) }

/** What the tool in use is set to, such as "Rectangle · Outline", or null for one with nothing to set. [short] leaves out what the bar shows anyway. */
@Composable
internal fun activeToolLabel(mode: CanvasMode, erasing: Boolean, shape: ShapeKind, filled: Boolean, lasso: LassoKind, eraser: EraserMode, short: Boolean = false): String? = when (mode) {
    CanvasMode.MoveSelection -> stringResource(R.string.editor_chip_move)
    CanvasMode.Shape -> if (short) stringResource(shape.labelRes) else stringResource(R.string.editor_chip_pair, stringResource(shape.labelRes), stringResource(if (filled && shape.closed) R.string.editor_chip_filled else R.string.editor_chip_outline))
    CanvasMode.Lasso -> stringResource(when (lasso) { LassoKind.Smart -> R.string.editor_lasso_smart; LassoKind.Rectangle -> if (short) R.string.editor_lasso_rectangle else R.string.editor_chip_rectangle_selection; else -> if (short) R.string.editor_lasso_freehand else R.string.editor_chip_freehand_lasso })
    CanvasMode.Fill -> stringResource(R.string.editor_rail_fill)
    CanvasMode.Write -> if (!erasing) null else stringResource(if (!short) eraser.labelRes else when (eraser) { EraserMode.Pixel -> R.string.editor_eraser_pixel; EraserMode.Stroke -> R.string.editor_eraser_stroke; EraserMode.Lasso -> R.string.editor_eraser_lasso })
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
    Box(Modifier.padding(end = 8.dp).size(20.dp).background(Color(colour), CircleShape).border(1.dp, FolioColors.SwatchLine, CircleShape))

/** The settings of the tool in use, in the place where a pen shows its widths and colours. */
@Composable
private fun ToolOptions(label: String, colour: Int?, icon: (@Composable () -> Unit)?, onClick: () -> Unit) {
    val description = stringResource(R.string.editor_tool_options_description)
    Row(Modifier.padding(end = 4.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).testTag("tool-options").clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
        // Lit like the other tools that are on; the eraser is lit in its own place.
        .then(if (icon != null) Modifier.padding(vertical = 3.dp).background(FolioColors.AccentSoft, RoundedCornerShape(10.dp)) else Modifier).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        icon?.let { it(); Spacer(Modifier.width(8.dp)) }
        colour?.let { ColourDot(it) }
        Text(label, Modifier.widthIn(max = 220.dp).weight(1f, fill = false), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        InkSymbol(InkIcon.Tools, Modifier.size(18.dp))
    }
}

/** What each tool is for, in the order they are shown; the last group also takes a tool named in none. */
private val ToolGroups = listOf(
    R.string.editor_tools_write to listOf("Lasso", "Shapes", "Fill", "Ruler", "Laser", "Beautify", "Pan"),
    R.string.editor_tools_add to listOf("Text", "Insert", "Sticky", "Table", "Stickers", "Stamps"),
    R.string.editor_tools_page to listOf("Pages", "Page +", "Template", "Paper", "Pins", "Layers", "Page layout", "Zoom", "Paste", "Clear", "Delete page"),
    R.string.editor_more_notebook to listOf("Search", "Share", "Browser", "Rename", "Tags", "Calendar", "Recordings"),
    R.string.editor_tools_more to listOf("Ask", "Study", "Beside", "Timer", "Web", "Spelling"),
    R.string.editor_tools_settings to listOf("Gestures", "Pressure", "Drawing scale", HideTools),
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

/** Everything a notebook can do, grouped by what it is for: the tools, and what is done with the page and the notebook. */
@Composable
internal fun AllTools(items: List<RailItem>, beautify: Boolean, onBeautify: () -> Unit, onChosen: () -> Unit) {
    // Beautify keeps its menu and its setup in the bar, where it shows as soon as it is on; here it is only a switch.
    val all = items + RailItem("Beautify") { InkRailButton(InkIcon.Beautify, stringResource(R.string.editor_beautify_short), onBeautify, beautify) }
    val named = ToolGroups.flatMap { it.second }.toSet()
    ToolTiles(ToolGroups.mapIndexed { index, (title, ids) ->
        title to all.filter { it.id in ids }.sortedBy { ids.indexOf(it.id) } + if (index == ToolGroups.lastIndex) all.filter { it.id !in named } else emptyList()
    }, onChosen, Modifier.testTag("more-tools"))
}

/** The English label behind a control's test tag, whatever the app language. */
@Composable
private fun Bar(icon: InkIcon, label: Int, enabled: Boolean = true, tint: Color = ChromeInk, width: Dp = 48.dp, onClick: () -> Unit) =
    InkToolButton(icon, stringResource(label), onClick, Modifier.width(width), enabled = enabled, buttonSize = 48.dp, iconSize = if (width == HistorySlot) BarIcon else 22.dp, tint = tint, tag = rememberEnglishResources().getString(label))

@Composable
private fun History(undo: (() -> Unit)?, redo: (() -> Unit)?, width: Dp = 48.dp) {
    Bar(InkIcon.Undo, R.string.editor_undo, undo != null, width = width) { undo?.invoke() }
    Bar(InkIcon.Redo, R.string.editor_redo, redo != null, width = width) { redo?.invoke() }
}

/** The first row, where you are: back, the open notes ([tabs]) or the title, the page, and the page alone (Focus mode). [page] is -1 on an infinite canvas. */
@Composable
internal fun EditorPlaceBar(compact: Boolean, title: String, tabs: (@Composable () -> Unit)?, backLabel: String, onBack: () -> Unit, undo: (() -> Unit)?, redo: (() -> Unit)?,
    page: Int, pageCount: Int, onPage: (Int) -> Unit, onPages: () -> Unit, onAddPage: () -> Unit, onPins: () -> Unit, saveFailed: Boolean, onSaveAgain: () -> Unit, onFocus: () -> Unit,
    /** Every tag of the notebook, on it and on its writing. */ tags: List<String>, onTags: () -> Unit,
) = Row(Modifier.fillMaxWidth().height(PlaceBarHeight).background(if (compact) FolioColors.Surface else FolioColors.SurfaceRaised), verticalAlignment = Alignment.CenterVertically) {
    InkToolButton(InkIcon.Back, backLabel, onBack, buttonSize = 48.dp)
    // A phone has room for it only when it is not a narrow one.
    if (compact) { History(undo, redo); BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { if (maxWidth >= 64.dp) TagSign(tags, maxWidth, onTags) } }
    else if (tabs != null) Box(Modifier.weight(1f)) {
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = ChromeInk, onSurface = ChromeInk, surface = FolioColors.Surface, secondaryContainer = FolioBrand.SageSoft,
            surfaceVariant = FolioColors.SurfaceRaised, surfaceContainerHigh = FolioColors.SurfaceRaised, onSurfaceVariant = ChromeMuted), content = tabs)
    }
    else Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (!compact) TagSign(tags, 150.dp, onTags)
    // Close together beside the tabs, which need the room; a phone has no tabs here.
    PagePlace(if (compact) 48.dp else 34.dp, if (compact) 44.dp else 36.dp, if (compact) 48.dp else 40.dp, page, pageCount, onPage, onPages, onAddPage, onPins, saveFailed, onSaveAgain, onFocus)
}

/** The page with the ones beside it, and Focus mode. [page] is -1 on an infinite canvas. */
@Composable
internal fun PagePlace(near: Dp, number: Dp, focus: Dp, page: Int, pageCount: Int, onPage: (Int) -> Unit, onPages: () -> Unit, onAddPage: () -> Unit, onPins: () -> Unit, saveFailed: Boolean, onSaveAgain: () -> Unit, onFocus: () -> Unit) {
    if (page < 0) Bar(InkIcon.Tag, R.string.editor_canvas_pins, onClick = onPins)
    else {
        val label = stringResource(R.string.editor_page_manager_position, page + 1, pageCount)
        Bar(InkIcon.Previous, R.string.editor_previous_page, page > 0, width = near) { onPage(page - 1) }
        Box(Modifier.widthIn(min = number).height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onPages).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Text("${page + 1} / $pageCount", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1)
        }
        if (page < pageCount - 1) Bar(InkIcon.Next, R.string.editor_next_page, width = near) { onPage(page + 1) }
        else Bar(InkIcon.PlusSmall, R.string.editor_add_page, width = near, onClick = onAddPage)
    }
    if (saveFailed) Bar(InkIcon.Save, R.string.editor_save_failed_retry, tint = FolioColors.Danger, onClick = onSaveAgain)
    Bar(InkIcon.Expand, R.string.editor_focus_mode, width = focus, onClick = onFocus)
}

/** What [TopTools] has at its left: back, search and, on a phone, undo and redo, which its pens have no room for. */
@Composable
internal fun StartPlace(backLabel: String, onBack: () -> Unit, onSearch: () -> Unit, compact: Boolean, undo: (() -> Unit)?, redo: (() -> Unit)?) {
    InkToolButton(InkIcon.Back, backLabel, onBack, buttonSize = 44.dp)
    if (compact) History(undo, redo, 44.dp) else Bar(InkIcon.Search, R.string.editor_search, width = 44.dp, onClick = onSearch)
}

/** Folds the tools under the pens away in [TopTools], and back. */
@Composable
internal fun FoldTop(fold: RailFold, width: Dp) = Box(if (fold.folded) Modifier else Modifier.rotate(180f)) {
    InkToolButton(InkIcon.Down, stringResource(if (fold.folded) R.string.editor_show_tools else R.string.editor_hide_tools), { fold.folded = !fold.folded }, Modifier.testTag("top-tools-fold").width(width), buttonSize = 48.dp, iconSize = BarIcon)
}

/** How wide the bar with [penCount] pens wants to be in [TopTools]: seven pens, and room for what the tool in use is set to. */
internal fun writeBarWidth(penCount: Int): Dp = penStrip(penCount, MOST_PENS) + HistorySlot * 2 + ChromeDividerRoom * 2 + BarSlot * 4 + 112.dp

/** The second row, what you write with: the pens ([pens], told how many may show), the eraser, a few tools, the look of the pen in use and, always last, All tools. */
@Composable
internal fun EditorWriteBar(penCount: Int, compact: Boolean, writing: Boolean, brush: BrushStyle, erasing: Boolean, undo: (() -> Unit)?, redo: (() -> Unit)?, onEraser: () -> Unit, scribbleSign: @Composable () -> Unit,
    /** The Scribble to erase sign is there. */ scribbling: Boolean, /** Tools at the side that are on: they show here too, lit, and open their settings. */ on: List<RailItem>,
    optionsIcon: (@Composable () -> Unit)?, tools: List<RailItem>?, order: List<String>, allOpen: Boolean, onAll: () -> Unit, onBrush: (BrushStyle) -> Unit, onPenSettings: () -> Unit,
    options: String?, optionsColour: Int?, onOptions: () -> Unit, /** After Tools. */ end: (@Composable (Dp) -> Unit)? = null, pens: @Composable (Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth().height(EditorBarHeight).background(FolioColors.Surface)) {
    val roomy = maxWidth >= 1080.dp
    // Beside the pens a phone keeps the eraser, the Scribble to erase sign, Tools and one more tool when they are up here.
    val signs = on.take(if (compact) 2 else 4)
    val slot = if (compact) 48.dp else BarSlot
    val taken = BarSlot * signs.size + (if (scribbling) slot else 0.dp) + if (end != null) slot else 0.dp
    // What stays beside the pens: undo, redo, the eraser and Tools with the lines between them (a phone has the first two in the row above), and three tools when they are up here.
    val beside = taken + 8.dp + slot * 2 + (if (compact) 0.dp else HistorySlot * 2) + ChromeDividerRoom * (if (compact) 1 else 2) + if (tools == null) 0.dp else ChromeDividerRoom + ToolSlot * (if (compact) 1 else 3)
    // The width and two colours, beside five pens. Where they don't fit the width goes, then the colours. Their room is kept with another tool too, so the pens never move.
    val left = maxWidth - beside - penStrip(penCount, 5)
    val style = if (compact) 0 else if (left >= BarSlot * 3) 3 else if (left >= BarSlot * 2) 2 else 0
    val colours = writing && style > 0
    val shownPens = if (roomy) MOST_PENS else pensShown(maxWidth - beside - BarSlot * style)
    val eraserTag = rememberEnglishResources().getString(R.string.editor_eraser)
    Row(Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp, top = EditorBarTop), verticalAlignment = Alignment.CenterVertically) {
        if (!compact) { History(undo, redo, HistorySlot); ChromeDivider() }
        pens(shownPens)
        ChromeDivider()
        BarEraser(erasing, eraserTag, slot, onEraser)
        if (writing || erasing) scribbleSign()
        // What is left is for the settings; their name is cut before Tools loses its place.
        if (tools == null) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalRailAsSign provides true) { signs.forEach { item -> androidx.compose.runtime.key(item.id) { item.content() } } }
                if (!colours && options != null && !compact) ToolOptions(options, optionsColour, optionsIcon, onOptions)
            }
        }
        else { ChromeDivider(); ToolStrip(tools, order, Modifier.weight(1f)) }
        if (colours) QuickStyle(brush, width = style == 3, onAll = onPenSettings, onChange = onBrush)
        else if (tools != null && options != null && !compact) ToolOptions(options, optionsColour, optionsIcon, onOptions)
        InkToolButton(InkIcon.ToolCase, stringResource(R.string.editor_all_tools), onAll, Modifier.testTag("rail-add").width(slot), selected = allOpen, iconSize = BarIcon)
        end?.invoke(slot)
    }
}
