package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.home.parentOf
import okio.ByteString.Companion.encodeUtf8

/** What folder sync needs to know about a notebook: its digests, its place in the library and the copies it makes. */
object SyncNotes {
    /**
     * The text whose digest is [SyncState.body], in pieces: the note without what [SyncState.meta] holds, its id, its times and
     * where it was last read, with [media] in place of each file's path.
     */
    fun body(note: Notebook, media: (String) -> String, checkActive: () -> Unit = {}, emit: (String) -> Unit) {
        val plain = withoutPlace(note).copy(id = "", attachments = note.attachments.map { it.copy(path = named(it.path, media)) }, coverImage = named(note.coverImage, media))
        NotebookJson.notebook(plain, emit) { page -> checkActive(); NotebookJson.page(withMedia(page, media)) }
    }

    /** The note as its file holds it; the title and times stay for programs that only import it. */
    fun forFile(note: Notebook): Notebook = note.copy(openedAt = 0, lastViewedPageId = null, folderId = null, favorite = false, deletedAt = 0)

    private fun withoutPlace(note: Notebook) = forFile(note).copy(title = "", updatedAt = 0, createdAt = 0)
    private fun named(path: String, media: (String) -> String) = if (path.isBlank()) path else media(path)
    private fun withMedia(page: NotebookPage, media: (String) -> String) = page.copy(
        images = page.images.map { it.copy(path = named(it.path, media), video = named(it.video, media)) },
        texts = page.texts.map { item -> if (item.fontFiles.isEmpty()) item else item.copy(fontFiles = item.fontFiles.map { named(it, media) }) },
    )

    fun meta(title: String, folders: List<String>, favorite: Boolean): String =
        JsonWriter(StringBuilder()).beginArray().string(title).string(if (favorite) "1" else "").also { json -> folders.forEach { json.string(it) } }.endArray()
            .out.toString().encodeUtf8().sha256().hex()

    /** Whether two instances hold the same content without reading it: opening a note makes a new instance of the same pages. */
    fun sameInstance(a: Notebook, b: Notebook) = a === b || a.pages === b.pages && a.tags === b.tags && a.attachments === b.attachments && a.pins === b.pins &&
        a.pageAspect == b.pageAspect && a.cover == b.cover && a.coverImage == b.coverImage && a.calendar == b.calendar && a.events == b.events && a.infiniteCanvas == b.infiniteCanvas && a.canvasVersion == b.canvasVersion

    /**
     * A quick mark of the note's content, to know after a start whether its digest is still good without writing every point
     * as text. The rest is hashed as it is saved, so fields added later count too.
     */
    fun stamp(note: Notebook, checkActive: () -> Unit = {}): Long {
        var hash = 1125899906842597L
        fun add(value: Long) { hash = (hash xor value) * -7046029254386353131L; hash = hash xor (hash ushr 32) }
        fun add(text: String) { for (char in text) hash = (hash xor char.code.toLong()) * 1099511628211L; add(text.length.toLong()) }
        add(NotebookJson.metadata(withoutPlace(note).copy(id = "")))
        note.pages.forEach { page ->
            checkActive()
            add(NotebookJson.page(page.copy(strokes = page.strokes.map { it.copy(points = emptyList()) })))
            page.strokes.forEach { stroke ->
                val points = stroke.points
                add(points.size.toLong())
                for (index in points.indices) {
                    val point = points[index]
                    add((point.x.toRawBits().toLong() shl 32) xor (point.y.toRawBits().toLong() and 0xFFFFFFFFL))
                    add((point.pressure.toRawBits().toLong() shl 32) xor point.elapsedMillis)
                }
            }
        }
        return hash
    }

    /** Whether the library can hold [note], which came from outside, as [id]; [before] is the note it replaces. */
    fun isUsable(note: Notebook, id: String, before: Notebook?): Boolean = note.id == id && note.pages.isNotEmpty() &&
        note.pages.all { it.id.isNotBlank() } && note.pages.distinctBy { it.id }.size == note.pages.size &&
        (!note.infiniteCanvas || note.pages.size == 1 && note.pages[0].template.let { it == "blank" || it.startsWith("inf-") }) &&
        (before == null || before.infiniteCanvas == note.infiniteCanvas)

    /** [note] as a note of its own called [copyId]. Its pages get the same new ids on every device, because the copies are one note. */
    fun copy(note: Notebook, copyId: String, title: String): Notebook = note.copy(id = copyId, title = title, openedAt = 0, lastViewedPageId = null, deletedAt = 0,
        calendar = 0, // the note it is a copy of stays the calendar; the days and events of this one still show
        pages = note.pages.map { it.copy(id = SyncNames.derivedId("$copyId/${it.id}")) })

    /** The names of the folders [folderId] is in, from the root down. Nothing for a folder in Trash. */
    fun folders(library: LibrarySettings, folderId: String?): List<String> {
        val live = library.activeFolders
        val byId = live.associateBy { it.id }
        val names = ArrayDeque<String>()
        var step = folderId?.let(byId::get)
        while (step != null && names.size < MAX_DEPTH) { names.addFirst(step.name); step = live.parentOf(step)?.let(byId::get) }
        return names
    }

    /** The folder [names] lead to, with those that are missing made. Null is the root. */
    fun folder(library: LibrarySettings, names: List<String>): Pair<LibrarySettings, String?> {
        var settings = library
        var parent: String? = null
        names.forEach { name ->
            val live = settings.activeFolders
            val found = live.firstOrNull { it.name == name && live.parentOf(it) == parent }
            parent = found?.id ?: settings.newFolderId().also { id -> settings = settings.copy(folders = settings.folders + NoteFolder(id, name, parentId = parent)) }
        }
        return settings to parent
    }

    private const val MAX_DEPTH = 200
}
