package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import com.allient.folio.FolioSymbol
import com.allient.folio.LucideGlyph
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.assistant_on
import com.allient.folio.desktop.resources.assistant_title
import com.allient.folio.desktop.resources.favorites
import com.allient.folio.desktop.resources.folders
import com.allient.folio.desktop.resources.library
import com.allient.folio.desktop.resources.link_disconnect
import com.allient.folio.desktop.resources.link_again
import com.allient.folio.desktop.resources.link_getting
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.live
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.recent
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.desktop.resources.folders_inside
import com.allient.folio.desktop.resources.update_label
import com.allient.folio.home.FolderArtwork
import com.allient.folio.home.unfolded
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Library
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.PenLine
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.TabletSmartphone
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Unplug
import org.jetbrains.compose.resources.stringResource

/** The mark and the name. */
@Composable
internal fun FolioName(modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    FolioSymbol(Modifier.size(23.dp, 26.dp), FolioColors.Sage)
    Text("Folio", Modifier.padding(start = 10.dp), style = type(20, FontWeight.SemiBold, -.3f), color = FolioColors.Ink)
}

@Composable
internal fun SideBar(library: OpenLibrary, place: Place, state: DesktopState, choose: Choose, onRemove: (() -> Unit)?, modifier: Modifier = Modifier, onDone: () -> Unit) {
    fun go(to: Place) { state.go(to); onDone() }
    BoxWithConstraints(modifier.width(248.dp).fillMaxHeight().background(FolioColors.Sidebar)) {
        // In a low window the actions scroll with the rest, or the folders would have no room.
        val low = maxHeight < 620.dp
        Column {
            Row(Modifier.padding(start = 24.dp, top = 14.dp, end = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) { FolioName(Modifier.weight(1f)); LanguageButton(state); ThemeButton(state) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                item {
                    SideRow(Lucide.Library, stringResource(Res.string.library), place == Place.Library, "folder-all") { go(Place.Library) }
                    SideRow(Lucide.Clock, stringResource(Res.string.recent), place == Place.Recent, "recent") { go(Place.Recent) }
                    SideRow(Lucide.Star, stringResource(Res.string.favorites), place == Place.Favorites, "favorites") { go(Place.Favorites) }
                }
                if (library.tree.isNotEmpty()) item { Text(stringResource(Res.string.folders), Modifier.padding(start = 12.dp, top = 20.dp, bottom = 6.dp), style = type(13, FontWeight.SemiBold), color = FolioColors.Muted) }
                items(library.tree.unfolded(state.folded), key = { it.folder.id }) { (each, depth, holds) ->
                    SideRow({ FolderArtwork(each.color, each.style, Modifier.size(22.dp, 19.dp)) }, each.name, place == Place.Folder(each.id), "folder-${each.name}", depth, fold = if (holds) Fold(each.id in state.folded, stringResource(Res.string.folders_inside, each.name)) { state.fold(each.id) } else null, modifier = Modifier.takesFiles { state.dropped(it, each.id) }) { go(Place.Folder(each.id)) }
                }
                if (low) item { HorizontalDivider(Modifier.padding(vertical = 12.dp), color = FolioColors.Hairline); Actions(state, choose, onRemove, onDone) }
            }
            if (!low) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) { Actions(state, choose, onRemove, onDone) }
            UpdateLabel(state.updates, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
            HorizontalDivider(color = FolioColors.Hairline)
            TabletState(library, state, onDone)
        }
    }
}

@Composable
private fun Actions(state: DesktopState, choose: Choose, onRemove: (() -> Unit)?, onDone: () -> Unit) = Column {
    if (state.connection == null) SideRow(Lucide.TabletSmartphone, stringResource(Res.string.link_title), false, "get-from-tablet") { state.chooseTablet(); onDone() }
    SideRow(Lucide.FolderOpen, stringResource(Res.string.open_file), false, "open-file") { choose.folioFile(); onDone() }
    SideRow({ LucideGlyph(Lucide.Bot, Modifier.size(18.dp), if (state.assistants.reading) FolioColors.Sage else FolioColors.Muted) }, stringResource(Res.string.assistant_title), false, "assistant", detail = if (state.assistants.reading) stringResource(Res.string.assistant_on) else null) { state.assisting = true; onDone() }
    if (onRemove != null) SideRow(Lucide.Trash2, stringResource(Res.string.remove_title), false, "remove-kept") { onRemove(); onDone() }
}

/** Says that there is a newer Folio, until it is installed. */
@Composable
internal fun UpdateLabel(updates: Updates, modifier: Modifier = Modifier) {
    val version = updates.update?.version ?: return
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(shape, onClick = updates::show).background(FolioColors.AccentSoft, shape).testTag("update-label").padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        LucideGlyph(Lucide.Download, Modifier.size(18.dp), FolioColors.Sage)
        Column {
            Text(stringResource(Res.string.update_label), style = type(14, FontWeight.SemiBold))
            Text("Folio $version", style = type(13), color = FolioColors.Muted)
        }
    }
}

