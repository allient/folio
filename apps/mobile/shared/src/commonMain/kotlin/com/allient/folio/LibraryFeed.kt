package com.allient.folio

import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * What a device shares at one moment: only notes and folders that are not in Trash. [live] is the note open on its screen.
 * [handwriting] is what the device read in the ink of each note, by page, where the person has that searched. [books] are those
 * that are not in Trash, the last opened first; null while they are not known. [suggestions]: whether it asks the person about a [Suggestion].
 */
class SharedLibrary(notes: List<Notebook>, settings: LibrarySettings, live: String?, private val handwriting: Map<String, Map<String, String>> = emptyMap(), val books: List<SharedBook>? = null, val suggestions: Boolean = false) {
    val notes = notes.filter { it.deletedAt == 0L }
    val folders = settings.activeFolders
    val live: Notebook? = live?.let(::note)
    /** The open note first, so that it shows at once. */
    internal val order by lazy { this.notes.sortedByDescending { it.updatedAt }.let { all -> listOfNotNull(this.live) + all.filter { it !== this.live } } }
    fun note(id: String) = notes.firstOrNull { it.id == id }
    internal fun handwriting(note: Notebook): Map<String, String> = handwriting[note.id].orEmpty()
}

/** One piece of news for the other device. */
class FeedNews(val kind: Int, val text: String) {
    companion object {
        /** The folders and the ids of all notes: what is not among them is gone. */
        const val HEAD = 1
        /** A note's own fields, for each page its id and the name of its content, and what its handwriting says, where that is known. */
        const val NOTE = 2
        /** Which note and page are open on the device. */
        const val LIVE = 3
        /** Everything was told. */
        const val DONE = 4
        /**
         * How a [Suggestion] of this computer ended ([SuggestionAnswer]). Folio up to 1.0.62 hangs up on news it does not know, so
         * nothing new may be told unasked: this one only goes to a computer that sent a suggestion, and other additions are fields.
         */
        const val SUGGESTION = 5
    }
}

/**
 * Tells another device about the notes so that only what changed travels. A page is named after its content and a file after
 * its place and age, so the other side sees what it lacks, also after weeks, and asks for that alone ([page], [file]).
 * [stamp] gives something that changes with the file at a path, or null when it is gone. For one thread.
 */
class LibraryFeed(private val stamp: (path: String) -> String?) {
    private class Named(val page: NotebookPage, val name: String, val files: Map<String, String>)
    /** By note and page. A page is a new object after every change, so an old one keeps its name. */
    private val named = HashMap<String, HashMap<String, Named>>()
    /** The name and the place of a note's own cover picture, by note. */
    private val covers = HashMap<String, Pair<String, String>>()
    private val told = HashMap<String, Pair<Notebook, Map<String, String>>>()
    private var seen: SharedLibrary? = null
    private var head = ""; private var live = ""; private var done = false
    /** The page that was named last: usually the next one asked for. */
    private var ready: Pair<Named, ByteArray>? = null

    /** Somebody new listens, who knows nothing yet. */
    fun begin() { told.clear(); seen = null; head = ""; live = ""; done = false }

    /** What to tell next, or null when [now] is known already. */
    fun next(now: SharedLibrary): FeedNews? {
        val nextHead = if (now === seen) head else headText(now).also { seen = now }
        if (nextHead != head) {
            head = nextHead; done = false
            val ids = now.notes.mapTo(HashSet()) { it.id }
            told.keys.retainAll(ids); named.keys.retainAll(ids); covers.keys.retainAll(ids)
            return FeedNews(FeedNews.HEAD, head)
        }
        val nextLive = JsonWriter(StringBuilder()).beginObject().field("note", now.live?.id.orEmpty()).field("page", now.live?.let { it.lastViewedPageId ?: it.pages.first().id }.orEmpty()).endObject().out.toString()
        if (nextLive != live) { live = nextLive; return FeedNews(FeedNews.LIVE, live) }
        now.order.firstOrNull { note -> told[note.id].let { it == null || it.first !== note || it.second != now.handwriting(note) } }?.let { note ->
            val handwriting = now.handwriting(note)
            told[note.id] = note to handwriting; done = false; return FeedNews(FeedNews.NOTE, outline(note, handwriting))
        }
        if (!done) { done = true; return FeedNews(FeedNews.DONE, "") }
        return null
    }

    private fun headText(now: SharedLibrary): String {
        val json = JsonWriter(StringBuilder()).beginObject().name("folders").beginArray()
        now.folders.forEach { json.raw(NotebookJson.folder(it)) }
        json.endArray().name("notes").beginArray()
        now.notes.forEach { json.string(it.id) }
        json.endArray()
        // Fields an older computer passes over.
        now.books?.let { books -> json.name("books").beginArray(); books.forEach { json.beginArray().string(it.id).string(it.name).endArray() }; json.endArray() }
        if (now.suggestions) json.field("suggestions", true)
        return json.endObject().out.toString()
    }

    /** What is marked in the book [id], or null when it is not shared. */
    fun book(now: SharedLibrary, id: String): ByteArray? = now.books?.firstOrNull { it.id == id }?.text?.invoke()?.encodeToByteArray()

