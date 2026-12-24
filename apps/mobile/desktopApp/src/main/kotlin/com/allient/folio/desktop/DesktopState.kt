package com.allient.folio.desktop

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.Notebook
import com.allient.folio.home.above
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.kept_unreadable
import com.allient.folio.desktop.resources.link_failed
import com.allient.folio.desktop.resources.link_refused
import com.allient.folio.desktop.resources.not_kept
import com.allient.folio.desktop.resources.open_failed
import com.allient.folio.desktop.resources.pdf_failed
import com.allient.folio.desktop.resources.remove_failed
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkRefusedException
import com.allient.folio.link.PairedDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import java.io.File
import java.io.IOException
import java.net.InetAddress

/** The tablet this computer is connected to. */
internal class Connection(val tablet: String, val call: LinkCall) {
    /** How much of the notes is here. */
    var fraction by mutableStateOf(0f)
    /** The note and the page open on the tablet. */
    var live by mutableStateOf<Pair<String, String?>?>(null)
    internal var job: Job? = null
    /** Waits for the tablet's word on the book sent last. */
    internal var taken: CompletableDeferred<Boolean>? = null
}

/** A book on its way to the tablet. [taken] says how it ended. */
internal class SentBook(val file: File) {
    var progress by mutableStateOf(0f)
    var taken by mutableStateOf<Boolean?>(null)
}

/** A PDF that is being made. */
internal class PdfWork(val pages: Int) { var done by mutableStateOf(0); internal var job: Job? = null }

/** What the window shows. */
internal class DesktopState(private val workspace: Workspace, private val kept: KeptLibrary, private val scope: CoroutineScope) {
    var library by mutableStateOf<OpenLibrary?>(null); private set
    var pictures by mutableStateOf(PagePictures()); private set
    var opening by mutableStateOf(false); private set
    /** A message about something that did not work, until it is read. */
    var problem by mutableStateOf<StringResource?>(null)
    /** Whether something is kept, encrypted, on this computer. */
    var isKept by mutableStateOf(false); private set
    private var opened by mutableStateOf<String?>(null)
    /** The open note as it is now: it can change while it is read. */
    val notebook: Notebook? get() = library?.note(opened)
    var query by mutableStateOf("")
    var place by mutableStateOf<Place>(Place.Library); private set
    var kind by mutableStateOf(NoteKind.All)
    var sort by mutableStateOf(NoteSort.Edited)
    /** Rows instead of cards. */
    var asList by mutableStateOf(false)
    /** Where the library is scrolled to, also while a note is open. */
    val scroll = LazyListState()
    /** Shows [to] with everything in it. */
    /** Folders whose subfolders the sidebar hides. */
    var folded by mutableStateOf(emptySet<String>()); private set
    fun fold(id: String) { folded = if (id in folded) folded - id else folded + id }
    fun go(to: Place) { place = to; if (to is Place.Folder) folded = folded - library?.folders?.above(to.id).orEmpty(); query = ""; kind = NoteKind.All }
    /** The person asked for the search field, which has yet to take the keys. */
    var searching by mutableStateOf(false)

    /** Opens [file] in place of what is open, which stays when the file can't be read, and keeps it on this computer. */
    fun open(file: File): Job = working(Res.string.open_failed) {
        val name = file.nameWithoutExtension
        val next = withContext(Dispatchers.IO) { workspace.open(file, name) }
        letGo()
        display(next)
        // The notes show even if the system refuses a place for their key.
        val saved = withContext(Dispatchers.IO) { runCatching { kept.keep(file, name) }.getOrDefault(false) }
        // An older copy may still be there, and must stay removable.
        isKept = saved || kept.exists
        if (!saved) problem = Res.string.not_kept
    }

    private val turn = Mutex()

    /** What the dialog for reaching a tablet shows; null while it is closed. */
    var getting by mutableStateOf<Getting?>(null); private set
    /** The call that is not answered yet. */
    private var call: LinkCall? = null
    var connection by mutableStateOf<Connection?>(null); private set
    /** The tablet hung up; its notes stay. */
    var ended by mutableStateOf(false); private set
    /** Go where the tablet goes. */
    var following by mutableStateOf(false); private set

