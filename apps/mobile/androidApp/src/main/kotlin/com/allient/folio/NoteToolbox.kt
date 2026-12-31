package com.allient.folio

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.items
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt

/** Every tool the toolbar can hold, by the id it has in the side rail; undo, redo and the eraser are its own. */
internal val ToolboxTools = listOf("Undo", "Redo", "Eraser", "Lasso", "Shapes", "Fill", "Laser", "Ruler", "Beautify", "Text", "Insert", "Sticky", "Table", "Stickers", "Stamps", "Pages", "Page +",
    "Template", "Layers", "Zoom", "Page layout", "Share", "Study", "Timer", "Web", "Beside", "Gestures", "Pressure")
private val defaultTools = listOf("Undo", "Redo", "Eraser")
/** On an infinite canvas these stand in for tools of pages. */
private val OnCanvas = mapOf("Pages" to "Pins", "Template" to "Paper")

@Composable
private fun toolLabel(tool: String): String = when (tool) {
    "Undo" -> stringResource(R.string.tools_tool_undo); "Redo" -> stringResource(R.string.tools_tool_redo); "Eraser" -> stringResource(R.string.tools_tool_eraser)
    else -> toolbarToolLabel(tool)
}

/** Built-in toolboxes keep their English names in preferences; names the user typed are shown as saved. */
private val builtInToolboxes = mapOf("Default" to R.string.tools_toolbox_default, "Meeting" to R.string.tools_toolbox_meeting,
    "Sketching" to R.string.tools_toolbox_sketching, "Journaling" to R.string.tools_toolbox_journaling)

@Composable
private fun toolboxName(name: String): String = builtInToolboxes[name]?.let { stringResource(it) } ?: name

/** The floating toolbar's row (horizontal) or column (vertical); both scroll when the screen is too small. */
@Composable
private fun ToolboxBar(vertical: Boolean, /** Always in sight, however many tools there are. */ end: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (vertical) Column(Modifier.width(UprightBar).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        end()
    } else Row(Modifier.height(EditorBarHeight).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { content() }
        end()
    }
}

/** The edge the floating toolbar sticks to. */
private enum class ToolbarDock(val vertical: Boolean, val alignment: Alignment) {
    Left(true, Alignment.CenterStart), Right(true, Alignment.CenterEnd), Top(false, Alignment.TopCenter), Bottom(false, Alignment.BottomCenter)
}

/** The edge nearest to [finger] within [zone] pixels of it, or null in the middle of the page. */
private fun dockAt(finger: Offset, area: Offset, zone: Float): ToolbarDock? = listOf(
    ToolbarDock.Left to finger.x, ToolbarDock.Right to area.x - finger.x,
    ToolbarDock.Top to finger.y, ToolbarDock.Bottom to area.y - finger.y,
).minBy { it.second }.takeIf { it.second < zone }?.first