    private fun outline(note: Notebook, handwriting: Map<String, String>): String {
        val before = named[note.id].orEmpty()
        val now = HashMap<String, Named>()
        // Recordings and attached files are not shown elsewhere, so they stay here. An own cover picture is told by its name below.
        val json = JsonWriter(StringBuilder()).beginObject().name("note").raw(NotebookJson.metadata(note.copy(attachments = emptyList(), coverImage = ""))).name("pages").beginArray()
        note.pages.forEach { page ->
            val known = before[page.id]?.takeIf { it.page === page } ?: name(page)
            now[page.id] = known
            json.beginArray().string(page.id).string(known.name).endArray()
        }
        named[note.id] = now
        json.endArray()
        val read = note.pages.mapNotNull { page -> handwriting[page.id]?.takeIf { it.isNotBlank() }?.let { page.id to it } }
        // Beside the pages, not in them: reading a page again must not send it again. An older computer passes over it.
        if (read.isNotEmpty()) { json.name("handwriting").beginArray(); read.forEach { (id, text) -> json.beginArray().string(id).string(text).endArray() }; json.endArray() }
        val cover = note.coverImage.takeIf { !note.infiniteCanvas }?.let(::fileName)
        if (cover == null) covers -= note.id else { covers[note.id] = cover to note.coverImage; json.field("cover", cover) }
        return json.endObject().out.toString()
    }

    /** What the file at [path] is called, or null when there is none. */
    private fun fileName(path: String): String? = if (path.isBlank()) null else stamp(path)?.let { "$path\n$it".encodeUtf8().sha256().hex().take(NAME) }

    private fun name(page: NotebookPage): Named {
        val files = HashMap<String, String>()
        fun name(path: String): String = fileName(path)?.also { files[it] = path }.orEmpty()
        val bytes = NotebookJson.page(page.copy(images = page.images.map { it.copy(path = name(it.path), video = "") },
            texts = page.texts.map { text -> if (text.fontFiles.isEmpty()) text else text.copy(fontFiles = text.fontFiles.map(::name).filter { it.isNotEmpty() }) })).encodeToByteArray()
        return Named(page, pageName(bytes), files).also { ready = it to bytes }
    }

    /** The content of a page as it is [now], or null when it is not shared (any more). */
    fun page(now: SharedLibrary, note: String, id: String): ByteArray? {
        val page = now.note(note)?.pages?.firstOrNull { it.id == id } ?: return null
        if (ready?.first?.page !== page) named.getOrPut(note) { HashMap() }[id] = name(page)
        return ready!!.second.also { ready = null }
    }

    /** Where the file called [name] is, if a note that was told about shows it. */
    fun file(now: SharedLibrary, name: String): String? =
        now.notes.firstNotNullOfOrNull { note -> named[note.id]?.values?.firstNotNullOfOrNull { it.files[name] } ?: covers[note.id]?.takeIf { it.first == name }?.second }

    companion object {
        /** Length of a name: 128 bits in hexadecimal. */
        private const val NAME = 32
        private val VALID = Regex("[0-9a-f]{$NAME}")

        fun pageName(bytes: ByteArray): String = bytes.toByteString().sha256().hex().take(NAME)
        /** Whether [name] may be used as a file name: it came from another device. */
        fun isName(name: String) = VALID.matches(name)
    }
}

/** [FeedNews.HEAD] as it was received. */
class FeedHead(val text: String) {
    val folders: List<NoteFolder> = LibrarySettingsJson.read(text).folders
    private val fields = NotebookJsonReader().metadata(text)
    val notes: List<String> = fields.optArray("notes")?.let { ids -> List(ids.length) { ids.getString(it) } }.orEmpty()
    /** The books and the names of what is marked in them; null when the tablet does not tell (Folio up to 1.0.62). */
    val books: List<Pair<String, String>>? = fields.optArray("books")?.let { all -> List(all.length) { at ->
        val pair = all.get(at) as JArray
        require(LibraryFeed.isName(pair.getString(1))) { "Bad book name" }
        pair.getString(0) to pair.getString(1)
    } }
    /** Whether the tablet asks its person about a [Suggestion]. An older one must not be sent any. */
    val suggestions: Boolean = fields.optBoolean("suggestions")
}

/** [FeedNews.NOTE] as it was received: [note] has no pages yet, [pages] has their ids and names. Throws when it is not one. */
class FeedOutline(val text: String) {
    private val fields = NotebookJsonReader().metadata(text).getObject("note")
    val note: Notebook = NotebookJsonReader().readNote(fields, emptyList())
    val pages: List<Pair<String, String>> = NotebookJsonReader().metadata(text).getArray("pages").let { all -> List(all.length) { at ->
        val pair = all.get(at) as JArray
        require(LibraryFeed.isName(pair.getString(1))) { "Bad page name" }
        pair.getString(0) to pair.getString(1)
    } }
    /** The name of the picture of the person's own on the cover. An older Folio does not tell it. */
    val cover: String? = NotebookJsonReader().metadata(text).optString("cover", "").ifEmpty { null }?.also { require(LibraryFeed.isName(it)) { "Bad cover name" } }
    /** What the handwriting of a page says, by the page's id: as the tablet read it, so it can be wrong. */
    val handwriting: Map<String, String> = NotebookJsonReader().metadata(text).optArray("handwriting")?.let { all -> List(all.length) { at ->
        (all.get(at) as JArray).let { it.getString(0) to it.getString(1) }
    }.toMap() }.orEmpty()

    /** Reads a page's content; its files are looked for in the folder [media], under the names [files] gets. */
    fun page(bytes: ByteArray, media: String, files: (String) -> Unit): NotebookPage {
        val json = NotebookJsonReader().pageObject(StringCharSource(bytes.decodeToString()))
        ArchivePaths.visit(json) { name -> if (LibraryFeed.isName(name)) { files(name); "$media/$name" } else "" }
        return NotebookJsonReader().readPage(json, fields)
    }
}

/** [FeedNews.LIVE] as it was received. */
class FeedLive(text: String) {
    val note: String?; val page: String?
    init { NotebookJsonReader().metadata(text).let { note = it.optString("note", "").ifBlank { null }; page = it.optString("page", "").ifBlank { null } } }
}
