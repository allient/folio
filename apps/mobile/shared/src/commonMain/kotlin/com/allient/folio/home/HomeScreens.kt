package com.allient.folio.home

import com.allient.folio.DropdownMenu
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.selectable
import knotes.shared.generated.resources.prefs_group_appearance
import knotes.shared.generated.resources.prefs_group_library
import knotes.shared.generated.resources.prefs_group_general
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.toggleable
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Github
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Scale
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Sparkles

@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(if (LocalRail.current) HeaderHeight else 64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        HomeIconButton(Symbol.Back, stringResource(Res.string.home_back_to_library), false, onBack, tag = "back-to-library")
        Text(title, Modifier.weight(1f).padding(start = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = LocalHomeStyle.current.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
    // Beside the rail the sheet's edge parts them.
    if (!LocalRail.current) HorizontalDivider(color = HomeHairline)
}

@Composable
internal fun retentionText(days: Int) =
    if (days > 0) pluralStringResource(Res.plurals.home_trash_retention, days, days) else stringResource(Res.string.home_trash_retention_off)

@Composable
internal fun TrashScreen(
    items: List<TrashItem>, retentionDays: Int, now: Long, formatDate: (Long) -> String,
    preview: @Composable (TrashItem, Modifier) -> Unit, onBack: () -> Unit,
    onRestore: (TrashItem) -> Unit, onDelete: (TrashItem) -> Unit, onEmpty: () -> Unit, bottomSpace: Dp,
) {
    val style = LocalHomeStyle.current
    var confirmDelete by remember { mutableStateOf<TrashItem?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(HomeBackground).testTag("trash-screen")) {
        ScreenHeader(stringResource(Res.string.home_trash_title), onBack) {
            TextButton(onClick = { confirmEmpty = true }, enabled = items.isNotEmpty(), modifier = Modifier.testTag("trash-empty")) { Text(stringResource(Res.string.home_trash_empty_action), color = if (items.isNotEmpty()) HomeDanger else HomeMuted) }
        }
        PageSheet {
        Text(retentionText(retentionDays), Modifier.padding(horizontal = 24.dp, vertical = 14.dp), fontSize = 13.sp, color = HomeMuted)
        if (items.isEmpty()) Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HomeSymbol(Symbol.Trash, Modifier.size(44.dp), tint = HomeLine)
            Text(stringResource(Res.string.home_trash_empty_title), Modifier.padding(top = 16.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium, color = HomeInk)
            Text(stringResource(Res.string.home_trash_empty_detail), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = HomeMuted)
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
          // On phones the two actions move under the item so the title is not squeezed.
          val narrow = maxWidth < 560.dp
          LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomSpace), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { "${it.kind}:${it.id}" }) { item ->
                val left = TrashRules.daysLeft(item.deletedAt, now, retentionDays)
                val actions: @Composable () -> Unit = {
                    TextButton(onClick = { onRestore(item) }, modifier = Modifier.testTag("trash-restore-${item.id}")) { Text(stringResource(Res.string.home_restore), color = style.accent) }
                    TextButton(onClick = { confirmDelete = item }, modifier = Modifier.testTag("trash-delete-${item.id}")) { Text(stringResource(Res.string.home_delete_permanently), color = HomeDanger, maxLines = 2, fontSize = 13.sp) }
                }
                Column(Modifier.fillMaxWidth().widthIn(max = 900.dp).clip(RoundedCornerShape(style.item)).background(com.allient.folio.FolioColors.SurfaceRaised).padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("trash-item-${item.id}")) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(44.dp).aspectRatio(.75f).clip(RoundedCornerShape(style.item / 2)).border(1.dp, HomeLine, RoundedCornerShape(style.item / 2)).background(com.allient.folio.FolioColors.Surface),
                        contentAlignment = Alignment.Center) { preview(item, Modifier.fillMaxSize()) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(Res.string.home_trash_deleted_on, item.detail, formatDate(item.deletedAt)), Modifier.padding(top = 2.dp), fontSize = 11.sp, color = HomeMuted, maxLines = 2)
                        Text(when (left) { null -> stringResource(Res.string.home_trash_kept); 0 -> stringResource(Res.string.home_trash_next_start); else -> pluralStringResource(Res.plurals.home_trash_days_left, left, left) },
                            Modifier.padding(top = 2.dp), fontSize = 11.sp, color = if (left != null && left <= 3) HomeDanger else HomeMuted)
                    }
                    if (!narrow) actions()
                }
                if (narrow) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) { actions() }
                }
            }
          }
        }
        }
    }
    confirmDelete?.let { item -> AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text(stringResource(Res.string.home_delete_permanently_title)) },
        text = { Text(stringResource(when (item.kind) {
            "folder" -> Res.string.home_delete_folder_forever
            "book" -> Res.string.home_delete_book_forever
            else -> Res.string.home_delete_note_forever
        }, item.title)) },
        confirmButton = { TextButton(onClick = { onDelete(item); confirmDelete = null }, modifier = Modifier.testTag("trash-confirm-delete")) { Text(stringResource(Res.string.home_delete_permanently), color = HomeDanger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    if (confirmEmpty) AlertDialog(onDismissRequest = { confirmEmpty = false }, title = { Text(stringResource(Res.string.home_empty_trash_title)) },
        text = { Text(pluralStringResource(Res.plurals.home_empty_trash_text, items.size, items.size)) },
        confirmButton = { TextButton(onClick = { onEmpty(); confirmEmpty = false }, modifier = Modifier.testTag("trash-confirm-empty")) { Text(stringResource(Res.string.home_trash_empty_action), color = HomeDanger) } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(Res.string.home_cancel)) } })
}

