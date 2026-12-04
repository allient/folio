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
internal data class FontDownloadPrompt(val uri: Uri, val kind: OfficeRenderer.Kind, val systems: List<WritingSystem>, val editableText: Boolean = true, val folderId: String? = null)

/** A Word or PowerPoint file waiting for the user to choose editable text or an exact picture. */
internal data class OfficeImportPrompt(val uri: Uri, val kind: OfficeRenderer.Kind, val folderId: String? = null)

internal data class EditorImportNotice(val notebookId: String, val pageId: String?, val kind: String, val previousPage: NotebookPage? = null, val token: String = UUID.randomUUID().toString(),
    /** Images placed by drag and drop, selected right away so they can be moved, resized and rotated. */
    val selectImageIds: List<String> = emptyList())

/** Where a dragged image was dropped (page fractions) and the page's width/height on screen. */
internal data class ImageDrop(val x: Float, val y: Float, val pageAspect: Float)

/** Retains notebooks across activity recreation and orders all local disk operations. */
internal class NotebookViewModel(application: Application) : AndroidViewModel(application) {
    var notebooks: List<Notebook> by mutableStateOf(emptyList())
        private set
    var loading: Boolean by mutableStateOf(true)
        private set
    var loadError: String? by mutableStateOf(null)
        private set
    var saveError: String? by mutableStateOf(null)
        private set
    var isSaving: Boolean by mutableStateOf(false)
        private set
    var firstLaunch: Boolean by mutableStateOf(false)
        private set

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
    var recordingStatus: RecordingStatus by mutableStateOf(RecordingStatus.Idle)
        private set
    var recordingNotebookId: String? by mutableStateOf(null)
        private set
    var audioError: String? by mutableStateOf(null)
        private set

    var library by mutableStateOf(com.allient.folio.home.LibrarySettings())
        private set

    private val storage = NotebookStorage(application)
    /** Messages in the app language: the Application context alone does not follow Preferences → Language before Android 13. */
    private fun resources() = AppLocales.resources(getApplication())
    private fun text(id: Int): String = resources().getString(id)
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    /**
     * Word and PowerPoint files ask first: [editableText] null means the user hasn't chosen editable text or an exact
     * picture yet; [allowFontDownload] null means the file hasn't been checked for fonts to download.
     */
    private data class DocumentImport(val uri: Uri, val allowFontDownload: Boolean? = null, val editableText: Boolean? = null, val folderId: String? = null)
    private val waitingImports = java.util.ArrayDeque<DocumentImport>()
    private val waitingLibraryImports = java.util.ArrayDeque<Uri>()
    private val completedImports = linkedMapOf<String, Notebook>()
    private val files = NotebookFiles(application)
    private data class EditorImportRequest(val uri: Uri, val notebookId: String, val kind: String, val pageId: String?, val layerId: String, val drop: ImageDrop? = null)
    private data class EditorImportResult(val request: EditorImportRequest, val pages: List<NotebookPage> = emptyList(), val attachment: NoteAttachment? = null, val id: String = UUID.randomUUID().toString())
    private data class RecordingPlacement(val notebookId: String, val pageId: String?, val layerId: String)
    private data class CompletedRecording(val placement: RecordingPlacement, val attachment: NoteAttachment)
    private val waitingEditorImports = java.util.ArrayDeque<EditorImportRequest>()
    private val completedEditorImports = linkedMapOf<String, EditorImportResult>()
    private val completedRecordings = linkedMapOf<String, CompletedRecording>()
    private var activeRecordingPlacement: RecordingPlacement? = null
    private val recorder = NotebookAudioRecorder(application, ::recordingCompleted)

    private data class Snapshot(val revision: Long, val notes: List<Notebook>, val library: com.allient.folio.home.LibrarySettings)
    private var pending: Snapshot? = null
    private var draining = false
    private var revision = 0L
    @Volatile private var cleared = false

