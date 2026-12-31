package com.allient.folio

import kotlin.math.hypot

import androidx.compose.ui.geometry.Offset
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.parentOf
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.Foundation.NSHomeDirectory
import okio.SYSTEM

/**
 * The library for the SwiftUI screens: the shared [LibraryCore] with plain calls Swift can make. All calls are made on
 * the main thread; [onChange] tells the screen to read again.
 */
class IosLibrary internal constructor(path: String, val books: IosBooks) {
    constructor(path: String) : this(path, IosBooks())

    var onChange: (() -> Unit)? = null
    internal val core = LibraryCore(IosLibraryBackend(path), IosLibraryScheduler { onChange?.invoke() }, IosLibraryMessages())

    val loading: Boolean get() = core.loading
    val error: String? get() = core.loadError ?: core.saveError

    fun start() = core.start()
    fun clearError() { core.clearSaveError(); onChange?.invoke() }

    private fun save(notes: List<Notebook>) { core.saveNotes(notes); onChange?.invoke() }
    private fun edit(id: String, change: (Notebook) -> Notebook) {
        val before = notebook(id)
        save(core.notebooks.map { if (it.id == id) change(it) else it })
        // Undo steps hold whole pages: once objects change some other way (moved to another page), an old one would
        // bring back what has gone elsewhere.
        val after = notebook(id)?.pages.orEmpty().associateBy { it.id }
        if (!stepping && before?.pages.orEmpty().any { page -> after[page.id].let { it == null || it.texts !== page.texts || it.images !== page.images || it.blocks !== page.blocks } }) onStepsLost?.invoke()
    }

    /** Told the page as it was before and after each change made to it outside the canvas, so the screen can offer to undo it. */
    var onPageEdited: ((noteId: String, before: NotebookPage, after: NotebookPage) -> Unit)? = null
    var onStepsLost: (() -> Unit)? = null
    private var stepping = false

    /** Takes back the change that made [after] of [before], keeping what the pen has written or erased since. */
    fun undoPageEdit(noteId: String, before: NotebookPage, after: NotebookPage) = editPage(noteId, before.id, asIs = true) { now ->
        val changed = after.strokes.associateBy { it.id }
        val current = now.strokes.associateBy { it.id }
        val old = before.strokes.map { it.id }.toSet()
        before.copy(template = now.template, paperColor = now.paperColor, strokes =
            before.strokes.mapNotNull { if (changed[it.id] == it) current[it.id] else it } + now.strokes.filter { it.id !in old && it.id !in changed })
    }
    /** Whether a change touched the pen ink the canvas shows, which then has to read the page again. */
    fun inkChanged(before: NotebookPage, after: NotebookPage): Boolean = before.strokes !== after.strokes &&
        before.strokes.filterNot(::isDrawnShape) != after.strokes.filterNot(::isDrawnShape)

    /** Notebooks of a folder (null: the root), or every match of [query] by title; newest first. */
    fun notebooks(folderId: String?, query: String): List<Notebook> {
        val known = core.library.activeFolders.map { it.id }.toSet()
        return LibraryTrash.active(core.notebooks)
            .filter { if (query.isBlank()) it.folderId?.takeIf(known::contains) == folderId else it.title.contains(query.trim(), ignoreCase = true) }
            .sortedByDescending { it.updatedAt }
    }
    fun favorites(): List<Notebook> = LibraryTrash.active(core.notebooks).filter { it.favorite }.sortedByDescending { it.updatedAt }
    fun trashedNotebooks(): List<Notebook> = core.notebooks.filter { it.deletedAt > 0 }.sortedByDescending { it.deletedAt }
    fun notebook(id: String): Notebook? = core.notebooks.firstOrNull { it.id == id }

    /** Every notebook and canvas out of Trash, for handwriting search. */
    fun allNotes(): List<Notebook> = core.notebooks.filter { it.deletedAt == 0L }
    /** A page's width over its height. */
    fun pageAspect(noteId: String): Float = notebook(noteId)?.pageAspect?.takeIf { it > 0f } ?: (1f / 1.6f)

    val archives = IosArchives()
    /** The library as it is now, to be written off the main thread. */
    fun backup(): IosLibraryCopy = IosLibraryCopy(core.notebooks, core.library, books.backup())

    /** Adds what [FolioArchives.read] found. */
    fun add(imported: ImportedArchive) {
        if (imported.settings.folders.isNotEmpty() || imported.settings.downloaded.isNotEmpty()) {
            core.updateLibrary(core.library.copy(folders = core.library.folders + imported.settings.folders, downloaded = core.library.downloaded + imported.settings.downloaded))
        }
        books.restore(imported.books)
        save(core.notebooks + imported.notebooks)
    }