/** A titled group of settings rows on one white panel, rows separated by hairlines. */
@Composable
internal fun PreferenceGroup(title: String, heading: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val style = LocalHomeStyle.current
    Text(title, heading.padding(start = 4.dp, top = 28.dp, bottom = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = HomeMuted)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(style.card)).background(com.allient.folio.FolioColors.Surface).border(1.dp, HomeHairline, RoundedCornerShape(style.card)), content = content)
}

@Composable
internal fun PreferenceDivider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = HomeHairline)

/**
 * One setting: its name and a short explanation on the left, its control on the right. [below] is shown under the text
 * across the full width (the accent swatches).
 */
@Composable
internal fun PreferenceRow(title: String, detail: String? = null, modifier: Modifier = Modifier, below: (@Composable () -> Unit)? = null,
                          trailing: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = HomeInk)
                if (detail != null) Text(detail, Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 17.sp, color = HomeMuted)
            }
            trailing()
        }
        if (below != null) Box(Modifier.padding(top = 14.dp)) { below() }
    }
}

/**
 * A select: shows the current choice with a chevron and opens a menu of the options, the current one checked.
 * The button is tagged [tag]; each option keeps the tag the old radio rows had (`"$optionTag-<id>"`).
 */
@Composable
internal fun <T> PreferenceSelect(options: List<Pair<T, String>>, selected: T, tag: String, optionTag: String,
                                  leading: (@Composable (T) -> Unit)? = null, onSelect: (T) -> Unit) {
    val style = LocalHomeStyle.current
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // With room every select of the page has one width, so their chevrons stand in one column.
    val roomy = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    var width by remember { mutableStateOf(0.dp) }
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "select")
    val shape = RoundedCornerShape(style.item)
    Box {
        Row(Modifier.widthIn(min = if (roomy) 220.dp else 132.dp, max = if (roomy) 280.dp else 220.dp).width(IntrinsicSize.Max).onSizeChanged { width = with(density) { it.width.toDp() } }.heightIn(min = 48.dp).clip(shape)
            .border(if (open) 2.dp else 1.dp, if (open) style.accent else HomeLine, shape)
            .clickable(role = Role.DropdownList, onClickLabel = current) { open = true }.padding(start = 16.dp, end = 12.dp).testTag(tag),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            leading?.invoke(selected)
            // The words take the room that is left, which keeps the chevron at the end.
            Text(current, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            HomeSymbol(Symbol.ChevronDown, Modifier.size(20.dp).graphicsLayer { rotationZ = turn }, tint = if (open) style.accent else HomeMuted)
        }
        DropdownMenu(open, { open = false }, Modifier.widthIn(min = width), containerColor = com.allient.folio.FolioColors.Surface) {
            options.forEach { (id, label) ->
                val chosen = id == selected
                DropdownMenuItem(text = { Text(label, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = if (chosen) FontWeight.Medium else FontWeight.Normal, color = HomeInk) },
                    onClick = { open = false; if (!chosen) onSelect(id) },
                    leadingIcon = leading?.let { { it(id) } },
                    trailingIcon = if (chosen) { { HomeSymbol(Symbol.Check, Modifier.size(20.dp), tint = style.accent) } } else null,
                    modifier = Modifier.background(if (chosen) style.soft else Color.Transparent).testTag("$optionTag-$id").semantics { this.selected = chosen })
            }
        }
    }
}

