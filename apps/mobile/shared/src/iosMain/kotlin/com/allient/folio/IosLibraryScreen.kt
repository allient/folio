package com.allient.folio

import platform.Foundation.NSUserDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import org.jetbrains.compose.resources.stringResource
import knotes.shared.generated.resources.Res
import knotes.shared.generated.resources.usage_title
import knotes.shared.generated.resources.usage_message
import knotes.shared.generated.resources.usage_allow
import knotes.shared.generated.resources.usage_decline
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSURL
import platform.PDFKit.PDFDocument
import platform.PDFKit.kPDFDisplayBoxCropBox
import com.allient.folio.reader.ReaderDocument
import platform.Foundation.NSData
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.window.ComposeUIViewController
import com.allient.folio.home.*
import platform.Foundation.NSBundle
import com.allient.folio.NewNoteMemory
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.UIViewController

/** The library on iOS: the shared Compose screen. Opening a notebook is left to the native navigation. */
fun LibraryViewController(library: IosLibrary, onOpen: (String) -> Unit, onOpenBook: (String) -> Unit, onImportBook: (String?) -> Unit, onImportNotebook: (String?) -> Unit,
                          onExport: (String, String) -> Unit, onImport: () -> Unit,
                          onExportLibrary: () -> Unit, backups: IosBackups, boards: IosBoards, onOpenBoard: (String) -> Unit, ink: IosInkIndex,
                          analytics: IosAnalytics, templates: IosTemplates, onAddTemplate: (String, Double) -> Unit): UIViewController =
    ComposeUIViewController { IosLibraryContent(library.core, library.books, onOpen, onOpenBook, onImportBook, onImportNotebook, onExport, onImport, onExportLibrary, backups, boards, onOpenBoard, ink, analytics, templates, onAddTemplate) }

