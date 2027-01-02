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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import com.allient.folio.FolioColors
import com.allient.folio.MarkerChip
import com.allient.folio.PressIndication
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The library's filter, as the tabs of Google Play: plain words, the chosen one in the accent over a line that slides to it. */
@Composable
internal fun FilterTabs(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val accent = LocalHomeStyle.current.accent
    val density = LocalDensity.current
    // Where each word begins and how wide it is, in pixels.
    val places = remember { mutableStateMapOf<String, Pair<Float, Float>>() }
    val place = places[selected]
    // The first place is taken at once: the line slides only from one word to another.
    val line = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    LaunchedEffect(place) {
        val target = place?.let { Offset(it.first, it.second) } ?: return@LaunchedEffect
        if (line.value == Offset.Zero) line.snapTo(target) else line.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow))
    }
    Row(modifier.horizontalScroll(rememberScrollState()).drawBehind {
        val (x, width) = line.value
        val tall = 3.dp.toPx(); val round = CornerRadius(tall)
        if (width > 0f) drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, size.height - tall, x + width, size.height), topLeft = round, topRight = round)) }, accent)
    }, verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (id, label) ->
            val on = id == selected
            val ink by animateColorAsState(if (on) accent else HomeMuted, label = "filter")
            // The touch target is taller than the word, so the press shows on the word alone; no grey ground, which looked like a second choice.
            val touches = remember { MutableInteractionSource() }
            Box(Modifier.onPlaced { val edge = with(density) { 14.dp.toPx() }; places[id] = it.positionInParent().x + edge to it.size.width - 2 * edge }
                .clickable(touches, indication = null) { onSelect(id) }.heightIn(min = 48.dp).testTag("segment-$id").semantics { contentDescription = label; this.selected = on; role = Role.Tab }, contentAlignment = Alignment.Center) {
                Text(label, Modifier.clip(RoundedCornerShape(10.dp)).indication(touches, PressIndication).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = if (small) 13.sp else 15.sp, lineHeight = 20.sp, maxLines = 1,
                    color = ink, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun SectionHeader(key: String, title: String) = Text(title, Modifier.padding(top = 12.dp, bottom = 2.dp).testTag("section-$key"), fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = HomeInk)

/** The title of a kind in Favorites, with how many there are; [onToggle] is null when they all fit in one row. */
@Composable
internal fun FoldingHeader(key: String, title: String, count: Int, open: Boolean, onToggle: (() -> Unit)?) {
    val style = LocalHomeStyle.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionHeader(key, title)
        Spacer(Modifier.weight(1f))
        if (onToggle != null) Row(Modifier.padding(top = 10.dp).clip(RoundedCornerShape(style.item)).clickable(onClick = onToggle).heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp).testTag("fold-$key"), verticalAlignment = Alignment.CenterVertically) {
            Text(if (open) stringResource(Res.string.home_fold) else stringResource(Res.string.home_unfold, count), color = style.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            HomeSymbol(if (open) Symbol.ChevronDown else Symbol.ChevronRight, Modifier.padding(start = 4.dp).size(14.dp), tint = style.accent)
        }
    }
}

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
 * One library item as a thing on the desk or, with a [line], as a row of the list. [shape] draws it as what it is, in its [cloth]; without one
 * (folders) [preview] is shown as it comes. Every item has the same size ([DESK_ASPECT]). [selected] is null outside selection mode.
 */
@Composable
internal fun LibraryTile(
    line: ListLine?, title: String, subtitle: String, menuLabel: String, onMenu: () -> Unit, modifier: Modifier,
    selected: Boolean?, highlighted: Boolean = false, subtitleColor: Color = HomeMuted,
    shape: DeskShape? = null, cloth: Color = BookCloth.Green, read: Float = 0f, star: Boolean = false,
    preview: @Composable BoxScope.() -> Unit,
) {
    val style = LocalHomeStyle.current
    val marked = highlighted || selected == true
    val thing: @Composable (Modifier, Boolean) -> Unit = { box, small ->
        Box(box, contentAlignment = if (small) Alignment.Center else Alignment.BottomCenter) {
            if (shape == null) preview()
            else DeskObject(shape, cloth, Modifier.aspectRatio(DESK_ASPECT), read = if (small) 0f else read, frame = style.accent.takeIf { marked }, small = small, content = preview)
        }
    }
    CompositionLocalProvider(LocalIndication provides PressIndication) {
        if (line == null) Column(modifier.fillMaxWidth()) {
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
        } else LibraryRow(line, title, subtitle, menuLabel, onMenu, modifier, selected, marked, subtitleColor, star) { thing(it, true) }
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
