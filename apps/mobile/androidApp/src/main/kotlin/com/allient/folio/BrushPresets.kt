package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import java.util.UUID

/** Brush presets in the `editor` preferences, shared by every screen that draws with notebook pens. */
internal class BrushPresetStore(private val prefs: SharedPreferences) {
    /** [options] keeps the saved (creation) order; [presets] is the brush bar order. */
    class Snapshot(val options: List<BrushStyle>, val presets: List<BrushStyle>)

    fun load(): Snapshot {
        val legacy = brushes.filterNot { it.eraser }.map { brush ->
            val width = prefs.getFloat("brush-${brush.name}-width", brush.width)
            brush.copy(width = if (width.isFinite()) width.coerceIn(.5f, 32f) else brush.width,
                color = prefs.getInt("brush-${brush.name}-color", brush.color))
        }
        // A new install starts with four pens; whoever wrote with an older version keeps every one of theirs.
        val first = if (brushes.any { prefs.contains("brush-${it.name}-width") }) legacy else STARTERS.map { name -> legacy.first { it.name == name } }
        val options = runCatching {
            val json = org.json.JSONArray(prefs.getString("brush-presets-v2", "[]"))
            (0 until json.length()).map { index -> val item = json.getJSONObject(index)
                val type = brushes.first { it.name == item.getString("type") && !it.eraser }
                type.copy(width = item.getDouble("width").toFloat().coerceIn(BrushCatalog.widthRange(type.name)), color = item.getInt("color"),
                    sensitivity = item.optDouble("sensitivity", .5).toFloat().coerceIn(0f, 1f), presetId = item.getString("id"), label = item.optString("label", type.name),
                    texture = item.optDouble("texture", .65).toFloat(), grain = item.optDouble("grain", 1.0).toFloat(),
                    angle = item.optDouble("angle", 0.0).toFloat(), variant = item.optString("variant", ""),
                    spare = if (item.has("spare")) item.getInt("spare") and 0xFFFFFF else null, onSecond = item.optBoolean("onSecond"))
            }.distinctBy { it.presetId }.ifEmpty { first }
        }.getOrDefault(legacy)
        val ids = (0 until options.size).mapNotNull { prefs.getString("brush-preset-id-$it", null) }
        val ordered = (ids.mapNotNull { id -> options.firstOrNull { it.presetId == id } } + options.filter { brush -> ids.none { it == brush.presetId } }).distinctBy { it.presetId }
        return Snapshot(options, ordered)
    }

    private companion object { val STARTERS = listOf("Pen", "Fountain pen", "Pencil", "Highlighter") }

    fun save(options: List<BrushStyle>, presets: List<BrushStyle>) {
        prefs.edit().apply {
            putString("brush-presets-v2", org.json.JSONArray().apply { options.forEach { brush -> put(org.json.JSONObject().apply {
                put("id", brush.presetId); put("type", brush.name); put("label", brush.label); put("width", brush.width); put("color", brush.color); put("sensitivity", brush.sensitivity)
                put("texture", brush.texture); put("grain", brush.grain); put("angle", brush.angle); put("variant", brush.variant)
                brush.spare?.let { put("spare", it); put("onSecond", brush.onSecond) }
            }) } }.toString())
            options.forEach { putFloat("brush-${it.name}-width", it.width); putInt("brush-${it.name}-color", it.color) }
            presets.forEachIndexed { index, brush -> putString("brush-preset-id-$index", brush.presetId); putString("brush-preset-$index", brush.name) }
        }.apply()
    }
}

/** Compose state for the shared brush presets. Screen-only state (tool mode, last pen) stays with the screen. */
@Stable
internal class BrushPresetsState(private val store: BrushPresetStore) {
    private val initial = store.load()
    var options by mutableStateOf(initial.options); private set
    var presets by mutableStateOf(initial.presets); private set
    /** The brush in use; a screen may also put a non-preset brush (the eraser) here. */
    var selected by mutableStateOf(initial.options.first())

