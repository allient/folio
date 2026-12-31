package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.allient.folio.FolioColors
import com.allient.folio.FolioDialogSurface
import com.allient.folio.FolioIcons
import com.allient.folio.LucideGlyph
import com.allient.folio.StudyChoice
import com.allient.folio.StudyStep
import com.allient.folio.StudyStepKind
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val CARDS_SHOWN = 12

/** Which notes the cards come from. A tap opens the note, where its cards are made and deleted; the switch leaves them out of the review. */
@Composable
internal fun Cards(host: TodayHost, thing: @Composable (String, Modifier) -> Unit, onMake: () -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(if (host.cards.isEmpty()) Res.string.study_make_cards else Res.string.study_cards_hint), fontSize = 15.sp, lineHeight = 21.sp, color = FolioColors.Muted)
    MainButton(stringResource(Res.string.study_new_cards), "study-make-cards", Modifier.padding(vertical = 16.dp).fillMaxWidth(), onMake)
    if (host.cards.isEmpty()) return
    // The order stays while a switch is used; only the number of cards due moves a note.
    val cards = host.cards.sortedWith(compareByDescending<com.allient.folio.CardCount> { it.due }.thenBy { it.title.lowercase() })
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = FolioColors.Surface) {
        Column(Modifier.padding(8.dp)) {
            // What the switches under it do.
            Text(stringResource(Res.string.study_step_review), Modifier.align(Alignment.End).padding(start = 12.dp, end = 12.dp, top = 6.dp), fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted)
            (if (all) cards else cards.take(CARDS_SHOWN)).forEach { count ->
                val on = count.notebookId !in host.choice.leftOut
                val label = stringResource(Res.string.study_cards_ask, count.title)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { host.onOpen(StudyStep(StudyStepKind.Write, count.notebookId, count.title, 0)) }
                    .heightIn(min = 72.dp).padding(horizontal = 12.dp).testTag("study-cards-${count.title}"), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp, 54.dp).graphicsLayer { alpha = if (on) 1f else .45f }, contentAlignment = Alignment.Center) { thing(count.notebookId, Modifier.fillMaxHeight().aspectRatio(DESK_ASPECT, matchHeightConstraintsFirst = true)) }
                    Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                        Text(count.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = if (on) FolioColors.Ink else FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(pluralStringResource(Res.plurals.study_cards_count, count.total, count.total) + if (on && count.due > 0) " · " + stringResource(Res.string.study_cards_due, count.due) else "",
                            fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Switch(on, { host.onChoice(host.choice.withCards(count.notebookId, it)) }, Modifier.testTag("study-cards-on-${count.title}").semantics { contentDescription = label })
                }
            }
            if (!all && cards.size > CARDS_SHOWN) TextButton({ all = true }, Modifier.heightIn(min = 48.dp).testTag("study-cards-all")) { Text(stringResource(Res.string.study_show_all, cards.size)) }
        }
    }
}

/** A window over the library: its name and a close button over [content], which scrolls. */
@Composable
internal fun HomeWindow(title: String, tag: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
    BoxWithConstraints(Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
        FolioDialogSurface(Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = minOf(maxHeight, 720.dp)).testTag(tag)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
                    HomeIconButton(Symbol.Close, stringResource(Res.string.home_close), false, onDismiss, tag = "$tag-close")
                }
                content()
            }
        }
    }
}

/** Everything that can be studied, the last opened first, with a tick on what is on the list ([listed]). A tap puts it on or takes it off at once. */
@Composable
internal fun StudyListDialog(
    notebooks: List<HomeNotebook>, books: List<HomeBook>, folders: List<NoteFolder>, listed: List<String>,
    /** The cards due today, or null when there are none at all. */
    due: Int?,
    thing: @Composable (String, Modifier) -> Unit, pile: @Composable (Modifier) -> Unit, onToggle: (String) -> Unit, onDismiss: () -> Unit,
) = HomeWindow(stringResource(Res.string.study_choose), "study-list", onDismiss) {
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("all") }
    val focus = remember { FocusRequester() }
    class Entry(val id: String, val title: String, val kind: String, val at: Long, val folder: String?)
    val entries = remember(notebooks, books) {
        (books.filter { !it.missing }.map { Entry(it.id, it.title, "books", maxOf(it.openedAt, it.createdAt), it.folderId) } +
            notebooks.map { Entry(it.id, it.title, if (it.infinite) "canvas" else "notes", maxOf(it.openedAt, it.updatedAt), it.folderId) }).sortedByDescending { it.at }
    }
    val shown = entries.filter { (kind == "all" || it.kind == kind) && LibrarySearch.fold(query.trim()) in LibrarySearch.fold(it.title) }
    SearchField(query, { query = it }, focus, Modifier.fillMaxWidth().padding(horizontal = 20.dp), tag = "study-search") {}
    FilterTabs(listOf("all" to stringResource(Res.string.home_segment_all), "books" to stringResource(Res.string.home_segment_books), "notes" to stringResource(Res.string.home_segment_notes), "canvas" to stringResource(Res.string.home_segment_canvas)),
        kind, { kind = it }, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        if (due != null && kind == "all" && query.isBlank()) item(StudyChoice.CARDS) {
            Choice(stringResource(Res.string.study_cards_to_review), stringResource(Res.string.study_cards_due, due), StudyChoice.CARDS in listed, "study-pick-cards", { onToggle(StudyChoice.CARDS) }) { pile(Modifier.size(52.dp, 44.dp)) }
        }
        items(shown, key = { it.id }) { entry ->
            val type = stringResource(when (entry.kind) { "books" -> Res.string.study_type_book; "canvas" -> Res.string.home_type_canvas; else -> Res.string.study_type_notebook })
            Choice(entry.title, listOfNotNull(type, folders.firstOrNull { it.id == entry.folder }?.name).joinToString(" · "), entry.id in listed, "study-pick-${entry.title}", { onToggle(entry.id) }) {
                thing(entry.id, Modifier.height(54.dp).aspectRatio(DESK_ASPECT, matchHeightConstraintsFirst = true))
            }
        }
        if (shown.isEmpty()) item("none") { Text(stringResource(Res.string.study_nothing_found), Modifier.padding(horizontal = 12.dp, vertical = 24.dp), fontSize = 15.sp, color = FolioColors.Muted) }
    }
}

