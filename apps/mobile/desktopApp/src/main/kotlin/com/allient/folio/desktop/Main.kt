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
import com.allient.folio.desktop.resources.link_failed
import com.allient.folio.desktop.resources.link_refused
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.not_kept
import com.allient.folio.desktop.resources.ok
import com.allient.folio.desktop.resources.open_failed
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.remove
import com.allient.folio.desktop.resources.remove_body
import com.allient.folio.desktop.resources.remove_failed
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.home.HomePreferences
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkRefusedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.net.InetAddress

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
    fun open(file: File): Job = working(Res.string.open_failed) { take(file, file.nameWithoutExtension) }

    private suspend fun take(file: File, name: String) {
        show(withContext(Dispatchers.IO) { workspace.open(file, name) })
        // The notes show even if the system refuses a place for their key.
        val saved = withContext(Dispatchers.IO) { runCatching { kept.keep(file, name) }.getOrDefault(false) }
        // An older copy may still be there, and must stay removable.
        isKept = saved || kept.exists
        if (!saved) problem = Res.string.not_kept
    }

    private val turn = Mutex()

    /** What the dialog for getting notes from a tablet shows; null while it is closed. */
    var getting by mutableStateOf<Getting?>(null); private set
    private var call: LinkCall? = null

    fun chooseTablet() { if (!opening) getting = Getting.Choosing }
    fun stopGetting() { getting = null; call?.close(); call = null }

    /** Gets the library of [tablet], shows it and keeps it. */
    fun get(tablet: FoundTablet): Job = scope.launch {
        val mine = LinkCall()
        call?.close(); call = mine; getting = Getting.Calling
        // What the call reports counts only while it is the one the person is waiting for.
        fun report(next: Getting) { scope.launch { if (call === mine) getting = next } }
        var file: File? = null
        try {
            val target = withContext(Dispatchers.IO) { workspace.incoming() }
            file = target
            val name = withContext(Dispatchers.IO) { mine.use {
                it.library(tablet.host, tablet.port, computerName(), kept.tablets(), target, { name, code -> report(Getting.Comparing(name, code)) },
                    { paired -> runCatching { kept.remember(paired) } }, { fraction -> report(Getting.Receiving(fraction)) })
            } }
            if (call !== mine) return@launch
            call = null; getting = null
            working(Res.string.open_failed) { take(target, name) }.join()
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            if (call === mine) { call = null; getting = null; problem = if (error is LinkRefusedException) Res.string.link_refused else Res.string.link_failed }
        } finally { mine.close(); file?.delete() }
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
        // One after the other: a second file waits for the first.
        turn.lock()
        opening = true
        try { work() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { problem = failure }
        catch (_: OutOfMemoryError) { problem = failure }
        finally { opening = false; turn.unlock() }
    }
}

/** How this computer introduces itself to a tablet. */
private fun computerName(): String = runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() } ?: System.getProperty("os.name")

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
                library == null -> Welcome(state::chooseTablet, chooseFile)
                note != null -> NotebookViewer(note, state.pictures) { state.notebook = null }
                else -> LibraryScreen(library, state.pictures, state.query, state.folder, { state.query = it }, { state.folder = it }, state::chooseTablet, chooseFile, if (state.isKept) { { removing = true } } else null) { state.notebook = it }
            }
            if (over) Box(Modifier.fillMaxSize().border(3.dp, FolioColors.Sage))
            if (state.opening) Box(Modifier.fillMaxSize().background(FolioColors.Background.copy(alpha = .7f)).testTag("opening"), Alignment.Center) { CircularProgressIndicator() }
            state.problem?.let { problem ->
                AlertDialog({ state.problem = null }, { TextButton({ state.problem = null }) { Text(stringResource(Res.string.ok)) } }, Modifier.testTag("problem"), text = { Text(stringResource(problem)) })
            }
            state.getting?.let { TabletDialog(it, { tablet -> state.get(tablet) }, state::stopGetting) }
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
                Item(stringResource(Res.string.link_title), onClick = state::chooseTablet)
                Item(open, shortcut = KeyShortcut(Key.O, meta = mac, ctrl = !mac), onClick = ::choose)
            } }
            DesktopApp(state, chooseFile = ::choose)
        }
    }
}
