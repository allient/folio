package com.allient.folio

import com.allient.folio.home.withSubfolders
import com.allient.folio.home.examsOf
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import android.os.Bundle
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.content.res.Resources
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocales.wrap(newBase))
    private val penFilter = PenPressureFilter()
    private lateinit var updates: PlayUpdates
    /** What a tap on the reminder or the widget asked for, until the library has loaded and does it ([AppShortcut]). */
    private var shortcut by mutableStateOf<String?>(null)

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean = penFilter.dispatch(event) { super.dispatchTouchEvent(it) }

    /** Pen-away keys (Bluetooth pen buttons) and page keys go to the open notebook ([PenAwayKeys]). */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        handlePenAwayKey(event, PenAwayKeys.handler) || super.onKeyDown(keyCode, event)

    /** The press ([android.view.KeyEvent.getDownTime]) of the last key whose key-down reached the window. */
    private var keyDownSeen = -1L

    // Lint false positive: Activity.dispatchKeyEvent is public, androidx.core only restricts its own override of it.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) keyDownSeen = event.downTime
        return super.dispatchKeyEvent(event)
    }

    /**
     * The Lenovo Tab Pen Plus keys act on release, and may send nothing else. Any other key is forwarded here when its
     * press was a pen key's ([isPenKeyPress]) or never reached the window (Android drops it when leaving touch mode):
     * a press a focused view used is done.
     */
    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean =
        (event.isVendorPenKey() || event.downTime != keyDownSeen || isPenKeyPress(event)) && handlePenAwayKey(event, PenAwayKeys.handler) || super.onKeyUp(keyCode, event)

    override fun onPause() { releasePenKeys(); super.onPause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PenSettings.init(this)
        AppAnalytics.init(this)
        enableEdgeToEdge()
        hideSystemBars()
        val repository = ViewModelProvider(this)[NotebookViewModel::class.java]
        val backup = ViewModelProvider(this)[LocalBackupViewModel::class.java]
        val reader = ViewModelProvider(this)[ReaderViewModel::class.java]
        val folderSync = ViewModelProvider(this)[FolderSyncModel::class.java]
        val assistant = ViewModelProvider(this)[AssistantState::class.java]
        LocalBackupScheduler.observeProcess(this)
        updates = PlayUpdates(this)
        if (savedInstanceState == null) updates.check()
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalPenThreshold provides PenSettings.thresholdState.floatValue, LocalInAppBrowser provides { url -> openInAppBrowser(url) }, LocalAssistant provides assistant.takeIf { AssistantState.offered },
                LocalPenButtonTest provides { startActivity(android.content.Intent(this, PenButtonTestActivity::class.java)) }) {
                Box(Modifier.fillMaxSize()) {
                    FolioApp(repository, backup, reader, folderSync, shortcut, { shortcut = null }) {
                        UpdateReadyBar(updates)
                        UsageStatsPrompt()
                    }
                }
            }
        }
        // Recreation (rotation, process restore) or relaunch from Recents delivers the same intent again.
        val fromHistory = intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) openViewIntent(intent)
    }

    /**
     * "Open with" from a file manager: PDF and EPUB go to the reader; Word and PowerPoint files (.docx, .pptx and the
     * legacy .doc, .ppt, which the reader can't show) are imported as a notebook, like + → Import as notebook.
     */
    /**
     * Files other apps hand to Folio: "Open with" (ACTION_VIEW) and Share (ACTION_SEND, ACTION_SEND_MULTIPLE, from
     * Telegram, WhatsApp, Gmail or a file manager). Word and PowerPoint become notebooks; a `.folio` file comes in as a note, or as a backup once the person says so; PDF and EPUB open in the reader.
     */
    private fun openViewIntent(intent: android.content.Intent) {
        intent.getStringExtra(AppShortcut.EXTRA)?.let { shortcut = it }
        val uris = when (intent.action) {
            android.content.Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            android.content.Intent.ACTION_SEND -> listOfNotNull(androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java))
            android.content.Intent.ACTION_SEND_MULTIPLE -> androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // A single file keeps the type the sending app gave it; with several, each file's own type is asked for.
        uris.filter { it.scheme == android.content.ContentResolver.SCHEME_CONTENT }.forEach { uri -> openIncomingFile(uri, intent.type.takeIf { uris.size == 1 }) }
    }

    private fun openIncomingFile(uri: android.net.Uri, sentType: String?) {
        val type = sentType?.takeIf { it != "application/octet-stream" && it != "*/*" } ?: runCatching { contentResolver.getType(uri) }.getOrNull()
        // File managers often send a generic type (application/octet-stream) and an id-only URI: ask for the file name.
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val extension = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        val office = type in NOTEBOOK_ONLY_IMPORTS.values || extension in NOTEBOOK_ONLY_IMPORTS
        val archive = extension == FolioFormat.EXTENSION || extension == FolioFormat.LEGACY_EXTENSION || type in FolioFormat.archiveFormats
        if (office) ViewModelProvider(this)[NotebookViewModel::class.java].importDocument(uri)
        else if (archive) ViewModelProvider(this)[NotebookViewModel::class.java].openArchive(uri)
        else ViewModelProvider(this)[ReaderViewModel::class.java].import(uri)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openViewIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        updates.resume()
    }

    override fun onDestroy() {
        updates.dispose()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** [above] is drawn over the app, inside its theme: nothing is composed outside [FolioTheme], or it would have Material's own light colours. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FolioApp(repository: NotebookViewModel, backup: LocalBackupViewModel, reader: ReaderViewModel, folderSync: FolderSyncModel, shortcut: String?, onShortcutDone: () -> Unit, above: @Composable () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val files = remember(context) { NotebookFiles(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var openNotebookId by rememberSaveable { mutableStateOf<String?>(null) }
    val homeStore = remember(context) { HomePreferencesStore(context.applicationContext) }
    var homePreferences by remember { mutableStateOf(homeStore.read()) }
    val appVersion = remember(context) { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: resources.getString(R.string.main_version_unknown) }
    fun day(time: Long) = friendlyDate(time, System.currentTimeMillis())
    val study = remember(context) { StudyStore.get(context) }
    val studyDay = rememberStudyToday()
    // The review on screen: null is none, "" every due card, else one notebook's cards.
    var reviewing by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingReaderFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    // The reader closed because its step of the study session is over: the next one opens here.
    var studyNext by rememberSaveable { mutableStateOf(false) }
    val readBook = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // Re-reading every notebook took seconds behind a full-screen spinner. Only reload when the reader's notebook
        // editor saved something, and keep the library on screen meanwhile.
        reader.refresh()
        if (result.data?.getBooleanExtra(ReaderActivity.EXTRA_NOTEBOOKS_CHANGED, true) != false) repository.reload(showLoading = false)
        // Closing the reader is a natural pause: back up its notes and highlights soon, if anything changed.
        LocalBackupScheduler.soon(context)
        if (result.data?.getBooleanExtra(ReaderActivity.EXTRA_STUDY_NEXT, false) == true) studyNext = true
    }
    val boardStore = remember(context) { LiveBoardStore(context.applicationContext) }
    // index.json is read off the main thread: the Live tab is empty for a moment, then fills.
    val boardScope = rememberCoroutineScope()
    var homeBoards by remember { mutableStateOf(emptyList<com.allient.folio.home.HomeBoard>()) }
    fun refreshBoards() { boardScope.launch { homeBoards = boardStore.listOffMain().map { com.allient.folio.home.HomeBoard(it.id, it.title, it.updatedAt) } } }
    LaunchedEffect(boardStore) { refreshBoards() }
    val boardScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshBoards() }
    fun openBoard(id: String) = boardScreen.launch(android.content.Intent(context, LiveBoardActivity::class.java).putExtra(LiveBoardActivity.EXTRA_BOARD_ID, id))
    fun openReader(id: String) {
        // A book opens with its bars showing, so what can be done is seen; a tap on the page puts them away. In a session the page comes first.
        readBook.launch(android.content.Intent(context, ReaderActivity::class.java).putExtra("documentId", id).putExtra("format", reader.documents.firstOrNull { it.id == id }?.format).putExtra("showReaderControls", study.run == null))
    }
    LaunchedEffect(reader.importedId) {
        reader.importedId?.let { id -> reader.importedId = null; openReader(id) }
    }
    val importBook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) reader.import(uri, pendingReaderFolderId)
        pendingReaderFolderId = null
    }
    var homeBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    val importing = repository.importing
    var importError by remember { mutableStateOf<String?>(null) }
    // The user's own templates of the New note sheet, and everything that adds one.
    val ownFlow = rememberOwnTemplatesFlow(files) { importError = it }
    val coverFlow = rememberOwnTemplatesFlow(files, covers = true) { importError = it }
    var whatsNew by remember { mutableStateOf(homeStore.whatsNewDue()) }
    val ownTemplates = ownFlow.templates
    // The New note sheet's last colour, size and orientation, and the custom colours used lately.
    val paperStore = remember(context) { PaperColourStore(context) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showComputer by rememberSaveable { mutableStateOf(false) }
    var showFolderSync by rememberSaveable { mutableStateOf(false) }
    FolderSyncEffects(folderSync, repository) { openNotebookId }
    var showPenSettings by remember { mutableStateOf(false) }
    var enableAfterFolderChoice by rememberSaveable { mutableStateOf(true) }
    var showSmartBackupGuide by rememberSaveable { mutableStateOf(false) }
    var libraryRestoreComplete by remember { mutableStateOf<Int?>(null) }
    var backupExportMessage by remember { mutableStateOf<String?>(null) }
    // Saveable: the save picker can outlive this composition (rotation while it is open).
    var pendingLibraryBackup by rememberSaveable { mutableStateOf<String?>(null) }
    var backupPickerOpenedAt by rememberSaveable { mutableStateOf(0L) }
    val notebooks = repository.notebooks
    LaunchedEffect(openNotebookId == null, notebooks.isNotEmpty(), study.example) { if (openNotebookId == null) repository.mendExample(study.example) }
    val libraryStateHolder = rememberSaveableStateHolder()
    // A PDF opened as a notebook: every PDF page becomes a page you write on (the reader is not involved).
    // The folder being viewed when Import as notebook was picked; the notebook lands there, like New notebook and Import book.
    var pendingNotebookFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    // The zoom infinite canvases open at, shared with the editor's Zoom panel (`editor` preferences, issue #14).
    val editorPreferences = remember(context) { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    var canvasOpeningZoom by remember { mutableFloatStateOf(editorPreferences.getFloat("canvas-opening-zoom", 1f)) }
    val importPdfNotebook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) repository.importDocument(uri, pendingNotebookFolderId)
        pendingNotebookFolderId = null
    }
    val scanPaper = rememberDocumentScanner(onUnavailable = { importError = it }, onScanned = { scan ->
        AppAnalytics.event("notebook_created", "kind" to "scan")
        scan.pdf?.let { repository.importDocument(it, pendingNotebookFolderId, resources.getString(R.string.scan_title, localDate("MMMd", System.currentTimeMillis()))) }
        pendingNotebookFolderId = null
    })
    val importDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (withContext(Dispatchers.IO) { isReaderDocument(context, uri) }) {
                reader.import(uri)
                return@launch
            }
            val archiveType = withContext(Dispatchers.IO) { files.backupArchiveType(uri) }
            if (archiveType == "library") repository.importLibraryDocument(uri) else repository.importDocument(uri)
        }
    }
    val changeLock = rememberAppLockChange { homePreferences = homeStore.read() }
    val chooseSyncFolder = rememberLauncherForActivityResult(LocalFolder) { uri -> if (uri != null) folderSync.chooseFolder(uri) }
    val chooseBackupFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) backup.chooseFolder(uri, enableAfterFolderChoice)
    }
    val saveLibraryBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val archive = pendingLibraryBackup?.let { java.io.File(it) }
        pendingLibraryBackup = null
        if (uri == null) archive?.delete() else if (archive != null) scope.launch {
            try {
                // It counts as a backup only after the saved copy reads back as the verified archive.
                withContext(Dispatchers.IO) { files.saveBackup(archive, uri, backupPickerOpenedAt) }
                backup.recordExport(uri.lastPathSegment?.substringAfterLast('/') ?: resources.getString(R.string.main_backup_file_fallback))
                backupExportMessage = resources.getString(R.string.main_backup_exported)
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { backupExportMessage = error.userMessage(resources, R.string.main_backup_export_failed) }
            finally { archive.delete() }
        }
    }
    fun exportFullLibraryBackup() {
        if (repository.isSaving || backup.running || pendingLibraryBackup != null) return
        scope.launch {
            try {
                val archive = withContext(Dispatchers.IO) {
                    val password = BackupPassword(context).key()
                    files.exportLibraryBackup(repository.notebooks, repository.library).let { if (password == null) it else SealedBackup.sealFile(it, password) }
                }
                pendingLibraryBackup = archive.absolutePath
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
                backupPickerOpenedAt = System.currentTimeMillis()
                saveLibraryBackup.launch("Folio-Full-Library-$stamp.${FolioFormat.EXTENSION}")
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { backupExportMessage = error.userMessage(resources, R.string.main_backup_create_failed) }
        }
    }
    val backupReminder = backup.state.needsReminder(System.currentTimeMillis())
    // Leaving a notebook (back to home, or to another notebook) schedules a backup two minutes later when something changed.
    var previousNotebookId by remember { mutableStateOf(openNotebookId) }
    LaunchedEffect(openNotebookId) {
        AppAnalytics.screen(when {
            openNotebookId == null -> "library"
            repository.notebooks.firstOrNull { it.id == openNotebookId }?.infiniteCanvas == true -> "canvas"
            else -> "notebook"
        })
        if (previousNotebookId != null && previousNotebookId != openNotebookId) LocalBackupScheduler.soon(context)
        // Answers written on card paper are cards, also when the person just left.
        previousNotebookId?.takeIf { it != openNotebookId }?.let { left -> repository.notebooks.firstOrNull { it.id == left && it.deletedAt == 0L } }?.let { note ->
            CardPaper.covered(note).let { made -> if (made !== note) repository.saveNotes(repository.notebooks.map { if (it.id == note.id) made else it }) }
        }
        previousNotebookId = openNotebookId
    }
    fun openBackupFolderPicker(enable: Boolean) {
        enableAfterFolderChoice = enable
        chooseBackupFolder.launch(LocalBackupStore.initialFolder(backup.state.folderUri))
    }
    LaunchedEffect(repository.importedNotebookId) {
        repository.importedNotebookId?.let { id ->
            openNotebookId = id
            showSettings = false
            repository.consumeImportedNotebook(id)
        }
    }
    LaunchedEffect(repository.importedLibraryCount) {
        if (repository.importedLibraryCount >= 0) {
            libraryRestoreComplete = repository.importedLibraryCount
            repository.consumeImportedLibraryCount()
        }
    }
    // Trash retention is applied once per launch, after both libraries have loaded.
    var trashPurged by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(repository.loading, reader.loading) {
        if (trashPurged || repository.loading || repository.loadError != null || reader.loading) return@LaunchedEffect
        trashPurged = true
        val now = System.currentTimeMillis()
        val purge = LibraryTrash.purge(repository.notebooks, repository.library, now, homePreferences.trashRetentionDays)
        if (purge.changed(repository.notebooks, repository.library)) repository.saveAll(purge.notes, purge.library)
        reader.purgeTrash(now, homePreferences.trashRetentionDays, purge.removedFolderIds)
    }
    val current = notebooks.firstOrNull { it.id == openNotebookId && it.deletedAt == 0L }
    val shareView = androidx.compose.ui.platform.LocalView.current
    val copyTitle by rememberUpdatedState { title: String -> resources.getString(R.string.main_notebook_copy, title) }
    val browserShare = remember { BrowserShare(context.applicationContext, { shareView.post(it) }, files, { organise(it, repository, reader, copyTitle, this) }, importNotebook = repository::receive, importBook = reader::receive) }
    androidx.compose.runtime.DisposableEffect(browserShare) { onDispose { browserShare.stop() } }
    val openNote by rememberUpdatedState(current?.id); val inFront = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val suggestions = remember { LibrarySuggestions(context.applicationContext, repository, { inFront.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }) { openNote } }
    val computerLink = remember { ComputerLink(context.applicationContext, { shareView.post(it) }, repository::receive, { SharedBooks(context.applicationContext, it) }, suggestions, reader::receive) }
    androidx.compose.runtime.DisposableEffect(computerLink) { onDispose { computerLink.stop() } }
    // What the handwriting says, by note and page. It stays while a note is open, for a connected computer.
    var inkText by remember { mutableStateOf(emptyMap<String, Map<String, String>>()) }
    LaunchedEffect(notebooks, repository.library, reader.documents, current?.id) { browserShare.update(notebooks, repository.library, current?.id, reader.documents) }
    LaunchedEffect(notebooks, repository.library, current?.id, inkText) { computerLink.update(notebooks, repository.library, current?.id, inkText) }
    /** Opens what the session's step is about, or goes back to the library when the session is over. */
    fun openStudy(step: com.allient.folio.StudyStep?) {
        reviewing = null; openNotebookId = null; showSettings = false; showFolderSync = false; showComputer = false
        when (step?.kind) {
            StudyStepKind.Review -> reviewing = ""
            StudyStepKind.Read -> if (reader.documents.any { it.id == step.target && it.deletedAt == 0L }) openReader(step.target)
            StudyStepKind.Map, StudyStepKind.Write -> if (repository.notebooks.any { it.id == step.target && it.deletedAt == 0L }) { repository.markOpened(step.target); openNotebookId = step.target }
            null -> Unit
        }
    }
    fun openStep() = openStudy(study.run?.current)
    LaunchedEffect(studyNext, repository.loading) { if (studyNext && !repository.loading) { studyNext = false; openStep() } }
    // The day a calendar reminder was tapped for.
    var calendarDay by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(shortcut, repository.loading, reader.loading) {
        if (shortcut == null || repository.loading || reader.loading || repository.loadError != null) return@LaunchedEffect
        onShortcutDone(); showSettings = false; showFolderSync = false; showComputer = false; reviewing = null
        if (shortcut.startsWith(AppShortcut.CALENDAR)) { openNotebookId = null; calendarDay = shortcut.removePrefix(AppShortcut.CALENDAR).toIntOrNull()?.takeIf { it in CalendarDays.RANGE } }
        when (shortcut) {
            AppShortcut.REVIEW -> { openNotebookId = null; if (studyCards(repository.notebooks, studyToday()).any { it.due > 0 && it.notebookId !in study.choice.leftOut }) reviewing = "" }
            AppShortcut.LAST -> studySummary(repository.notebooks, reader.documents).last?.let { last ->
                if (last.kind == "note") { repository.markOpened(last.id); openNotebookId = last.id } else { openNotebookId = null; openReader(last.id) }
            }
            AppShortcut.NEW_NOTE -> {
                val created = Notebook(title = resources.getString(R.string.quick_note_title, localDate("MMMd", System.currentTimeMillis())), openedAt = System.currentTimeMillis())
                repository.saveNotes(listOf(created) + repository.notebooks)
                AppAnalytics.event("notebook_created", "kind" to "widget")
                openNotebookId = created.id
            }
        }
    }
    // The reminder and the widget read this instead of the library. It waits for a pause, so writing never pays for it.
    LaunchedEffect(repository.notebooks, reader.documents, repository.loading, reader.loading, study.choice.leftOut) {
        if (repository.loading || reader.loading || repository.loadError != null) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        val notes = repository.notebooks; val books = reader.documents; val leftOut = study.choice.leftOut
        withContext(Dispatchers.Default) { if (StudySummaryStore(context).write(studySummary(notes, books, leftOut))) StudyWidget.refresh(context) }
    }
    CalendarRemindersEffect(repository.notebooks, !repository.loading && repository.loadError == null)
    val reminder = rememberReminderHost()
    BackHandler(enabled = current == null && reviewing != null && !importing) { reviewing = null }
    BackHandler(enabled = current == null && reviewing == null && homeBack != null && !importing) { homeBack?.invoke() }
    BackHandler(enabled = current != null && !importing) { openNotebookId = null }
    BackHandler(enabled = showSettings && !importing) { showSettings = false }
    BackHandler(enabled = showFolderSync && !importing) { showFolderSync = false }

    // The backup page: a tab of the library, and a screen of its own when the reminder opens it.
    var backupTab by remember { mutableStateOf(false) }
    val backupPage: @Composable ((() -> Unit)?, androidx.compose.ui.unit.Dp) -> Unit = { onBack, bottomSpace ->
        DisposableEffect(Unit) { backupTab = true; backup.refreshVersions(); onDispose { backupTab = false } }
        val settings = backup.state
        com.allient.folio.home.BackupSettingsScreen(
            state = com.allient.folio.home.BackupSettingsUi(
                enabled = settings.enabled, folder = settings.folderName?.label(resources),
                status = backupStatus(resources, settings.mostRecentBackup, backup.versions),
                keep = settings.keep, keepOptions = BackupRetention.LIMITS, protected = backup.protected, protecting = backup.protecting, shortestPassword = SealedBackup.SHORTEST_PASSWORD,
                lastFile = settings.mostRecentFile, running = backup.running, choosingFolder = backup.choosingFolder,
                error = backup.folderError ?: BackupProblems.message(resources, settings), savingNotes = repository.isSaving,
                versions = backup.versions.map { com.allient.folio.home.BackupVersionUi(it.id, backupDate(resources, it.createdAt), formatBackupSize(resources, it.size)) },
            ),
            onBack = onBack, bottomSpace = bottomSpace,
            onKeep = backup::keepBackups,
            onDeleteVersion = backup::deleteVersion, onPassword = backup::setPassword,
            onEnabled = { if (it) openBackupFolderPicker(true) else backup.disable() },
            onChooseFolder = { openBackupFolderPicker(settings.enabled) },
            onBackUpNow = backup::backUpNow,
            onRestore = { importDocument.launch(arrayOf("*/*")) },
            onExportBackup = ::exportFullLibraryBackup,
            // Uses the regular library import, which merges copies and never erases.
            onRestoreVersion = { id -> repository.importLibraryDocument(Uri.parse(id)) },
        )
    }

    // The opening animation plays only on a fresh start: when Android brings the app back (the activity is restored, or a new one is
    // made in a process that already showed it) the screen is the finished mark with no sequence.
    var loadingPlayed by rememberSaveable { mutableStateOf(false) }
    val animateLoading = remember { !loadingPlayed && !openingAnimationShown }
    LaunchedEffect(Unit) { loadingPlayed = true; openingAnimationShown = true }
    // The mark finishes writing itself even when the library is ready sooner (issue #16), then fades out over it; a touch skips it.
    var openingDone by remember { mutableStateOf(!animateLoading) }
    FolioTheme(homePreferences) {
        ThemedWindow(folioDark(homePreferences))
        Surface(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).semantics { testTagsAsResourceId = true }, color = FolioColors.Background) {
            when {
                repository.loading -> Unit
                repository.loadError != null -> Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(stringResource(R.string.main_open_failed_title), fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.main_open_failed_message), Modifier.padding(top = 14.dp))
                    Text(repository.loadError.orEmpty(), Modifier.padding(top = 14.dp), color = ChromeMuted, fontSize = 12.sp)
                }
                showFolderSync -> com.allient.folio.home.FolderSyncScreen(folderSync.ui(resources) { backupDate(resources, it) }, onBack = { showFolderSync = false },
                    onEnabled = { on -> folderSync.enable(on) { chooseSyncFolder.launch(LocalBackupStore.initialFolder(null)) } },
                    onChooseFolder = { chooseSyncFolder.launch(LocalBackupStore.initialFolder(FolderSyncStore(context).folder?.toString())) },
                    onSyncNow = { folderSync.sync(asked = true) })
                showComputer -> ComputerLinkScreen(computerLink) { showComputer = false }
                showSettings -> backupPage({ showSettings = false }, 40.dp)
                current == null && reviewing != null -> Column(Modifier.fillMaxSize()) {
                    StudySessionBar(study, onNext = ::openStep)
                    val run = study.run
                    val began = remember { run != null }
                    // Ending the session ends its review as well.
                    if (began && run == null) LaunchedEffect(Unit) { reviewing = null }
                    ReviewScreen(notebooks.filter { it.id !in study.choice.leftOut || it.id == reviewing }.filter { note ->
                        reviewing?.takeIf { it.startsWith(REVIEW_FOLDER) }?.let { note.folderId in repository.library.folders.withSubfolders(setOf(it.removePrefix(REVIEW_FOLDER))) } ?: true
                    }, studyDay, reviewing?.takeIf { it.isNotEmpty() && !it.startsWith(REVIEW_FOLDER) },
                        onReview = { card, review -> repository.saveNotes(repository.notebooks.map { note -> if (note.id != card.notebookId) note else note.copy(pages = note.pages.map { page ->
                            if (page.id != card.pageId) page else page.copy(blocks = page.blocks.map { if (it.id == card.coverId) it.copy(review = review) else it }) }) }) },
                        onOpenPage = { card -> repository.markOpened(card.notebookId, card.pageId); openNotebookId = card.notebookId },
                        onClose = { reviewing = null },
                        examsOf = { note -> repository.library.folders.examsOf(note.folderId, studyDay) },
                        doneLabel = run?.steps?.getOrNull(run.step + 1)?.let { studyStepName(it.kind) } ?: stringResource(R.string.editor_study_done),
                        onDone = { if (run != null) { study.update(run.next(System.currentTimeMillis())); openStep() } else reviewing = null },
                        inSession = run != null, reminder = reminder, onMakeOne = notebooks.firstOrNull { it.id == study.example && it.deletedAt == 0L }
                            // Only on the way through the example, or while nobody has cards of their own.
                            ?.takeIf { example -> run == null && (reviewing == example.id || studyCards(notebooks, studyDay).all { it.notebookId == example.id }) }
                            ?.let { example -> StudyExample.turn(example)?.let { page -> { reviewing = null; study.makingCardsIn = example.id; repository.markOpened(example.id, page.id); openNotebookId = example.id } } })
                }
                current == null -> libraryStateHolder.SaveableStateProvider("library") { Column(Modifier.fillMaxSize()) {
                    val banner: @Composable () -> Unit = {
                    if (backupReminder) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp).background(FolioColors.SurfaceRaised, RoundedCornerShape(14.dp)).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp).testTag("backup-reminder"),
                        verticalAlignment = Alignment.CenterVertically) {
                        com.allient.folio.LucideGlyph(FolioIcons.Backup, Modifier.size(22.dp), FolioColors.Ink)
                        Text(stringResource(if (backup.state.enabled) R.string.main_reminder_enabled else R.string.main_reminder_disabled),
                            Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 14.sp, lineHeight = 19.sp, color = FolioColors.Ink)
                        // A phone has room for the one thing to do; exporting a copy is in the library menu too.
                        if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) TextButton(onClick = ::exportFullLibraryBackup, enabled = !repository.isSaving && !backup.running) { Text(stringResource(R.string.main_export_backup), color = FolioColors.Ink) }
                        if (backup.state.enabled) TextButton(onClick = { showSettings = true }, Modifier.testTag("backup-reminder-settings")) { Text(stringResource(R.string.main_settings)) }
                        else TextButton(onClick = { showSmartBackupGuide = true }, Modifier.testTag("backup-reminder-turn-on"), enabled = !backup.choosingFolder) { Text(stringResource(R.string.main_turn_on), fontWeight = FontWeight.SemiBold) }
                    }
                    if (repository.saveError != null) {
                        Row(Modifier.fillMaxWidth().background(FolioColors.DangerContainer).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.main_save_failed, repository.saveError.orEmpty()), Modifier.weight(1f), fontSize = 12.sp)
                            TextButton(onClick = { repository.saveNotes(repository.notebooks) }) { Text(stringResource(R.string.main_retry)) }
                        }
                    }
                    if (reader.busy) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(Modifier.weight(1f), color = ChromeInk)
                        Text(stringResource(R.string.main_importing_book), Modifier.padding(start = 12.dp), fontSize = 12.sp, color = ChromeMuted)
                    }
                    }
                    val homeBooks = remember(reader.documents, resources) { reader.documents.map { doc ->
                        com.allient.folio.home.HomeBook(doc.id, doc.title, doc.author, doc.format, doc.folderId, doc.favorite, doc.openedAt, doc.createdAt.takeIf { it > 0 } ?: doc.openedAt,
                            if (doc.openedAt > 0) day(doc.openedAt) else if (doc.createdAt > 0) day(doc.createdAt) else resources.getString(R.string.main_book_new),
                            doc.progress.toFloat(), doc.pageCount, !java.io.File(doc.path).isFile, doc.deletedAt,
                            page = if (doc.openedAt > 0 && doc.pageCount > 0 && doc.format == "pdf") kotlin.math.round(doc.progress * doc.pageCount).toInt().coerceIn(1, doc.pageCount) else 0)
                    } }
                    // Handwriting is read only while the library shows, so it never competes with the pen.
                    val inkIndex = remember { InkSearchIndex.of(context) }
                    val searchHandwriting = homePreferences.searchHandwriting
                    LaunchedEffect(searchHandwriting, notebooks, repository.loading) {
                        if (!searchHandwriting) { inkText = emptyMap(); withContext(Dispatchers.IO) { inkIndex.clear() } }
                        else if (!repository.loading && repository.loadError == null) {
                            val language = HandwritingRecognizer.language(context)
                            inkIndex.update(notebooks, language,
                                read = { HandwritingRecognizer.recognizeLines(it, language).firstOrNull().orEmpty() },
                                onFailure = { AppAnalytics.recordDownload(it, "ink_search") },
                            ) { texts -> withContext(Dispatchers.Main) { inkText = texts } }
                        }
                    }
                    val cards = remember(notebooks, studyDay) { studyCards(notebooks, studyDay) }
                    val today = com.allient.folio.home.TodayHost(studyDay, cards, study.length, study::chooseLength, study.run, System::currentTimeMillis,
                        onStart = { steps -> if (steps.isNotEmpty()) { study.update(StudyRun(steps, startedAt = System.currentTimeMillis())); openStep() } },
                        onContinue = { study.run?.let { study.update(it.resume(System.currentTimeMillis())) }; openStep() },
                        onEnd = { study.update(null) },
                        onOpen = ::openStudy,
                        cardPreview = { id, modifier -> notebooks.firstOrNull { it.id == id }?.let { CardPreview(it, studyDay, modifier) } },
                        reminder = reminder, choice = study.choice, onChoice = study::choose,
                        onReviewFolder = { reviewing = REVIEW_FOLDER + it },
                        onMakeCards = { id -> study.makingCardsIn = id; repository.markOpened(id); openNotebookId = id },
                        onWriteCards = { folder ->
                            val old = notebooks.firstOrNull { it.id in study.cardNotes && it.deletedAt == 0L && it.folderId == folder }
                            val (note, page) = CardPaper.next(old, resources.getString(R.string.study_my_cards), PagePaper.stored(NewNoteMemory().startColour(FolioColors.dark)), folder)
                            if (note !== old) { study.keepCardNote(note.id); repository.saveNotes(repository.notebooks.filter { it.id != note.id } + note) }
                            repository.markOpened(note.id, page.id); openNotebookId = note.id
                        }, 
                        onAskCards = LocalAssistant.current?.takeIf { it.store.ready }?.let { { it.showForCards() } },
                        onExample = {
                            val old = notebooks.firstOrNull { it.id == study.example && it.deletedAt == 0L }
                            val note = old?.let(StudyExample::again) ?: studyExample(context, resources, FolioColors.dark)
                            repository.saveNotes(repository.notebooks.filter { it.id != note.id } + note); study.keepExample(note.id); reviewing = note.id
                        }, onExampleClosed = if (study.example.isEmpty()) ({ study.keepExample("-") }) else null)
                    val homeNotebooks = remember(notebooks, inkText, resources, studyDay) { notebooks.map { note -> com.allient.folio.home.HomeNotebook(
                            note.id, note.title, note.pages.size, note.folderId, note.favorite, note.openedAt, note.updatedAt,
                            day(note.updatedAt),
                            (note.tags + note.pages.flatMap { page -> page.strokes.flatMap { it.tags } }).distinct(),
                            note.pages.joinToString(" ") { page -> page.outline + " " + page.texts.joinToString(" ") { it.text } } + note.attachments.joinToString("") { " " + it.transcript } + " " + inkText[note.id].orEmpty().values.joinToString(" "),
                            currentPage = note.pages.indexOfFirst { it.id == note.lastViewedPageId }.coerceAtLeast(0) + 1,
                            infinite = note.infiniteCanvas, createdAt = note.createdAt, deletedAt = note.deletedAt, pageAspect = note.widePageAspect ?: 0f, cover = NotebookCovers.choiceOf(note),
                            blank = note.pages.all { it.strokes.isEmpty() && it.texts.isEmpty() && it.images.isEmpty() && it.blocks.isEmpty() },
                        ) } }
                    val chat = LocalAssistant.current
                    if (chat != null) DisposableEffect(chat) {
                        val desk = AssistantDesk(repository, show = { id, page -> if (repository.notebooks.any { it.id == id && it.deletedAt == 0L }) { repository.markOpened(id, page); openNotebookId = id } })
                        chat.desk = desk; onDispose { }
                    }
                    AssistantSplit(chat, Modifier.fillMaxSize()) { com.allient.folio.home.NotebookHome(
                        onOpenAssistant = chat?.let { { it.settings = true } }, onAsk = chat?.takeIf { it.store.ready }?.let { { if (it.open) it.close() else it.show() } },
                        today = today, banner = banner,
                        calendar = rememberCalendarHost(repository, reader.documents, studyDay, calendarDay, { calendarDay = null }, ::openReader) { id, pageId -> repository.markOpened(id, pageId); openNotebookId = id },
                        notebooks = homeNotebooks,
                        books = homeBooks,
                        bookCover = { id, modifier -> reader.documents.firstOrNull { it.id == id }?.let { doc ->
                            BookCover(doc, modifier, repository.library.folders.firstOrNull { it.id == doc.folderId && it.deletedAt == 0L }?.let { com.allient.folio.home.BookCloth.of(it.color) } ?: com.allient.folio.home.BookCloth.clothFor(doc.id)) } },
                        onOpenBook = ::openReader,
                        boards = homeBoards,
                        boardPreview = { id, modifier -> LiveBoardPreview(boardStore, id, homeBoards.firstOrNull { it.id == id }?.updatedAt ?: 0L, modifier) },
                        onOpenBoard = ::openBoard,
                        onNewBoard = { title -> boardScope.launch { val board = withContext(kotlinx.coroutines.Dispatchers.IO) { boardStore.create(title) }; refreshBoards(); openBoard(board.id) } },
                        onRenameBoard = { id, title -> boardScope.launch { withContext(kotlinx.coroutines.Dispatchers.IO) { boardStore.rename(id, title) }; refreshBoards() } },
                        onDeleteBoard = { id -> boardScope.launch { withContext(kotlinx.coroutines.Dispatchers.IO) { boardStore.delete(id) }; refreshBoards() } },
                        canvasOpeningZoom = canvasOpeningZoom, endlessPage = true,
                        onCanvasOpeningZoom = { canvasOpeningZoom = it; editorPreferences.edit().putFloat("canvas-opening-zoom", it).apply() },
                        onImportPdfNotebook = { folderId -> pendingNotebookFolderId = folderId; importPdfNotebook.launch(arrayOf("application/pdf", "application/epub+zip") + NOTEBOOK_ONLY_IMPORTS.values.distinct() +
                            // Android knows no type for an Anki deck, so files without one of their own can be picked too.
                            arrayOf("application/octet-stream", "application/zip")) },
                        onScan = if (canScanPaper(context)) { folderId -> pendingNotebookFolderId = folderId; scanPaper() } else null,
                        onImportBook = { folderId ->
                            pendingReaderFolderId = folderId
                            importBook.launch(arrayOf("application/pdf", "application/epub+zip"))
                        },
                        onMoveBook = { id, folder -> reader.moveDocument(id, folder) },
                        onFavoriteBook = { id, favorite -> reader.setFavorite(id, favorite) },
                        onTrash = { kind, ids ->
                            val now = System.currentTimeMillis()
                            when (kind) {
                                "note" -> repository.saveNotes(LibraryTrash.trashNotebooks(repository.notebooks, ids, now))
                                "book" -> ids.forEach { reader.trashDocument(it, now) }
                                "folder" -> repository.updateLibrary(ids.fold(repository.library) { library, id -> LibraryTrash.trashFolder(library, id, now) })
                            }
                        },
                        onRestore = { kind, id ->
                            when (kind) {
                                "note" -> repository.saveNotes(LibraryTrash.restoreNotebook(repository.notebooks, id))
                                "book" -> reader.restoreDocument(id)
                                "folder" -> repository.updateLibrary(LibraryTrash.restoreFolder(repository.library, id))
                            }
                        },
                        onDeleteForever = { kind, ids ->
                            when (kind) {
                                "note" -> repository.saveNotes(LibraryTrash.deleteNotebooksForever(repository.notebooks, ids))
                                "book" -> reader.deleteForever(ids)
                                "folder" -> {
                                    val (kept, library) = LibraryTrash.deleteFoldersForever(repository.notebooks, repository.library, ids)
                                    repository.saveAll(kept, library)
                                    reader.purgeTrash(System.currentTimeMillis(), 0, ids)
                                }
                            }
                        },
                        onEmptyTrash = {
                            val folderIds = repository.library.folders.filter { it.deletedAt > 0 }.map { it.id }.toSet()
                            val (kept, library) = LibraryTrash.deleteFoldersForever(repository.notebooks, repository.library, folderIds)
                            repository.saveAll(LibraryTrash.deleteNotebooksForever(kept, kept.filter { it.deletedAt > 0 }.map { it.id }.toSet()), library)
                            reader.deleteForever(reader.documents.filter { it.deletedAt > 0 }.map { it.id })
                            reader.purgeTrash(System.currentTimeMillis(), 0, folderIds)
                        },
                        // The usage-statistics choice lives in AppAnalytics (the first-run prompt can change it).
                        preferences = homePreferences.copy(shareUsageStats = AppAnalytics.collecting),
                        professionPromptReady = !AppAnalytics.choicePending,
                        onPreferencesChange = change@{
                            if (it.appLock != homePreferences.appLock) { changeLock(it.appLock); return@change }
                            if (it.shareUsageStats != AppAnalytics.collecting) AppAnalytics.setEnabled(it.shareUsageStats)
                            // Which field people pick (a fixed id such as "medical"; "general" is Skip, closing the dialog or Something else).
                            if (it.profession != homePreferences.profession && it.profession != Professions.UNSET)
                                AppAnalytics.event("profession_selected", "field" to it.profession, "source" to if (homePreferences.profession == Professions.UNSET) "first_run" else "preferences")
                            homePreferences = it; homeStore.write(it)
                            // Applying a language restarts the activity in it (the choice itself is stored by AppLocales).
                            if (it.language != AppLocales.choice(context)) (context as? android.app.Activity)?.let { activity -> AppLocales.choose(activity, it.language) }
                        },
                        now = System::currentTimeMillis,
                        formatDate = ::day,
                        appVersion = appVersion,
                        onBackAction = { homeBack = it },
                        settings = repository.library,
                        onSettingsChange = { settings ->
                            val before = repository.library.folders
                            repository.updateLibrary(settings)
                            // A new exam brings its cards forward, so none waits until after it.
                            if (settings.folders != before) beforeNewExams(repository.notebooks, before, settings.folders, studyDay).let { if (it != repository.notebooks) repository.saveNotes(it) }
                        },
                        isSaving = repository.isSaving,
                        onImport = { importDocument.launch(arrayOf("*/*")) },
                        onOpen = { id ->
                            repository.markOpened(id)
                            openNotebookId = id
                        },
                        onCreate = { name, template, folder, infiniteCanvas, paperColor, pageAspect, cover, done ->
                            val aspect = if (infiniteCanvas || pageAspect !in WIDE_PAGE_ASPECT_RANGE) 0f else pageAspect
                            fun create(first: NotebookPage, ownCover: String) {
                                val created = Notebook(title = name, pages = listOf(first), folderId = folder, openedAt = System.currentTimeMillis(), infiniteCanvas = infiniteCanvas, pageAspect = aspect).withCover(ownCover)
                                repository.saveNotes(listOf(created) + repository.notebooks)
                                AppAnalytics.event("notebook_created", "kind" to if (infiniteCanvas) "canvas" else "pages")
                                openNotebookId = created.id
                                done(true)
                            }
                            val own = if (infiniteCanvas) null else ownTemplates.find(template.removePrefix(NewNotePage.CUSTOM_PREFIX).takeIf { template.startsWith(NewNotePage.CUSTOM_PREFIX) } ?: "")
                            fun plain() = NotebookPage(template = if (template.startsWith(NewNotePage.CUSTOM_PREFIX) || (infiniteCanvas && !template.startsWith("inf-"))) "blank" else template, paperColor = if (infiniteCanvas) "" else paperColor)
                            if (own != null || NotebookCovers.ownImage(cover) != null) scope.launch {
                                try { create(if (own == null) plain() else NotebookPage(paperColor = paperColor).withTemplatePicture(withContext(Dispatchers.IO) { ownTemplates.copyFor(own, aspect) }), withContext(Dispatchers.IO) { coverFlow.templates.noteCover(cover) }) }
                                catch (error: CancellationException) { throw error }
                                catch (error: Exception) { importError = error.userMessage(resources, R.string.error_import_file); done(false) }
                                catch (error: OutOfMemoryError) { importError = resources.getString(R.string.error_import_file); done(false) }
                            } else create(plain(), cover)
                        },
                        onFavorite = { id -> repository.saveNotes(repository.notebooks.map { if (it.id == id) it.copy(favorite = !it.favorite) else it }) },
                        onMove = { id, folder -> repository.saveNotes(repository.notebooks.map { if (it.id == id) it.copy(folderId = folder) else it }) },
                        onRename = { id, title -> repository.saveNotes(repository.notebooks.map { if (it.id == id) it.copy(title = title, updatedAt = System.currentTimeMillis()) else it }) },
                        onCopy = { id -> repository.notebooks.firstOrNull { it.id == id }?.let { original ->
                            repository.saveNotes(listOf(original.duplicate(resources.getString(R.string.main_notebook_copy, original.title))) + repository.notebooks)
                        } },
                        onExport = { id, format -> repository.notebooks.firstOrNull { it.id == id }?.let { note ->
                            scope.launch {
                                try {
                                    val output = withContext(Dispatchers.IO) { when (format) {
                                        "png" -> files.exportPng(note, note.pages.firstOrNull { it.id == note.lastViewedPageId } ?: note.pages.first())
                                        "folio" -> files.exportBackup(note)
                                        else -> files.exportPdf(note)
                                    } }
                                    files.shareFile(output, when (format) { "png" -> "image/png"; "folio" -> "application/zip"; else -> "application/pdf" })
                                } catch (error: CancellationException) { throw error }
                                catch (error: Exception) { importError = error.userMessage(resources, R.string.main_export_failed) }
                            }
                        } },
                        onOpenSettings = { showSettings = true },
                        backups = { bottomSpace -> backupPage(null, bottomSpace) },
                        canLock = true,
                        onOpenPenSettings = { showPenSettings = true },
                        onOpenComputer = { showComputer = true },
                        onOpenBrowser = { browserShare.show(null) },
                        onOpenFolderSync = { showFolderSync = true },
                        onExportLibraryBackup = ::exportFullLibraryBackup,
                        templatePreview = { id, modifier -> NotebookPageThumbnail(NotebookPage(template = id), modifier) },
                        pagePreview = { id, paperColor, pageAspect, modifier ->
                            val own = if (id.startsWith(NewNotePage.CUSTOM_PREFIX)) ownTemplates.find(id.removePrefix(NewNotePage.CUSTOM_PREFIX)) else null
                            val page = remember(id, paperColor, pageAspect, own) {
                                if (own == null) NotebookPage(template = if (id.startsWith(NewNotePage.CUSTOM_PREFIX)) "blank" else id, paperColor = paperColor)
                                else runCatching { NotebookPage(paperColor = paperColor).withTemplatePicture(ownTemplates.fit(own, pageAspect)) }.getOrElse { NotebookPage(paperColor = paperColor) }
                            }
                            NotebookPageThumbnail(page, modifier, bordered = false, pageAspect = pageAspect.takeIf { it > 0f })
                        },
                        ownTemplates = ownFlow.api,
                        newNoteMemory = paperStore.read(), onNewNoteMemory = { change -> paperStore.update(change) },
                        colourPicker = { initial, onDismiss, onApply -> BrushColorPicker(initial, onDismiss, {}, paper = true, onNamedApply = onApply) },
                        coverPicker = { initial, onDismiss, onApply -> BrushColorPicker(initial, onDismiss, { onApply(it, "") }) },
                        ownCovers = remember(coverFlow.items) { com.allient.folio.home.OwnCovers(coverFlow.items.mapNotNull { coverFlow.templates.find(it.id)?.path }, onAdd = { coverFlow.api.onAdd(it, NewNotePage.DEFAULT_SIZE, false) },
                            onDelete = { coverFlow.api.onDelete(java.io.File(it).name) }) },
                        coverPicture = { path, modifier -> CoverPicture(path, modifier) },
                        onCover = { id, choice -> scope.launch {
                            try {
                                val kept = withContext(Dispatchers.IO) { coverFlow.templates.noteCover(choice) }
                                repository.saveNotes(repository.notebooks.map { if (it.id == id) it.withCover(kept).copy(updatedAt = System.currentTimeMillis()) else it })
                                AppAnalytics.event("cover_changed", "kind" to coverKind(kept))
                            } catch (error: CancellationException) { throw error }
                            catch (error: Exception) { importError = error.userMessage(resources, R.string.error_import_file) }
                        } },
                        whatsNew = whatsNew && openingDone && !repository.loading, onWhatsNewSeen = { homeStore.whatsNewSeen(); whatsNew = false },
                        thumbnail = { id, modifier -> notebooks.firstOrNull { it.id == id }?.let { note ->
                            (note.pages.firstOrNull { it.id == note.lastViewedPageId } ?: note.pages.firstOrNull())?.let { NotebookPageThumbnail(it, modifier, bordered = false, pageAspect = note.widePageAspect) }
                        } },
                    ) }
                } }
                else -> Column(Modifier.fillMaxSize()) { StudySessionBar(study, onNext = ::openStep); Box(Modifier.weight(1f)) {
                  val shown by androidx.compose.runtime.rememberUpdatedState(current)
                  androidx.compose.runtime.CompositionLocalProvider(LocalShareNote provides { browserShare.show(current.id) }) { NotebookEditor(
                    notebook = current,
                    repository = repository,
                    onBack = { openNotebookId = null },
                    onNavigateNotebook = { id, pageId ->
                        repository.notebooks.firstOrNull { it.id == id && it.deletedAt == 0L }?.let { target ->
                            repository.markOpened(id, pageId)
                            openNotebookId = id
                        }
                    },
                    onNotebookChange = { changed -> repository.saveNotes(repository.notebooks.map { if (it.id == changed.id) (if (shown.id == it.id) changed.keepingChangesSince(shown, it) else changed) else it }) },
                    saveError = repository.saveError,
                    startInFocusMode = homePreferences.startFullscreen,
                ) } } }
            }
            androidx.compose.animation.AnimatedVisibility(repository.loading || !openingDone, enter = androidx.compose.animation.EnterTransition.None,
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(300))) {
                FolioLoading(stringResource(R.string.main_opening),
                    Modifier.pointerInput(Unit) { awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false); openingDone = true } },
                    animated = animateLoading, onFinished = { openingDone = true })
            }
            if (importing) {
                Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
                    FolioDialogSurface {
                        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = FolioColors.Sage)
                            Text(stringResource(R.string.main_importing_document), Modifier.padding(top = 20.dp))
                            Text(stringResource(R.string.main_large_pdfs), Modifier.padding(top = 8.dp), fontSize = 12.sp, color = ChromeMuted)
                        }
                    }
                }
            }
            if (repository.backupOffer != null) AlertDialog(onDismissRequest = { repository.answerBackupOffer(false) },
                title = { Text(stringResource(R.string.restore_offer_title)) }, text = { Text(stringResource(R.string.restore_offer_text)) },
                confirmButton = { TextButton(onClick = { repository.answerBackupOffer(true) }) { Text(stringResource(R.string.restore_password_open)) } },
                dismissButton = { TextButton(onClick = { repository.answerBackupOffer(false) }) { Text(stringResource(R.string.editor_cancel)) } })
            repository.libraryPasswordPrompt?.let { LibraryPasswordDialog(it.wrong, repository::answerLibraryPassword) }
            repository.officeImportPrompt?.let { OfficeImportDialog(it.landscape, repository::answerOfficeImport) }
            repository.fontDownloadPrompt?.let { prompt -> FontDownloadDialog(prompt, repository::answerFontDownload) }
            ownFlow.Dialogs()
            coverFlow.Dialogs()
            if (showPenSettings) GlobalPenSettingsDialog { showPenSettings = false }
            // A phone's library has its places in a bar at the bottom: the sign stands above it.
            val signAbove = if (current == null && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 720) 80.dp else 0.dp
            BrowserShareUi(browserShare, signAbove, onComputer = { browserShare.stop(); browserShare.dismiss(); showComputer = true })
            ComputerLinkUi(computerLink, signAbove) { showComputer = true }
            SuggestionDialog(computerLink.desk)
            (importError ?: repository.importError ?: repository.audioError)?.let { message ->
                AlertDialog(onDismissRequest = { importError = null; repository.clearImportError(); repository.clearAudioError() }, title = { Text(stringResource(R.string.main_operation_failed)) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { importError = null; repository.clearImportError(); repository.clearAudioError() }) { Text(stringResource(R.string.main_ok)) } })
            }
            libraryRestoreComplete?.let { count ->
                AlertDialog(onDismissRequest = { libraryRestoreComplete = null }, title = { Text(stringResource(R.string.main_library_restored)) }, text = { Text(pluralStringResource(R.plurals.main_library_restored_message, count, count)) }, confirmButton = { TextButton(onClick = { libraryRestoreComplete = null }) { Text(stringResource(R.string.main_ok)) } })
            }
            reader.error?.let { message ->
                AlertDialog(onDismissRequest = { reader.error = null }, title = { Text(stringResource(R.string.main_reading_library)) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { reader.error = null }) { Text(stringResource(R.string.main_ok)) } })
            }
            if (showSmartBackupGuide) AlertDialog(onDismissRequest = { showSmartBackupGuide = false }, modifier = Modifier.testTag("smart-backup-guide"),
                title = { Text(stringResource(R.string.main_smart_backup_title)) },
                text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.main_smart_backup_intro))
                    Text(stringResource(R.string.main_smart_backup_step1))
                    Text(stringResource(R.string.main_smart_backup_step2))
                    Text(stringResource(R.string.main_smart_backup_step3))
                    Text(stringResource(R.string.main_smart_backup_footer), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } },
                confirmButton = { Button(onClick = { showSmartBackupGuide = false; openBackupFolderPicker(true) }, Modifier.testTag("smart-backup-choose-folder")) { Text(stringResource(R.string.main_choose_folder)) } },
                dismissButton = { TextButton(onClick = { showSmartBackupGuide = false }) { Text(stringResource(R.string.main_not_now)) } })
            if (!backupTab) backup.folderError?.let { message ->
                AlertDialog(onDismissRequest = { backup.clearFolderError() }, title = { Text(stringResource(R.string.main_smart_backups)) }, text = { Text(message) },
                    confirmButton = { TextButton(onClick = { backup.clearFolderError(); showSmartBackupGuide = true }) { Text(stringResource(R.string.main_try_again)) } },
                    dismissButton = { TextButton(onClick = { backup.clearFolderError() }) { Text(stringResource(R.string.main_close)) } })
            }
            backupExportMessage?.let { message ->
                AlertDialog(onDismissRequest = { backupExportMessage = null }, title = { Text(stringResource(R.string.main_library_backup)) }, text = { Text(message) },
                    confirmButton = { TextButton(onClick = { backupExportMessage = null }) { Text(stringResource(R.string.main_ok)) } })
            }
        }
        above()
    }
}

