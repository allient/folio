package com.allient.folio

import android.app.SearchManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.Languages
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette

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

/**
 * One compact row: a grip to move the bar, the marks you use most, and a menu for the rest. It stays small so the
 * selection handles around the passage remain reachable, and it can be dragged out of the way.
 */
@Composable
internal fun ReaderSelectionToolbar(
    /** Room for Translate and the web on the bar; in a narrow window they lead the More menu. */
    roomy: Boolean, color: Int, supportsLineStyles: Boolean, canRemove: Boolean, modifier: Modifier = Modifier,
    onDrag: (Offset) -> Unit = {},
    onEditMark: (() -> Unit)? = null,
    onColor: (Int) -> Unit, onHighlight: () -> Unit, onUnderline: (String) -> Unit,
    onCopy: () -> Unit, onNote: () -> Unit, onTranslate: () -> Unit, onWeb: () -> Unit, onLookUp: () -> Unit, onSearch: () -> Unit, onShare: () -> Unit,
    onRemove: () -> Unit, onDismiss: () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    var colorMenu by remember { mutableStateOf(false) }
    var underlineMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    // [tag] is the English name behind the stable test tag; [label] is the translated description.
    @Composable fun action(icon: InkIcon, label: String, tag: String, enabled: Boolean = true, action: () -> Unit) {
        IconButton(onClick = action, enabled = enabled, modifier = Modifier.size(40.dp).testTag("reader-selection-${stableControlSlug(tag)}")
            .semantics { contentDescription = label }) {
            InkSymbol(icon, Modifier.size(20.dp), if (enabled) ink else ink.copy(alpha = .3f))
        }
    }
    @Composable fun menuItem(icon: InkIcon, label: String, tag: String, enabled: Boolean = true, action: () -> Unit) {
        DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = action, modifier = Modifier.testTag("reader-selection-${stableControlSlug(tag)}"),
            leadingIcon = { InkSymbol(icon, Modifier.size(20.dp), if (enabled) ink else ink.copy(alpha = .3f)) })
    }
    val moveToolbar = stringResource(R.string.reader_move_toolbar)
    val annotationColor = stringResource(R.string.reader_annotation_color)
    val editHighlight = stringResource(R.string.reader_edit_highlight)
    // Google asks for these words on what starts its translation.
    val translate = stringResource(R.string.reader_translate)
    val web = stringResource(R.string.web_search_web)
    Row(modifier.semantics { testTagsAsResourceId = true }.height(44.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // The popup window moves while it is dragged, so a point measured against it shifts under the finger and the bar jumps
        // between places. The raw screen position of each touch does not depend on the window, so deltas come from that.
        var lastRaw by remember { mutableStateOf<Offset?>(null) }
        Box(Modifier.width(26.dp).fillMaxHeight().testTag("reader-selection-move").semantics { contentDescription = moveToolbar }
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { lastRaw = Offset(event.rawX, event.rawY); true }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val now = Offset(event.rawX, event.rawY)
                        lastRaw?.let { before -> if (now != before) onDrag(now - before) }
                        lastRaw = now; true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { lastRaw = null; true }
                    else -> true
                }
            }, contentAlignment = Alignment.Center) {
            LucideGlyph(Lucide.GripVertical, Modifier.size(18.dp), ink.copy(alpha = .45f))
        }
        action(InkIcon.ReaderHighlight, stringResource(R.string.reader_highlight), "Highlight", action = onHighlight)
        Box {
            action(InkIcon.ReaderUnderline, stringResource(R.string.reader_underline), "Underline") { if (supportsLineStyles) underlineMenu = true else onUnderline("solid") }
            DropdownMenu(underlineMenu, { underlineMenu = false }) {
                menuItem(InkIcon.ReaderUnderline, stringResource(R.string.reader_solid_underline), "Solid underline") { underlineMenu = false; onUnderline("solid") }
                menuItem(InkIcon.ReaderWavy, stringResource(R.string.reader_wavy_underline), "Wavy underline") { underlineMenu = false; onUnderline("wavy") }
                menuItem(InkIcon.ReaderDashed, stringResource(R.string.reader_dashed_underline), "Dashed underline") { underlineMenu = false; onUnderline("dashed") }
            }
        }
        Box {
            IconButton(onClick = { colorMenu = true }, modifier = Modifier.size(40.dp).testTag("reader-selection-color").semantics { contentDescription = annotationColor }) {
                Box(Modifier.size(20.dp).background(Color(color), RoundedCornerShape(5.dp)).border(1.dp, ink.copy(alpha = .5f), RoundedCornerShape(5.dp)))
            }
            DropdownMenu(colorMenu, { colorMenu = false }) {
                ReaderColors(color, Modifier.width(236.dp).padding(horizontal = 12.dp, vertical = 8.dp), swatch = 34) { onColor(it); colorMenu = false }
            }
        }
        // A long press selects a word even inside a saved mark; this opens that mark's editor (type, color, delete).
        onEditMark?.let { edit ->
            IconButton(onClick = edit, modifier = Modifier.size(40.dp).testTag("reader-selection-edit-mark").semantics { contentDescription = editHighlight }) {
                LucideGlyph(Lucide.Palette, Modifier.size(20.dp), ink)
            }
        }
        action(InkIcon.Copy, stringResource(R.string.reader_copy), "Copy", action = onCopy)
        action(InkIcon.Rename, stringResource(R.string.reader_add_note), "Add note", action = onNote)
        if (roomy) {
            IconButton(onClick = onTranslate, modifier = Modifier.size(40.dp).testTag("reader-selection-translate").semantics { contentDescription = translate }) {
                LucideGlyph(Lucide.Languages, Modifier.size(20.dp), ink)
            }
            action(InkIcon.Globe, web, "Web", action = onWeb)
        }
        Box {
            action(InkIcon.More, stringResource(R.string.reader_more_selection_actions), "More selection actions") { moreMenu = true }
            DropdownMenu(moreMenu, { moreMenu = false }) {
                if (!roomy) {
                    DropdownMenuItem(text = { Text(translate) }, onClick = { moreMenu = false; onTranslate() }, modifier = Modifier.testTag("reader-selection-translate"),
                        leadingIcon = { LucideGlyph(Lucide.Languages, Modifier.size(20.dp), ink) })
                    menuItem(InkIcon.Globe, web, "Web") { moreMenu = false; onWeb() }
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.reader_look_up)) }, onClick = { moreMenu = false; onLookUp() }, modifier = Modifier.testTag("reader-selection-look-up"),
                    leadingIcon = { LucideGlyph(Lucide.BookOpen, Modifier.size(20.dp), ink) })
                menuItem(InkIcon.Search, stringResource(R.string.reader_search_in_book), "Search in book") { moreMenu = false; onSearch() }
                menuItem(InkIcon.Share, stringResource(R.string.reader_share), "Share") { moreMenu = false; onShare() }
                if (canRemove) menuItem(InkIcon.Trash, stringResource(R.string.reader_remove_marks), "Remove marks") { moreMenu = false; onRemove() }
            }
        }
        action(InkIcon.Close, stringResource(R.string.reader_dismiss_selection), "Dismiss selection", action = onDismiss)
    }
}
