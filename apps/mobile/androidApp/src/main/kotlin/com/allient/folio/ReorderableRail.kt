package com.allient.folio

import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/** One tool of the bar; [id] stays English because the saved order uses it. [active] while the tool is on. */
internal class RailItem(val id: String, val active: Boolean = false, val content: @Composable () -> Unit)

private val RailItemHeight = 51.dp // InkRailButton's height
private const val OrderKey = "railOrder"

/** Every rail button in default order, including those a notebook or the user's settings hide. */
private val RailIds = listOf("Lasso", "Shapes", "Text", "Insert", "Web", "Beside", "Sticky", "Study", "Ask", "Stamps", "Stickers", "Table", "Ruler", "Laser", "Beautify", "Fill", "Timer",
    "Template", "Paper", "Pins", "Pan", "Layers", "Zoom", "Page layout", "Pages", "Page +", "Share", "Gestures", "Pressure", HideTools)

/** Folds the side rail away. Last, until the person moves it. */
internal const val HideTools = "Hide tools"

/**
 * The tools the bar shows. A new bar is short and follows the person's field ([Professions.toolbar]); a bar saved before a
 * tool existed gets it once, then follows the user's choice.
 */
internal fun initialToolbarTools(saved: Set<String>?, blocksAdded: Boolean, laserAdded: Boolean, pagesAdded: Boolean, studyAdded: Boolean = true,
                                 stampsAdded: Boolean = true, profession: String = Professions.UNSET, beautifyAdded: Boolean = true, hideAdded: Boolean = true, askAdded: Boolean = true): Set<String> {
    if (saved == null) return Professions.toolbar(profession).toSet() + HideTools + (if (AssistantState.offered) setOf("Ask") else emptySet())
    return (if (blocksAdded) saved else saved + setOf("Table", "Stickers", "Sticky", "Ruler"))
        .let { if (laserAdded) it else it + "Laser" }.let { if (pagesAdded) it else it + "Pages" }
        .let { if (studyAdded) it else it + "Study" }.let { if (stampsAdded) it else it + "Stamps" }
        .let { if (beautifyAdded) it else it + "Beautify" }.let { if (hideAdded) it else it + HideTools }.let { if (askAdded || !AssistantState.offered) it else it + "Ask" }
}

internal fun readRailOrder(preferences: SharedPreferences): List<String> {
    val saved = preferences.getString(OrderKey, null)?.split('|').orEmpty()
    val order = mergedOrder(saved, RailIds)
    return if (HideTools in saved) order else order - HideTools + HideTools
}

internal fun saveRailOrder(preferences: SharedPreferences, order: List<String>) = preferences.edit().putString(OrderKey, order.joinToString("|")).apply()

private fun List<String>.moved(id: String, over: String): List<String> {
    val target = indexOf(over)
    return toMutableList().apply { remove(id); add(target, id) }
}

/** The saved order, with buttons it doesn't know placed after the button they follow by default. */
private fun mergedOrder(saved: List<String>, defaults: List<String>): List<String> {
    val order = saved.filter { it in defaults }.distinct().toMutableList()
    defaults.forEachIndexed { index, id -> if (id !in order) order.add(order.indexOf(defaults.getOrNull(index - 1)) + 1, id) }
    return order
}

/**
 * The side rail's buttons in the user's order. A long press on one starts reorder mode: every button shows a grip,
 * dragging moves it (the rail scrolls near its ends) and Done, or Back, leaves the mode. [footer] stays at the bottom.
 * [order] holds every button, including the ones [items] hides right now, so they keep their place.
 */