    fun chooseTablet() { if (!opening) getting = Getting.Choosing }
    fun stopGetting() { hangUp(); getting = null; call = null; forgetWaiting() }
    private fun hangUp() { (getting as? Getting.Comparing)?.same?.complete(false); call?.close() }
    /** The person says that the tablet shows this code. As there, a yes counts only once the question was there long enough to read. */
    fun sameCode(question: Getting.Comparing) {
        if (getting !== question || !question.readable) return
        question.agreed = true; question.same.complete(true)
    }
    private fun forgetWaiting() { if (connection == null) books.removeAll { it.taken == null } }

    /** Connects to [tablet] and shows its notes, which stay the same as there until one of the two hangs up. */
    fun get(tablet: FoundTablet): Job = scope.launch {
        val mine = LinkCall()
        hangUp(); call = mine; getting = Getting.Calling
        var stays = false
        try {
            val name = withContext(Dispatchers.IO) {
                val tablets = kept.tablets()
                mine.connect(tablet.host, tablet.port, computerName(), tablets, { name, code ->
                    val question = Getting.Comparing(name, code, unknown = tablets.any { it.name == name || it.name == tablet.name })
                    // What the call reports counts only while it is the one the person is waiting for.
                    scope.launch { if (call === mine) getting = question.also { it.shown() } else question.same.complete(false) }
                    question.same
                }, ::remember)
            }
            if (call !== mine) return@launch
            call = null; getting = null
            working(Res.string.link_failed) { letGo(); start(name, mine); stays = true }.join()
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            if (call === mine) { call = null; getting = null; forgetWaiting(); problem = if (error is LinkRefusedException) Res.string.link_refused else Res.string.link_failed }
        } finally { if (!stays) mine.close() }
    }

    private fun remember(tablet: PairedDevice) { runCatching { kept.remember(tablet) } }

    private suspend fun start(name: String, call: LinkCall) {
        val notes = withContext(Dispatchers.IO) { runCatching { kept.notes() }.getOrNull() }
        // What came from a tablet before is where it goes on from.
        val whole = withContext(Dispatchers.IO) { notes == null || kept.complete }
        val start = library?.takeIf { it.mirrored != null && whole } ?: withContext(Dispatchers.IO) { workspace.mirror(name) }.also { display(it) }
        val mine = Connection(name, call)
        connection = mine; ended = false; following = true
        if (notes == null) problem = Res.string.not_kept
        fun tell(what: () -> Unit) { scope.launch { if (connection === mine) what() } }
        val listener = object : MirrorListener {
            override fun updated(library: OpenLibrary, fraction: Float) = tell { this@DesktopState.library = library; mine.fraction = fraction; goLive() }
            override fun live(note: String?, page: String?) = tell { mine.live = note?.let { it to page }; goLive() }
            override fun book(taken: Boolean) = tell { mine.taken?.complete(taken) }
            override fun completed() = tell { pictures = PagePictures() }
            override fun notKept() = tell { problem = Res.string.not_kept }
            override fun saved() { kept.dropFile(); tell { isKept = true } }
        }
        mine.job = scope.launch {
            withContext(Dispatchers.IO) { try { TabletMirror(call, name, start, notes, listener).run() } catch (_: Exception) { } catch (_: OutOfMemoryError) { } finally { call.close() } }
            mine.taken?.complete(false)
            isKept = kept.exists
            if (connection === mine) { connection = null; following = false; ended = true }
        }
        sendWaiting()
    }

    /** Hangs up and waits until nothing more is written. */
    private suspend fun letGo() {
        val mine = connection ?: return
        connection = null; following = false
        withContext(Dispatchers.IO) { mine.call.close() }
        mine.job?.join()
    }
    fun disconnect(): Job = scope.launch { letGo() }

    private fun goLive() { if (following) connection?.live?.let { (note, _) -> if (library?.note(note) != null) opened = note } }
    fun follow(on: Boolean) { following = on && connection != null; goLive() }
    /** The person chose this note, or null for the library. Choosing the one on the tablet follows it. */
    fun show(note: Notebook?) { follow(note != null && note.id == connection?.live?.first); opened = note?.id }
    fun search() { show(null); searching = true }

