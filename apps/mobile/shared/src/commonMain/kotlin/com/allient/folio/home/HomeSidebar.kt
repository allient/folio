package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Library navigation. [current] is "home", "recent", "favorites", "trash", "preferences", "about" or "folder:<id>". */
@Composable
internal fun HomeSidebar(folders: List<NoteFolder>, current: String, trashCount: Int, modifier: Modifier, onSelect: (String) -> Unit, onCreateFolder: () -> Unit,
                         folded: Set<String> = emptySet(), onFold: (String) -> Unit = {}) {
    val rows = remember(folders, folded) { folders.folderTree().unfolded(folded) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    Column(modifier.background(HomeSidebarBackground).padding(horizontal = 12.dp).testTag("home-sidebar")) {
        Row(Modifier.padding(start = 12.dp, top = 20.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            com.allient.folio.FolioSymbol(Modifier.size(width = 25.dp, height = 28.dp))
            Text("Folio", Modifier.padding(start = 10.dp), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, letterSpacing = (-.3).sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SidebarItem(Symbol.Notes, stringResource(Res.string.sidebar_notes), current == "home", { onSelect("home") }, tag = "notes")
            SidebarItem(Symbol.Folder, stringResource(Res.string.sidebar_folders), false, { expanded = !expanded }, tag = "folders") {
                val createLabel = stringResource(Res.string.sidebar_create_folder)
                val toggleLabel = stringResource(if (expanded) Res.string.sidebar_collapse_folders else Res.string.sidebar_expand_folders)
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onCreateFolder).semantics { contentDescription = createLabel }.testTag("sidebar-create-folder"),
                    contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(15.dp)) }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { expanded = !expanded }.semantics { contentDescription = toggleLabel },
                    contentAlignment = Alignment.Center) { HomeSymbol(Symbol.ChevronDown, Modifier.size(15.dp).rotate(if (expanded) 0f else -90f)) }
            }
            if (expanded) {
                rows.forEach { (folder, depth, holds) ->
                    val tag = folder.name.lowercase().replace(' ', '-')
                    SidebarItem(null, folder.name, current == "folder:${folder.id}", { onSelect("folder:${folder.id}") }, tag = tag, indent = true, folder = folder, depth = depth) {
                        if (holds) {
                            val open = folder.id !in folded
                            val label = stringResource(if (open) Res.string.sidebar_collapse_folders else Res.string.sidebar_expand_folders) + ": " + folder.name
                            Box(Modifier.size(48.dp).clip(CircleShape).clickable { onFold(folder.id) }.semantics { contentDescription = label }.testTag("sidebar-fold-$tag"),
                                contentAlignment = Alignment.Center) { HomeSymbol(Symbol.ChevronDown, Modifier.size(15.dp).rotate(if (open) 0f else -90f)) }
                        }
                    }
                }
                if (folders.isEmpty()) Text(stringResource(Res.string.sidebar_no_folders), Modifier.padding(start = 52.dp, top = 4.dp, bottom = 8.dp), fontSize = 12.sp, color = HomeMuted)
            }
            SidebarItem(Symbol.Clock, stringResource(Res.string.sidebar_recent), current == "recent", { onSelect("recent") }, tag = "recent")
            SidebarItem(Symbol.Star, stringResource(Res.string.sidebar_favorites), current == "favorites", { onSelect("favorites") }, tag = "favorites")
            SidebarItem(Symbol.Trash, stringResource(Res.string.home_trash_title), current == "trash", { onSelect("trash") }, tag = "trash-bin") {
                if (trashCount > 0) Text("$trashCount", Modifier.padding(end = 8.dp), fontSize = 12.sp, color = HomeMuted)
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(HomeHairline))
        SidebarItem(Symbol.Gear, stringResource(Res.string.prefs_title), current == "preferences", { onSelect("preferences") }, tag = "preferences")
        SidebarItem(Symbol.Info, stringResource(Res.string.about_title), current == "about", { onSelect("about") }, tag = "about")
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
/** [tag] gives the test tag `sidebar-<tag>`, which stays English whatever the app language. */
private fun SidebarItem(symbol: Symbol?, label: String, selected: Boolean, onClick: () -> Unit, tag: String, indent: Boolean = false, folder: NoteFolder? = null, depth: Int = 0, trailing: @Composable RowScope.() -> Unit = {}) {
    val style = LocalHomeStyle.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(style.item)).background(if (selected) style.soft else Color.Transparent)
        .clickable(onClick = onClick).padding(start = if (indent) 40.dp + 16.dp * depth.coerceAtMost(4) else 12.dp, end = 4.dp)
        .testTag("sidebar-$tag").semantics { this.selected = selected },
        verticalAlignment = Alignment.CenterVertically) {
        when {
            folder != null -> FolderArtwork(folder.color, folder.style, Modifier.size(26.dp, 20.dp))
            symbol != null -> HomeSymbol(symbol, Modifier.size(21.dp), tint = if (selected) style.accent else HomeInk)
        }
        Text(label, Modifier.weight(1f).padding(start = 14.dp), fontSize = if (indent) 14.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) style.accent else HomeInk)
        trailing()
    }
}
