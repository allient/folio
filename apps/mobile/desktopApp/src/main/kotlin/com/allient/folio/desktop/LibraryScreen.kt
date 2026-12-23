package com.allient.folio.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.allient.folio.desktop.resources.infinite_canvas
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.nothing_found
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.pages
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.desktop.resources.search
import com.allient.folio.desktop.resources.welcome_body
import com.allient.folio.desktop.resources.welcome_title
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.NotebookText
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.TabletSmartphone
import com.composables.icons.lucide.Trash2
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What shows before a file is open. */
@Composable
internal fun Welcome(onTablet: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        FolioIcon(Modifier.size(96.dp))
        Spacer(Modifier.height(24.dp))
        Text(stringResource(Res.string.welcome_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(Res.string.welcome_body), Modifier.widthIn(max = 460.dp), color = FolioColors.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onTablet, Modifier.testTag("get-from-tablet")) { Text(stringResource(Res.string.link_title)) }
        TextButton(onOpen, Modifier.padding(top = 4.dp).testTag("open-file")) { Text(stringResource(Res.string.open_file)) }
    }
}

@Composable
internal fun LibraryScreen(library: OpenLibrary, pictures: PagePictures, query: String, folder: String?, onQuery: (String) -> Unit, onFolder: (String?) -> Unit, onTablet: () -> Unit, onOpenFile: () -> Unit, onRemove: (() -> Unit)?, onNotebook: (Notebook) -> Unit) {
    val shown = remember(library, query, folder) { library.find(query, folder) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.width(240.dp).fillMaxHeight().background(FolioColors.Sidebar), contentPadding = PaddingValues(12.dp)) {
            item {
                Text(library.name, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                SideRow(Lucide.NotebookText, stringResource(Res.string.all_notes), 0, folder == null, "folder-all") { onFolder(null) }
            }
            items(library.tree, key = { it.first.id }) { (each, depth) -> SideRow(Lucide.Folder, each.name, depth, folder == each.id, "folder-${each.name}") { onFolder(each.id) } }
            item { SideRow(Lucide.TabletSmartphone, stringResource(Res.string.link_title), 0, false, "get-from-tablet", onTablet) }
            item { SideRow(Lucide.FolderOpen, stringResource(Res.string.open_file), 0, false, "open-file", onOpenFile) }
            if (onRemove != null) item { SideRow(Lucide.Trash2, stringResource(Res.string.remove_title), 0, false, "remove-kept", onRemove) }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            OutlinedTextField(query, onQuery, Modifier.padding(vertical = 16.dp).widthIn(max = 420.dp).fillMaxWidth().testTag("search"), singleLine = true,
                placeholder = { Text(stringResource(Res.string.search)) }, leadingIcon = { LucideGlyph(Lucide.Search, Modifier.size(18.dp), FolioColors.Muted) })
            if (shown.isEmpty()) Text(stringResource(Res.string.nothing_found), Modifier.padding(8.dp), color = FolioColors.Muted)
            LazyVerticalGrid(GridCells.Adaptive(172.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                items(shown, key = { it.id }) { note -> NotebookCard(note, pictures) { onNotebook(note) } }
            }
        }
    }
}

@Composable
private fun SideRow(icon: ImageVector, label: String, depth: Int, selected: Boolean, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) FolioColors.AccentSoft else FolioColors.Sidebar).clickable(onClick = onClick).testTag(tag)
        .padding(start = 12.dp + 16.dp * depth.coerceAtMost(6), end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        LucideGlyph(icon, Modifier.size(18.dp), if (selected) FolioColors.Sage else FolioColors.Muted)
        Text(label, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NotebookCard(note: Notebook, pictures: PagePictures, onClick: () -> Unit) {
    val width = with(LocalDensity.current) { 240.dp.roundToPx() }
    val image by produceState<ImageBitmap?>(null, note.id, width) { value = pictures.thumbnail(note, width)?.toComposeImageBitmap() }
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).testTag("notebook-${note.title}")) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f / PagePictures.THUMBNAIL_RATIO).clip(RoundedCornerShape(12.dp)).background(FolioColors.Tile).border(1.dp, FolioColors.Hairline, RoundedCornerShape(12.dp))) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
        }
        Text(note.title, Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (note.infiniteCanvas) stringResource(Res.string.infinite_canvas) else pluralStringResource(Res.plurals.pages, note.pages.size, note.pages.size),
            Modifier.padding(start = 4.dp, bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = FolioColors.Muted)
    }
}
