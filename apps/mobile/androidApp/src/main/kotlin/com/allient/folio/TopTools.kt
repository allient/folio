package com.allient.folio

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where the tools of a notebook stand. */
internal enum class ToolsPlace(val label: Int) {
    Left(R.string.editor_tools_left), Right(R.string.editor_tools_right),
    /** Among the pens, as many as fit. */ Bar(R.string.editor_tools_bar),
    /** In one piece with the pens, every one of them in sight (issue #60). */ Top(R.string.editor_tools_top);

    val atSide get() = this == Left || this == Right

    /** Older versions know only the first two keys: Top is for them the tools in the bar. */
    fun save(preferences: SharedPreferences) = preferences.edit().putBoolean("sideTools", atSide).putBoolean("railOnRight", this == Right).putBoolean("toolsOnTop", this == Top).apply()

    companion object {
        /** On a phone a rail would take the page's width: there the tools are in the bar until the person asks for another place. */
        fun read(preferences: SharedPreferences, wide: Boolean): ToolsPlace {
            val right = preferences.getBoolean("railOnRight", false)
            return if (preferences.getBoolean("toolsOnTop", false)) Top else if (!preferences.getBoolean("sideTools", wide || right)) Bar else if (right) Right else Left
        }
    }
}

/** The places as small pictures of the screen. */
@Composable
internal fun ToolsPlaceChoice(place: ToolsPlace, onChange: (ToolsPlace) -> Unit) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    ToolsPlace.entries.forEach { option ->
        val on = option == place
        Column(Modifier.weight(1f).fillMaxHeight().testTag("tools-place-${option.name.lowercase()}").clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { onChange(option) }
            .semantics(mergeDescendants = true) { selected = on }.background(if (on) FolioColors.AccentSoft else FolioColors.SurfaceRaised).padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val ink = if (on) FolioColors.SageStrong else ChromeMuted; val line = FolioColors.SwatchLine; val page = FolioColors.Surface
            Canvas(Modifier.size(56.dp, 40.dp).clip(RoundedCornerShape(5.dp)).background(page).border(1.dp, line, RoundedCornerShape(5.dp))) {
                fun bar(x: Float, y: Float, w: Float, h: Float, colour: Color) = drawRoundRect(colour, Offset(x.dp.toPx(), y.dp.toPx()), Size(w.dp.toPx(), h.dp.toPx()), CornerRadius(2.dp.toPx()))
                when (option) {
                    ToolsPlace.Left -> { bar(4f, 4f, 48f, 5f, line); bar(4f, 12f, 5f, 24f, ink) }
                    ToolsPlace.Right -> { bar(4f, 4f, 48f, 5f, line); bar(47f, 12f, 5f, 24f, ink) }
                    ToolsPlace.Bar -> { bar(4f, 4f, 24f, 5f, line); bar(31f, 4f, 21f, 5f, ink) }
                    ToolsPlace.Top -> { bar(4f, 4f, 8f, 5f, line); bar(15f, 4f, 26f, 12f, ink); bar(44f, 4f, 8f, 5f, line) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(option.label), fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = if (on) FolioColors.SageStrong else ChromeInk, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val Gap = 8.dp
/** The least the pens and tools need to stand in one line with what is at both sides. */
private val LeastTools = 440.dp

/**
 * The bars of [ToolsPlace.Top]: where you are at the left, the page at the right and, in one piece between them, the pens ([write],
 * told its width) over every tool in the person's order. [fold] hides the tools, the pens stay. The page begins under it, so no part
 * of it is ever covered; [ground] is what is around the pieces.
 */
@Composable
internal fun TopTools(title: String, compact: Boolean, wanted: Dp, ground: Color, items: List<RailItem>, order: List<String>, folded: Boolean, start: @Composable RowScope.() -> Unit, page: @Composable RowScope.() -> Unit,
    /** How wide [start] and [page] are. */ startWidth: Dp, pageWidth: Dp, write: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxWidth().background(ground).padding(horizontal = Gap, vertical = 6.dp).testTag("top-tools")) {
    val room = maxWidth
    @Composable fun Piece(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
        Surface(modifier, shape = RoundedCornerShape(16.dp), color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp, content = content)
    @Composable fun Start(name: Dp) = Piece { Row(Modifier.height(EditorBarHeight), verticalAlignment = Alignment.CenterVertically) {
        start()
        if (name >= 72.dp) Text(title, Modifier.padding(end = 14.dp).widthIn(max = name - 14.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } }
    @Composable fun Page() = Piece { Row(Modifier.height(EditorBarHeight), verticalAlignment = Alignment.CenterVertically, content = page) }
    @Composable fun Tools(width: Dp) = Piece(Modifier.width(width)) { Column {
        write()
        if (!folded) CompositionLocalProvider(LocalRailAsIcon provides true) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(1.dp).background(ChromeLine))
            BoxWithConstraints(Modifier.fillMaxWidth().height(EditorBarHeight)) {
                Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 4.dp).testTag("top-tools-row"), Arrangement.Center, Alignment.CenterVertically) {
                    items.sortedBy { order.indexOf(it.id) }.forEach { item -> key(item.id) { item.content() } }
                }
            }
        }
    } }
    val between = room - startWidth - pageWidth - Gap * 2
    if (compact || between < LeastTools) Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Start(between.coerceAtMost(260.dp)); Page() }
        Tools(room)
    } else {
        val width = minOf(wanted, between)
        // In the middle of the screen when what is at the sides leaves it there.
        val side = (room - width) / 2 - Gap
        if (side >= maxOf(startWidth, pageWidth)) Box(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.TopStart)) { Start((side - startWidth).coerceAtMost(220.dp)) }
            Box(Modifier.align(Alignment.TopCenter)) { Tools(width) }
            Box(Modifier.align(Alignment.TopEnd)) { Page() }
        } else Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Start(0.dp); Tools(width); Page() }
    }
}
