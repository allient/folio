package com.allient.folio

import com.composables.icons.lucide.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The reader's first row, built like the notebook's ([EditorPlaceBar]): back, the open books ([tabs]) or the title, the
 * page while writing ([page], -1 hides it, the bar below the page has it otherwise), then what is used while reading.
 */
@Composable
internal fun ReaderPlaceBar(
    title: String, tabs: (@Composable () -> Unit)?, onBack: () -> Unit, page: Int, pageCount: Int, onPage: (Int) -> Unit, onJump: () -> Unit,
    onTitle: () -> Unit, marked: Boolean?, canMark: Boolean, onMark: () -> Unit, onNotes: (() -> Unit)?, onSearch: () -> Unit, onMore: () -> Unit,
) = Row(Modifier.fillMaxWidth().height(PlaceBarHeight).background(if (tabs == null) FolioColors.Surface else FolioColors.SurfaceRaised), verticalAlignment = Alignment.CenterVertically) {
    InkToolButton(InkIcon.Back, stringResource(R.string.reader_back_to_library), onBack, Modifier.actionTag("Back to library"), buttonSize = 48.dp)
    if (tabs != null) Box(Modifier.weight(1f)) { tabs() }
    else Text(title, Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = stringResource(R.string.reader_open_another), onClick = onTitle).testTag("reader-title").padding(horizontal = 8.dp, vertical = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ChromeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (page >= 0) {
        val label = stringResource(R.string.reader_page_of, page + 1, pageCount)
        InkToolButton(InkIcon.Previous, stringResource(R.string.reader_previous_page), { onPage(page - 1) }, Modifier.actionTag("Previous page"), enabled = page > 0, buttonSize = 48.dp)
        PageNumber(page, pageCount, label, onJump)
        InkToolButton(InkIcon.Next, stringResource(R.string.reader_next_page), { onPage(page + 1) }, Modifier.actionTag("Next page"), enabled = page < pageCount - 1, buttonSize = 48.dp)
    } else InkToolButton(InkIcon.Search, stringResource(R.string.reader_search), onSearch, Modifier.testTag("reader-search"), buttonSize = 48.dp)
    onNotes?.let { InkToolButton(InkIcon.ReaderHandwriting, stringResource(R.string.reader_notes), it, Modifier.testTag("reader-notes"), buttonSize = 48.dp) }
    marked?.let { on ->
        InkToolButton(InkIcon.ReaderBookmark, stringResource(if (on) R.string.reader_remove_bookmark else R.string.reader_bookmark), onMark,
            Modifier.testTag("reader-bookmark").semantics { selected = on }, enabled = canMark, buttonSize = 48.dp, tint = if (on) FolioColors.SageStrong else ChromeInk)
    }
    InkToolButton(InkIcon.More, stringResource(R.string.reader_more), onMore, Modifier.testTag("reader-more"), buttonSize = 48.dp)
}

@Composable
private fun PageNumber(page: Int, pageCount: Int, label: String, onClick: () -> Unit) =
    Box(Modifier.widthIn(min = 52.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).testTag("reader-go-to-page").semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text("${page + 1} / $pageCount", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk, maxLines = 1)
    }

/**
 * Moving through the book, above the row with the page: back to where the person was before a jump and forward again,
 * and the chapter with the one before and after it. [back] and [ahead] name those places (a page, a part read); null when there is none.
 */
@Composable
internal fun ReaderWayBar(chapter: String, chapters: Boolean, back: String?, ahead: String?, onWay: (forward: Boolean) -> Unit, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, onContents: () -> Unit) =
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp).testTag("reader-way"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.widthIn(min = 76.dp)) { back?.let { WayButton(it, forward = false) { onWay(false) } } }
        if (!chapters) Spacer(Modifier.weight(1f)) else {
            LucideButton(Lucide.ChevronFirst, stringResource(R.string.reader_previous_chapter), "reader-previous-chapter", onPrevious)
            Text(chapter, Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onContents).padding(vertical = 12.dp).testTag("reader-chapter"),
                fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ChromeInk, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LucideButton(Lucide.ChevronLast, stringResource(R.string.reader_next_chapter), "reader-next-chapter", onNext)
        }
        Box(Modifier.widthIn(min = 76.dp), contentAlignment = Alignment.CenterEnd) { ahead?.let { WayButton(it, forward = true) { onWay(true) } } }
    }

@Composable
private fun WayButton(place: String, forward: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (forward) R.string.reader_way_forward else R.string.reader_way_back, place)
    Row(Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp)
        .testTag(if (forward) "reader-way-forward" else "reader-way-back").semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!forward) LucideGlyph(Lucide.CornerUpLeft, Modifier.size(20.dp), FolioColors.SageStrong)
        Text(place, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = FolioColors.SageStrong, maxLines = 1)
        if (forward) LucideGlyph(Lucide.CornerUpRight, Modifier.size(20.dp), FolioColors.SageStrong)
    }
}

/** Off (dimmed) while [onClick] is null. */
@Composable
private fun LucideButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, onClick: (() -> Unit)?) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }.testTag(tag).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        LucideGlyph(icon, Modifier.size(22.dp), if (onClick != null) ChromeInk else ChromeInk.copy(alpha = .3f))
    }

