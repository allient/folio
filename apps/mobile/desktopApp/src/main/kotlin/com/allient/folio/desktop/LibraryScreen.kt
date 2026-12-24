package com.allient.folio.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.FolioIcon
import com.allient.folio.LucideGlyph
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.all_notes
import com.allient.folio.desktop.resources.book_failed
import com.allient.folio.desktop.resources.book_send
import com.allient.folio.desktop.resources.book_sending
import com.allient.folio.desktop.resources.book_sent
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.close
import com.allient.folio.desktop.resources.folders
import com.allient.folio.desktop.resources.infinite_canvas
import com.allient.folio.desktop.resources.link_connected
import com.allient.folio.desktop.resources.link_disconnect
import com.allient.folio.desktop.resources.link_ended
import com.allient.folio.desktop.resources.link_getting
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.live
import com.allient.folio.desktop.resources.nothing_found
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.pages
import com.allient.folio.desktop.resources.pdf_making
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.desktop.resources.search
import com.allient.folio.desktop.resources.welcome_body
import com.allient.folio.desktop.resources.welcome_title
import com.composables.icons.lucide.BookUp
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.NotebookText
import com.composables.icons.lucide.PenLine
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.TabletSmartphone
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Unplug
import com.composables.icons.lucide.X
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.text.DateFormat
import java.util.Date

/** What shows before a file is open. */
@Composable
internal fun Welcome(onTablet: () -> Unit, onOpen: () -> Unit, onRemove: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        FolioIcon(Modifier.size(96.dp))
        Spacer(Modifier.height(24.dp))
        Text(stringResource(Res.string.welcome_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(Res.string.welcome_body), Modifier.widthIn(max = 460.dp), color = FolioColors.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onTablet, Modifier.testTag("get-from-tablet")) { Text(stringResource(Res.string.link_title)) }
        TextButton(onOpen, Modifier.padding(top = 4.dp).testTag("open-file")) { Text(stringResource(Res.string.open_file)) }
        // What a tablet that left halfway had sent.
        if (onRemove != null) TextButton(onRemove, Modifier.testTag("remove-kept")) { Text(stringResource(Res.string.remove_title)) }
    }
}

/** Below this the folders wait behind a button. */
private val WIDE = 720.dp

@Composable
internal fun LibraryScreen(library: OpenLibrary, state: DesktopState, choose: Choose, onRemove: (() -> Unit)?) {
    val shown = remember(library, state.query, state.folder) { library.find(state.query, state.folder) }
    val focus = remember { FocusRequester() }
    val live = state.connection?.live?.first
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LaunchedEffect(state.searching) { if (state.searching) { focus.requestFocus(); state.searching = false } }
        val wide = maxWidth >= WIDE
        var menu by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxSize()) {
            if (wide) SideBar(library, state, choose, onRemove) { }
            Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 24.dp else 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!wide) BarButton(Lucide.Menu, stringResource(Res.string.folders), "folders") { menu = true }
                    OutlinedTextField(state.query, { state.query = it }, Modifier.padding(vertical = 16.dp).widthIn(max = 420.dp).fillMaxWidth().focusRequester(focus).testTag("search"), singleLine = true,
                        placeholder = { Text(stringResource(Res.string.search)) }, leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), FolioColors.Muted) })
                }
                val waiting = state.connection?.let { it.fraction < 1f } == true
                if (shown.isEmpty() && !waiting) Text(stringResource(Res.string.nothing_found), Modifier.padding(8.dp), color = FolioColors.Muted)
                LazyVerticalGrid(GridCells.Adaptive(172.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    items(shown, key = { it.id }) { note -> NotebookCard(note, state.pictures, note.id == live) { state.show(note) } }
                }
            }
        }
        if (!wide && menu) Box(Modifier.fillMaxSize().background(FolioColors.Ink.copy(alpha = .3f)).clickable(remember { MutableInteractionSource() }, null) { menu = false }) {
            SideBar(library, state, choose, onRemove) { menu = false }
        }
    }
}

@Composable
private fun SideBar(library: OpenLibrary, state: DesktopState, choose: Choose, onRemove: (() -> Unit)?, onDone: () -> Unit) {
    LazyColumn(Modifier.width(240.dp).fillMaxHeight().background(FolioColors.Sidebar), contentPadding = PaddingValues(12.dp)) {
        item {
            Text(library.name, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TabletStatus(state)
            state.connection?.live?.first?.let(library::note)?.let { note ->
                SideRow(Lucide.PenLine, stringResource(Res.string.live), 0, false, "live", note.title) { state.show(note); onDone() }
            }
            SideRow(Lucide.NotebookText, stringResource(Res.string.all_notes), 0, state.folder == null, "folder-all") { state.folder = null; onDone() }
        }
        items(library.tree, key = { it.first.id }) { (each, depth) -> SideRow(Lucide.Folder, each.name, depth, state.folder == each.id, "folder-${each.name}") { state.folder = each.id; onDone() } }
        item {
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = FolioColors.Hairline)
            if (state.connection == null) SideRow(Lucide.TabletSmartphone, stringResource(Res.string.link_title), 0, false, "get-from-tablet") { state.chooseTablet(); onDone() }
            SideRow(Lucide.BookUp, stringResource(Res.string.book_send), 0, false, "send-book") { choose.books(); onDone() }
            SideRow(Lucide.FolderOpen, stringResource(Res.string.open_file), 0, false, "open-file") { choose.folioFile(); onDone() }
            if (onRemove != null) SideRow(Lucide.Trash2, stringResource(Res.string.remove_title), 0, false, "remove-kept") { onRemove(); onDone() }
        }
    }
}