/** The password of a protected backup made on another device, or before the app was installed again. */
@Composable
private fun LibraryPasswordDialog(wrong: Boolean, onAnswer: (String?) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { onAnswer(null) }, title = { Text(stringResource(R.string.restore_password_title)) },
        text = { com.allient.folio.home.PasswordField(password, { password = it }, stringResource(R.string.restore_password_label), false, "restore-password", if (wrong) stringResource(R.string.error_backup_password) else null) },
        confirmButton = { TextButton(onClick = { onAnswer(password) }, Modifier.testTag("restore-password-open"), enabled = password.isNotEmpty()) { Text(stringResource(R.string.restore_password_open)) } },
        dismissButton = { TextButton(onClick = { onAnswer(null) }) { Text(stringResource(R.string.reader_cancel)) } })
}
/** The kind of cover for the statistics: never which picture. */
private fun coverKind(choice: String) = when { choice.isEmpty() -> "none"; NotebookCovers.ownImage(choice) != null -> "own"; NotebookCovers.artOf(choice) != null -> "drawing"; else -> "colour" }

/** An own cover picture, read on a worker; the cloth behind it shows until it is there. */
@Composable
private fun CoverPicture(path: String, modifier: Modifier) {
    val context = LocalContext.current
    val picture by androidx.compose.runtime.produceState(NotebookImageStore.get(path, context.filesDir, false, COVER_EDGE), path) {
        if (value == null) value = withContext(Dispatchers.IO) { NotebookImageStore.get(path, context.filesDir, true, COVER_EDGE) }
    }
    picture?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
}
private const val COVER_EDGE = 720