/** The one row under the page: the contents, where you are, and how the page looks. [progress] is an EPUB's part read (it has no pages). */
@Composable
internal fun ReaderFootBar(
    panel: String, page: Float, pageCount: Int, progress: Float?, onScrub: (Float) -> Unit, onScrubbed: () -> Unit, onStep: (Int) -> Unit, canStep: Boolean, onJump: () -> Unit,
    onContents: () -> Unit, onDisplay: () -> Unit,
    /** An EPUB's own slider over its reading positions; null until they are known. */
    onProgress: ((Float) -> Unit)? = null, onProgressed: () -> Unit = {},
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val compact = maxWidth < 600.dp
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        InkRailButton(InkIcon.ReaderTabList, stringResource(R.string.reader_contents), onContents, tag = "reader-contents")
        val shown = page.toInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (!compact) InkToolButton(InkIcon.Previous, stringResource(R.string.reader_previous_page), { onStep(-1) }, Modifier.actionTag("Previous page"), enabled = canStep && (progress != null || shown > 0), buttonSize = 48.dp)
        if (progress == null) {
            val last = (pageCount - 1).coerceAtLeast(1)
            val label = stringResource(R.string.reader_page_of, shown + 1, pageCount)
            ThinSlider(page.coerceIn(0f, last.toFloat()), 0f..last.toFloat(), onScrub, Modifier.weight(1f).padding(horizontal = 8.dp).testTag("reader-progress").semantics { contentDescription = label }, enabled = pageCount > 1, onDone = onScrubbed)
        } else if (onProgress != null) {
            val label = stringResource(R.string.reader_percent_read, readerPercent(progress.toDouble()))
            ThinSlider(progress.coerceIn(0f, 1f), 0f..1f, onProgress, Modifier.weight(1f).padding(horizontal = 8.dp).testTag("epub-progress").semantics { contentDescription = label }, onDone = onProgressed)
        }
        else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).padding(horizontal = 12.dp).testTag("reader-progress"), trackColor = FolioColors.Well, gapSize = 0.dp, drawStopIndicator = {})
        if (!compact) InkToolButton(InkIcon.Next, stringResource(R.string.reader_next_page), { onStep(1) }, Modifier.actionTag("Next page"), enabled = canStep && (progress != null || shown < pageCount - 1), buttonSize = 48.dp)
        if (progress == null) PageNumber(shown, pageCount, stringResource(R.string.reader_page_of, shown + 1, pageCount), onJump)
        else Text(readerPercent(progress.toDouble()), Modifier.widthIn(min = 44.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        InkRailButton(InkIcon.ReaderFormat, stringResource(R.string.reader_display), onDisplay, selected = panel in ReaderPanels, tag = "reader-format")
    }
}

/** A slider that stays a line until it is held: the page is the picture here, not the control. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThinSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, steps: Int = 0, onDone: (() -> Unit)? = null) {
    val state = remember(range, steps) { SliderState(value, steps, range) }
    SideEffect { state.value = value }
    val span = range.endInclusive - range.start
    // A range on both sides of zero is filled from its middle, so nothing set looks like nothing set.
    val from = if (range.start < 0f) (0f - range.start) / span else 0f
    val at = if (span > 0f) ((value - range.start) / span).coerceIn(0f, 1f) else 0f
    val ink = FolioColors.SageStrong; val ground = FolioColors.Well
    Slider(state, onChange, modifier.height(48.dp), enabled, onValueChangeFinished = onDone,
        thumb = { Box(Modifier.size(20.dp).background(FolioColors.Surface, CircleShape).border(2.5.dp, ink, CircleShape)) },
        track = {
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                fun line(a: Float, b: Float, color: Color) = drawLine(color, androidx.compose.ui.geometry.Offset(size.width * a, size.height / 2), androidx.compose.ui.geometry.Offset(size.width * b, size.height / 2), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                line(0f, 1f, ground); if (at != from) line(from, at, ink)
            }
        })
}

/** What Display holds, in its own order. The ids are the reader's tab ids. */
internal val ReaderPanels = listOf("Format", "Contrast", "Split View")

/** The Display card: it stands over the bar at the right, so the page it changes stays in sight. */
@Composable
internal fun ReaderDisplayCard(panel: String, onPanel: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier.widthIn(max = 520.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = FolioColors.Surface, border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine), shadowElevation = 8.dp) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f)) {
                    ReaderPanels.forEach { id ->
                        val on = id == panel
                        Box(Modifier.testTag("reader-panel-${stableControlSlug(id)}").height(48.dp).clickable(interactionSource = null, indication = null, role = Role.Tab) { onPanel(id) }.semantics { selected = on; role = Role.Tab }, contentAlignment = Alignment.Center) {
                            Text(readerTabLabel(id), Modifier.background(if (on) FolioColors.Well else Color.Transparent, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                                fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (on) ChromeInk else ChromeMuted, maxLines = 1)
                        }
                    }
                }
                InkToolButton(InkIcon.Close, stringResource(R.string.reader_close_display), onClose, Modifier.testTag("reader-close-display"), buttonSize = 48.dp)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 16.dp), content = content)
        }
    }

/** Light, sepia or dark reading colours, shown as the page they give. */
@Composable
internal fun ReaderThemeRow(chosen: String, onChoose: (String) -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf("Light" to (0xFFFFFFFF to 0xFF1E2B28), "Sepia" to (0xFFF4E8D0 to 0xFF5B4636), "Dark" to (0xFF1B1E20 to 0xFFE4E7E8)).forEach { (name, colours) ->
        val on = chosen == name; val shape = RoundedCornerShape(12.dp)
        Box(Modifier.weight(1f).height(48.dp).clip(shape).background(Color(colours.first)).border(if (on) 2.5.dp else 1.dp, if (on) FolioColors.SageStrong else ChromeLine, shape)
            .testTag("reader-${stableControlSlug(name)}").clickable(role = Role.RadioButton) { onChoose(name) }.semantics { selected = on }, contentAlignment = Alignment.Center) {
            Text(readerThemeLabel(name), fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = Color(colours.second))
        }
    }
}
