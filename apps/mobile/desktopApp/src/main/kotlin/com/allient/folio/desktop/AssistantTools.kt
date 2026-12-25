package com.allient.folio.desktop

import com.allient.folio.InkBlock
import com.allient.folio.JArray
import com.allient.folio.JObject
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.home.NoteFolder
import com.allient.folio.toSafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Rect
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import kotlin.coroutines.CoroutineContext

private fun words(about: String) = json("type" to "string", "description" to about)
private fun number(about: String, least: Int = 1, most: Int? = null) = json("type" to "integer", "minimum" to least, "maximum" to most, "description" to about)
private fun yesNo(about: String) = json("type" to "boolean", "description" to about)
private fun part(about: String) = json("type" to "number", "minimum" to 0, "maximum" to 1, "description" to about)
private val noteId = "note_id" to words("The id of the note, from list_notes")

/** What an assistant can ask for. Those that [acts] need a permission of their own. */
internal enum class AssistantTool(val id: String, title: String, about: String, val acts: Boolean, private val fields: List<Pair<String, JObject>> = emptyList(), private val required: List<String> = emptyList()) {
    ListNotes("list_notes", "List notes", "Lists the notes in Folio, the last edited first, or finds those that hold every word of a query in their title, tags, typed text, page names or handwriting, and says on which pages. Handwriting is found as the tablet read it, which can be wrong or missing: “handwriting” in the answer says when it was not searched.", false, listOf(
        "query" to words("Words to find"), "folder_id" to words("Only this folder and the folders inside it"), "favorites" to yesNo("Only favorites"),
        "offset" to number("How many to skip", 0), "limit" to number("How many to return, 50 if not given", 1, 100))),
    ListFolders("list_folders", "List folders", "Lists the folders of notes, each with its path and how many notes it holds.", false),
    ReadNote("read_note", "Read a note", "Returns the typed text, sticky notes and code of the pages of a note, the handwriting as the tablet read it, where it did (it can hold mistakes), and how many strokes of handwriting or drawing each page has. Use view_page to see those.", false, listOf(
        noteId, "first_page" to number("The first page, from 1"), "last_page" to number("The last page")), listOf("note_id")),
    ViewPage("view_page", "View a page", "Returns a picture of a page, with its handwriting and drawings. To read small writing, or a part of an infinite canvas, give the part to enlarge as fractions of the picture.", false, listOf(
        noteId, "page" to number("The page, from 1"), "left" to part("Left edge of the part"), "top" to part("Top edge of the part"), "right" to part("Right edge of the part"), "bottom" to part("Bottom edge of the part")), listOf("note_id")),
    OpenNow("get_open_note", "What is open", "Tells which note is open in Folio on this computer and, when a tablet is connected, which note and page are open there.", false),
    OpenNote("open_note", "Open a note", "Shows a note in the window of Folio on this computer.", true, listOf(noteId), listOf("note_id")),
    SavePdf("save_pdf", "Save as PDF", "Saves a note, or some of its pages, as a new PDF in the Downloads folder and returns its path. Never replaces a file.", true, listOf(
        noteId, "pages" to json("type" to "array", "items" to json("type" to "integer", "minimum" to 1), "description" to "The pages, from 1. All of them if not given.")), listOf("note_id")),
    AddToTablet("add_to_tablet", "Add a file to the tablet", "Adds a file of this computer to Folio on the connected tablet and waits until it is there. Only for a file the person asked to add.", true, listOf(
        "path" to words("The full path of a PDF, EPUB, Word, PowerPoint or .folio file"),
        "as" to json("type" to "string", "enum" to jsonList(listOf("book", "notebook")), "description" to "book: to read (PDF, EPUB). notebook: its pages become pages to write on. If not given, a book when it can be one."),
        "editable_text" to yesNo("Word and PowerPoint: their text to edit instead of their exact look"), "folder_id" to words("The folder to put it in")), listOf("path"));

    /** As the protocol lists it. */
    val described = json("name" to id, "title" to title, "description" to about,
        "inputSchema" to json("type" to "object", "properties" to json(*fields.toTypedArray()), "required" to jsonList(required).takeIf { required.isNotEmpty() }, "additionalProperties" to false),
        "annotations" to json("title" to title, "readOnlyHint" to !acts, "destructiveHint" to false, "openWorldHint" to false))
}

/** Why a tool did nothing, in words for the assistant. */
internal class ToolProblem(message: String) : Exception(message)

/** Does what an assistant asks with the library that shows in [state]. What changes the window happens in [window]. */
internal class AssistantTools(private val state: DesktopState, private val window: CoroutineContext, private val downloads: File, private val onRead: (String) -> Unit) {
    suspend fun run(tool: AssistantTool, with: JObject): JObject = when (tool) {
        AssistantTool.ListNotes -> listNotes(with)
        AssistantTool.ListFolders -> library().let { library -> answer("folders" to jsonList(library.tree.map { (folder, _) -> json("id" to folder.id, "name" to folder.name, "path" to library.pathOf(folder), "notes" to library.held(folder.id)) })) }
        AssistantTool.ReadNote -> readNote(with)
        AssistantTool.ViewPage -> viewPage(with)
        AssistantTool.OpenNow -> openNow()
        AssistantTool.OpenNote -> { val note = note(with); withContext(window) { state.show(note) }; toolText("“${note.title}” is open in Folio.") }
        AssistantTool.SavePdf -> savePdf(with)
        AssistantTool.AddToTablet -> addToTablet(with)
    }

