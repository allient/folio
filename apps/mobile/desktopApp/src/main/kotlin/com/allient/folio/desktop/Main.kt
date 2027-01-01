package com.allient.folio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.allient.folio.FolioColors
import com.allient.folio.FolioTheme
import com.allient.folio.folioDark
import com.allient.folio.Notebook
import com.allient.folio.desktop.resources.Res
import com.allient.folio.desktop.resources.app_icon
import com.allient.folio.desktop.resources.assistant_title
import com.allient.folio.desktop.resources.upload
import com.allient.folio.desktop.resources.cancel
import com.allient.folio.desktop.resources.file_menu
import com.allient.folio.desktop.resources.full_screen
import com.allient.folio.desktop.resources.link_title
import com.allient.folio.desktop.resources.language
import com.allient.folio.desktop.resources.ok
import com.allient.folio.desktop.resources.open_file
import com.allient.folio.desktop.resources.pdf_notebook
import com.allient.folio.desktop.resources.remove
import com.allient.folio.desktop.resources.remove_body
import com.allient.folio.desktop.resources.remove_title
import com.allient.folio.desktop.resources.search
import com.allient.folio.desktop.resources.theme
import com.allient.folio.desktop.resources.view_menu
import com.allient.folio.desktop.resources.help_menu
import com.allient.folio.desktop.resources.update_menu
import com.allient.folio.home.HomePreferences
import com.allient.folio.toSafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FileDialog
import java.io.File
import java.net.URI