/** Whether the notes are those of right now. */
@Composable
private fun TabletStatus(state: DesktopState) {
    val connection = state.connection
    if (connection == null) {
        if (state.ended) Text(stringResource(Res.string.link_ended), Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag("tablet-ended"), style = MaterialTheme.typography.bodySmall, color = FolioColors.Muted)
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).testTag("tablet-connected")) {
            if (connection.fraction < 1f) {
                Text(stringResource(Res.string.link_getting), style = MaterialTheme.typography.bodySmall, color = FolioColors.Muted)
                LinearProgressIndicator({ connection.fraction }, Modifier.padding(vertical = 6.dp).fillMaxWidth())
            } else Text(stringResource(Res.string.link_connected, connection.tablet), style = MaterialTheme.typography.bodySmall, color = FolioColors.Sage)
        }
        BarButton(Lucide.Unplug, stringResource(Res.string.link_disconnect), "tablet-disconnect") { state.disconnect() }
    }
}

@Composable
private fun SideRow(icon: ImageVector, label: String, depth: Int, selected: Boolean, tag: String, detail: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) FolioColors.AccentSoft else FolioColors.Sidebar).clickable(onClick = onClick).testTag(tag)
        .padding(start = 12.dp + 16.dp * depth.coerceAtMost(6), end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        LucideGlyph(icon, Modifier.size(18.dp), if (selected || detail != null) FolioColors.Sage else FolioColors.Muted)
        Column(Modifier.padding(start = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NotebookCard(note: Notebook, pictures: PagePictures, live: Boolean, onClick: () -> Unit) {
    val width = with(LocalDensity.current) { 240.dp.roundToPx() }
    // Keyed by the page itself: it is another one after a change on the tablet.
    val image by produceState<ImageBitmap?>(null, note.pages.firstOrNull(), width, pictures) { value = pictures.thumbnail(note, width)?.toComposeImageBitmap() }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.clip(shape).clickable(onClick = onClick).testTag("notebook-${note.title}")) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / PagePictures.THUMBNAIL_RATIO).clip(shape).background(FolioColors.Tile).border(if (live) 2.dp else 1.dp, if (live) FolioColors.Sage else FolioColors.Hairline, shape)) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
        }
        Text(note.title, Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (live) Text(stringResource(Res.string.live), Modifier.padding(start = 4.dp).testTag("live-mark"), style = MaterialTheme.typography.bodySmall, color = FolioColors.Sage)
        val size = if (note.infiniteCanvas) stringResource(Res.string.infinite_canvas) else pluralStringResource(Res.plurals.pages, note.pages.size, note.pages.size)
        val date = remember(note.updatedAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(note.updatedAt)) }
        Text("$date · $size", Modifier.padding(start = 4.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = FolioColors.Muted)
    }
}

/** A small message in the corner that nothing waits for. */
@Composable
private fun CornerCard(tag: String, closing: String, onClose: (() -> Unit)?, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth().testTag(tag), RoundedCornerShape(12.dp), FolioColors.Surface, FolioColors.Ink, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp)) { content() }
            if (onClose != null) BarButton(Lucide.X, closing, "$tag-close", onClose)
        }
    }
}

@Composable
internal fun PdfCard(state: DesktopState) {
    val work = state.pdf ?: return
    CornerCard("pdf-work", stringResource(Res.string.cancel), state::cancelPdf) {
        Text(stringResource(Res.string.pdf_making), style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator({ work.done / work.pages.toFloat() }, Modifier.padding(top = 8.dp).fillMaxWidth())
    }
}

@Composable
internal fun BooksCard(state: DesktopState) {
    val books = state.books
    val now = books.firstOrNull { it.taken == null }
    if (books.isEmpty() || state.connection == null && now != null) return
    CornerCard("books", stringResource(Res.string.close), if (now == null) state::clearBooks else null) {
        books.filter { it.taken != null }.takeLast(4).forEach { book ->
            Text(stringResource(if (book.taken == true) Res.string.book_sent else Res.string.book_failed, book.file.name), Modifier.testTag("book-${book.file.name}"), style = MaterialTheme.typography.bodyMedium)
        }
        if (now != null) {
            Text(stringResource(Res.string.book_sending, now.file.name, (now.progress * 100).toInt()), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator({ now.progress }, Modifier.padding(top = 8.dp).fillMaxWidth())
        }
    }
}
