package com.allient.folio.home

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Platform-neutral presentation models. Persistence and ink rendering are supplied by the host.
/** [deletedAt] > 0 means the folder is in Trash; its notebooks and books keep their folderId and show as unfiled. */
data class NoteFolder(val id: String, val name: String, val color: String = "sage", val style: String = "classic", val deletedAt: Long = 0,
    /** The folder this one sits in; null (or a folder that is gone or in Trash) means the library root. */
    val parentId: String? = null,
    /** The day of the exam this folder's notes are for, as days since 1970-01-01; 0 when there is none. Stored as `exam`, only when set. */
    val exam: Int = 0)
/**
 * The folder [folder] sits in, or null for the library root. A parent that is missing, in Trash (not in this list) or
 * that would close a loop counts as the root, so every folder stays reachable.
 */
fun List<NoteFolder>.parentOf(folder: NoteFolder): String? {
    val byId = associateBy { it.id }
    val parent = folder.parentId?.let(byId::get) ?: return null
    var step: NoteFolder? = parent
    var hops = 0
    while (step != null && hops++ <= size) {
        if (step.id == folder.id) return null
        step = step.parentId?.let(byId::get)
    }
    return parent.id
}

/** Folders depth-first, each followed by its subfolders, with their depth: for the sidebar and the move lists. */
fun List<NoteFolder>.folderTree(): List<Pair<NoteFolder, Int>> {
    val children = groupBy { parentOf(it) }
    val tree = mutableListOf<Pair<NoteFolder, Int>>()
    fun visit(parent: String?, depth: Int) { children[parent].orEmpty().forEach { tree += it to depth; visit(it.id, depth + 1) } }
    visit(null, 0)
    return tree
}
/** A line of a sidebar: [holds] when there are folders in it, which show unless it is folded. */
data class FolderRow(val folder: NoteFolder, val depth: Int, val holds: Boolean)
/** The lines of [folderTree] while the folders of [folded] are closed. */
fun List<Pair<NoteFolder, Int>>.unfolded(folded: Set<String>): List<FolderRow> {
    var closed = Int.MAX_VALUE
    return mapIndexedNotNull { index, (folder, depth) ->
        if (depth > closed) return@mapIndexedNotNull null
        val holds = (getOrNull(index + 1)?.second ?: 0) > depth
        closed = if (holds && folder.id in folded) depth else Int.MAX_VALUE
        FolderRow(folder, depth, holds)
    }
}
/** The folders that [id] lies in: open these and it shows. */
fun List<NoteFolder>.above(id: String): Set<String> {
    val byId = associateBy { it.id }; val all = mutableSetOf<String>()
    var step = byId[id]?.let(::parentOf)
    while (step != null && all.add(step)) step = byId[step]?.let(::parentOf)
    return all
}
/** [ids] and every folder inside them at any depth: a folder can't move into itself or one of its own subfolders. */
fun List<NoteFolder>.withSubfolders(ids: Set<String>): Set<String> {
    val result = ids.toMutableSet()
    var grew = true
    while (grew) {
        grew = false
        forEach { folder -> val parent = parentOf(folder); if (parent != null && parent in result && result.add(folder.id)) grew = true }
    }
    return result
}

/** Moves the folders [ids] into [target] (null: the library root). A folder inside another moved one keeps its place in it. */
fun List<NoteFolder>.moveFolders(ids: Set<String>, target: String?): List<NoteFolder> {
    if (target != null && target in withSubfolders(ids)) return this
    val outermost = ids.filter { id -> id !in withSubfolders(ids - id) }.toSet()
    return map { if (it.id in outermost) it.copy(parentId = target) else it }
}
data class LibrarySettings(val folders: List<NoteFolder> = emptyList(), val downloaded: Set<String> = emptySet()) {
    val activeFolders get() = folders.filter { it.deletedAt == 0L }
}
data class HomeNotebook(
    val id: String, val title: String, val pageCount: Int, val folderId: String?,
    val favorite: Boolean, val openedAt: Long, val updatedAt: Long, val dateLabel: String,
    val tags: List<String>, val searchableText: String, val currentPage: Int = 1,
    val infinite: Boolean = false, val createdAt: Long = updatedAt, val deletedAt: Long = 0,
    /** Page height / width of a notebook of wide pages; 0 for the usual portrait page. */
    val pageAspect: Float = 0f,
    /** The cover's choice ([com.allient.folio.NotebookCovers]), "" for the page itself. */
    val cover: String = "",
    /** Nothing was put in it yet. */
    val blank: Boolean = false,
)
data class HomeBook(
    val id: String, val title: String, val author: String, val format: String, val folderId: String?,
    val favorite: Boolean, val openedAt: Long, val createdAt: Long, val dateLabel: String,
    val progress: Float, val pageCount: Int, val missing: Boolean, val deletedAt: Long = 0,
    /** The page a PDF is open at, from 1; 0 when it was never opened or has no fixed pages (EPUB). */
    val page: Int = 0,
)