    /**
     * A notebook with one picture per page, as Android imports a PDF: [pictures] are image files already drawn to fit
     * the page, [widths] and [heights] their size as page fractions. [pageAspect] is 0 for portrait pages.
     */
    fun createPictureNotebook(title: String, folderId: String?, pictures: List<String>, widths: List<Float>, heights: List<Float>, pageAspect: Float): String? =
        if (pictures.isEmpty()) null else addNotebook(title, folderId, picturePages(pictures, widths, heights), pageAspect)
    /** The same pages after the last one of a notebook (not a canvas); the id of the first added. */
    fun addPicturePages(noteId: String, pictures: List<String>, widths: List<Float>, heights: List<Float>): String? {
        val note = notebook(noteId) ?: return null
        if (pictures.isEmpty() || note.infiniteCanvas) return null
        val pages = picturePages(pictures, widths, heights)
        editPages(noteId) { it.copy(pages = it.pages + pages) }
        return pages.first().id
    }
    private fun picturePages(pictures: List<String>, widths: List<Float>, heights: List<Float>): List<NotebookPage> {
        val directory = "${NSHomeDirectory()}/Documents/media"
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        return pictures.indices.map { index ->
            val file = "$directory/${newId()}.${pictures[index].substringAfterLast('.', "png")}"
            FileSystem.SYSTEM.copy(pictures[index].toPath(), file.toPath())
            val width = widths[index].coerceIn(.01f, 1f); val height = heights[index].coerceIn(.01f, 1f)
            NotebookPage(images = listOf(InkImage(path = file, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height)))
        }
    }
    /**
     * A notebook of typed pages from text already wrapped into lines, one list per chapter. [firstBaseline] is in page
     * fractions; the text box matches the one Android writes for an imported EPUB.
     */
    fun createTextNotebook(title: String, folderId: String?, chapters: List<List<String>>, linesPerPage: Int, firstBaseline: Float): String? {
        val pages = paginateChapterLines(chapters, linesPerPage.coerceAtLeast(1)).take(600).map { lines ->
            NotebookPage(texts = listOf(InkText(text = lines.joinToString("\n"), x = .08f, y = firstBaseline, size = 19f, font = "Serif", lineSpacing = 1.3f, boxWidth = .84f)))
        }
        return if (pages.isEmpty()) null else addNotebook(title, folderId, pages, 0f)
    }
    private fun addNotebook(title: String, folderId: String?, pages: List<NotebookPage>, pageAspect: Float): String {
        val folder = folderId?.takeIf { id -> core.library.folders.any { it.id == id && it.deletedAt == 0L } }
        val note = Notebook(title = title.ifBlank { "Untitled" }, pages = pages, folderId = folder, pageAspect = pageAspect)
        save(core.notebooks + note)
        return note.id
    }
    /** Keeps a recording with the notebook: the file moves into the media folder, as Android stores it. */
    fun addRecording(noteId: String, source: String, name: String) {
        val note = notebook(noteId) ?: return
        val directory = "${NSHomeDirectory()}/Documents/media"
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        val file = "$directory/${newId()}.m4a"
        FileSystem.SYSTEM.atomicMove(source.toPath(), file.toPath())
        save(core.notebooks.map { if (it.id == note.id) it.copy(attachments = it.attachments + NoteAttachment(name = name, path = file, mimeType = "audio/mp4", inkTimes = inkTimes.toMap()), updatedAt = nowMillis()) else it })
        recordingSince = 0
        inkTimes.clear()
    }
    fun recordings(noteId: String): List<NoteAttachment> = notebook(noteId)?.attachments.orEmpty().filter { it.mimeType.startsWith("audio/") }
    fun removeAttachment(noteId: String, id: String) =
        save(core.notebooks.map { note -> if (note.id == noteId) note.copy(attachments = note.attachments.filterNot { it.id == id }, updatedAt = nowMillis()) else note })
    fun createNotebook(title: String, folderId: String?, template: String): String {
        val note = Notebook(title = title.ifBlank { "Untitled" }, pages = listOf(NotebookPage(template = template)), folderId = folderId)
        save(core.notebooks + note)
        return note.id
    }
    /**
     * The notebook for handwritten notes on a book, made the first time. As on Android it opens on a page that says
     * where the book was being read ([context]), added when the last page seen is about another place.
     */
    fun readingNotebook(title: String, legacyTitle: String, context: String): String {
        val page = NotebookPage(texts = listOf(InkText(text = context, x = .08f, y = .06f, size = 17f, color = 0xFF626262.toInt(), bold = true)), outline = context)
        val existing = core.notebooks.firstOrNull { (it.title == title || it.title == legacyTitle) && it.deletedAt == 0L }
        if (existing == null) {
            val note = Notebook(title = title, pages = listOf(page), lastViewedPageId = page.id)
            save(core.notebooks + note)
            return note.id
        }
        val last = existing.pages.firstOrNull { it.id == existing.lastViewedPageId } ?: existing.pages.lastOrNull()
        if (last?.outline != context) edit(existing.id) { it.copy(pages = it.pages + page, lastViewedPageId = page.id, updatedAt = nowMillis()) }
        return existing.id
    }
    /** The page the notebook was left on, where it opens again. */
    fun lastPage(id: String): Int = notebook(id)?.let { note -> note.pages.indexOfFirst { it.id == note.lastViewedPageId } }?.coerceAtLeast(0) ?: 0
    /** Notes the page being looked at. Looking is not a change, so the notebook keeps its date; a canvas keeps its pin. */
    fun pageSeen(id: String, pageId: String) {
        val note = notebook(id) ?: return
        if (note.infiniteCanvas || note.lastViewedPageId == pageId || note.pages.none { it.id == pageId }) return
        edit(id) { it.copy(lastViewedPageId = pageId) }
    }
    fun rename(id: String, title: String) { if (title.isNotBlank()) edit(id) { it.copy(title = title.trim(), updatedAt = nowMillis()) } }
    fun toggleFavorite(id: String) = edit(id) { it.copy(favorite = !it.favorite, updatedAt = nowMillis()) }
    fun move(id: String, folderId: String?) = edit(id) { it.copy(folderId = folderId, updatedAt = nowMillis()) }
    fun duplicate(id: String) {
        val source = notebook(id) ?: return
        val now = nowMillis()
        save(core.notebooks + source.copy(id = newId(), title = source.title + " copy", calendar = 0, events = emptyList(), pages = source.pages.map { it.copy(id = newId(), day = 0) }, createdAt = now, updatedAt = now))
    }
    fun trash(id: String) = save(LibraryTrash.trashNotebooks(core.notebooks, setOf(id), nowMillis()))
    fun restore(id: String) = save(LibraryTrash.restoreNotebook(core.notebooks, id))
    fun deleteForever(id: String) = save(LibraryTrash.deleteNotebooksForever(core.notebooks, setOf(id)))

