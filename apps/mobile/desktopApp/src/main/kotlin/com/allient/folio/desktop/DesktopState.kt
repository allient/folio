package com.allient.folio.desktop

import java.util.Locale
import com.allient.folio.AppLanguages
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.allient.folio.Notebook
import com.allient.folio.Suggestion
import com.allient.folio.SuggestionEnd
import com.allient.folio.uploadAbout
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.StringResource
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.nio.file.Path

/** A suggestion that waits for the person on the tablet. */
internal class Suggesting(val id: String) { val sent = CompletableDeferred<Boolean>(); val end = CompletableDeferred<SuggestionEnd>() }

/** The tablet this computer is connected to. */
internal class Connection(val tablet: String, val call: LinkCall) {
    /** How much of the notes is here. */
    var fraction by mutableStateOf(0f)
    /** The note and the page open on the tablet. */
    var live by mutableStateOf<Pair<String, String?>?>(null)
    internal var job: Job? = null
    /** Waits for the tablet's word on the file sent last. */
    internal var taken: CompletableDeferred<Uploaded>? = null
    internal var mirror: TabletMirror? = null
    /** The suggestion the person is being asked about on the tablet, and how it ends. */
    internal var suggested: Suggesting? = null
}

/** How a file sent to the tablet ended. The first three are the tablet's answers, in its order. */
internal enum class Uploaded { Refused, Added, WholeLibrary, NotTaken }

/** A file on its way to the tablet, to become [to] there. [result] says how it ended. */
internal class SentFile(val file: File, val to: AddAs?, private val editable: Boolean, private val folder: String?) {
    var progress by mutableStateOf(0f)
    var result by mutableStateOf<Uploaded?>(null)
    /** Its turn has not come. */
    var waits by mutableStateOf(true)
    val size by lazy { file.length() }
    val about get() = uploadAbout(sentName(file.name), if (to == AddAs.Notebook && editable) "editable" else to!!.name.lowercase(), folder)
}

/** A PDF that is being made. */
internal class PdfWork(val pages: Int) { var done by mutableStateOf(0); internal var job: Job? = null }

/** What the window shows. */
internal class DesktopState(private val workspace: Workspace, internal val kept: KeptLibrary, private val scope: CoroutineScope, private val settings: ViewSettings = ViewSettings(), assistantSocket: Path? = null, updates: (CoroutineScope) -> Updates = { Updates(settings, null, it, current = null, installer = null) }) {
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
    private var order by mutableStateOf(NoteSort.entries.firstOrNull { it.name == settings["sort"] } ?: NoteSort.Edited)
    var sort get() = order; set(value) { order = value; settings["sort"] = value.name }
    private var look by mutableStateOf(DesktopTheme.of(settings["theme"]))
    var theme get() = look; set(value) { look = value; settings["theme"] = value.id }
    private val computers = Locale.getDefault()
    private var speech by mutableStateOf(AppLanguages.choice(settings["language"].orEmpty()).also(::speak))
    /** "" for the computer's language. Texts, dates and numbers all read the JVM's default locale. */
    var language get() = speech; set(value) { speak(value); speech = value; settings["language"] = value }
    private fun speak(tag: String) = Locale.setDefault(if (tag.isEmpty()) computers else Locale.forLanguageTag(tag))
    private var rows by mutableStateOf(settings["view"] == "list")
    /** Rows instead of cards. */
    var asList get() = rows; set(value) { rows = value; settings["view"] = if (value) "list" else "grid" }
    /** Where the library is scrolled to, also while a note is open. */
    val scroll = LazyListState()
    private var closed by mutableStateOf(settings["folded"].orEmpty().split(',').filterTo(mutableSetOf()) { it.isNotEmpty() }.toSet())
    /** Folders whose subfolders the sidebar hides. */
    var folded get() = closed; private set(value) { closed = value; settings["folded"] = value.joinToString(",") }
    fun fold(id: String) { folded = if (id in folded) folded - id else folded + id }
    /** Shows [to] with everything in it. */
    fun go(to: Place) { place = to; if (to is Place.Folder) folded = folded - library?.folders?.above(to.id).orEmpty(); query = ""; kind = NoteKind.All }
    /** The person is asked what the files to upload become. */
    var choosing by mutableStateOf(false)
    private val openFolder get() = (place as? Place.Folder)?.id
    /** Where the files go that are being chosen; null for the library, in no folder. */
    var uploadTo by mutableStateOf<String?>(null); private set
    /** Asks for files for [folder]: the one that is open, unless another was meant. */
    fun chooseUploads(folder: String? = openFolder) { uploadTo = folder; choosing = true }
    /** The person asked for the search field, which has yet to take the keys. */
    var searching by mutableStateOf(false)