@Composable
private fun IosLibraryContent(core: LibraryCore, books: IosBooks, onOpen: (String) -> Unit, onOpenBook: (String) -> Unit, onImportBook: (String?) -> Unit, onImportNotebook: (String?) -> Unit, onExport: (String, String) -> Unit, onImport: () -> Unit, onExportLibrary: () -> Unit, backups: IosBackups, boards: IosBoards, onOpenBoard: (String) -> Unit, ink: IosInkIndex, analytics: IosAnalytics, templates: IosTemplates, onAddTemplate: (String, Double) -> Unit) {
    var ownList by remember { mutableStateOf(templates.list()) }
    DisposableEffect(Unit) {
        templates.observe { ownList = templates.list() }
        ownList = templates.list()
        onDispose { templates.observe {} }
    }
    var inkVersion by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        ink.observe { inkVersion++ }
        onDispose { ink.observe {} }
    }
    var boardList by remember { mutableStateOf(boards.list()) }
    DisposableEffect(Unit) {
        boards.observe { boardList = boards.list() }
        boardList = boards.list()
        onDispose { boards.observe {} }
    }
    var showingBackups by remember { mutableStateOf(false) }
    val store = remember { IosPreferences() }
    var openingZoom by remember { mutableStateOf(NSUserDefaults.standardUserDefaults.floatForKey("canvas-opening-zoom").takeIf { it > 0f } ?: 1f) }
    var preferences by remember { mutableStateOf(store.read()) }
    var newNote by remember { mutableStateOf(NewNoteMemory.decode(NSUserDefaults.standardUserDefaults.stringForKey("new_note").orEmpty())) }
    var collecting by remember { mutableStateOf(analytics.collecting) }
    var choicePending by remember { mutableStateOf(analytics.choicePending) }
    fun choose(enabled: Boolean) {
        analytics.setEnabled(enabled)
        collecting = enabled
        choicePending = false
    }
    LaunchedEffect(Unit) { analytics.screen("library") }
    LaunchedEffect(preferences.searchHandwriting, core.loading) { if (!core.loading) ink.update(preferences.searchHandwriting) }
    val dates = remember { NSDateFormatter().apply { dateStyle = NSDateFormatterMediumStyle } }
    fun change(id: String, edit: (Notebook) -> Notebook) = core.saveNotes(core.notebooks.map { if (it.id == id) edit(it) else it })
    FolioTheme(preferences) {
        if (choicePending) AlertDialog(onDismissRequest = {},
            title = { Text(stringResource(Res.string.usage_title)) }, text = { Text(stringResource(Res.string.usage_message)) },
            confirmButton = { TextButton({ choose(true) }) { Text(stringResource(Res.string.usage_allow)) } },
            dismissButton = { TextButton({ choose(false) }) { Text(stringResource(Res.string.usage_decline)) } })
        Box(Modifier.fillMaxSize().background(FolioBrand.Paper), contentAlignment = Alignment.Center) {
            if (core.loading) FolioLoading("") else if (showingBackups) Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                var state by remember { mutableStateOf(backups.state()) }
                DisposableEffect(Unit) {
                    backups.observe { state = backups.state() }
                    state = backups.state()
                    onDispose { backups.observe {} }
                }
                BackupSettingsScreen(state, onBack = { showingBackups = false }, onEnabled = backups::enable,
                    onChooseFolder = backups::chooseFolder, onBackUpNow = backups::backUpNow, onRestore = backups::restore,
                    onExportBackup = backups::export, onRestoreVersion = backups::restoreVersion, onKeep = backups::keep,
                    onDeleteVersion = backups::deleteVersion)
            } else Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                NotebookHome(
                    canvasOpeningZoom = openingZoom,
                    onCanvasOpeningZoom = { openingZoom = it; NSUserDefaults.standardUserDefaults.setFloat(it, "canvas-opening-zoom") },
                    notebooks = core.notebooks.map { item -> HomeNotebook(
                        item.id, item.title, item.pages.size, item.folderId, item.favorite, item.openedAt, item.updatedAt,
                        dates.stringFromDate(NSDate.dateWithTimeIntervalSince1970(item.updatedAt / 1000.0)),
                        item.tags,
                        // Typed words, sticky notes and, when asked for, handwriting.
                        searchable(item, if (inkVersion >= 0 && preferences.searchHandwriting) ink.text(item.id) else ""), infinite = item.infiniteCanvas, createdAt = item.createdAt, deletedAt = item.deletedAt,
                    ) },
                    settings = core.library, isSaving = core.isSaving,
                    onSettingsChange = core::updateLibrary,
                    onImport = onImport,
                    onExportLibraryBackup = onExportLibrary,
                    onOpenSettings = { showingBackups = true },
                    books = books.documents.map { book -> HomeBook(
                        book.id, book.title, book.author, book.format, book.folderId, book.favorite, book.openedAt, book.createdAt,
                        dates.stringFromDate(NSDate.dateWithTimeIntervalSince1970(book.createdAt / 1000.0)),
                        book.progress.toFloat(), book.pageCount, missing = book.path.isBlank(), deletedAt = book.deletedAt,
                    ) },
                    onOpenBook = { id -> books.opened(id); onOpenBook(id) },
                    onImportBook = onImportBook,
                    onImportPdfNotebook = onImportNotebook,
                    onMoveBook = books::move,
                    onFavoriteBook = books::setFavorite,
                    professionPromptReady = !choicePending,
                    boards = boardList, onOpenBoard = onOpenBoard,
                    onNewBoard = { onOpenBoard(boards.create(it)) },
                    onRenameBoard = boards::rename, onDeleteBoard = boards::delete,
                    boardPreview = { id, modifier -> boardList.firstOrNull { it.id == id }?.let { BoardPicture(boards, it.id, it.updatedAt, modifier) } },
                    onOpen = { id -> core.markOpened(id); onOpen(id) },
                    onCreate = { name, template, folder, infinite, colour, aspect, done ->
                        val own = template.removePrefix(NewNotePage.CUSTOM_PREFIX).takeIf { template.startsWith(NewNotePage.CUSTOM_PREFIX) }
                        val page = if (own == null) NotebookPage(template = template, paperColor = colour)
                            else templates.page(own, NotebookPage(paperColor = colour))
                        val created = Notebook(title = name, pages = listOf(page), folderId = folder, infiniteCanvas = infinite, pageAspect = aspect)
                        core.saveNotes(core.notebooks + created)
                        analytics.event("notebook_created", "kind", if (infinite) "canvas" else "pages")
                        done(true)
                        onOpen(created.id)
                    },
                    onTrash = { kind, ids ->
                        val now = nowMillis()
                        if (kind == "note") core.saveNotes(LibraryTrash.trashNotebooks(core.notebooks, ids, now))
                        else if (kind == "book") ids.forEach(books::trash)
                        else if (kind == "folder") core.updateLibrary(ids.fold(core.library) { library, id -> LibraryTrash.trashFolder(library, id, now) })
                    },
                    onFavorite = { id -> change(id) { it.copy(favorite = !it.favorite, updatedAt = nowMillis()) } },
                    onMove = { id, folder -> change(id) { it.copy(folderId = folder, updatedAt = nowMillis()) } },
                    onRename = { id, title -> change(id) { it.copy(title = title, updatedAt = nowMillis()) } },
                    onCopy = { id ->
                        core.notebooks.firstOrNull { it.id == id }?.let { source ->
                            val now = nowMillis()
                            core.saveNotes(core.notebooks + source.copy(id = newId(), title = source.title + " copy",
                                pages = source.pages.map { it.copy(id = newId()) }, createdAt = now, updatedAt = now))
                        }
                    },
                    onExport = onExport,
                    thumbnail = { id, modifier -> core.notebooks.firstOrNull { it.id == id }?.let { PageInk(it.pages.first(), modifier) } },
                    onRestore = { kind, id ->
                        if (kind == "note") core.saveNotes(LibraryTrash.restoreNotebook(core.notebooks, id))
                        else if (kind == "book") books.restore(id)
                        else if (kind == "folder") core.updateLibrary(LibraryTrash.restoreFolder(core.library, id))
                    },
                    onDeleteForever = { kind, ids ->
                        if (kind == "note") core.saveNotes(LibraryTrash.deleteNotebooksForever(core.notebooks, ids))
                        else if (kind == "book") books.deleteForever(ids)
                        else if (kind == "folder") LibraryTrash.deleteFoldersForever(core.notebooks, core.library, ids).let { (kept, library) -> core.saveAll(kept, library) }
                    },
                    onEmptyTrash = {
                        val folders = core.library.folders.filter { it.deletedAt > 0 }.map { it.id }.toSet()
                        val (kept, library) = LibraryTrash.deleteFoldersForever(core.notebooks, core.library, folders)
                        books.deleteForever(books.documents.map { it.id })
                        core.saveAll(LibraryTrash.deleteNotebooksForever(kept, kept.filter { it.deletedAt > 0 }.map { it.id }.toSet()), library)
                    },
                    bookCover = { id, modifier -> books.documents.firstOrNull { it.id == id }?.let { BookCover(books, it, modifier) } },
                    pagePreview = { template, paperColor, _, modifier ->
                        if (template.startsWith(NewNotePage.CUSTOM_PREFIX))
                            TemplatePicture(templates.path(template.removePrefix(NewNotePage.CUSTOM_PREFIX)), modifier)
                        else IosPaper(template, paperColor, modifier)
                    },
                    ownTemplates = OwnTemplates(ownList, onAdd = { source, sizeId, landscape ->
                        onAddTemplate(source, NewNotePage.pageAspect(sizeId, landscape).let { if (it > 0f) it.toDouble() else .625 })
                    }, onDelete = templates::delete),
                    preferences = preferences.copy(shareUsageStats = collecting),
                    onPreferencesChange = {
                        if (it.shareUsageStats != collecting) choose(it.shareUsageStats)
                        if (it.profession != preferences.profession && it.profession.isNotEmpty()) analytics.event("profession_selected", "field", it.profession)
                        preferences = it
                        store.write(it)
                    },
                    now = ::nowMillis,
                    newNoteMemory = newNote,
                    onNewNoteMemory = { change ->
                        newNote = change(newNote)
                        NSUserDefaults.standardUserDefaults.setObject(NewNoteMemory.encode(newNote), "new_note")
                    },
                    colourPicker = IosColourPicker,
                    appVersion = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "",
                )
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun TemplatePicture(path: String, modifier: Modifier) {
    val picture by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.Default) {
            UIImage.imageWithContentsOfFile(path)?.imageByPreparingThumbnailOfSize(CGSizeMake(320.0, 512.0))?.let { skiaImage(UIImagePNGRepresentation(it)) }
        }
    }
    picture?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}

