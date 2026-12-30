package com.allient.folio

import android.app.SearchManager
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.BookA
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Quote
import com.composables.icons.lucide.Unlink

/**
 * Looks [text] up with the apps on the device: a dictionary, a translator or a web search. Folio has no dictionary of its
 * own and sends nothing itself; the words go only to the app the person picks.
 */
internal fun lookUpIntent(text: String, title: String): Intent {
    val words = text.trim().take(LOOK_UP_LENGTH)
    val others = listOf(Intent(Intent.ACTION_DEFINE).putExtra(Intent.EXTRA_TEXT, words), Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, words))
    return Intent.createChooser(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, words).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true), title)
        .putExtra(Intent.EXTRA_INITIAL_INTENTS, others.toTypedArray())
}
private const val LOOK_UP_LENGTH = 200

/** What can be done with a passage, beside marking it. */
internal class PassageActions(
    val copy: () -> Unit, val note: () -> Unit, val translate: () -> Unit, val web: () -> Unit, val listen: () -> Unit,
    val search: () -> Unit, val lookUp: () -> Unit, val card: () -> Unit, val link: () -> Unit,
)

/** The widest the bar gets: nine places of 44 dp. On a narrow phone they share what there is. */
internal val SelectionBarWidth = 44.dp * 9 + 8.dp

/**
 * Two rows for a passage: how it is marked, and what else to do with it. [style] is the mark it has; a tap on another
 * changes it at once and the bar stays, a second tap on the same opens its colours. The grip moves the bar out of the way.
 */
@Composable
internal fun ReaderSelectionToolbar(
    style: MarkStyle?, colorOf: (MarkStyle) -> Int, onStyle: (MarkStyle) -> Unit, onColor: (MarkStyle, Int) -> Unit,
    canRemove: Boolean, onRemove: () -> Unit, actions: PassageActions, onDrag: (Offset) -> Unit, onDismiss: () -> Unit,
    modifier: Modifier = Modifier, note: String = "", linkLabel: String? = null, onOpenLink: () -> Unit = {}, onUnlink: () -> Unit = {},
) {
    val ink = MaterialTheme.colorScheme.onSurface
    var colors by remember(style) { mutableStateOf(false) }
    @Composable fun RowScope.place(label: String, tag: String, enabled: Boolean = true, chosen: Boolean = false, action: () -> Unit, icon: @Composable () -> Unit) =
        Box(Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(RoundedCornerShape(10.dp)).background(if (chosen) FolioColors.Sage.copy(alpha = .16f) else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = action).testTag("reader-selection-$tag").semantics { contentDescription = label; if (chosen) selected = true },
            contentAlignment = Alignment.Center) { icon() }
    @Composable fun RowScope.symbol(icon: InkIcon, label: String, tag: String, enabled: Boolean = true, action: () -> Unit) =
        place(label, tag, enabled, action = action) { InkSymbol(icon, Modifier.size(20.dp), if (enabled) ink else ink.copy(alpha = .3f)) }
    @Composable fun RowScope.glyph(icon: ImageVector, label: String, tag: String, action: () -> Unit) =
        place(label, tag, action = action) { LucideGlyph(icon, Modifier.size(20.dp), ink) }
    Column(modifier.semantics { testTagsAsResourceId = true }.padding(4.dp)) {
        if (note.isNotBlank()) {
            val edit = stringResource(R.string.reader_edit_note)
            Text(note, Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = edit, role = Role.Button, onClick = actions.note)
                .testTag("reader-selection-note").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp), color = ink, fontSize = 16.sp, lineHeight = 22.sp)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (linkLabel != null) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onOpenLink, Modifier.weight(1f).testTag("reader-selection-open-link")) {
                    LucideGlyph(Lucide.Link, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
                    Text(linkLabel, Modifier.padding(start = 8.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                }
                val unlink = stringResource(R.string.reader_link_remove)
                IconButton(onUnlink, Modifier.testTag("reader-selection-unlink").semantics { contentDescription = unlink }) { LucideGlyph(Lucide.Unlink, Modifier.size(18.dp), ink) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Grip(onDrag, Modifier.weight(1f).fillMaxHeight(), ink)
            MarkStyle.entries.forEach { option ->
                place(stringResource(option.label), if (option.kind == com.allient.folio.reader.AnnotationKind.UNDERLINE) (if (option == MarkStyle.Solid) "underline" else "${option.id}-underline") else option.id,
                    chosen = option == style, action = { if (option == style) colors = !colors else onStyle(option) }) { MarkGlyph(option, Color(colorOf(option)), ink, Modifier.size(24.dp)) }
            }
            symbol(InkIcon.Trash, stringResource(R.string.reader_remove_marks), "remove-marks", canRemove, onRemove)
            symbol(InkIcon.Close, stringResource(R.string.reader_dismiss_selection), "dismiss-selection", action = onDismiss)
        }
        if (colors && style != null) ReaderColors(colorOf(style), Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).testTag("reader-selection-colors"), swatch = 34, deep = style != MarkStyle.Highlight) { onColor(style, it) }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            symbol(InkIcon.Copy, stringResource(R.string.reader_copy), "copy", action = actions.copy)
            symbol(InkIcon.Rename, stringResource(if (note.isBlank()) R.string.reader_add_note else R.string.reader_edit_note), "add-note", action = actions.note)
            // Google asks for these words on what starts its translation.
            glyph(Lucide.Languages, stringResource(R.string.reader_translate), "translate", actions.translate)
            symbol(InkIcon.Globe, stringResource(R.string.web_search_web), "web", action = actions.web)
            symbol(InkIcon.Listen, stringResource(R.string.reader_tool_listen), "listen", action = actions.listen)
            symbol(InkIcon.Search, stringResource(R.string.reader_search_in_book), "search-in-book", action = actions.search)
            glyph(Lucide.BookA, stringResource(R.string.reader_dictionary), "look-up", actions.lookUp)
            glyph(Lucide.Quote, stringResource(R.string.reader_card), "card", actions.card)
            glyph(Lucide.Link, stringResource(R.string.reader_link), "link", actions.link)
        }
    }
}

