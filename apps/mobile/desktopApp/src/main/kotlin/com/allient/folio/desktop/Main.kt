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
import com.allient.folio.desktop.resources.ok
import com.allient.folio.desktop.resources.open_failed
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.home.HomePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.io.File

/** What the window shows. */
internal class DesktopState(private val workspace: Workspace, private val scope: CoroutineScope) {
    var library by mutableStateOf<OpenLibrary?>(null); private set
    var pictures by mutableStateOf(PagePictures()); private set
    var opening by mutableStateOf(false); private set
    var failed by mutableStateOf(false)
    var notebook by mutableStateOf<Notebook?>(null)
    var query by mutableStateOf("")
    var folder by mutableStateOf<String?>(null)

    /** Opens [file] in place of what is open, which stays when the file can't be read. */
    fun open(file: File): Job = scope.launch {
        if (opening) return@launch
        opening = true
        try {
            val read = withContext(Dispatchers.IO) { workspace.open(file) }
            val before = library
            pictures = PagePictures(); library = read; query = ""; folder = null
            notebook = read.notebooks.singleOrNull()
            withContext(Dispatchers.IO) { before?.close() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } catch (_: OutOfMemoryError) {
            failed = true
        } finally {
            opening = false
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopApp(state: DesktopState, preferences: HomePreferences = HomePreferences(), chooseFile: () -> Unit) {
    var over by remember { mutableStateOf(false) }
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
                else -> LibraryScreen(library, state.pictures, state.query, state.folder, { state.query = it }, { state.folder = it }, chooseFile) { state.notebook = it }
            }
            if (over) Box(Modifier.fillMaxSize().border(3.dp, FolioColors.Sage))
            if (state.opening) Box(Modifier.fillMaxSize().background(FolioColors.Background.copy(alpha = .7f)).testTag("opening"), Alignment.Center) { CircularProgressIndicator() }
            if (state.failed) AlertDialog({ state.failed = false }, { TextButton({ state.failed = false }) { Text(stringResource(Res.string.ok)) } },
                Modifier.testTag("open-failed"), text = { Text(stringResource(Res.string.open_failed)) })
        }
    }
}

fun main(args: Array<String>) {
    val workspace = Workspace()
    Runtime.getRuntime().addShutdownHook(Thread(workspace::close))
    val asked = MutableStateFlow(args.firstOrNull()?.let(::File))
    // A Mac hands over a double-clicked file with an event, Windows as an argument.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE))
        Desktop.getDesktop().setOpenFileHandler { event -> asked.value = event.files.firstOrNull() }
    application {
        Window(::exitApplication, rememberWindowState(size = DpSize(1180.dp, 820.dp)), title = "Folio", icon = painterResource(Res.drawable.app_icon)) {
            val scope = rememberCoroutineScope()
            val state = remember { DesktopState(workspace, scope) }
            val open = stringResource(Res.string.open_file)
            fun choose() {
                val dialog = FileDialog(window, open, FileDialog.LOAD)
                dialog.setFilenameFilter { _, name -> name.endsWith(".folio", true) || name.endsWith(".knotes", true) }
                dialog.isVisible = true
                dialog.files.firstOrNull()?.let(state::open)
            }
            LaunchedEffect(Unit) {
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