/** Choosing files, which only the window can do. */
internal interface Choose {
    fun folioFile()
    /** Files that can become [way], for the tablet. */
    fun uploads(way: UploadWay)
    /** Asks where to put the PDF of [note], or of its pages [only], and makes it. */
    fun pdf(note: Notebook, only: List<Int>?)
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopApp(state: DesktopState, preferences: HomePreferences = HomePreferences(), choose: Choose, fullScreen: Boolean = false, copy: (String) -> Boolean = ::copyText, leave: () -> Unit = {}, onFullScreen: () -> Unit = {}) = key(state.language) { // every text is read again in a new language
    var removing by remember { mutableStateOf(false) }
    val closeUpload = { state.choosing = false }
    FolioTheme(if (state.theme == DesktopTheme.System) preferences else preferences.copy(theme = state.theme.id)) {
        Surface(Modifier.fillMaxSize().takesFiles { state.dropped(it) }, color = FolioColors.Background, contentColor = FolioColors.Ink) { Box(Modifier.fillMaxSize()) {
            val library = state.library; val note = state.notebook
            when {
                library == null && state.opening -> Opening()
                library == null -> Welcome(state::chooseTablet, choose::folioFile, if (state.isKept) { { removing = true } } else null)
                note != null -> {
                    val live = state.connection?.live?.takeIf { it.first == note.id }
                    NotebookViewer(note, state.pictures, if (library.mirrored == null) null else state.connection != null, live?.let { Following(state.following, it.second, state::follow) }, { only -> choose.pdf(note, only) }, { state.picking = note.id }, fullScreen, onFullScreen) { state.show(null) }
                }
                else -> LibraryScreen(library, state, choose, if (state.isKept) { { removing = true } } else null)
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(16.dp).padding(bottom = if (library != null && note == null) UPLOAD_ROOM else 0.dp).width(320.dp), Arrangement.spacedBy(8.dp)) { PdfCard(state); UploadsCard(state) }
            if (library == null) LanguageButton(state, Modifier.align(Alignment.TopEnd).padding(12.dp))
            if (library == null) UpdateLabel(state.updates, Modifier.align(Alignment.BottomStart).padding(16.dp).width(248.dp))
            if (state.opening && library != null) Box(Modifier.fillMaxSize().background(FolioColors.Background.copy(alpha = .7f)).testTag("opening"), Alignment.Center) { CircularProgressIndicator() }
            state.problem?.let { problem ->
                AlertDialog({ state.problem = null }, { TextButton({ state.problem = null }) { Text(stringResource(Res.string.ok)) } }, Modifier.testTag("problem"), text = { Text(stringResource(problem)) })
            }
            if (state.choosing) UploadDialog(state.uploadTo?.let { state.library?.path(it)?.lastOrNull()?.name }, { way -> closeUpload(); choose.uploads(way) }, closeUpload)
            library?.note(state.picking)?.let { picked -> PagesDialog(picked, state.pictures, { pages -> state.picking = null; choose.pdf(picked, pages) }) { state.picking = null } }
            state.getting?.let { TabletDialog(it, { tablet -> state.get(tablet) }, state::sameCode, state::stopGetting) }
            if (state.assisting) AssistantDialog(state.assistants, remember { AssistantCommand.ofThisApp() }, copy) { state.assisting = false }
            if (state.updates.open) UpdateDialog(state.updates, { page -> runCatching { Desktop.getDesktop().browse(URI(page)) } }, leave)
            if (removing) AlertDialog({ removing = false },
                { TextButton({ removing = false; state.removeKept() }, Modifier.testTag("remove-confirm")) { Text(stringResource(Res.string.remove), color = FolioColors.Danger) } },
                dismissButton = { TextButton({ removing = false }) { Text(stringResource(Res.string.cancel)) } },
                title = { Text(stringResource(Res.string.remove_title)) }, text = { Text(stringResource(Res.string.remove_body)) })
        } }
    }
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == McpBridge.ARGUMENT) return McpBridge.run(Assistants.socket(KeptLibrary.directory()))
    val data = KeptLibrary.directory()
    val one = OneFolio(data)
    if (!one.first()) return one.ask(args.firstOrNull()?.let(::File))
    val workspace = Workspace()
    Runtime.getRuntime().addShutdownHook(Thread(workspace::close))
    val kept = KeptLibrary(data, KeyVault.system(data))
    val settings = ViewSettings(File(data, "view.properties"))
    val asked = MutableStateFlow(args.firstOrNull()?.let(::File))
    // A Mac hands over a double-clicked file with an event, Windows as an argument.
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE))
        Desktop.getDesktop().setOpenFileHandler { event -> asked.value = event.files.firstOrNull() }
    application {
        val windowState = rememberWindowState(size = settings["window"]?.split('x')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 && it[0] in 480..8000 && it[1] in 400..8000 }?.let { DpSize(it[0].dp, it[1].dp) } ?: DpSize(1180.dp, 820.dp))
        val mac = System.getProperty("os.name").startsWith("Mac")
        val fullScreen = windowState.placement == WindowPlacement.Fullscreen
        fun turnFullScreen() { windowState.placement = if (fullScreen) WindowPlacement.Floating else WindowPlacement.Fullscreen }
        fun leave() {
            if (windowState.placement == WindowPlacement.Floating) settings["window"] = "${windowState.size.width.value.toInt()}x${windowState.size.height.value.toInt()}"
            exitApplication()
        }
        Window(::leave, windowState, title = "Folio", icon = painterResource(Res.drawable.app_icon), onPreviewKeyEvent = { event ->
            (event.type == KeyEventType.KeyDown && (event.key == Key.F11 || fullScreen && event.key == Key.Escape)).also { if (it) turnFullScreen() }
        }) {
            val scope = rememberCoroutineScope()
            val state = remember { DesktopState(workspace, kept, scope, settings, Assistants.socket(data), { Updates(settings, File(data, "update"), it) }).also { Runtime.getRuntime().addShutdownHook(Thread(it.assistants::close)) } }
            state.language // read here, so the menus follow it
            val open = stringResource(Res.string.open_file); val upload = stringResource(Res.string.upload); val savePdf = stringResource(Res.string.pdf_notebook); val assistant = stringResource(Res.string.assistant_title)
            val choose = object : Choose {
                private fun files(title: String, several: Boolean, vararg ends: String): List<File> {
                    val dialog = FileDialog(window, title, FileDialog.LOAD)
                    dialog.isMultipleMode = several
                    dialog.setFilenameFilter { _, name -> ends.any { name.endsWith(it, true) } }
                    dialog.isVisible = true
                    return dialog.files.toList()
                }
                override fun folioFile() { files(open, false, ".folio", ".knotes").firstOrNull()?.let(state::open) }
                override fun uploads(way: UploadWay) { files(upload, true, *way.to.kinds.map { ".$it" }.toTypedArray()).takeIf { it.isNotEmpty() }?.let { state.send(it, way, state.uploadTo) } }
                override fun pdf(note: Notebook, only: List<Int>?) {
                    val dialog = FileDialog(window, savePdf, FileDialog.SAVE)
                    dialog.file = (if (only == null) note.title else "${note.title} (${pageRanges(only)})").toSafeFileName("Folio") + ".pdf"
                    dialog.isVisible = true
                    val name = dialog.file ?: return
                    state.savePdf(note, only, File(dialog.directory, if (name.endsWith(".pdf", true)) name else "$name.pdf"))
                }
            }
            val updates = stringResource(Res.string.update_menu)
            LaunchedEffect(Unit) { state.updates.watch() }
            LaunchedEffect(Unit) {
                while (true) {
                    withContext(Dispatchers.IO) { one.heard() }?.let { other ->
                        windowState.isMinimized = false; window.toFront()
                        other.file?.let { asked.value = it }
                    }
                    delay(500)
                }
            }
            LaunchedEffect(updates) { if (mac) MacMenu.show(updates) { scope.launch { state.updates.show() } } }
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(480, 400)
                // A file handed over at the start wins; otherwise the notes from last time.
                if (asked.value == null) state.reopen().join()
                asked.filterNotNull().collect { file ->
                    asked.value = null // so the same file can be asked for again
                    state.open(file).join()
                    window.toFront()
                }
            }
            MenuBar {
                Menu(stringResource(Res.string.file_menu)) {
                    Item(stringResource(Res.string.link_title), onClick = state::chooseTablet)
                    Item(open, shortcut = KeyShortcut(Key.O, meta = mac, ctrl = !mac), onClick = choose::folioFile)
                    Item(assistant) { state.assisting = true }
                    Item(upload, enabled = state.library != null, shortcut = KeyShortcut(Key.U, meta = mac, ctrl = !mac)) { state.chooseUploads() }
                    Item(savePdf, enabled = state.notebook != null, shortcut = KeyShortcut(Key.S, meta = mac, ctrl = !mac)) { state.notebook?.let { choose.pdf(it, null) } }
                }
                Menu(stringResource(Res.string.view_menu)) {
                    Item(stringResource(Res.string.search), enabled = state.library != null, shortcut = KeyShortcut(Key.F, meta = mac, ctrl = !mac), onClick = state::search)
                    Menu(stringResource(Res.string.theme)) { for (each in DesktopTheme.entries) RadioButtonItem(stringResource(each.label), selected = each == state.theme) { state.theme = each } }
                    Menu(stringResource(Res.string.language)) { for ((tag, name) in languageChoices()) RadioButtonItem(name, selected = tag == state.language) { state.language = tag } }
                    Item(stringResource(Res.string.full_screen), shortcut = if (mac) KeyShortcut(Key.F, meta = true, ctrl = true) else null, onClick = ::turnFullScreen)
                }
                Menu(stringResource(Res.string.help_menu)) { Item(updates, onClick = state.updates::show) }
            }
            // The Mac's own title bar follows the theme that shows.
            val dark = folioDark(HomePreferences(theme = state.theme.id))
            LaunchedEffect(dark) { if (mac) window.rootPane.putClientProperty("apple.awt.windowAppearance", if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua") }
            DesktopApp(state, choose = choose, fullScreen = fullScreen, leave = ::leave, onFullScreen = ::turnFullScreen)
        }
    }
}