    // What the database held when this model last read or wrote it: [base] on the main thread, [written] on the worker.
    private var base = emptyList<Notebook>()
    private var baseLibrary = com.allient.folio.home.LibrarySettings()
    private var written = emptyList<Notebook>()
    private var writtenLibrary = com.allient.folio.home.LibrarySettings()
    /** A reload could not read the library while edits were unsaved: the next save reads it again first. */
    private var reloadNeeded = false
    private val modelId = UnsavedWrites.register { _: Long -> main.post { if (!cleared) reload(showLoading = false) } }

    private companion object {
        /** One thread for every model, so a reload reads only after the writes the reader's model queued before it. */
        val worker: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "folio-local-storage") }
    }

    init {
        worker.execute {
            var initial = emptyList<Notebook>()
            var initialLoadError: String? = null
            var initialSaveError: String? = null
            var created = false
            var loadedLibrary = com.allient.folio.home.LibrarySettings()
            try {
                val preferences = getApplication<Application>().getSharedPreferences("library-onboarding", Context.MODE_PRIVATE)
                // An existing database may deliberately contain no notebooks after deletion.
                val existingDatabase = storage.databaseFile.exists()
                val initialized = preferences.getBoolean("initialized", false) || existingDatabase
                initial = storage.load()
                if (storage.loadError == null) loadedLibrary = storage.loadLibrary()
                initialLoadError = storage.loadError
                if (initialLoadError == null && initial.isEmpty() && !initialized) {
                    initial = listOf(Notebook(title = AppLocales.resources(getApplication()).getString(R.string.default_first_notebook)))
                    created = true
                    try {
                        storage.save(initial, loadedLibrary)
                    } catch (error: Exception) {
                        initialSaveError = error.userMessage(resources(), R.string.error_save_first_notebook)
                    }
                }
                if (initialLoadError == null && initialSaveError == null) {
                    written = initial
                    writtenLibrary = loadedLibrary
                    preferences.edit().putBoolean("initialized", true).commit()
                }
            } catch (error: Exception) {
                // A technical detail shown under the translated explanation (main_open_failed_message).
                initialLoadError = error.message ?: error.javaClass.simpleName
            }
            val stored = written
            val storedLibrary = writtenLibrary
            val unsaved = if (initialLoadError == null) UnsavedWrites.adoptable(modelId) else emptyList()
            postMain {
                notebooks = initial
                library = loadedLibrary
                base = stored
                baseLibrary = storedLibrary
                loadError = initialLoadError
                saveError = initialSaveError
                firstLaunch = created
                loading = false
                if (unsaved.isNotEmpty()) showStored(initial, loadedLibrary, unsaved)
                startNextImport()
            }
        }
    }

    fun markOpened(id: String, pageId: String? = null) {
        val now = System.currentTimeMillis()
        saveNotes(notebooks.map { note ->
            if (note.id != id || note.deletedAt > 0) note
            else note.copy(openedAt = now, lastViewedPageId = pageId?.takeIf { target -> note.pages.any { it.id == target } || note.pins.any { it.id == target } } ?: note.lastViewedPageId)
        })
    }

    fun saveNotes(updated: List<Notebook>) {
        onMain {
            if (cleared) return@onMain
            if (loading) {
                saveError = text(R.string.error_notebooks_loading)
                return@onMain
            }
            if (loadError != null) {
                saveError = text(R.string.error_notebooks_not_loaded)
                return@onMain
            }
            // Models and nested lists are immutable snapshots from the editor.
            notebooks = updated.toList()
            changedNotes = true
            if (reloadNeeded) {
                reloadNeeded = false
                reload(showLoading = false)
                return@onMain
            }
            revision += 1
            val snapshot = Snapshot(revision, notebooks, library)
            isSaving = true
            val schedule = synchronized(lock) {
                pending = snapshot
                if (draining) false else {
                    draining = true
                    true
                }
            }
            if (schedule) worker.execute(::drainWrites)
            // Every library change goes through here, so backups learn about it in one place.
            LocalBackupScheduler.changed(getApplication())
        }
    }

    /** True once this model has saved any notebook change (the reader reports it to the library). */
    var changedNotes = false
        private set

    /** Runs [action] on the main thread after every write queued so far has reached the database. */
    fun afterPendingWrites(action: () -> Unit) {
        try { worker.execute { main.post(action) } } catch (_: java.util.concurrent.RejectedExecutionException) { main.post(action) }
    }

    /**
     * Reload changes written by the reader's separate activity-scoped notebook editor. With [showLoading] off the
     * current list stays on screen while the library is read again. Edits that are not saved yet, here or in the
     * reader's model, are kept and saved again.
     */
    fun reload(showLoading: Boolean = true): Unit {
        onMain {
            if (isSaving) {
                main.postDelayed({ reload(showLoading) }, 100)
                return@onMain
            }
            if (showLoading) loading = true
            worker.execute {
                val loaded = storage.load()
                val failure = storage.loadError
                val settings = if (failure == null) storage.loadLibrary() else writtenLibrary
                if (failure == null) { written = loaded; writtenLibrary = settings }
                val unsaved = UnsavedWrites.adoptable(modelId)
                postMain {
                    loading = false
                    if (failure == null) {
                        loadError = null
                        reloadNeeded = false
                        showStored(loaded, settings, unsaved)
                    } else if (unsaved.isEmpty() && !hasUnsavedEdits()) {
                        notebooks = loaded
                        loadError = failure
                    } else {
                        // The edits in memory are the only copy: keep showing them and read the library again on the next save.
                        unsaved.forEach { write ->
                            notebooks = mergeUnsaved(write.base, write.notebooks, notebooks, ::unsavedCopyTitle)
                            UnsavedWrites.adopted(write)
                        }
                        reloadNeeded = true
                        saveError = text(R.string.error_save_notebooks)
                    }
                }
            }
        }
    }

    private fun hasUnsavedEdits(): Boolean = library != baseLibrary || notebooks.size != base.size ||
        base.associateBy { it.id }.let { before -> notebooks.any { it !== before[it.id] } }

    private fun unsavedCopyTitle(title: String) = resources().getString(R.string.unsaved_copy_title, title)

    /** Shows what the database holds with the unsaved edits on top, and saves those again. */
    private fun showStored(stored: List<Notebook>, storedLibrary: com.allient.folio.home.LibrarySettings, unsaved: List<UnsavedWrite>) {
        var merged = stored
        var mergedLibrary = storedLibrary
        unsaved.forEach { write ->
            merged = mergeUnsaved(write.base, write.notebooks, merged, ::unsavedCopyTitle)
            if (write.library != write.baseLibrary) mergedLibrary = write.library
        }
        if (hasUnsavedEdits()) {
            merged = mergeUnsaved(base, notebooks, merged, ::unsavedCopyTitle)
            if (library != baseLibrary) mergedLibrary = library
        }
        base = stored
        baseLibrary = storedLibrary
        notebooks = merged
        library = mergedLibrary
        val kept = stored.associateBy { it.id }
        if (mergedLibrary != storedLibrary || merged.size != stored.size || merged.any { it !== kept[it.id] }) saveNotes(merged)
        else {
            UnsavedWrites.remove(modelId)
            saveError = null
        }
        // From here this model holds the adopted edits, and records them again if its own save fails.
        unsaved.forEach(UnsavedWrites::adopted)
    }

    fun updateLibrary(settings: com.allient.folio.home.LibrarySettings) {
        onMain {
            if (loading || loadError != null) return@onMain
            library = settings
            saveNotes(notebooks)
        }
    }

    /** Notebook and folder changes that belong together, such as purging Trash, share one write. */
    fun saveAll(updated: List<Notebook>, settings: com.allient.folio.home.LibrarySettings) {
        onMain {
            if (loading || loadError != null) return@onMain
            library = settings
            saveNotes(updated)
        }
    }

    /** Results arriving while startup is loading are queued, rather than discarded. */
    /** [folderId] is the library folder the new notebook goes in (null: the root). */
    fun importDocument(uri: Uri, folderId: String? = null) {
        onMain {
            waitingImports.addLast(DocumentImport(uri, folderId = folderId))
            startNextImport()
        }
    }

    fun importLibraryDocument(uri: Uri) {
        onMain {
            waitingLibraryImports.addLast(uri)
            startNextImport()
        }
    }

    /** [drop] places an image at a page point (0..1, from drag and drop) at half its fitted size instead of filling the page. */
    internal fun importIntoNotebook(uri: Uri, notebookId: String, kind: String, pageId: String?, layerId: String, drop: ImageDrop? = null) {
        onMain {
            if (notebooks.any { it.id == notebookId && it.infiniteCanvas } && kind in listOf("pdf", "page-image")) {
                importError = text(R.string.error_canvas_no_pages)
                return@onMain
            }
            waitingEditorImports.addLast(EditorImportRequest(uri, notebookId, kind, pageId, layerId, drop))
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
            synchronized(lock) { activeRecordingPlacement = RecordingPlacement(notebookId, pageId, layerId) }
            recorder.start(notebookId) { result ->
                if (cleared) return@start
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
                if (cleared) return@stop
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
                if (cleared) return@pause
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
                if (cleared) return@resume
                if (result.isFailure) audioError = result.exceptionOrNull()?.userMessage(resources(), R.string.error_recording_resume)
                if (recordingStatus == RecordingStatus.Resuming) {
                    recordingStatus = if (result.isSuccess) RecordingStatus.Recording else RecordingStatus.Paused
                }
            }
        }
    }

    fun currentRecordingElapsedMillis(): Long = recorder.currentRecordingElapsedMillis()

    /** Called on the audio worker before its UI callback, retaining ownership through disposal. */
    private fun recordingCompleted(notebookId: String, attachment: NoteAttachment) {
        val placement = synchronized(lock) {
            (activeRecordingPlacement?.takeIf { it.notebookId == notebookId }
                ?: RecordingPlacement(notebookId, null, "ink")).also { activeRecordingPlacement = null }
        }
        synchronized(lock) { completedRecordings[attachment.id] = CompletedRecording(placement, attachment) }
        postMain {
            val target = notebooks.firstOrNull { it.id == notebookId }
            if (target != null) saveNotes(notebooks.map { if (it.id == target.id) it.withPlacedAttachment(attachment, placement.pageId, placement.layerId, "audio") else it })
            else worker.execute { deleteOwnedFiles(listOf(attachment.path)) }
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
            if (allow != null) waitingImports.addFirst(DocumentImport(prompt.uri, allow, prompt.editableText, prompt.folderId))
            startNextImport()
        }
    }

    /** The answer to [officeImportPrompt]: true imports editable text over the design, false exact pictures, null cancels. */
    fun answerOfficeImport(editableText: Boolean?) {
        onMain {
            val prompt = officeImportPrompt ?: return@onMain
            officeImportPrompt = null
            if (editableText != null) waitingImports.addFirst(DocumentImport(prompt.uri, editableText = editableText, folderId = prompt.folderId))
            startNextImport()
        }
    }

    fun consumeImportedNotebook(id: String) {
        onMain { if (importedNotebookId == id) importedNotebookId = null }
    }

    fun consumeImportedLibraryCount() { onMain { importedLibraryCount = -1 } }

    private fun startNextImport() {
        if (loading || importing || fontDownloadPrompt != null || officeImportPrompt != null || (waitingImports.isEmpty() && waitingEditorImports.isEmpty() && waitingLibraryImports.isEmpty())) return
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
            val uri = waitingLibraryImports.removeFirst()
            importing = true
            importError = null
            worker.execute {
                try {
                    val imported = files.importLibraryBackup(uri)
                    postMain {
                        library = library.copy(
                            folders = library.folders + imported.settings.folders,
                            downloaded = library.downloaded + imported.settings.downloaded,
                        )
                        saveNotes(imported.notebooks + notebooks)
                        importedLibraryCount = imported.notebooks.size
                        importing = false
                        startNextImport()
                    }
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
                    postMain {
                        importing = false
                        officeImportPrompt = OfficeImportPrompt(request.uri, source.officeKind, request.folderId)
                    }
                    return@execute
                }
                if (request.allowFontDownload == null && source.officeKind != null) {
                    val needed = fontDownloadsNeeded(request.uri)
                    if (needed.isNotEmpty()) {
                        postMain {
                            importing = false
                            fontDownloadPrompt = FontDownloadPrompt(request.uri, source.officeKind, needed.toList(), request.editableText != false, request.folderId)
                        }
                        return@execute
                    }
                }
                val imported = readImportedNotebook(request.uri, source, request.allowFontDownload == true, request.editableText != false).copy(folderId = null, openedAt = System.currentTimeMillis())
                synchronized(lock) { completedImports[imported.id] = imported }
                postMain {
                    // Merge against the current state after disk work, including edits made meanwhile.
                    // The folder may have been deleted while the file was read: then the notebook goes to the root.
                    val folder = request.folderId?.takeIf { id -> library.activeFolders.any { it.id == id } }
                    saveNotes(listOf(imported.copy(folderId = folder)) + notebooks)
                    synchronized(lock) { completedImports.remove(imported.id) }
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

    private fun startEditorImport(request: EditorImportRequest) {
        importing = true
        importError = null
        // Pages added to a notebook take its page shape.
        val pageAspect = notebooks.firstOrNull { it.id == request.notebookId }?.widePageAspect ?: 0f
        worker.execute {
            try {
                val result = when (request.kind) {
                    "image" -> EditorImportResult(request, pages = files.importImages(request.uri))
                    "page-image" -> EditorImportResult(request, pages = files.importImages(request.uri, pageAspect))
                    "pdf" -> EditorImportResult(request, pages = files.importPdfPages(request.uri, pageAspect))
                    else -> EditorImportResult(request, attachment = files.copyAttachment(request.uri))
                }
                synchronized(lock) { completedEditorImports[result.id] = result }
                postMain {
                    try {
                        val previousPage = if (request.kind == "image") notebooks.firstOrNull { it.id == request.notebookId }?.pages?.firstOrNull { it.id == request.pageId } else null
                        val merged = mergeEditorImport(notebooks, result)
                        if (merged == null) throw UserInputException(R.string.error_import_destination_missing, "The destination notebook or page no longer exists.")
                        saveNotes(merged)
                        editorImportNotice = EditorImportNotice(request.notebookId, if (request.kind == "pdf" || request.kind == "page-image") result.pages.firstOrNull()?.id else request.pageId, request.kind, previousPage,
                            selectImageIds = if (request.drop != null) result.pages.flatMap { it.images }.map { it.id } else emptyList())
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
            "image" -> {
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
            "link-file", "attachment" -> target.withPlacedAttachment(checkNotNull(result.attachment), request.pageId, request.layerId, "link-file")
            else -> target.copy(attachments = target.attachments + checkNotNull(result.attachment))
        }.copy(updatedAt = System.currentTimeMillis())
        return notes.map { if (it.id == target.id) updated else it }
    }

    private fun deleteImportedResult(result: EditorImportResult) = deleteOwnedFiles(result.pages.flatMap { it.images }.map { it.path } + listOfNotNull(result.attachment?.path))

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

    private fun readImportedNotebook(uri: Uri, source: ImportSource, allowFontDownload: Boolean, editableText: Boolean = true): Notebook {
        val title = source.title
        val mime = source.mime
        val extension = source.extension
        return when {
            mime == "application/pdf" || extension == "pdf" -> files.importPdfPages(uri).let { Notebook(title = title, pages = it.pages, pageAspect = it.pageAspect) }
            mime == "application/epub+zip" || extension == "epub" -> files.importEpubPages(uri).let { (bookTitle, pages) -> Notebook(title = bookTitle ?: title, pages = pages) }
            source.officeKind != null -> files.importOfficePages(uri, source.officeKind, allowFontDownload, editableText).let { Notebook(title = title, pages = it.pages, pageAspect = it.pageAspect) }
            mime == LEGACY_WORD_MIME || extension == "doc" -> Notebook(title = title, pages = files.importLegacyOfficePages(uri, powerPoint = false))
            mime == LEGACY_POWERPOINT_MIME || extension == "ppt" -> Notebook(title = title, pages = files.importLegacyOfficePages(uri, powerPoint = true))
            mime.startsWith("image/") || extension in listOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif") -> Notebook(title = title, pages = files.importImages(uri))
            else -> files.importBackup(uri)
        }
    }

    fun clearSaveError() {
        onMain { saveError = null }
    }

    private fun drainWrites() {
        while (true) {
            val snapshot = synchronized(lock) {
                val next = pending
                pending = null
                if (next == null) draining = false
                next
            } ?: return
            val failure = try {
                storage.save(snapshot.notes, snapshot.library)
                written = snapshot.notes
                writtenLibrary = snapshot.library
                UnsavedWrites.remove(modelId)
                null
            } catch (error: Exception) {
                android.util.Log.e("Folio", "Could not save notebooks", error)
                error.userMessage(resources(), R.string.error_save_notebooks)
            } catch (error: OutOfMemoryError) {
                // An Error, not an Exception: uncaught here it ended the process. The edits stay in memory and the next save tries again.
                android.util.Log.e("Folio", "Out of memory while saving notebooks", error)
                AppAnalytics.recordError(error, "notebook-save")
                resources().getString(R.string.error_save_notebooks_memory)
            }
            if (failure != null) UnsavedWrites.put(UnsavedWrite(modelId, written, snapshot.notes, writtenLibrary, snapshot.library))
            postMain {
                if (failure == null) { base = snapshot.notes; baseLibrary = snapshot.library }
                // A completed older write must not mark newer changes as saved.
                if (revision == snapshot.revision) {
                    saveError = failure
                    isSaving = false
                }
            }
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!cleared) action()
        } else postMain(action)
    }

    private fun postMain(action: () -> Unit) {
        main.post { if (!cleared) action() }
    }

    override fun onCleared() {
        cleared = true
        UnsavedWrites.unregister(modelId)
        // A completed import must survive closing the activity before its main callback runs.
        val finalNotes = notebooks
        val finalLibrary = library
        recorder.close { worker.execute {
            var closingSave: List<Notebook>? = null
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
                    closingSave = merged
                    storage.save(merged, finalLibrary)
                    UnsavedWrites.remove(modelId)
                    closingSave = null
                } else {
                    // The last save failed. A model still open takes the edits over; without one, try once more.
                    val unsaved = UnsavedWrites.of(modelId)
                    if (unsaved != null && !UnsavedWrites.hasHost(modelId)) {
                        storage.save(unsaved.notebooks, unsaved.library)
                        UnsavedWrites.remove(modelId)
                    }
                }
            } catch (error: Exception) {
                android.util.Log.e("Folio", "Could not persist a completed import while closing", error)
            } catch (error: OutOfMemoryError) {
                // The screen is closing, so there is nowhere to show it: report it instead of ending the process.
                android.util.Log.e("Folio", "Out of memory while saving on close", error)
                AppAnalytics.recordError(error, "notebook-save-on-close")
            } finally {
                synchronized(lock) { activeRecordingPlacement = null }
                closingSave?.let { UnsavedWrites.put(UnsavedWrite(modelId, written, it, writtenLibrary, finalLibrary)) }
                storage.close()
                UnsavedWrites.close(modelId)
                if (UnsavedWrites.of(modelId) != null) UnsavedWrites.notifyHosts(modelId)
            }
        } }
        super.onCleared()
    }
}
