package com.allient.folio.home

import com.allient.folio.DropdownMenu
import com.allient.folio.newFolderId
import com.allient.folio.FolioDialogSurface
import com.allient.folio.FolioIcons


import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.InfinitePaper
import com.allient.folio.LucideGlyph
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.*
import androidx.compose.foundation.shape.CircleShape
import com.allient.folio.NotebookTemplateCatalog
import com.allient.folio.NewNoteMemory
import com.allient.folio.NewNotePage
import com.allient.folio.PagePaper
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.BorderStroke
import kotlin.math.abs
import kotlin.math.roundToInt
import com.allient.folio.infinitePaperColorName
import com.allient.folio.infinitePaperPatternName
import com.allient.folio.templateCategoryName
import com.allient.folio.templateHeading
import com.allient.folio.templateName
import knotes.shared.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val Ink: Color get() = HomeInk
private val Muted: Color get() = HomeMuted
private val Line: Color get() = HomeLine
/** The name of the feature, the same in every language. */
const val FOLIO_DROP = "FolioDrop"
private enum class HomeView { Home, Recent, Favorites }
/** How many lines of a folded kind the list shows. */
private const val FoldedLines = 4
internal enum class Symbol(val icon: ImageVector) {
    Trash(FolioIcons.Trash), Copy(FolioIcons.Copy), Rename(FolioIcons.Rename), Share(FolioIcons.Share), Folder(FolioIcons.Folder),
    All(FolioIcons.Grid), Star(FolioIcons.Favorite), Clock(FolioIcons.Recent), Chat(FolioIcons.Chat), Hub(FolioIcons.Template), Tag(FolioIcons.Tag),
    Search(FolioIcons.Search), Menu(Lucide.Menu), Back(FolioIcons.Back), Plus(FolioIcons.Plus), Close(FolioIcons.Close), More(Lucide.Menu),
    Download(Lucide.Download), ChevronDown(FolioIcons.Down), Today(FolioIcons.Timer), Cards(FolioIcons.Flashcards), Smartphone(Lucide.Smartphone), ChevronRight(FolioIcons.Right), ChevronLeft(FolioIcons.Left), Calendar(FolioIcons.Calendar),
    Check(FolioIcons.Check), Gear(FolioIcons.Settings), Info(FolioIcons.Info), Sidebar(FolioIcons.Sidebar), Book(FolioIcons.Book), Notes(FolioIcons.Library),
    Dots(Lucide.EllipsisVertical), Moon(FolioIcons.Night), Sun(FolioIcons.Light), Select(Lucide.SquareCheck), Open(Lucide.ExternalLink),
    // Create menu: one distinct icon per action.
    NewNotebook(FolioIcons.Notebook), NewCanvas(FolioIcons.Canvas), NewFolder(FolioIcons.FolderNew), Scan(FolioIcons.Scan),
    ImportBook(FolioIcons.Book), ImportAsNotebook(FolioIcons.Import), ImportBackup(FolioIcons.Backup), FolioDrop(Lucide.MonitorSmartphone), Cover(Lucide.BookImage),
}
/** The screens that keep the tabs beside or under them. */
private val mainScreens = setOf("home", "search", "today", "calendar", "trash", "backups", "preferences", "about")
private val segments = listOf("all" to Res.string.home_segment_all, "notes" to Res.string.home_segment_notes, "canvas" to Res.string.home_segment_canvas, "books" to Res.string.home_segment_books)

private sealed interface Entry { val key: String; val title get() = ""; val changed get() = 0L; val created get() = 0L; val opened get() = 0L; val type get() = "" }
private data class FolderEntry(val folder: NoteFolder?) : Entry { override val key get() = "folder:${folder?.id ?: "root"}" }
private data class NoteEntry(val note: HomeNotebook) : Entry {
    override val key get() = "note:${note.id}"; override val title get() = note.title; override val changed get() = note.updatedAt
    override val created get() = note.createdAt; override val opened get() = note.openedAt; override val type get() = if (note.infinite) "canvas" else "notes"
}
private data class BookEntry(val book: HomeBook) : Entry {
    override val key get() = "book:${book.id}"; override val title get() = book.title; override val changed get() = maxOf(book.openedAt, book.createdAt)
    override val created get() = book.createdAt; override val opened get() = book.openedAt; override val type get() = book.format
}
private data class Section(val key: String, val title: String, val entries: List<Entry>)

private fun <T> List<T>.sortedFor(sort: String, recent: Boolean, name: (T) -> String, edited: (T) -> Long, created: (T) -> Long, type: (T) -> String, opened: (T) -> Long): List<T> = when {
    recent -> sortedByDescending(opened)
    sort == HomeSort.Name -> sortedBy { name(it).lowercase() }
    sort == HomeSort.Created -> sortedByDescending(created)
    sort == HomeSort.Type -> sortedWith(compareBy(type).thenBy { name(it).lowercase() })
    else -> sortedByDescending(edited)
}