    /** The folders directly inside [parentId] (null: the root). */
    fun folders(parentId: String?): List<NoteFolder> {
        val active = core.library.activeFolders
        return active.filter { active.parentOf(it) == parentId }.sortedBy { it.name.lowercase() }
    }
    fun allFolders(): List<NoteFolder> = core.library.activeFolders.sortedBy { it.name.lowercase() }
    fun createFolder(name: String, parentId: String?) {
        if (name.isBlank()) return
        core.updateLibrary(core.library.copy(folders = core.library.folders + NoteFolder(newId(), name.trim(), parentId = parentId)))
        onChange?.invoke()
    }
    fun trashFolder(id: String) { core.updateLibrary(LibraryTrash.trashFolder(core.library, id, nowMillis())); onChange?.invoke() }

    fun addPage(noteId: String) = edit(noteId) { it.copy(updatedAt = nowMillis(), pages = it.pages + it.pages.last().blankLike()) }
    internal fun editNote(noteId: String, change: (Notebook) -> Notebook) = editPages(noteId, change)
    private fun editPages(noteId: String, change: (Notebook) -> Notebook) = edit(noteId) { change(it).copy(updatedAt = nowMillis()) }
    fun movePage(noteId: String, pageId: String, to: Int) = editPages(noteId) { it.withPageMoved(pageId, to) }
    /** A blank page on the same paper, before or after [pageId]. */
    fun insertPage(noteId: String, pageId: String, after: Boolean) = editPages(noteId) { note ->
        val at = note.pages.indexOfFirst { it.id == pageId }
        if (at < 0) note else note.withPageInserted(if (after) at + 1 else at, note.pages[at].blankLike())
    }
    fun addTag(noteId: String, tag: String) = editPages(noteId) { if (tag.isBlank()) it else it.copy(tags = (it.tags + tag.trim()).distinct()) }
    fun removeTag(noteId: String, tag: String) = editPages(noteId) { it.copy(tags = it.tags - tag) }
    fun setOutline(noteId: String, pageId: String, outline: String) = editPage(noteId, pageId) { it.copy(outline = outline.trim()) }
    /** The ids of the pages whose outline, typed text or ink tags hold [query]; all of them for an empty one. */
    fun findPages(noteId: String, query: String): List<String> = notebook(noteId)?.pages.orEmpty().filter { page ->
        query.isBlank() || (page.outline + " " + (page.texts.map { it.text } + page.blocks.map { it.text }).joinToString(" ") + " " + page.strokes.flatMap { it.tags }.joinToString(" "))
            .contains(query.trim(), ignoreCase = true)
    }.map { it.id }
    /** The tags given to handwriting on any page. */
    fun inkTags(noteId: String): List<String> = notebook(noteId)?.pages.orEmpty().flatMap { page -> page.strokes.flatMap { it.tags } }.distinct().sorted()
    /** Adds the pin, or replaces the one with the same id. */
    fun savePin(noteId: String, id: String, name: String, x: Float, y: Float, zoom: Float) = editPages(noteId) { note ->
        val pin = CanvasPin(id.ifEmpty { newId() }, name.trim(), x, y, zoom)
        note.copy(pins = if (note.pins.any { it.id == pin.id }) note.pins.map { if (it.id == pin.id) pin else it } else note.pins + pin)
    }
    fun deletePin(noteId: String, id: String) = editPages(noteId) { note -> note.copy(pins = note.pins.filterNot { it.id == id }) }
    /** A notebook always keeps one page. */
    fun deletePages(noteId: String, pageIds: List<String>) = editPages(noteId) { note ->
        val kept = note.pages.filterNot { it.id in pageIds }
        if (kept.isEmpty()) note else note.copy(pages = kept)
    }
    fun colourPages(noteId: String, pageIds: List<String>, paperColor: String) = editPages(noteId) { note ->
        note.copy(pages = note.pages.map { if (it.id in pageIds) it.copy(paperColor = PagePaper.stored(paperColor)) else it })
    }
    fun duplicatePage(noteId: String, pageId: String) = editPages(noteId) { note ->
        val at = note.pages.indexOfFirst { it.id == pageId }
        if (at < 0) note else note.withPageInserted(at + 1, note.pages[at].copy(id = newId(), day = 0))
    }
    internal fun editPage(noteId: String, pageId: String, undoable: Boolean = true, asIs: Boolean = false, change: (NotebookPage) -> NotebookPage) {
        val before = pageOf(noteId, pageId) ?: return
        val after = change(before).let { if (asIs) it else relabelled(noteId, before, onActiveLayer(before, it)) }
        if (after == before) return
        stepping = true
        edit(noteId) { note -> note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (it.id == pageId) after else it }) }
        stepping = false
        if (undoable) onPageEdited?.invoke(noteId, before, after)
    }

    /** The box of a typed text on a page [height] units tall and 600 wide, as left, top, right, bottom; the app measures it with its fonts. */
    var measureText: (text: InkText, height: Float) -> FloatArray = { text, height ->
        val lines = text.text.lines(); val wide = lines.maxOf { it.length } * text.size * .5f
        val left = text.x * 600f - when (text.alignment) { "Center" -> wide / 2; "End" -> wide; else -> 0f }
        floatArrayOf(left, text.y * height - text.size, left + wide, text.y * height - text.size + lines.size * text.size * 1.2f)
    }

    private val activeLayers = mutableMapOf<String, String>()
    /** Where new ink and objects go: the chosen layer while it can be written on, else the top one that can. */
    fun activeLayerId(pageId: String, page: NotebookPage): String {
        val writable = page.layers.filter { it.visible && !it.locked }
        return writable.firstOrNull { it.id == activeLayers[pageId] }?.id ?: writable.lastOrNull()?.id ?: page.layers.lastOrNull()?.id ?: "ink"
    }
    fun chooseLayer(pageId: String, layerId: String) { activeLayers[pageId] = layerId }
    /** Objects just added without a layer of their own join the active one. */
    private fun onActiveLayer(before: NotebookPage, after: NotebookPage): NotebookPage {
        val active = activeLayerId(before.id, before)
        if (active == "ink") return after
        val had = (before.strokes.map { it.id } + before.texts.map { it.id } + before.images.map { it.id } + before.blocks.map { it.id }).toSet()
        fun moves(id: String, layer: String) = layer == "ink" && id !in had
        return after.copy(strokes = after.strokes.map { if (moves(it.id, it.layerId)) it.copy(layerId = active) else it },
            texts = after.texts.map { if (moves(it.id, it.layerId)) it.copy(layerId = active) else it },
            images = after.images.map { if (moves(it.id, it.layerId)) it.copy(layerId = active) else it },
            blocks = after.blocks.map { if (moves(it.id, it.layerId)) it.copy(layerId = active) else it })
    }
    fun addLayer(noteId: String, pageId: String) = editPage(noteId, pageId) { page ->
        if (page.layers.size >= MAX_NOTEBOOK_LAYERS) page else {
            val layer = InkLayer(name = "Layer ${page.layers.size + 1}")
            activeLayers[pageId] = layer.id
            page.copy(layers = page.layers + layer)
        }
    }
    /** A change that would leave no layer to write on is refused. */
    fun setLayer(noteId: String, pageId: String, layerId: String, name: String, visible: Boolean, locked: Boolean) = editPage(noteId, pageId) { page ->
        val layers = page.layers.map { if (it.id == layerId) it.copy(name = name.trim().ifEmpty { it.name }, visible = visible, locked = locked) else it }
        if (layers.none { it.visible && !it.locked }) page else page.copy(layers = layers)
    }
    /** Its ink and objects go with it, as on Android; the last layer to write on stays. */
    fun deleteLayer(noteId: String, pageId: String, layerId: String) = editPage(noteId, pageId) { page ->
        val layers = page.layers.filterNot { it.id == layerId }
        if (layers.none { it.visible && !it.locked }) page
        else page.copy(layers = layers, strokes = page.strokes.filterNot { it.layerId == layerId }, texts = page.texts.filterNot { it.layerId == layerId },
            images = page.images.filterNot { it.layerId == layerId }, blocks = page.blocks.filterNot { it.layerId == layerId })
    }
    fun moveLayer(noteId: String, pageId: String, layerId: String, to: Int) = editPage(noteId, pageId) { page ->
        val layer = page.layers.firstOrNull { it.id == layerId }
        if (layer == null) page else page.copy(layers = page.layers.filterNot { it.id == layerId }.toMutableList().apply { add(to.coerceIn(0, size), layer) })
    }
    fun addText(noteId: String, pageId: String, text: String): String {
        val added = InkText(text = text, x = .15f, y = .2f)
        editPage(noteId, pageId) { it.copy(texts = it.texts + added) }
        return added.id
    }
    /** A system face by name, or one of the handwritten fonts, whose file at [source] is copied into the library. */
    fun setTextFont(noteId: String, pageId: String, id: String, font: String, source: String) {
        var files = emptyList<String>()
        if (source.isNotEmpty()) {
            val directory = documentsPath("media") + "/hand-fonts"
            val target = "$directory/$font.ttf".toPath()
            try {
                okio.FileSystem.SYSTEM.createDirectories(directory.toPath())
                if (!okio.FileSystem.SYSTEM.exists(target)) okio.FileSystem.SYSTEM.copy(source.toPath(), target)
            } catch (_: okio.IOException) {
                return
            }
            files = listOf(target.toString())
        }
        editPage(noteId, pageId) { page -> page.copy(texts = page.texts.map { if (it.id == id) it.copy(font = if (source.isEmpty()) font else "Sans", fontFiles = files) else it }) }
    }
    fun setText(noteId: String, pageId: String, id: String, text: String) = editPage(noteId, pageId) { page ->
        page.copy(texts = if (text.isBlank()) page.texts.filterNot { it.id == id } else page.texts.map { if (it.id == id) it.copy(text = text) else it },
            blocks = page.blocks.map { if (it.id == id) it.copy(text = text) else it })
    }
    /** Copies the picture at [source] into the library's media and places it on the page, [aspect] wide per high on screen. */
    fun addImage(noteId: String, pageId: String, source: String, imageAspect: Float): Boolean {
        val pageAspect = notebook(noteId)?.pageAspect?.takeIf { it > 0 } ?: .625f
        val path = try {
            val directory = documentsPath("media")
            okio.FileSystem.SYSTEM.createDirectories(directory.toPath())
            "$directory/${newId()}.${source.substringAfterLast('.', "jpg")}".also { okio.FileSystem.SYSTEM.copy(source.toPath(), it.toPath()) }
        } catch (_: okio.IOException) {
            return false
        }
        var width = .5f
        var height = width * pageAspect / imageAspect
        if (height > .6f) { width *= .6f / height; height = .6f }
        editPage(noteId, pageId) { it.copy(images = it.images + InkImage(path = path, x = (1 - width) / 2, y = (1 - height) / 2, width = width, height = height)) }
        return true
    }
    fun addSticky(noteId: String, pageId: String, text: String) = editPage(noteId, pageId) {
        it.copy(blocks = it.blocks + InkBlock(kind = InkBlock.Sticky, x = .3f, y = .25f, width = .36f, height = .2f,
            fill = 0xFFFDDC8C.toInt(), text = text, textSize = 12f))
    }
    fun addTable(noteId: String, pageId: String, rows: Int, columns: Int) = editPage(noteId, pageId) {
        it.copy(blocks = it.blocks + InkBlock(kind = InkBlock.Table, x = .1f, y = .2f, width = .8f, height = .05f * rows,
            rows = List(rows) { 1f / rows }, columns = List(columns) { 1f / columns }))
    }
    /** Places a shape in the middle of the page as Android stores one; [kind] is a [ShapeKind] name, [scale] the n of
     *  the 1:n a dimension line labels itself in. */
    fun addShape(noteId: String, pageId: String, kind: String, scale: Int) {
        val shape = ShapeKind.entries.firstOrNull { it.name == kind } ?: return
        val height = 600f / (notebook(noteId)?.pageAspect?.takeIf { it > 0 } ?: .625f)
        val half = if (shape == ShapeKind.Dimension) 0f else 120f / height
        val points = ShapeGeometry.coded(shape, Offset(.3f, .45f - half), Offset(.7f, .45f + half), 600f, height)
            .map { InkPoint(it.first.x, it.first.y, it.second) }
        val colour = 0xFF232927.toInt()
        editPage(noteId, pageId) { page ->
            val label = when (shape) {
                ShapeKind.Dimension -> InkText(text = DrawingScale.label(DrawingScale.millimetres(240f, 0f, 600f, height, scale)),
                    x = .5f, y = .45f - 11f * .45f / height, size = 11f, color = colour, alignment = "Center")
                // Numbered one past the highest number standing alone on the page, as Android numbers label lines.
                ShapeKind.Leader -> InkText(text = ((page.texts.mapNotNull { it.text.trim().takeIf { t -> t.length in 1..3 && t.all(Char::isDigit) }?.toInt() }.maxOrNull() ?: 0) + 1).toString(),
                    x = .7f + 4f / 600f, y = .45f + half + 4f / height, size = 12f, color = colour)
                else -> null
            }
            // A line or arrow is a connector: its ends can be dragged, and they hold the shapes they touch.
            val stroke = connectPage(noteId, page).line(shape, Offset(.3f, .45f - half), Offset(.7f, .45f + half), colour)
                ?: InkStroke("Pen", colour, 2.5f, points, engine = "shape-v1")
            page.copy(strokes = page.strokes + stroke, texts = page.texts + listOfNotNull(label))
        }
    }
    fun addCode(noteId: String, pageId: String, text: String) = editPage(noteId, pageId) {
        it.copy(blocks = it.blocks + InkBlock(kind = InkBlock.Sticky, x = .1f, y = .25f, width = .8f, height = .25f, text = text, textSize = 11f, code = true))
    }
    /** A stamp as one editable shape stroke in the middle of the page, as Android inserts it. */
    fun addStamp(noteId: String, pageId: String, stampId: String) {
        val stamp = Stamps.byId(stampId) ?: return
        val height = 600f / (notebook(noteId)?.pageAspect?.takeIf { it > 0 } ?: .625f)
        val line = Stamps.placed(stamp, .5f, .45f, 220f, 600f, height)
        val points = List(line.size / 3) { InkPoint(line[it * 3], line[it * 3 + 1], line[it * 3 + 2]) }
        editPage(noteId, pageId) { it.copy(strokes = it.strokes + InkStroke("Pen", 0xFF232927.toInt(), 2.2f, points, engine = "shape-v1")) }
    }
    /** A study cover over the box dragged between two corners, in page fractions; a tap or a tiny drag adds nothing. */
    fun addCover(noteId: String, pageId: String, x0: Float, y0: Float, x1: Float, y1: Float) {
        val box = StudyCovers.dragged(x0, y0, x1, y1, clampY = notebook(noteId)?.infiniteCanvas != true) ?: return
        editPage(noteId, pageId) { it.withCover(box[0], box[1], box[2], box[3]) }
    }
    /** Rates a cover as a flashcard: 0 Again, 1 Hard, 2 Good, 3 Easy. [today] counts days since 1970 where the person is. */
    fun gradeCover(noteId: String, pageId: String, id: String, grade: Int, today: Int) = editPage(noteId, pageId, undoable = false) { page ->
        page.copy(blocks = page.blocks.map {
            if (it.id != id) it
            else it.copy(review = SpacedRepetition.encode(SpacedRepetition.next(SpacedRepetition.decode(it.review), SpacedRepetition.Grade.entries[grade], today)))
        })
    }
    /** The cards due on [today] across the whole note, overdue first. */
    fun dueCards(noteId: String, today: Int): List<DueCard> {
        val cards = notebook(noteId)?.pages.orEmpty().flatMap { page -> page.blocks.filter { it.kind == InkBlock.Cover }.map { page.id to it } }
        return SpacedRepetition.queue(cards, { SpacedRepetition.decode(it.second.review) }, today).map { DueCard(it.first, it.second.id) }
    }
    /** Moves a text, picture, note, table or shape, keeping its anchor on the page. */
    fun moveObject(noteId: String, pageId: String, id: String, dx: Float, dy: Float) = moveObjects(noteId, pageId, listOf(id), dx, dy)
    /** Moves objects together. Dragged shapes snap to other shapes, and lines and arrows touching them follow. */
    fun moveObjects(noteId: String, pageId: String, ids: List<String>, dx: Float, dy: Float) {
        val note = notebook(noteId) ?: return
        val height = 600f / (note.pageAspect.takeIf { it > 0 } ?: .625f)
        // Objects stay on a page; an infinite canvas has no edges to keep them inside.
        fun held(at: Float, last: Float) = if (note.infiniteCanvas) at else at.coerceIn(0f, maxOf(0f, last))
        editPage(noteId, pageId) { page ->
            val chosen = ids.toSet()
            fun box(s: InkStroke) = floatArrayOf(s.bounds.left * 600f, s.bounds.top * height, s.bounds.right * 600f, s.bounds.bottom * height)
            val (moving, still) = page.strokes.filter { it.engine == "shape-v1" && it.points.isNotEmpty() && StickyConnectors.kind(it) == null && !ShapeConnections.isConnector(it) }.partition { it.id in chosen }
            var sx = dx
            var sy = dy
            if (moving.isNotEmpty()) {
                val boxes = moving.map { box(it) }
                val union = floatArrayOf(boxes.minOf { it[0] } + dx * 600f, boxes.minOf { it[1] } + dy * height,
                    boxes.maxOf { it[2] } + dx * 600f, boxes.maxOf { it[3] } + dy * height)
                val snap = ShapeSnap.snap(union, still.map { box(it) }, 8f)
                sx += snap.dx / 600f
                sy += snap.dy / height
            }
            val strokes = page.strokes.map { stroke -> if (stroke.id in chosen) stroke.copy(points = stroke.points.map { it.copy(x = it.x + sx, y = it.y + sy) }) else stroke }
            val stuck = StickyConnectors.follow(page.strokes, strokes, chosen, sx, sy, 600f, height, 12f, false) { true }
            val (joined, words) = connectPage(noteId, page).links(chosen).follow(stuck)
            page.copy(
                texts = page.texts.mapIndexed { i, it -> if (it.id in chosen) it.copy(x = held(it.x + sx, .98f), y = held(it.y + sy, .98f)) else words[i] },
                images = page.images.map { if (it.id in chosen) it.copy(x = held(it.x + sx, 1 - it.width), y = held(it.y + sy, 1 - it.height)) else it },
                blocks = page.blocks.map { if (it.id in chosen) it.copy(x = held(it.x + sx, 1 - it.width), y = held(it.y + sy, 1 - it.height)) else it },
                strokes = joined)
        }
    }
    /** Grows or shrinks a picture about its corner, or a text's size. */
    fun scaleObject(noteId: String, pageId: String, id: String, factor: Float) = editLinked(noteId, pageId, setOf(id)) { page ->
        val endless = notebook(noteId)?.infiniteCanvas == true
        page.copy(
            texts = page.texts.map { if (it.id == id) it.copy(size = (it.size * factor).coerceIn(8f, maxOf(400f, it.size))) else it },
            images = page.images.map { image ->
                if (image.id != id) image else {
                    val scale = (if (endless) factor else minOf(factor, (1 - image.x) / image.width, (1 - image.y) / image.height)).coerceAtLeast(.05f / image.width)
                    image.copy(width = image.width * scale, height = image.height * scale)
                }
            },
            blocks = page.blocks.map { if (it.id == id) it.copy(width = (it.width * factor).coerceIn(.05f, 1f), height = (it.height * factor).coerceIn(.03f, 1f)) else it },
            strokes = page.strokes.map { stroke ->
                if (stroke.id != id || stroke.points.isEmpty()) stroke else {
                    // About the middle of the shape.
                    val x = (stroke.points.minOf { it.x } + stroke.points.maxOf { it.x }) / 2
                    val y = (stroke.points.minOf { it.y } + stroke.points.maxOf { it.y }) / 2
                    stroke.copy(points = stroke.points.map { it.copy(x = x + (it.x - x) * factor, y = y + (it.y - y) * factor) })
                }
            })
    }
    fun removeObject(noteId: String, pageId: String, id: String) = removeObjects(noteId, pageId, listOf(id))
    fun removeObjects(noteId: String, pageId: String, ids: List<String>) = editPage(noteId, pageId) { page ->
        // An arrow's words go with it.
        val gone = ids.toSet() + wordsOnArrows(noteId, page, ids)
        page.copy(texts = page.texts.filterNot { it.id in gone }, images = page.images.filterNot { it.id in gone },
            blocks = page.blocks.filterNot { it.id in gone }, strokes = page.strokes.filterNot { it.id in gone })
    }

    /**
     * Moves objects to the page before (-1) or after (1). A sticky note takes along the ink, text and pictures
     * whose middle rests on it. False when there is no such page.
     */
    /**
     * The Fill tool, as on Android: the topmost closed shape on the active layer under ([x], [y]) takes [color] as
     * its fill. A drawn shape uses its outline; a hand-drawn stroke counts when it ends where it began.
     */
    fun fillAt(noteId: String, pageId: String, x: Float, y: Float, color: Int): Boolean {
        val page = notebook(noteId)?.pages?.firstOrNull { it.id == pageId } ?: return false
        val layer = activeLayerId(pageId, page)
        val tall = 1f / pageAspect(noteId)
        val target = page.strokes.lastOrNull { stroke ->
            if (stroke.layerId != layer && !(layer == "ink" && stroke.layerId.isEmpty())) return@lastOrNull false
            // A 3D solid's outline, any closed line of a stamp, or a drawn line that ends where it began.
            val outlines = if (ShapeConnections.isConnector(stroke)) emptyList() else if (SolidPen.isCoded(stroke)) SolidPen.fills(stroke.points) else listOf(stroke.points).filter { points ->
                points.size >= 3 && hypot(points.first().x - points.last().x, (points.first().y - points.last().y) * tall) < .03f
            }
            outlines.any { insidePolygon(x, y, it) }
        } ?: return false
        if (target.filled && (target.fillColor ?: target.color) == color) return true
        editPage(noteId, pageId) { p -> p.copy(strokes = p.strokes.map { if (it.id == target.id) it.copy(filled = true, fillColor = color) else it }) }
        return true
    }

    private fun insidePolygon(x: Float, y: Float, polygon: List<InkPoint>): Boolean {
        var inside = false
        var previous = polygon.last()
        for (current in polygon) {
            if ((current.y > y) != (previous.y > y) && x < (previous.x - current.x) * (y - current.y) / (previous.y - current.y) + current.x) inside = !inside
            previous = current
        }
        return inside
    }

    fun moveToPage(noteId: String, pageId: String, ids: List<String>, direction: Int): Boolean {
        val note = notebook(noteId) ?: return false
        val from = note.pages.indexOfFirst { it.id == pageId }
        val to = note.pages.getOrNull(from + direction)
        if (from < 0 || to == null) return false
        val page = note.pages[from]
        val chosen = ids.toSet()
        val notes = page.blocks.filter { it.id in chosen && it.kind == InkBlock.Sticky }
        fun onNote(x: Float, y: Float) = notes.any { x >= it.x && x <= it.x + it.width && y >= it.y && y <= it.y + it.height }
        val blocks = page.blocks.filter { it.id in chosen }
        val texts = page.texts.filter { it.id in chosen || onNote(it.x, it.y) }
        val images = page.images.filter { it.id in chosen || onNote(it.x + it.width / 2, it.y + it.height / 2) }
        val strokes = page.strokes.filter {
            it.id in chosen || it.points.isNotEmpty() && onNote((it.bounds.left + it.bounds.right) / 2, (it.bounds.top + it.bounds.bottom) / 2)
        }
        if (blocks.isEmpty() && texts.isEmpty() && images.isEmpty() && strokes.isEmpty()) return false
        val gone = (blocks.map { it.id } + texts.map { it.id } + images.map { it.id } + strokes.map { it.id }).toSet()
        val layers = to.layers.map { it.id }.toSet()
        fun layer(id: String) = if (id in layers) id else "ink"
        edit(noteId) { current ->
            current.copy(updatedAt = nowMillis(), pages = current.pages.map {
                when (it.id) {
                    pageId -> it.copy(blocks = it.blocks.filterNot { b -> b.id in gone }, texts = it.texts.filterNot { t -> t.id in gone },
                        images = it.images.filterNot { i -> i.id in gone }, strokes = it.strokes.filterNot { s -> s.id in gone })
                    to.id -> it.copy(blocks = it.blocks + blocks.map { b -> b.copy(layerId = layer(b.layerId)) },
                        texts = it.texts + texts.map { t -> t.copy(layerId = layer(t.layerId)) },
                        images = it.images + images.map { i -> i.copy(layerId = layer(i.layerId)) },
                        strokes = it.strokes + strokes.map { s -> s.copy(layerId = layer(s.layerId)) })
                    else -> it
                }
            })
        }
        return true
    }

    internal fun pageOf(noteId: String, pageId: String) = notebook(noteId)?.pages?.firstOrNull { it.id == pageId }
    /** The page's handwriting: pen ink that is neither a shape nor a highlighter. */
    fun writingIds(noteId: String, pageId: String): List<String> =
        pageOf(noteId, pageId)?.strokes.orEmpty().filter { !isDrawnShape(it) && !it.brush.contains("Highlighter") }.map { it.id }
    fun strokesWithIds(noteId: String, pageId: String, ids: List<String>): List<NativeStroke> {
        val wanted = ids.toSet()
        return pageOf(noteId, pageId)?.strokes.orEmpty().filter { it.id in wanted }.map { it.toNative() }
    }

    private var replaced: Replaced? = null
    private class Replaced(val noteId: String, val pageId: String, val strokes: List<InkStroke>, val textId: String, val letterIds: Set<String> = emptySet())

    /**
     * Puts typed letters, still as ink, where the strokes are: one filled shape per letter, in the writing's colour.
     * Each letter is the closed outlines of its glyphs, in page fractions. False when nothing matched.
     */
    fun replaceWithLetters(noteId: String, pageId: String, ids: List<String>, letters: List<List<List<InkPoint>>>): Boolean {
        val wanted = ids.toSet()
        val strokes = pageOf(noteId, pageId)?.strokes.orEmpty().filter { it.id in wanted && it.points.isNotEmpty() }
        val like = strokes.firstOrNull() ?: return false
        val shapes = letters.mapNotNull { filledPolygon(it) }.map {
            like.copy(id = newId(), points = it, engine = "fill-cut-v1", filled = true, fillColor = like.color)
        }
        if (shapes.isEmpty()) return false
        editPage(noteId, pageId, undoable = false) { page -> page.copy(strokes = page.strokes.filterNot { it.id in wanted } + shapes) }
        replaced = Replaced(noteId, pageId, strokes, "", shapes.map { it.id }.toSet())
        return true
    }

    /** Writes [text] where the strokes are and removes them. Returns the new text's id, or "" when nothing matched. */
    fun replaceWriting(noteId: String, pageId: String, ids: List<String>, text: String, fixedSize: Float): String {
        val wanted = ids.toSet()
        val strokes = pageOf(noteId, pageId)?.strokes.orEmpty().filter { it.id in wanted && it.points.isNotEmpty() }
        if (strokes.isEmpty() || text.isBlank()) return ""
        val boxes = strokes.map { it.bounds }
        val left = boxes.minOf { it.left }
        val top = boxes.minOf { it.top }
        val endless = notebook(noteId)?.infiniteCanvas == true
        // A text's size is in units of a 960-high page; its lines share the height the writing took.
        val size = if (fixedSize > 0f) fixedSize else ((boxes.maxOf { it.bottom } - top) * 960f / text.lines().size / 1.3f).coerceIn(12f, LARGEST_TEXT_SIZE)
        val added = InkText(text = text, x = if (endless) left else left.coerceIn(0f, .98f), y = if (endless) top else top.coerceIn(0f, .98f), size = size, color = strokes.first().color)
        editPage(noteId, pageId, undoable = false) { page -> page.copy(strokes = page.strokes.filterNot { it.id in wanted }, texts = page.texts + added) }
        replaced = Replaced(noteId, pageId, strokes, added.id)
        return added.id
    }
    /** Puts back the writing the last replacement removed. */
    fun undoReplace(): List<String> {
        val last = replaced ?: return emptyList()
        replaced = null
        edit(last.noteId) { note -> note.copy(updatedAt = nowMillis(), pages = note.pages.map { page ->
            if (page.id != last.pageId) page else page.copy(strokes = page.strokes.filterNot { it.id in last.letterIds } + last.strokes, texts = page.texts.filterNot { it.id == last.textId })
        }) }
        return last.strokes.map { it.id }
    }

    private var recordingSince = 0L
    private var recordingPausedAt = 0L
    private val inkTimes = mutableMapOf<String, Long>()
    /** From now until the recording is added, each stroke the pen adds is timed against it. */
    fun recordingStarted() { recordingSince = nowMillis(); recordingPausedAt = 0; inkTimes.clear() }
    /** Paused time is not in the recording, so the ink written meanwhile belongs to the moment it stopped. */
    fun recordingPaused(paused: Boolean) {
        if (recordingSince == 0L || paused == recordingPausedAt > 0) return
        if (paused) recordingPausedAt = nowMillis() else { recordingSince += nowMillis() - recordingPausedAt; recordingPausedAt = 0 }
    }
    /** The strokes of a page written after [millis] into the recording. */
    fun unwritten(noteId: String, pageId: String, recordingId: String, millis: Long): List<NativeStroke> {
        val times = notebook(noteId)?.attachments?.firstOrNull { it.id == recordingId }?.inkTimes.orEmpty()
        return pageOf(noteId, pageId)?.strokes.orEmpty().filter { (times[it.id] ?: 0L) > millis }.map { it.toNative() }
    }
    fun setPaper(noteId: String, pageId: String, template: String, paperColor: String, allPages: Boolean = false) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { page -> if (allPages || page.id == pageId) page.copy(template = template, paperColor = PagePaper.stored(paperColor)) else page })
    }

    /** Makes the picture at [source], already cropped to the page's shape, the page's own template. */
    fun setTemplatePicture(noteId: String, pageId: String, source: String, allPages: Boolean): Boolean {
        val path = try {
            val directory = documentsPath("media")
            okio.FileSystem.SYSTEM.createDirectories(directory.toPath())
            "$directory/${newId()}.jpg".also { okio.FileSystem.SYSTEM.copy(source.toPath(), it.toPath()) }
        } catch (_: okio.IOException) {
            return false
        }
        val picture = InkImage(path = path, x = 0f, y = 0f, width = 1f, height = 1f)
        edit(noteId) { note -> note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (allPages || it.id == pageId) it.withTemplatePicture(picture) else it }) }
        return true
    }
    fun removeTemplatePicture(noteId: String, pageId: String, allPages: Boolean) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (allPages || it.id == pageId) it.withoutTemplatePicture() else it })
    }
    /** The pen ink the canvas edits: on layers that show and are not locked. */
    fun strokes(noteId: String, pageId: String): List<NativeStroke> = pageOf(noteId, pageId)?.let { page ->
        val fixed = page.layers.filter { !it.visible || it.locked }.map { it.id }.toSet()
        page.strokes.filterNot { isDrawnShape(it) || it.layerId in fixed }.map { it.toNative() }
    }.orEmpty()
    /** The pen ink that shows, locked layers included: exports and search. */
    fun visibleStrokes(noteId: String, pageId: String): List<NativeStroke> = pageOf(noteId, pageId)?.let { page ->
        val hidden = page.hiddenLayers()
        page.strokes.filterNot { isDrawnShape(it) || it.layerId in hidden }.map { it.toNative() }
    }.orEmpty()
    fun saveStrokes(noteId: String, pageId: String, strokes: List<NativeStroke>) {
        val before = if (recordingSince > 0) pageOf(noteId, pageId)?.strokes.orEmpty().map { it.id }.toSet() else emptySet()
        writeStrokes(noteId, pageId, strokes)
        if (recordingSince > 0) pageOf(noteId, pageId)?.strokes.orEmpty().filterNot { it.id in before }.singleOrNull()
            ?.let { inkTimes[it.id] = (if (recordingPausedAt > 0) recordingPausedAt else nowMillis()) - recordingSince }
    }
    private fun writeStrokes(noteId: String, pageId: String, strokes: List<NativeStroke>) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { page -> if (page.id != pageId) page else {
                // The canvas never shows shapes and fills, so it must not be able to drop them.
                // It never shows locked or hidden layers either.
                val fixed = page.layers.filter { !it.visible || it.locked }.map { it.id }.toSet()
                val (kept, ink) = page.strokes.partition { isDrawnShape(it) || it.layerId in fixed }
                // New ink goes on the active layer; what the eraser left of a stroke says its own.
                val active = activeLayerId(page.id, page)
                strokes.forEach { if (it.layerId.isEmpty()) it.layerId = active }
                page.copy(strokes = kept + ink.updatedFrom(strokes))
            } })
    }
}