internal data class FolderMosaicItem(val id: String, val folderId: String?, val isBook: Boolean, val updatedAt: Long)

/** Match the active tab, exclude Trash, and bound each folder to four recent thumbnails. */
internal fun folderMosaicItems(notebooks: List<HomeNotebook>, books: List<HomeBook>, segment: String): Map<String?, List<FolderMosaicItem>> {
    val items = buildList {
        notebooks.filter { it.deletedAt == 0L && (segment == "all" || (segment == "canvas" && it.infinite) || (segment == "notes" && !it.infinite)) }
            .forEach { add(FolderMosaicItem(it.id, it.folderId, false, maxOf(it.updatedAt, it.openedAt))) }
        if (segment == "all" || segment == "books") books.filter { it.deletedAt == 0L }
            .forEach { add(FolderMosaicItem(it.id, it.folderId, true, maxOf(it.openedAt, it.createdAt))) }
    }
    return items.sortedWith(compareByDescending<FolderMosaicItem> { it.updatedAt }.thenBy { it.isBook }.thenBy { it.id })
        .groupBy { it.folderId }.mapValues { (_, contents) -> contents.take(4) }
}

/** Sort IDs are stored; the English names are fallbacks, the UI shows [sortName]. */
object HomeSort { const val Edited = "edited"; const val Created = "created"; const val Type = "type"; const val Name = "name"
    val all = listOf(Edited to "Last edit", Created to "Date created", Type to "File type", Name to "Name") }

/** Persisted by the host. The home menu and the Preferences screen edit the same values. */
data class HomePreferences(
    val accent: String = "sage", val corners: String = "rounded", val viewMode: String = "grid",
    val sort: String = HomeSort.Edited, val startFullscreen: Boolean = false, val trashRetentionDays: Int = 30,
    /** App language tag from [com.allient.folio.AppLanguages], or "" to follow the system. Stored by the platform. */
    val language: String = "",
    /** Anonymous usage statistics (Google Analytics). Stored by the platform analytics layer, not in home preferences. */
    val shareUsageStats: Boolean = true,
    /** Read handwritten pages on the device so the library search finds them. Off until asked: it downloads a language model. */
    val searchHandwriting: Boolean = false,
    /** What the person uses Folio for ([com.allient.folio.Professions]); "" until asked. */
    val profession: String = "",
    /** [ThemeModes]: "system" follows the device's light or dark setting. */
    val theme: String = "system",
    /** The background of the dark theme ([com.allient.folio.DarkBackground]). */
    val darkBackground: String = com.allient.folio.DarkBackground.DEFAULT,
    /** The colours the person made for folders and covers, as [com.allient.folio.InkColours] keeps them. */
    val ownColours: List<Int> = emptyList(),
    /** The last things searched for in the library, newest first ([LibrarySearch.remember]). Only ever on this device. */
    val recentSearches: List<String> = emptyList(),
    /** Ask for the device's fingerprint, face or PIN to open Folio. Stored by the platform, which also does the asking. */
    val appLock: Boolean = false,
    /** [HomeNavigationStyle]: tabs, tabs at the side of an upright tablet too, or the sidebar with the folders (issue #61). */
    val navigation: String = HomeNavigationStyle.TABS,
    /** The bar at the bottom floats as a piece of glass ([GlassBar]) instead of Material's bar. */
    val glassBar: Boolean = false,
    /** The library shows folders, notes, canvases and books each under its own title, as it did before 1.1. */
    val byKind: Boolean = false,
)