/** The device-language phone icon, or the language's flag. */
@Composable
private fun LanguageMark(tag: String) {
    val flag = com.allient.folio.AppLanguages.supported.firstOrNull { it.tag == tag }?.flag
    if (flag == null) HomeSymbol(Symbol.Smartphone, Modifier.size(18.dp))
    else Text(flag, fontSize = 18.sp, modifier = Modifier.clearAndSetSemantics { })
}

@Composable
internal fun PreferenceSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val style = LocalHomeStyle.current
    Switch(checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = style.accent, checkedThumbColor = com.allient.folio.FolioColors.Knob,
        uncheckedTrackColor = HomeHairline, uncheckedBorderColor = HomeLine, uncheckedThumbColor = com.allient.folio.FolioColors.Knob))
}

/** The accent colours as round swatches; the chosen one has a ring in its own colour. */
@Composable
private fun AccentSwatches(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AccentPresets.forEach { preset ->
            val chosen = preset.id == selected
            val name = accentName(preset)
            Box(Modifier.size(44.dp).clip(CircleShape).border(if (chosen) 2.dp else 0.dp, if (chosen) preset.primary else Color.Transparent, CircleShape)
                .selectable(chosen, role = Role.RadioButton) { onSelect(preset.id) }.padding(5.dp).testTag("accent-${preset.id}")
                .semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxSize().clip(CircleShape).background(preset.primary), contentAlignment = Alignment.Center) {
                    if (chosen) HomeSymbol(Symbol.Check, Modifier.size(16.dp), tint = com.allient.folio.FolioColors.OnAccent)
                }
            }
        }
    }
}

/** The dark theme's background: the ready-made ones, the person's own colour once there is one, and the way to pick another. */
@Composable
private fun DarkBackgroundRow(selected: String, colourPicker: ColourPicker?, onSelect: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val own = com.allient.folio.DarkBackground.isOwn(selected)
    val choices = com.allient.folio.DarkBackground.presets.map { it.first to darkBackgroundName(it.first) } +
        listOfNotNull((selected to selected).takeIf { own }, ("custom" to stringResource(Res.string.dark_background_custom)).takeIf { colourPicker != null })
    PreferenceRow(stringResource(Res.string.prefs_dark_background_title), stringResource(Res.string.prefs_dark_background_detail)) {
        PreferenceSelect(choices, selected, "pref-dark-background", "dark-background", leading = { id ->
            if (id == "custom") HomeSymbol(Symbol.Plus, Modifier.size(18.dp))
            else Box(Modifier.size(18.dp).clip(CircleShape).background(com.allient.folio.DarkBackground.colour(id)).border(1.dp, com.allient.folio.FolioColors.SwatchLine, CircleShape))
        }) { if (it == "custom") picking = true else onSelect(it) }
    }
    if (picking) colourPicker?.invoke(com.allient.folio.DarkBackground.colour(selected).toArgb(), { picking = false }) { argb, _ -> picking = false; onSelect(com.allient.folio.DarkBackground.own(argb)) }
}

