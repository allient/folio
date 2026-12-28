package com.allient.folio.desktop

import com.allient.folio.BookMarks
import com.allient.folio.InkBlock
import com.allient.folio.JArray
import com.allient.folio.JObject
import com.allient.folio.Notebook
import com.allient.folio.NotebookPage
import com.allient.folio.Suggestion
import com.allient.folio.SuggestionEnd
import com.allient.folio.SuggestionProblem
import com.allient.folio.home.NoteFolder
import com.allient.folio.matchesAll
import com.allient.folio.toSafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Rect
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID
import kotlin.coroutines.CoroutineContext

private fun words(about: String) = json("type" to "string", "description" to about)
private fun number(about: String, least: Int = 1, most: Int? = null) = json("type" to "integer", "minimum" to least, "maximum" to most, "description" to about)
private fun yesNo(about: String) = json("type" to "boolean", "description" to about)
private fun part(about: String) = json("type" to "number", "minimum" to 0, "maximum" to 1, "description" to about)
private val noteId = "note_id" to words("The id of the note, from list_notes")

private val versionId = "version_id" to words("An earlier version, from list_versions. The note as it is now if not given.")

/** What the person allows on this computer, each with a switch of its own. */
internal enum class Permission { Read, Act, Suggest }

/** What an assistant can ask for. None may change or delete what is in a note: at most it suggests an addition, which the person sees and accepts on the tablet. */
internal enum class AssistantTool(val id: String, title: String, about: String, val needs: Permission, private val fields: List<Pair<String, JObject>> = emptyList(), private val required: List<String> = emptyList()) {
    ListNotes("list_notes", "List notes", "Lists the notes in Folio, the last edited first, or finds those that hold every word of a query in their title, tags, typed text, page names or handwriting, and says on which pages. Handwriting is found as the tablet read it, which can be wrong or missing: “handwriting” in the answer says when it was not searched.", Permission.Read, listOf(
        "query" to words("Words to find"), "folder_id" to words("Only this folder and the folders inside it"), "favorites" to yesNo("Only favorites"),
        "offset" to number("How many to skip", 0), "limit" to number("How many to return, 50 if not given", 1, 100))),
    ListFolders("list_folders", "List folders", "Lists the folders of notes, each with its path and how many notes it holds.", Permission.Read),
    ReadNote("read_note", "Read a note", "Returns the typed text, sticky notes and code of the pages of a note, the handwriting as the tablet read it, where it did (it can hold mistakes), and how many strokes of handwriting or drawing each page has. Use view_page to see those.", Permission.Read, listOf(
        noteId, "first_page" to number("The first page, from 1"), "last_page" to number("The last page")), listOf("note_id")),
    ViewPage("view_page", "View a page", "Returns a picture of a page, with its handwriting and drawings. To read small writing, or a part of an infinite canvas, give the part to enlarge as fractions of the picture.", Permission.Read, listOf(
        noteId, versionId, "page" to number("The page, from 1"), "left" to part("Left edge of the part"), "top" to part("Top edge of the part"), "right" to part("Right edge of the part"), "bottom" to part("Bottom edge of the part")), listOf("note_id")),
    ListVersions("list_versions", "List earlier versions", "Lists earlier versions of a note, the newest first. This computer keeps them while a tablet is connected, at most one every ten minutes and 20 of each note, so not every change is there.", Permission.Read, listOf(noteId), listOf("note_id")),
    ReadVersion("read_version", "Read an earlier version", "Returns what read_note does, for a note as it was in an earlier version. Use view_page with version_id to see its handwriting.", Permission.Read, listOf(
        noteId, "version_id" to words("The id of the version, from list_versions"), "first_page" to number("The first page, from 1"), "last_page" to number("The last page")), listOf("note_id", "version_id")),
    ListBooks("list_books", "List books", "Lists the PDF and EPUB books on the person's tablet, the last opened first, and how much is marked in each. The books themselves are not on this computer.", Permission.Read, listOf(
        "query" to words("Words to find in the title or the author"), "offset" to number("How many to skip", 0), "limit" to number("How many to return, 50 if not given", 1, 100))),
    ReadBookMarks("read_book_marks", "Read what is marked in a book", "Returns the highlights, underlines, notes and bookmarks the person made in a book, with the marked words, their page or chapter and their date, in the order of the book, and which pages they wrote on by hand.", Permission.Read, listOf(
        "book_id" to words("The id of the book, from list_books"), "kind" to json("type" to "string", "enum" to jsonList(listOf("highlight", "underline", "note", "bookmark")), "description" to "Only marks of this kind"),
        "offset" to number("How many to skip", 0), "limit" to number("How many to return, 100 if not given", 1, 200)), listOf("book_id")),
    OpenNow("get_open_note", "What is open", "Tells which note is open in Folio on this computer and, when a tablet is connected, which note and page are open there.", Permission.Read),
    OpenNote("open_note", "Open a note", "Shows a note in the window of Folio on this computer.", Permission.Act, listOf(noteId), listOf("note_id")),
    SavePdf("save_pdf", "Save as PDF", "Saves a note, or some of its pages, as a new PDF in the Downloads folder and returns its path. Never replaces a file.", Permission.Act, listOf(
        noteId, "pages" to json("type" to "array", "items" to json("type" to "integer", "minimum" to 1), "description" to "The pages, from 1. All of them if not given.")), listOf("note_id")),
    AddToTablet("add_to_tablet", "Add a file to the tablet", "Adds a file of this computer to Folio on the connected tablet and waits until it is there. Only for a file the person asked to add.", Permission.Act, listOf(
        "path" to words("The full path of a PDF, EPUB, Word, PowerPoint or .folio file"),
        "as" to json("type" to "string", "enum" to jsonList(listOf("book", "notebook")), "description" to "book: to read (PDF, EPUB). notebook: its pages become pages to write on. If not given, a book when it can be one."),
        "editable_text" to yesNo("Word and PowerPoint: their text to edit instead of their exact look"), "folder_id" to words("The folder to put it in")), listOf("path")),
    SuggestAddition("suggest_addition", "Suggest an addition to a note", "Asks the person, on their connected tablet, whether to add a text to a page of a note, and waits up to two minutes for their answer. They see all of the text first, and nothing is added unless they accept. It goes into free space on the page; what is there stays as it is. Only for an addition the person wants; if they decline, do not ask again.", Permission.Suggest, listOf(
        noteId, "page" to number("The page, from 1"), "text" to words("The text to add, without formatting or invisible characters. At most ${Suggestion.MAX_TEXT} characters, ${Suggestion.MAX_STICKY} on a sticky note, and ${Suggestion.MAX_LINES} lines."),
        "as" to json("type" to "string", "enum" to jsonList(listOf("text", "sticky_note")), "description" to "text if not given")), listOf("note_id", "page", "text"));