@Composable
internal fun ColumnScope.ReorderableRail(order: List<String>, items: List<RailItem>, onOrder: (List<String>) -> Unit, onSave: () -> Unit,
    footer: @Composable () -> Unit) {
    val currentOrder by rememberUpdatedState(order)
    val currentOnOrder by rememberUpdatedState(onOrder)
    val currentOnSave by rememberUpdatedState(onSave)
    var arranging by remember { mutableStateOf(false) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    val scroll = rememberScrollState()
    val itemPx = with(LocalDensity.current) { RailItemHeight.toPx() }
    val haptics = LocalHapticFeedback.current
    val shown = items.sortedBy { order.indexOf(it.id) }
    val currentShown by rememberUpdatedState(shown.map { it.id })
    BackHandler(arranging) { arranging = false }

    /** Moves the dragged button to the slot under the finger. */
    fun follow() {
        val id = dragged ?: return
        val over = currentShown.getOrNull(((fingerY + scroll.value) / itemPx).toInt().coerceIn(0, currentShown.lastIndex)) ?: return
        if (over == id) return
        currentOnOrder(currentOrder.moved(id, over))
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    var viewport by remember { mutableIntStateOf(0) }
    LaunchedEffect(dragged) {
        while (dragged != null) withFrameMillis { }.also {
            val step = when { fingerY < itemPx / 2 -> -itemPx / 8; fingerY > viewport - itemPx / 2 -> itemPx / 8; else -> 0f }
            if (step != 0f && scroll.scrollBy(step) != 0f) follow()
        }
    }

    Box(Modifier.weight(1f).clipToBounds().onSizeChanged { viewport = it.height }.pointerInput(Unit) {
        // Tracked here, not on the button, which moves under the finger; the initial pass wins over its tap and the scroll.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val id = currentShown.getOrNull(((down.position.y + scroll.value) / itemPx).toInt()) ?: return@awaitEachGesture
            if (!arranging) {
                // Null after the timeout means the finger stayed put: a long press.
                val letGo = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (letGo != null) return@awaitEachGesture
                arranging = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            } else down.consume()
            fingerY = down.position.y
            dragged = id
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    if (!change.pressed) break
                    fingerY = change.position.y
                    follow()
                }
            } finally {
                dragged = null
                currentOnSave()
            }
        }
    }) {
        Column(Modifier.verticalScroll(scroll)) {
            shown.forEachIndexed { index, item ->
                key(item.id) {
                    val lifted = dragged == item.id
                    Box(Modifier.testTag("rail-slot-${item.id}").zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            if (lifted) { translationY = fingerY + scroll.value - (index * itemPx + itemPx / 2); scaleX = 1.08f; scaleY = 1.08f }
                        }
                        .then(if (!arranging) Modifier else Modifier.padding(1.dp)
                            .background(if (lifted) FolioColors.AccentSoft else FolioColors.SurfaceRaised, RoundedCornerShape(8.dp))
                            .border(1.dp, if (lifted) FolioColors.SageStrong else FolioColors.ChromeLine, RoundedCornerShape(8.dp)))) {
                        // In reorder mode the button only moves; its own tap is covered.
                        Box(if (arranging) Modifier.height(RailItemHeight - 2.dp).wrapContentHeight(unbounded = true) else Modifier) { item.content() }
                        if (arranging) {
                            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null) {})
                            Text("⠿", Modifier.align(Alignment.TopEnd).padding(end = 2.dp), color = FolioColors.SageStrong, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
    // A line between the scrolling tools and the pinned Tools (or Done) button.
    Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(1.dp).background(ChromeLine))
    if (arranging) Box(Modifier.testTag("rail-reorder-done").width(48.dp).height(RailItemHeight).background(FolioColors.SageStrong)
        .clickable(role = Role.Button) { arranging = false }, contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.editor_reorder_done), color = FolioColors.OnAccent, fontSize = 11.sp, maxLines = 1)
    } else footer()
}

private val ToolRowHeight = 52.dp

/** Customize Toolbar's list: each row's grip drags it up or down, which reorders the rail. [ids] are the rows, already in order. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReorderableToolList(order: List<String>, ids: List<String>, onOrder: (List<String>) -> Unit, onSave: () -> Unit,
    row: @Composable RowScope.(String) -> Unit) {
    val currentOrder by rememberUpdatedState(order)
    val currentIds by rememberUpdatedState(ids)
    val currentOnOrder by rememberUpdatedState(onOrder)
    val currentOnSave by rememberUpdatedState(onSave)
    var dragged by remember { mutableStateOf<String?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ToolRowHeight.toPx() }
    val gripPx = with(LocalDensity.current) { 44.dp.toPx() }
    val intoView = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(intoView).pointerInput(Unit) {
        // Only the grip starts a drag, so the rest of a row still scrolls the sheet.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > gripPx) return@awaitEachGesture
            val id = currentIds.getOrNull((down.position.y / rowPx).toInt()) ?: return@awaitEachGesture
            down.consume()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            fingerY = down.position.y
            dragged = id
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    event.changes.forEach { it.consume() }
                    if (!change.pressed) break
                    fingerY = change.position.y
                    val over = currentIds.getOrNull((fingerY / rowPx).toInt().coerceIn(0, currentIds.lastIndex))
                    if (over != null && over != id) {
                        currentOnOrder(currentOrder.moved(id, over))
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    // Keeps a row's room around the finger visible, which scrolls the sheet at its ends.
                    val y = fingerY
                    scope.launch { intoView.bringIntoView(Rect(0f, y - rowPx, 1f, y + rowPx)) }
                }
            } finally {
                dragged = null
                currentOnSave()
            }
        }
    }) {
        ids.forEachIndexed { index, id ->
            key(id) {
                val lifted = dragged == id
                Row(Modifier.fillMaxWidth().height(ToolRowHeight).testTag("tool-row-$id").zIndex(if (lifted) 1f else 0f)
                    .graphicsLayer { if (lifted) translationY = fingerY - (index * rowPx + rowPx / 2) }
                    .background(if (lifted) FolioColors.AccentSoft else Color.Transparent, RoundedCornerShape(10.dp)),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("⠿", Modifier.width(44.dp), color = FolioColors.SageStrong, fontSize = 20.sp)
                    row(id)
                }
            }
        }
    }
}