/** The two ways to make cards: write new ones by hand, or cover the answers in a note that is there (the last opened first). */
@Composable
internal fun NotePicker(notebooks: List<HomeNotebook>, folders: List<NoteFolder>, thing: @Composable (String, Modifier) -> Unit, onWrite: () -> Unit, onAsk: (() -> Unit)? = null, onPick: (String) -> Unit, onDismiss: () -> Unit) = HomeWindow(stringResource(Res.string.study_new_cards), "study-notes", onDismiss) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // A page with nothing on it has nothing to cover.
    val notes = remember(notebooks) { notebooks.filter { !it.blank }.sortedByDescending { maxOf(it.openedAt, it.updatedAt) } }
    val shown = notes.filter { LibrarySearch.fold(query.trim()) in LibrarySearch.fold(it.title) }
    Start(FolioIcons.Pencil, stringResource(Res.string.study_write_cards), stringResource(Res.string.study_write_cards_text), "study-write-cards", onWrite)
    if (onAsk != null) { Spacer(Modifier.height(10.dp)); Start(FolioIcons.Chat, stringResource(Res.string.study_ask_cards), stringResource(Res.string.study_ask_cards_text), "study-ask-cards", onAsk) }
    if (notes.isEmpty()) { Spacer(Modifier.height(20.dp)); return@HomeWindow }
    Text(stringResource(Res.string.study_cover_note), Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp).semantics { heading() }, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
    // A handful is quicker to look through than to search.
    if (notes.size > 6) SearchField(query, { query = it }, focus, Modifier.fillMaxWidth().padding(horizontal = 20.dp), tag = "study-notes-search") {}
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp)) {
        items(shown, key = { it.id }) { note ->
            Choice(note.title, listOfNotNull(stringResource(if (note.infinite) Res.string.home_type_canvas else Res.string.study_type_notebook), folders.firstOrNull { it.id == note.folderId }?.name).joinToString(" · "), null, "study-note-${note.title}", { onPick(note.id) }) {
                thing(note.id, Modifier.height(54.dp).aspectRatio(DESK_ASPECT, matchHeightConstraintsFirst = true))
            }
        }
        if (shown.isEmpty()) item("none") { Text(stringResource(Res.string.study_nothing_found), Modifier.padding(horizontal = 12.dp, vertical = 24.dp), fontSize = 15.sp, lineHeight = 21.sp, color = FolioColors.Muted) }
    }
}

/** A way to begin, as a wide button that says what happens. */
@Composable
private fun Start(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, tag: String, onClick: () -> Unit) =
    Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FolioColors.AccentSoft).clickable(role = Role.Button, onClick = onClick).heightIn(min = 80.dp).padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(FolioColors.SageStrong, CircleShape), contentAlignment = Alignment.Center) { LucideGlyph(icon, Modifier.size(22.dp), FolioColors.OnAccent) }
        Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
            Text(title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink)
            Text(text, fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Ink)
        }
        LucideGlyph(FolioIcons.Right, Modifier.size(20.dp), FolioColors.Ink)
    }

@Composable
private fun Choice(title: String, detail: String, on: Boolean?, tag: String, onToggle: () -> Unit, picture: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).then(if (on == null) Modifier.clickable(role = Role.Button, onClick = onToggle) else Modifier.toggleable(on, role = Role.Checkbox) { onToggle() }).heightIn(min = 72.dp).padding(horizontal = 12.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { picture() }
        Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
            Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = FolioColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on == null) LucideGlyph(FolioIcons.Right, Modifier.size(20.dp), FolioColors.Muted)
        else Box(Modifier.size(26.dp).background(if (on) FolioColors.SageStrong else Color.Transparent, CircleShape).then(if (on) Modifier else Modifier.border(1.5.dp, FolioColors.Muted, CircleShape)), contentAlignment = Alignment.Center) {
            if (on) LucideGlyph(FolioIcons.Check, Modifier.size(16.dp), FolioColors.OnAccent)
        }
    }
}
