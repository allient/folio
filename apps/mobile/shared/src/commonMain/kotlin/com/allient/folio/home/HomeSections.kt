package com.allient.folio.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import com.allient.folio.FolioColors
import com.allient.folio.MarkerChip
import com.allient.folio.PressIndication
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The library's filter: plain words, the chosen one on the same soft ground as the open place in the sidebar. */
@Composable
internal fun SegmentPill(options: List<Pair<String, String>>, selected: String, compact: Boolean, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.then(if (compact) Modifier.horizontalScroll(rememberScrollState()) else Modifier), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (id, label) ->
            val on = id == selected
            val ground by animateColorAsState(if (on) FolioColors.Well else FolioColors.Well.copy(alpha = 0f), label = "filter")
            Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onSelect(id) }.heightIn(min = 48.dp).testTag("segment-$id").semantics { contentDescription = label; this.selected = on; role = Role.Tab }, contentAlignment = Alignment.Center) {
                Text(label, Modifier.background(ground, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1,
                    color = if (on) HomeInk else HomeMuted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun SectionHeader(key: String, title: String) = Text(title, Modifier.padding(top = 12.dp, bottom = 2.dp).testTag("section-$key"), fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = HomeInk)

@Composable
internal fun MenuCaret(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        HomeSymbol(Symbol.ChevronDown, Modifier.size(15.dp))
    }
}

@Composable
internal fun SelectionMark(selected: Boolean, modifier: Modifier = Modifier) {
    val style = LocalHomeStyle.current
    Box(modifier.size(24.dp).clip(CircleShape).background(if (selected) style.accent else com.allient.folio.FolioColors.Surface).border(1.5.dp, if (selected) style.accent else HomeLine, CircleShape),
        contentAlignment = Alignment.Center) { if (selected) HomeSymbol(Symbol.Check, Modifier.size(14.dp), tint = com.allient.folio.FolioColors.OnAccent) }
}

/**
 * One library item as a thing on the desk (grid) or a row (list). [shape] draws it as what it is, in its [cloth]; without one
 * (folders) [preview] is shown as it comes. Every item has the same size ([DESK_ASPECT]). [selected] is null outside selection mode.
 */
@Composable
internal fun LibraryTile(
    grid: Boolean, title: String, subtitle: String, menuLabel: String, onMenu: () -> Unit, modifier: Modifier,
    selected: Boolean?, highlighted: Boolean = false, subtitleColor: Color = HomeMuted,
    shape: DeskShape? = null, cloth: Color = BookCloth.Green, read: Float = 0f, star: Boolean = false,
    preview: @Composable BoxScope.() -> Unit,
) {
    val style = LocalHomeStyle.current
    val marked = highlighted || selected == true
    val thing: @Composable (Modifier, Boolean) -> Unit = { box, small ->
        Box(box, contentAlignment = if (small) Alignment.Center else Alignment.BottomCenter) {
            if (shape == null) preview()
            else DeskObject(shape, cloth, Modifier.aspectRatio(DESK_ASPECT), read = if (small) 0f else read, frame = style.accent.takeIf { marked }, content = preview)
        }
    }
    CompositionLocalProvider(LocalIndication provides PressIndication) {
        if (grid) Column(modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(if (shape == null) 1.35f else DESK_ASPECT)) {
                thing(Modifier.fillMaxSize(), false)
                if (marked && shape == null) Box(Modifier.fillMaxSize().border(3.dp, style.accent, RoundedCornerShape(style.card)))
                if (selected != null) SelectionMark(selected, Modifier.align(Alignment.TopEnd).padding(7.dp))
                else if (star) Box(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 6.dp).size(26.dp).background(FolioColors.Page.copy(alpha = .92f), CircleShape), contentAlignment = Alignment.Center) {
                    HomeSymbol(Symbol.Star, Modifier.size(17.dp), folderFill = true, tint = FolioColors.OnPage)
                }
            }
            // The name has the whole width and the menu stands beside the line under it: seven cards in a row leave little for words.
            Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                    Text(title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, Modifier.padding(top = 1.dp, end = if (selected == null) 30.dp else 0.dp), fontSize = 13.sp, lineHeight = 17.sp, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (selected == null) MenuCaret(menuLabel, onMenu, Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = 8.dp))
            }
        } else Row(modifier.fillMaxWidth().clip(RoundedCornerShape(style.item)).background(if (marked) style.soft else Color.Transparent).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) SelectionMark(selected, Modifier.padding(end = 10.dp))
            thing(Modifier.size(width = 46.dp, height = 62.dp), true)
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, Modifier.padding(top = 2.dp), fontSize = 13.sp, lineHeight = 17.sp, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (star && selected == null) HomeSymbol(Symbol.Star, Modifier.size(17.dp), folderFill = true)
            if (selected == null) MenuCaret(menuLabel, onMenu)
        }
    }
}

/** Up to four library thumbnails, with empty cells preserving portrait proportions. */
@Composable
internal fun <T> FolderMosaic(items: List<T>, preview: @Composable (T, Modifier) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(2) { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(2) { column ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(HomeSidebarBackground)) {
                        items.getOrNull(row * 2 + column)?.let { preview(it, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
}
