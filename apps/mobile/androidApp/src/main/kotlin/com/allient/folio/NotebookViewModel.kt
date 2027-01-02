package com.allient.folio

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.util.concurrent.Executors
import java.io.File
import java.util.UUID

internal enum class RecordingStatus { Idle, Starting, Recording, Pausing, Paused, Resuming, Stopping }
/** A Word or PowerPoint import waiting for the user to allow downloading fonts for [systems] (the phone lacks them). */
internal data class FontDownloadPrompt(val uri: Uri, val kind: OfficeRenderer.Kind, val systems: List<WritingSystem>, val editableText: Boolean = true, val folderId: String? = null, val landscape: Boolean? = null)

/** A protected library backup waits for its password; [wrong] after one that did not open it. */
internal data class LibraryPasswordPrompt(val uri: Uri, val wrong: Boolean = false)

/**
 * A Word or PowerPoint file waiting for the user to choose editable text or an exact picture. [landscape] is a
 * PowerPoint file's own orientation, offered as a choice; null (Word, or unreadable) offers none.
 */
internal data class OfficeImportPrompt(val uri: Uri, val kind: OfficeRenderer.Kind, val folderId: String? = null, val landscape: Boolean? = null)

internal data class EditorImportNotice(val notebookId: String, val pageId: String?, val kind: String, val previousPage: NotebookPage? = null, val token: String = UUID.randomUUID().toString(),
    /** Images placed by drag and drop, selected right away so they can be moved, resized and rotated. */
    val selectImageIds: List<String> = emptyList(),
    /** Pages an own template could not go on ([canTakeTemplate]). */
    val skippedPages: Int = 0)

/** Where a dragged image was dropped (page fractions) and the page's width/height on screen. */
internal data class ImageDrop(val x: Float, val y: Float, val pageAspect: Float)

/** Names the copy kept when an unsaved change meets another change to the same notebook. */
private fun unsavedCopyTitle(application: Application): (String) -> String =
    { title -> AppLocales.resources(application).getString(R.string.unsaved_copy_title, title) }

/** Retains notebooks across activity recreation and orders all local disk operations. */
internal class NotebookViewModel(application: Application) : AndroidViewModel(application) {
    // The library and its saving are the shared LibraryCore's; these read and write it.
    var notebooks: List<Notebook>
        get() = core.notebooks
        private set(value) { core.notebooks = value }
    var loading: Boolean
        get() = core.loading
        private set(value) { core.loading = value }
    var loadError: String?
        get() = core.loadError
        private set(value) { core.loadError = value }
    var saveError: String?
        get() = core.saveError
        private set(value) { core.saveError = value }
    var isSaving: Boolean
        get() = core.isSaving
        private set(value) { core.isSaving = value }
    var firstLaunch: Boolean
        get() = core.firstLaunch
        private set(value) { core.firstLaunch = value }
    var library: com.allient.folio.home.LibrarySettings
        get() = core.library
        private set(value) { core.library = value }

    var importing: Boolean by mutableStateOf(false)
        private set
    var importError: String? by mutableStateOf(null)
        private set
    var importedNotebookId: String? by mutableStateOf(null)
        private set
    var importedLibraryCount: Int by mutableStateOf(-1)
        private set
    var editorImportNotice: EditorImportNotice? by mutableStateOf(null)
        private set
    /** Shown as a question before importing; imports wait until [answerFontDownload]. */
    internal var fontDownloadPrompt: FontDownloadPrompt? by mutableStateOf(null)
    internal var officeImportPrompt: OfficeImportPrompt? by mutableStateOf(null)
        private set
    internal var libraryPasswordPrompt: LibraryPasswordPrompt? by mutableStateOf(null)
        private set
    var recordingStatus: RecordingStatus by mutableStateOf(RecordingStatus.Idle)
        private set
    var recordingNotebookId: String? by mutableStateOf(null)
        private set
    var audioError: String? by mutableStateOf(null)
        private set

