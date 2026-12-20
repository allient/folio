package com.allient.folio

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
    private fun edit(id: String, change: (Notebook) -> Notebook) = save(core.notebooks.map { if (it.id == id) change(it) else it })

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

    /** Adds what [IosArchives.read] found. */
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
    fun createPictureNotebook(title: String, folderId: String?, pictures: List<String>, widths: List<Float>, heights: List<Float>, pageAspect: Float): String? {
        if (pictures.isEmpty()) return null
        val directory = "${NSHomeDirectory()}/Documents/media"
        FileSystem.SYSTEM.createDirectories(directory.toPath())
        val pages = pictures.indices.map { index ->
            val file = "$directory/${newId()}.png"
            FileSystem.SYSTEM.copy(pictures[index].toPath(), file.toPath())
            val width = widths[index].coerceIn(.01f, 1f); val height = heights[index].coerceIn(.01f, 1f)
            NotebookPage(images = listOf(InkImage(path = file, x = (1f - width) / 2f, y = (1f - height) / 2f, width = width, height = height)))
        }
        return addNotebook(title, folderId, pages, pageAspect)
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
        save(core.notebooks.map { if (it.id == note.id) it.copy(attachments = it.attachments + NoteAttachment(name = name, path = file, mimeType = "audio/mp4"), updatedAt = nowMillis()) else it })
    }
    fun recordings(noteId: String): List<NoteAttachment> = notebook(noteId)?.attachments.orEmpty().filter { it.mimeType.startsWith("audio/") }
    fun removeAttachment(noteId: String, id: String) =
        save(core.notebooks.map { note -> if (note.id == noteId) note.copy(attachments = note.attachments.filterNot { it.id == id }, updatedAt = nowMillis()) else note })
    fun createNotebook(title: String, folderId: String?, template: String): String {
        val note = Notebook(title = title.ifBlank { "Untitled" }, pages = listOf(NotebookPage(template = template)), folderId = folderId)
        save(core.notebooks + note)
        return note.id
    }
    fun rename(id: String, title: String) { if (title.isNotBlank()) edit(id) { it.copy(title = title.trim(), updatedAt = nowMillis()) } }
    fun toggleFavorite(id: String) = edit(id) { it.copy(favorite = !it.favorite, updatedAt = nowMillis()) }
    fun move(id: String, folderId: String?) = edit(id) { it.copy(folderId = folderId, updatedAt = nowMillis()) }
    fun duplicate(id: String) {
        val source = notebook(id) ?: return
        val now = nowMillis()
        save(core.notebooks + source.copy(id = newId(), title = source.title + " copy", pages = source.pages.map { it.copy(id = newId()) }, createdAt = now, updatedAt = now))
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
    private fun editPages(noteId: String, change: (Notebook) -> Notebook) = edit(noteId) { change(it).copy(updatedAt = nowMillis()) }
    fun movePage(noteId: String, pageId: String, to: Int) = editPages(noteId) { it.withPageMoved(pageId, to) }
    /** A notebook always keeps one page. */
    fun deletePage(noteId: String, pageId: String) = editPages(noteId) { note ->
        if (note.pages.size < 2) note else note.copy(pages = note.pages.filterNot { it.id == pageId })
    }
    fun duplicatePage(noteId: String, pageId: String) = editPages(noteId) { note ->
        val at = note.pages.indexOfFirst { it.id == pageId }
        if (at < 0) note else note.withPageInserted(at + 1, note.pages[at].copy(id = newId()))
    }
    private fun editPage(noteId: String, pageId: String, change: (NotebookPage) -> NotebookPage) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { if (it.id == pageId) change(it) else it })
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
    /** Places a shape in the middle of the page as Android stores one; [kind] is a [ShapeKind] name. */
    /** [scale] is the n of the 1:n a dimension line labels itself in. */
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
            page.copy(strokes = page.strokes + InkStroke("Pen", colour, 2.5f, points, engine = "shape-v1"), texts = page.texts + listOfNotNull(label))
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
        val box = StudyCovers.dragged(x0, y0, x1, y1) ?: return
        editPage(noteId, pageId) { it.copy(blocks = it.blocks + InkBlock(kind = InkBlock.Cover, x = box[0], y = box[1], width = box[2], height = box[3])) }
    }
    /** Rates a cover as a flashcard: 0 Again, 1 Hard, 2 Good, 3 Easy. [today] counts days since 1970 where the person is. */
    fun gradeCover(noteId: String, pageId: String, id: String, grade: Int, today: Int) = editPage(noteId, pageId) { page ->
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
    fun moveObject(noteId: String, pageId: String, id: String, dx: Float, dy: Float) = editPage(noteId, pageId) { page ->
        page.copy(
            texts = page.texts.map { if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, .98f), y = (it.y + dy).coerceIn(0f, .98f)) else it },
            images = page.images.map { if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, 1 - it.width), y = (it.y + dy).coerceIn(0f, 1 - it.height)) else it },
            blocks = page.blocks.map { if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, maxOf(0f, 1 - it.width)), y = (it.y + dy).coerceIn(0f, maxOf(0f, 1 - it.height))) else it },
            strokes = page.strokes.map { stroke -> if (stroke.id == id) stroke.copy(points = stroke.points.map { it.copy(x = it.x + dx, y = it.y + dy) }) else stroke })
    }
    /** Grows or shrinks a picture about its corner, or a text's size. */
    fun scaleObject(noteId: String, pageId: String, id: String, factor: Float) = editPage(noteId, pageId) { page ->
        page.copy(
            texts = page.texts.map { if (it.id == id) it.copy(size = (it.size * factor).coerceIn(8f, 96f)) else it },
            images = page.images.map { image ->
                if (image.id != id) image else {
                    val scale = minOf(factor, (1 - image.x) / image.width, (1 - image.y) / image.height).coerceAtLeast(.05f / image.width)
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
    fun removeObject(noteId: String, pageId: String, id: String) = editPage(noteId, pageId) { page ->
        page.copy(texts = page.texts.filterNot { it.id == id }, images = page.images.filterNot { it.id == id },
            blocks = page.blocks.filterNot { it.id == id }, strokes = page.strokes.filterNot { it.id == id })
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
    fun strokes(noteId: String, pageId: String): List<NativeStroke> =
        notebook(noteId)?.pages?.firstOrNull { it.id == pageId }?.strokes?.filterNot { isDrawnShape(it) }?.map { it.toNative() }.orEmpty()
    fun saveStrokes(noteId: String, pageId: String, strokes: List<NativeStroke>) = edit(noteId) { note ->
        note.copy(updatedAt = nowMillis(), pages = note.pages.map { page -> if (page.id != pageId) page else {
                // The canvas never shows shapes and fills, so it must not be able to drop them.
                val (shapes, ink) = page.strokes.partition { isDrawnShape(it) }
                page.copy(strokes = shapes + ink.updatedFrom(strokes))
            } })
    }
}

/** Shapes and fills: drawn from their own points under the pen canvas, which could only redraw them as pen lines. */
fun isDrawnShape(stroke: InkStroke) = stroke.filled || stroke.engine == "shape-v1" || stroke.engine == "fill-cut-v1"

/** A library at one moment, for [IosArchives.exportLibrary]. */
class IosLibraryCopy internal constructor(private val notebooks: List<Notebook>, private val settings: LibrarySettings, private val books: List<ImportedBook>) {
    @Throws(Exception::class)
    fun write(archives: IosArchives): String = archives.exportLibrary(notebooks, settings, books)
}

/** A study cover waiting for review. */
data class DueCard(val pageId: String, val id: String)