    fun update(brush: BrushStyle) {
        selected = brush
        options = options.map { if (it.presetId == brush.presetId) brush else it }
        presets = presets.map { if (it.presetId == brush.presetId) brush else it }
    }

    /** Changes a pen without putting it in use. */
    fun change(brush: BrushStyle) { val inUse = selected; update(brush); if (inUse.presetId != brush.presetId) selected = inUse }

    /** Adds an independent copy of [source], selects it and returns it. */
    fun add(source: BrushStyle): BrushStyle {
        val added = source.copy(presetId = UUID.randomUUID().toString(), label = "${source.name} ${options.count { it.name == source.name } + 1}")
        options = options + added; presets = presets + added; selected = added
        return added
    }

    /** Deletes the selected preset; returns false (and changes nothing) when it is the last one. */
    fun delete(): Boolean = remove(selected.presetId)

    /** Takes pen [id] off the bar. The pen in use stays in use unless it is that one. */
    fun remove(id: String): Boolean {
        if (options.size <= 1 || options.none { it.presetId == id }) return false
        options = options.filterNot { it.presetId == id }; presets = presets.filterNot { it.presetId == id }
        if (options.none { it.presetId == selected.presetId } && !selected.eraser) selected = presets.firstOrNull() ?: options.first()
        return true
    }

    /** Puts another pen at the end of the bar, like [source] or the one in use, without changing what is in use. */
    fun addCopy(source: BrushStyle? = null) { val inUse = selected; add(source ?: if (inUse.eraser) presets.first() else inUse); selected = inUse }

    /** The bar's pens in the order of [ids]. */
    fun arrange(ids: List<String>) { presets = presets.sortedBy { ids.indexOf(it.presetId) } }

    /** Moves preset [id] one slot in [direction] on the bar; false when it is already at that end. */
    fun move(id: String, direction: Int): Boolean {
        val next = reorderByDrag(presets, id, direction, BrushStyle::presetId)
        if (next === presets) return false
        presets = next
        return true
    }

    fun restore(restored: List<BrushStyle>) {
        options = restored; presets = restored
        if (!selected.eraser) selected = restored.firstOrNull { it.presetId == selected.presetId } ?: restored.first()
    }

    fun save() = store.save(options, presets)
}

/** Loads the presets when first composed (or when [key] changes) and saves every change. */
@Composable
internal fun rememberBrushPresetsState(prefs: SharedPreferences, key: Any? = null): BrushPresetsState {
    val state = remember(prefs, key) { BrushPresetsState(BrushPresetStore(prefs)) }
    LaunchedEffect(state, state.options, state.presets) { state.save() }
    return state
}

/**
 * The pens standing in the top bar: at most [maxVisible]; when there are more, half of the next one shows at a faded edge
 * and the strip scrolls; [edit] stands after the last one. A long press lifts a pen: letting go opens its [settings] (like the reader),
 * moving it reorders. Tapping the selected preset again (when [reselectOpensSettings]) also toggles the settings.
 */