    private val storage = NotebookStorage(application)
    /** Holds this model's unsaved changes; they outlive the model until they are saved. */
    private val writer = NotebookWriter(storage, unsavedCopyTitle(application))
    /** Messages in the app language: the Application context alone does not follow Preferences → Language before Android 13. */
    private fun resources() = AppLocales.resources(getApplication())
    private fun text(id: Int): String = resources().getString(id)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "folio-local-storage")
    }
    private val lock = Any()
    /**
     * Word and PowerPoint files ask first: [editableText] null means the user hasn't chosen editable text or an exact
     * picture yet; [allowFontDownload] null means the file hasn't been checked for fonts to download.
     */
    private data class DocumentImport(val uri: Uri, val allowFontDownload: Boolean? = null, val editableText: Boolean? = null, val folderId: String? = null, val landscape: Boolean? = null, val title: String? = null)
    private data class LibraryImport(val uri: Uri, val password: String? = null)
    private val waitingImports = java.util.ArrayDeque<DocumentImport>()
    private val waitingLibraryImports = java.util.ArrayDeque<LibraryImport>()
    private val completedImports = linkedMapOf<String, Notebook>()
    private val files = NotebookFiles(application)
    private data class EditorImportRequest(val uri: Uri, val notebookId: String, val kind: String, val pageId: String?, val layerId: String, val drop: ImageDrop? = null,
        val pdfPage: Int = 0, val allPages: Boolean = false, val link: String = "")
    private data class EditorImportResult(val request: EditorImportRequest, val pages: List<NotebookPage> = emptyList(), val attachment: NoteAttachment? = null, val id: String = UUID.randomUUID().toString())
    private data class RecordingPlacement(val notebookId: String, val pageId: String?, val layerId: String)
    private data class CompletedRecording(val placement: RecordingPlacement, val attachment: NoteAttachment)
    private val waitingEditorImports = java.util.ArrayDeque<EditorImportRequest>()
    private val completedEditorImports = linkedMapOf<String, EditorImportResult>()
    private val completedRecordings = linkedMapOf<String, CompletedRecording>()
    private var activeRecordingPlacement: RecordingPlacement? = null
    private val recorder = NotebookAudioRecorder(application, ::recordingCompleted)
    private val lectureScope = kotlinx.coroutines.MainScope()
    /** Writes recordings out as text; its result is saved with the recording. */
    internal val lecture = LectureText(application, lectureScope) { recording, text ->
        saveNotes(notebooks.map { note ->
            if (note.attachments.none { it.id == recording }) note
            else note.copy(updatedAt = System.currentTimeMillis(), attachments = note.attachments.map { if (it.id == recording) it.copy(transcript = text) else it })
        })
    }
    /** Stroke id to recording time for the recording underway; guarded by [lock]. */
    private val recordingInk = LinkedHashMap<String, Long>()

    private val core = LibraryCore(
        AndroidLibraryBackend(application, storage, writer), AndroidLibraryScheduler(main, worker), AndroidLibraryMessages(application),
        beforeSave = { updated -> noteInkWritten(updated); NoteEdits.note(getApplication(), notebooks, updated) }, onLoaded = ::startNextImport,
    )

    init { core.start() }

    fun markOpened(id: String, pageId: String? = null) = core.markOpened(id, pageId)
    fun saveNotes(updated: List<Notebook>) = core.saveNotes(updated)

    /** Brings the planets of the example of Study back, where solving its page again had hidden them. */
    internal fun mendExample(id: String) {
        val note = notebooks.firstOrNull { it.id == id && it.deletedAt == 0L } ?: return
        val mended = StudyExample.mended(note)
        if (mended !== note) saveNotes(notebooks.map { if (it.id == id) mended else it })
    }

    /** Saves [page] of another note than the one being edited, at its end when the note does not have it yet. */
    internal fun savePage(notebookId: String, page: NotebookPage) = saveNotes(notebooks.map { note ->
        if (note.id != notebookId) note
        else note.copy(updatedAt = System.currentTimeMillis(), pages = if (note.pages.any { it.id == page.id }) note.pages.map { if (it.id == page.id) page else it } else note.pages + page)
    })

    /** Puts [page] in the place of the one with its id. [undoable]: the note is open, and its editor makes this a step to undo. */
    internal fun replacePage(notebookId: String, page: NotebookPage, undoable: Boolean) = onMain {
        val before = notebooks.firstOrNull { it.id == notebookId }?.pages?.firstOrNull { it.id == page.id } ?: return@onMain
        saveNotes(notebooks.map { note -> if (note.id == notebookId) note.copy(pages = note.pages.map { if (it.id == page.id) page else it }, updatedAt = System.currentTimeMillis()) else note })
        if (undoable) editorImportNotice = EditorImportNotice(notebookId, page.id, "template", before)
    }

    /** While recording, remembers when each new stroke of that notebook was begun, so playback can follow the writing. */
    private fun noteInkWritten(updated: List<Notebook>) {
        val id = recordingNotebookId ?: return
        if (recordingStatus != RecordingStatus.Recording) return
        val before = notebooks.firstOrNull { it.id == id } ?: return
        val after = updated.firstOrNull { it.id == id } ?: return
        if (before === after) return
        val now = recorder.currentRecordingElapsedMillis()
        val old = before.pages.associateBy { it.id }
        after.pages.forEach { page ->
            val previous = old[page.id]?.takeIf { it !== page } ?: return@forEach
            val stroke = appendedStroke(previous.strokes, page.strokes) ?: return@forEach
            val begun = (now - (stroke.points.lastOrNull()?.elapsedMillis ?: 0L)).coerceAtLeast(0L)
            // Redo puts a stroke back: it keeps the time it was first written.
            synchronized(lock) { recordingInk.putIfAbsent(stroke.id, begun) }
        }
    }

    /** True once this model has saved any notebook change (the reader reports it to the library). */
    val changedNotes: Boolean get() = core.changedNotes

    /** Runs [action] on the main thread after every write queued so far has reached the database. */
    fun afterPendingWrites(action: () -> Unit) = core.afterPendingWrites(action)

    fun reload(showLoading: Boolean = true) = core.reload(showLoading)
    fun updateLibrary(settings: com.allient.folio.home.LibrarySettings) = core.updateLibrary(settings)
    /** Notebook and folder changes that belong together, such as purging Trash, share one write. */
    fun saveAll(updated: List<Notebook>, settings: com.allient.folio.home.LibrarySettings) = core.saveAll(updated, settings)

    /** Folder sync, from any thread: saves what [change] makes of the library as it is now (null: nothing). [done] says whether all of it is stored as it is shown. */
    fun changeForSync(change: (List<Notebook>, com.allient.folio.home.LibrarySettings) -> Pair<List<Notebook>, com.allient.folio.home.LibrarySettings>?, done: (Boolean) -> Unit) = onMain {
        val next = if (loading || loadError != null) null else change(notebooks, library)
        if (next == null) { done(false); return@onMain }
        saveAll(next.first, next.second)
        afterPendingWrites { done(!writer.hasUnsaved && !writer.stale) }
    }

    /** Folder sync, from any thread: the library once it is stored as it is shown, or null when it is not (a save failed, or it is being read). */
    fun storedForSync(done: (Pair<List<Notebook>, com.allient.folio.home.LibrarySettings>?) -> Unit) = onMain {
        fun stored() = if (loading || loadError != null || writer.hasUnsaved || writer.stale) null else notebooks to library
        stored()?.let(done) ?: afterPendingWrites { done(stored()) }
    }

    /** Results arriving while startup is loading are queued, rather than discarded. */
    /** [folderId] is the library folder the new notebook goes in (null: the root); [title] names it when the file has no useful name (a scan). */
    fun importDocument(uri: Uri, folderId: String? = null, title: String? = null) {
        onMain {
            waitingImports.addLast(DocumentImport(uri, folderId = folderId, title = title))
            startNextImport()
        }
    }

    fun importLibraryDocument(uri: Uri) {
        onMain {
            waitingLibraryImports.addLast(LibraryImport(uri))
            startNextImport()
        }
    }

    /** [drop] places an image at a page point (0..1, from drag and drop) at half its fitted size instead of filling the page. */
    internal fun importIntoNotebook(uri: Uri, notebookId: String, kind: String, pageId: String?, layerId: String, drop: ImageDrop? = null, link: String = "") {
        onMain {
            if (notebooks.any { it.id == notebookId && it.infiniteCanvas } && kind in listOf("pdf", "page-image")) {
                importError = text(R.string.error_canvas_no_pages)
                return@onMain
            }
            waitingEditorImports.addLast(EditorImportRequest(uri, notebookId, kind, pageId, layerId, drop, link = link))
            startNextImport()
        }
    }

    /** Your own template: an image or PDF page [pdfPage] becomes the locked background of one page, or of all of them. */
    internal fun importTemplate(uri: Uri, notebookId: String, pageId: String, pdfPage: Int, allPages: Boolean) {
        onMain {
            waitingEditorImports.addLast(EditorImportRequest(uri, notebookId, "template", pageId, TEMPLATE_LAYER, pdfPage = pdfPage, allPages = allPages))
            startNextImport()
        }
    }

    fun consumeEditorImport(token: String) { onMain { if (editorImportNotice?.token == token) editorImportNotice = null } }

    fun clearAudioError() { onMain { audioError = null } }

    fun startRecording(notebookId: String, pageId: String? = null, layerId: String = "ink") {
        onMain {
            if (loading || loadError != null || recordingStatus != RecordingStatus.Idle || notebooks.none { it.id == notebookId }) return@onMain
            audioError = null
            recordingNotebookId = notebookId
            recordingStatus = RecordingStatus.Starting
            synchronized(lock) { activeRecordingPlacement = RecordingPlacement(notebookId, pageId, layerId); recordingInk.clear() }
            recorder.start(notebookId) { result ->
                if (core.cleared) return@start
                if (result.isFailure) {
                    audioError = result.exceptionOrNull()?.userMessage(resources(), R.string.error_recording_unavailable)
                    if (recordingStatus == RecordingStatus.Starting) {
                        recordingStatus = RecordingStatus.Idle
                        recordingNotebookId = null
                        synchronized(lock) { activeRecordingPlacement = null }
                    }
                } else if (recordingStatus == RecordingStatus.Starting) recordingStatus = RecordingStatus.Recording
            }
        }
    }

    fun stopRecording(notebookId: String) {
        onMain {
            if (recordingNotebookId != notebookId || recordingStatus == RecordingStatus.Idle || recordingStatus == RecordingStatus.Stopping) return@onMain
            recordingStatus = RecordingStatus.Stopping
            recorder.stop { result ->
                if (core.cleared) return@stop
                result.exceptionOrNull()?.let { audioError = it.userMessage(resources(), R.string.error_recording_save) }
                recordingStatus = RecordingStatus.Idle
                recordingNotebookId = null
                synchronized(lock) { activeRecordingPlacement = null }
            }
        }
    }

    fun pauseRecording(notebookId: String) {
        onMain {
            if (recordingNotebookId != notebookId || recordingStatus != RecordingStatus.Recording) return@onMain
            recordingStatus = RecordingStatus.Pausing
            recorder.pause { result ->
                if (core.cleared) return@pause
                if (result.isFailure) audioError = result.exceptionOrNull()?.userMessage(resources(), R.string.error_recording_pause)
                if (recordingStatus == RecordingStatus.Pausing) {
                    recordingStatus = if (result.isSuccess) RecordingStatus.Paused else RecordingStatus.Recording
                }
            }
        }
    }

    fun resumeRecording(notebookId: String) {
        onMain {
            if (recordingNotebookId != notebookId || recordingStatus != RecordingStatus.Paused) return@onMain
            recordingStatus = RecordingStatus.Resuming
            recorder.resume { result ->
                if (core.cleared) return@resume
                if (result.isFailure) audioError = result.exceptionOrNull()?.userMessage(resources(), R.string.error_recording_resume)
                if (recordingStatus == RecordingStatus.Resuming) {
                    recordingStatus = if (result.isSuccess) RecordingStatus.Recording else RecordingStatus.Paused
                }
            }
        }
    }

    fun currentRecordingElapsedMillis(): Long = recorder.currentRecordingElapsedMillis()

    /** Called on the audio worker before its UI callback, retaining ownership through disposal. */
    private fun recordingCompleted(notebookId: String, recorded: NoteAttachment) {
        val attachment = synchronized(lock) { recorded.copy(inkTimes = recordingInk.toMap()).also { recordingInk.clear() } }
        val placement = synchronized(lock) {
            (activeRecordingPlacement?.takeIf { it.notebookId == notebookId }
                ?: RecordingPlacement(notebookId, null, "ink")).also { activeRecordingPlacement = null }
        }
        synchronized(lock) { completedRecordings[attachment.id] = CompletedRecording(placement, attachment) }
        postMain {
            val target = notebooks.firstOrNull { it.id == notebookId }
            if (target != null) saveNotes(notebooks.map { if (it.id == target.id) it.withPlacedAttachment(attachment, placement.pageId, placement.layerId, "audio") else it })
            else if (loadError == null) worker.execute { deleteOwnedFiles(listOf(attachment.path)) }
            synchronized(lock) { completedRecordings.remove(attachment.id) }
        }
    }

    private fun Notebook.withPlacedAttachment(attachment: NoteAttachment, pageId: String?, layerId: String, kind: String): Notebook {
        val page = pages.firstOrNull { it.id == pageId }
            ?: pages.firstOrNull { it.id == lastViewedPageId }
            ?: pages.firstOrNull()
        val placedPages = if (page == null) pages else pages.map { current ->
            if (current.id != page.id) current else {
                val selectedLayer = current.layers.firstOrNull { it.id == layerId && it.visible && !it.locked }
                    ?: current.layers.firstOrNull { it.visible && !it.locked }
                if (selectedLayer == null) current else current.copy(texts = current.texts + InkText(
                    text = attachment.name,
                    x = .15f,
                    y = (.15f + current.texts.size * .08f).coerceAtMost(.85f),
                    layerId = selectedLayer.id,
                    kind = kind,
                    target = attachment.id,
                ))
            }
        }
        return copy(attachments = attachments + attachment, pages = placedPages, updatedAt = System.currentTimeMillis())
    }

    fun clearImportError() { onMain { importError = null } }

    /** The answer to [fontDownloadPrompt]: true downloads the fonts, false imports without them, null cancels the import. */
    fun answerFontDownload(allow: Boolean?) {
        onMain {
            val prompt = fontDownloadPrompt ?: return@onMain
            fontDownloadPrompt = null
            if (allow != null) waitingImports.addFirst(DocumentImport(prompt.uri, allow, prompt.editableText, prompt.folderId, prompt.landscape))
            startNextImport()
        }
    }

    /** The answer to [officeImportPrompt]: true imports editable text over the design, false exact pictures, null cancels. [landscape]: the chosen slide orientation. */
    fun answerOfficeImport(editableText: Boolean?, landscape: Boolean? = null) {
        onMain {
            val prompt = officeImportPrompt ?: return@onMain
            officeImportPrompt = null
            if (editableText != null) waitingImports.addFirst(DocumentImport(prompt.uri, editableText = editableText, folderId = prompt.folderId, landscape = landscape))
            startNextImport()
        }
    }

    /** A backup of the whole library opened from another app, waiting for the person's word ([answerBackupOffer]). */
    internal var backupOffer: Uri? by mutableStateOf(null)
        private set

    /**
     * A Folio file opened from another app (a tap in a file manager). A note comes in at once, as with + → Import; a backup of
     * the whole library brings copies of every note, so it is asked first.
     */
    fun openArchive(uri: Uri) {
        worker.execute {
            val library = files.backupArchiveType(uri) == "library"
            postMain { if (library) backupOffer = uri else importDocument(uri) }
        }
    }

    fun answerBackupOffer(restore: Boolean) {
        onMain {
            val uri = backupOffer ?: return@onMain
            backupOffer = null
            if (restore) importLibraryDocument(uri)
        }
    }

    /** The password for [libraryPasswordPrompt]'s backup; null leaves it closed. */
    fun answerLibraryPassword(password: String?) {
        onMain {
            val prompt = libraryPasswordPrompt ?: return@onMain
            libraryPasswordPrompt = null
            if (password != null) waitingLibraryImports.addFirst(LibraryImport(prompt.uri, password))
            startNextImport()
        }
    }

    fun consumeImportedNotebook(id: String) {
        onMain { if (importedNotebookId == id) importedNotebookId = null }
    }

    fun consumeImportedLibraryCount() { onMain { importedLibraryCount = -1 } }

    private fun startNextImport() {
        if (loading || importing || fontDownloadPrompt != null || officeImportPrompt != null || libraryPasswordPrompt != null || (waitingImports.isEmpty() && waitingEditorImports.isEmpty() && waitingLibraryImports.isEmpty())) return
        if (loadError != null) {
            waitingImports.clear()
            waitingLibraryImports.clear()
            waitingEditorImports.clear()
            importError = text(R.string.error_import_load_blocked)
            return
        }
        if (waitingEditorImports.isNotEmpty()) {
            startEditorImport(waitingEditorImports.removeFirst())
            return
        }
        if (waitingLibraryImports.isNotEmpty()) {
            val request = waitingLibraryImports.removeFirst()
            importing = true
            importError = null
            worker.execute {
                try {
                    val imported = files.importLibraryBackup(request.uri, request.password)
                    postMain {
                        library = library.copy(
                            folders = library.folders + imported.settings.folders,
                            downloaded = library.downloaded + imported.settings.downloaded,
                        )
                        saveNotes(CalendarNotes.join(imported.notebooks, notebooks))
                        importedLibraryCount = imported.notebooks.size
                        importing = false
                        startNextImport()
                    }
                } catch (_: SealedBackup.WrongPassword) {
                    postMain { importing = false; libraryPasswordPrompt = LibraryPasswordPrompt(request.uri, wrong = request.password != null) }
                } catch (error: Exception) {
                    postMain {
                        importError = error.userMessage(resources(), R.string.error_library_restore)
                        importing = false
                        startNextImport()
                    }
                }
            }
            return
        }
        val request = waitingImports.removeFirst()
        importing = true
        importError = null
        worker.execute {
            try {
                val source = importSource(request.uri)
                if (request.editableText == null && source.officeKind != null) {
                    val landscape = if (source.officeKind == OfficeRenderer.Kind.Pptx) files.pptxIsLandscape(request.uri) else null
                    postMain {
                        importing = false
                        officeImportPrompt = OfficeImportPrompt(request.uri, source.officeKind, request.folderId, landscape)
                    }
                    return@execute
                }
                if (request.allowFontDownload == null && source.officeKind != null) {
                    val needed = fontDownloadsNeeded(request.uri)
                    if (needed.isNotEmpty()) {
                        postMain {
                            importing = false
                            fontDownloadPrompt = FontDownloadPrompt(request.uri, source.officeKind, needed.toList(), request.editableText != false, request.folderId, request.landscape)
                        }
                        return@execute
                    }
                }
                val imported = readImportedNotebook(request.uri, source, request.allowFontDownload == true, request.editableText != false, request.landscape).copy(folderId = null, openedAt = System.currentTimeMillis())
                    .let { note -> request.title?.let { note.copy(title = it) } ?: note }
                addImported(imported, request.folderId) {
                    importedNotebookId = imported.id
                    importing = false
                    startNextImport()
                }
            } catch (error: Exception) {
                postMain {
                    importError = error.userMessage(resources(), R.string.error_import_document)
                    importing = false
                    startNextImport()
                }
            }
        }
    }

    /** Puts a notebook just read from a file in the library, on the main thread, and runs [then]. On the worker. */
    private fun addImported(imported: Notebook, folderId: String?, then: () -> Unit = {}) {
        synchronized(lock) { completedImports[imported.id] = imported }
        postMain {
            // Merge against the current state after disk work, including edits made meanwhile.
            // The folder may have been deleted while the file was read: then the notebook goes to the root.
            val folder = folderId?.takeIf { id -> library.activeFolders.any { it.id == id } }
            saveNotes(CalendarNotes.join(listOf(imported.copy(folderId = folder)), notebooks))
            synchronized(lock) { completedImports.remove(imported.id) }
            then()
        }
    }

    /**
     * Adds a file sent from a browser as a notebook in [folderId], without opening it or asking anything on this screen: a Word or
     * PowerPoint file keeps its orientation and uses only the fonts of the device. Not on the main thread; waits for the import.
     */
    fun receive(file: File, editableText: Boolean, folderId: String?): ReceivedFile {
        if (loading || loadError != null) return ReceivedFile.Refused
        val uri = Uri.fromFile(file)
        val answer = java.util.concurrent.CompletableFuture<ReceivedFile>()
        worker.execute {
            answer.complete(try {
                val source = importSource(uri)
                if (source.extension in FOLIO_ARCHIVES && files.backupArchiveType(uri) == "library") ReceivedFile.WholeLibrary
                else {
                    addImported(readImportedNotebook(uri, source, allowFontDownload = false, editableText = editableText).copy(folderId = null, openedAt = System.currentTimeMillis()), folderId)
                    ReceivedFile.Added
                }
            } catch (error: Exception) { AppAnalytics.recordFailure(error, "browser_import"); ReceivedFile.Refused }
            catch (error: OutOfMemoryError) { AppAnalytics.recordFailure(error, "browser_import"); ReceivedFile.Refused })
        }
        return answer.get()
    }

    private fun startEditorImport(request: EditorImportRequest) {
        importing = true
        importError = null
        // Pages added to a notebook take its page shape.
        val pageAspect = notebooks.firstOrNull { it.id == request.notebookId }?.widePageAspect ?: 0f
        worker.execute {
            try {
                val result = when (request.kind) {
                    "image" -> EditorImportResult(request, pages = files.importImages(request.uri))
                    "video" -> EditorImportResult(request, pages = if (request.link.isEmpty()) files.importVideo(request.uri) else files.importVideoLink(request.uri, request.link))
                    "page-image" -> EditorImportResult(request, pages = files.importImages(request.uri, pageAspect))
                    "pdf" -> EditorImportResult(request, pages = files.importPdfPages(request.uri, pageAspect))
                    "template" -> EditorImportResult(request, pages = listOf(NotebookPage(images = listOf(files.importTemplate(request.uri, pageAspect, request.pdfPage)))))
                    else -> EditorImportResult(request, attachment = files.copyAttachment(request.uri))
                }
                synchronized(lock) { completedEditorImports[result.id] = result }
                postMain {
                    try {
                        val previousPage = if (request.kind == "image" || request.kind == "video" || (request.kind == "template" && !request.allPages)) notebooks.firstOrNull { it.id == request.notebookId }?.pages?.firstOrNull { it.id == request.pageId } else null
                        val skipped = if (request.kind != "template") 0 else notebooks.firstOrNull { it.id == request.notebookId }?.pages
                            ?.count { (request.allPages || it.id == request.pageId) && !it.canTakeTemplate() } ?: 0
                        val merged = mergeEditorImport(notebooks, result)
                        if (merged == null) throw UserInputException(R.string.error_import_destination_missing, "The destination notebook or page no longer exists.")
                        saveNotes(merged)
                        editorImportNotice = EditorImportNotice(request.notebookId, if (request.kind == "pdf" || request.kind == "page-image") result.pages.firstOrNull()?.id else request.pageId, request.kind, previousPage,
                            selectImageIds = if (request.drop != null) result.pages.flatMap { it.images }.map { it.id } else emptyList(), skippedPages = skipped)
                    } catch (error: Exception) {
                        importError = error.userMessage(resources(), R.string.error_insert_file)
                        worker.execute { deleteImportedResult(result) }
                    } finally {
                        synchronized(lock) { completedEditorImports.remove(result.id) }
                        importing = false
                        startNextImport()
                    }
                }
            } catch (error: Exception) {
                postMain {
                    importError = error.userMessage(resources(), R.string.error_import_file)
                    importing = false
                    startNextImport()
                }
            }
        }
    }

    private fun mergeEditorImport(notes: List<Notebook>, result: EditorImportResult): List<Notebook>? {
        val request = result.request
        val target = notes.firstOrNull { it.id == request.notebookId } ?: return null
        val updated = when (request.kind) {
            "image", "video" -> {
                val page = target.pages.firstOrNull { it.id == request.pageId } ?: return null
                val layer = page.layers.firstOrNull { it.id == request.layerId && it.visible && !it.locked }
                    ?: page.layers.firstOrNull { it.visible && !it.locked }
                if (layer == null) throw UserInputException(R.string.error_import_layer, "Choose a visible, unlocked layer before inserting an image.")
                val placed = result.pages.flatMap { it.images }.map { image ->
                    val drop = request.drop ?: return@map image.copy(layerId = layer.id)
                    // importImages fitted the image to a 1200×1920 page; recover its pixel ratio and size it for the page on screen.
                    val imageRatio = image.width * 1200f / (image.height * 1920f)
                    var w = 0.5f; var h = w * drop.pageAspect / imageRatio
                    if (h > 0.6f) { h = 0.6f; w = h * imageRatio / drop.pageAspect }
                    image.copy(layerId = layer.id, width = w, height = h,
                        x = (drop.x - w / 2f).coerceIn(0f, (1f - w).coerceAtLeast(0f)), y = (drop.y - h / 2f).coerceIn(0f, (1f - h).coerceAtLeast(0f)))
                }
                val changed = page.copy(images = page.images + placed)
                target.copy(pages = target.pages.map { if (it.id == page.id) changed else it })
            }
            "pdf" -> target.copy(pages = target.pages + result.pages, lastViewedPageId = result.pages.firstOrNull()?.id ?: target.lastViewedPageId)
            "page-image" -> target.copy(pages = target.pages + result.pages.map { source ->
                source.copy(template = "blank", strokes = emptyList(), texts = emptyList(), images = source.images.map { it.copy(layerId = "ink") }, layers = listOf(InkLayer(id = "ink", name = "Layer 1")))
            }, lastViewedPageId = result.pages.firstOrNull()?.id ?: target.lastViewedPageId)
            "template" -> {
                val picture = result.pages.single().images.single()
                val chosen = target.pages.filter { request.allPages || it.id == request.pageId }
                if (chosen.isEmpty()) return null
                if (chosen.none { it.canTakeTemplate() }) throw UserInputException(R.string.error_template_page, "A template cannot go on this page.")
                target.copy(pages = target.pages.map { if (request.allPages || it.id == request.pageId) it.withTemplatePicture(picture) else it })
            }
            "link-file", "attachment" -> target.withPlacedAttachment(checkNotNull(result.attachment), request.pageId, request.layerId, "link-file")
            else -> target.copy(attachments = target.attachments + checkNotNull(result.attachment))
        }.copy(updatedAt = System.currentTimeMillis())
        return notes.map { if (it.id == target.id) updated else it }
    }

    private fun deleteImportedResult(result: EditorImportResult) = deleteOwnedFiles(result.pages.flatMap { it.images }.flatMap { listOf(it.path, it.video) }.filter { it.isNotEmpty() } + listOfNotNull(result.attachment?.path))

    private fun deleteOwnedFiles(paths: List<String>) {
        val media = File(getApplication<Application>().filesDir, "media").canonicalPath + File.separator
        paths.distinct().forEach { path ->
            runCatching { File(path).takeIf { it.canonicalPath.startsWith(media) }?.delete() }
        }
    }

    private class ImportSource(val title: String, val mime: String, val extension: String) {
        val officeKind: OfficeRenderer.Kind? = when {
            mime == OfficeRenderer.Kind.Docx.mimeType || extension == "docx" -> OfficeRenderer.Kind.Docx
            mime == OfficeRenderer.Kind.Pptx.mimeType || extension == "pptx" -> OfficeRenderer.Kind.Pptx
            else -> null
        }
    }

    private fun importSource(uri: Uri): ImportSource {
        val application = getApplication<Application>()
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: AppLocales.resources(application).getString(R.string.default_imported_notebook)
        runCatching {
            application.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) name = cursor.getString(column) ?: name
            }
        }
        val mime = runCatching { application.contentResolver.getType(uri) }.getOrNull().orEmpty()
        val title = name.substringBeforeLast('.', name).ifBlank { AppLocales.resources(application).getString(R.string.default_imported_notebook) }
        return ImportSource(title, mime, name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT))
    }

    /**
     * Writing systems in a Word or PowerPoint file that need a downloaded font. Runs on the worker; a file that can't be
     * copied or read asks nothing (the import itself then reports the problem).
     */
    private fun fontDownloadsNeeded(uri: Uri): Set<WritingSystem> {
        val application = getApplication<Application>()
        val local = File(application.cacheDir, "font-check-${UUID.randomUUID()}")
        return try {
            val input = application.contentResolver.openInputStream(uri) ?: return emptySet()
            val complete = input.use { source ->
                local.outputStream().use { target ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (total <= ReaderStore.MAX_DOCUMENT_BYTES) {
                        val read = source.read(buffer)
                        if (read < 0) return@use true
                        target.write(buffer, 0, read)
                        total += read
                    }
                    false
                }
            }
            if (complete) OfficeFonts(application).downloadsNeeded(local) else emptySet()
        } catch (error: Exception) {
            android.util.Log.w("NotebookViewModel", "Could not check the document's fonts", error)
            emptySet()
        } finally { local.delete() }
    }

    private fun readImportedNotebook(uri: Uri, source: ImportSource, allowFontDownload: Boolean, editableText: Boolean = true, landscape: Boolean? = null): Notebook {
        val title = source.title
        val mime = source.mime
        val extension = source.extension
        return when {
            mime == "application/pdf" || extension == "pdf" -> files.importPdfPages(uri).let { Notebook(title = title, pages = it.pages, pageAspect = it.pageAspect) }
            mime == "application/epub+zip" || extension == "epub" -> files.importEpubPages(uri).let { (bookTitle, pages) -> Notebook(title = bookTitle ?: title, pages = pages) }
            source.officeKind != null -> files.importOfficePages(uri, source.officeKind, allowFontDownload, editableText, landscape).let { Notebook(title = title, pages = it.pages, pageAspect = it.pageAspect) }
            mime == AnkiImport.MIME || extension in AnkiImport.extensions -> files.importAnki(uri).let { Notebook(title = title, pages = it.pages, pageAspect = it.pageAspect) }
            mime == LEGACY_WORD_MIME || extension == "doc" -> Notebook(title = title, pages = files.importLegacyOfficePages(uri, powerPoint = false))
            mime == LEGACY_POWERPOINT_MIME || extension == "ppt" -> Notebook(title = title, pages = files.importLegacyOfficePages(uri, powerPoint = true))
            mime.startsWith("image/") || extension in listOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif") -> Notebook(title = title, pages = files.importImages(uri))
            else -> files.importBackup(uri)
        }
    }

    fun clearSaveError() = core.clearSaveError()

    private fun onMain(action: () -> Unit) = core.onMain(action)
    private fun postMain(action: () -> Unit) = core.postMain(action)

    override fun onCleared() {
        lectureScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        core.clear()
        // A completed import must survive closing the activity before its main callback runs.
        val finalNotes = notebooks
        val finalLibrary = library
        recorder.close { worker.execute {
            try {
                val completed = synchronized(lock) { completedImports.values.toList() }
                val editorResults = synchronized(lock) { completedEditorImports.values.toList() }
                val recordings = synchronized(lock) { completedRecordings.values.toList() }
                if ((completed.isNotEmpty() || editorResults.isNotEmpty() || recordings.isNotEmpty()) && loadError == null) {
                    val ids = completed.map { it.id }.toSet()
                    var merged = completed + finalNotes.filterNot { it.id in ids }
                    editorResults.forEach { result ->
                        val updated = runCatching { mergeEditorImport(merged, result) }.getOrNull()
                        if (updated != null) merged = updated else deleteImportedResult(result)
                    }
                    recordings.forEach { (placement, attachment) ->
                        if (merged.any { it.id == placement.notebookId }) merged = merged.map { if (it.id == placement.notebookId) it.withPlacedAttachment(attachment, placement.pageId, placement.layerId, "audio") else it }
                        else deleteOwnedFiles(listOf(attachment.path))
                    }
                    writer.submit(merged, finalLibrary)
                }
            } catch (error: Exception) {
                android.util.Log.e("Folio", "Could not persist a completed import while closing", error)
                AppAnalytics.recordFailure(error, "notebook-save-on-close")
            } catch (error: OutOfMemoryError) {
                // The screen is closing, so there is nowhere to show it: report it instead of ending the process.
                android.util.Log.e("Folio", "Out of memory while saving on close", error)
                AppAnalytics.recordError(error, "notebook-save-on-close")
            } finally {
                synchronized(lock) { activeRecordingPlacement = null }
                // A save that still fails stays queued for another model's next save or reload.
                writer.close()
            }
        }; worker.shutdown() }
        super.onCleared()
    }
}