    /** As the protocol lists it. */
    val described = json("name" to id, "title" to title, "description" to about,
        "inputSchema" to json("type" to "object", "properties" to json(*fields.toTypedArray()), "required" to jsonList(required).takeIf { required.isNotEmpty() }, "additionalProperties" to false),
        "annotations" to json("title" to title, "readOnlyHint" to (needs == Permission.Read), "destructiveHint" to false, "openWorldHint" to false))
}

/** Why a tool did nothing, in words for the assistant. */
internal class ToolProblem(message: String) : Exception(message)

/** Does what an assistant asks with the library that shows in [state]. What changes the window happens in [window]. */
internal class AssistantTools(private val state: DesktopState, private val window: CoroutineContext, private val downloads: File, private val suggesting: () -> Boolean, private val onRead: (String) -> Unit) {
    suspend fun run(tool: AssistantTool, with: JObject): JObject = when (tool) {
        AssistantTool.ListNotes -> listNotes(with)
        AssistantTool.ListFolders -> library().let { library -> answer("folders" to jsonList(library.tree.map { (folder, _) -> json("id" to folder.id, "name" to folder.name, "path" to library.pathOf(folder), "notes" to library.held(folder.id)) })) }
        AssistantTool.ReadNote -> note(with).let { readNote(it, library().handwriting(it), with) }
        AssistantTool.ListVersions -> listVersions(with)
        AssistantTool.ReadVersion -> version(note(with), with).let { (version, note) -> readNote(note.notebook, note.outline.handwriting, with, day(version.at)) }
        AssistantTool.ListBooks -> listBooks(with)
        AssistantTool.ReadBookMarks -> readBookMarks(with)
        AssistantTool.ViewPage -> viewPage(with)
        AssistantTool.OpenNow -> openNow()
        AssistantTool.OpenNote -> { val note = note(with); withContext(window) { state.show(note) }; toolText("“${note.title}” is open in Folio.") }
        AssistantTool.SavePdf -> savePdf(with)
        AssistantTool.AddToTablet -> addToTablet(with)
        AssistantTool.SuggestAddition -> suggestAddition(with)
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

    private fun readNote(note: Notebook, handwriting: Map<String, String>, with: JObject, version: String? = null): JObject {
        val first = page(note, with, "first_page", 1); val last = page(note, with, "last_page", note.pages.size)
        if (last < first) throw ToolProblem("last_page is before first_page.")
        var room = MAX_TEXT; val pages = JArray(); var next = first
        while (next <= last && pages.length < MAX_PAGES && (room > 0 || pages.length == 0)) {
            val read = pageText(note.pages[next - 1], handwriting[note.pages[next - 1].id], next, room)
            pages.put(read.first); room -= read.second; next++
        }
        return answer("title" to note.title, "version" to version, "page_count" to note.pages.size, "pages" to pages, "next_page" to next.takeIf { it <= last })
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
        val asked = note(with); val note = if (with.optString("version_id").isEmpty()) asked else version(asked, with).second.notebook
        val number = page(note, with, "page", 1); val page = note.pages[number - 1]
        val whole = PagePictures.bounds(page, note.pageRatio)
        fun edge(name: String, fallback: Double) = with.optDouble(name, fallback).takeIf { it in 0.0..1.0 }?.toFloat() ?: throw ToolProblem("$name must be from 0 to 1.")
        val left = edge("left", 0.0); val top = edge("top", 0.0); val right = edge("right", 1.0); val bottom = edge("bottom", 1.0)
        if (right - left < .02f || bottom - top < .02f) throw ToolProblem("The part of the page is too small.")
        val box = Rect(whole.left + whole.width * left, whole.top + whole.height * top, whole.left + whole.width * right, whole.top + whole.height * bottom)
        val picture = withContext(Dispatchers.Default) { drawJpeg(note, page, box, VIEW_PIXELS / maxOf(box.width, box.height), PagePictures(), 85) }
        return json("content" to jsonList(listOf(json("type" to "text", "text" to "“${note.title}”, page $number of ${note.pages.size}"),
            json("type" to "image", "data" to Base64.getEncoder().encodeToString(picture.bytes), "mimeType" to "image/jpeg"))), "isError" to false)
    }

    private suspend fun listVersions(with: JObject): JObject {
        val note = note(with)
        if (library().mirrored == null) throw ToolProblem("Earlier versions are kept only of notes that come from a connected tablet.")
        val versions = withContext(Dispatchers.IO) { state.versions(note) }
        return answer("title" to note.title, "versions" to jsonList(versions.map { json("id" to it.at.toString(), "title" to it.title, "edited" to day(it.edited), "replaced" to day(it.at), "pages" to it.pages) }))
    }

    private suspend fun version(note: Notebook, with: JObject): Pair<KeptVersion, MirroredNote> = withContext(Dispatchers.IO) {
        val version = state.versions(note).firstOrNull { it.at.toString() == with.optString("version_id") }
        version?.let { state.read(it) }?.let { version to it } ?: throw ToolProblem("This version is not here, or not any more. Find one with list_versions.")
    }

    private fun books(): List<BookMarks> {
        val from = library().mirrored ?: throw ToolProblem("Books are known only when the notes come from a tablet, not from a file.")
        return from.books ?: throw ToolProblem("The tablet has not said which books it has. It needs a newer version of Folio and to be connected to this computer.")
    }

    private fun listBooks(with: JObject): JObject {
        val query = with.optString("query"); val found = books().filter { query.isBlank() || matchesAll(query, listOf(it.title, it.author)) }
        val from = with.optInt("offset").coerceAtLeast(0); val limit = with.optInt("limit", 50).coerceIn(1, 100)
        onRead(library().name)
        return answer("total" to found.size, "offset" to from, "books" to jsonList(found.drop(from).take(limit).map { book ->
            fun count(kind: String) = book.marks.count { it.kind == kind }.takeIf { it > 0 }
            json("id" to book.id, "title" to book.title, "author" to book.author.ifBlank { null }, "format" to book.format, "pages" to book.pages.takeIf { it > 0 }, "highlights" to count("highlight"), "underlines" to count("underline"),
                "notes" to count("note"), "bookmarks" to count("bookmark"), "pages_written_on" to book.ink.size.takeIf { it > 0 })
        }))
    }

    private fun readBookMarks(with: JObject): JObject {
        val book = books().firstOrNull { it.id == with.optString("book_id") } ?: throw ToolProblem("There is no book with this id. Find it with list_books.")
        onRead(book.title)
        val kind = with.optString("kind"); val found = book.marks.filter { kind.isEmpty() || it.kind == kind }
        val from = with.optInt("offset").coerceAtLeast(0); val limit = with.optInt("limit", 100).coerceIn(1, 200)
        var room = MAX_TEXT; val marks = JArray()
        for (mark in found.drop(from).take(limit)) {
            if (room <= 0) break
            room -= mark.quote.length + mark.note.length
            marks.put(json("kind" to mark.kind, "page" to mark.page.takeIf { it > 0 }, "chapter" to mark.chapter.ifBlank { null }, "position" to mark.position.takeIf { it > 0 }, "date" to day(mark.at),
                (if (mark.kind == "bookmark") "name" else "quote") to mark.quote.ifBlank { null }, "note" to mark.note.ifBlank { null }, "cut_off" to true.takeIf { mark.cut }))
        }
        val next = from + marks.length
        return answer("title" to book.title, "author" to book.author.ifBlank { null }, "total" to found.size, "marks" to marks, "next_offset" to next.takeIf { it < found.size },
            "written_on_pages" to book.ink.takeIf { it.isNotEmpty() }?.let { pages -> pageRanges(pages.map { it - 1 }) }, "more_on_the_tablet" to true.takeIf { book.more })
    }

    private suspend fun suggestAddition(with: JObject): JObject {
        val note = note(with)
        if (state.connection == null) throw ToolProblem("No tablet is connected. Ask the person to choose “Get notes from tablet” in Folio.")
        if (library().mirrored?.head?.suggestions != true) throw ToolProblem("The Folio on the tablet is too old for this. Ask the person to update it.")
        val number = page(note, with, "page", 0); val sticky = with.optString("as") == "sticky_note"
        when (Suggestion.problem(sticky, with.optString("text"))) {
            null -> Unit
            SuggestionProblem.Empty -> throw ToolProblem("The text is empty.")
            SuggestionProblem.TooLong -> throw ToolProblem("The text is longer than ${if (sticky) Suggestion.MAX_STICKY else Suggestion.MAX_TEXT} characters or ${Suggestion.MAX_LINES} lines. Nothing was asked or added.")
            SuggestionProblem.Hidden -> throw ToolProblem("The text has characters the person can't see, such as zero-width, direction, control, tag or private-use characters. Send it again with visible characters only. Nothing was asked or added.")
            SuggestionProblem.Gap -> throw ToolProblem("The text has more than ${Suggestion.MAX_BLANK_LINES} blank lines or ${Suggestion.MAX_SPACES} spaces in a row. Send it again without the gap. Nothing was asked or added.")
        }
        val suggestion = Suggestion.of(UUID.randomUUID().toString(), note.id, note.pages[number - 1].id, sticky, with.optString("text"))
            ?: throw ToolProblem("The text can't be added.")
        // Looked at on the window's thread, where the switch is turned: once it is off nothing is sent any more.
        val end = withContext(window) { if (suggesting()) state.suggest(suggestion) else SuggestionEnd.Unanswered }
        if (end != SuggestionEnd.Added && !suggesting()) throw ToolProblem("The person turned this off. Nothing was added.")
        return when (end) {
            SuggestionEnd.Added -> toolText("The person accepted it. It is on page $number of “${note.title}” now.")
            SuggestionEnd.Declined -> toolText("The person declined. Nothing was added. Do not suggest it again.")
            SuggestionEnd.Unanswered, SuggestionEnd.Asked -> toolText("The person did not answer on the tablet, or it disconnected. Read the page to see whether it was added before you suggest it again.")
            SuggestionEnd.NotNow -> throw ToolProblem("The person can't be asked now: another suggestion waits for an answer, or they are in a book or a board on the tablet, or Folio is not in front there. Nothing was added.")
            SuggestionEnd.NoMore -> throw ToolProblem("The person did not accept the last suggestions, so the tablet takes no more until it is connected again. Nothing was added.")
            SuggestionEnd.Gone -> throw ToolProblem("This note or page is not on the tablet any more. Nothing was added.")
            SuggestionEnd.NoRoom -> throw ToolProblem("The page has no room for this text, or its layers are locked or hidden. Nothing was added. A shorter text may fit.")
            SuggestionEnd.Refused -> throw ToolProblem("The tablet did not take this suggestion. Nothing was added.")
        }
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