/** [id] is stored; [name] is the English fallback, the UI shows [accentName]. */
@Immutable data class AccentPreset(val id: String, val name: String, val primary: Color, val soft: Color)
val AccentPresets = listOf(
    AccentPreset("sage", "Sage", Color(0xFF2F7A68), Color(0xFFE3EFEA)),
    AccentPreset("morning", "Morning", Color(0xFFC9803A), Color(0xFFFBEEDD)),
    AccentPreset("evening", "Evening", Color(0xFF5A5A9C), Color(0xFFE9E8F5)),
    AccentPreset("sea", "Sea", Color(0xFF2E6E9C), Color(0xFFE2EDF6)),
    AccentPreset("forest", "Forest", Color(0xFF3E6A36), Color(0xFFE5EEE1)),
    AccentPreset("lavender", "Lavender", Color(0xFF8768AE), Color(0xFFF0EAF7)),
    AccentPreset("desert", "Desert", Color(0xFFAE6140), Color(0xFFF6E7DF)),
    AccentPreset("graphite", "Graphite", Color(0xFF3E4347), Color(0xFFE8E9EA)),
)
/** Corner style IDs with English fallback names; the UI shows [cornerStyleName]. */
val CornerStyles = listOf("sharp" to "Sharp", "rounded" to "Rounded", "soft" to "Soft")
/** Stored theme values; the UI shows each in the app language. */
val ThemeModes = listOf("system", "light", "dark")

@Immutable data class HomeStyle(val accent: Color, val soft: Color, val card: Dp, val item: Dp, val pill: Dp) {
    /** The title of a page, beside Folio's mark: the accent, deep enough to read as text (light in the dark theme). */
    val title: Color get() = androidx.compose.ui.graphics.lerp(accent, com.allient.folio.FolioColors.Ink, if (com.allient.folio.FolioColors.dark) .5f else .3f)
}
fun homeStyle(preferences: HomePreferences, dark: Boolean = false): HomeStyle {
    val preset = AccentPresets.firstOrNull { it.id == preferences.accent } ?: AccentPresets.first()
    // In the dark theme the accent's pale tint becomes a dark wash of the accent.
    val soft = if (dark) androidx.compose.ui.graphics.lerp(com.allient.folio.FolioColors.Surface, preset.primary, .28f) else preset.soft
    val accent = com.allient.folio.FolioColors.accent(preset.primary)
    return when (preferences.corners) {
        "sharp" -> HomeStyle(accent, soft, 3.dp, 4.dp, 6.dp)
        "soft" -> HomeStyle(accent, soft, 24.dp, 22.dp, 28.dp)
        else -> HomeStyle(accent, soft, 14.dp, 12.dp, 22.dp)
    }
}
val LocalHomeStyle = staticCompositionLocalOf { homeStyle(HomePreferences()) }

/** One deleted library item, as listed on the Trash screen. kind is "note", "book" or "folder". */
data class TrashItem(val kind: String, val id: String, val title: String, val detail: String, val deletedAt: Long)

object TrashRules {
    const val DAY = 86_400_000L
    /** Retention days with English fallback names; the UI shows [retentionName]. */
    val retentionOptions = listOf(7 to "7 days", 30 to "30 days", 0 to "Never auto-delete")
    /** retentionDays <= 0 means "never auto-delete". */
    fun expired(deletedAt: Long, now: Long, retentionDays: Int) = deletedAt > 0 && retentionDays > 0 && now - deletedAt >= retentionDays * DAY
    fun daysLeft(deletedAt: Long, now: Long, retentionDays: Int): Int? =
        if (retentionDays <= 0) null else ((deletedAt + retentionDays * DAY - now + DAY - 1) / DAY).toInt().coerceAtLeast(0)
}

// Getters, not values: they follow the theme (FolioColors) every time they are read.
internal val HomeInk: Color get() = com.allient.folio.FolioColors.Ink
internal val HomeMuted: Color get() = com.allient.folio.FolioColors.Muted
internal val HomeLine: Color get() = com.allient.folio.FolioColors.Line
internal val HomeHairline: Color get() = com.allient.folio.FolioColors.Hairline
/** Screen and sidebar backgrounds: warm paper tones from the brand kit; cards and pages stay white (dark grey in the dark theme). */
internal val HomeBackground: Color get() = com.allient.folio.FolioColors.Background
internal val HomeSidebarBackground: Color get() = com.allient.folio.FolioColors.Sidebar
internal val HomeDanger: Color get() = com.allient.folio.FolioColors.Danger

/** The exams of folder [id] and of those it is in, on [today] or later (days since 1970-01-01). */
fun List<NoteFolder>.examsOf(id: String?, today: Int): List<Int> {
    val byId = associateBy { it.id }; val seen = mutableSetOf<String>(); val exams = mutableSetOf<Int>()
    var folder = id?.let(byId::get)
    while (folder != null && seen.add(folder.id)) {
        if (folder.deletedAt == 0L && folder.exam > 0 && folder.exam >= today) exams += folder.exam
        folder = parentOf(folder)?.let(byId::get)
    }
    return exams.sorted()
}
