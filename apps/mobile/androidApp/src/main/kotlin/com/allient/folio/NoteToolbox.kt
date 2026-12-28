package com.allient.folio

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

private val toolboxTools = linkedMapOf(
    "Undo" to InkIcon.Undo, "Redo" to InkIcon.Redo, "Eraser" to InkIcon.Eraser,
    "Shapes" to InkIcon.Shapes, "Lasso" to InkIcon.Lasso, "Layers" to InkIcon.Layers,
    "Templates" to InkIcon.Template, "Pressure" to InkIcon.Pressure, "Zoom" to InkIcon.Zoom,
    "Text" to InkIcon.Text, "Insert" to InkIcon.Insert, "Page +" to InkIcon.AddPage,
    "Pages" to InkIcon.PageGrid, "Share" to InkIcon.Share, "Gestures" to InkIcon.Hand,
    "Table" to InkIcon.Table, "Stickers" to InkIcon.Sticker, "Sticky" to InkIcon.Sticky, "Ruler" to InkIcon.Ruler, "Laser" to InkIcon.Laser,
)
private val defaultTools = listOf("Undo", "Redo", "Eraser")

/** Tool ids are saved in preferences and sent to the editor; only their labels are translated. */
@StringRes private fun toolLabel(tool: String): Int = when (tool) {
    "Undo" -> R.string.tools_tool_undo; "Redo" -> R.string.tools_tool_redo; "Eraser" -> R.string.tools_tool_eraser
    "Shapes" -> R.string.tools_tool_shapes; "Lasso" -> R.string.tools_tool_lasso; "Layers" -> R.string.tools_tool_layers
    "Templates" -> R.string.tools_tool_templates; "Pressure" -> R.string.tools_tool_pressure; "Zoom" -> R.string.tools_tool_zoom
    "Text" -> R.string.tools_tool_text; "Insert" -> R.string.tools_tool_insert; "Page +" -> R.string.tools_tool_add_page
    "Pages" -> R.string.tools_tool_pages; "Share" -> R.string.tools_tool_share; "Gestures" -> R.string.tools_tool_gestures
    "Table" -> R.string.tools_tool_table; "Stickers" -> R.string.tools_tool_stickers; "Sticky" -> R.string.tools_tool_sticky
    "Laser" -> R.string.tools_laser
    else -> R.string.tools_tool_ruler
}

/** Built-in toolboxes keep their English names in preferences; names the user typed are shown as saved. */
private val builtInToolboxes = mapOf("Default" to R.string.tools_toolbox_default, "Meeting" to R.string.tools_toolbox_meeting,
    "Sketching" to R.string.tools_toolbox_sketching, "Journaling" to R.string.tools_toolbox_journaling)

@Composable
private fun toolboxName(name: String): String = builtInToolboxes[name]?.let { stringResource(it) } ?: name