/**
 * The popup window moves while it is dragged, so a point measured against it shifts under the finger and the bar jumps
 * between places. The raw screen position of each touch does not depend on the window, so deltas come from that.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable private fun Grip(onDrag: (Offset) -> Unit, modifier: Modifier, ink: Color) {
    val label = stringResource(R.string.reader_move_toolbar)
    var last by remember { mutableStateOf<Offset?>(null) }
    Box(modifier.testTag("reader-selection-move").semantics { contentDescription = label }.pointerInteropFilter { event ->
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> last = Offset(event.rawX, event.rawY)
            android.view.MotionEvent.ACTION_MOVE -> { val now = Offset(event.rawX, event.rawY); last?.let { before -> if (now != before) onDrag(now - before) }; last = now }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> last = null
        }
        true
    }, contentAlignment = Alignment.Center) { LucideGlyph(Lucide.GripVertical, Modifier.size(18.dp), ink.copy(alpha = .45f)) }
}

/** An A marked the way the passage will be, in the colour it will have. */
@Composable internal fun MarkGlyph(style: MarkStyle, color: Color, ink: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    scale(size.width / 24f, Offset.Zero) {
        val box = Size(20f, 20f); val at = Offset(2f, 2f); val round = CornerRadius(4f)
        if (style.kind == com.allient.folio.reader.AnnotationKind.HIGHLIGHT) {
            drawRoundRect(color.copy(alpha = if (style == MarkStyle.Highlight) .75f else 1f), at, box, round)
            if (style != MarkStyle.Highlight) drawRoundRect(ink.copy(alpha = .3f), at, box, round, style = Stroke(1f))
        }
        val letter = when (style) { MarkStyle.Cover -> null; MarkStyle.Inverse -> Color(wordsOn(color.value.shr(32).toInt())); MarkStyle.Highlight -> FolioColors.OnPage; else -> ink }
        val foot = if (style.kind == com.allient.folio.reader.AnnotationKind.HIGHLIGHT) 18f else 16f
        letter?.let { drawPath(Path().apply { moveTo(7f, foot); lineTo(12f, foot - 12f); lineTo(17f, foot); moveTo(8.8f, foot - 4f); lineTo(15.2f, foot - 4f) }, it, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        when (style) {
            MarkStyle.Solid -> drawLine(color, Offset(4f, 21f), Offset(20f, 21f), 2.2f, StrokeCap.Round)
            MarkStyle.Dashed -> drawLine(color, Offset(4f, 21f), Offset(20f, 21f), 2.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 2f)))
            MarkStyle.Wavy -> drawPath(Path().apply { moveTo(3f, 21f); for (i in 0..2) { val x = 3f + i * 6f; quadraticTo(x + 1.5f, 18f, x + 3f, 21f); quadraticTo(x + 4.5f, 24f, x + 6f, 21f) } }, color, style = Stroke(1.9f, cap = StrokeCap.Round))
            else -> Unit
        }
    }
}