/** A page's paper and ink as a small picture. */
@Composable
private fun PageInk(page: NotebookPage, modifier: Modifier) {
    Box(modifier) {
        IosPaper(page.template, page.paperColor, Modifier.fillMaxSize())
        val hidden = page.hiddenLayers()
        page.images.filterNot { it.layerId in hidden }.forEach { PictureInPlace(it) }
        PageWords(page.copy(texts = page.texts.filterNot { it.layerId in hidden }))
        Canvas(Modifier.fillMaxSize()) {
            page.strokes.filterNot { it.layerId in hidden }.forEach { stroke ->
                val width = (stroke.width / 600f * size.width).coerceAtLeast(1f)
                val ink = Color(PagePaper.inkOn(page.paperColor, stroke.color))
                for (i in 1 until stroke.points.size) {
                    val a = stroke.points[i - 1]; val b = stroke.points[i]
                    drawLine(ink, Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), width, StrokeCap.Round)
                }
            }
        }
    }
}

/** Covers already drawn, so scrolling the library does not open the same PDF again. */
private val bookCovers = mutableMapOf<String, ImageBitmap>()

/** A PDF's first page; an EPUB keeps the plain card. */
@OptIn(ExperimentalForeignApi::class)
@Composable
private fun BookCover(books: IosBooks, book: ReaderDocument, modifier: Modifier) {
    if (book.format != "pdf" || book.path.isBlank()) return
    val cover by produceState(bookCovers[book.id], book.id) {
        if (value != null) return@produceState
        val path = books.filePath(book.id) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val page = PDFDocument(NSURL.fileURLWithPath(path)).pageAtIndex(0u) ?: return@withContext null
            val data = UIImagePNGRepresentation(page.thumbnailOfSize(CGSizeMake(300.0, 420.0), kPDFDisplayBoxCropBox)) ?: return@withContext null
            skiaImage(data)
        }?.also { bookCovers[book.id] = it }
    }
    cover?.let { Image(it, null, modifier.background(Color.White), contentScale = ContentScale.Fit) }
}