fun NotebookPage.hiddenLayers(): Set<String> = layers.filterNot { it.visible }.map { it.id }.toSet()
fun NotebookPage.lockedLayers(): Set<String> = layers.filter { it.locked }.map { it.id }.toSet()

/** Shapes and fills: drawn from their own points under the pen canvas, which could only redraw them as pen lines. */
fun isDrawnShape(stroke: InkStroke) = stroke.filled || stroke.engine == "shape-v1" || stroke.engine == "fill-cut-v1"

/** A library at one moment, for [FolioArchives.exportLibrary]. */
class IosLibraryCopy internal constructor(private val notebooks: List<Notebook>, private val settings: LibrarySettings, private val books: List<ImportedBook>) {
    @Throws(Exception::class)
    fun write(archives: FolioArchives): String = archives.exportLibrary(notebooks, settings, books)
}

/** A study cover waiting for review. */
data class DueCard(val pageId: String, val id: String)

/**
 * Closed outlines as the one polygon a fill-cut stroke stores, as Android builds it: a hole runs against the outline
 * around it, and the outlines are joined by bridges that cover no area.
 */
internal fun filledPolygon(contours: List<List<InkPoint>>): List<InkPoint>? {
    val closed = contours.filter { it.size >= 3 }
    if (closed.isEmpty()) return null
    fun area(c: List<InkPoint>) = c.indices.sumOf { i -> val a = c[i]; val b = c[(i + 1) % c.size]; (a.x * b.y - b.x * a.y).toDouble() }
    fun inside(p: InkPoint, c: List<InkPoint>): Boolean {
        var inside = false
        var previous = c.last()
        for (current in c) {
            if ((current.y > p.y) != (previous.y > p.y) && p.x < (previous.x - current.x) * (p.y - current.y) / (previous.y - current.y) + current.x) inside = !inside
            previous = current
        }
        return inside
    }
    val wound = closed.mapIndexed { index, contour ->
        val depth = closed.indices.count { it != index && inside(contour.first(), closed[it]) }
        if ((area(contour) > 0.0) == (depth % 2 == 0)) contour else contour.asReversed()
    }
    val anchor = wound.first().first()
    return buildList { wound.forEach { add(it.first()); addAll(it.drop(1)); add(it.first()); add(anchor) } }
}