    val books = mutableStateListOf<SentBook>()
    private val sending = Mutex()

    /** Sends PDF and EPUB files to the tablet, one after the other, and connects first when there is none. */
    fun send(files: List<File>) {
        books.removeAll { it.taken != null }
        books += files.map(::SentBook)
        if (connection != null) sendWaiting() else chooseTablet()
    }
    /** Files let go over the window: books go to the tablet, anything else is opened. */
    fun dropped(files: List<File>): Boolean {
        val books = files.filter(::isBook)
        if (books.isNotEmpty()) send(books) else open(files.firstOrNull() ?: return false)
        return true
    }
    fun clearBooks() { books.removeAll { it.taken != null } }

    private fun sendWaiting() { scope.launch {
        if (!sending.tryLock()) return@launch
        try {
            while (true) {
                val book = books.firstOrNull { it.taken == null } ?: break
                val to = connection
                book.taken = to != null && isBook(book.file) && withContext(Dispatchers.IO) { book.file.length() in 1..MAX_BOOK_BYTES } && sendTo(to, book)
            }
        } finally { sending.unlock() }
    } }

    private suspend fun sendTo(to: Connection, book: SentBook): Boolean = try {
        val taken = CompletableDeferred<Boolean>().also { to.taken = it }
        withContext(Dispatchers.IO) {
            book.file.inputStream().use { from -> to.call.sendBook(book.file.name, book.file.length(), from) { progress -> scope.launch { book.progress = progress } } }
        }
        if (connection === to) taken.await() else false
    } catch (_: IOException) { false }

    var pdf by mutableStateOf<PdfWork?>(null); private set
    /** Writes [note], or its page [only], as a PDF to [target], which the person chose. */
    fun savePdf(note: Notebook, only: Int?, target: File) {
        if (pdf != null) return
        val work = PdfWork(if (only == null) note.pages.size else 1); pdf = work
        work.job = scope.launch {
            try {
                withContext(Dispatchers.Default) { NotePdf.save(note, only, target, { ensureActive() }) { done -> scope.launch { work.done = done } } }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { problem = Res.string.pdf_failed }
            catch (_: OutOfMemoryError) { problem = Res.string.pdf_failed }
            finally { pdf = null }
        }
    }
    fun cancelPdf() { pdf?.job?.cancel() }

    /** Shows the notes kept from last time, if any. */
    fun reopen(): Job = working(Res.string.kept_unreadable) {
        isKept = withContext(Dispatchers.IO) { kept.exists }
        if (!withContext(Dispatchers.IO) { kept.complete }) return@working
        display(withContext(Dispatchers.IO) { workspace.open(kept) })
    }

    /** Deletes the kept notes and their key, and closes what is open. */
    fun removeKept(): Job = working(Res.string.remove_failed) {
        letGo()
        withContext(Dispatchers.IO) { kept.remove() }
        isKept = false; ended = false
        display(null)
    }

    private suspend fun display(next: OpenLibrary?) {
        val before = library
        pictures = PagePictures(); library = next; go(Place.Library); scroll.requestScrollToItem(0); ended = false
        opened = next?.notebooks?.singleOrNull()?.id
        withContext(Dispatchers.IO) { before?.close() }
    }

    private fun working(failure: StringResource, work: suspend () -> Unit): Job = scope.launch {
        // One after the other: a second file waits for the first.
        turn.lock()
        opening = true
        try { work() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { problem = failure }
        catch (_: OutOfMemoryError) { problem = failure }
        finally { opening = false; turn.unlock() }
    }

    companion object {
        /** What the tablet's library takes. */
        private const val MAX_BOOK_BYTES = 1024L * 1024 * 1024
        fun isBook(file: File) = file.extension.lowercase() in setOf("pdf", "epub")
    }
}

/** How this computer introduces itself to a tablet. */
private fun computerName(): String = runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() } ?: System.getProperty("os.name")