@Composable
fun NotebookHome(
    notebooks: List<HomeNotebook>, settings: LibrarySettings, isSaving: Boolean,
    onSettingsChange: (LibrarySettings) -> Unit, onImport: () -> Unit,
    /** False while another first-run prompt (the usage-statistics choice) is on screen, so the two dialogs never stack. */
    professionPromptReady: Boolean = true,
    onOpen: (String) -> Unit,
    /** Name, template (an infinite paper for canvases), folder, infinite, then for pages the paper colour ("" white) and page shape (0 = portrait), the cover ([com.allient.folio.NotebookCovers]) and a callback the host calls with true once the note exists (the sheet closes) or false after showing an error (the sheet stays, draft kept). */
    onCreate: (String, String, String?, Boolean, String, Float, String, (Boolean) -> Unit) -> Unit,
    /** Moves items of one kind ("note", "book" or "folder") to Trash. */
    onTrash: (String, Set<String>) -> Unit, onFavorite: (String) -> Unit, onMove: (String, String?) -> Unit,
    thumbnail: @Composable (String, Modifier) -> Unit,
    onBackAction: ((() -> Unit)?) -> Unit = {},
    onRename: (String, String) -> Unit,
    onCopy: (String) -> Unit,
    onExport: (String, String) -> Unit,
    onOpenSettings: () -> Unit = {},
    /** The backup page as a tab of its own, given the room its end needs; without it (iPad) [onOpenSettings] opens the page. */
    backups: (@Composable (Dp) -> Unit)? = null,
    /** Whether the host has an app lock to switch on (not on iPad). */
    canLock: Boolean = false,
    /** Opens the host's pen pressure settings; the Preferences screen hides the row when null. */
    onOpenPenSettings: (() -> Unit)? = null,
    /** Opens the screen that sends the notes to a computer; null where there is none (iPad). */
    onOpenComputer: (() -> Unit)? = null,
    /** Opens **FolioDrop**, the notes in a browser; null where there is none (iPad). */
    onOpenBrowser: (() -> Unit)? = null,
    /** Opens **Sync folder**; null where there is none (iPad). */
    onOpenFolderSync: (() -> Unit)? = null,
    /** Opens the assistant's settings, and the assistant itself once it is set up. */
    onOpenAssistant: (() -> Unit)? = null, onAsk: (() -> Unit)? = null,
    onExportLibraryBackup: () -> Unit = {},
    templatePreview: (@Composable (String, Modifier) -> Unit)? = null,
    /** Draws a template on a page of the chosen colour and shape; the New note sheet falls back to [templatePreview]. */
    pagePreview: PagePreview? = null,
    /** The user's own page templates (Custom tab of the New note sheet); the tab is hidden when null. */
    ownTemplates: OwnTemplates? = null,
    /** What the New note sheet starts with (the last colour, size and orientation, recent custom colours) and where changes are kept; [colourPicker] opens the host's picker for "Custom…". */
    newNoteMemory: NewNoteMemory = NewNoteMemory(), onNewNoteMemory: ((NewNoteMemory) -> NewNoteMemory) -> Unit = {}, colourPicker: ColourPicker? = null,
    /** The host's picker for a folder's or cover's own colour; the name it may give is not used. */
    coverPicker: ColourPicker? = null,
    books: List<HomeBook> = emptyList(),
    bookCover: @Composable (String, Modifier) -> Unit = { _, _ -> },
    onOpenBook: (String) -> Unit = {}, onImportBook: (String?) -> Unit = {}, onImportPdfNotebook: (String?) -> Unit = {},
    /** Scans paper into a new notebook in the folder being viewed; hidden when null. */
    onScan: ((String?) -> Unit)? = null,
    /** Live boards (the Live tab). The tab is hidden when [onOpenBoard] is null. */
    boards: List<HomeBoard> = emptyList(),
    boardPreview: @Composable (String, Modifier) -> Unit = { _, _ -> },
    onOpenBoard: ((String) -> Unit)? = null,
    onNewBoard: (String) -> Unit = {},
    onRenameBoard: (String, String) -> Unit = { _, _ -> },
    onDeleteBoard: (String) -> Unit = {},
    /** The zoom every infinite canvas opens at (1 = 100 %), chosen on the new-canvas screen; hidden when the setter is null. */
    canvasOpeningZoom: Float = 1f, onCanvasOpeningZoom: ((Float) -> Unit)? = null, endlessPage: Boolean = false,
    onMoveBook: (String, String?) -> Unit = { _, _ -> }, onFavoriteBook: (String, Boolean) -> Unit = { _, _ -> },
    onRestore: (String, String) -> Unit = { _, _ -> }, onDeleteForever: (String, Set<String>) -> Unit = { _, _ -> }, onEmptyTrash: () -> Unit = {},
    preferences: HomePreferences = HomePreferences(), onPreferencesChange: (HomePreferences) -> Unit = {},
    /** Changes a notebook's cover (id, choice); the covers are hidden when null. [ownCovers] are the person's pictures and [coverPicture] draws one. */
    onCover: ((String, String) -> Unit)? = null, ownCovers: OwnCovers? = null, coverPicture: CoverPicture? = null,
    /** Shows What's new over the library now ([WhatsNew.due]); [onWhatsNewSeen] is called when it is closed. */
    whatsNew: Boolean = false, onWhatsNewSeen: () -> Unit = {},
    now: () -> Long = { 0L }, formatDate: (Long) -> String = { "" }, appVersion: String = "",
    /** The Today screen (the next study session, exams, cards due); hidden when null. */
    today: TodayHost? = null,
    /** The calendar; hidden when null. */
    calendar: CalendarHost? = null,
    /** A message of the host's (backups, saving), above the library's own content. */
    banner: (@Composable () -> Unit)? = null,
) {
    var screen by rememberSaveable { mutableStateOf("home") }
    var viewName by rememberSaveable { mutableStateOf(HomeView.Home.name) }
    val view = HomeView.entries.firstOrNull { it.name == viewName } ?: HomeView.Home
    val favorites = view == HomeView.Favorites
    var segmentName by rememberSaveable { mutableStateOf("all") }
    // Favorites shows every kind, each under its own title.
    val segment = if (favorites) "all" else segmentName
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    /** The window with the tags is open. */
    var choosingTag by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    /** The sidebar over a narrow screen is open, and the one beside a wide screen stays. */
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var sidebarPinned by rememberSaveable { mutableStateOf(true) }
    var foldedPlaces by rememberSaveable(saver = listSaver<MutableState<Set<String>>, String>({ it.value.toList() }, { mutableStateOf(it.toSet()) })) { mutableStateOf(setOf()) }
    var menu by remember { mutableStateOf(false) }
    /** What the menu of the library is choosing: one of its [MenuChoice]s. */
    var choosing by remember { mutableStateOf<String?>(null) }
    var fabMenu by remember { mutableStateOf(false) }
    var newBoard by remember { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    /** The kinds shown whole ("+Home:all:notes") or folded ("-Home:all:notes") by hand. */
    var folds by rememberSaveable(saver = listSaver<MutableState<Set<String>>, String>({ it.value.toList() }, { mutableStateOf(it.toSet()) })) { mutableStateOf(setOf()) }
    /** The folders unfolded in the list. */
    var unfolded by rememberSaveable(saver = listSaver<MutableState<Set<String>>, String>({ it.value.toList() }, { mutableStateOf(it.toSet()) })) { mutableStateOf(setOf()) }
    var selected by rememberSaveable(saver = listSaver<MutableState<Set<String>>, String>({ it.value.toList() }, { mutableStateOf(it.toSet()) })) { mutableStateOf(setOf()) }
    var bulkMove by rememberSaveable { mutableStateOf(false) }
    var bulkDelete by rememberSaveable { mutableStateOf(false) }
    var folderDialog by rememberSaveable { mutableStateOf(false) }
    // Saved by id so the folder editor survives rotation; the folder itself is looked up from settings.
    var editedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    val editedFolder = editedFolderId?.let { id -> settings.folders.firstOrNull { it.id == id } }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameTitle by rememberSaveable { mutableStateOf("") }
    var dragArmedId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var moveId by rememberSaveable { mutableStateOf<String?>(null) }
    var moveFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var moveBookId by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by rememberSaveable { mutableStateOf("blank") }
    var draftName by rememberSaveable { mutableStateOf("") }
    var infiniteCanvas by rememberSaveable { mutableStateOf(false) }
    var infinitePattern by rememberSaveable { mutableStateOf(InfinitePaper().template) }
    var paperColor by rememberSaveable { mutableStateOf("white") }
    var paperPicked by rememberSaveable { mutableStateOf(false) }
    var pageSize by rememberSaveable { mutableStateOf(NewNotePage.DEFAULT_SIZE) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    var sheetTab by rememberSaveable { mutableStateOf("General") }
    var cover by rememberSaveable { mutableStateOf("") }
    var coverOpen by rememberSaveable { mutableStateOf(false) }
    var coverShelf by rememberSaveable { mutableStateOf("general") }
    var coverNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    /** A notebook as its card shows it: its cover, or its page. */
    val notePreview: @Composable (String, Modifier) -> Unit = { id, modifier ->
        val chosen = notebooks.firstOrNull { it.id == id }?.cover.orEmpty()
        if (chosen.isEmpty()) thumbnail(id, modifier) else NotebookCover(chosen, modifier, coverPicture)
    }
    // One tap on Create makes one note, however fast the second comes.
    var creating by remember { mutableStateOf(false) }
    // Resolved when shown, so the message is in the current app language.
    var notice by remember { mutableStateOf<(@Composable () -> String)?>(null) }
    val exitSelection = { selecting = false; selected = emptySet() }
    DisposableEffect(screen, search.isEmpty(), folderId, tag, selecting, view, dragArmedId, drawerOpen) {
        onBackAction(when {
            drawerOpen -> ({ drawerOpen = false })
            screen == "search" && search.isNotEmpty() -> ({ search = "" })
            screen == "about" -> ({ screen = "preferences" })
            screen != "home" -> ({ screen = "home" })
            selecting -> exitSelection
            dragArmedId != null -> ({ dragArmedId = null; notice = null })
            tag != null -> ({ tag = null })
            folderId != null -> ({ folderId = null; dragArmedId = null })
            view != HomeView.Home -> ({ viewName = HomeView.Home.name })
            else -> null
        })
        onDispose { onBackAction(null) }
    }
    val style = homeStyle(preferences, com.allient.folio.FolioColors.dark)
    val liveNotes = notebooks.filter { it.deletedAt == 0L }
    val liveBooks = books.filter { it.deletedAt == 0L }
    val folders = settings.activeFolders
    val coverColours = CoverColourBook(preferences.ownColours, coverPicker) { onPreferencesChange(preferences.copy(ownColours = it)) }
    val folderIds = folders.map { it.id }.toSet()
    fun placed(id: String?) = id?.takeIf { it in folderIds }
    val currentFolder = folders.firstOrNull { it.id == folderId }
    // Inside a subfolder, Back and "move out" go to the folder above, not straight to the library.
    val parentFolderId = currentFolder?.let { folders.parentOf(it) }
    val upName = folders.firstOrNull { it.id == parentFolderId }?.name ?: stringResource(Res.string.home_all_folders)
    LaunchedEffect(folderId, currentFolder) { if (folderId != null && currentFolder == null) folderId = null }
    val nextNotebookName = stringResource(Res.string.home_default_notebook_name, liveNotes.size + 1)
    val nextCanvasName = stringResource(Res.string.home_default_canvas_name, liveNotes.size + 1)
    val newNote = { infinite: Boolean ->
        draftName = if (infinite) nextCanvasName else nextNotebookName; selection = "blank"; infiniteCanvas = infinite; infinitePattern = InfinitePaper().template
        paperColor = newNoteMemory.startColour(com.allient.folio.FolioColors.dark); paperPicked = newNoteMemory.picked; pageSize = newNoteMemory.sizeId; landscape = newNoteMemory.landscape; sheetTab = "General"; cover = ""; coverOpen = false; screen = "create"
    }
    // Plain, not Compose state: they change on every frame of a scroll and are only read while a note is dragged.
    val bounds = remember { mutableMapOf<String, Rect>() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragPoint by remember { mutableStateOf(Offset.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    val changeScreen: (String) -> Unit = { screen = it; notice = null }
    val global = tag != null
    val recent = view == HomeView.Recent && !global
    val noteMatches = liveNotes.filter { n ->
        val inView = when {
            global -> true
            view == HomeView.Recent -> n.openedAt > 0
            view == HomeView.Favorites -> n.favorite
            else -> placed(n.folderId) == folderId
        }
        inView && (tag == null || n.tags.any { it.equals(tag, true) })
    }.sortedFor(preferences.sort, recent, { it.title }, { it.updatedAt }, { it.createdAt }, { if (it.infinite) "canvas" else "notes" }, { it.openedAt })
    val bookMatches = (if (tag != null) emptyList() else liveBooks.filter { b ->
        val inView = when {
            global -> true
            view == HomeView.Recent -> b.openedAt > 0
            view == HomeView.Favorites -> b.favorite
            else -> placed(b.folderId) == folderId
        }
        inView
    }).sortedFor(preferences.sort, recent, { it.title }, { maxOf(it.openedAt, it.createdAt) }, { it.createdAt }, { it.format }, { it.openedAt })
    val showNotes = segment == "all" || segment == "notes"
    val showCanvas = segment == "all" || segment == "canvas"
    val showBooks = segment == "all" || segment == "books"
    val folderPreviews = remember(liveNotes, liveBooks, segment) { folderMosaicItems(liveNotes, liveBooks, segment) }
    val itemPreview: @Composable (FolderMosaicItem, Modifier) -> Unit = { item, modifier ->
        if (item.isBook) bookCover(item.id, modifier) else notePreview(item.id, modifier)
    }
    @Composable fun folderCount(id: String) = liveNotes.count { placed(it.folderId) == id && ((it.infinite && showCanvas) || (!it.infinite && showNotes)) } + (if (showBooks) liveBooks.count { placed(it.folderId) == id } else 0)
    @Composable fun countLabel(count: Int) = pluralStringResource(libraryCountPlural(segment), count, count)
    fun latest(id: String) = maxOf(liveNotes.filter { placed(it.folderId) == id }.maxOfOrNull { it.updatedAt } ?: 0L, liveBooks.filter { placed(it.folderId) == id }.maxOfOrNull { it.openedAt } ?: 0L)
    @Composable fun folderDetail(id: String): String {
        val subfolders = folders.count { folders.parentOf(it) == id }
        val items = countLabel(folderCount(id))
        return if (subfolders == 0) items else pluralStringResource(Res.plurals.home_folder_detail, subfolders, subfolders, items)
    }
    fun sortedFolders(list: List<NoteFolder>): List<NoteFolder> =
        when (preferences.sort) { HomeSort.Name, HomeSort.Type -> list.sortedBy { it.name.lowercase() }; HomeSort.Edited -> list.sortedByDescending { latest(it.id) }; else -> list }
    val folderMatches = (when {
        view != HomeView.Home || tag != null -> emptyList()
        else -> folders.filter { folders.parentOf(it) == folderId }
    }).let(::sortedFolders)
    fun documents(notes: List<HomeNotebook>, books: List<HomeBook>): List<Entry> = (notes.filter { if (it.infinite) showCanvas else showNotes }.map(::NoteEntry) + (if (showBooks) books.map(::BookEntry) else emptyList()))
        .sortedFor(preferences.sort, recent, { it.title }, { it.changed }, { it.created }, { it.type }, { it.opened })
    // Favorites always has a shelf for each kind; the library when asked. Recent and a tag stay in one piece.
    val shelves = !global && (favorites || view == HomeView.Home && preferences.byKind)
    val sections = buildList {
        if (folderId != null && dragArmedId != null) add(Section("parent", stringResource(Res.string.home_section_move_out), listOf(FolderEntry(null))))
        if (folderMatches.isNotEmpty()) add(Section("folders", stringResource(Res.string.home_section_folders), folderMatches.map(::FolderEntry)))
        // Without shelves everything else is one grid: what a thing is shows in its shape.
        val documents = documents(noteMatches, bookMatches)
        if (shelves) listOf("notes" to Res.string.home_segment_notes, "canvas" to Res.string.home_segment_canvas, "books" to Res.string.home_segment_books).forEach { (kind, title) ->
            documents.filter { entry -> kind == when (entry) { is NoteEntry -> if (entry.note.infinite) "canvas" else "notes"; else -> "books" } }
                .takeIf { it.isNotEmpty() }?.let { add(Section(kind, stringResource(title), it)) }
        }
        else if (documents.isNotEmpty()) add(Section("documents", "", documents))
    }
    val list = preferences.viewMode == "list" && !favorites // Favorites are always cards.
    // The list unfolds a folder in place. Recent, favourites and tags are flat: what they show can lie anywhere.
    val kinds = sections.count { it.key != "folders" && it.key != "parent" }
    fun foldKey(section: Section) = "$viewName:$segment:${section.key}"
    /** Beside other kinds each starts folded, so all of them are in sight; one alone is shown whole. Folders open for what is dragged to them. */
    fun shelfOpen(section: Section) = section.key == "folders" && dragArmedId != null || "+${foldKey(section)}" in folds ||
        "-${foldKey(section)}" !in folds && (if (section.key == "folders") kinds == 0 else segment != "all" || kinds <= 1)
    fun turnShelf(section: Section) { val open = shelfOpen(section); val key = foldKey(section); folds = folds - "+$key" - "-$key" + (if (open) "-" else "+").plus(key) }
    // While things are ticked every shelf of the list is open: nothing out of sight is moved or deleted.
    val rowsIn: Map<String, List<TreeRow<Entry>>> = if (!list) emptyMap() else {
        val foldersIn = folders.groupBy { folders.parentOf(it) }
        val notesIn = liveNotes.groupBy { placed(it.folderId) }; val booksIn = liveBooks.groupBy { placed(it.folderId) }
        val inside: (String) -> List<Entry> = { id -> sortedFolders(foldersIn[id].orEmpty()).map(::FolderEntry) + documents(notesIn[id].orEmpty(), booksIn[id].orEmpty()) }
        fun tree(entries: List<Entry>) = treeRows(entries, unfolded, { (it as? FolderEntry)?.folder?.id }, { inside(it).isNotEmpty() }, inside)
        val shown = sections.filter { it.key != "parent" }
        if (shelves) shown.associate { it.key to tree(if (selecting || shelfOpen(it)) it.entries else it.entries.take(FoldedLines)) }
        else mapOf("" to tree(shown.flatMap { it.entries }))
    }
    val rows = rowsIn.values.flatten()
    /** Folding a folder also lets go of what was ticked in it: nothing out of sight is moved or deleted. */
    val fold: (String) -> Unit = { id ->
        if (id !in unfolded) unfolded = unfolded + id
        else {
            val hidden = folders.withSubfolders(setOf(id))
            val lost = hidden.minus(id).map { "folder:$it" } + liveNotes.filter { placed(it.folderId) in hidden }.map { "note:${it.id}" } + liveBooks.filter { placed(it.folderId) in hidden }.map { "book:${it.id}" }
            unfolded = unfolded - id; selected = selected - lost.toSet()
        }
    }
    val selectableKeys = if (list) rows.map { it.item.key } else sections.filter { it.key != "parent" }.flatMap { section -> section.entries.map { it.key } }
    val trashItems = buildList {
        settings.folders.filter { it.deletedAt > 0 }.forEach { add(TrashItem("folder", it.id, it.name, stringResource(Res.string.home_type_folder), it.deletedAt)) }
        notebooks.filter { it.deletedAt > 0 }.forEach { add(TrashItem("note", it.id, it.title, if (it.infinite) stringResource(Res.string.home_type_canvas) else pluralStringResource(Res.plurals.home_type_notebook_pages, it.pageCount, it.pageCount), it.deletedAt)) }
        books.filter { it.deletedAt > 0 }.forEach { add(TrashItem("book", it.id, it.title, stringResource(Res.string.home_type_book, it.format.uppercase()), it.deletedAt)) }
    }.sortedByDescending { it.deletedAt }
    fun ids(prefix: String) = selected.filter { it.startsWith("$prefix:") }.map { it.removePrefix("$prefix:") }.toSet()
    fun toggle(key: String) { selected = if (key in selected) selected - key else selected + key }

    CompositionLocalProvider(LocalHomeStyle provides style) {
    BoxWithConstraints(Modifier.fillMaxSize().background(HomeBackground).onGloballyPositioned { rootOrigin = it.boundsInRoot().topLeft }) {
        // Asked of the window, not of the room left in it: the keyboard makes an upright screen wider than tall.
        val window = LocalWindowInfo.current.containerSize
        val sidebar = preferences.navigation == HomeNavigationStyle.SIDEBAR
        val sidebarBeside = sidebar && sidebarPinned && maxWidth >= 720.dp
        /** Something stands at the side of the page: the rail or the sidebar. */
        val rail = if (sidebar) sidebarBeside else maxWidth >= 600.dp && (preferences.navigation == HomeNavigationStyle.SIDE || window.width > window.height)
        val tablet = maxWidth >= 600.dp
        val railShown = rail && screen in mainScreens
        val compactBar = (if (sidebarBeside) maxWidth - SidebarWidth else maxWidth) < 560.dp
        // Preferences were asked for from the library, so they open at its own.
        var libraryPreferences by remember { mutableStateOf(false) }
        val go: (String) -> Unit = { key ->
                exitSelection(); search = ""; tag = null; dragArmedId = null; notice = null; drawerOpen = false; libraryPreferences = false
                when {
                    key != "home" && key in mainScreens -> changeScreen(key)
                    key.startsWith("folder:") -> { screen = "home"; viewName = HomeView.Home.name; folderId = key.removePrefix("folder:") }
                    else -> { screen = "home"; folderId = null; viewName = when (key) { "recent" -> HomeView.Recent; "favorites" -> HomeView.Favorites; else -> HomeView.Home }.name }
                }
        }
        val clothOf: (String, String?) -> Color = { id, folder -> folders.firstOrNull { it.id == folder }?.let { BookCloth.of(it.color) } ?: BookCloth.clothFor(id) }
        // Asked for in the Create menu; the calendar opens its window for one.
        var newEvent by rememberSaveable { mutableStateOf(false) }
        val createButton: @Composable () -> Unit = {
            CreateButton(fabMenu, { fabMenu = it }, onClick = { if (screen == "home" && segment == "boards" && onOpenBoard != null) newBoard = true else fabMenu = true }) { item ->
                item.Entry(stringResource(Res.string.home_new_notebook), Symbol.NewNotebook, "home-new-notebook") { newNote(false) }
                item.Entry(stringResource(Res.string.home_new_canvas), Symbol.NewCanvas, "home-new-canvas") { newNote(true) }
                item.Entry(stringResource(Res.string.home_new_folder), Symbol.NewFolder, "home-new-folder") { editedFolderId = null; folderDialog = true }
                if (calendar != null) item.Entry(stringResource(Res.string.calendar_new_event), Symbol.Calendar, "home-new-event") { newEvent = true; go("calendar") }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HomeHairline)
                if (onScan != null) item.Entry(stringResource(Res.string.home_scan), Symbol.Scan, "home-scan") { onScan(currentFolder?.id) }
                item.Entry(stringResource(Res.string.home_import_pdf_notebook), Symbol.ImportAsNotebook, "home-import-pdf-notebook", stringResource(Res.string.home_import_notebook_formats)) { onImportPdfNotebook(currentFolder?.id) }
                item.Entry(stringResource(Res.string.home_import_book), Symbol.ImportBook, "home-import-book") { onImportBook(currentFolder?.id) }
                item.Entry(stringResource(Res.string.home_import_backup), Symbol.ImportBackup, "home-import") { onImport() }
                if (onOpenBrowser != null) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = HomeHairline)
                    item.Entry(FOLIO_DROP, Symbol.FolioDrop, "home-folio-drop", stringResource(Res.string.home_folio_drop_detail)) { onOpenBrowser() }
                }
            }
        }
        // The keyboard takes the room of the bar while something is searched.
        val density = LocalDensity.current
        val keyboard = WindowInsets.ime
        val typing by remember(density, keyboard) { derivedStateOf { keyboard.getBottom(density) > 0 } }
        // An upright screen has its tabs in a bar at the bottom, a wide one (or any tablet, when asked) in a rail at the side.
        val bottomBar = !rail && !sidebar && !selecting && !typing && screen in mainScreens
        val bottomSpace = if (bottomBar) BottomBarHeight + 24.dp else 40.dp
        val barScroll = remember(density) { with(density) { BarOnScroll(24.dp.toPx(), 12.dp.toPx()) } }
        // Another place always opens with its tabs in sight.
        LaunchedEffect(screen, viewName, folderId, tag, segment, preferences.viewMode, bottomBar) { barScroll.show() }
        // Read only while drawing: the slide composes and lays out nothing.
        val barSlide = animateFloatAsState(if (bottomBar && barScroll.hidden) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "bar-slide")
        // The calendar stands above the bar as a whole: what scrolls in it never goes under the bar.
        val goesUnder = screen != "calendar"
        val glass = bottomBar && preferences.glassBar
        val ground = rememberGlassGround()
        val showsThrough by remember { derivedStateOf { barSlide.value < 1f } }
        var lookAgain by remember { mutableIntStateOf(0) }
        val onMoved = remember { object : NestedScrollConnection { override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { lookAgain++; return Offset.Zero } } }
        val tabs = HomeTab.shown(today != null, backups != null, calendar != null)
        // A tapped reminder opens its day, wherever the library was.
        LaunchedEffect(calendar?.asked) { if (calendar?.asked != null) go("calendar") }
        val onTab: (HomeTab) -> Unit = { tab -> go(tab.id) }
        val currentTab = HomeTab.of(screen, favorites)
        val sidebarPlace = when { screen != "home" -> screen; currentFolder != null -> "folder:${currentFolder.id}"; view == HomeView.Recent -> "recent"; else -> currentTab.id }
        // The open folder is never hidden in the sidebar when it is opened from elsewhere.
        LaunchedEffect(currentFolder?.id) { currentFolder?.let { foldedPlaces = foldedPlaces - folders.above(it.id) } }
        val sidebarColumn: @Composable (Modifier, () -> Unit) -> Unit = { modifier, onHide ->
            HomeSidebar(folders, sidebarPlace, trashItems.size, modifier, onSelect = go, onCreateFolder = { drawerOpen = false; editedFolderId = null; folderDialog = true }, onHide = onHide, tabs = tabs,
                counts = { id -> liveNotes.count { placed(it.folderId) == id } + liveBooks.count { placed(it.folderId) == id } },
                folded = foldedPlaces, onFold = { id -> foldedPlaces = if (id in foldedPlaces) foldedPlaces - id else foldedPlaces + id })
        }
        val wideEnough = maxWidth >= 720.dp
        LaunchedEffect(wideEnough, sidebar) { if (wideEnough || !sidebar) drawerOpen = false }
        CompositionLocalProvider(LocalRail provides railShown, LocalSidebarButton provides if (sidebar && !sidebarBeside) ({ if (wideEnough) sidebarPinned = true else drawerOpen = true }) else null) {
        Row(Modifier.fillMaxSize().then(if (glass && goesUnder) Modifier.glassGround(ground) { showsThrough } else Modifier)) {
            if (railShown) { if (sidebar) sidebarColumn(Modifier.width(SidebarWidth).fillMaxHeight()) { sidebarPinned = false } else HomeRail(tabs, currentTab, onTab) }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (screen == "home" && !rail) banner?.invoke()
                Box(Modifier.weight(1f).fillMaxWidth().then(if (!goesUnder) Modifier else if (glass) Modifier.nestedScroll(barScroll).nestedScroll(onMoved) else Modifier.nestedScroll(barScroll))) {
                when (if (screen == "today" && today == null || screen == "calendar" && calendar == null || screen == "backups" && backups == null) "home" else screen) {
                    "backups" -> backups?.invoke(bottomSpace)
                    "calendar" -> if (calendar != null) CalendarScreen(calendar, folders, bottomSpace, newEvent, { newEvent = false }) { exams -> onSettingsChange(settings.copy(folders = settings.folders.map { folder -> exams[folder.id]?.let { folder.copy(exam = it) } ?: folder })) }
                    "today" -> if (today != null) TodayScreen(today, liveNotes, liveBooks, folders,
                        thing = { id, modifier ->
                            liveBooks.firstOrNull { it.id == id }?.let { book -> DeskObject(deskShape(book), clothOf(id, book.folderId), modifier) { bookCover(id, Modifier.fillMaxSize()) } }
                                ?: liveNotes.firstOrNull { it.id == id }?.let { note -> DeskObject(if (note.cover.isEmpty()) deskShape(note) else DeskShape.Cover, coverCloth(note, folders), modifier) { notePreview(id, Modifier.fillMaxSize()) } }
                        },
                        onExam = { id, day -> onSettingsChange(settings.copy(folders = settings.folders.map { if (it.id == id) it.copy(exam = day) else it })) },
                        folderEditor = { onDone, onDismiss ->
                            FolderEditorDialog(folders = folders, onDismiss = onDismiss, colours = coverColours, contentPreview = { SampleMosaic(it) }, onSave = { name, color, folderStyle ->
                                val made = NoteFolder(settings.newFolderId(), name, color, folderStyle)
                                onSettingsChange(settings.copy(folders = settings.folders + made)); onDone(made.id)
                            })
                        },
                        bottomSpace = bottomSpace)
                    "search" -> SearchScreen(search, { search = it }, { search = ""; changeScreen("home") }, folders, liveNotes, liveBooks, if (onOpenBoard == null) emptyList() else boards,
                        forYou = remember(folders, liveNotes, liveBooks, today?.today) { LibrarySearch.forYou(folders, liveNotes, liveBooks, now(), today?.today ?: 0) },
                        recent = preferences.recentSearches, onRecent = { if (it != preferences.recentSearches) onPreferencesChange(preferences.copy(recentSearches = it)) },
                        thing = { kind, id, modifier -> when (kind) {
                            FoundKind.Folder -> folders.firstOrNull { it.id == id }?.let { folder ->
                                val covers = if (folder.style == "mosaic") folderPreviews[id].orEmpty() else emptyList()
                                if (covers.isNotEmpty()) FolderMosaic(covers, itemPreview, modifier) else FolderArtwork(folder.color, folder.style, modifier)
                            }
                            FoundKind.Book -> liveBooks.firstOrNull { it.id == id }?.let { book -> DeskObject(deskShape(book), clothOf(id, book.folderId), modifier) { bookCover(id, Modifier.fillMaxSize()) } }
                            FoundKind.Board -> DeskObject(DeskShape.Canvas, BookCloth.Green, modifier) { boardPreview(id, Modifier.fillMaxSize()) }
                            else -> liveNotes.firstOrNull { it.id == id }?.let { note -> DeskObject(if (note.cover.isEmpty()) deskShape(note) else DeskShape.Cover, coverCloth(note, folders), modifier) { notePreview(id, Modifier.fillMaxSize()) } }
                        } },
                        detail = { kind, id -> when (kind) {
                            FoundKind.Folder -> folderDetail(id)
                            FoundKind.Board -> boards.firstOrNull { it.id == id }?.let { formatDate(it.updatedAt) }.orEmpty()
                            else -> {
                                val book = liveBooks.firstOrNull { it.id == id }
                                val note = liveNotes.firstOrNull { it.id == id }
                                val place = folders.firstOrNull { it.id == (book?.folderId ?: note?.folderId) }?.name
                                listOfNotNull(book?.author?.ifBlank { null } ?: note?.dateLabel, place?.let { stringResource(Res.string.search_reason_folder_in, it) }).joinToString(" · ")
                            }
                        } },
                        onOpen = { kind, id -> when (kind) {
                            FoundKind.Folder -> go("folder:$id")
                            FoundKind.Book -> onOpenBook(id)
                            FoundKind.Board -> onOpenBoard?.invoke(id)
                            else -> onOpen(id)
                        } },
                        bottomSpace = bottomSpace, onHandwriting = if (preferences.searchHandwriting) null else ({ go("preferences") }))
                    "create" -> if (infiniteCanvas) NewCanvasSheet(draftName, { draftName = it }, infinitePattern, { infinitePattern = it }, canvasOpeningZoom, onCanvasOpeningZoom,
                        colourBook = PaperColourBook(newNoteMemory, onNewNoteMemory), colourPicker = colourPicker, endlessPage = endlessPage,
                        onClose = { changeScreen("home") },
                        onCreate = { if (draftName.isNotBlank() && !creating) { creating = true; onCreate(draftName.trim(), infinitePattern, currentFolder?.id, true, "", 0f, "") { ok ->
                            creating = false
                            // A custom colour is kept as a recent only once the canvas exists.
                            if (ok) { screen = "home"; onNewNoteMemory { it.withRecent(InfinitePaper.parse(infinitePattern)?.color.orEmpty()) } } } } })
                    else NewNoteSheet(draftName, { draftName = it }, selection, { selection = it }, paperColor, { paperColor = it; paperPicked = true }, pageSize, { pageSize = it }, landscape, { landscape = it }, sheetTab, { sheetTab = it },
                        pagePreview ?: templatePreview?.let { draw -> { id, _, _, modifier -> draw(id, modifier) } }, ownTemplates,
                        onClose = { changeScreen("home") },
                        onCreate = { if (draftName.isNotBlank() && !creating) { creating = true; onCreate(draftName.trim(), selection, currentFolder?.id, false, PagePaper.stored(paperColor), NewNotePage.pageAspect(pageSize, landscape), cover) { ok ->
                            creating = false
                            // The choices are kept once the note exists, with a custom colour among the recent ones.
                            if (ok) { screen = "home"; onNewNoteMemory { it.created(if (paperPicked) paperMenuId(paperColor) else null, pageSize, landscape) } } } } },
                        colourBook = PaperColourBook(newNoteMemory, onNewNoteMemory), colourPicker = colourPicker, profession = preferences.profession,
                        covers = if (onCover == null) null else NewNoteCovers(cover, { cover = it }, coverOpen, { coverOpen = it }, coverShelf, { coverShelf = it }, ownCovers, coverPicture))
                    "trash" -> TrashScreen(trashItems, preferences.trashRetentionDays, now(), formatDate, preview = { item, modifier ->
                        when (item.kind) {
                            "note" -> notePreview(item.id, modifier.padding(3.dp))
                            "book" -> bookCover(item.id, modifier)
                            else -> settings.folders.firstOrNull { it.id == item.id }?.let { FolderArtwork(it.color, it.style, Modifier.fillMaxWidth(.85f).aspectRatio(1.35f)) }
                        }
                    }, onBack = { changeScreen("home") }, onRestore = { onRestore(it.kind, it.id) }, onDelete = { onDeleteForever(it.kind, setOf(it.id)) }, onEmpty = onEmptyTrash, bottomSpace = bottomSpace)
                    "preferences" -> PreferencesScreen(preferences, onPreferencesChange, version = appVersion, onOpenAbout = { changeScreen("about") }, bottomSpace = bottomSpace, onOpenBackup = if (backups != null) ({ go("backups") }) else onOpenSettings, onOpenFolderSync = onOpenFolderSync, onOpenAssistant = onOpenAssistant, canLock = canLock, onOpenPen = onOpenPenSettings, onOpenComputer = onOpenComputer, onOpenBrowser = onOpenBrowser, colourPicker = coverPicker, atLibrary = libraryPreferences, onShown = { libraryPreferences = false })
                    "about" -> AboutScreen(appVersion, bottomSpace, onBack = { changeScreen("preferences") })
                    else -> Column(Modifier.fillMaxSize()) {
                        val kinds = (if (onOpenBoard != null) segments + ("boards" to Res.string.home_segment_live) else segments).map { (id, label) -> id to stringResource(label) }
                        val pill: @Composable (Modifier) -> Unit = { modifier -> FilterTabs(kinds, segment, { segmentName = it; notice = null; if (it == "boards") viewName = HomeView.Home.name }, modifier) }
                        if (selecting) Row(Modifier.fillMaxWidth().height(HeaderHeight).padding(horizontal = 8.dp).testTag("selection-bar"), verticalAlignment = Alignment.CenterVertically) {
                            // Phones get icon actions so the selected count keeps room next to five buttons.
                            if (compactBar) Box(Modifier.testTag("selection-cancel")) { HomeIconButton(Symbol.Close, stringResource(Res.string.home_cancel_selection), false, exitSelection, tag = "cancel-selection") }
                            else TextButton(onClick = exitSelection, modifier = Modifier.testTag("selection-cancel")) { Text(stringResource(Res.string.home_cancel), color = Ink) }
                            Text(pluralStringResource(Res.plurals.home_selected_count, selected.size, selected.size), Modifier.weight(1f).padding(start = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val all = selectableKeys.isNotEmpty() && selected.containsAll(selectableKeys)
                            val toggleAll = { selected = if (all) emptySet() else selectableKeys.toSet() }
                            if (compactBar) HomeIconButton(Symbol.Select, stringResource(if (all) Res.string.home_clear_selection else Res.string.home_select_all), all, toggleAll, tag = if (all) "clear-selection" else "select-all")
                            else TextButton(onClick = toggleAll) { Text(stringResource(if (all) Res.string.home_clear else Res.string.home_select_all), color = style.accent) }
                            HomeIconButton(Symbol.Folder, stringResource(Res.string.home_move_selected), false, { if (selected.isNotEmpty()) bulkMove = true else notice = { stringResource(Res.string.home_notice_select_to_move) } }, tag = "move-selected")
                            HomeIconButton(Symbol.Star, stringResource(Res.string.home_favorite_selected), false, tag = "favorite-selected", onClick = {
                                val notes = ids("note"); val picked = ids("book")
                                if (notes.isNotEmpty() || picked.isNotEmpty()) {
                                    val target = !(liveNotes.filter { it.id in notes }.all { it.favorite } && liveBooks.filter { it.id in picked }.all { it.favorite })
                                    liveNotes.filter { it.id in notes && it.favorite != target }.forEach { onFavorite(it.id) }
                                    picked.forEach { onFavoriteBook(it, target) }
                                    notice = { stringResource(if (target) Res.string.home_notice_added_favorites else Res.string.home_notice_removed_favorites) }; exitSelection()
                                } else notice = { stringResource(Res.string.home_notice_folders_no_favorites) }
                            })
                            HomeIconButton(Symbol.Trash, stringResource(Res.string.home_delete_selected), false, { if (selected.isNotEmpty()) bulkDelete = true }, tag = "delete-selected")
                        } else {
                            val nested = currentFolder != null || tag != null || (view == HomeView.Recent && !global)
                            val heading = when { currentFolder != null -> currentFolder.name; tag != null -> "#$tag"; view == HomeView.Recent -> stringResource(Res.string.sidebar_recent); view == HomeView.Favorites -> stringResource(Res.string.sidebar_favorites); else -> stringResource(Res.string.nav_library) }
                            Row(Modifier.fillMaxWidth().height(HeaderHeight).padding(start = if (tablet) 20.dp else 12.dp, end = if (tablet) 16.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                if (nested) HomeIconButton(Symbol.Back, stringResource(Res.string.home_back_to_library), false, { if (tag != null) tag = null else { folderId = parentFolderId; viewName = HomeView.Home.name }; dragArmedId = null; notice = null }, tag = "back-to-library")
                                // The mark stands at the top left: here, or at the top of the rail.
                                val marked = !nested && (!rail || LocalSidebarButton.current != null)
                                if (marked) PageMark(Modifier.padding(start = 8.dp))
                                PageTitle(heading, Modifier.weight(1f, fill = false).padding(start = if (nested) 2.dp else if (marked) 12.dp else 6.dp), small = compactBar)
                                if (currentFolder != null) MenuCaret(stringResource(Res.string.home_folder_options), { detailsFolderId = currentFolder.id })
                                else if (tag != null) MenuCaret(stringResource(Res.string.search_tags), { choosingTag = true })
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (onAsk != null) HomeIconButton(Symbol.Chat, stringResource(Res.string.assistant_title), false, onAsk, tag = "ask-folio")
                                    HomeIconButton(Symbol.Search, stringResource(Res.string.nav_search), false, { exitSelection(); search = ""; changeScreen("search") }, tag = "search-notebooks")
                                    // They look through the whole library, so a phone leaves their room to the name of the open folder. A second tap shows everything again.
                                    if (!favorites && (currentFolder == null || !compactBar)) {
                                        val filter: (HomeView) -> Unit = { wanted ->
                                            folderId = null; dragArmedId = null; notice = null; tag = null
                                            if (segment == "boards") segmentName = "all"
                                            viewName = (if (view == wanted) HomeView.Home else wanted).name
                                        }
                                        HomeIconButton(Symbol.Clock, stringResource(Res.string.sidebar_recent), view == HomeView.Recent, { filter(HomeView.Recent) }, tag = "recent", toggle = true)
                                        // On a phone it is in the menu: five signs would cut the title.
                                        if (!compactBar) HomeIconButton(Symbol.Trash, stringResource(Res.string.home_trash_title), false, { go("trash") }, tag = "trash")
                                    }
                                    Box {
                                        HomeIconButton(Symbol.Dots, stringResource(Res.string.home_library_menu), menu || choosing != null, { menu = !menu }, tag = "library-menu")
                                        val check: @Composable (Boolean) -> Unit = { on -> if (on) HomeSymbol(Symbol.Check, Modifier.size(18.dp), tint = style.accent) }
                                        val choices = menuChoices(preferences, favorites, bar = !rail)
                                        DropdownMenu(menu, { menu = false }) {
                                            DropdownMenuItem(text = { Text(stringResource(Res.string.home_select)) }, modifier = Modifier.testTag("home-select"), onClick = { menu = false; selecting = true; selected = emptySet() })
                                            choices.forEach { choice ->
                                                if (choice.first) HorizontalDivider(color = HomeHairline)
                                                DropdownMenuItem(text = { Column { Text(choice.title); Text(choice.options.first { it.chosen }.name, fontSize = 13.sp, lineHeight = 18.sp, color = Muted) } }, modifier = Modifier.testTag("home-${choice.id}"),
                                                    trailingIcon = { HomeSymbol(Symbol.ChevronRight, Modifier.size(14.dp)) }, onClick = { menu = false; choosing = choice.id })
                                            }
                                            HorizontalDivider(color = HomeHairline)
                                            DropdownMenuItem(text = { Text(stringResource(Res.string.search_tags)) }, modifier = Modifier.testTag("home-search-tags"), onClick = { menu = false; choosingTag = true })
                                            if (compactBar) DropdownMenuItem(text = { Text(stringResource(Res.string.home_trash_title)) }, modifier = Modifier.testTag("home-menu-trash"), onClick = { menu = false; go("trash") })
                                            DropdownMenuItem(text = { Text(stringResource(Res.string.prefs_title)) }, modifier = Modifier.testTag("home-library-preferences"), onClick = { menu = false; go("preferences"); libraryPreferences = true })
                                            if (backups == null) DropdownMenuItem(text = { Text(stringResource(Res.string.home_export_library)) }, modifier = Modifier.testTag("home-export-library-backup"), onClick = { menu = false; onExportLibraryBackup() })
                                            // The backup page has a tab where the host gives it.
                                            if (backups == null) DropdownMenuItem(text = { Text(stringResource(Res.string.backup_settings_title)) }, modifier = Modifier.testTag("home-settings"), onClick = { menu = false; onOpenSettings() })
                                        }
                                        // Kept while the picker fades out.
                                        val shown = remember { mutableStateOf("sort") }; choosing?.let { shown.value = it }
                                        DropdownMenu(choosing != null, { choosing = null }) {
                                            val choice = choices.firstOrNull { it.id == shown.value } ?: return@DropdownMenu
                                            Text(choice.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 12.sp, color = Muted)
                                            choice.options.forEach { option ->
                                                DropdownMenuItem(text = { Text(option.name) }, modifier = Modifier.testTag("home-${choice.id}-${option.id}"), trailingIcon = { check(option.chosen) },
                                                    onClick = { choosing = null; onPreferencesChange(option.pick(preferences)) })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        PageSheet {
                        if (rail) { Spacer(Modifier.height(4.dp)); banner?.invoke() }
                        if (!selecting && !favorites) pill(Modifier.fillMaxWidth().padding(start = if (tablet) 14.dp else 6.dp, end = 12.dp, top = if (rail) 4.dp else 0.dp))
                        // Asked once, the first time the library opens, until a field is picked or skipped.
                        if (professionPromptReady && preferences.profession == com.allient.folio.Professions.UNSET) ProfessionDialog { onPreferencesChange(preferences.copy(profession = it)) }
                        if (notice != null) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(notice?.let { it() }.orEmpty(), Modifier.weight(1f), fontSize = 14.sp, lineHeight = 19.sp, color = Muted)
                            if (dragArmedId != null) HomeIconButton(Symbol.Close, stringResource(Res.string.home_cancel_move), false, { dragArmedId = null; notice = null }, tag = "cancel-move")
                            if (dragArmedId == null) HomeIconButton(Symbol.Close, stringResource(Res.string.home_dismiss_message), false, { notice = null }, tag = "dismiss-message")
                        }
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                            val grid = !list
                            val table = tableColumns(maxWidth)
                            val compact = maxWidth < 480.dp
                            val pad = if (!grid && compact) 4.dp else PageMargin
                            val gap = if (!grid) 12.dp else if (compact) 18.dp else 20.dp
                            val cards = libraryGrid(maxWidth, rail || sidebar && window.width > window.height, tablet, 140.dp, pad, gap)
                            val columns = if (grid) cards.columns else 1
                            if (segment == "boards" && onOpenBoard != null) BoardsGrid(boards,
                                grid, columns, table, pad, gap, boardPreview, formatDate, onOpenBoard, onRenameBoard, onDeleteBoard)
                            else Column(Modifier.fillMaxSize()) {
                            if (table != null && rows.isNotEmpty()) TableHeader(table, preferences.sort.takeIf { !recent }, { onPreferencesChange(preferences.copy(sort = it)) }, Modifier.padding(horizontal = pad))
                            val gridState = rememberLazyGridState()
                            LazyVerticalGrid(columns = GridCells.Fixed(columns), state = gridState, modifier = Modifier.weight(1f).fillMaxWidth().testTag("notebook-grid"), // The room under the filter scrolls away with the cards, so they pass right under its line.
                                contentPadding = PaddingValues(start = pad, end = pad, top = if (favorites || selecting || (table != null && rows.isNotEmpty())) 4.dp else 12.dp, bottom = if (bottomBar) BottomBarHeight + 88.dp else if ((rail || sidebar) && !selecting) 112.dp else 40.dp),
                                horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(if (grid) 18.dp else 0.dp)) {
                                    val entryTile: @Composable (Entry, TreeRow<Entry>?, Boolean) -> Unit = { entry, row, striped ->
                                        val mark = if (selecting && entry.key != "folder:root") entry.key in selected else null
                                        when (entry) {
                                            is FolderEntry -> {
                                                val folder = entry.folder
                                                val target = folder?.id ?: "root"
                                                DisposableEffect(target) { onDispose { bounds.remove(target) } }
                                                val openFolderLabel = stringResource(Res.string.home_open_folder, folder?.name ?: upName)
                                                val detail = if (folder == null) stringResource(Res.string.home_drop_to_move_out) else folderDetail(folder.id)
                                                val foldLabel = stringResource(if (row?.open == true) Res.string.library_hide_inside else Res.string.library_show_inside, folder?.name ?: upName)
                                                val line = if (grid) null else ListLine(table, folder?.let { latest(it.id) }?.takeIf { it > 0 }?.let(formatDate).orEmpty(), if (folder == null) "" else countLabel(folderCount(folder.id)), stringResource(Res.string.home_type_folder),
                                                    row?.depth ?: 0, row?.open?.takeIf { row.holds }, striped, foldLabel) { folder?.let { fold(it.id) } }
                                                LibraryTile(line, folder?.name ?: upName, detail, stringResource(Res.string.home_options_for, folder?.name ?: upName), { if (folder != null) detailsFolderId = folder.id },
                                                    Modifier.onGloballyPositioned { bounds[target] = it.boundsInRoot() }
                                                        .combinedClickable(onClick = { if (selecting && folder != null) toggle(entry.key) else folderId = folder?.id ?: parentFolderId }, onLongClickLabel = stringResource(Res.string.home_folder_options),
                                                            onLongClick = { if (folder != null) detailsFolderId = folder.id })
                                                        .testTag("folder-$target").semantics { contentDescription = openFolderLabel },
                                                    mark, highlighted = dragId != null && bounds[target]?.contains(dragPoint) == true) {
                                                    val covers = if (grid && folder?.style == "mosaic") folderPreviews[folder.id].orEmpty() else emptyList()
                                                    if (covers.isNotEmpty()) FolderMosaic(covers, itemPreview, Modifier.fillMaxSize().testTag("folder-cover-preview-$target"))
                                                    else FolderArtwork(folder?.color ?: "sage", folder?.style ?: "classic", if (grid) Modifier.fillMaxWidth().aspectRatio(1.35f) else Modifier.fillMaxWidth(.9f).aspectRatio(1.35f))
                                                }
                                            }
                                            is NoteEntry -> {
                                                val note = entry.note
                                                val cardBounds = remember { arrayOf(Rect.Zero) }
                                                val openLabel = stringResource(Res.string.home_open_item, note.title)
                                                val pages = if (note.infinite) stringResource(Res.string.home_infinite_badge) else pluralStringResource(Res.plurals.home_page_count, note.pageCount, note.pageCount)
                                                val line = if (grid) null else ListLine(table, if (preferences.sort == HomeSort.Created) formatDate(note.createdAt) else note.dateLabel, if (note.infinite) "∞" else pages,
                                                    stringResource(if (note.infinite) Res.string.home_type_canvas else Res.string.home_type_notebook), row?.depth ?: 0, striped = striped)
                                                LibraryTile(line, note.title, if (grid) note.dateLabel else "${note.dateLabel} · $pages", stringResource(Res.string.home_options_for, note.title), { detailsNoteId = note.id },
                                                    Modifier.onGloballyPositioned { cardBounds[0] = it.boundsInRoot() }
                                                        .then(if (dragArmedId == note.id) Modifier.pointerInput(note.id, folderId, folders, unfolded) {
                                                            detectDragGestures(
                                                                onDragStart = { local -> dragId = note.id; dragPoint = cardBounds[0].topLeft + local },
                                                                onDragEnd = {
                                                                    val targets = (if (grid) folderMatches.map { it.id } else rows.mapNotNull { (it.item as? FolderEntry)?.folder?.id }) + listOfNotNull("root".takeIf { folderId != null })
                                                                    val target = targets.firstOrNull { bounds[it]?.contains(dragPoint) == true }
                                                                    if (target != null) { onMove(note.id, if (target == "root") parentFolderId else target); notice = { stringResource(Res.string.home_notice_notebook_moved) } } else notice = { stringResource(Res.string.home_notice_no_folder) }
                                                                    dragId = null; dragArmedId = null
                                                                }, onDragCancel = { dragId = null; dragArmedId = null; notice = null },
                                                                onDrag = { change, amount -> change.consume(); dragPoint += amount },
                                                            )
                                                        } else Modifier.combinedClickable(onClick = { if (selecting) toggle(entry.key) else onOpen(note.id) }, onLongClickLabel = stringResource(Res.string.home_notebook_options),
                                                            onLongClick = { if (selecting) toggle(entry.key) else detailsNoteId = note.id }))
                                                        .testTag("notebook-${note.id}").semantics { contentDescription = openLabel },
                                                    mark, highlighted = dragArmedId == note.id, shape = if (note.cover.isEmpty()) deskShape(note) else DeskShape.Cover, cloth = coverCloth(note, folders), star = note.favorite && !favorites) {
                                                    notePreview(note.id, Modifier.fillMaxSize())
                                                }
                                            }
                                            is BookEntry -> {
                                                val book = entry.book
                                                val progress = "${(book.progress * 100).roundToInt()}%"
                                                val openLabel = stringResource(Res.string.home_open_item, book.title)
                                                val line = if (grid) null else ListLine(table, if (book.missing) stringResource(Res.string.home_book_missing) else if (preferences.sort == HomeSort.Created) formatDate(book.createdAt) else book.dateLabel,
                                                    if (book.format == "pdf") pluralStringResource(Res.plurals.home_page_count, book.pageCount, book.pageCount) else "–", book.format.uppercase(), row?.depth ?: 0, striped = striped)
                                                LibraryTile(line, book.title, if (book.missing) stringResource(Res.string.home_book_missing) else if (grid) (if (book.page > 0) stringResource(Res.string.home_page_chip, book.page) + " " + stringResource(Res.string.home_page_of, book.pageCount) else if (book.progress >= .01f) progress else book.format.uppercase()) else stringResource(Res.string.home_book_list_detail, book.format.uppercase(), progress, book.dateLabel),
                                                    stringResource(Res.string.home_options_for, book.title), { detailsBookId = book.id },
                                                    Modifier.combinedClickable(onClick = { if (selecting) toggle(entry.key) else onOpenBook(book.id) }, onLongClickLabel = stringResource(Res.string.home_book_options),
                                                        onLongClick = { if (selecting) toggle(entry.key) else detailsBookId = book.id })
                                                        .testTag("book-${book.id}").semantics { contentDescription = openLabel },
                                                    mark, subtitleColor = if (book.missing) HomeDanger else Muted, shape = deskShape(book), cloth = clothOf(book.id, book.folderId), read = book.progress, star = book.favorite && !favorites) {
                                                    bookCover(book.id, Modifier.fillMaxSize())
                                                }
                                            }
                                        }
                                    }
                                val listRows: LazyGridScope.(List<TreeRow<Entry>>) -> Unit = { lines ->
                                    itemsIndexed(lines, key = { _, row -> row.item.key }, contentType = { _, row -> row.item::class }) { index, row -> Box(Modifier.animateItem()) { entryTile(row.item, row, index % 2 == 1) } }
                                }
                                sections.filter { grid || shelves || it.key == "parent" }.forEach { section ->
                                    if (section.key == "parent") item(key = "header-${section.key}", span = { GridItemSpan(maxLineSpan) }) { SectionHeader(section.key, section.title) }
                                    val shelf = shelves && section.key != "parent"
                                    val foldable = shelf && section.entries.size > (if (grid) columns else FoldedLines) && (grid || !selecting)
                                    val open = !foldable || shelfOpen(section)
                                    if (shelf) item(key = "header-${section.key}", span = { GridItemSpan(maxLineSpan) }) {
                                        FoldingHeader(section.key, section.title, section.entries.size, open, if (!foldable) null else ({ turnShelf(section) }))
                                    }
                                    if (shelf && !grid) listRows(rowsIn[section.key].orEmpty())
                                    // Folded, a kind is one row that scrolls sideways through all of it.
                                    else if (!open) item(key = "row-${section.key}", span = { GridItemSpan(maxLineSpan) }) {
                                        LazyRow(Modifier.requiredWidth(this@BoxWithConstraints.maxWidth).testTag("section-row-${section.key}"), contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                            items(section.entries, key = { it.key }, contentType = { it::class }) { entry -> Box(Modifier.width(cards.tile)) { entryTile(entry, null, false) } }
                                        }
                                    }
                                    else items(section.entries, key = { it.key }, contentType = { it::class }) { entry -> entryTile(entry, null, false) }
                                    item(key = "gap-${section.key}", span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(4.dp)) }
                                }
                                if (!shelves) listRows(rows)
                                if (sections.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(stringResource(when {
                                            global -> Res.string.home_empty_search
                                            view == HomeView.Favorites -> Res.string.home_empty_favorites
                                            view == HomeView.Recent -> Res.string.home_empty_recent
                                            currentFolder != null -> Res.string.home_empty_folder
                                            segment == "books" -> Res.string.home_empty_books
                                            else -> Res.string.home_empty
                                        }), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Ink)
                                        Text(stringResource(if (segment == "books") Res.string.home_empty_books_hint else if (favorites) Res.string.home_empty_favorites_hint else Res.string.home_empty_hint), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Muted, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                            }
                            if (newBoard) BoardNameDialog(stringResource(Res.string.boards_new_title), "", stringResource(Res.string.home_create), onDismiss = { newBoard = false }) { newBoard = false; onNewBoard(it) }
                        }
                        if (isSaving) Text(stringResource(Res.string.home_saving), Modifier.padding(horizontal = 24.dp, vertical = 4.dp), fontSize = 10.sp, lineHeight = 14.sp, color = Muted)
                        }
                    }
                }
                }
            }
        }
        }
        if (bottomBar) {
            // Clipped to its own place, so it never slides over the system's bar. A keyboard that reaches it brings it back.
            val place = Modifier.align(Alignment.BottomCenter).onFocusChanged { if (it.hasFocus) barScroll.show() }.clipToBounds().graphicsLayer { translationY = size.height * barSlide.value }
            if (glass) GlassBar(tabs, currentTab, onTab, ground.takeIf { goesUnder }, { barSlide.value }, { lookAgain }, place) else HomeBottomBar(tabs, currentTab, onTab, place)
        }
        // What is made in Favorites would not be one, so nothing is made there.
        if (screen == "home" && !favorites && !selecting && (bottomBar || rail || sidebar && !typing)) Box(Modifier.align(Alignment.BottomEnd).padding(end = if (rail) 24.dp else 16.dp, bottom = if (rail || sidebar) 24.dp else BottomBarHeight + 16.dp).graphicsLayer { translationY = BottomBarHeight.toPx() * barSlide.value }) { createButton() }
        if (drawerOpen && sidebar && !wideEnough) {
            Box(Modifier.fillMaxSize().background(com.allient.folio.FolioColors.Scrim.copy(alpha = .28f)).clickable(onClickLabel = stringResource(Res.string.home_close_sidebar)) { drawerOpen = false })
            Surface(Modifier.fillMaxHeight().widthIn(max = 320.dp).fillMaxWidth(.84f), shadowElevation = 8.dp, color = HomeSidebarBackground, shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)) { sidebarColumn(Modifier.fillMaxSize()) { drawerOpen = false } }
        }
        if (dragId != null) Surface(Modifier.offset { IntOffset((dragPoint.x - rootOrigin.x).roundToInt(), (dragPoint.y - rootOrigin.y).roundToInt()) }.widthIn(max = 180.dp), shadowElevation = 6.dp, color = style.soft, shape = RoundedCornerShape(style.card)) {
            Text(notebooks.firstOrNull { it.id == dragId }?.title.orEmpty(), Modifier.padding(12.dp), fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
    val trashNote = if (preferences.trashRetentionDays > 0) pluralStringResource(Res.plurals.home_restore_for_days, preferences.trashRetentionDays, preferences.trashRetentionDays) else stringResource(Res.string.home_restore_until_empty)
    detailsNoteId?.let { id -> liveNotes.firstOrNull { it.id == id }?.let { note ->
        LibraryDetailsDialog(note.title, if (note.infinite) stringResource(Res.string.home_details_infinite) else pluralStringResource(Res.plurals.home_details_pages, note.pageCount, note.pageCount, note.currentPage),
            stringResource(if (note.infinite) Res.string.home_type_infinite_notebook else Res.string.home_type_notebook), note.dateLabel,
            preview = { modifier ->
                if (note.infinite) thumbnail(note.id, modifier)
                else DeskObject(if (note.cover.isEmpty()) DeskShape.Notebook else DeskShape.Cover, coverCloth(note, folders), modifier.aspectRatio(DESK_ASPECT)) { notePreview(note.id, Modifier.fillMaxSize()) }
            }, onDismiss = { detailsNoteId = null }, framed = note.infinite,
            settings = if (note.infinite || onCover == null) null else ({
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.home_cover_color), Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        TextButton({ detailsNoteId = null; coverNoteId = id }, Modifier.heightIn(min = 48.dp).testTag("details-cover")) {
                            HomeSymbol(Symbol.Cover, Modifier.padding(end = 8.dp).size(20.dp), tint = LocalHomeStyle.current.accent)
                            Text(stringResource(if (note.cover.isEmpty()) Res.string.cover_add else Res.string.cover_change), fontSize = 14.sp)
                        }
                    }
                    CoverColours("cover", note.cover, coverColours, automatic = coverCloth(note.copy(cover = ""), folders)) { onCover.invoke(id, it) }
                }
            }),
            actions = listOf(
                DetailAction(Symbol.Open, stringResource(Res.string.home_open), "open") { detailsNoteId = null; onOpen(id) },
                DetailAction(Symbol.Trash, stringResource(Res.string.home_delete), "delete") { detailsNoteId = null; deleteId = id },
                DetailAction(Symbol.Folder, stringResource(Res.string.home_move), "move") { detailsNoteId = null; moveId = id },
                DetailAction(Symbol.Copy, stringResource(Res.string.home_copy), "copy") { detailsNoteId = null; onCopy(id) },
                DetailAction(Symbol.Rename, stringResource(Res.string.home_rename), "rename") { detailsNoteId = null; renameTitle = note.title; renameId = id },
                DetailAction(Symbol.Share, stringResource(Res.string.home_share_export), "share-and-export") { detailsNoteId = null; exportId = id },
                DetailAction(Symbol.Star, stringResource(if (note.favorite) Res.string.home_unfavorite else Res.string.home_favorites_action), if (note.favorite) "unfavorite" else "favorites", active = note.favorite) { onFavorite(id) },
            ))
    } }
    coverNoteId?.let { id -> liveNotes.firstOrNull { it.id == id }?.let { note ->
        CoverDialog(stringResource(if (note.cover.isEmpty()) Res.string.cover_add else Res.string.cover_change), note.cover, ownCovers, coverPicture, preferences.profession,
            onDone = { choice -> coverNoteId = null; if (choice != note.cover) onCover?.invoke(id, choice) }, onDismiss = { coverNoteId = null })
    } }
    // After the first-run questions, and only over the library itself.
    if (whatsNew && screen == "home" && professionPromptReady && preferences.profession != com.allient.folio.Professions.UNSET) WhatsNewDialog(appVersion, onWhatsNewSeen)
    detailsBookId?.let { id -> liveBooks.firstOrNull { it.id == id }?.let { book ->
        LibraryDetailsDialog(book.title, listOfNotNull(book.author.takeIf { it.isNotBlank() }, if (book.format == "pdf") pluralStringResource(Res.plurals.home_page_count, book.pageCount, book.pageCount) else null,
                stringResource(Res.string.home_percent_read, "${(book.progress * 100).roundToInt()}%")).joinToString(" · "),
            stringResource(Res.string.home_type_book, book.format.uppercase()), if (book.missing) stringResource(Res.string.home_book_missing) else book.dateLabel,
            preview = { modifier -> bookCover(book.id, modifier) }, onDismiss = { detailsBookId = null },
            actions = listOf(
                DetailAction(Symbol.Open, stringResource(Res.string.home_open), "open") { detailsBookId = null; onOpenBook(id) },
                DetailAction(Symbol.Trash, stringResource(Res.string.home_delete), "delete") { detailsBookId = null; deleteBookId = id },
                DetailAction(Symbol.Folder, stringResource(Res.string.home_move), "move") { detailsBookId = null; moveBookId = id },
                DetailAction(Symbol.Star, stringResource(if (book.favorite) Res.string.home_unfavorite else Res.string.home_favorites_action), if (book.favorite) "unfavorite" else "favorites", active = book.favorite) { onFavoriteBook(id, !book.favorite) },
            ))
    } }
    detailsFolderId?.let { id -> folders.firstOrNull { it.id == id }?.let { folder ->
        val contents = liveNotes.filter { placed(it.folderId) == id }
        val bookCount = liveBooks.count { placed(it.folderId) == id }
        LibraryDetailsDialog(folder.name, stringResource(Res.string.home_folder_contents, pluralStringResource(Res.plurals.home_count_notebooks, contents.size, contents.size), pluralStringResource(Res.plurals.home_count_books, bookCount, bookCount)),
            stringResource(Res.string.home_type_folder), contents.maxByOrNull { it.updatedAt }?.dateLabel ?: stringResource(Res.string.home_no_notebooks_yet), isFolder = true,
            preview = { modifier ->
                val previews = folderPreviews[id].orEmpty()
                if (folder.style == "mosaic" && previews.isNotEmpty()) FolderMosaic(previews, itemPreview, modifier)
                else Box(modifier, contentAlignment = Alignment.Center) { FolderArtwork(folder.color, folder.style, Modifier.size(100.dp, 76.dp)) }
            },
            onDismiss = { detailsFolderId = null }, actions = listOf(
                DetailAction(Symbol.Open, stringResource(Res.string.home_open), "open") { detailsFolderId = null; screen = "home"; viewName = HomeView.Home.name; folderId = id },
                DetailAction(Symbol.Folder, stringResource(Res.string.home_move), "move") { detailsFolderId = null; moveFolderId = id },
                DetailAction(Symbol.Rename, stringResource(Res.string.home_edit_folder), "edit-folder") { detailsFolderId = null; editedFolderId = folder.id; folderDialog = true },
                DetailAction(Symbol.Trash, stringResource(Res.string.home_delete), "delete") { detailsFolderId = null; deleteFolderId = id },
            ))
    } }
    exportId?.let { id -> AlertDialog(onDismissRequest = { exportId = null }, title = { Text(stringResource(Res.string.home_share_export)) }, text = {
        Column { listOf("pdf" to Res.string.home_export_pdf, "png" to Res.string.home_export_png, "folio" to Res.string.home_export_folio).forEach { (format, label) ->
            TextButton(onClick = { exportId = null; onExport(id, format) }) { Text(stringResource(label)) }
        } }
    }, confirmButton = { TextButton(onClick = { exportId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    renameId?.let { id -> AlertDialog(onDismissRequest = { renameId = null }, title = { Text(stringResource(Res.string.home_rename_notebook)) }, text = {
        OutlinedTextField(renameTitle, { renameTitle = it }, label = { Text(stringResource(Res.string.home_notebook_name)) }, singleLine = true, shape = RoundedCornerShape(16.dp))
    }, confirmButton = { TextButton(enabled = renameTitle.isNotBlank(), onClick = { onRename(id, renameTitle.trim()); renameId = null }) { Text(stringResource(Res.string.home_save)) } }, dismissButton = { TextButton(onClick = { renameId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    deleteFolderId?.let { id -> AlertDialog(onDismissRequest = { deleteFolderId = null }, title = { Text(stringResource(Res.string.home_trash_folder_title)) },
        text = { Text(stringResource(Res.string.home_trash_folder_text)) },
        confirmButton = { TextButton(modifier = Modifier.testTag("confirm-delete-folder"), onClick = {
            onTrash("folder", setOf(id)); if (folderId == id) folderId = null; deleteFolderId = null
        }) { Text(stringResource(Res.string.home_move_to_trash)) } }, dismissButton = { TextButton(onClick = { deleteFolderId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    if (choosingTag) TagsWindow(liveNotes, tag, onChoose = { chosen -> tag = chosen; viewName = HomeView.Home.name; folderId = null; dragArmedId = null; notice = null; choosingTag = false }) { choosingTag = false }
    if (folderDialog) FolderEditorDialog(existing = editedFolder, folders = folders, onDismiss = { folderDialog = false }, onSave = { name, color, style ->
            val edit = editedFolder
            val updated = if (edit != null) settings.folders.map { if (it.id == edit.id) it.copy(name = name, color = color, style = style) else it } else {
                settings.folders + NoteFolder(settings.newFolderId(), name, color, style, parentId = currentFolder?.id?.takeIf { screen == "home" })
            }
            onSettingsChange(settings.copy(folders = updated)); folderDialog = false
    }, colours = coverColours, contentPreview = { modifier ->
        val covers = editedFolder?.let { folderPreviews[it.id] }.orEmpty()
        if (covers.isNotEmpty()) FolderMosaic(covers, itemPreview, modifier)
        else SampleMosaic(modifier)
    })
    deleteId?.let { id -> AlertDialog(onDismissRequest = { deleteId = null }, title = { Text(stringResource(Res.string.home_trash_notebook_title)) }, text = { Text(trashNote) },
        confirmButton = { TextButton(modifier = Modifier.testTag("confirm-delete-notebook"), onClick = { onTrash("note", setOf(id)); deleteId = null }) { Text(stringResource(Res.string.home_move_to_trash)) } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    deleteBookId?.let { id -> AlertDialog(onDismissRequest = { deleteBookId = null }, title = { Text(stringResource(Res.string.home_trash_book_title)) }, text = { Text(stringResource(Res.string.home_trash_book_text, trashNote)) },
        confirmButton = { TextButton(modifier = Modifier.testTag("confirm-delete-book"), onClick = { onTrash("book", setOf(id)); deleteBookId = null }) { Text(stringResource(Res.string.home_move_to_trash)) } },
        dismissButton = { TextButton(onClick = { deleteBookId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    if (bulkDelete) AlertDialog(onDismissRequest = { bulkDelete = false }, title = { Text(pluralStringResource(Res.plurals.home_bulk_trash_title, selected.size, selected.size)) },
        text = {
            val restore = if (preferences.trashRetentionDays > 0) pluralStringResource(Res.plurals.home_restore_them_for_days, preferences.trashRetentionDays, preferences.trashRetentionDays) else stringResource(Res.string.home_restore_them_until_empty)
            Text(listOfNotNull(stringResource(Res.string.home_bulk_trash_folders_note).takeIf { ids("folder").isNotEmpty() }, restore).joinToString(" "))
        },
        confirmButton = { TextButton(modifier = Modifier.testTag("confirm-bulk-delete"), onClick = {
            listOf("note", "book", "folder").forEach { kind -> ids(kind).takeIf { it.isNotEmpty() }?.let { onTrash(kind, it) } }
            val count = selected.size
            notice = { pluralStringResource(Res.plurals.home_notice_moved_to_trash, count, count) }; bulkDelete = false; exitSelection()
        }) { Text(stringResource(Res.string.home_move_to_trash)) } }, dismissButton = { TextButton(onClick = { bulkDelete = false }) { Text(stringResource(Res.string.home_cancel)) } })
    // [exclude]: folders being moved and their subfolders, which can't be their own destination.
    val moveTargets: @Composable (Set<String>, (String?) -> Unit) -> Unit = { exclude, pick ->
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            TextButton(onClick = { pick(null) }) { Text(stringResource(Res.string.home_main_library)) }
            folders.folderTree().filter { (folder, _) -> folder.id !in exclude }.forEach { (folder, depth) -> TextButton(onClick = { pick(folder.id) }, Modifier.padding(start = (depth * 16).dp)) { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        }
    }
    if (bulkMove) AlertDialog(onDismissRequest = { bulkMove = false }, title = { Text(stringResource(Res.string.home_move_to_folder)) }, text = {
        moveTargets(folders.withSubfolders(ids("folder"))) { target ->
            folders.movedAlone(ids("folder"), ids("note")) { id -> liveNotes.firstOrNull { it.id == id }?.folderId }.forEach { onMove(it, target) }
            folders.movedAlone(ids("folder"), ids("book")) { id -> liveBooks.firstOrNull { it.id == id }?.folderId }.forEach { onMoveBook(it, target) }
            if (ids("folder").isNotEmpty()) onSettingsChange(settings.copy(folders = settings.folders.moveFolders(ids("folder"), target)))
            val name = folders.firstOrNull { it.id == target }?.name
            notice = { if (name != null) stringResource(Res.string.home_notice_moved_to, name) else stringResource(Res.string.home_notice_moved_to_main) }
            bulkMove = false; exitSelection()
        }
    }, confirmButton = { TextButton(onClick = { bulkMove = false }) { Text(stringResource(Res.string.home_cancel)) } })
    moveId?.let { id -> AlertDialog(onDismissRequest = { moveId = null }, title = { Text(stringResource(Res.string.home_move_to_folder)) }, text = {
        Column {
            TextButton(onClick = {
                screen = "home"; viewName = HomeView.Home.name; folderId = liveNotes.firstOrNull { it.id == id }?.folderId?.let(::placed)
                dragArmedId = id; moveId = null; notice = { stringResource(Res.string.home_notice_drag_hint) }
            }) { Text(stringResource(Res.string.home_drag_on_home)) }
            moveTargets(emptySet()) { target -> onMove(id, target); moveId = null }
        }
    }, confirmButton = { TextButton(onClick = { moveId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    moveBookId?.let { id -> AlertDialog(onDismissRequest = { moveBookId = null }, title = { Text(stringResource(Res.string.home_move_book_title)) }, text = {
        moveTargets(emptySet()) { target -> onMoveBook(id, target); moveBookId = null }
    }, confirmButton = { TextButton(onClick = { moveBookId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    moveFolderId?.let { id -> AlertDialog(onDismissRequest = { moveFolderId = null }, title = { Text(stringResource(Res.string.home_move_folder_title)) }, text = {
        moveTargets(folders.withSubfolders(setOf(id))) { target ->
            onSettingsChange(settings.copy(folders = settings.folders.moveFolders(setOf(id), target)))
            val name = folders.firstOrNull { it.id == target }?.name
            notice = { if (name != null) stringResource(Res.string.home_notice_moved_to, name) else stringResource(Res.string.home_notice_moved_to_main) }
            moveFolderId = null
        }
    }, confirmButton = { TextButton(onClick = { moveFolderId = null }) { Text(stringResource(Res.string.home_cancel)) } }) }
    }
}

internal fun DrawScope.drawInfinitePaper(paper: InfinitePaper, gapScale: Float = 1f) {
    drawRect(Color(paper.background))
    if (paper.pattern == "blank") return
    val gap = size.width * paper.gapFraction * gapScale
    val marks = PagePaper.canvasMarks(paper.color, preview = true)
    val dot = Color(marks.dot); val rule = Color(marks.rule); val major = Color(marks.major)
    val dpx = 1f
    when (paper.pattern) {
        "dots" -> { var y = gap / 2; while (y < size.height) { var x = gap / 2; while (x < size.width) { drawCircle(dot, 1.4f, Offset(x, y)); x += gap }; y += gap } }
        "lines" -> { var y = gap; while (y < size.height) { drawLine(rule, Offset(0f, y), Offset(size.width, y), dpx); y += gap } }
        else -> {
            var i = 0; var y = 0f
            while (y < size.height) { drawLine(if (paper.pattern == "sheet" && i % 5 == 0) major else rule, Offset(0f, y), Offset(size.width, y), dpx); y += gap; i++ }
            i = 0; var x = 0f
            while (x < size.width) { drawLine(if (paper.pattern == "sheet" && i % 5 == 0) major else rule, Offset(x, 0f), Offset(x, size.height), dpx); x += gap; i++ }
        }
    }
}

@Composable
fun PaperPreview(template: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val headingText = templateHeading(template)
    Canvas(modifier.background(Color.White)) { // a page: stays white in every theme
        val ink = Color(0xFFB6BDBA)
        val spacing = size.width / when (template) { "wide-ruled", "english", "custom-ruled" -> 15f; else -> 24f }
        val left = size.width * .07f; val right = size.width * .93f
        fun heading(text: String) { drawText(measurer, text, topLeft = Offset(left, size.height * .035f), style = TextStyle(color = Ink, fontSize = (size.width * .065f).toSp(), fontWeight = FontWeight.Medium)) }
        fun ruled(top: Float = size.height * .08f, bottom: Float = size.height * .94f, gap: Float = spacing) {
            var y = top
            while (y < bottom) { drawLine(ink, Offset(left, y), Offset(right, y), 1f); y += gap }
            if (template == "english") { var y2 = top + gap * .5f; while (y2 < bottom) { drawLine(Color(0xFFE3B6B6), Offset(left, y2), Offset(right, y2), 1f); y2 += gap } }
        }
        when (template) {
            "blank" -> Unit
            "margin-ruled" -> {
                var y = size.height * .09f
                while (y < size.height * .95f) { drawLine(ink, Offset(0f, y), Offset(size.width, y), 1f); y += spacing }
                drawLine(Color(0xFFDC8C8C), Offset(size.width * .14f, 0f), Offset(size.width * .14f, size.height), 1f)
            }
            "todo" -> { heading(headingText); for (i in 0..12) { val y = size.height * .16f + i * size.height * .058f; drawRect(ink, Offset(left, y), androidx.compose.ui.geometry.Size(size.width * .025f, size.width * .025f), style = Stroke(1f)); drawLine(ink, Offset(left + size.width * .08f, y + size.width * .025f), Offset(right, y + size.width * .025f), 1f) } }
            "meeting" -> { heading(headingText); drawLine(ink, Offset(left, size.height * .14f), Offset(right, size.height * .14f), 1f); drawLine(ink, Offset(left, size.height * .18f), Offset(right, size.height * .18f), 1f); ruled(size.height * .25f); drawLine(ink, Offset(size.width * .72f, size.height * .25f), Offset(size.width * .72f, size.height * .94f), 1f) }
            "daily", "weekly", "project" -> {
                heading(headingText)
                val top = size.height * .14f; val bottom = size.height * .92f
                val columns = if (template == "weekly") 5 else 2
                for (i in 0..columns) { val x = left + (right - left) * i / columns; drawLine(ink, Offset(x, top), Offset(x, bottom), 1f) }
                for (i in 0..5) { val y = top + (bottom - top) * i / 5; drawLine(ink, Offset(left, y), Offset(right, y), 1f) }
            }
            "cornell" -> { heading(headingText); ruled(size.height * .12f, size.height * .92f); drawLine(ink, Offset(size.width * .3f, size.height * .12f), Offset(size.width * .3f, size.height * .78f), 1.2f); drawLine(ink, Offset(left, size.height * .78f), Offset(right, size.height * .78f), 1.2f) }
            "lecture", "reading" -> { heading(headingText); drawLine(ink, Offset(left, size.height * .12f), Offset(right, size.height * .12f), 1f); ruled(size.height * .18f); if (template == "reading") drawLine(ink, Offset(size.width * .68f, size.height * .18f), Offset(size.width * .68f, size.height * .92f), 1f) }
            "isometric" -> { val step = size.width / 12f; var y = -size.height; while (y < size.height * 2) { drawLine(ink, Offset(0f, y), Offset(size.width, y + size.width), 1f); drawLine(ink, Offset(0f, y), Offset(size.width, y - size.width), 1f); y += step } }
            "music" -> { val staffGap = size.height / 12f; for (staff in 0..2) for (line in 0..4) { val y = size.height * .12f + staff * staffGap * 3f + line * staffGap * .35f; drawLine(ink, Offset(left, y), Offset(right, y), 1f) } }
            "storyboard" -> { for (row in 0..2) for (col in 0..1) { val x = left + col * size.width * .44f; val y = size.height * .08f + row * size.height * .29f; drawRoundRect(ink, topLeft = Offset(x, y), size = androidx.compose.ui.geometry.Size(size.width * .4f, size.height * .22f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f), style = Stroke(1f)) } }
            "grid", "big-grid", "math-grid", "custom-grid" -> {
                val step = size.width / if (template == "big-grid") 12f else 24f
                var y = step; while (y < size.height) { drawLine(ink, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                var x = step; while (x < size.width) { drawLine(ink, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
            }
            "dots", "custom-dots" -> { var y = spacing; while (y < size.height) { var x = spacing; while (x < size.width) { drawCircle(ink, radius = 1f, center = Offset(x, y)); x += spacing }; y += spacing } }
            else -> ruled(gap = spacing)
        }
    }
}

/** [tag] gives the test tag `home-<tag>`, which stays English whatever the app language. */
@Composable
internal fun HomeIconButton(symbol: Symbol, label: String, selected: Boolean, onClick: () -> Unit, tag: String, toggle: Boolean = false, /** In a low row over something that needs the height. */ small: Boolean = false) {
    val style = LocalHomeStyle.current
    IconButton(onClick = onClick, modifier = Modifier.size(if (small) 44.dp else 48.dp, if (small) 40.dp else 48.dp).testTag("home-$tag").semantics { contentDescription = label; if (toggle) this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = selected }) {
        Box(Modifier.size(36.dp).background(if (selected) style.soft else Color.Transparent, RoundedCornerShape(style.item)), contentAlignment = Alignment.Center) {
            // The star fills while it filters; the clock would lose its hands.
            LucideGlyph(symbol.icon, Modifier.size(if (small) 18.dp else 22.dp), if (selected) style.accent else Ink, fill = if (selected && symbol == Symbol.Star) style.accent else null)
        }
    }
}

/** Folio's library icons ([com.allient.folio.FolioIcons], and Lucide for the few the pack lacks). [folderFill] paints the shape yellow (favourite star). */
@Composable
internal fun HomeSymbol(symbol: Symbol, modifier: Modifier, folderFill: Boolean = false, tint: Color = Ink) =
    LucideGlyph(symbol.icon, modifier, tint, fill = if (folderFill) com.allient.folio.FolioColors.Favourite else null)

/** [tag] gives the test tag `details-<tag>`. */
private data class DetailAction(val icon: Symbol, val label: String, val tag: String, val active: Boolean = false, val run: () -> Unit)

@Composable
private fun LibraryDetailsDialog(
    title: String, information: String, type: String, updated: String,
    preview: @Composable (Modifier) -> Unit, onDismiss: () -> Unit, actions: List<DetailAction>, isFolder: Boolean = false,
    framed: Boolean = true, settings: (@Composable () -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FolioDialogSurface(Modifier.fillMaxWidth(.94f).widthIn(max = 760.dp).heightIn(max = 740.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(Res.string.home_details_title), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)) { HomeIconButton(Symbol.Close, stringResource(Res.string.home_close_details), false, onDismiss, tag = "close-details") }
                }
                HorizontalDivider(color = Line.copy(alpha = .5f))
                Text(title, Modifier.padding(horizontal = 24.dp, vertical = 18.dp), fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(100.dp).then(if (framed) Modifier.aspectRatio(.72f).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(8.dp) else Modifier.aspectRatio(DESK_ASPECT))) { preview(Modifier.fillMaxSize()) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(stringResource(Res.string.home_details_information, information), fontSize = 13.sp)
                        Text(stringResource(Res.string.home_details_type, type), fontSize = 13.sp)
                        Text(stringResource(if (isFolder) Res.string.home_details_folder_updated else Res.string.home_details_updated, updated), fontSize = 12.sp, color = Muted)
                    }
                }
                settings?.invoke()
                HorizontalDivider(Modifier.padding(top = 20.dp), color = Line.copy(alpha = .5f))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
                    val columns = minOf(actions.size.coerceAtLeast(1), if (maxWidth < 380.dp) 3 else 4)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        actions.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { action ->
                                    Column(Modifier.weight(1f).testTag("details-${action.tag}").clickable(onClick = action.run).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            Modifier.size(58.dp).background(if (action.active) com.allient.folio.FolioColors.FavouriteSoft else Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                                                .border(if (action.active) 2.dp else 1.dp, if (action.active) com.allient.folio.FolioColors.Favourite else Line, androidx.compose.foundation.shape.CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) { HomeSymbol(action.icon, Modifier.size(26.dp), folderFill = action.active) }
                                        Text(action.label, Modifier.padding(top = 10.dp), fontSize = 12.sp, fontWeight = if (action.active) FontWeight.SemiBold else null, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                    }
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The cloth of a notebook's spine: the colour chosen for it, else its folder's, else one of its own. */
private fun coverCloth(note: HomeNotebook, folders: List<NoteFolder>): Color = when {
    note.cover.isNotEmpty() -> BookCloth.of(note.cover)
    else -> folders.firstOrNull { it.id == note.folderId }?.let { BookCloth.of(it.color) } ?: BookCloth.clothFor(note.id)
}

/** One answer of a [MenuChoice]. */
private class MenuOption(val id: String, val name: String, val chosen: Boolean, val pick: (HomePreferences) -> HomePreferences)

/** A preference that can be changed from the menu of the library itself; [first] of its group. */
private class MenuChoice(val id: String, val title: String, val first: Boolean, val options: List<MenuOption>)

/** What the menu of the library can change without going to Preferences, which has the same. [bar]: there is a bar at the bottom to look at. */
@Composable
private fun menuChoices(now: HomePreferences, favorites: Boolean, bar: Boolean): List<MenuChoice> = buildList {
    add(MenuChoice("sort", stringResource(Res.string.home_sort_by), false, HomeSort.all.map { (id, _) -> MenuOption(id, sortName(id), now.sort == id) { it.copy(sort = id) } }))
    if (!favorites) {
        add(MenuChoice("view", stringResource(Res.string.home_view), true, listOf(
            MenuOption("grid", stringResource(Res.string.home_view_grid), now.viewMode != "list") { it.copy(viewMode = "grid") },
            MenuOption("list", stringResource(Res.string.home_view_list), now.viewMode == "list") { it.copy(viewMode = "list") })))
        add(MenuChoice("layout", stringResource(Res.string.prefs_by_kind_title), false, listOf(
            MenuOption("mixed", stringResource(Res.string.prefs_by_kind_mixed), !now.byKind) { it.copy(byKind = false) },
            MenuOption("category", stringResource(Res.string.prefs_by_kind_on), now.byKind) { it.copy(byKind = true) })))
    }
    val ways = navigationWays(); val way = navigationWay(now, ways)
    add(MenuChoice("navigation", stringResource(Res.string.prefs_navigation_title), true, ways.map { (id, name) -> MenuOption(id, name, id == way) { it.copy(navigation = id) } }))
    if (bar && way == HomeNavigationStyle.TABS) add(MenuChoice("bar", stringResource(Res.string.prefs_bar_title), false, listOf(
        MenuOption("material", "Material 3", !now.glassBar) { it.copy(glassBar = false) },
        MenuOption("glass", stringResource(Res.string.prefs_bar_glass), now.glassBar) { it.copy(glassBar = true) })))
}

/** The tags of the library with how many notes have each. A tap shows those notes; on the tag that is [chosen] it shows everything again. */
@Composable
private fun TagsWindow(notes: List<HomeNotebook>, chosen: String?, onChoose: (String?) -> Unit, onDismiss: () -> Unit) = HomeWindow(stringResource(Res.string.search_tags), "tags", onDismiss) {
    var query by rememberSaveable { mutableStateOf("") }
    // Capitals make no other tag: the filter finds both.
    val tags = remember(notes) { notes.flatMap { note -> note.tags.distinctBy { it.lowercase() } }.groupBy { it.lowercase() }.values.map { it.first() to it.size }.sortedBy { it.first.lowercase() } }
    val hint = stringResource(Res.string.home_search_tags)
    if (tags.size > TAGS_WITHOUT_SEARCH) SearchField(query, { query = it }, remember { androidx.compose.ui.focus.FocusRequester() }, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp), tag = "tags-search", hint = hint, label = hint) {}
    if (tags.isEmpty()) Text(stringResource(Res.string.home_tags_hint), Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp), fontSize = 15.sp, lineHeight = 22.sp, color = HomeMuted)
    val shown = tags.filter { LibrarySearch.fold(query.trim().removePrefix("#")) in LibrarySearch.fold(it.first) }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        items(shown.size, key = { shown[it].first }) { index ->
            val (tag, count) = shown[index]; val on = tag.equals(chosen, true)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) LocalHomeStyle.current.soft else Color.Transparent).clickable { onChoose(if (on) null else tag) }.heightIn(min = 56.dp).padding(horizontal = 12.dp).testTag("tag-$tag").semantics { selected = on }, verticalAlignment = Alignment.CenterVertically) {
                HomeSymbol(Symbol.Tag, Modifier.size(21.dp), tint = if (on) LocalHomeStyle.current.accent else HomeMuted)
                Text(tag, Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = HomeInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(pluralStringResource(libraryCountPlural("all"), count, count), fontSize = 14.sp, lineHeight = 19.sp, color = HomeMuted)
            }
        }
        if (tags.isNotEmpty() && shown.isEmpty()) item { Text(stringResource(Res.string.home_empty_search), Modifier.padding(horizontal = 12.dp, vertical = 20.dp), fontSize = 15.sp, color = HomeMuted) }
    }
}

/** This many tags are seen at once; with more there is a field to find one. */
private const val TAGS_WITHOUT_SEARCH = 8

/** What a mosaic folder will look like before anything is in it. */
@Composable
private fun SampleMosaic(modifier: Modifier) {
    val style = LocalHomeStyle.current
    FolderMosaic(listOf(stringResource(Res.string.home_badge_note), "PDF", stringResource(Res.string.home_badge_canvas), "EPUB"), { format, cell ->
        Box(cell.background(style.soft).padding(4.dp), contentAlignment = Alignment.Center) {
            HomeSymbol(Symbol.Book, Modifier.size(20.dp), tint = style.accent)
            Text(format, Modifier.align(Alignment.BottomCenter), fontSize = 7.sp, color = style.accent)
        }
    }, modifier)
}

/** Adds one line to the create menu. */
internal class CreateMenu(private val close: () -> Unit) {
    @Composable
    fun Entry(label: String, symbol: Symbol, tag: String, detail: String? = null, onClick: () -> Unit) = DropdownMenuItem(
        text = {
            Column {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 17.sp, color = Muted)
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = if (detail != null) 56.dp else 48.dp).testTag(tag),
        leadingIcon = { HomeSymbol(symbol, Modifier.size(22.dp)) },
        onClick = { close(); onClick() },
    )
}

/** Makes something new: Material's floating action button, in the accent. */
@Composable
private fun CreateButton(open: Boolean, onOpen: (Boolean) -> Unit, onClick: () -> Unit, items: @Composable ColumnScope.(CreateMenu) -> Unit) = Box {
    val label = stringResource(Res.string.home_create)
    // Material's own corner for this button (16 dp): the theme's large one is rounder and made it almost a circle.
    FloatingActionButton(onClick, Modifier.testTag("create-notebook").semantics { contentDescription = label }, shape = RoundedCornerShape(16.dp), containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        HomeSymbol(Symbol.Plus, Modifier.size(24.dp), tint = LocalContentColor.current)
    }
    DropdownMenu(open, { onOpen(false) }, modifier = Modifier.widthIn(min = 320.dp, max = 360.dp)) { items(CreateMenu { onOpen(false) }) }
}

private fun deskShape(note: HomeNotebook) = if (note.infinite) DeskShape.Canvas else DeskShape.Notebook
private fun deskShape(book: HomeBook) = if (book.format.equals("epub", true)) DeskShape.Book else DeskShape.Sheets
