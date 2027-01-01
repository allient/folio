package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** Whether the rail with the tools is folded away: one choice for every notebook, kept as soon as it is made. */
internal class RailFold(private val preferences: SharedPreferences) {
    private var state by mutableStateOf(preferences.getBoolean(KEY, false))
    var folded: Boolean
        get() = state
        set(value) { state = value; preferences.edit().putBoolean(KEY, value).apply() }

    private companion object { const val KEY = "railFolded" }
}

@Composable
internal fun rememberRailFold(preferences: SharedPreferences) = remember(preferences) { RailFold(preferences) }

/** A tool like the others, so it can be moved or left out: folds the rail away. In Tools it also brings the rail back, as [RailTab] does. */
@Composable
internal fun FoldRail(onRight: Boolean, fold: RailFold) {
    val folded = fold.folded
    InkRailButton(if (onRight) { if (folded) InkIcon.PanelRightOpen else InkIcon.PanelRightClose } else if (folded) InkIcon.PanelLeftOpen else InkIcon.PanelLeftClose,
        stringResource(if (folded) R.string.editor_rail_show else R.string.editor_rail_hide), { fold.folded = !folded }, tag = "rail-fold")
}

/**
 * Only while the rail is folded away: a small tab at the page's lower corner, on the rail's side, that brings it back. It
 * only shows and names itself; its touches are read by [railTabTouch], so a pen can write on the paper under it.
 */
@Composable
internal fun RailTab(onRight: Boolean, fold: RailFold, modifier: Modifier) {
    val label = stringResource(R.string.editor_show_tools)
    val shape = if (onRight) RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp) else RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    Box(modifier.size(TabTouch).clipToBounds().testTag("rail-unfold").semantics { contentDescription = label; role = Role.Button; onClick { fold.folded = false; true } },
        contentAlignment = if (onRight) Alignment.CenterEnd else Alignment.CenterStart) {
        // Pushed a little over the edge, so its outline is open on that side.
        Box(Modifier.offset(x = if (onRight) 1.dp else (-1).dp).width(18.dp).height(48.dp).background(FolioColors.Surface, shape).border(1.dp, ChromeLine, shape), contentAlignment = Alignment.Center) {
            InkSymbol(if (onRight) InkIcon.Previous else InkIcon.Next, Modifier.size(14.dp), ChromeInk)
        }
    }
}

/**
 * On the box the page fills, before the page gets a touch: a tap on [RailTab] brings the rail back. A pen's stroke is
 * left to the page, and so is a hand resting while the pen writes ([palm]).
 */
@Composable
internal fun Modifier.railTabTouch(shown: Boolean, onRight: Boolean, fold: RailFold, palm: (Long) -> Boolean): Modifier {
    return tabTouch(shown, onRight, palm, onTab = { at, size -> at.y in size.height - (TabBottom + TabTouch.height).toPx()..size.height - TabBottom.toPx() &&
        (if (onRight) size.width - at.x else at.x) in 0f..TabTouch.width.toPx() }) { fold.folded = false }
}

/**
 * A tap where [onTab] says, taken before what lies under it gets it; a resting hand ([palm]) is left alone. A pen may be about
 * to write there, so the page gets its touch at once, and only a short tap in one place is taken back when it lifts (issues #58, #59).
 */
@Composable
private fun Modifier.tabTouch(shown: Boolean, key: Any, palm: (Long) -> Boolean, onTab: Density.(Offset, IntSize) -> Boolean, onTap: () -> Unit): Modifier {
    val currentPalm by rememberUpdatedState(palm)
    val tapped by rememberUpdatedState(onTap)
    return if (!shown) this else pointerInput(key) {
        fun onTab(at: Offset) = onTab(at, size)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
            if (!onTab(down.position)) return@awaitEachGesture
            if (down.type == PointerType.Stylus || down.type == PointerType.Eraser) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop || change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) break
                    // Taken here, the page under it gets a cancelled touch and keeps no dot.
                    if (change.changedToUp()) { change.consume(); tapped(); break }
                    if (!change.pressed) break
                }
                return@awaitEachGesture
            }
            if (currentPalm(down.uptimeMillis)) return@awaitEachGesture
            down.consume()
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                val lifted = change.changedToUp()
                change.consume()
                if (!change.pressed) { if (lifted && onTab(change.position)) tapped(); break }
            }
        }
    }
}

/** A small tab at the top of a book, over the page and half clear, while the writing bar is hidden: it says where the bar is. */
@Composable
internal fun TopBarTab(modifier: Modifier, onShow: () -> Unit) {
    val label = stringResource(R.string.reader_show_bar)
    val shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    Box(modifier.size(TopTabTouch).clipToBounds().testTag("reader-show-bar").semantics { contentDescription = label; role = Role.Button; onClick { onShow(); true } }, contentAlignment = Alignment.TopCenter) {
        Box(Modifier.offset(y = (-1).dp).size(64.dp, 22.dp).background(FolioColors.Surface.copy(alpha = .7f), shape).border(1.dp, FolioColors.SwatchLine.copy(alpha = .5f), shape), contentAlignment = Alignment.Center) {
            InkSymbol(InkIcon.Down, Modifier.size(16.dp), ChromeInk.copy(alpha = .7f))
        }
    }
}

/** The touches of [TopBarTab], on the box it stands in: a tap; a pen's stroke goes to the paper under it. */
@Composable
internal fun Modifier.topBarTabTouch(shown: Boolean, palm: (Long) -> Boolean, onShow: () -> Unit): Modifier =
    tabTouch(shown, Unit, palm, onTab = { at, size -> at.y < TopTabTouch.height.toPx() && kotlin.math.abs(at.x - size.width / 2f) < TopTabTouch.width.toPx() / 2 }, onShow)

private val TopTabTouch = DpSize(96.dp, 48.dp)
internal val TabBottom = 16.dp
private val TabTouch = DpSize(32.dp, 64.dp)