    /** Opens [file] in place of what is open, which stays when the file can't be read, and keeps it on this computer. */
    fun open(file: File): Job = working(Res.string.open_failed) {
        val name = file.nameWithoutExtension
        val next = withContext(Dispatchers.IO) { workspace.open(file, name) }
        letGo()
        display(next); neverSynced()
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
    /** When the notes were last the same as on the tablet; null when they are not from one. Kept, for the next time Folio opens. */
    var syncedAt by mutableStateOf(settings["synced"]?.toLongOrNull()); private set
    private fun synced() {
        // To the minute, which is what shows; the tablet is heard every few seconds.
        val now = System.currentTimeMillis().let { it - it % 60_000 }
        if (now != syncedAt) { syncedAt = now; settings["synced"] = now.toString() }
    }
    private fun neverSynced() { syncedAt = null; settings["synced"] = "" }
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
    private fun forgetWaiting() { if (connection == null) uploads.removeAll { it.result == null } }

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
        val start = library?.takeIf { it.mirrored != null && whole } ?: withContext(Dispatchers.IO) { workspace.mirror(name) }.also { display(it); neverSynced() }
        val mine = Connection(name, call)
        connection = mine; ended = false; following = true
        if (notes == null) problem = Res.string.not_kept
        fun tell(what: () -> Unit) { scope.launch { if (connection === mine) what() } }
        val listener = object : MirrorListener {
            override fun updated(library: OpenLibrary, fraction: Float) = tell { this@DesktopState.library = library; mine.fraction = fraction; if (fraction >= 1f) synced(); goLive() }
            override fun current() = tell { synced() }
            override fun live(note: String?, page: String?) = tell { mine.live = note?.let { it to page }; goLive() }
            override fun uploaded(result: Int) = tell { mine.taken?.complete(Uploaded.entries.getOrElse(result) { Uploaded.Refused }) }
            override fun suggested(id: String, end: SuggestionEnd) = tell { mine.suggested?.let { if (it.id == id && end != SuggestionEnd.Asked) it.end.complete(end) } }
            override fun completed() = tell { pictures = PagePictures() }
            override fun notKept() = tell { problem = Res.string.not_kept }
            override fun saved() { kept.dropFile(); tell { isKept = true } }
        }
        val mirror = withContext(Dispatchers.IO) { TabletMirror(call, name, start, notes, listener) }
        mine.mirror = mirror
        mine.job = scope.launch {
            withContext(Dispatchers.IO) { try { mirror.run() } catch (_: Exception) { } catch (_: OutOfMemoryError) { } finally { call.close() } }
            mine.taken?.complete(Uploaded.Refused); mine.suggested?.end?.complete(SuggestionEnd.Unanswered)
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

    val uploads = mutableStateListOf<SentFile>()
    /** What ended stays in the list while others are on their way, so that all of them count as one. */
    private fun forgetSent() { if (uploads.none { it.result == null }) uploads.clear() }
    /** Doesn't send [file], which still waits. */
    fun takeOut(file: SentFile) { if (file.waits) uploads.remove(file) }
    fun retry(file: SentFile) { if (file.result != Uploaded.Refused) return; file.progress = 0f; file.waits = true; file.result = null; if (connection != null) sendWaiting() else chooseTablet() }
    private val sending = Mutex()

    /** Sends files to the tablet, one after the other, and connects first when there is none. */
    fun send(files: List<File>, way: UploadWay = UploadWay(), folder: String? = openFolder) {
        forgetSent()
        uploads += files.map { SentFile(it, AddAs.of(it, way.to), way.editable, folder) }
        if (connection != null) sendWaiting() else chooseTablet()
    }
    /** Sends one file to the connected tablet and waits for how that ends. */
    suspend fun add(file: File, way: UploadWay, folder: String?): Uploaded {
        val sent = SentFile(file, AddAs.of(file, way.to), way.editable, folder)
        forgetSent(); uploads += sent
        sendWaiting()
        // One that is no longer waiting was given up when the connection ended.
        return snapshotFlow { sent.result ?: Uploaded.Refused.takeIf { sent !in uploads } }.filterNotNull().first()
    }
    /** Asks the person on the tablet about [suggestion] and waits for how that ends. One at a time. */
    suspend fun suggest(suggestion: Suggestion): SuggestionEnd {
        val to = connection ?: return SuggestionEnd.Unanswered
        val mirror = to.mirror ?: return SuggestionEnd.NotNow
        if (to.suggested != null) return SuggestionEnd.NotNow
        val asking = Suggesting(suggestion.id); to.suggested = asking
        return try {
            withContext(Dispatchers.IO) { mirror.suggest(suggestion) }; asking.sent.complete(true)
            // The tablet stops asking before that.
            if (connection === to) withTimeoutOrNull(SUGGESTING_MS) { asking.end.await() } ?: SuggestionEnd.Unanswered else SuggestionEnd.Unanswered
        } catch (_: IOException) { SuggestionEnd.Unanswered } finally { asking.sent.complete(false); to.suggested = null }
    }
    /** Takes back the question that shows on the tablet, if any. How it ended is still heard: the person may just have said yes. */
    fun withdrawSuggestion() {
        val to = connection ?: return; val asking = to.suggested ?: return
        scope.launch { if (asking.sent.await()) withContext(Dispatchers.IO) { try { to.mirror?.withdraw(asking.id) } catch (_: IOException) { } } }
    }

    /** Earlier versions of a note the tablet sent, the newest first; reads the disk. */
    fun versions(note: Notebook): List<KeptVersion> = kept.versions(note.id)
    /** [version] as it was, or null when it is gone; reads the disk. */
    @Synchronized fun read(version: KeptVersion): MirroredNote? = library?.versionMedia?.let { kept.keptNotes()?.read(version, it) }

    /** Files let go over the window: a Folio file is opened here, the others go to the tablet. Over a [folder] all go into it. */
    fun dropped(files: List<File>, folder: String? = null): Boolean {
        if (folder != null && files.isNotEmpty()) { send(files, folder = folder); return true }
        val ours = files.firstOrNull { it.extension.lowercase() in AddAs.Folio.kinds }
        when { files.isEmpty() -> return false; ours != null -> open(ours); else -> send(files) }
        return true
    }
    fun clearUploads() { uploads.removeAll { it.result != null } }

    private fun sendWaiting() { scope.launch {
        if (!sending.tryLock()) return@launch
        try {
            while (true) {
                val next = uploads.firstOrNull { it.result == null } ?: break
                val to = connection
                next.waits = false
                next.result = when {
                    next.to == null -> Uploaded.NotTaken
                    to == null || withContext(Dispatchers.IO) { next.file.length() !in 1..MAX_FILE_BYTES } -> Uploaded.Refused
                    else -> sendTo(to, next)
                }
            }
        } finally { sending.unlock() }
    } }

    private suspend fun sendTo(to: Connection, next: SentFile): Uploaded = try {
        val taken = CompletableDeferred<Uploaded>().also { to.taken = it }
        withContext(Dispatchers.IO) {
            next.file.inputStream().use { from -> to.call.sendFile(next.about, next.file.length(), from) { progress -> scope.launch { next.progress = progress } } }
        }
        if (connection === to) taken.await() else Uploaded.Refused
    } catch (_: IOException) { Uploaded.Refused }

    var pdf by mutableStateOf<PdfWork?>(null); private set
    /** Writes [note], or its pages [only], as a PDF to [target], which the person chose. */
    fun savePdf(note: Notebook, only: List<Int>?, target: File) {
        if (pdf != null) return
        val work = PdfWork(only?.size ?: note.pages.size); pdf = work
        work.job = scope.launch {
            try {
                withContext(Dispatchers.Default) { NotePdf.save(note, only, target, { ensureActive() }) { done -> scope.launch { work.done = done } } }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) { problem = Res.string.pdf_failed }
            catch (_: OutOfMemoryError) { problem = Res.string.pdf_failed }
            finally { pdf = null }
        }
    }
    /** The note whose pages are being ticked for a PDF. */
    var picking by mutableStateOf<String?>(null)
    fun cancelPdf() { pdf?.job?.cancel() }

    /** New versions of Folio itself. */
    val updates = updates(scope)

    /** Assistants such as Claude, which read the notes when the person allows it. */
    val assistants = Assistants(this, settings, assistantSocket, scope)
    /** The dialog about them is open. */
    var assisting by mutableStateOf(false)

    /** Shows the notes kept from last time, if any. */
    fun reopen(): Job = working(Res.string.kept_unreadable) {
        isKept = withContext(Dispatchers.IO) { kept.exists }
        if (!withContext(Dispatchers.IO) { kept.complete }) return@working
        display(withContext(Dispatchers.IO) { workspace.open(kept) })
        if (syncedAt == null && library?.mirrored != null) syncedAt = withContext(Dispatchers.IO) { kept.writtenAt }
    }

    /** Deletes the kept notes and their key, and closes what is open. */
    fun removeKept(): Job = working(Res.string.remove_failed) {
        letGo()
        withContext(Dispatchers.IO) { kept.remove() }
        isKept = false; ended = false; folded = emptySet(); neverSynced()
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
        private const val MAX_FILE_BYTES = 1024L * 1024 * 1024
        private const val SUGGESTING_MS = 150_000L
    }
}

/** How this computer introduces itself to a tablet. */
private fun computerName(): String = runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() } ?: System.getProperty("os.name")
