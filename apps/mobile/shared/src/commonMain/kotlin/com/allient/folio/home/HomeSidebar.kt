package com.allient.folio.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Library navigation. [current] is "today", "home", "search", "recent", "favorites", "trash", "preferences", "about" or "folder:<id>". [counts] are the items in each folder. */
@Composable
internal fun HomeSidebar(folders: List<NoteFolder>, current: String, trashCount: Int, modifier: Modifier, onSelect: (String) -> Unit, onCreateFolder: () -> Unit,
    today: Boolean = false, counts: (String) -> Int = { 0 }, folded: Set<String> = emptySet(), onFold: (String) -> Unit = {}) {
    val rows = remember(folders, folded) { folders.folderTree().unfolded(folded) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    Column(modifier.background(HomeSidebarBackground).padding(horizontal = 12.dp).testTag("home-sidebar")) {
        Row(Modifier.padding(start = 12.dp, top = 20.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            com.allient.folio.FolioSymbol(Modifier.size(width = 25.dp, height = 28.dp), LocalHomeStyle.current.accent)
            Text("Folio", Modifier.padding(start = 11.dp), fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, letterSpacing = (-.4).sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SidebarItem(Symbol.Notes, stringResource(Res.string.nav_library), current == "home", { onSelect("home") }, tag = "notes")
            SidebarItem(Symbol.Search, stringResource(Res.string.nav_search), current == "search", { onSelect("search") }, tag = "search")
            SidebarItem(Symbol.Clock, stringResource(Res.string.sidebar_recent), current == "recent", { onSelect("recent") }, tag = "recent")
            SidebarItem(Symbol.Star, stringResource(Res.string.sidebar_favorites), current == "favorites", { onSelect("favorites") }, tag = "favorites")
            if (today) SidebarItem(Symbol.Cards, stringResource(Res.string.sidebar_today), current == "today", { onSelect("today") }, tag = "today")
            val toggleLabel = stringResource(if (expanded) Res.string.sidebar_collapse_folders else Res.string.sidebar_expand_folders)
            Row(Modifier.padding(top = 18.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(LocalHomeStyle.current.item)).clickable(onClickLabel = toggleLabel) { expanded = !expanded }
                .padding(start = 12.dp).testTag("sidebar-folders"), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.sidebar_folders), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = HomeMuted)
                HomeSymbol(Symbol.ChevronDown, Modifier.padding(start = 6.dp).size(13.dp).rotate(if (expanded) 0f else -90f), tint = HomeMuted)
                Spacer(Modifier.weight(1f))
                val createLabel = stringResource(Res.string.sidebar_create_folder)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onCreateFolder).semantics { contentDescription = createLabel }.testTag("sidebar-create-folder"),
                    contentAlignment = Alignment.Center) { HomeSymbol(Symbol.Plus, Modifier.size(18.dp)) }
            }
            if (expanded) {
                rows.forEach { (folder, depth, holds) ->
                    val tag = folder.name.lowercase().replace(' ', '-')
                    SidebarItem(null, folder.name, current == "folder:${folder.id}", { onSelect("folder:${folder.id}") }, tag = tag, folder = folder, depth = depth) {
                        counts(folder.id).takeIf { it > 0 }?.let { Text("$it", Modifier.padding(end = if (holds) 0.dp else 10.dp), fontSize = 14.sp, color = HomeMuted) }
                        if (holds) {
                            val open = folder.id !in folded
                            val label = stringResource(if (open) Res.string.sidebar_collapse_folders else Res.string.sidebar_expand_folders) + ": " + folder.name
                            Box(Modifier.size(48.dp).clip(CircleShape).clickable { onFold(folder.id) }.semantics { contentDescription = label }.testTag("sidebar-fold-$tag"),
                                contentAlignment = Alignment.Center) { HomeSymbol(Symbol.ChevronDown, Modifier.size(15.dp).rotate(if (open) 0f else -90f)) }
                        }
                    }
                }
                if (folders.isEmpty()) Text(stringResource(Res.string.sidebar_no_folders), Modifier.padding(start = 12.dp, top = 2.dp, bottom = 8.dp), fontSize = 14.sp, color = HomeMuted)
            }
        }
        SidebarItem(Symbol.Trash, stringResource(Res.string.home_trash_title), current == "trash", { onSelect("trash") }, tag = "trash-bin") {
            if (trashCount > 0) Text("$trashCount", Modifier.padding(end = 10.dp), fontSize = 14.sp, color = HomeMuted)
        }
        SidebarItem(Symbol.Gear, stringResource(Res.string.prefs_title), current == "preferences", { onSelect("preferences") }, tag = "preferences")
        SidebarItem(Symbol.Info, stringResource(Res.string.about_title), current == "about", { onSelect("about") }, tag = "about")
        Spacer(Modifier.height(16.dp))
    }
}