/** Canvas input is never captured by the toolbar's drag handle. Positions stay within the viewport. */
@Composable
internal fun NoteToolbox(
    brushes: List<BrushStyle>, selected: BrushStyle,
    /** The pen, or the eraser, has the page, and not another tool. */ writing: Boolean, erasing: Boolean,
    onBrush: (BrushStyle) -> Unit, onBrushChange: (BrushStyle) -> Unit, onExit: () -> Unit, undo: (() -> Unit)?, redo: (() -> Unit)?, onEraser: () -> Unit,
    items: List<RailItem>, allOpen: Boolean, onAll: () -> Unit,
    onRestoreBrushes: (List<BrushStyle>) -> Unit, brushSettings: @Composable () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("note-toolbox", Context.MODE_PRIVATE) }
    var scenario by remember { mutableStateOf(prefs.getString("scenario", "Default") ?: "Default") }
    var names by remember { mutableStateOf((listOf("Default", "Meeting", "Sketching", "Journaling") + prefs.getStringSet("names", emptySet()).orEmpty().sorted()).distinct()) }
    fun toolsFor(name: String): List<String> = prefs.getString("tools-$name", null)?.split('|')?.map { if (it == "Templates") "Template" else it }?.filter { it in ToolboxTools }
        ?: when (name) { "Meeting" -> listOf("Undo", "Redo", "Lasso", "Text", "Pages"); "Sketching" -> listOf("Undo", "Redo", "Eraser", "Layers", "Shapes"); "Journaling" -> listOf("Undo", "Eraser", "Template", "Page +"); else -> defaultTools }
    var tools by remember { mutableStateOf(toolsFor(scenario)) }
    var brushNames by remember { mutableStateOf(prefs.getString("brushes-$scenario", null)?.split('|')?.filter { name -> brushes.any { it.presetId == name } } ?: brushes.map { it.presetId }) }
    var knownBrushIds by remember { mutableStateOf(brushes.map { it.presetId }.toSet()) }
    LaunchedEffect(brushes.map { it.presetId }) {
        val current = brushes.map { it.presetId }.toSet()
        brushNames = (brushNames.filter { it in current } + (current - knownBrushIds)).distinct()
        knownBrushIds = current
    }
    fun saveBrushes(name: String) {
        prefs.edit().apply { brushes.forEach { putFloat("$name-${it.presetId}-width", it.width); putInt("$name-${it.presetId}-color", it.color); putFloat("$name-${it.presetId}-sensitivity", it.sensitivity) } }.apply()
    }
    fun restoreBrushes(name: String) = brushes.map { brush -> brush.copy(
        width = prefs.getFloat("$name-${brush.presetId}-width", brush.width).coerceIn(BrushCatalog.widthRange(brush.name)),
        color = prefs.getInt("$name-${brush.presetId}-color", brush.color),
        sensitivity = prefs.getFloat("$name-${brush.presetId}-sensitivity", brush.sensitivity).coerceIn(0f, 1f)) }
    LaunchedEffect(Unit) { onRestoreBrushes(restoreBrushes(scenario)) }
    LaunchedEffect(brushes) { saveBrushes(scenario) }
    var panel by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var scale by remember { mutableFloatStateOf(prefs.getFloat("scale", 1f).coerceIn(.8f, 1.2f)) }
    fun persist() { prefs.edit().putString("tools-$scenario", tools.joinToString("|")).putString("brushes-$scenario", brushNames.joinToString("|")).putString("scenario", scenario).putFloat("scale", scale).apply() }
    // Until it is moved the bar stands at the bottom edge, in the middle (x below 0), where it covers the least.
    var position by remember { mutableStateOf(Offset(prefs.getFloat("x", -1f), prefs.getFloat("y", 0f))) }
    var floatingVertical by remember { mutableStateOf(prefs.getBoolean("vertical", false)) }
    // Dropped at an edge, the bar sticks there: upright on the left and right, flat at the top and bottom.
    var dock by remember { mutableStateOf(ToolbarDock.entries.firstOrNull { it.name == prefs.getString("dock", if (prefs.contains("x")) null else ToolbarDock.Bottom.name) }) }
    var dropTarget by remember { mutableStateOf<ToolbarDock?>(null) }
    val vertical = dock?.vertical ?: floatingVertical
    var moving by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // A tick each time an edge takes hold of the bar.
    LaunchedEffect(dropTarget) { if (dropTarget != null) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
    var barWidth by remember { mutableIntStateOf(0) }
    var barHeight by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val limitX = (with(density) { maxWidth.toPx() } - barWidth).coerceAtLeast(0f)
        val limitY = (with(density) { maxHeight.toPx() } - barHeight).coerceAtLeast(0f)
        val areaWidth = with(density) { maxWidth.toPx() }
        val areaHeight = with(density) { maxHeight.toPx() }
        val snapZone = with(density) { 56.dp.toPx() }
        fun placed(): Offset {
            val x = if (position.x < 0f) limitX / 2 else position.x.coerceIn(0f, limitX)
            val y = position.y.coerceIn(0f, limitY)
            return when (dock) {
                ToolbarDock.Left -> Offset(0f, y)
                ToolbarDock.Right -> Offset(limitX, y)
                ToolbarDock.Top -> Offset(x, 0f)
                ToolbarDock.Bottom -> Offset(x, limitY)
                null -> Offset(x, y)
            }
        }
        // The drag gesture outlives recompositions, so it reads the current bounds through this.
        val currentPlaced by rememberUpdatedState(::placed)
        val currentArea by rememberUpdatedState(Offset(areaWidth, areaHeight))
        val currentLimit by rememberUpdatedState(Offset(limitX, limitY))
        // While dragging near an edge, a pulsing outline shows where and in which direction the bar will stick.
        dropTarget?.let { target ->
            val pulse by rememberInfiniteTransition(label = "dock pulse").animateFloat(.35f, 1f,
                infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "dock pulse alpha")
            val long = maxOf(barWidth, barHeight).toFloat()
            val thick = minOf(barWidth, barHeight).toFloat()
            val width = if (target.vertical) thick else long.coerceAtMost(areaWidth)
            val height = if (target.vertical) long.coerceAtMost(areaHeight) else thick
            val x = when (target) { ToolbarDock.Left -> 0f; ToolbarDock.Right -> areaWidth - width; else -> position.x.coerceIn(0f, (areaWidth - width).coerceAtLeast(0f)) }
            val y = when (target) { ToolbarDock.Top -> 0f; ToolbarDock.Bottom -> areaHeight - height; else -> position.y.coerceIn(0f, (areaHeight - height).coerceAtLeast(0f)) }
            Box(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .size(with(density) { width.toDp() }, with(density) { height.toDp() })
                .graphicsLayer { alpha = pulse }
                .background(FolioColors.SageStrong.copy(alpha = .25f), RoundedCornerShape(24.dp))
                .border(2.dp, FolioColors.SageStrong, RoundedCornerShape(24.dp)))
        }
        val resting = placed().let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) }
        // Follows the finger exactly while dragging, and glides into place when dropped.
        val settled by animateIntOffsetAsState(resting, if (moving) snap() else spring(dampingRatio = .75f, stiffness = 500f), label = "toolbar dock")
        Surface(Modifier.offset { if (moving) resting else settled }
            .then(if (vertical) Modifier.heightIn(max = maxHeight) else Modifier.widthIn(max = maxWidth)).onSizeChanged { barWidth = it.width; barHeight = it.height },
            shape = RoundedCornerShape(if (vertical) 24.dp else 28.dp), color = FolioColors.Surface, shadowElevation = 4.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine)) {
            // Its size is the person's: everything in it grows or shrinks together.
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale), LocalRailAsIcon provides true) { ToolboxBar(vertical, end = {
                Box {
                    InkToolButton(InkIcon.More, stringResource(R.string.tools_more_toolbar_options), { panel = "more" }, tag = "More toolbar options")
                    DropdownMenu(panel == "more", { panel = null }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
                        // The toolbars there are, then what can be done with this one.
                        names.forEach { name -> DropdownMenuItem(text = { Text(toolboxName(name)) }, trailingIcon = if (name == scenario) ({ InkSymbol(InkIcon.Check, Modifier.size(18.dp), FolioColors.SageStrong) }) else null, onClick = {
                            saveBrushes(scenario); val restored = restoreBrushes(name)
                            scenario = name; tools = toolsFor(name)
                            brushNames = prefs.getString("brushes-$name", null)?.split('|')?.filter { n -> brushes.any { it.presetId == n } } ?: brushes.map { it.presetId }
                            persist(); onRestoreBrushes(restored); panel = null
                        }) }
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_save_new_toolbox)) }, onClick = { newName = ""; panel = "new" })
                        HorizontalDivider(color = ChromeLine)
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_customize_toolbar)) }, onClick = { panel = "customize" }, modifier = Modifier.testTag("toolbox-customize"))
                        DropdownMenuItem(text = { Text(stringResource(if (vertical) R.string.tools_horizontal_toolbar else R.string.tools_vertical_toolbar)) }, onClick = {
                            position = placed(); floatingVertical = !vertical; dock = null
                            prefs.edit().putFloat("x", position.x).putFloat("y", position.y).putBoolean("vertical", floatingVertical).remove("dock").apply(); panel = null
                        }, modifier = Modifier.testTag("toolbox-turn"))
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_reset_toolbar_position)) }, onClick = { position = Offset(-1f, 0f); floatingVertical = false; dock = ToolbarDock.Bottom; prefs.edit().remove("x").remove("y").remove("vertical").remove("dock").apply(); panel = null })
                    }
                }
                InkToolButton(InkIcon.ToolCase, stringResource(R.string.editor_all_tools), onAll, Modifier.testTag("focus-tools"), selected = allOpen)
            }) {
                val dragDescription = stringResource(R.string.tools_drag_toolbar)
                Box(Modifier.then(if (vertical) Modifier.width(44.dp).height(24.dp) else Modifier.width(24.dp).height(44.dp)).semantics { contentDescription = dragDescription }
                    .pointerInput(Unit) {
                        // The finger, not the bar, picks the edge: a wide bar cannot be moved far enough sideways itself.
                        var finger = Offset.Zero
                        var grab = Offset.Zero
                        detectDragGestures(
                            onDragStart = { touch ->
                                val start = currentPlaced()
                                grab = touch; finger = start + touch
                                position = start; dock?.let { floatingVertical = it.vertical }; dock = null; moving = true
                            },
                            onDragEnd = {
                                position = finger - grab
                                position = Offset(position.x.coerceIn(0f, currentLimit.x), position.y.coerceIn(0f, currentLimit.y))
                                dock = dropTarget; dropTarget = null; moving = false
                                prefs.edit().putFloat("x", position.x).putFloat("y", position.y).putString("dock", dock?.name).putBoolean("vertical", floatingVertical).apply()
                            },
                            onDragCancel = { dropTarget = null; moving = false },
                        ) { change, delta ->
                            change.consume(); finger += delta
                            position = Offset((position.x + delta.x).coerceIn(0f, currentLimit.x), (position.y + delta.y).coerceIn(0f, currentLimit.y))
                            dropTarget = dockAt(finger, currentArea, snapZone)
                        }
                    }, contentAlignment = Alignment.Center) { Text("⠿", color = ChromeMuted) }
                @Composable fun Line() = if (vertical) HorizontalDivider(Modifier.padding(vertical = 4.dp).width(24.dp), color = ChromeLine) else ChromeDivider()
                InkToolButton(InkIcon.Collapse, stringResource(R.string.tools_exit_full_screen), onExit, tag = "Exit full screen")
                Line()
                // Five pens and, when there are more, half of the next one; the rest scroll inside this strip only.
                // In the toolbox's own order, which a drag changes.
                val shown = brushNames.mapNotNull { name -> brushes.firstOrNull { it.presetId == name } }.distinctBy { it.presetId }
                val brushListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LaunchedEffect(selected.presetId) {
                    val index = shown.indexOfFirst { it.presetId == selected.presetId }
                    val visible = brushListState.layoutInfo.visibleItemsInfo
                    if (index >= 0 && visible.isNotEmpty() && (index <= visible.first().index || index >= visible.last().index))
                        brushListState.animateScrollToItem((index - 2).coerceAtLeast(0))
                }
                // Like the top bar: the drag is tracked on the strip, whose coordinates stay put while pens swap places. A long
                // press let go without moving opens that pen's settings; dragging past an end scrolls to the other pens.
                var liftedId by remember { mutableStateOf<String?>(null) }
                val currentShown by rememberUpdatedState(shown)
                val currentVertical by rememberUpdatedState(vertical)
                val currentBrush by rememberUpdatedState(onBrush)
                val stripScope = rememberCoroutineScope()
                val reorder = Modifier.pointerInput(Unit) {
                    var moved = 0f
                    fun finish() {
                        val id = liftedId ?: return
                        liftedId = null
                        if (moved < viewConfiguration.touchSlop) currentShown.firstOrNull { it.presetId == id }?.let { currentBrush(it); panel = "brush" } else persist()
                    }
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            val position = if (currentVertical) at.y else at.x
                            liftedId = brushListState.layoutInfo.visibleItemsInfo.firstOrNull { position >= it.offset && position < it.offset + it.size }?.key as? String
                            moved = 0f
                        },
                        onDragEnd = { finish() }, onDragCancel = { finish() },
                    ) { change, drag ->
                        change.consume(); moved += drag.getDistance()
                        val id = liftedId ?: return@detectDragGesturesAfterLongPress
                        val position = if (currentVertical) change.position.y else change.position.x
                        val length = if (currentVertical) size.height else size.width
                        if (position < 0f || position > length) stripScope.launch { brushListState.scrollBy(if (position < 0f) -8f else 8f) }
                        val visible = brushListState.layoutInfo.visibleItemsInfo
                        val inside = position.coerceIn(0f, length - 1f)
                        val target = visible.firstOrNull { inside >= it.offset && inside < it.offset + it.size }?.key as? String ?: return@detectDragGesturesAfterLongPress
                        val from = brushNames.indexOf(id)
                        val to = brushNames.indexOf(target)
                        if (from >= 0 && to >= 0 && from != to) {
                            // A lazy list follows the item it starts with; moving that pen would scroll the strip after it.
                            brushListState.requestScrollToItem(brushListState.firstVisibleItemIndex, brushListState.firstVisibleItemScrollOffset)
                            brushNames = brushNames.toMutableList().apply { add(to, removeAt(from)) }
                        }
                    }
                }
                val fromRight = dock == ToolbarDock.Right
                val brushItem: @Composable (BrushStyle, Modifier) -> Unit = { brush, itemModifier ->
                    val inUse = writing && selected.presetId == brush.presetId
                    val description = stringResource(R.string.tools_brush_preset_description, brushLabel(brush), stringResource(R.string.tools_decimal, brush.width))
                    val touch = itemModifier.testTag("preset-${stableControlSlug(brush.presetId)}").clickable(interactionSource = null, indication = null, role = Role.Button) { if (inUse) panel = "brush" else onBrush(brush) }
                        .semantics { contentDescription = description; this.selected = inUse }
                    if (vertical) LyingPen(brush.name, Color(brush.color), inUse, liftedId == brush.presetId, fromRight, touch, first = brush === shown.first(), last = brush === shown.last())
                    else StandingPen(brush.name, Color(brush.color), inUse, liftedId == brush.presetId, touch, first = brush === shown.first(), last = brush === shown.last())
                }
                val slots = if (shown.size > 5) 5.5f else shown.size.coerceAtLeast(1).toFloat()
                if (vertical) androidx.compose.foundation.lazy.LazyColumn(Modifier.width(UprightBar).height(LyingSlot * slots).then(reorder),
                    state = brushListState, userScrollEnabled = liftedId == null) { items(shown, key = { it.presetId }) { brushItem(it, Modifier.animateItem()) } }
                else androidx.compose.foundation.lazy.LazyRow(Modifier.width(PenSlot * slots).height(EditorBarHeight).horizontalFadeEdges(brushListState, shown.size > 5, fade = 18.dp).then(reorder),
                    state = brushListState, userScrollEnabled = liftedId == null) { items(shown, key = { it.presetId }) { brushItem(it, Modifier.animateItem()) } }
                Line()
                // As in the top bar: the eraser beside the pens, then what the pen in use is set to.
                if ("Eraser" in tools) BarEraser(erasing, "Eraser", onClick = onEraser)
                if (writing) QuickStyle(selected, upright = vertical, onAll = { panel = "brush" }, onChange = onBrushChange)
                Line()
                tools.forEach { tool -> key(tool) { when (tool) {
                    "Eraser" -> {}
                    "Undo" -> InkToolButton(InkIcon.Undo, toolLabel(tool), { undo?.invoke() }, enabled = undo != null, tag = tool)
                    "Redo" -> InkToolButton(InkIcon.Redo, toolLabel(tool), { redo?.invoke() }, enabled = redo != null, tag = tool)
                    else -> (items.firstOrNull { it.id == tool } ?: items.firstOrNull { it.id == OnCanvas[tool] })?.content?.invoke()
                } } }
            } }
        }
    }
    if (panel == "brush") ToolDialog(stringResource(R.string.tools_brush_options), { panel = null }, tall = true, tag = "Brush options") { brushSettings() }
    if (panel == "new") AlertDialog(onDismissRequest = { panel = null }, title = { Text(stringResource(R.string.tools_save_toolbox)) }, text = {
        OutlinedTextField(newName, { newName = it }, label = { Text(stringResource(R.string.tools_name)) }, singleLine = true)
    }, confirmButton = { TextButton(enabled = newName.trim().isNotEmpty() && newName.trim() !in names, onClick = {
        scenario = newName.trim(); saveBrushes(scenario); names = names + scenario; prefs.edit().putStringSet("names", names.toSet()).apply(); persist(); panel = null
    }) { Text(stringResource(R.string.tools_save)) } }, dismissButton = { TextButton(onClick = { panel = null }) { Text(stringResource(R.string.tools_cancel)) } })
    if (panel == "customize") ToolDialog(stringResource(R.string.tools_customize_toolbar_named, toolboxName(scenario)), { panel = null }, tall = true, tag = "Customize toolbar", footer = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ tools = defaultTools; brushNames = brushes.map { it.presetId }; scale = 1f; persist() }) { Text(stringResource(R.string.tools_reset)) }
            TextButton({ panel = null }) { Text(stringResource(R.string.tools_done)) }
        }
    }) {
        Text(stringResource(R.string.tools_size), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
        LineSlider(scale, .8f..1.2f, stringResource(R.string.tools_size)) { scale = it; persist() }
        ToolboxChoices(stringResource(R.string.tools_brushes), brushNames, brushes.map { it.presetId }, { brushNames = it }, ::persist) { id ->
            brushes.firstOrNull { it.presetId == id }?.let { BrushGlyph(it.name, it.color, Modifier.size(24.dp, 34.dp)); brushLabel(it) }.orEmpty()
        }
        ToolboxChoices(stringResource(R.string.tools_tools), tools, ToolboxTools, { tools = it }, ::persist) { toolLabel(it) }
    }
}

/** What the toolbar holds, dragged by the grip into its order, and under it what it could hold. [face] draws the picture of one, if any, and gives its name. */
@Composable
private fun ToolboxChoices(title: String, chosen: List<String>, all: List<String>, onChosen: (List<String>) -> Unit, onSave: () -> Unit, face: @Composable (String) -> String) {
    @Composable fun RowScope.Choice(id: String) {
        val name = face(id)
        Text(name, Modifier.weight(1f).padding(start = 8.dp), fontSize = 14.sp, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Switch(id in chosen, { on -> onChosen(if (on) chosen + id else chosen - id); onSave() }, Modifier.testTag("toolbox-has-${stableControlSlug(id)}").semantics { contentDescription = name })
    }
    Text(title, Modifier.padding(top = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
    val present = chosen.filter { it in all }
    ReorderableToolList(present, present, onChosen, onSave) { Choice(it) }
    all.filterNot { it in chosen }.forEach { id -> key(id) { Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 44.dp), verticalAlignment = Alignment.CenterVertically) { Choice(id) } } }
}
