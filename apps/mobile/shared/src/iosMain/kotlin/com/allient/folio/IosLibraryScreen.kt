package com.allient.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.window.ComposeUIViewController
import com.allient.folio.home.*
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.UIViewController

/** The library on iOS: the shared Compose screen. Opening a notebook is left to the native navigation. */
fun LibraryViewController(library: IosLibrary, onOpen: (String) -> Unit, onOpenBook: (String) -> Unit, onImportBook: (String?) -> Unit, onImportNotebook: (String?) -> Unit,
                          onExport: (String, String) -> Unit, onImport: () -> Unit,
                          onExportLibrary: () -> Unit): UIViewController =
    ComposeUIViewController { IosLibraryContent(library.core, library.books, onOpen, onOpenBook, onImportBook, onImportNotebook, onExport, onImport, onExportLibrary) }

@Composable
private fun IosLibraryContent(core: LibraryCore, books: IosBooks, onOpen: (String) -> Unit, onOpenBook: (String) -> Unit, onImportBook: (String?) -> Unit, onImportNotebook: (String?) -> Unit, onExport: (String, String) -> Unit, onImport: () -> Unit, onExportLibrary: () -> Unit) {
    val store = remember { IosPreferences() }
    var preferences by remember { mutableStateOf(store.read()) }
    val dates = remember { NSDateFormatter().apply { dateStyle = NSDateFormatterMediumStyle } }
    fun change(id: String, edit: (Notebook) -> Notebook) = core.saveNotes(core.notebooks.map { if (it.id == id) edit(it) else it })
    FolioTheme(preferences) {
        Box(Modifier.fillMaxSize().background(FolioBrand.Paper), contentAlignment = Alignment.Center) {
            if (core.loading) FolioLoading("") else Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                NotebookHome(
                    notebooks = core.notebooks.map { item -> HomeNotebook(
                        item.id, item.title, item.pages.size, item.folderId, item.favorite, item.openedAt, item.updatedAt,
                        dates.stringFromDate(NSDate.dateWithTimeIntervalSince1970(item.updatedAt / 1000.0)),
                        item.tags, item.title, infinite = item.infiniteCanvas, createdAt = item.createdAt, deletedAt = item.deletedAt,
                    ) },
                    settings = core.library, isSaving = core.isSaving,
                    onSettingsChange = core::updateLibrary,
                    onImport = onImport,
                    onExportLibraryBackup = onExportLibrary,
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
                    professionPromptReady = false,
                    onOpen = { id -> core.markOpened(id); onOpen(id) },
                    onCreate = { name, template, folder, infinite, colour, aspect, done ->
                        val page = NotebookPage(template = template, paperColor = colour)
                        val created = Notebook(title = name, pages = listOf(page), folderId = folder, infiniteCanvas = infinite, pageAspect = aspect)
                        core.saveNotes(core.notebooks + created)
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
                    pagePreview = { template, paperColor, _, modifier -> IosPaper(template, paperColor, modifier) },
                    preferences = preferences, onPreferencesChange = { preferences = it; store.write(it) },
                    now = ::nowMillis,
                )
            }
        }
    }
}

/** A page's paper and ink as a small picture. */
@Composable
private fun PageInk(page: NotebookPage, modifier: Modifier) {
    Box(modifier) {
        IosPaper(page.template, page.paperColor, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            page.strokes.forEach { stroke ->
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