/** The ways to move through the library, with their names. A phone has no room for tabs at its side. */
@Composable
internal fun navigationWays(): List<Pair<String, String>> {
    val roomy = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp
    return listOfNotNull(HomeNavigationStyle.TABS to stringResource(Res.string.prefs_navigation_tabs), (HomeNavigationStyle.SIDE to stringResource(Res.string.prefs_side_tabs_title)).takeIf { roomy },
        HomeNavigationStyle.SIDEBAR to stringResource(Res.string.prefs_navigation_sidebar))
}

/** The one of [ways] in use. */
internal fun navigationWay(value: HomePreferences, ways: List<Pair<String, String>>) = value.navigation.takeIf { now -> ways.any { it.first == now } } ?: HomeNavigationStyle.TABS

@Composable
internal fun PreferencesScreen(value: HomePreferences, onChange: (HomePreferences) -> Unit, version: String, onOpenAbout: () -> Unit, bottomSpace: Dp, onOpenBackup: () -> Unit, onOpenPen: (() -> Unit)? = null, onOpenComputer: (() -> Unit)? = null, onOpenBrowser: (() -> Unit)? = null,
    onOpenFolderSync: (() -> Unit)? = null, onOpenAssistant: (() -> Unit)? = null, canLock: Boolean = false, colourPicker: ColourPicker? = null,
    /** Scrolls to the group of the library, once. */ atLibrary: Boolean = false, onShown: () -> Unit = {}) {
    val style = LocalHomeStyle.current
    val scroll = rememberScrollState()
    var libraryAt by remember { mutableIntStateOf(-1) }
    LaunchedEffect(atLibrary, libraryAt >= 0) { if (atLibrary && libraryAt >= 0) { scroll.animateScrollTo(libraryAt); onShown() } }
    var confirmReset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(HomeBackground).testTag("preferences-screen")) {
        // One of the tabs, so it has the library's large title and no way back.
        Row(Modifier.fillMaxWidth().height(HeaderHeight).padding(horizontal = if (LocalRail.current) 26.dp else 28.dp), verticalAlignment = Alignment.CenterVertically) {
            PageMark(Modifier.padding(end = 12.dp))
            PageTitle(stringResource(Res.string.prefs_title))
        }
        PageSheet { Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = PageMargin).padding(bottom = bottomSpace), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                PreferenceGroup(stringResource(Res.string.prefs_group_general)) {
                    val languages = listOf("" to stringResource(Res.string.pref_language_system)) + com.allient.folio.AppLanguages.supported.map { it.tag to it.nativeName }
                    PreferenceRow(stringResource(Res.string.pref_language_title), stringResource(Res.string.pref_language_detail)) {
                        // A flag beside each language and a phone for "Device language" make the list quick to scan.
                        PreferenceSelect(languages, value.language, "pref-language", "language", leading = { tag -> LanguageMark(tag) }) { onChange(value.copy(language = it)) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.profession_pref_title), stringResource(Res.string.profession_pref_detail)) {
                        val choices = (if (value.profession == com.allient.folio.Professions.UNSET) listOf(com.allient.folio.Professions.UNSET) else emptyList()) + com.allient.folio.Professions.ids
                        PreferenceSelect(choices.map { it to professionName(it) }, value.profession, "pref-profession", "profession") { onChange(value.copy(profession = it)) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_fullscreen_title), stringResource(Res.string.prefs_fullscreen_detail),
                        Modifier.toggleable(value.startFullscreen, role = Role.Switch) { onChange(value.copy(startFullscreen = it)) }.testTag("pref-start-fullscreen")) {
                        PreferenceSwitch(value.startFullscreen) { onChange(value.copy(startFullscreen = it)) }
                    }
                }
                PreferenceGroup(stringResource(Res.string.prefs_group_library), Modifier.onPlaced { libraryAt = it.positionInParent().y.toInt() }) {
                    val ways = navigationWays()
                    PreferenceRow(stringResource(Res.string.prefs_navigation_title), stringResource(Res.string.prefs_navigation_detail)) {
                        PreferenceSelect(ways, navigationWay(value, ways), "pref-navigation", "navigation") { onChange(value.copy(navigation = it)) }
                    }
                    PreferenceDivider()
                    if (value.navigation == HomeNavigationStyle.TABS) {
                        PreferenceRow(stringResource(Res.string.prefs_bar_title), stringResource(Res.string.prefs_bar_detail)) {
                            PreferenceSelect(listOf(false to "Material 3", true to stringResource(Res.string.prefs_bar_glass)), value.glassBar, "pref-bar", "bar") { onChange(value.copy(glassBar = it)) }
                        }
                        PreferenceDivider()
                    }
                    PreferenceRow(stringResource(Res.string.prefs_view_title), stringResource(Res.string.prefs_view_detail)) {
                        PreferenceSelect(listOf("grid" to stringResource(Res.string.home_view_grid), "list" to stringResource(Res.string.home_view_list)),
                            value.viewMode, "pref-view", "view") { onChange(value.copy(viewMode = it)) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_by_kind_title), stringResource(Res.string.prefs_by_kind_detail)) {
                        PreferenceSelect(listOf(false to stringResource(Res.string.prefs_by_kind_mixed), true to stringResource(Res.string.prefs_by_kind_on)), value.byKind, "pref-by-kind", "by-kind") { onChange(value.copy(byKind = it)) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_sort_title), stringResource(Res.string.prefs_sort_detail)) {
                        PreferenceSelect(HomeSort.all.map { (id, _) -> id to sortName(id) }, value.sort, "pref-sort", "sort") { onChange(value.copy(sort = it)) }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_trash_title), stringResource(Res.string.prefs_trash_detail)) {
                        PreferenceSelect(TrashRules.retentionOptions.map { (days, _) -> days to retentionName(days) }, value.trashRetentionDays, "pref-retention", "retention") {
                            onChange(value.copy(trashRetentionDays = it))
                        }
                    }
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_ink_search_title), stringResource(Res.string.prefs_ink_search_detail),
                        Modifier.toggleable(value.searchHandwriting, role = Role.Switch) { onChange(value.copy(searchHandwriting = it)) }.testTag("pref-ink-search")) {
                        PreferenceSwitch(value.searchHandwriting) { onChange(value.copy(searchHandwriting = it)) }
                    }
                }
                PreferenceGroup(stringResource(Res.string.prefs_group_appearance)) {
                    PreferenceRow(stringResource(Res.string.prefs_theme_title), stringResource(Res.string.prefs_theme_detail)) {
                        PreferenceSelect(ThemeModes.map { it to themeName(it) }, value.theme, "pref-theme", "theme", leading = { id ->
                            // The phone stands for "Device setting", as in the language list.
                            HomeSymbol(when (id) { "light" -> Symbol.Sun; "dark" -> Symbol.Moon; else -> Symbol.Smartphone }, Modifier.size(18.dp))
                        }) { onChange(value.copy(theme = it)) }
                    }
                    PreferenceDivider()
                    if (value.theme != "light") {
                        DarkBackgroundRow(value.darkBackground, colourPicker) { onChange(value.copy(darkBackground = it)) }
                        PreferenceDivider()
                    }
                    PreferenceRow(stringResource(Res.string.prefs_accent_title), stringResource(Res.string.prefs_accent_detail),
                        below = { AccentSwatches(value.accent) { onChange(value.copy(accent = it)) } })
                    PreferenceDivider()
                    PreferenceRow(stringResource(Res.string.prefs_corners_title), stringResource(Res.string.prefs_corners_detail)) {
                        PreferenceSelect(CornerStyles.map { (id, _) -> id to cornerStyleName(id) }, value.corners, "pref-corners", "corners") { onChange(value.copy(corners = it)) }
                    }
                }
                if (onOpenPen != null) PreferenceGroup(stringResource(Res.string.prefs_pen_title)) {
                    PreferenceRow(stringResource(Res.string.prefs_pen_pressure_title), stringResource(Res.string.prefs_pen_pressure_detail),
                        Modifier.clickable(onClick = onOpenPen).testTag("pref-pen-pressure")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                }
                PreferenceGroup(stringResource(Res.string.prefs_backup_title)) {
                    PreferenceRow(stringResource(Res.string.backup_settings_title), stringResource(Res.string.prefs_backup_detail),
                        Modifier.clickable(onClick = onOpenBackup).testTag("pref-backup-settings")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                    if (onOpenFolderSync != null) {
                        PreferenceDivider()
                        PreferenceRow(stringResource(Res.string.sync_title), stringResource(Res.string.sync_detail),
                            Modifier.clickable(onClick = onOpenFolderSync).testTag("pref-folder-sync")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                    }
                    if (onOpenAssistant != null) {
                        PreferenceDivider()
                        PreferenceRow(stringResource(Res.string.assistant_title), stringResource(Res.string.assistant_detail),
                            Modifier.clickable(onClick = onOpenAssistant).testTag("pref-assistant")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                    }
                    if (onOpenBrowser != null) {
                        PreferenceDivider()
                        PreferenceRow(FOLIO_DROP, stringResource(Res.string.prefs_browser_detail),
                            Modifier.clickable(onClick = onOpenBrowser).testTag("pref-browser")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                    }
                    if (onOpenComputer != null) {
                        PreferenceDivider()
                        PreferenceRow(stringResource(Res.string.prefs_computer_title), stringResource(Res.string.prefs_computer_detail),
                            Modifier.clickable(onClick = onOpenComputer).testTag("pref-computer")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                    }
                }
                PreferenceGroup(stringResource(Res.string.prefs_privacy_title)) {
                    if (canLock) {
                        PreferenceRow(stringResource(Res.string.prefs_lock_title), stringResource(Res.string.prefs_lock_detail),
                            Modifier.toggleable(value.appLock, role = Role.Switch) { onChange(value.copy(appLock = it)) }.testTag("pref-app-lock")) {
                            PreferenceSwitch(value.appLock) { onChange(value.copy(appLock = it)) }
                        }
                        PreferenceDivider()
                    }
                    PreferenceRow(stringResource(Res.string.prefs_usage_title), stringResource(Res.string.prefs_usage_detail),
                        Modifier.toggleable(value.shareUsageStats, role = Role.Switch) { onChange(value.copy(shareUsageStats = it)) }.testTag("pref-usage-stats")) {
                        PreferenceSwitch(value.shareUsageStats) { onChange(value.copy(shareUsageStats = it)) }
                    }
                }
                PreferenceGroup("Folio") {
                    PreferenceRow(stringResource(Res.string.about_title), stringResource(Res.string.about_version, version),
                        Modifier.clickable(onClick = onOpenAbout).testTag("pref-about")) { HomeSymbol(Symbol.ChevronRight, Modifier.size(16.dp)) }
                }
                TextButton(onClick = { confirmReset = true }, modifier = Modifier.padding(top = 24.dp).heightIn(min = 48.dp).testTag("pref-reset"),
                    shape = RoundedCornerShape(style.item)) { Text(stringResource(Res.string.prefs_reset), color = HomeDanger) }
            }
        } }
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false }, title = { Text(stringResource(Res.string.prefs_reset_title)) },
        text = { Text(stringResource(Res.string.prefs_reset_text)) },
        confirmButton = { TextButton(onClick = { onChange(HomePreferences(shareUsageStats = value.shareUsageStats, language = value.language, profession = value.profession, ownColours = value.ownColours, recentSearches = value.recentSearches, appLock = value.appLock)); confirmReset = false }, modifier = Modifier.testTag("pref-confirm-reset")) { Text(stringResource(Res.string.prefs_reset_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(Res.string.home_cancel)) } })
}

private data class AboutLink(val tag: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val subtitle: String, val url: String)

@Composable
internal fun AboutScreen(version: String, bottomSpace: Dp, onBack: () -> Unit) {
    val style = LocalHomeStyle.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val inAppBrowser = com.allient.folio.LocalInAppBrowser.current
    val penButtonTest = com.allient.folio.LocalPenButtonTest.current
    fun openAllient() { inAppBrowser?.invoke(com.allient.folio.FolioLinks.ALLIENT) ?: uriHandler.openUri(com.allient.folio.FolioLinks.ALLIENT) }
    val links = listOf(
        AboutLink("website", Lucide.Globe, stringResource(Res.string.about_link_docs), "folio.allient.io", com.allient.folio.FolioLinks.SITE),
        AboutLink("github", Lucide.Github, stringResource(Res.string.about_link_star), "github.com/allient/folio", com.allient.folio.FolioLinks.GITHUB),
        AboutLink("issues", Lucide.Bug, stringResource(Res.string.about_link_issues), stringResource(Res.string.about_link_issues_detail), com.allient.folio.FolioLinks.ISSUES),
        AboutLink("privacy", Lucide.Shield, stringResource(Res.string.about_link_privacy), "folio.allient.io/privacy", com.allient.folio.FolioLinks.PRIVACY),
        AboutLink("license", Lucide.Scale, stringResource(Res.string.about_link_license), "Apache License 2.0", com.allient.folio.FolioLinks.LICENSE),
    )
    val libraries = listOf("Jetpack Ink" to stringResource(Res.string.about_lib_ink), "PDFium" to stringResource(Res.string.about_lib_pdfium), "PdfBox-Android" to stringResource(Res.string.about_lib_pdfbox),
        "Readium" to stringResource(Res.string.about_lib_readium), "ML Kit Text Recognition" to stringResource(Res.string.about_lib_mlkit), "ML Kit Digital Ink and Language ID" to stringResource(Res.string.about_lib_mlkit_ink), "Zstandard (zstd-jni)" to stringResource(Res.string.about_lib_zstd),
        "RBush, quickselect" to stringResource(Res.string.about_lib_rbush), "OkHttp, lib-recur" to stringResource(Res.string.calendars_title),
        "Lucide" to stringResource(Res.string.about_lib_lucide), "Geist" to stringResource(Res.string.about_lib_geist),
        "Excalifont, Caveat, Kalam…" to stringResource(Res.string.about_lib_hand_fonts), "Unicode CLDR" to stringResource(Res.string.about_lib_cldr))
    @Composable fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
        Text(title, Modifier.padding(top = 28.dp, bottom = 10.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(style.card)).background(com.allient.folio.FolioColors.Surface).border(1.dp, HomeHairline, RoundedCornerShape(style.card)), content = content)
    }
    Column(Modifier.fillMaxSize().background(HomeBackground).testTag("about-screen")) {
        ScreenHeader(stringResource(Res.string.about_title), onBack)
        PageSheet { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 20.dp, bottom = bottomSpace), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                // Small "Made at Allient" badge, like the one in the README; opens allient.io inside the app.
                val openAllientLabel = stringResource(Res.string.about_open_allient)
                val madeAtAllient = stringResource(Res.string.about_made_at_allient)
                @Composable fun MadeAtAllient(modifier: Modifier) {
                    Row(modifier.clip(RoundedCornerShape(4.dp)).height(IntrinsicSize.Min)
                        .clickable(role = Role.Button, onClickLabel = openAllientLabel) { openAllient() }
                        .semantics(mergeDescendants = true) { contentDescription = madeAtAllient }.testTag("about-maintainer"),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.about_made_at), Modifier.fillMaxHeight().background(com.allient.folio.FolioBrand.BadgeLabel).padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 12.sp, color = com.allient.folio.FolioBrand.BadgeText)
                        Box(Modifier.fillMaxHeight().background(com.allient.folio.FolioBrand.BadgeLogo).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            com.allient.folio.AllientLogo(Modifier.height(13.dp))
                        }
                    }
                }
                // On a phone the badge beside the title left the title and tagline a few letters wide (issue #16): it goes on its own line under the version there.
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val compact = maxWidth < 460.dp
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp)) {
                        com.allient.folio.FolioIcon(Modifier.size(if (compact) 64.dp else 84.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Folio", fontSize = if (compact) 26.sp else 30.sp, fontWeight = FontWeight.SemiBold, color = HomeInk, letterSpacing = (-.5).sp)
                            Text(stringResource(Res.string.about_tagline), Modifier.padding(top = 2.dp), fontSize = 15.sp, color = com.allient.folio.FolioColors.Sage)
                            Text(stringResource(Res.string.about_version, version), Modifier.padding(top = 10.dp).clip(RoundedCornerShape(style.pill)).background(style.soft).padding(horizontal = 12.dp, vertical = 4.dp).testTag("about-version")
                                .then(if (penButtonTest != null) Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { penButtonTest() }) } else Modifier),
                                fontSize = 13.sp, color = HomeInk, maxLines = 1)
                            if (compact) MadeAtAllient(Modifier.padding(top = 10.dp))
                        }
                        if (!compact) MadeAtAllient(Modifier.align(Alignment.Top).padding(top = 6.dp))
                    }
                }
                Column(Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(style.card)).background(style.soft.copy(alpha = .5f)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.about_privacy_title), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = HomeInk)
                    Text(stringResource(Res.string.about_privacy_body),
                        fontSize = 14.sp, lineHeight = 21.sp, color = HomeInk)
                    Text(stringResource(Res.string.about_privacy_internet),
                        fontSize = 13.sp, lineHeight = 19.sp, color = HomeMuted)
                }
                var whatsNew by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                if (whatsNew) WhatsNewDialog(version) { whatsNew = false }
                Section(stringResource(Res.string.whats_new_title)) {
                    val title = stringResource(Res.string.about_whats_new)
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button) { whatsNew = true }.padding(horizontal = 16.dp, vertical = 8.dp).testTag("about-whats-new"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(style.item)).background(style.soft), contentAlignment = Alignment.Center) { com.allient.folio.LucideGlyph(Lucide.Sparkles, Modifier.size(20.dp), style.accent) }
                        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = HomeInk)
                        HomeSymbol(Symbol.ChevronRight, Modifier.size(18.dp), tint = HomeMuted)
                    }
                }
                Section(stringResource(Res.string.about_links)) {
                    links.forEachIndexed { index, link ->
                        val openLabel = stringResource(Res.string.home_open_item, link.title)
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClickLabel = openLabel) { uriHandler.openUri(link.url) }
                            .padding(horizontal = 16.dp, vertical = 8.dp).testTag("about-link-${link.tag}").semantics { contentDescription = "${link.title}, ${link.subtitle}" },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(style.item)).background(style.soft), contentAlignment = Alignment.Center) {
                                com.allient.folio.LucideGlyph(link.icon, Modifier.size(20.dp), style.accent)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(link.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = HomeInk)
                                Text(link.subtitle, fontSize = 13.sp, color = HomeMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            com.allient.folio.LucideGlyph(Lucide.ExternalLink, Modifier.size(18.dp), HomeMuted)
                        }
                        if (index < links.lastIndex) HorizontalDivider(Modifier.padding(start = 68.dp), color = HomeHairline)
                    }
                }
                Section(stringResource(Res.string.about_libraries)) {
                    libraries.forEachIndexed { index, (name, use) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(name, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = HomeInk)
                            Text(use, Modifier.weight(1.3f), fontSize = 13.sp, color = HomeMuted, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                        if (index < libraries.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = HomeHairline)
                    }
                }
                Text(stringResource(Res.string.about_footer), Modifier.padding(top = 24.dp, bottom = 8.dp).clickable(role = Role.Button, onClickLabel = stringResource(Res.string.about_open_allient)) { openAllient() }.testTag("about-allient").fillMaxWidth(),
                    fontSize = 13.sp, color = HomeMuted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } }
    }
}
