package com.allient.folio.desktop

import com.allient.folio.LibraryFeed
import com.allient.folio.Notebook
import com.allient.folio.SharedBook
import com.allient.folio.SharedLibrary
import com.allient.folio.Suggestion
import com.allient.folio.SuggestionAnswer
import com.allient.folio.SuggestionEnd
import com.allient.folio.FeedNews
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.link.LinkAsk
import com.allient.folio.link.LinkReply
import com.allient.folio.link.LinkServer
import com.allient.folio.link.PairedDevice
import com.allient.folio.link.TabletSide
import com.allient.folio.link.ViewReply
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The sharing side of Folio with the sample notes, over the real protocol and the shared code the tablet runs. */
internal class SampleTablet(private val directory: File, private val allow: Boolean = true, notes: List<Notebook> = SampleLibrary.notebooks) : TabletSide, AutoCloseable {
    val devices = CopyOnWriteArrayList<PairedDevice>(); @Volatile var asked = 0; val compared = CountDownLatch(1)
    /** Every page and file that went out. */
    val sent = CopyOnWriteArrayList<String>()
    val books = CopyOnWriteArrayList<String>()
    @Volatile var hold = false
    /** Runs before a question is answered. */
    @Volatile var onAsk: ((Int) -> Unit)? = null
    private var folders = listOf(NoteFolder("med", "Medicine"), NoteFolder("cardio", "Cardiology", parentId = "med"))
    @Volatile var notes = notes; private set
    @Volatile private var now = SharedLibrary(notes, LibrarySettings(folders), null)
    private val feed = LibraryFeed { path -> File(path).takeIf { it.isFile }?.run { "${length()} ${lastModified()}" } }
    val server = LinkServer(this).also { it.start() }

    /** What it read in the handwriting, by note and page. */
    @Volatile var handwriting = emptyMap<String, Map<String, String>>()
    /** What is marked in its books, as JSON by the book's id; null is a Folio that does not tell. */
    @Volatile var marks: Map<String, String>? = null
    /** Whether it says that it takes suggestions, and those it was sent. */
    @Volatile var suggestions = false
    val suggested = CopyOnWriteArrayList<Suggestion>()
    /** The ids of those the computer took back. */
    val withdrawn = CopyOnWriteArrayList<String>()
    @Volatile private var answered: SuggestionAnswer? = null
    fun end(suggestion: Suggestion, end: SuggestionEnd) { answered = SuggestionAnswer(suggestion.id, end); server.changed() }
    fun share(notes: List<Notebook> = this.notes, live: String? = now.live?.id) {
        this.notes = notes
        now = SharedLibrary(notes, LibrarySettings(folders), live, handwriting, marks?.map { (id, text) -> SharedBook(id, LibraryFeed.pageName(text.toByteArray())) { text } }, suggestions)
        server.changed()
    }
    fun edit(id: String, change: (Notebook) -> Notebook) = share(notes.map { if (it.id == id) change(it) else it })

    override val name = "My tablet"
    override fun paired() = devices.toList()
    override fun remember(device: PairedDevice) { devices += device }
    override fun blocked() = Unit
    override fun approve(name: String, code: String, gone: () -> Boolean): Boolean { asked++; compared.await(10, TimeUnit.SECONDS); return allow }
    override fun connected(computer: PairedDevice) = feed.begin()
    override fun left(computer: PairedDevice) = Unit
    override fun news() = answered?.let { answered = null; ViewReply(FeedNews.SUGGESTION, it.json().toByteArray()) } ?: feed.next(now)?.let { ViewReply(it.kind, it.text.toByteArray()) }
    override fun answer(ask: Int, body: ByteArray): ViewReply {
        while (hold) Thread.sleep(10)
        onAsk?.invoke(ask)
        val what = String(body); sent += what
        return when (ask) {
            LinkAsk.PAGE -> feed.page(now, what.substringBefore('\n'), what.substringAfter('\n'))?.let { ViewReply(LinkReply.PAGE, it) }
            LinkAsk.FILE -> feed.file(now, what)?.let(::File)?.let { ViewReply(LinkReply.FILE, it.readBytes()) }
            LinkAsk.BOOK -> feed.book(now, what)?.let { ViewReply(LinkReply.BOOK, it) }
            LinkAsk.SUGGEST -> if (suggestions) ViewReply(LinkReply.SUGGESTED, index = SuggestionEnd.Asked.ordinal).also { suggested += Suggestion.read(what)!! } else null
            LinkAsk.WITHDRAW -> { withdrawn += what; suggested.firstOrNull { it.id == what }?.let { end(it, SuggestionEnd.Unanswered) }; null }
            else -> null
        } ?: ViewReply(LinkReply.NONE)
    }
    /** What it was told about each file it took. */
    val abouts = CopyOnWriteArrayList<String>()
    override fun expectFile(about: String, size: Long) = Regex("\"name\":\"([^\"]+)\"").find(about)!!.groupValues[1].let { name -> if (name.endsWith(".exe")) null else File(directory, "books/$name").apply { parentFile.mkdirs() } }
    override fun takeFile(about: String, file: File): Int { books += "${file.name} ${file.length()}"; abouts += about; return if (file.name.startsWith("whole")) 2 else 1 }
    override fun close() { compared.countDown(); hold = false; server.close() }
}