@Composable
internal fun BrushPresetBar(
    presets: List<BrushStyle>, selectedId: String, highlighted: Boolean, reselectOpensSettings: Boolean, maxVisible: Int,
    settingsOpen: Boolean, onSettingsOpenChange: (Boolean) -> Unit, onSelect: (BrushStyle) -> Unit,
    onMove: (id: String, direction: Int) -> Boolean, edit: @Composable () -> Unit, modifier: Modifier = Modifier,
    settings: @Composable () -> Unit,
) {
    Box(modifier) {
        val listState = rememberLazyListState()
        // Reordering is tracked on the strip, whose coordinates stay put while pens swap places: the lifted pen moves to
        // the slot under the finger. A long press let go without moving opens that pen's settings.
        var liftedId by remember { mutableStateOf<String?>(null) }
        val currentPresets by rememberUpdatedState(presets)
        val currentSelect by rememberUpdatedState(onSelect)
        val currentSettings by rememberUpdatedState(onSettingsOpenChange)
        val currentMove by rememberUpdatedState(onMove)
        fun presetAt(x: Float) = listState.layoutInfo.visibleItemsInfo.firstOrNull { x >= it.offset && x < it.offset + it.size }?.key as? String
        val reorder = Modifier.pointerInput(Unit) {
            var moved = 0f
            detectDragGesturesAfterLongPress(
                onDragStart = { at -> liftedId = presetAt(at.x); moved = 0f },
                onDragEnd = { finishLift(liftedId, moved < viewConfiguration.touchSlop, currentPresets, currentSelect, currentSettings); liftedId = null },
                onDragCancel = { finishLift(liftedId, moved < viewConfiguration.touchSlop, currentPresets, currentSelect, currentSettings); liftedId = null },
            ) { change, drag ->
                change.consume(); moved += drag.getDistance()
                val id = liftedId ?: return@detectDragGesturesAfterLongPress
                val target = presetAt(change.position.x) ?: return@detectDragGesturesAfterLongPress
                val from = currentPresets.indexOfFirst { it.presetId == id }
                val to = currentPresets.indexOfFirst { it.presetId == target }
                if (from >= 0 && to >= 0 && from != to) {
                    // A lazy list follows the item it starts with; moving that pen would scroll the strip after it.
                    listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                    currentMove(id, if (to > from) 1 else -1)
                }
            }
        }
        LaunchedEffect(selectedId) {
            val index = presets.indexOfFirst { it.presetId == selectedId }
            val visible = listState.layoutInfo.visibleItemsInfo
            if (index >= 0 && visible.isNotEmpty() && (index <= visible.first().index || index >= visible.last().index))
                listState.animateScrollToItem((index - 2).coerceAtLeast(0))
        }
        val scrollable = listState.canScrollBackward || listState.canScrollForward
        LazyRow(Modifier.width(penStrip(presets.size, maxVisible)).height(EditorBarHeight).horizontalFadeEdges(listState, scrollable, fade = 18.dp).then(reorder),
            state = listState, userScrollEnabled = liftedId == null) {
            items(presets, key = { it.presetId }) { brush ->
                PenPreset(brush, highlighted && selectedId == brush.presetId, lifted = liftedId == brush.presetId, modifier = Modifier.animateItem(), first = brush === presets.first(), last = brush === presets.last()) {
                    if (selectedId == brush.presetId && reselectOpensSettings) onSettingsOpenChange(!settingsOpen) else onSelect(brush)
                }
            }
            item(key = "edit") { edit() }
        }
        DropdownMenu(settingsOpen, onDismissRequest = { onSettingsOpenChange(false) },
            modifier = Modifier.semantics { testTagsAsResourceId = true }.penPressureFilter().width(400.dp).heightIn(max = 900.dp)) { settings() }
    }
}

/** One pen of the bar. Its width and type are read out, not printed: the drawing and its colour tell pens apart. */
@Composable
private fun PenPreset(brush: BrushStyle, inUse: Boolean, lifted: Boolean, modifier: Modifier, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.tools_brush_preset_description, brush.name, stringResource(R.string.tools_decimal, brush.width))
    // No press, hover or focus overlay: it could stay on a pen and look like a second selection.
    StandingPen(brush.name, Color(brush.color), inUse, lifted, modifier.testTag("preset-${stableControlSlug(brush.presetId)}")
        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick).semantics { contentDescription = description; selected = inUse }, first, last)
}

/** Ends a long press on the strip: let go without moving, it picks that pen and opens its settings. */
private fun finishLift(id: String?, stayed: Boolean, presets: List<BrushStyle>, onSelect: (BrushStyle) -> Unit, onSettings: (Boolean) -> Unit) {
    if (id == null || !stayed) return
    val brush = presets.firstOrNull { it.presetId == id } ?: return
    onSelect(brush); onSettings(true)
}