    private fun answer(vararg fields: Pair<String, Any?>) = toolText(json(*fields).toString())
    private fun library() = state.library ?: throw ToolProblem("No notes are open in Folio. Ask the person to open a Folio file or to get the notes from their tablet.")
    private fun OpenLibrary.pathOf(folder: NoteFolder) = path(folder.id).joinToString(" / ") { it.name }
    private fun note(with: JObject): Notebook = (library().note(with.optString("note_id")) ?: throw ToolProblem("There is no note with this id. Find it with list_notes.")).also { onRead(it.title) }
    private fun folder(library: OpenLibrary, with: JObject): NoteFolder? {
        val id = with.optString("folder_id").ifEmpty { return null }
        return library.tree.firstOrNull { it.first.id == id }?.first ?: throw ToolProblem("There is no folder with this id. Find it with list_folders.")
    }
    private fun page(note: Notebook, with: JObject, name: String, fallback: Int): Int = with.optInt(name, fallback).also { if (it !in 1..note.pages.size) throw ToolProblem("$name must be from 1 to ${note.pages.size}.") }
    private fun day(millis: Long) = Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.SECONDS).toString()

    private fun listNotes(with: JObject): JObject {
        val library = library(); val query = with.optString("query")
        val inside = folder(library, with)?.let { library.subtree(it.id).mapTo(mutableSetOf()) { (folder, _) -> folder.id } }
        val found = library.notebooks.filter { (inside == null || it.folderId in inside) && (!with.optBoolean("favorites") || it.favorite) && (query.isBlank() || library.matches(it, query)) }
        val from = with.optInt("offset").coerceAtLeast(0); val limit = with.optInt("limit", 50).coerceIn(1, 100)
        onRead(library.name)
        val unread = "Not searched: the tablet has sent no text for it. To search it, the person turns on Preferences → Search handwriting in Folio on the tablet, stays in its library while the notes are read, and connects the tablet to this computer. Until then, look at pages with view_page.".takeIf { query.isNotBlank() && !library.readsHandwriting }
        return answer("library" to library.name, "handwriting" to unread, "total" to found.size, "offset" to from, "notes" to jsonList(found.drop(from).take(limit).map { note ->
            json("id" to note.id, "title" to note.title, "kind" to if (note.infiniteCanvas) "infinite canvas" else "notebook", "pages" to note.pages.size, "edited" to day(note.updatedAt), "created" to day(note.createdAt),
                "folder" to library.folders.firstOrNull { it.id == note.folderId }?.let { library.pathOf(it) }, "favorite" to true.takeIf { note.favorite }, "tags" to jsonList(note.tags).takeIf { note.tags.isNotEmpty() },
                "found_on_pages" to if (query.isBlank()) null else library.pagesWith(note, query).takeIf { it.isNotEmpty() }?.let(::jsonList))
        }))
    }

    private fun readNote(with: JObject): JObject {
        val note = note(with); val handwriting = library().handwriting(note)
        val first = page(note, with, "first_page", 1); val last = page(note, with, "last_page", note.pages.size)
        if (last < first) throw ToolProblem("last_page is before first_page.")
        var room = MAX_TEXT; val pages = JArray(); var next = first
        while (next <= last && pages.length < MAX_PAGES && (room > 0 || pages.length == 0)) {
            val read = pageText(note.pages[next - 1], handwriting[note.pages[next - 1].id], next, room)
            pages.put(read.first); room -= read.second; next++
        }
        return answer("title" to note.title, "page_count" to note.pages.size, "pages" to pages, "next_page" to next.takeIf { it <= last })
    }

    /** What a page says, the typed text from its top to its bottom and then its [handwriting], at most [room] characters, and how many those are. */
    private fun pageText(page: NotebookPage, handwriting: String?, number: Int, room: Int): Pair<JObject, Int> {
        // A layer the person hid does not show, so it is not read either.
        val hidden = page.layers.filterNot { it.visible }.mapTo(mutableSetOf()) { it.id }
        val blocks = page.blocks.filter { it.layerId !in hidden && it.kind == InkBlock.Sticky }
        var left = room; var cut = false
        fun fit(text: String): String = text.take(left).also { left -= it.length; if (it.length < text.length) cut = true }
        val texts = page.texts.filter { it.layerId !in hidden && it.text.isNotBlank() }.sortedWith(compareBy({ it.y }, { it.x })).map { fit(it.text) }.filter { it.isNotEmpty() }
        val sticky = blocks.filter { it.text.isNotBlank() }.map { json((if (it.code) "code" else "sticky_note") to fit(it.text)) }
        // The tablet reads a page as a whole, so with ink on a hidden layer it can't be told which words show.
        val ink = handwriting?.takeIf { page.strokes.none { it.layerId in hidden } }?.let(::fit)?.ifEmpty { null }
        return json("page" to number, "name" to page.outline.ifEmpty { null }, "text" to jsonList(texts).takeIf { texts.isNotEmpty() }, "notes" to jsonList(sticky).takeIf { sticky.isNotEmpty() },
            "handwriting" to ink, "strokes" to page.strokes.count { it.layerId !in hidden }, "images" to page.images.count { it.layerId !in hidden }.takeIf { it > 0 }, "cut_off" to true.takeIf { cut }) to room - left
    }

    private suspend fun viewPage(with: JObject): JObject {
        val note = note(with); val number = page(note, with, "page", 1); val page = note.pages[number - 1]
        val whole = PagePictures.bounds(page, note.pageRatio)
        fun edge(name: String, fallback: Double) = with.optDouble(name, fallback).takeIf { it in 0.0..1.0 }?.toFloat() ?: throw ToolProblem("$name must be from 0 to 1.")
        val left = edge("left", 0.0); val top = edge("top", 0.0); val right = edge("right", 1.0); val bottom = edge("bottom", 1.0)
        if (right - left < .02f || bottom - top < .02f) throw ToolProblem("The part of the page is too small.")
        val box = Rect(whole.left + whole.width * left, whole.top + whole.height * top, whole.left + whole.width * right, whole.top + whole.height * bottom)
        val picture = withContext(Dispatchers.Default) { drawJpeg(note, page, box, VIEW_PIXELS / maxOf(box.width, box.height), PagePictures(), 85) }
        return json("content" to jsonList(listOf(json("type" to "text", "text" to "“${note.title}”, page $number of ${note.pages.size}"),
            json("type" to "image", "data" to Base64.getEncoder().encodeToString(picture.bytes), "mimeType" to "image/jpeg"))), "isError" to false)
    }

    private fun openNow(): JObject {
        fun about(note: Notebook?) = note?.let { onRead(it.title); json("id" to it.id, "title" to it.title) }
        val tablet = state.connection
        val live = tablet?.live?.let { (id, page) -> state.library?.note(id)?.let { note -> about(note)?.apply { note.pages.indexOfFirst { it.id == page }.takeIf { it >= 0 }?.let { put("page", it + 1) } } } }
        return answer("computer" to (about(state.notebook) ?: "The library shows, no note is open."), "tablet" to when { tablet == null -> "No tablet is connected."; live == null -> "No note is open there."; else -> live })
    }

    private suspend fun savePdf(with: JObject): JObject {
        val note = note(with)
        val only = with.optArray("pages")?.let { asked -> List(asked.length) { asked.optInt(it) - 1 }.distinct().sorted() }
        if (only != null && (only.isEmpty() || only.any { it !in note.pages.indices })) throw ToolProblem("pages must be numbers from 1 to ${note.pages.size}.")
        val name = (if (only == null) note.title else "${note.title} (${pageRanges(only)})").toSafeFileName("Folio")
        return withContext(Dispatchers.IO) {
            downloads.mkdirs()
            // Taking the name first keeps two PDFs made at once apart.
            val target = generateSequence(1) { it + 1 }.map { File(downloads, if (it == 1) "$name.pdf" else "$name ($it).pdf") }.first { it.createNewFile() }
            try { NotePdf.save(note, only, target, { ensureActive() }) { } } catch (error: Throwable) { target.delete(); throw error }
            toolText("Saved ${target.absolutePath}")
        }
    }

    private suspend fun addToTablet(with: JObject): JObject {
        val library = library()
        if (state.connection == null) throw ToolProblem("No tablet is connected. Ask the person to choose “Get notes from tablet” in Folio.")
        val file = File(with.optString("path"))
        if (!file.isAbsolute || !withContext(Dispatchers.IO) { file.isFile }) throw ToolProblem("There is no file at this path. Give its full path.")
        val way = UploadWay(if (with.optString("as") == "notebook") AddAs.Notebook else AddAs.Book, with.optBoolean("editable_text"))
        val folder = folder(library, with)?.id
        return when (withContext(window) { state.add(file, way, folder) }) {
            Uploaded.Added -> toolText("“${file.name}” is on the tablet.")
            Uploaded.WholeLibrary -> throw ToolProblem("This is a backup of a whole library. The person has to restore it on the tablet with + → Import notebook or backup.")
            Uploaded.NotTaken -> throw ToolProblem("Folio does not open this kind of file. It takes PDF, EPUB, Word, PowerPoint and .folio files.")
            Uploaded.Refused -> throw ToolProblem("The file could not be added. It may be damaged, protected or over 1 GB, or the tablet disconnected.")
        }
    }

    private companion object {
        const val MAX_TEXT = 60_000
        const val MAX_PAGES = 50
        /** The longest side of a page's picture: more is scaled down by the assistants. */
        const val VIEW_PIXELS = 1568f
    }
}
