package com.allient.folio

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.allient.folio.reader.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** A single process-wide queue lets accepted writes survive an Activity finishing. */
internal object ReaderWrites {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    val mutex = Mutex()
    suspend fun <T> ordered(block: suspend () -> T): T = mutex.withLock { block() }
}
internal class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ReaderStore(application)
    var documents by mutableStateOf<List<ReaderDocument>>(emptyList()); private set
    var annotations by mutableStateOf<List<ReaderAnnotation>>(emptyList()); private set
    var current by mutableStateOf<ReaderDocument?>(null); private set
    var busy by mutableStateOf(false); private set
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null)
    var importedId by mutableStateOf<String?>(null)
    var pendingWrites by mutableIntStateOf(0); private set
    /** Set once the reader used the notebook library (study mode), so leaving knows whether to reload it. */
    var notebooksTouched = false
    /** The way back after a jump and the part of the page being read. */
    val places = ReadingPlaces()
    val search = BookSearch()
    init { refresh() }
    fun refresh() = task {
        documents = withContext(Dispatchers.IO) { ReaderWrites.ordered { store.documents() } }
        current?.id?.let { load(it) }
        loading = false
    }
    suspend fun load(id: String) {
        val pair = withContext(Dispatchers.IO) { ReaderWrites.ordered { store.document(id) to store.annotations(id) } }
        current = pair.first; annotations = pair.second
    }
    fun open(id: String) = task { loading = true; load(id); loading = false }
    fun import(uri: Uri, folderId: String? = null) = task {
        busy = true
        try {
            val document = withContext(Dispatchers.IO) { ReaderWrites.ordered { store.importDocument(uri, folderId) } }
            documents = withContext(Dispatchers.IO) { store.documents() }; importedId = document.id
        } finally { busy = false }
    }
    /** Adds a book sent from a browser to [folderId], without opening it. Not on the main thread; false when it is not a book Folio reads. */
    fun receive(file: java.io.File, folderId: String? = null): Boolean {
        val context = getApplication<Application>()
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val added = runCatching { kotlinx.coroutines.runBlocking { ReaderWrites.ordered { store.importDocument(uri, folderId) } } }.isSuccess
        viewModelScope.launch { refresh() }
        return added
    }
    fun removeDocument(id: String) = task { withContext(Dispatchers.IO) { ReaderWrites.ordered { store.deleteDocument(id) } }; refresh() }
    fun moveDocument(id: String, folderId: String?) = change(id) { it.copy(folderId = folderId) }
    fun setFavorite(id: String, favorite: Boolean) = change(id) { it.copy(favorite = favorite) }
    fun trashDocument(id: String, now: Long = System.currentTimeMillis()) = change(id) { if (it.deletedAt > 0) it else it.copy(deletedAt = now) }
    fun restoreDocument(id: String) = change(id) { it.copy(deletedAt = 0) }
    /** Deletes only books that are already in Trash. */
    fun deleteForever(ids: Collection<String>) = task {
        withContext(Dispatchers.IO) { ReaderWrites.ordered { ids.forEach { id -> if ((store.document(id)?.deletedAt ?: 0) > 0) store.deleteDocument(id) } } }
        refresh()
    }
    /** Removes expired Trash entries and unfiles books whose folder was deleted permanently. */
    fun purgeTrash(now: Long, retentionDays: Int, removedFolderIds: Set<String>) = task {
        withContext(Dispatchers.IO) { ReaderWrites.ordered {
            store.documents().forEach { doc ->
                if (LibraryTrash.expired(doc.deletedAt, now, retentionDays)) store.deleteDocument(doc.id)
                else if (doc.folderId != null && doc.folderId in removedFolderIds) store.saveDocument(doc.copy(folderId = null))
            }
        } }
        refresh()
    }
    /** Changes several books at once; [done] runs once the list shows it. */
    fun organise(ids: Set<String>, done: () -> Unit, update: (ReaderDocument) -> ReaderDocument) = task {
        withContext(Dispatchers.IO) { ReaderWrites.ordered { ids.forEach { id -> store.document(id)?.let { store.saveDocument(update(it)) } } } }
        refresh().join(); done()
    }
    private fun change(id: String, update: (ReaderDocument) -> ReaderDocument) = task {
        withContext(Dispatchers.IO) { ReaderWrites.ordered { store.document(id)?.let { store.saveDocument(update(it)) } } }
        refresh()
    }
    // Saves and removals update the list in memory instead of reading every annotation of the book back: that re-read
    // (and parse) of thousands of strokes on each stroke or page turn was the reader's costliest memory spike.
    fun save(annotation: ReaderAnnotation) {
        write(local = { list ->
            val others = list.filterNot { it.id == annotation.id }
            others.toMutableList().apply { add(others.indexOfLast { it.createdAt <= annotation.createdAt } + 1, annotation) }
        }) { store.saveAnnotation(annotation) }
    }
    fun remove(annotation: ReaderAnnotation) { write(local = { list -> list.filterNot { it.id == annotation.id } }) { store.deleteAnnotation(annotation.id) } }
    /** The vocabulary of every book, after what was changed last is written. */
    suspend fun words(): List<com.allient.folio.reader.SavedWord> = try {
        withContext(Dispatchers.IO) { ReaderWrites.ordered { store.words() } }.map { (mark, book) -> com.allient.folio.reader.SavedWord(mark.id, mark.quote, mark.meaning, book, mark.updatedAt, mark.meaningTranslated) }
    } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) { error = failure.userMessage(resources(), R.string.reader_error_operation); emptyList() }
    /** Takes words off the vocabulary, whatever book they are in. */
    fun forgetWords(ids: List<String>) { write(local = { list -> list.filterNot { it.id in ids } }) { ids.forEach(store::deleteAnnotation) } }
    fun annotate(kind: AnnotationKind, anchor: String, quote: String = "", note: String = "", color: Int = 0xFFFFD85A.toInt()): ReaderAnnotation? {
        val id = current?.id ?: return null
        return ReaderAnnotation(UUID.randomUUID().toString(), id, kind, anchor, quote, note, color, System.currentTimeMillis()).also(::save)
    }
    /** Ink erased, or a change of it taken back: one write. */
    fun replace(removed: List<ReaderAnnotation>, added: List<ReaderAnnotation>) {
        if (removed.isEmpty() && added.isEmpty()) return
        val gone = removed.mapTo(HashSet()) { it.id }
        write(local = { list ->
            list.filterTo(ArrayList()) { mark -> mark.id !in gone && added.none { it.id == mark.id } }
                .apply { for (mark in added) add(indexOfLast { it.createdAt <= mark.createdAt } + 1, mark) }
        }) { store.replaceAnnotations(removed, added) }
    }
    /** Keeps the order the person put the pages of the open PDF in. */
    fun reorder(order: com.allient.folio.reader.ReadingOrder) {
        val id = current?.id ?: return
        // The split view opens books from this list.
        documents = documents.map { if (it.id == id) it.copy(pageOrder = order.stored) else it }
        write(local = { it }) { store.document(id)?.let { store.saveDocument(it.copy(pageOrder = order.stored)) } }
    }
    fun position(anchor: String, progress: Double) {
        val id = current?.id ?: return
        write(local = { it }) { store.updatePosition(id, anchor, progress) }
    }
    /**
     * Runs [action] in write order, then refreshes the open document. The book's annotations are brought up to date by
     * [local] (the change applied to the list in memory), or, without it, read back in full.
     */
    private fun write(local: ((List<ReaderAnnotation>) -> List<ReaderAnnotation>)? = null, action: () -> Unit) {
        pendingWrites++
        val id = current?.id
        ReaderWrites.scope.launch {
            val result = runCatching { ReaderWrites.ordered { action(); (id?.let { store.document(it) }) to (if (local == null) id?.let { store.annotations(it) }.orEmpty() else null) } }
            withContext(Dispatchers.Main) {
                pendingWrites--
                result.onSuccess { (document, notes) -> if (current?.id == id) { current = document; annotations = notes ?: local?.invoke(annotations) ?: annotations } }
                    .onFailure { error = it.userMessage(resources(), R.string.reader_error_save) }
            }
        }
    }
    fun exportNotes(): String = com.allient.folio.reader.readingNotes(current?.title.orEmpty(), annotations)
    private fun task(action: suspend () -> Unit) = viewModelScope.launch {
        try { action() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.userMessage(resources(), R.string.reader_error_operation); loading = false }
        catch (failure: OutOfMemoryError) { AppAnalytics.recordError(failure, "reader-task"); error = text(R.string.reader_error_memory); loading = false }
    }
    /** UI text in the app language: the Application context alone would not follow Preferences → Language before Android 13. */
    private fun text(id: Int): String = resources().getString(id)
    private fun resources() = AppLocales.resources(getApplication())
    // The store stays open while accepted writes finish; close it at the end of the queue.
    override fun onCleared() { ReaderWrites.scope.launch { ReaderWrites.ordered { store.close() } }; super.onCleared() }
}