/** Whose notes these are, and whether they are those of right now. */
@Composable
private fun TabletState(library: OpenLibrary, state: DesktopState, onDone: () -> Unit) = Column(Modifier.padding(12.dp)) {
    val connection = state.connection
    connection?.live?.first?.let(library::note)?.let { note ->
        SideRow({ LucideGlyph(Lucide.PenLine, Modifier.size(18.dp), FolioColors.Sage) }, stringResource(Res.string.live), false, "live", detail = note.title) { state.show(note); onDone() }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        // A file that was opened has no tablet to be connected to.
        if (connection == null && library.mirrored == null) Text(library.name, style = type(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Column(Modifier.weight(1f).testTag(if (connection != null) "tablet-connected" else "tablet-ended")) {
            ConnectionLabel(connection != null)
            Column(Modifier.padding(start = 17.dp, top = 2.dp)) {
                Text(connection?.tablet ?: library.name, style = type(13), color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (connection != null && connection.fraction < 1f) {
                    Text(stringResource(Res.string.link_getting), style = type(13), color = FolioColors.Muted)
                    LinearProgressIndicator({ connection.fraction }, Modifier.padding(vertical = 6.dp).fillMaxWidth())
                } else state.syncedAt?.let { Text(syncedText(it), Modifier.testTag("synced"), style = type(13), color = FolioColors.Muted) }
            }
        }
        if (connection == null) { if (library.mirrored != null) BarButton(Lucide.RefreshCw, stringResource(Res.string.link_again), "tablet-again") { state.chooseTablet(); onDone() } } else {
            BarButton(Lucide.Unplug, stringResource(Res.string.link_disconnect), "tablet-disconnect") { state.disconnect() }
        }
    }
}

@Composable
private fun SideRow(icon: ImageVector, label: String, selected: Boolean, tag: String, onClick: () -> Unit) =
    SideRow({ LucideGlyph(icon, Modifier.size(18.dp), if (selected) FolioColors.Sage else FolioColors.Muted) }, label, selected, tag, onClick = onClick)

/** The arrow that shows or hides what is inside a folder. */
private class Fold(val closed: Boolean, val label: String, val toggle: () -> Unit)

@Composable
private fun SideRow(icon: @Composable () -> Unit, label: String, selected: Boolean, tag: String, depth: Int = 0, detail: String? = null, fold: Fold? = null, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier, contentAlignment = Alignment.CenterEnd) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).pressable(RoundedCornerShape(8.dp), onClick = onClick).background(if (selected) FolioColors.AccentSoft else FolioColors.Sidebar).semantics { this.selected = selected }.testTag(tag)
        .padding(start = 12.dp + 16.dp * depth.coerceAtMost(6), end = if (fold == null) 12.dp else 40.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.width(22.dp), Alignment.Center) { icon() }
        Column {
            Text(label, style = type(14, if (selected) FontWeight.SemiBold else FontWeight.Normal), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = type(13), color = FolioColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (fold != null) Box(Modifier.size(40.dp).pressable(RoundedCornerShape(8.dp), onClick = fold.toggle).semantics {
        contentDescription = fold.label
        if (fold.closed) expand { fold.toggle(); true } else collapse { fold.toggle(); true }
    }.testTag("fold-$label"), Alignment.Center) { LucideGlyph(Lucide.ChevronDown, Modifier.size(16.dp).rotate(if (fold.closed) -90f else 0f), FolioColors.Muted) }
}