/** A page's picture at its place, decoded small: an imported page is one large image. */
@OptIn(ExperimentalForeignApi::class)
@Composable
private fun PictureInPlace(image: InkImage) {
    val picture by produceState<ImageBitmap?>(null, image.path) {
        value = withContext(Dispatchers.Default) {
            val small = UIImage.imageWithContentsOfFile(image.path)?.imageByPreparingThumbnailOfSize(CGSizeMake(320.0 * image.width, 512.0 * image.height)) ?: return@withContext null
            skiaImage(UIImagePNGRepresentation(small))
        }
    }
    picture?.let { bitmap ->
        Canvas(Modifier.fillMaxSize()) {
            drawImage(bitmap, dstOffset = IntOffset((image.x * size.width).toInt(), (image.y * size.height).toInt()),
                dstSize = IntSize((image.width * size.width).toInt(), (image.height * size.height).toInt()))
        }
    }
}

/** Typed text, small: enough to tell pages apart. */
@Composable
private fun PageWords(page: NotebookPage) {
    val measurer = rememberTextMeasurer()
    Canvas(Modifier.fillMaxSize()) {
        page.texts.forEach { text ->
            val size = (text.size / 600f * this.size.width).coerceAtLeast(1f)
            val layout = measurer.measure(text.text, TextStyle(color = Color(PagePaper.inkOn(page.paperColor, text.color)), fontSize = size.toSp(), lineHeight = (size * 1.3f).toSp()), softWrap = false)
            drawText(layout, topLeft = Offset(text.x * this.size.width, text.y * this.size.height - layout.firstBaseline))
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun skiaImage(data: NSData?): ImageBitmap? {
    val bytes = data?.bytes?.readBytes(data.length.toInt()) ?: return null
    return org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun BoardPicture(boards: IosBoards, id: String, version: Long, modifier: Modifier) {
    val picture by produceState<ImageBitmap?>(null, id, version) {
        value = withContext(Dispatchers.Default) { boards.previewPath(id)?.let { UIImage.imageWithContentsOfFile(it) }?.let { skiaImage(UIImagePNGRepresentation(it)) } }
    }
    picture?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}

private fun searchable(note: Notebook, handwriting: String): String = buildString {
    append(note.title)
    note.pages.forEach { page ->
        page.texts.forEach { append('\n').append(it.text) }
        page.blocks.forEach { append('\n').append(it.text) }
    }
    append('\n').append(handwriting)
}