private fun isToday(time: Long): Boolean {
    val day = java.util.Calendar.getInstance().apply { timeInMillis = time }
    val today = java.util.Calendar.getInstance()
    return day.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) && day.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
}

/** A date in the app language's own order and words ("Thu, Nov 26", "jue, 26 nov"); AppLocales sets the default locale. */
private fun localDate(skeleton: String, time: Long): String {
    val locale = java.util.Locale.getDefault()
    return java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(java.util.Date(time))
}

private fun backupDate(resources: Resources, time: Long): String {
    val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(time))
    return if (isToday(time)) resources.getString(R.string.main_today_at, clock)
    else resources.getString(R.string.main_date_time, localDate("EEEMMMd", time), clock)
}

/** Sizes with the app language's decimal separator ("1,5 GB" in Spanish and Portuguese). */
internal fun formatBackupSize(resources: Resources, bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> resources.getString(R.string.main_size_gb, bytes / (1024.0 * 1024 * 1024))
    bytes >= 10L * 1024 * 1024 -> resources.getString(R.string.main_size_mb, (bytes / (1024 * 1024)).toInt())
    bytes >= 1024L * 1024 -> resources.getString(R.string.main_size_mb_decimal, bytes / (1024.0 * 1024))
    else -> resources.getString(R.string.main_size_kb, maxOf(1L, bytes / 1024).toInt())
}

/** "Last backup 12:41 · 3 versions · 84 MB". */
private fun backupStatus(resources: Resources, lastBackup: Long, versions: List<BackupVersion>): String {
    if (lastBackup <= 0) return resources.getString(R.string.main_not_backed_up)
    val clock = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(lastBackup))
    val time = if (isToday(lastBackup)) clock else resources.getString(R.string.main_day_time, localDate("MMMd", lastBackup), clock)
    return if (versions.isEmpty()) resources.getString(R.string.main_last_backup, time)
    else resources.getQuantityString(R.plurals.main_last_backup_versions, versions.size, time, versions.size, formatBackupSize(resources, versions.sumOf { it.size }))
}

/** The system's folder picker, for folders on this device only: Syncthing has to see the files. Backups may go to a cloud folder. */
private object LocalFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: android.content.Context, input: Uri?): android.content.Intent =
        super.createIntent(context, input).putExtra(android.content.Intent.EXTRA_LOCAL_ONLY, true)
}

/** True once this process has shown the opening animation. */
private var openingAnimationShown = false

/** Before the id of a folder whose cards are asked, where otherwise the id of a notebook stands. */
private const val REVIEW_FOLDER = "folder:"
