package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.allient.folio.FolioColors
import com.allient.folio.FolioTheme
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.app_icon
import com.allient.folio.desktop.resources.file_menu
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.kept_unreadable
import com.allient.folio.desktop.resources.not_kept
import com.allient.folio.desktop.resources.ok
import com.allient.folio.desktop.resources.open_failed
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.remove
import com.allient.folio.desktop.resources.remove_body
import com.allient.folio.desktop.resources.remove_failed
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.home.HomePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.io.File

/** What the window shows. */
internal class DesktopState(private val workspace: Workspace, private val kept: KeptLibrary, private val scope: CoroutineScope) {
    var library by mutableStateOf<OpenLibrary?>(null); private set
    var pictures by mutableStateOf(PagePictures()); private set
    var opening by mutableStateOf(false); private set
    /** A message about something that did not work, until it is read. */
    var problem by mutableStateOf<StringResource?>(null)
    /** Whether the open notes are kept, encrypted, on this computer. */
    var isKept by mutableStateOf(false); private set
    var notebook by mutableStateOf<Notebook?>(null)
    var query by mutableStateOf("")
    var folder by mutableStateOf<String?>(null)

    /** Opens [file] in place of what is open, which stays when the file can't be read, and keeps it on this computer. */
    fun open(file: File): Job = working(Res.string.open_failed) {
        show(withContext(Dispatchers.IO) { workspace.open(file) })
        isKept = false
        // The notes show even if the system refuses a place for their key.
        isKept = withContext(Dispatchers.IO) { runCatching { kept.keep(file, file.nameWithoutExtension) }.getOrDefault(false) }
        if (!isKept) problem = Res.string.not_kept
    }

    /** Shows the notes kept from last time, if any. */
    fun reopen(): Job = working(Res.string.kept_unreadable) {
        if (!withContext(Dispatchers.IO) { kept.exists }) return@working
        show(withContext(Dispatchers.IO) { workspace.open(kept) })
        isKept = true
    }

    /** Deletes the kept notes and their key, and closes what is open. */
    fun removeKept(): Job = working(Res.string.remove_failed) {
        withContext(Dispatchers.IO) { kept.remove() }
        isKept = false
        show(null)
    }

    private suspend fun show(next: OpenLibrary?) {
        val before = library
        pictures = PagePictures(); library = next; query = ""; folder = null
        notebook = next?.notebooks?.singleOrNull()
        withContext(Dispatchers.IO) { before?.close() }
    }

    private fun working(failure: StringResource, work: suspend () -> Unit): Job = scope.launch {
        if (opening) return@launch
        opening = true
        try { work() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { problem = failure }
        catch (_: OutOfMemoryError) { problem = failure }
        finally { opening = false }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopApp(state: DesktopState, preferences: HomePreferences = HomePreferences(), chooseFile: () -> Unit) {
    var over by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val drop = remember(state) { object : DragAndDropTarget {
        override fun onEntered(event: DragAndDropEvent) { over = true }
        override fun onExited(event: DragAndDropEvent) { over = false }
        override fun onEnded(event: DragAndDropEvent) { over = false }
        override fun onDrop(event: DragAndDropEvent): Boolean {
            val files = runCatching { event.awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as List<*> }.getOrNull()
            val file = files?.firstOrNull() as? File ?: return false
            state.open(file)
            return true
        }
    } }
    FolioTheme(preferences) {
        Surface(Modifier.fillMaxSize().dragAndDropTarget({ true }, drop), color = FolioColors.Background, contentColor = FolioColors.Ink) {
            val library = state.library; val note = state.notebook
            when {
                library == null -> Welcome(chooseFile)
                note != null -> NotebookViewer(note, state.pictures) { state.notebook = null }
                else -> LibraryScreen(library, state.pictures, state.query, state.folder, { state.query = it }, { state.folder = it }, chooseFile, if (state.isKept) { { removing = true } } else null) { state.notebook = it }
            }
            if (over) Box(Modifier.fillMaxSize().border(3.dp, FolioColors.Sage))
            if (state.opening) Box(Modifier.fillMaxSize().background(FolioColors.Background.copy(alpha = .7f)).testTag("opening"), Alignment.Center) { CircularProgressIndicator() }
            state.problem?.let { problem ->
                AlertDialog({ state.problem = null }, { TextButton({ state.problem = null }) { Text(stringResource(Res.string.ok)) } }, Modifier.testTag("problem"), text = { Text(stringResource(problem)) })
            }
            if (removing) AlertDialog({ removing = false },
                { TextButton({ removing = false; state.removeKept() }, Modifier.testTag("remove-confirm")) { Text(stringResource(Res.string.remove), color = FolioColors.Danger) } },
                dismissButton = { TextButton({ removing = false }) { Text(stringResource(Res.string.cancel)) } },
                title = { Text(stringResource(Res.string.remove_title)) }, text = { Text(stringResource(Res.string.remove_body)) })
        }
    }
}

fun main(args: Array<String>) {
    val workspace = Workspace()
    Runtime.getRuntime().addShutdownHook(Thread(workspace::close))
    val data = KeptLibrary.directory()
    val kept = KeptLibrary(data, KeyVault.system(data))
    val asked = MutableStateFlow(args.firstOrNull()?.let(::File))
    // A Mac hands over a double-clicked file with an event, Windows as an argument.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE))
        Desktop.getDesktop().setOpenFileHandler { event -> asked.value = event.files.firstOrNull() }
    application {
        Window(::exitApplication, rememberWindowState(size = DpSize(1180.dp, 820.dp)), title = "Folio", icon = painterResource(Res.drawable.app_icon)) {
            val scope = rememberCoroutineScope()
            val state = remember { DesktopState(workspace, kept, scope) }
            val open = stringResource(Res.string.open_file)
            fun choose() {
                val dialog = FileDialog(window, open, FileDialog.LOAD)
                dialog.setFilenameFilter { _, name -> name.endsWith(".folio", true) || name.endsWith(".knotes", true) }
                dialog.isVisible = true
                dialog.files.firstOrNull()?.let(state::open)
            }
            LaunchedEffect(Unit) {
                // A file handed over at the start wins; otherwise the notes from last time.
                if (asked.value == null) state.reopen().join()
                asked.filterNotNull().collect { file ->
                    asked.value = null // so the same file can be asked for again
                    state.open(file).join()
                    window.toFront()
                }
            }
            MenuBar { Menu(stringResource(Res.string.file_menu)) {
                val mac = System.getProperty("os.name").startsWith("Mac")
                Item(open, shortcut = KeyShortcut(Key.O, meta = mac, ctrl = !mac), onClick = ::choose)
            } }
            DesktopApp(state, chooseFile = ::choose)
        }
    }
}