/** The floating toolbar's row (horizontal) or column (vertical); both scroll when the screen is too small. */
@Composable
private fun ToolboxBar(vertical: Boolean, content: @Composable () -> Unit) {
    if (vertical) Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    else Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { content() }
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
    brushes: List<BrushStyle>, selected: BrushStyle, onBrush: (BrushStyle) -> Unit,
    onExit: () -> Unit, onAction: (String) -> Unit, canUndo: Boolean, canRedo: Boolean,
    onRestoreBrushes: (List<BrushStyle>) -> Unit,
    brushSettings: @Composable () -> Unit,
    widthMillimetres: (BrushStyle) -> Float,
    laserButton: @Composable () -> Unit,
    // While the laser is on it is the tool in use, so no pen shows as selected.
    laserOn: Boolean,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("note-toolbox", Context.MODE_PRIVATE) }
    var scenario by remember { mutableStateOf(prefs.getString("scenario", "Default") ?: "Default") }
    var names by remember { mutableStateOf((listOf("Default", "Meeting", "Sketching", "Journaling") + prefs.getStringSet("names", emptySet()).orEmpty().sorted()).distinct()) }
    fun toolsFor(name: String): List<String> = prefs.getString("tools-$name", null)?.split('|')?.filter { it in toolboxTools }
        ?: when (name) { "Meeting" -> listOf("Undo", "Redo", "Lasso", "Text", "Pages"); "Sketching" -> listOf("Undo", "Redo", "Eraser", "Layers", "Shapes"); "Journaling" -> listOf("Undo", "Eraser", "Templates", "Page +"); else -> defaultTools }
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
            ToolboxBar(vertical) {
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
                InkToolButton(InkIcon.Collapse, stringResource(R.string.tools_exit_full_screen), onExit, tag = "Exit full screen")
                // Marks where the pens start; the matching line after them is below.
                if (vertical) HorizontalDivider(Modifier.padding(vertical = 3.dp).width(24.dp), color = ChromeLine) else ChromeDivider()
                // At most five brushes are visible; extra presets scroll inside this strip only.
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
                val brushItem: @Composable (BrushStyle, Modifier) -> Unit = { brush, itemModifier ->
                    BrushPreset(brushLabel(brush), widthMillimetres(brush), brush.color, !laserOn && !selected.eraser && selected.presetId == brush.presetId, scale = scale,
                        id = brush.presetId, glyph = brush.label, verticalDrag = vertical, onClick = {
                        if (!laserOn && !selected.eraser && selected.presetId == brush.presetId) panel = "brush" else onBrush(brush)
                    }, lifted = liftedId == brush.presetId, reorderable = false, modifier = itemModifier)
                }
                if (vertical) androidx.compose.foundation.lazy.LazyColumn(Modifier.width((32f * scale).dp).height((36f * shown.size.coerceIn(1, 5) - 4f).dp).then(reorder),
                    state = brushListState, userScrollEnabled = shown.size > 5 && liftedId == null, verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) { items(shown, key = { it.presetId }) { brushItem(it, Modifier.animateItem()) } }
                else androidx.compose.foundation.lazy.LazyRow(Modifier.width(((32f * scale + 4f) * shown.size.coerceIn(1, 5) - 4f).dp).height(36.dp)
                    .horizontalFadeEdges(brushListState, shown.size > 5).then(reorder),
                    state = brushListState, userScrollEnabled = shown.size > 5 && liftedId == null, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) { items(shown, key = { it.presetId }) { brushItem(it, Modifier.animateItem()) } }
                if (vertical) HorizontalDivider(Modifier.padding(vertical = 3.dp).width(24.dp), color = ChromeLine) else ChromeDivider()
                tools.forEach { tool -> if (tool == "Laser") laserButton() else InkToolButton(toolboxTools.getValue(tool), stringResource(toolLabel(tool)), { onAction(tool) },
                    enabled = when(tool) { "Undo" -> canUndo; "Redo" -> canRedo; else -> true }, tag = tool) }
                Box {
                    InkToolButton(InkIcon.More, stringResource(R.string.tools_more_toolbar_options), { panel = "more" }, tag = "More toolbar options")
                    DropdownMenu(panel == "more", { panel = null }, modifier = Modifier.penPressureFilter()) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_brush_options)) }, onClick = { panel = "brush" })
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_customize_toolbar)) }, onClick = { panel = "customize" })
                        DropdownMenuItem(text = { Text(stringResource(if (vertical) R.string.tools_horizontal_toolbar else R.string.tools_vertical_toolbar)) }, onClick = {
                            position = placed(); floatingVertical = !vertical; dock = null
                            prefs.edit().putFloat("x", position.x).putFloat("y", position.y).putBoolean("vertical", floatingVertical).remove("dock").apply(); panel = null
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_reset_toolbar_position)) }, onClick = { position = Offset(-1f, 0f); floatingVertical = false; dock = ToolbarDock.Bottom; prefs.edit().remove("x").remove("y").remove("vertical").remove("dock").apply(); panel = null })
                    }
                }
                Box {
                    InkToolButton(InkIcon.Tools, stringResource(R.string.tools_toolbox_named, toolboxName(scenario)), { panel = "toolbox" }, tag = "ToolBox: $scenario")
                    DropdownMenu(panel == "toolbox", { panel = null }, modifier = Modifier.penPressureFilter()) {
                        names.forEach { name -> DropdownMenuItem(text = { Text(if (name == scenario) "✓ ${toolboxName(name)}" else toolboxName(name)) }, onClick = {
                            saveBrushes(scenario); val restored = restoreBrushes(name)
                            scenario = name; tools = toolsFor(name)
                            brushNames = prefs.getString("brushes-$name", null)?.split('|')?.filter { n -> brushes.any { it.presetId == n } } ?: brushes.map { it.presetId }
                            persist(); onRestoreBrushes(restored); panel = null
                        }) }
                        DropdownMenuItem(text = { Text(stringResource(R.string.tools_save_new_toolbox)) }, onClick = { newName = ""; panel = "new" })
                    }
                }
            }
        }
    }
    if (panel == "brush") ToolDialog(stringResource(R.string.tools_brush_options), { panel = null }, expanded = true, tag = "Brush options") { brushSettings() }
    if (panel == "new") AlertDialog(onDismissRequest = { panel = null }, title = { Text(stringResource(R.string.tools_save_toolbox)) }, text = {
        OutlinedTextField(newName, { newName = it }, label = { Text(stringResource(R.string.tools_name)) }, singleLine = true)
    }, confirmButton = { TextButton(enabled = newName.trim().isNotEmpty() && newName.trim() !in names, onClick = {
        scenario = newName.trim(); saveBrushes(scenario); names = names + scenario; prefs.edit().putStringSet("names", names.toSet()).apply(); persist(); panel = null
    }) { Text(stringResource(R.string.tools_save)) } }, dismissButton = { TextButton(onClick = { panel = null }) { Text(stringResource(R.string.tools_cancel)) } })
    if (panel == "customize") AlertDialog(onDismissRequest = { panel = null }, title = { Text(stringResource(R.string.tools_customize_toolbar_named, toolboxName(scenario))) }, text = {
        Column(Modifier.heightIn(max = 520.dp).verticalScrollCompat()) {
            Text(stringResource(R.string.tools_size), fontSize = 13.sp)
            Slider(scale, { scale = it; persist() }, valueRange = .8f..1.2f)
            Text(stringResource(R.string.tools_brushes), fontSize = 14.sp)
            brushes.forEach { brush -> Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(brush.presetId in brushNames, { checked -> brushNames = if (checked) brushNames + brush.presetId else brushNames - brush.presetId; persist() })
                BrushGlyph(brush.name, brush.color, Modifier.size(22.dp, 26.dp)); Text(brushLabel(brush), Modifier.padding(start = 8.dp), fontSize = 13.sp)
            } }
            Text(stringResource(R.string.tools_tools_reorder), fontSize = 14.sp)
            (tools + toolboxTools.keys.filterNot { it in tools }).forEach { tool -> Row(verticalAlignment = Alignment.CenterVertically) {
                val label = stringResource(toolLabel(tool))
                Checkbox(tool in tools, { checked -> tools = if (checked) tools + tool else tools - tool; persist() })
                Text(label, Modifier.weight(1f), fontSize = 13.sp)
                if (tool in tools) {
                    val upDescription = stringResource(R.string.tools_move_tool_up, label)
                    val downDescription = stringResource(R.string.tools_move_tool_down, label)
                    TextButton(enabled = tools.indexOf(tool) > 0, onClick = { val list = tools.toMutableList(); val i = list.indexOf(tool); list.add(i - 1, list.removeAt(i)); tools = list; persist() },
                        modifier = Modifier.semantics { contentDescription = upDescription }) { Text("↑") }
                    TextButton(enabled = tools.indexOf(tool) < tools.lastIndex, onClick = { val list = tools.toMutableList(); val i = list.indexOf(tool); list.add(i + 1, list.removeAt(i)); tools = list; persist() },
                        modifier = Modifier.semantics { contentDescription = downDescription }) { Text("↓") }
                }
            } }
            Text(stringResource(R.string.tools_always_available), fontSize = 11.sp, color = ChromeMuted)
        }
    }, confirmButton = { TextButton(onClick = { panel = null }) { Text(stringResource(R.string.tools_done)) } }, dismissButton = { TextButton(onClick = { tools = defaultTools; brushNames = brushes.map { it.presetId }; scale = 1f; persist() }) { Text(stringResource(R.string.tools_reset)) } })
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier = this.verticalScroll(rememberScrollState())
