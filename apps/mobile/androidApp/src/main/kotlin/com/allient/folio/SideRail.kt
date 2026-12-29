package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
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

/** At the foot of the rail, over Tools: a low strip with an arrow that folds the rail away. [RailTab] brings it back. */
@Composable
internal fun FoldRail(onRight: Boolean, onFold: () -> Unit) {
    val label = stringResource(R.string.editor_hide_tools)
    Box(Modifier.testTag("rail-fold").fillMaxWidth().height(28.dp).clickable(role = Role.Button, onClick = onFold).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        InkSymbol(if (onRight) InkIcon.Next else InkIcon.Previous, Modifier.size(14.dp), ChromeMuted)
    }
}

/**
 * Only while the rail is folded away: a small tab at the page's lower corner, on the rail's side, that brings it back. It
 * only shows and names itself; its touches are read by [railTabTouch], so a pen writes on the paper under it.
 */
@Composable
internal fun RailTab(onRight: Boolean, fold: RailFold, modifier: Modifier) {
    val label = stringResource(R.string.editor_show_tools)
    val shape = if (onRight) RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp) else RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    Box(modifier.size(TabTouch).clipToBounds().testTag("rail-unfold").semantics { contentDescription = label; role = Role.Button; onClick { fold.folded = false; true } },
        contentAlignment = if (onRight) Alignment.CenterEnd else Alignment.CenterStart) {
        // Pushed a little over the edge, so its outline is open on that side.
        Box(Modifier.offset(x = if (onRight) 1.dp else (-1).dp).width(18.dp).height(48.dp).background(FolioColors.Surface, shape).border(1.dp, ChromeLine, shape), contentAlignment = Alignment.Center) {
            InkSymbol(if (onRight) InkIcon.Previous else InkIcon.Next, Modifier.size(14.dp), ChromeMuted)
        }
    }
}

/**
 * On the box the page fills, before the page gets a touch: a finger's tap on [RailTab] brings the rail back. A pen is left
 * to the page, and so is a hand resting while the pen writes ([palm]).
 */
@Composable
internal fun Modifier.railTabTouch(shown: Boolean, onRight: Boolean, fold: RailFold, palm: (Long) -> Boolean): Modifier {
    val currentPalm by rememberUpdatedState(palm)
    return if (!shown) this else pointerInput(onRight, fold) {
        fun onTab(at: Offset) = at.y in size.height - (TabBottom + TabTouch.height).toPx()..size.height - TabBottom.toPx() &&
            (if (onRight) size.width - at.x else at.x) in 0f..TabTouch.width.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Stylus || down.type == PointerType.Eraser || !onTab(down.position) || currentPalm(down.uptimeMillis)) return@awaitEachGesture
            down.consume()
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                val lifted = change.changedToUp()
                change.consume()
                if (!change.pressed) { if (lifted && onTab(change.position)) fold.folded = false; break }
            }
        }
    }
}

internal val TabBottom = 16.dp
private val TabTouch = DpSize(32.dp, 64.dp)