/** What [LibraryCore] needs from the notebook database and the unsaved changes. */
private class AndroidLibraryBackend(private val application: Application, private val storage: NotebookStorage, private val writer: NotebookWriter) : LibraryBackend {
    private val preferences get() = application.getSharedPreferences("library-onboarding", Context.MODE_PRIVATE)
    override fun databaseExists() = storage.databaseFile.exists()
    override var onboarded: Boolean
        get() = preferences.getBoolean("initialized", false)
        set(value) { preferences.edit().putBoolean("initialized", value).commit() }
    override fun flushOthers() = NotebookWriters.flushOthers(writer).let { FlushResult(it.saved, it.failure) }
    override fun read() = storage.read()
    override val loadError get() = storage.loadError
    override fun adopt(loaded: LoadedLibrary) = writer.adopt(loaded)
    override fun submit(notebooks: List<Notebook>, library: com.allient.folio.home.LibrarySettings) = writer.submit(notebooks, library)
    override fun flush() = writer.flush()
    override val hasUnsaved get() = writer.hasUnsaved
    override val stale get() = writer.stale
    override fun libraryChanged() = LocalBackupScheduler.changed(application)
}

/** The main thread and the one storage worker of the notebook model. */
private class AndroidLibraryScheduler(private val main: Handler, private val worker: java.util.concurrent.ExecutorService) : LibraryScheduler {
    override fun onMain(action: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action) }
    override fun postMain(action: () -> Unit) { main.post(action) }
    override fun postMainDelayed(millis: Long, action: () -> Unit) { main.postDelayed(action, millis) }
    override fun worker(action: () -> Unit) = worker.execute(action)
    override fun afterWorker(action: () -> Unit) {
        try { worker.execute { main.post(action) } } catch (_: java.util.concurrent.RejectedExecutionException) { main.post(action) }
    }
}

/** Messages in the app language: the Application context alone does not follow Preferences → Language before Android 13. */
private class AndroidLibraryMessages(private val application: Application) : LibraryMessages {
    private fun resources() = AppLocales.resources(application)
    override val loading get() = resources().getString(R.string.error_notebooks_loading)
    override val notLoaded get() = resources().getString(R.string.error_notebooks_not_loaded)
    override fun save(failure: Throwable?): String? = when (failure) {
        null -> null
        is OutOfMemoryError -> resources().getString(R.string.error_save_notebooks_memory)
        else -> failure.userMessage(resources(), R.string.error_save_notebooks)
    }
    override fun firstSave(failure: Throwable) = failure.userMessage(resources(), R.string.error_save_first_notebook)
    override fun firstNotebook() = firstNote(resources().getString(R.string.default_first_notebook), dark())
    override fun firstNotebooks() = listOf(firstNotebook(), studyExample(application, resources(), dark()).also { StudyStore.get(application).keepExample(it.id) })
    private fun dark(): Boolean {
        val theme = HomePreferencesStore(application).read().theme
        val night = application.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        return theme == "dark" || (theme != "light" && night)
    }
}