/** [tag] gives the test tag `sidebar-<tag>`, which stays English whatever the app language. */
@Composable
private fun SidebarItem(symbol: Symbol?, label: String, selected: Boolean, onClick: () -> Unit, tag: String, folder: NoteFolder? = null, depth: Int = 0, trailing: @Composable RowScope.() -> Unit = {}) {
    val style = LocalHomeStyle.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(style.item)).background(if (selected) com.allient.folio.FolioColors.Well else Color.Transparent)
        .clickable(onClick = onClick).padding(start = 12.dp + 16.dp * depth.coerceAtMost(4), end = 4.dp)
        .testTag("sidebar-$tag").semantics { this.selected = selected },
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
            when {
                folder != null -> ClothSwatch(BookCloth.of(folder.color))
                symbol != null -> HomeSymbol(symbol, Modifier.size(22.dp))
            }
        }
        Text(label, Modifier.weight(1f).padding(start = 13.dp), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = HomeInk)
        trailing()
    }
}

/** Phones: Material's navigation bar with the places used most, under the thumb, and room at its end for Create. The rest is in the drawer. */
@Composable
internal fun HomeBottomBar(current: String, today: Boolean, behind: HazeState, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val paper = MaterialTheme.colorScheme.surfaceContainer
    val under = HomeBackground
    // Frosted glass: what scrolls under the bar shows through, blurred, with enough of the bar's own colour to read the names over any cover.
    // Android 11 and older can't blur it: there the bar is as good as solid.
    val glass = remember(paper, under) { HazeBlurStyle {
        backgroundColor(under)
        blurRadius(24.dp)
        colorEffects(listOf(HazeColorEffect.tint(paper.copy(alpha = .68f))))
        fallbackColorEffect(HazeColorEffect.tint(paper.copy(alpha = .97f)))
    } }
    val colors = NavigationBarItemDefaults.colors(unselectedIconColor = HomeInk, unselectedTextColor = HomeInk)
    val places = listOfNotNull(Triple("home", Symbol.Notes, Res.string.nav_library), Triple("today", Symbol.Cards, Res.string.sidebar_today).takeIf { today },
        Triple("folders", Symbol.Folder, Res.string.nav_folders), Triple("search", Symbol.Search, Res.string.nav_search))
    // The library already keeps clear of the system bars; the inset here is the room for Create.
    NavigationBar(modifier.hazeBlur(HazeInput.Sources(behind), glass).testTag("home-bottom-bar"), containerColor = Color.Transparent, windowInsets = WindowInsets(left = 4.dp, right = 88.dp)) {
        places.forEach { (id, symbol, name) ->
            val on = id == current
            NavigationBarItem(on, { onSelect(id) }, icon = { HomeSymbol(symbol, Modifier.size(24.dp), tint = LocalContentColor.current) }, modifier = Modifier.testTag("nav-$id"), colors = colors,
                label = { Text(stringResource(name), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium) })
        }
    }
}
