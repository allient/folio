package com.allient.folio

import com.allient.folio.home.examsOf
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.FilterChip
import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale
import kotlin.math.abs
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.material3.Switch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import android.content.Intent
import android.net.Uri
import android.media.MediaPlayer
import kotlinx.coroutines.delay

@Composable
internal fun NotebookEditor(
    notebook: Notebook,
    onBack: () -> Unit,
    onNotebookChange: (Notebook) -> Unit,
    repository: NotebookViewModel,
    onNavigateNotebook: (String, String?) -> Unit = { _, _ -> },
    saveError: String? = null,
    backLabel: String = stringResource(R.string.editor_back_to_notebooks),
    startInFocusMode: Boolean = false,
    /** Beside a book in the reader: the drawing area is a part of the screen, never the shape of a full page. */
    inSplitView: Boolean = false,
) {
    val context = LocalContext.current
    // Tags stay English whatever the app language (see rememberEnglishResources).
    val english = rememberEnglishResources()
    // Messages set from callbacks resolve through the configuration-aware resources, so they follow the app language.
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val preferences = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    // The bar no longer shows the notebook's name, so tabs (which do) come back once for anyone who hid them earlier.
    var showNoteTabs by remember {
        if (!preferences.getBoolean("noteTabsShownAgain", false))
            preferences.edit().putBoolean("showNoteTabs", true).putBoolean("noteTabsShownAgain", true).apply()
        mutableStateOf(preferences.getBoolean("showNoteTabs", true))
    }
    var closedNoteTabs by remember { mutableStateOf(preferences.getStringSet("closedNoteTabs", emptySet()).orEmpty().toSet()) }
    LaunchedEffect(notebook.id) {
        if (notebook.id in closedNoteTabs) {
            closedNoteTabs = closedNoteTabs - notebook.id
            preferences.edit().putStringSet("closedNoteTabs", closedNoteTabs).apply()
        }
    }
    // Tabs keep their position when selected; the saved order only grows at the end.
    val canvasSubtitle = stringResource(R.string.editor_kind_canvas)
    val notebookSubtitle = stringResource(R.string.editor_kind_notebook)
    val recentNotes = remember(repository.notebooks, notebook.id, closedNoteTabs, canvasSubtitle, notebookSubtitle) {
        val items = repository.notebooks.map { DocumentTab(it.id, it.title, if (it.infiniteCanvas) canvasSubtitle else notebookSubtitle, it.openedAt, it.deletedAt) }
        val previous = preferences.getString("noteTabOrder", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        val order = stableDocumentTabOrder(previous, items, notebook.id, closedNoteTabs)
        if (order != previous) preferences.edit().putString("noteTabOrder", order.joinToString("\n")).apply()
        order.mapNotNull { id -> items.firstOrNull { it.id == id } }
    }
    val files = remember { NotebookFiles(context) }
    val latestNotebook by rememberUpdatedState(notebook)
    val latestOnChange by rememberUpdatedState(onNotebookChange)
    var pageIndex by rememberSaveable(notebook.id) { mutableStateOf(notebook.pages.indexOfFirst { it.id == notebook.lastViewedPageId }.coerceAtLeast(0)) }
    val brushState = rememberBrushPresetsState(preferences, notebook.id)
    var selectedBrush by brushState::selected
    var previousPen by remember(notebook.id) { mutableStateOf(brushState.options.first()) }
    var showBrush by remember { mutableStateOf(false) }
    var showPages by remember { mutableStateOf(false) }
    // The page manager opened from Share, to tick the pages of a PDF.
    var choosingPages by remember { mutableStateOf(false) }
    var focusMode by remember { mutableStateOf(startInFocusMode) }
    var pageLayout by remember { mutableStateOf(preferences.getString("pageLayout", "Single Page") ?: "Single Page") }
    val effectivePageLayout = if (notebook.infiniteCanvas) "Infinite" else pageLayout
    var showPageBoundary by remember { mutableStateOf(preferences.getBoolean("showPageBoundary", false)) }
    var singleFingerSwipe by remember { mutableStateOf(preferences.getBoolean("singleFingerSwipe", true)) }
    var horizontalPageSwipe by remember { mutableStateOf(preferences.getBoolean("horizontalPageSwipe", true)) }
    var longPressSelectEnabled by remember { mutableStateOf(preferences.getBoolean("fingerHold", true)) }
    var pinchToZoom by remember { mutableStateOf(preferences.getBoolean("pinchToZoom", true)) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    val connectSheet = rememberConnectSheet()
    var templateCategory by rememberSaveable { mutableStateOf("General") }
    var applyTemplateToAll by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    /** Bare paper a finger is held on, whose menu shows. */
    val held = remember { HoldMenuState() }
    /** Where the note that is being added goes, when it was asked for there. */
    var noteAt by remember { mutableStateOf<Offset?>(null) }
    // The user's own templates (the New note library) and what adds one; its dialogs are composed once, below.
    val ownFlow = rememberOwnTemplatesFlow(files) { message = it }
    var busy by remember { mutableStateOf<String?>(null) }
    val recording = repository.recordingNotebookId == notebook.id && repository.recordingStatus != RecordingStatus.Idle
    var recordingElapsed by remember(notebook.id) { mutableStateOf(0L) }
    LaunchedEffect(repository.recordingStatus, notebook.id) {
        while (repository.recordingNotebookId == notebook.id && repository.recordingStatus != RecordingStatus.Idle) {
            recordingElapsed = repository.currentRecordingElapsedMillis()
            delay(250)
        }
    }
    var pendingExportPath by rememberSaveable { mutableStateOf<String?>(null) }
    var importKind by rememberSaveable { mutableStateOf<String?>(null) }
    var importPageId by rememberSaveable { mutableStateOf<String?>(null) }
    var importLayerId by rememberSaveable { mutableStateOf("ink") }
    // Your own template: for all pages, and the PDF (with its page count) waiting for a page to be chosen.
    var templateForAll by rememberSaveable { mutableStateOf(false) }
    var templatePdf by rememberSaveable { mutableStateOf<String?>(null) }
    var templatePdfPages by rememberSaveable { mutableIntStateOf(0) }
    // Waiting for a yes before own templates leave every page: a built-in paper id, or "" to only remove them.
    var confirmAllPages by rememberSaveable { mutableStateOf<String?>(null) }
    var pagePlacement by rememberSaveable { mutableStateOf("After") }
    var clipboard by remember { mutableStateOf(emptyList<InkStroke>()) }
    // Pictures and text boxes copied or cut; the editor holds one clipboard, so copying strokes clears this and vice versa.
    var objectClipboard by remember { mutableStateOf(ObjectClipboard()) }
    var textClipboard by remember { mutableStateOf("") }
    var actionPageId by remember { mutableStateOf<String?>(null) }
    var editingTextId by rememberSaveable { mutableStateOf<String?>(null) }
    // Corner of the tool chip (0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right); draggable so it never hides ink.
    var toolChipCorner by remember { mutableIntStateOf(preferences.getInt("tool-chip-corner", 2)) }
    var threshold by remember { mutableFloatStateOf(preferences.getFloat("threshold", defaultPressureProfile.threshold)) }
    var pressureCurveEnabled by remember { mutableStateOf(preferences.getBoolean("pressureCurveEnabled", true)) }
    var pressureCurve by remember { mutableStateOf(preferences.loadResponseCurve(CurveChannel.Pressure, defaultPressureCurve)) }
    var velocityCurveEnabled by remember { mutableStateOf(preferences.getBoolean("velocityCurveEnabled", false)) }
    var velocityCurve by remember { mutableStateOf(preferences.loadResponseCurve(CurveChannel.Velocity, defaultVelocityCurve, velocityCurveEnabled)) }
    var tiltCurveEnabled by remember { mutableStateOf(preferences.getBoolean("tiltCurveEnabled", false)) }
    var tiltCurve by remember { mutableStateOf(preferences.loadResponseCurve(CurveChannel.Tilt, defaultTiltCurve, tiltCurveEnabled)) }
    var profileName by remember { mutableStateOf(preferences.getString("profile", null) ?: defaultPressureProfile.name) }
    var fingerDrawing by remember { mutableStateOf(FingerDrawing.read(preferences)) }
    val laser = remember { LaserState(preferences) }
    var penButtons by remember { mutableStateOf(PenButtonSettings.read(preferences)) }
    LaunchedEffect(penButtons) { penButtons.save(preferences) }
    // The reader changes the same switch; follow it while this editor stays open.
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == FingerDrawing.KEY) fingerDrawing = FingerDrawing.read(prefs)
            if (key in PenButtonSettings.KEYS) penButtons = PenButtonSettings.read(prefs)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val wideDevice = LocalConfiguration.current.smallestScreenWidthDp >= 600
    var toolsPlace by remember { mutableStateOf(ToolsPlace.read(preferences, wideDevice)) }
    val railOnRight = toolsPlace == ToolsPlace.Right
    val toolsAtSide = toolsPlace.atSide
    val railFold = rememberRailFold(preferences)
    val railShown = toolsAtSide && !railFold.folded
    var railOrder by remember { mutableStateOf(readRailOrder(preferences)) }
    var toolbarTools by remember {
        mutableStateOf(initialToolbarTools(preferences.getStringSet("toolbarTools", null)?.toSet(), preferences.getBoolean("toolbarBlockToolsAdded", false),
            preferences.getBoolean("toolbarLaserAdded", false), preferences.getBoolean("toolbarPagesAdded", false), preferences.getBoolean("toolbarStudyAdded", false),
            preferences.getBoolean("toolbarStampsAdded", false), HomePreferencesStore.profession(context), preferences.getBoolean("toolbarBeautifyAdded", false), preferences.getBoolean("toolbarHideAdded", false), preferences.getBoolean("toolbarAskAdded", false)))
    }
    var mode by remember { mutableStateOf(CanvasMode.Write) }
    var shape by remember { mutableStateOf(ShapeKind.Rectangle) }
    var shapePicked by remember { mutableStateOf(false) }
    var rulerOn by remember { mutableStateOf(false) }
    var selectedBlockId by remember { mutableStateOf<String?>(null) }
    var tableDraft by remember { mutableStateOf(TableDraft()) }
    var cellSelection by remember { mutableStateOf<List<Int>?>(null) }
    var cellAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var zoomBox by remember { mutableStateOf<android.graphics.RectF?>(null) }
    var zoomPanelSize by remember { mutableStateOf(IntSize.Zero) }
    var shapeColor by remember { mutableIntStateOf(preferences.getInt("shapeColor", 0xFF252525.toInt())) }
    var shapeWidth by remember { mutableFloatStateOf(preferences.getFloat("shapeWidth", 3f).takeIf { it.isFinite() }?.coerceIn(.5f, 32f) ?: 3f) }
    var shapeLineStyle by remember { mutableStateOf(runCatching { ShapeLineStyle.valueOf(preferences.getString("shapeLineStyle", "Solid")!!) }.getOrDefault(ShapeLineStyle.Solid)) }
    var fillColor by remember { mutableIntStateOf(preferences.getInt("fillColor", 0xFF252525.toInt())) }
    var pageColorReceiver by remember { mutableStateOf<((Int) -> Unit)?>(null) }
    var colorReturnMode by remember { mutableStateOf(CanvasMode.Write) }
    var colorReturnSheet by remember { mutableStateOf<String?>(null) }
    var eraserMode by remember { mutableStateOf(runCatching { EraserMode.valueOf(preferences.getString("eraserMode", "Stroke")!!) }.getOrDefault(EraserMode.Stroke)) }
    var eraserWidth by remember { mutableFloatStateOf(preferences.getFloat("eraserWidth", 22f).coerceIn(4f, 80f)) }
    var eraseActiveLayerOnly by remember { mutableStateOf(preferences.getBoolean("eraseActiveLayerOnly", true)) }
    var unwritten by remember { mutableStateOf(emptySet<String>()) }
    var holdForShapes by remember { mutableStateOf(preferences.getBoolean("holdForShapes", false)) }
    var holds by rememberHoldGestures(preferences)
    val scribble = remember { ScribbleErase(preferences) }
    var straightHighlighter by remember { mutableStateOf(preferences.getBoolean("straightHighlighter", false)) }
    LaunchedEffect(holdForShapes, straightHighlighter) {
        preferences.edit().putBoolean("holdForShapes", holdForShapes).putBoolean("straightHighlighter", straightHighlighter).apply()
    }
    var autoReturnToPen by remember { mutableStateOf(preferences.getBoolean("autoReturnToPen", false)) }
    var lassoKind by remember { mutableStateOf(LassoKind.saved(preferences)) }
    var lassoAutoSwitch by remember { mutableStateOf(false) }
    var shapeFilled by remember { mutableStateOf(preferences.getBoolean("shapeFilled", false)) }
    var shapeFillColor by remember { mutableIntStateOf(preferences.getInt("shapeFillColor", 0xFFE5EFEC.toInt())) }
    var shapeBorderNone by remember { mutableStateOf(preferences.getBoolean("shapeBorderNone", false)) }
    val safeIndex = pageIndex.coerceIn(0, notebook.pages.lastIndex)
    val pageListState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
    // True while the fast-scroll handle is dragged: the page it lands on must not pull the list back.
    var fastScrolling by remember { mutableStateOf(false) }
    // The page a pen or finger just wrote on: it becomes the current one without the list moving to show it whole.
    var touchedPage by remember { mutableIntStateOf(-1) }
    // Scroll layout: one zoom and horizontal offset for every page (issue #13).
    var documentZoom by rememberSaveable { mutableFloatStateOf(1f) }
    var documentPanX by rememberSaveable { mutableFloatStateOf(0f) }
    val savedPage = notebook.pages[safeIndex]
    var page by rememberEditedPage(savedPage)
    var slideInPageId by remember { mutableStateOf<String?>(null) }
    val editingText = page.texts.firstOrNull { it.id == editingTextId }
    var undoStack by remember(savedPage.id) { mutableStateOf(emptyList<NotebookPage>()) }
    var redoStack by remember(savedPage.id) { mutableStateOf(emptyList<NotebookPage>()) }
    var activeLayer by remember(savedPage.id) { mutableStateOf(startLayer(savedPage.layers)) }
    var selectedIds by remember(savedPage.id) { mutableStateOf(emptySet<String>()) }
    var beautify by remember { mutableStateOf(preferences.getBoolean("liveBeautify", false)) }
    // Hide and reveal (StudyCovers): while studying, covers hide what is under them; the revealed ones last for this visit.
    var studying by rememberSaveable { mutableStateOf(false) }
    var revealedCovers by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun toggleCover(id: String) { revealedCovers = StudyCovers.toggled(revealedCovers.toSet(), id).toList() }
    // Stamps (Stamps.kt): the last group opened and the last ones placed, kept in the editor preferences.
    val profession = remember { HomePreferencesStore.profession(context) }
    var stampGroup by remember { mutableStateOf(preferences.getString("stampGroup", null).orEmpty()) }
    var recentStamps by remember { mutableStateOf(preferences.getString("recentStamps", null).orEmpty().split(',').filter { Stamps.byId(it) != null }) }
    // The notebook's drawing scale (DrawingScale, 1:n) for dimension lines; kept per notebook in the editor preferences.
    var drawingScale by remember(notebook.id) { mutableIntStateOf(preferences.getInt("drawing-scale-${notebook.id}", 1).takeIf { it in DrawingScale.scales } ?: 1) }
    // The timer (FocusTimer): the plan running, when it started and, while paused, when it stopped (elapsedRealtime).
    var timerPlan by rememberSaveable { mutableStateOf("") }
    var timerStart by rememberSaveable { mutableLongStateOf(0L) }
    var timerPaused by rememberSaveable { mutableLongStateOf(-1L) }
    // Flashcard review (SpacedRepetition): every cover is a card; the queue holds the ids still to ask, the first one asked now.
    var reviewQueue by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var reviewTotal by rememberSaveable { mutableIntStateOf(0) }
    var reviewAsked by rememberSaveable { mutableIntStateOf(0) }
    // The ink that was already there when the mode was turned on, or the notebook opened, is never rewritten.
    val beautifyHandled = remember(beautify, notebook.id) { notebook.pages.flatMapTo(HashSet()) { page -> page.strokes.map { it.id } } }
    fun setBeautify(on: Boolean) { beautify = on; preferences.edit().putBoolean("liveBeautify", on).apply() }
    var beautifyInk by remember { mutableStateOf(preferences.getBoolean("beautifyInk", false)) }
    // 0 is automatic: each piece is sized to its writing; any other number is one size for all of them.
    var beautifySize by remember { mutableFloatStateOf(preferences.getFloat("beautifySize", 0f)) }
    fun setBeautifySize(size: Float) { beautifySize = size; preferences.edit().putFloat("beautifySize", size).apply() }
    // The size the last piece got, so automatic sizes stay put while the writing is about as big.
    val beautifyLastSize = remember(beautify) { floatArrayOf(0f) }
    fun setBeautifyInk(on: Boolean) { beautifyInk = on; preferences.edit().putBoolean("beautifyInk", on).apply() }
    var selectedObjectId by remember(savedPage.id) { mutableStateOf<String?>(null) }
    var selectedObjectIsText by remember(savedPage.id) { mutableStateOf(false) }
    var activeAudio by remember(notebook.id) { mutableStateOf<NoteAttachment?>(null) }
    /** The recording whose text panel is open. */
    var lectureOf by rememberSaveable(notebook.id) { mutableStateOf<String?>(null) }
    var markerToDelete by remember { mutableStateOf<String?>(null) }
    var canvas by remember(savedPage.id) { mutableStateOf<InkCanvasView?>(null) }
    val zoomRatio = run {
        val w = canvas?.width ?: 0; val h = canvas?.height ?: 0
        if (w > 0 && h > 0 && zoomPanelSize.width > 0 && zoomPanelSize.height > 0) zoomPanelSize.height.toFloat() * w / (zoomPanelSize.width.toFloat() * h) else .5f
    }
    LaunchedEffect(zoomRatio) {
        zoomBox = zoomBox?.let { b -> android.graphics.RectF(b.left, b.top, b.right, b.top + b.width() * zoomRatio) }
    }
    var drawingViewportWidthPx by remember { mutableIntStateOf(0) }
    var drawingViewportHeightPx by remember { mutableIntStateOf(0) }
    // The mini browser beside the note takes a part of the screen too.
    val web = rememberWebPanel(preferences)
    val chat = LocalAssistant.current
    val beside = remember { BesideState(preferences) }
    val pageFrame = rememberPageFrame(preferences, notebook.widePageAspect, notebook.infiniteCanvas, focusMode, inSplitView || web.split || beside.noteId != null || chat?.open == true, drawingViewportWidthPx, drawingViewportHeightPx, endlessPage = InfinitePaper.fixedWidth(page.template))
    val pageAspect = pageFrame.aspect
    // Zoom → Fit replaces the usual width by the one that shows the whole page, or fills the view.
    val pageFit = remember { PageFitChoice(preferences) }
    val landscapePageWidthPx = PageFit.pageWidth(pageFit.fit, drawingViewportWidthPx, drawingViewportHeightPx, pageAspect, pageFrame.widthPx)
    val panelXdpi = context.resources.displayMetrics.xdpi
    var zoom by remember(savedPage.id) { mutableFloatStateOf(1f) }
    var viewportCenterX by remember(savedPage.id) { mutableFloatStateOf(.5f) }
    var viewportCenterY by remember(savedPage.id) { mutableFloatStateOf(.5f) }
    var pendingPin by remember { mutableStateOf<Offset?>(null) }
    var editingPin by remember { mutableStateOf<CanvasPin?>(null) }
    var pinName by remember { mutableStateOf("") }
    var pinMenu by remember { mutableStateOf<String?>(null) }
    val initialPin = remember(notebook.id) { notebook.pins.firstOrNull { it.id == notebook.lastViewedPageId } }
    // An infinite canvas with a page's width: it grows downward only.
    val endlessPage = notebook.infiniteCanvas && InfinitePaper.fixedWidth(page.template)
    var canvasOpeningZoom by remember { mutableFloatStateOf(preferences.getFloat("canvas-opening-zoom", 1f)) }
    LaunchedEffect(canvas, initialPin?.id) {
        val view = canvas ?: return@LaunchedEffect
        if (initialPin != null) view.jumpTo(initialPin.x, initialPin.y, initialPin.zoom)
        else if (notebook.infiniteCanvas && !endlessPage && canvasOpeningZoom != 1f) view.post { view.setZoom(canvasOpeningZoom) }
    }

    LaunchedEffect(threshold, pressureCurve, pressureCurveEnabled, velocityCurveEnabled, velocityCurve, tiltCurveEnabled, tiltCurve, profileName, fingerDrawing) {
        preferences.edit().putFloat("threshold", threshold)
            .putBoolean("pressureCurveEnabled", pressureCurveEnabled).putResponseCurve(CurveChannel.Pressure, pressureCurve)
            .putBoolean("velocityCurveEnabled", velocityCurveEnabled).putResponseCurve(CurveChannel.Velocity, velocityCurve)
            .putBoolean("tiltCurveEnabled", tiltCurveEnabled).putResponseCurve(CurveChannel.Tilt, tiltCurve)
            .putString("profile", profileName).putBoolean(FingerDrawing.KEY, fingerDrawing).apply()
    }
    LaunchedEffect(pageLayout, showPageBoundary, singleFingerSwipe) {
        preferences.edit().putString("pageLayout", pageLayout).putBoolean("showPageBoundary", showPageBoundary)
            .putBoolean("singleFingerSwipe", singleFingerSwipe).apply()
    }
    LaunchedEffect(pinchToZoom) { preferences.edit().putBoolean("pinchToZoom", pinchToZoom).apply() }
    LaunchedEffect(horizontalPageSwipe, longPressSelectEnabled) {
        preferences.edit().putBoolean("horizontalPageSwipe", horizontalPageSwipe).putBoolean("fingerHold", longPressSelectEnabled).apply()
    }
    LaunchedEffect(toolbarTools) { preferences.edit().putStringSet("toolbarTools", toolbarTools).putBoolean("toolbarBlockToolsAdded", true).putBoolean("toolbarLaserAdded", true).putBoolean("toolbarAskAdded", true).putBoolean("toolbarPagesAdded", true).putBoolean("toolbarStudyAdded", true).putBoolean("toolbarStampsAdded", true).putBoolean("toolbarBeautifyAdded", true).putBoolean("toolbarHideAdded", true).apply() }
    LaunchedEffect(eraserMode, eraserWidth, eraseActiveLayerOnly, autoReturnToPen) {
        preferences.edit().putString("eraserMode", eraserMode.name).putFloat("eraserWidth", eraserWidth)
            .putBoolean("eraseActiveLayerOnly", eraseActiveLayerOnly).putBoolean("autoReturnToPen", autoReturnToPen).apply()
    }
    LaunchedEffect(shapeColor, shapeWidth, shapeLineStyle, fillColor, lassoAutoSwitch, shapeFilled, shapeFillColor, shapeBorderNone) {
        preferences.edit().putInt("shapeColor", shapeColor).putFloat("shapeWidth", shapeWidth)
            .putString("shapeLineStyle", shapeLineStyle.name).putInt("fillColor", fillColor)
            .putBoolean("lassoAutoSwitch", lassoAutoSwitch)
            .putBoolean("shapeFilled", shapeFilled).putInt("shapeFillColor", shapeFillColor)
            .putBoolean("shapeBorderNone", shapeBorderNone).apply()
    }
    LaunchedEffect(selectedBrush, brushState.options) {
        if (!selectedBrush.eraser) previousPen = selectedBrush
        else if (brushState.options.none { it.presetId == previousPen.presetId }) previousPen = brushState.presets.first()
    }
    LaunchedEffect(selectedIds.isEmpty(), mode) {
        if (selectedIds.isEmpty() && mode == CanvasMode.MoveSelection) mode = CanvasMode.Lasso
    }
    LaunchedEffect(page.layers) {
        selectedIds = selectedIds.filter { id -> page.strokes.any { stroke -> stroke.id == id && page.layers.any { it.id == stroke.layerId && it.visible && !it.locked } } }.toSet()
        val objectLayer = if (selectedObjectIsText) page.texts.firstOrNull { it.id == selectedObjectId }?.layerId else page.images.firstOrNull { it.id == selectedObjectId }?.layerId
        if (selectedObjectId != null && page.layers.none { it.id == objectLayer && it.visible && !it.locked }) canvas?.deselectObject()
    }
    LaunchedEffect(notebook.id, savedPage.id) {
        val current = latestNotebook
        if (current.lastViewedPageId != savedPage.id && current.pages.any { it.id == savedPage.id }) {
            latestOnChange(current.copy(lastViewedPageId = savedPage.id))
        }
    }
    LaunchedEffect(savedPage) {
        if (page.layers.none { it.id == activeLayer }) activeLayer = startLayer(page.layers)
    }
    LaunchedEffect(effectivePageLayout, pageIndex, notebook.pages.size) {
        val viewport = pageListState.layoutInfo
        val dominantIndex = viewport.visibleItemsInfo.maxByOrNull { item ->
            (minOf(item.offset + item.size, viewport.viewportEndOffset) - maxOf(item.offset, viewport.viewportStartOffset)).coerceAtLeast(0)
        }?.index
        if (effectivePageLayout == "Scroll" && dominantIndex != safeIndex && !fastScrolling && touchedPage != safeIndex) {
            pageListState.animateScrollToItem(safeIndex)
        }
        touchedPage = -1
    }
    LaunchedEffect(effectivePageLayout, notebook.pages.size) {
        snapshotFlow {
            val viewport = pageListState.layoutInfo
            viewport.visibleItemsInfo.maxByOrNull { item ->
                (minOf(item.offset + item.size, viewport.viewportEndOffset) - maxOf(item.offset, viewport.viewportStartOffset)).coerceAtLeast(0)
            }?.index
        }.collect { visibleIndex ->
            if (effectivePageLayout == "Scroll" && visibleIndex != null && visibleIndex in notebook.pages.indices && pageIndex != visibleIndex && !web.settling && !beside.settling && chat?.settling != true) {
                pageIndex = visibleIndex
            }
        }
    }
    val tagReader = remember(notebook.id) { WritingTags() }
    val writingTags = remember(notebook.id, notebook.pages) { tagReader.of(notebook.pages) }
    fun replacePage(updated: NotebookPage) {
        val current = latestNotebook
        val kept = StickyFold.tidy(updated)
        latestOnChange(current.copy(updatedAt = System.currentTimeMillis(), pages = current.pages.map { if (it.id == kept.id) kept else it }))
    }
    fun applyPage(changed: NotebookPage) {
        // Lines leave room for the words written on them, whatever changed those words.
        val updated = StickyFold.tidy(canvas?.connect?.relabelled(page, changed) ?: changed)
        if (updated == page) return
        undoStack = (undoStack + page).takeLast(80); beside.last = false
        redoStack = emptyList()
        page = updated
        if (updated.layers.none { it.id == activeLayer }) activeLayer = startLayer(updated.layers)
        replacePage(updated)
    }
    /**
     * Moves a sticky note, with the ink, text and images resting on it, from [from] (the page as it is after the drag)
     * to the page [direction] away: to its top when going down, its bottom when going up. Both pages change in one save;
     * the note's own page gets an undo step. With no page there, the drag is kept as a plain move.
     */
    fun moveNoteToPage(before: NotebookPage, blockId: String, direction: Int, strokesOn: Set<String>, objectsOn: Set<String>) {
        // A folded note opens on the page it goes to.
        val waiting = StickyFold.contentOf(before, blockId); val from = StickyFold.open(before, blockId)
        val strokeIds = if (from === before) strokesOn else waiting; val objectIds = if (from === before) objectsOn else waiting
        val pages = latestNotebook.pages.map { if (it.id == page.id && from.id != page.id) page else if (it.id == from.id) from else it }
        val fromIndex = pages.indexOfFirst { it.id == from.id }
        val target = fromIndex + direction
        val block = from.blocks.firstOrNull { it.id == blockId }
        if (block == null || fromIndex < 0 || target !in pages.indices) { if (from.id == page.id) applyPage(from) else replacePage(from); return }
        val to = pages[target]
        val layer = to.layers.firstOrNull { it.id == block.layerId && it.visible && !it.locked }?.id ?: startLayer(to.layers)
        val newY = if (direction > 0) .02f else (1f - block.height - .02f).coerceAtLeast(0f)
        val dy = newY - block.y
        val movedStrokes = from.strokes.filter { it.id in strokeIds }.map { s -> s.copy(layerId = layer, points = s.points.map { it.copy(y = it.y + dy) }) }
        val movedTexts = from.texts.filter { it.id in objectIds }.map { it.copy(y = it.y + dy, layerId = layer) }
        val movedImages = from.images.filter { it.id in objectIds }.map { it.copy(y = it.y + dy, layerId = layer) }
        val left = from.copy(blocks = from.blocks.filterNot { it.id == blockId }, strokes = from.strokes.filterNot { it.id in strokeIds },
            texts = from.texts.filterNot { it.id in objectIds }, images = from.images.filterNot { it.id in objectIds })
        val arrived = to.copy(blocks = to.blocks + block.copy(y = newY, layerId = layer), strokes = to.strokes + movedStrokes,
            texts = to.texts + movedTexts, images = to.images + movedImages)
        if (from.id == page.id) { undoStack = (undoStack + page).takeLast(80); redoStack = emptyList() }
        val current = latestNotebook
        latestOnChange(current.copy(updatedAt = System.currentTimeMillis(), pages = pages.map { when (it.id) { left.id -> left; arrived.id -> arrived; else -> it } }))
        if (from.id == page.id) page = left
        selectedBlockId = null; sheet = null
        pageIndex = target
    }
    fun pickPageColor(receiver: (Int) -> Unit) {
        canvas?.flushInput()
        colorReturnMode = mode; colorReturnSheet = sheet; pageColorReceiver = receiver
        showBrush = false; focusMode = false; sheet = null; mode = CanvasMode.ColorPicker
    }
    fun save() { canvas?.flushInput(); replacePage(page) }
    /** One change to every page. It cannot be undone, so the open page's history is cleared. */
    fun changeAllPages(change: (NotebookPage) -> NotebookPage) {
        canvas?.flushInput()
        undoStack = emptyList(); redoStack = emptyList()
        val pages = latestNotebook.pages.map { change(if (it.id == page.id) page else it) }
        pages.firstOrNull { it.id == page.id }?.let { page = it }
        if (page.layers.none { it.id == activeLayer }) activeLayer = startLayer(page.layers)
        onNotebookChange(latestNotebook.copy(pages = pages, updatedAt = System.currentTimeMillis()))
    }
    /** Takes [tag] off the writing of every page, in one change; on the open page it is a step to undo. */
    fun untagWriting(tag: String) {
        canvas?.flushInput()
        val open = page.untagged(tag)
        if (open != page) { undoStack = (undoStack + page).takeLast(80); redoStack = emptyList(); page = open }
        val current = latestNotebook
        latestOnChange(current.copy(updatedAt = System.currentTimeMillis(), pages = current.pages.map { if (it.id == open.id) open else it.untagged(tag) }))
    }
    /** Puts [pages] after the open one, in one change, and turns to the first of them. */
    fun insertPagesAfter(pages: List<NotebookPage>) {
        canvas?.flushInput()
        val all = latestNotebook.pages.map { if (it.id == page.id) page else it }.toMutableList(); val at = all.indexOfFirst { it.id == page.id } + 1
        all.addAll(at, pages); onNotebookChange(latestNotebook.copy(pages = all, updatedAt = System.currentTimeMillis())); pageIndex = at
    }
    fun addPage(position: String = pagePlacement) {
        if (notebook.infiniteCanvas) { sheet = "pins"; return }
        canvas?.flushInput()
        val added = page.blankLike()
        val currentPages = notebook.pages.map { if (it.id == page.id) page else it }.toMutableList()
        val insertAt = when (position) { "Before" -> safeIndex; "Last Page" -> currentPages.size; else -> safeIndex + 1 }
        currentPages.add(insertAt.coerceIn(0, currentPages.size), added)
        onNotebookChange(notebook.copy(pages = currentPages, updatedAt = System.currentTimeMillis()))
        pageIndex = insertAt
    }
    /** Inserts a page with [template] at [position]; keeps unsaved edits of the current page. */
    fun insertTemplatePage(template: String, position: String, navigate: Boolean = true, added: NotebookPage = NotebookPage(template = template, paperColor = page.paperColor)): NotebookPage {
        canvas?.flushInput()
        val currentPages = latestNotebook.pages.map { if (it.id == page.id) page else it }.toMutableList()
        val insertAt = when (position) { "Before" -> safeIndex; "Last Page" -> currentPages.size; else -> safeIndex + 1 }.coerceIn(0, currentPages.size)
        currentPages.add(insertAt, added)
        onNotebookChange(latestNotebook.copy(pages = currentPages, updatedAt = System.currentTimeMillis()))
        if (navigate) { slideInPageId = added.id; pageIndex = insertAt }
        return added
    }
    // Single-page layout: the page follows a sideways drag. Released past the threshold it slides to the next or previous
    // page; on the last page, dragging left reveals "Release to add page" and adds one.
    val pageShift = remember { Animatable(0f) }
    var pageTurning by remember { mutableStateOf(false) }
    // Counts page turns, so an older turn's cleanup never clears the preview of a newer one.
    // The Scroll layout keeps its own zoom, of which 1 fills the width.
    fun scrollFit(fit: String) = PageFit.pageWidth(fit, drawingViewportWidthPx, drawingViewportHeightPx, pageAspect, 0)
        .let { if (it > 0 && drawingViewportWidthPx > 0) (it.toFloat() / drawingViewportWidthPx).coerceIn(.25f, 1f) else 1f }
    fun zoomDocument(value: Float) {
        documentZoom = value; zoom = value; documentPanX = drawingViewportWidthPx * (1f - value) / 2f
        pageListState.requestScrollToItem(safeIndex)
    }
    if (effectivePageLayout == "Scroll") FollowPageFit(if (drawingViewportWidthPx > 0) scrollFit(pageFit.fit) else null, { documentZoom }, ::zoomDocument)
    fun resetZoom() { if (effectivePageLayout == "Scroll") { canvas?.flushInput(); zoomDocument(scrollFit(pageFit.fit)) } else canvas?.resetViewport() }
    fun fitPage(next: String) {
        pageFit.toggle(next)
        resetZoom() // in the Single Page layout the page then follows its new usual size
        val taller = if (pageFit.fit == PageFit.HEIGHT) PageFit.heightZoom(drawingViewportWidthPx, drawingViewportHeightPx, pageAspect) else 1f
        if (taller > 1f) { if (effectivePageLayout == "Scroll") zoomDocument(taller.coerceAtMost(5f)) else canvas?.setZoom(taller) }
    }
    val pageTurnCount = remember { intArrayOf(0) }
    val minTurnPx = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.toPx() }
    val pageTurnThresholdPx = maxOf(minTurnPx, drawingViewportWidthPx * .22f)
    // Neighbour pages are rendered ahead as full-quality snapshots, so the sliding preview matches the real page.
    val snapshotPages = effectivePageLayout == "Single Page"
    val snapshotContext = androidx.compose.ui.platform.LocalContext.current
    // Previews have the page's real shape (landscape: portrait width, centred; split screen: full width, taller), so the
    // sliding page looks like the canvas that replaces it.
    val snapshotPageWidth = if (landscapePageWidthPx > 0) landscapePageWidthPx else drawingViewportWidthPx
    val snapshotPageHeight = if (pageAspect > 0f) (snapshotPageWidth * pageAspect).toInt() else drawingViewportHeightPx
    val pendingPage = remember(page.template, page.paperColor, page.templatePictures(), notebook.pages.size) { page.blankLike() } // the page a swipe past the end adds
    val previousSnapshot by rememberPageSnapshot(if (snapshotPages) notebook.pages.getOrNull(safeIndex - 1) else null, drawingViewportWidthPx, drawingViewportHeightPx, snapshotContext.filesDir, snapshotPageWidth, snapshotPageHeight)
    val nextSnapshot by rememberPageSnapshot(if (snapshotPages) (notebook.pages.getOrNull(safeIndex + 1) ?: pendingPage) else null, drawingViewportWidthPx, drawingViewportHeightPx, snapshotContext.filesDir, snapshotPageWidth, snapshotPageHeight)
    var addingPage by remember { mutableStateOf(false) }
    var landingSnapshot by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var lastDrag by remember { mutableStateOf(0f to 0L) }
    var dragVelocity by remember { mutableStateOf(0f) } // px per ms, negative = toward the next page
    val flickMinPx = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
    // Grey gutter between two pages while they slide, so the page edges are easy to see.
    val pageGapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
    // Scroll layout: pulling up past the last page reveals "Release to add page", like the Single Page swipe.
    var scrollAddPull by remember { mutableFloatStateOf(0f) }
    val scrollAddThresholdPx = maxOf(with(androidx.compose.ui.platform.LocalDensity.current) { 120.dp.toPx() }, drawingViewportHeightPx * .22f)
    fun pullPastEnd(left: Float): Float {
        if (notebook.infiniteCanvas || left <= 0f || pageListState.canScrollForward) return 0f
        scrollAddPull = (scrollAddPull + left * .5f).coerceAtMost(scrollAddThresholdPx * 1.5f)
        return left
    }
    /** Moves the page list by [delta] (positive = toward later pages); past the end it pulls the add-page reveal. */
    fun scrollPages(delta: Float) {
        if (scrollAddPull > 0f && delta < 0f) {
            val back = maxOf(delta, -scrollAddPull)
            scrollAddPull += back
            if (delta - back != 0f) pageListState.dispatchRawDelta(delta - back)
            return
        }
        pullPastEnd(delta - pageListState.dispatchRawDelta(delta))
    }
    fun releaseScrollPull() {
        val pull = scrollAddPull
        if (pull <= 0f) return
        if (pull >= scrollAddThresholdPx) {
            addPage("Last Page")
            val target = latestNotebook.pages.size
            // The list shows the new page one frame later; scroll to it then (the visible-page tracker would keep the old one).
            scope.launch {
                snapshotFlow { pageListState.layoutInfo.totalItemsCount }.first { it > target }
                pageListState.animateScrollToItem(target)
            }
        }
        scope.launch { androidx.compose.animation.core.animate(pull, 0f, animationSpec = tween(220, easing = FastOutSlowInEasing)) { value, _ -> scrollAddPull = value } }
    }
    val scrollPullConnection = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
            if (scrollAddPull <= 0f || available.y <= 0f) return Offset.Zero
            val back = minOf(available.y, scrollAddPull)
            scrollAddPull -= back
            return Offset(0f, back)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset =
            if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) Offset(0f, -pullPastEnd(-available.y)) else Offset.Zero
        override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity =
            if (scrollAddPull > 0f) { releaseScrollPull(); available } else androidx.compose.ui.unit.Velocity.Zero
    }
    fun onPageDrag(dx: Float, released: Boolean) {
        if (pageTurning || notebook.infiniteCanvas) return
        val width = drawingViewportWidthPx.toFloat().coerceAtLeast(1f)
        val canPrevious = safeIndex > 0
        val now = System.currentTimeMillis()
        if (!released) {
            val (previousDx, previousTime) = lastDrag
            if (previousTime > 0L && now > previousTime) dragVelocity = dragVelocity * .4f + (dx - previousDx) / (now - previousTime) * .6f
            lastDrag = dx to now
            // Leftward is always allowed (next page or add page); rightward on the first page only stretches a little.
            val shift = if (dx < 0f || canPrevious) dx else dx * .25f
            scope.launch { pageShift.snapTo(shift.coerceIn(-width - pageGapPx, width + pageGapPx)) }
            return
        }
        val velocity = if (now - lastDrag.second < 120L) dragVelocity else 0f
        lastDrag = 0f to 0L; dragVelocity = 0f
        val atLast = safeIndex >= latestNotebook.pages.lastIndex
        // A quick flick turns the page too; on the last page, adding a page needs the full "Release to add page" pull.
        val forward = dx <= -pageTurnThresholdPx || (!atLast && dx < -flickMinPx && velocity < -.6f)
        val backward = canPrevious && (dx >= pageTurnThresholdPx || (dx > flickMinPx && velocity > .6f))
        scope.launch {
            val turn = ++pageTurnCount[0]
            pageTurning = true
            try {
                if (forward || backward) {
                    val direction = if (forward) -1f else 1f
                    canvas?.flushInput()
                    val newPage = if (forward && atLast) pendingPage.also { addingPage = true } else null
                    // Slide the current page out and the preview fully in, then swap in the real page at the same spot.
                    val remaining = (width - kotlin.math.abs(pageShift.value)) / width
                    pageShift.animateTo(direction * (width + pageGapPx), tween((140 + 200 * remaining).toInt(), easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                    val target = when {
                        backward -> safeIndex - 1
                        newPage == null -> safeIndex + 1
                        else -> latestNotebook.pages.size.also { insertTemplatePage(page.template, "Last Page", navigate = false, added = newPage) }
                    }
                    landingSnapshot = if (forward) nextSnapshot else previousSnapshot
                    pageIndex = target
                    pageShift.snapTo(0f)
                    addingPage = false
                    // The new page is in place: accept the next swipe now instead of after the preview cleanup below
                    // (swipes arriving while pageTurning is set are dropped, which made quick page flipping miss turns).
                    pageTurning = false
                    delay(160) // the new canvas has drawn by now; drop the preview underneath it
                    if (pageTurnCount[0] == turn) landingSnapshot = null
                } else pageShift.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = .85f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium))
            } finally { if (pageTurnCount[0] == turn) { pageTurning = false; addingPage = false } }
        }
    }
    fun openToolPanel(name: String) {
        laser.endFor(name)
        if (notebook.infiniteCanvas && name in listOf("templates", "page layout", "page+", "pages")) { sheet = "pins"; return }
        if (mode == CanvasMode.Shape || mode == CanvasMode.Fill || mode == CanvasMode.Pan || mode == CanvasMode.Cover) {
            canvas?.flushInput(); mode = CanvasMode.Write; selectedIds = emptySet()
        }
        sheet = name
    }
    fun undo() {
        canvas?.flushInput(); beside.canvas?.flushInput()
        if (beside.undoes(undoStack.isNotEmpty())) beside.undo() else if (undoStack.isNotEmpty()) {
            beside.last = false; redoStack = redoStack + page; page = undoStack.last().withReviewsOf(page); undoStack = undoStack.dropLast(1); selectedIds = emptySet(); if (page.layers.none { it.id == activeLayer }) activeLayer = startLayer(page.layers); replacePage(page)
        }
    }
    fun redo() {
        canvas?.flushInput(); beside.canvas?.flushInput()
        if (beside.redoes(redoStack.isNotEmpty())) beside.redo() else if (redoStack.isNotEmpty()) {
            beside.last = false; undoStack = (undoStack + page).takeLast(80); page = redoStack.last().withReviewsOf(page); redoStack = redoStack.dropLast(1); selectedIds = emptySet(); if (page.layers.none { it.id == activeLayer }) activeLayer = startLayer(page.layers); replacePage(page)
        }
    }
    fun updateBrush(brush: BrushStyle) { brushState.update(brush); mode = CanvasMode.Write }
    fun deleteBrush() { if (brushState.delete()) mode = CanvasMode.Write }
    fun stopRecording() {
        canvas?.flushInput()
        repository.stopRecording(notebook.id)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val endForegroundInput by rememberUpdatedState({
        canvas?.flushInput()
        repository.stopRecording(notebook.id)
    })
    DisposableEffect(lifecycle, repository, notebook.id) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) endForegroundInput() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); endForegroundInput() }
    }
    DisposableEffect(savedPage.id) { onDispose { canvas?.flushInput() } }
    fun startRecording() {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            activeAudio = null
            repository.startRecording(notebook.id, page.id, activeLayer)
            sheet = null
        }
    }
    fun nextMarkerPosition(): Pair<Float, Float> {
        val index = page.texts.count { it.kind != "plain" }
        return (.10f + (index % 2) * .45f) to (.13f + (index / 2) * .09f).coerceAtMost(.86f)
    }
    fun openEmbedded(text: InkText) {
        when (text.kind) {
            "link-note" -> { canvas?.flushInput(); onNavigateNotebook(text.target, null) }
            "link-web" -> runCatching {
                val uri = Uri.parse(webAddress(text.target) ?: text.target)
                require(uri.scheme == "http" || uri.scheme == "https")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }.onFailure { message = resources.getString(R.string.editor_error_open_website) }
            "link-file" -> notebook.attachments.firstOrNull { it.id == text.target }?.let { attachment ->
                runCatching { files.openAttachment(attachment) }.onFailure { message = resources.getString(R.string.editor_error_open_file) }
            } ?: run { message = resources.getString(R.string.editor_error_file_missing) }
            "audio" -> activeAudio = notebook.attachments.firstOrNull { it.id == text.target }
                ?: run { message = resources.getString(R.string.editor_error_recording_missing); null }
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else message = resources.getString(R.string.editor_error_microphone_permission)
    }
    val saveDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val file = pendingExportPath?.let(::File); pendingExportPath = null
        if (uri != null && file != null) scope.launch {
            busy = resources.getString(R.string.editor_busy_saving_document)
            try { withContext(Dispatchers.IO) { files.writeToUri(file, uri) } }
            catch (error: Exception) { message = error.userMessage(resources, R.string.editor_error_save_document) }
            finally { busy = null }
        }
    }
    /** [only]: the pages of the PDF, in the notebook's order; null for all of them. */
    fun export(kind: String, share: Boolean = false, only: Set<String>? = null) {
        sheet = null
        canvas?.flushInput()
        val exportedPage = page
        val current = latestNotebook
        val snapshot = current.copy(pages = current.pages.map { if (it.id == exportedPage.id) exportedPage else it }.filter { only == null || it.id in only })
        if (snapshot.pages.isEmpty()) return
        scope.launch {
            busy = resources.getString(R.string.editor_busy_preparing, kind.uppercase())
            try {
                val output = withContext(Dispatchers.IO) { when (kind) {
                    "pdf" -> files.exportPdf(if (only == null) snapshot else snapshot.copy(pages = snapshot.pages.filter { it.id in only })); "png" -> files.exportPng(snapshot, exportedPage); else -> files.exportBackup(snapshot)
                } }
                AppAnalytics.event("notebook_exported", "format" to kind)
                if (share) files.shareFile(output, when(kind) { "pdf" -> "application/pdf"; "png" -> "image/png"; else -> "application/octet-stream" })
                else { pendingExportPath = output.absolutePath; saveDocument.launch(output.name) }
            } catch (error: Exception) { message = error.userMessage(resources, R.string.editor_error_export) }
            finally { busy = null }
        }
    }
    /** An image, or a one-page PDF, is applied at once; a longer PDF first asks which page. */
    fun chooseTemplate(uri: android.net.Uri, pageId: String) {
        scope.launch {
            try {
                val count = withContext(Dispatchers.IO) { if (files.isPdf(uri)) files.pdfPageCount(uri) else 1 }
                if (count == 1) repository.importTemplate(uri, notebook.id, pageId, 0, templateForAll)
                else { importPageId = pageId; templatePdfPages = count; templatePdf = uri.toString() }
            } catch (error: kotlinx.coroutines.CancellationException) { throw error }
            catch (error: Exception) { message = error.userMessage(resources, R.string.error_import_file) }
            catch (error: OutOfMemoryError) { message = resources.getString(R.string.error_import_file) }
        }
    }
    /** Half the page wide, in the middle of what's on screen. */
    fun pictureDrop(): ImageDrop {
        val pageShape = if (notebook.infiniteCanvas) 1.6f else canvas?.pageAspect?.takeIf { it > 0f } ?: pageAspect.takeIf { it > 0f } ?: 1.6f
        val center = canvas?.shownCenter()
        return ImageDrop(center?.x ?: viewportCenterX, center?.y ?: viewportCenterY, 1f / pageShape)
    }
    /** A YouTube video: its picture on the page, asked of YouTube now, plays there. */
    fun addVideo(video: VideoLink) {
        val pageId = page.id; val layer = activeLayer; val drop = pictureDrop(); sheet = null
        scope.launch {
            val picture = try { withContext(Dispatchers.IO) { WebPictures.fetch(context, video.picture, null) } } catch (error: kotlinx.coroutines.CancellationException) { throw error }
                // Offline, or a video YouTube has no picture of: a plain one stands for it.
                catch (_: Exception) { Uri.EMPTY }
            repository.importIntoNotebook(picture, notebook.id, "video", pageId, layer, drop, video.address)
        }
    }
    val insertFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val target = importKind
            val destinationId = importPageId
            val destinationLayer = importLayerId
            importKind = null; importPageId = null; sheet = null
            if (target == "template" && destinationId != null) chooseTemplate(uri, destinationId)
            else if (target == "video") repository.importIntoNotebook(uri, notebook.id, target, destinationId, destinationLayer, pictureDrop())
            else if (target != null) repository.importIntoNotebook(uri, notebook.id, target, destinationId, destinationLayer)
        }
    }
    // Take photo: the camera writes a file, which is shrunk off the main thread and then imported like any picture.
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val destinationId = importPageId
        val destinationLayer = importLayerId
        val wanted = importKind == "photo"
        importKind = null; importPageId = null
        if (taken && wanted) scope.launch {
            val photo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CameraCapture.compressed(context) }
            // Half the page wide, in the middle of what's on screen (like a dragged-in picture), not the whole page.
            // ImageDrop takes the page's width / height; the canvas reports height / width.
            val pageShape = if (notebook.infiniteCanvas) 1.6f else canvas?.pageAspect?.takeIf { it > 0f } ?: pageAspect.takeIf { it > 0f } ?: 1.6f
            if (photo != null) repository.importIntoNotebook(photo, notebook.id, "image", destinationId, destinationLayer,
                ImageDrop(viewportCenterX, viewportCenterY, 1f / pageShape))
            else message = resources.getString(R.string.editor_error_camera)
        }
    }
    // Scanned pages become pages at the end; an infinite canvas has no pages, so it gets one picture in the middle of the view.
    val scanPaper = rememberDocumentScanner(pageLimit = if (notebook.infiniteCanvas) 1 else 0, onUnavailable = { message = it }, onScanned = { scan ->
        if (!notebook.infiniteCanvas) scan.pdf?.let { repository.importIntoNotebook(it, notebook.id, "pdf", null, activeLayer) }
        else scan.pictures.firstOrNull()?.let { repository.importIntoNotebook(it, notebook.id, "image", page.id, activeLayer, ImageDrop(viewportCenterX, viewportCenterY, 1f / 1.6f)) }
    })
    val importNotice = repository.editorImportNotice
    LaunchedEffect(importNotice?.token, notebook.id) {
        if (importNotice != null && importNotice.notebookId == notebook.id) {
            if (importNotice.kind == "pdf" || importNotice.kind == "page-image") pageIndex = latestNotebook.pages.indexOfFirst { it.id == importNotice.pageId }.coerceAtLeast(0)
            if (importNotice.kind == "template" && importNotice.previousPage == null) { undoStack = emptyList(); redoStack = emptyList() } // applied to all pages
            if (importNotice.kind in listOf("image", "template") && importNotice.pageId == page.id && importNotice.previousPage != null) {
                undoStack = (undoStack + importNotice.previousPage).takeLast(80)
                redoStack = emptyList()
            }
            // A dropped image is selected in the current tool, like a new sticker: drag to move, handles to resize and rotate.
            if (importNotice.kind == "image" && importNotice.pageId == page.id) importNotice.selectImageIds.lastOrNull()?.let { id ->
                selectedBlockId = null; sheet = null; canvas?.post { canvas?.selectObject(id, isText = false) }
            }
            if (importNotice.skippedPages > 0) message = resources.getString(R.string.editor_template_skipped, importNotice.skippedPages)
            repository.consumeEditorImport(importNotice.token)
        }
    }
    // The page manager's cards can keep an earlier composition's functions (function references compare equal), so these
    // read only live state: [latestNotebook] and [pageIndex]. Ink is flushed into the notebook before the manager opens.
    fun openPageId(note: Notebook) = note.pages[pageIndex.coerceIn(0, note.pages.lastIndex)].id
    /** Saves a new page order or an inserted page, and opens the page [open]. */
    fun changePages(changed: Notebook, open: String) {
        latestOnChange(changed.copy(updatedAt = System.currentTimeMillis()))
        pageIndex = changed.pages.indexOfFirst { it.id == open }.coerceAtLeast(0)
    }
    /** Moves a page to position [to] (the page manager's drag and Move earlier/later); the open page stays open. */
    fun movePage(id: String, to: Int) {
        val current = latestNotebook
        val moved = current.withPageMoved(id, to)
        if (moved !== current) changePages(moved, openPageId(current))
    }
    fun pageAction(id: String, action: String) {
        val current = latestNotebook
        if (current.infiniteCanvas) { sheet = "pins"; return }
        val index = current.pages.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = current.pages[index]
        when (action) {
            "outline" -> { actionPageId = id; draft = target.outline; sheet = "outline" }
            "delete" -> { if (current.pages.size > 1) { actionPageId = id; sheet = "delete page" } }
            "duplicate" -> {
                val copied = target.copy(id = UUID.randomUUID().toString(), day = 0, strokes = target.strokes.map { it.copy(id = UUID.randomUUID().toString()) }, texts = target.texts.map { it.copy(id = UUID.randomUUID().toString()) }, images = target.images.map { it.copy(id = UUID.randomUUID().toString()) })
                changePages(current.withPageInserted(index + 1, copied), copied.id)
            }
            "move-up" -> movePage(id, index - 1)
            "move-down" -> movePage(id, index + 1)
            // The new page has the paper of the page it is added next to, and becomes the open one, as with Add page.
            "insert-before", "insert-after" -> {
                val added = target.blankLike()
                changePages(current.withPageInserted(if (action == "insert-before") index else index + 1, added), added.id)
            }
        }
    }
    fun editableLayer(id: String) = page.layers.any { it.id == id && it.visible && !it.locked }
    fun requireEditableLayer(): Boolean {
        if (editableLayer(activeLayer)) return true
        message = resources.getString(R.string.editor_error_choose_layer); return false
    }
    fun dropImage(uri: android.net.Uri, pageId: String, point: Offset, pageAspect: Float): Boolean {
        if (!requireEditableLayer()) return false
        repository.importIntoNotebook(uri, notebook.id, "image", pageId, activeLayer, ImageDrop(point.x, point.y, pageAspect))
        return true
    }
    /** A page-normalised rectangle of [width] centred on the current view; [aspect] is on-screen height / width. */
    fun placeBlock(width: Float, aspect: Float): android.graphics.RectF {
        val cw = (canvas?.width ?: 1).coerceAtLeast(1).toFloat()
        val documentHeight = if (notebook.infiniteCanvas) cw * 1.6f else cw * (canvas?.pageAspect ?: 1f)
        val height = (width * cw * aspect / documentHeight).coerceIn(.04f, 1f)
        var x = viewportCenterX - width / 2f; var y = viewportCenterY - height / 2f
        if (!notebook.infiniteCanvas) { x = x.coerceIn(0f, (1f - width).coerceAtLeast(0f)); y = y.coerceIn(0f, (1f - height).coerceAtLeast(0f)) }
        else if (endlessPage) { x = x.coerceIn(0f, (1f - width).coerceAtLeast(0f)); y = y.coerceAtLeast(0f) }
        return android.graphics.RectF(x, y, x + width, y + height)
    }
    /** A z just in front of the active layer's items under the ink, so a new sticker or note lands on top of them. */
    fun frontUnderInk(): Float = PageOrder.objects(page, activeLayer).map { PageOrder.z(it) }.filter { it < PageOrder.INK }.maxOrNull()
        ?.let { (it + PageOrder.INK) / 2f } ?: 0f
    fun addBlock(added: InkBlock) {
        canvas?.flushInput()
        val block = added.copy(z = frontUnderInk())
        applyPage(page.copy(blocks = page.blocks + block)); selectedBlockId = block.id; selectedIds = emptySet(); sheet = null
        // Tables open in Arrange mode for cell editing; sticky notes stay selected in the current tool, like a new shape.
        if (block.kind == InkBlock.Table) mode = CanvasMode.Objects else canvas?.selectBlock(block.id)
    }
    fun updateBlock(change: (InkBlock) -> InkBlock) { applyPage(page.copy(blocks = page.blocks.map { if (it.id == selectedBlockId) change(it) else it })) }
    fun addTable() {
        if (!requireEditableLayer()) return
        val box = placeBlock(.62f, tableDraft.rows * .5f / tableDraft.columns)
        addBlock(newTable(tableDraft, box.left, box.top, box.width(), box.height(), activeLayer))
    }
    /** Cover mode: drag boxes over what to hide; a pen, Done or another tool ends it. */
    fun showCard(id: String) {
        val index = latestNotebook.pages.indexOfFirst { p -> p.blocks.any { it.id == id } }
        if (index >= 0 && index != pageIndex) { canvas?.flushInput(); pageIndex = index }
    }
    fun startReview(due: List<String>) {
        canvas?.flushInput(); laser.on = false; selectedIds = emptySet()
        if (mode == CanvasMode.Cover) mode = CanvasMode.Write
        reviewQueue = due; reviewTotal = due.size; reviewAsked = 1; reviewing = true
        studying = true; revealedCovers = emptyList(); sheet = null
        showCard(due.first())
    }
    fun endReview() {
        reviewing = false; reviewQueue = emptyList(); studying = false; revealedCovers = emptyList()
    }
    /** Saves the card's next review without an undo step: a rating is not an edit of the page. */
    fun setCoverReview(id: String, review: String) {
        val owner = latestNotebook.pages.firstOrNull { p -> p.blocks.any { it.id == id } } ?: return
        val base = if (owner.id == page.id) page else owner
        val updated = base.copy(blocks = base.blocks.map { if (it.id == id) it.copy(review = review) else it })
        if (owner.id == page.id) page = updated
        replacePage(updated)
    }
    fun cardLatest(id: String) = SpacedRepetition.beforeExam(repository.library.folders.examsOf(notebook.folderId, studyToday()), studyToday(), id)
    fun gradeCard(grade: SpacedRepetition.Grade) {
        val id = reviewQueue.firstOrNull() ?: return
        val today = studyToday()
        val block = latestNotebook.pages.firstNotNullOfOrNull { p -> p.blocks.firstOrNull { it.id == id } }
        if (block != null) setCoverReview(id, SpacedRepetition.encode(SpacedRepetition.next(SpacedRepetition.decode(block.review), grade, today, cardLatest(id))))
        // Again asks the card once more at the end of this session.
        reviewQueue = reviewQueue.drop(1) + if (grade == SpacedRepetition.Grade.Again && block != null) listOf(id) else emptyList()
        if (grade == SpacedRepetition.Grade.Again) reviewTotal += 1
        revealedCovers = emptyList()
        reviewQueue.firstOrNull()?.let { reviewAsked += 1; showCard(it) }
    }
    fun startCovering() {
        if (!requireEditableLayer()) return
        canvas?.flushInput(); laser.on = false; studying = false; reviewing = false; reviewQueue = emptyList(); selectedIds = emptySet()
        if (selectedBrush.eraser) selectedBrush = previousPen
        mode = CanvasMode.Cover; sheet = null
    }
    MakeCardsWhenAsked(notebook.id, ::startCovering)
    /** A code block: a sticky note drawn as code (monospace, line numbers, colours), opened in its panel to type. */
    fun addCodeBlock(text: String = "") {
        if (!requireEditableLayer()) return
        val box = placeBlock(.6f, .45f)
        val note = newSticky(box.left, box.top, box.width(), box.height(), activeLayer).copy(code = true, fill = CodeFill, text = text, textSize = 12f)
        addBlock(note); sheet = "note"
    }
    fun addStickyNote() {
        laser.endFor("sticky")
        noteAt = null; if (requireEditableLayer()) sheet = "add note"
    }
    fun addStickyNote(colour: Int, byHand: Boolean) {
        val middle = placeBlock(if (byHand) .36f else .3f, if (byHand) .6f else .85f)
        val asked = noteAt; noteAt = null
        if (asked != null) middle.offsetTo((asked.x - middle.width() / 2f).coerceIn(0f, (1f - middle.width()).coerceAtLeast(0f)), (asked.y - middle.height() / 2f).coerceIn(0f, (1f - middle.height()).coerceAtLeast(0f)))
        val view = canvas; val spanX = .5f / zoom.coerceAtLeast(.01f); val spanY = (view?.viewportSpanY ?: 1f) / 2f
        val shown = android.graphics.RectF(viewportCenterX - spanX, viewportCenterY - spanY, viewportCenterX + spanX, viewportCenterY + spanY)
        if (!notebook.infiniteCanvas || endlessPage) { shown.left = shown.left.coerceAtLeast(.02f); shown.right = shown.right.coerceAtMost(.98f); shown.top = shown.top.coerceAtLeast(.01f) }
        if (!notebook.infiniteCanvas) shown.bottom = shown.bottom.coerceAtMost(.99f)
        fun box(left: Float, top: Float, right: Float, bottom: Float) = android.graphics.RectF(left, top, right, bottom).takeIf { android.graphics.RectF.intersects(it, shown) }
        val taken = page.strokes.mapNotNull { s -> s.bounds.let { box(it.left, it.top, it.right + .001f, it.bottom + .001f) } } + page.texts.mapNotNull { box(it.x, it.y - .02f, it.x + it.boxWidth, it.y + .03f * (1 + it.text.count { c -> c == '\n' })) } +
            page.images.filter { it.layerId != "template-page" }.mapNotNull { box(it.x, it.y, it.x + it.width, it.y + it.height) } + page.blocks.mapNotNull { box(it.x, it.y, it.x + it.width, it.y + it.height) }
        val place = if (asked != null) middle else freePlace(middle, shown, taken)
        val note = newSticky(place.left, place.top, place.width(), place.height(), activeLayer, colour)
        addBlock(note)
        // Typed, it opens in its panel with the keyboard up. By hand, the pen writes on it at once, and it grows with the writing.
        if (!byHand) sheet = "note" else { canvas?.deselectObject(); selectedBlockId = null; if (selectedBrush.eraser) selectedBrush = previousPen; mode = CanvasMode.Write }
    }
    /**
     * Places [stamp] as one editable shape stroke in the middle of the view, a third of the visible width across, in the
     * pen's colour (light on dark paper), and selects it so it can be moved and resized at once.
     */
    fun addStamp(stamp: Stamps.Stamp) {
        if (!requireEditableLayer()) return
        val view = canvas ?: return
        val pageWidth = view.width.toFloat().coerceAtLeast(1f)
        val pageHeight = if (notebook.infiniteCanvas) pageWidth * 1.6f else pageWidth * view.pageAspect
        val size = pageWidth / view.zoom.coerceAtLeast(.01f) * .34f
        val line = Stamps.placed(stamp, viewportCenterX, viewportCenterY, size, pageWidth, pageHeight)
        if (line.size < 6) return
        val pen = selectedBrush.takeIf { !it.eraser && !it.name.contains("Highlight", ignoreCase = true) }?.color ?: DiagramInk
        val colour = PagePaper.inkOn(page.paperColor, pen)
        val points = (0 until line.size / 3).map { InkPoint(line[it * 3], line[it * 3 + 1], line[it * 3 + 2]) }
        val stroke = InkStroke("Fineliner", colour, 2.2f, points, layerId = activeLayer, engine = "shape-v1")
        canvas?.flushInput()
        applyPage(page.copy(strokes = page.strokes + stroke))
        recentStamps = Stamps.withRecent(recentStamps, stamp.id)
        preferences.edit().putString("recentStamps", recentStamps.joinToString(",")).apply()
        // The canvas keeps its own object selection (a sticker just placed): let it go, or two selections show at once.
        canvas?.deselectObject()
        sheet = null; selectedBlockId = null; selectedObjectId = null
        mode = CanvasMode.Lasso; selectedIds = setOf(stroke.id)
    }
    fun addSticker(emoji: String) {
        if (!requireEditableLayer()) return
        val box = placeBlock(.2f, 1f)
        val layer = activeLayer
        scope.launch {
            // Rendering and writing the PNG is file I/O: keep it off the main thread.
            // A diagram's lines are drawn light on dark paper, as the default ink is.
            val ink = if (PagePaper.dark(page.paperColor)) DiagramInkOnDark else DiagramInk
            val file = try { withContext(Dispatchers.IO) { renderStickerFile(context, emoji, ink) } }
                catch (error: kotlinx.coroutines.CancellationException) { throw error }
                catch (_: Exception) { message = resources.getString(R.string.editor_error_sticker); return@launch }
            canvas?.flushInput()
            val sticker = InkImage(path = file.absolutePath, x = box.left, y = box.top, width = box.width(), height = box.height(), layerId = layer, z = frontUnderInk())
            applyPage(page.copy(images = page.images + sticker))
            // Selected right away in the current tool, like a new shape: drag to move, handles to resize.
            selectedBlockId = null; sheet = null; canvas?.selectObject(sticker.id, isText = false)
        }
    }
    fun selectEraser() {
        canvas?.flushInput(); showBrush = false; selectedIds = emptySet()
        if (!selectedBrush.eraser) previousPen = selectedBrush
        selectedBrush = brushes.last(); mode = CanvasMode.Write
    }
    // The pen's buttons (Settings → Gestures → Pen buttons): a click runs an action, keys with the pen away turn pages.
    var currentTool by remember(notebook.id) { mutableStateOf(selectedBrush to mode) }
    var previousTool by remember(notebook.id) { mutableStateOf<Pair<BrushStyle, CanvasMode>?>(null) }
    LaunchedEffect(selectedBrush, mode) { val now = selectedBrush to mode; if (now != currentTool) { previousTool = currentTool; currentTool = now } }
    fun penButton(action: PenClickAction) {
        when (action) {
            PenClickAction.None -> Unit
            // From the eraser, the laser or any other tool that isn't a pen, the button goes to the pen; from a pen, to the eraser.
            PenClickAction.SwitchEraser -> if (selectedBrush.eraser || laser.on || mode != CanvasMode.Write) {
                canvas?.flushInput(); laser.on = false; if (selectedBrush.eraser) selectedBrush = previousPen; mode = CanvasMode.Write
            } else selectEraser()
            PenClickAction.PreviousTool -> previousTool?.let { (brush, toolMode) -> canvas?.flushInput(); laser.on = false; selectedBrush = brush; mode = toolMode }
            PenClickAction.Lasso -> { canvas?.flushInput(); laser.on = false; mode = if (mode == CanvasMode.Lasso) CanvasMode.Write else CanvasMode.Lasso }
            PenClickAction.Undo -> undo()
            PenClickAction.Redo -> redo()
            PenClickAction.PenPicker -> showBrush = true
        }
    }
    fun penAway(action: PenAwayAction) {
        val target = when (action) { PenAwayAction.NextPage -> safeIndex + 1; PenAwayAction.PreviousPage -> safeIndex - 1; else -> null }
        if (action.click != null) penButton(action.click)
        else if (target != null && !notebook.infiniteCanvas && target in notebook.pages.indices) { canvas?.flushInput(); pageIndex = target }
    }
    val penAwayHandler by rememberUpdatedState<(PenKey) -> Boolean> { key -> penAway(penButtons.awayAction(key)); true }
    DisposableEffect(Unit) {
        val handler: (PenKey) -> Boolean = { penAwayHandler(it) }
        PenAwayKeys.handler = handler
        onDispose { if (PenAwayKeys.handler === handler) PenAwayKeys.handler = null }
    }
    fun deleteSelection() {
        canvas?.flushInput()
        applyPage(page.copy(strokes = page.strokes.filterNot { it.id in selectedIds && editableLayer(it.layerId) })); selectedIds = emptySet()
    }
    fun transformSelection(scale: Float = 1f, rotation: Float = 0f, flipX: Boolean = false, flipY: Boolean = false) {
        canvas?.flushInput()
        val ids = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }.map { it.id }.toSet()
        applyPage(page.copy(strokes = InkSelection.transform(page.strokes, ids, scale, rotation, flipX, flipY, unbounded = notebook.infiniteCanvas, fixedWidth = endlessPage)))
    }
    /** Rotates or mirrors the selected image or plain text box. */
    fun transformObject(rotation: Float = 0f, flipX: Boolean = false, flipY: Boolean = false) {
        canvas?.flushInput()
        val id = selectedObjectId ?: return
        fun turned(current: Float) = ((current + rotation) % 360f + 360f) % 360f
        applyPage(page.copy(
            texts = page.texts.map { if (it.id == id && it.kind == "plain" && editableLayer(it.layerId)) it.copy(rotation = turned(it.rotation), flipX = it.flipX != flipX, flipY = it.flipY != flipY) else it },
            images = page.images.map { if (it.id == id && editableLayer(it.layerId)) it.copy(rotation = turned(it.rotation), flipX = it.flipX != flipX, flipY = it.flipY != flipY) else it }))
    }
    fun paste(at: Offset? = null) {
        fun placed(copies: ObjectClipboard) = if (at == null) copies else copies.movedTo(at.x, at.y, bounded = !notebook.infiniteCanvas)
        canvas?.flushInput()
        val layer = page.layers.firstOrNull { it.id == activeLayer }
        if (layer?.locked == true || layer?.visible == false) { message = resources.getString(R.string.editor_error_choose_layer); return }
        if (!objectClipboard.isEmpty()) {
            val copies = placed(objectClipboard.pasted(activeLayer, frontUnderInk(), notebook.infiniteCanvas, endlessPage))
            applyPage(page.copy(images = page.images + copies.images, texts = page.texts + copies.texts, strokes = page.strokes + copies.strokes, blocks = page.blocks + copies.blocks))
            // Several pieces stay together as a group; one is selected on its own, ready to move, resize or rotate.
            if (copies.size > 1) {
                selectedIds = emptySet(); mode = CanvasMode.Lasso
                val members = GroupMembers(copies.strokes.map { it.id }.toSet(), copies.texts.map { it.id }.toSet(), copies.images.map { it.id }.toSet(), copies.blocks.map { it.id }.toSet())
                canvas?.post { canvas?.selectGroupIds(members) }
                return
            }
            val last = copies.texts.lastOrNull()?.let { it.id to true } ?: copies.images.lastOrNull()?.let { it.id to false }
            last?.let { (id, isText) -> selectedIds = emptySet(); canvas?.post { canvas?.selectObject(id, isText) } }
            return
        }
        val points = clipboard.flatMap { it.points }
        if (points.isEmpty()) return
        val dx = if (notebook.infiniteCanvas && !endlessPage) .03f else minOf(.03f, 1f - points.maxOf { it.x }).coerceAtLeast(0f)
        val dy = if (notebook.infiniteCanvas) .03f else minOf(.03f, 1f - points.maxOf { it.y }).coerceAtLeast(0f)
        val copies = clipboard.map { it.copy(id = UUID.randomUUID().toString(), layerId = activeLayer, points = it.points.map { p -> p.copy(x = p.x + dx, y = p.y + dy) }) }.let { placed(ObjectClipboard(strokes = it)).strokes }
        applyPage(page.copy(strokes = page.strokes + copies)); selectedIds = copies.map { it.id }.toSet(); mode = CanvasMode.Lasso
    }
    fun pasteCopied(at: Offset) {
        if (!requireEditableLayer()) return
        canvas?.flushInput()
        val shape = canvas?.pageAspect?.takeIf { it > 0f } ?: 1.6f
        val (words, picture) = readCopied(context)
        if (picture != null) dropImage(picture, page.id, at, 1f / shape)
        else if (words != null) page.pastedText(words, at, activeLayer, shape, InkText(text = "").color, notebook.infiniteCanvas).let { text ->
            applyPage(page.copy(texts = page.texts + text)); selectedIds = emptySet(); canvas?.post { canvas?.selectObject(text.id, true) }
        }
    }
    PageHoldMenu(held, clipboard.size + objectClipboard.size, page.outline.isNotBlank(), onPaste = { paste(it) }, onPasteCopied = ::pasteCopied,
        onOutline = { pageAction(page.id, "outline") }, onSticky = { addStickyNote(); noteAt = it })
    val assist = rememberNoteAssist(web, files, NoteHost(note = { latestNotebook }, page = { page }, canvas = { canvas }, editable = ::editableLayer,
        layer = { if (requireEditableLayer()) activeLayer else null }, apply = ::applyPage,
        importPicture = { uri ->
            // As a photo that was just taken: half the page wide, in the middle of what's on screen.
            val pageShape = if (notebook.infiniteCanvas) 1.6f else canvas?.pageAspect?.takeIf { it > 0f } ?: pageAspect.takeIf { it > 0f } ?: 1.6f
            val center = canvas?.shownCenter()
            repository.importIntoNotebook(uri, notebook.id, "image", page.id, activeLayer, ImageDrop(center?.x ?: viewportCenterX, center?.y ?: viewportCenterY, 1f / pageShape))
        }, say = { message = it }, busy = { busy = it }, written = { beautifyHandled += it }))
    if (chat != null) AssistantInEditor(chat, notebook.id, repository, AssistantDesk.OpenNote(note = { latestNotebook }, page = { canvas?.flushInput(); page }, look = { page },
        aspect = { if (notebook.infiniteCanvas) 1.6f else canvas?.pageAspect?.takeIf { it > 0f } ?: pageAspect.takeIf { it > 0f } ?: 1.6f }, apply = ::applyPage,
        add = { pages -> insertPagesAfter(pages) }, turn = { canvas?.flushInput(); pageIndex = it },
        takeBack = { before, added ->
            if (added.isEmpty() && before.id == page.id) applyPage(before) else {
                val left = latestNotebook.pages.filterNot { it.id in added }.map { if (it.id == before.id) before else it }
                onNotebookChange(latestNotebook.copy(pages = left, updatedAt = System.currentTimeMillis())); pageIndex = left.indexOfFirst { it.id == before.id }.coerceAtLeast(0)
            }
        }, undo = { undoStack.isNotEmpty().also { if (it) undo() } },
        pen = { type, colour, width -> assistantPen(brushState, selectedBrush, type, colour, width)?.let { brush -> canvas?.flushInput(); laser.on = false; brushState.update(brush); mode = CanvasMode.Write; selectedIds = emptySet(); true } ?: false },
        review = { val due = dueFlashcards(latestNotebook).ifEmpty { flashcards(latestNotebook).map { it.second.id } }; if (due.isNotEmpty()) startReview(due); due.size }), onNavigateNotebook)
    val besideHost = BesideHost(notebooks = { repository.notebooks }, save = { id, changed -> repository.savePage(id, changed) },
        pen = { view ->
            view.brush = selectedBrush; view.threshold = threshold; view.pressureCurve = pressureCurve; view.pressureCurveEnabled = pressureCurveEnabled
            view.velocityCurveEnabled = velocityCurveEnabled; view.velocityCurve = velocityCurve; view.tiltCurveEnabled = tiltCurveEnabled; view.tiltCurve = tiltCurve
            // What needs the editor's own panels and selection stays on its side; there the pen writes.
            view.mode = when (mode) { CanvasMode.Shape, CanvasMode.Fill, CanvasMode.Pan -> mode; else -> CanvasMode.Write }
            view.shapeKind = shape; view.shapeFilled = shapeFilled; view.shapeFillColor = shapeFillColor; view.shapeBorderNone = shapeBorderNone; view.shapeColor = shapeColor
            view.shapeWidth = shapeWidth; view.shapeLineStyle = shapeLineStyle; view.fillColor = fillColor
            view.eraserMode = eraserMode; view.eraserWidth = eraserWidth; view.eraseActiveLayerOnly = eraseActiveLayerOnly
            view.onEraseFinished = { if (autoReturnToPen) { selectedBrush = previousPen; mode = CanvasMode.Write } }
            view.fingerDrawing = fingerDrawing; view.pinchToZoomEnabled = pinchToZoom; view.penButtons = penButtons; view.onPenButton = { penButton(it) }
            view.holdForShapes = holdForShapes; view.holdErases = holds.erases; view.holdMillis = holds.millis; view.scribbleErases = scribble.on; view.straightHighlighter = straightHighlighter
        },
        copy = { from -> objectClipboard = StickyFold.whole(ObjectClipboard(from.images, from.texts, from.strokes, from.blocks.filter { it.kind != InkBlock.Cover }), from); clipboard = emptyList(); paste() },
        swap = { id, at -> canvas?.flushInput(); val here = page.id; beside.open(id, notebook.id, here); onNavigateNotebook(id, at) },
        draft = {
            val made = Notebook(title = resources.getString(R.string.beside_draft_title, latestNotebook.title), folderId = latestNotebook.folderId, pages = listOf(NotebookPage(paperColor = page.paperColor)))
            repository.saveNotes(listOf(made) + repository.notebooks); made.id
        })
    val studyTools = remember(notebook.id) { StudyTools() }
    /** What is selected, of any kind. */
    fun circled(): ObjectClipboard {
        canvas?.flushInput()
        canvas?.groupItems()?.let { return ObjectClipboard(it.images, it.texts, it.strokes, it.blocks.filter { block -> block.kind != InkBlock.Cover }) }
        return ObjectClipboard(page.images.filter { it.id == selectedObjectId }, page.texts.filter { it.id == selectedObjectId }, page.strokes.filter { it.id in selectedIds }, page.blocks.filter { it.id == selectedBlockId && it.kind != InkBlock.Cover })
    }
    fun writeAgain() { canvas?.flushInput(); selectedIds = emptySet(); canvas?.clearGroup(); if (selectedBrush.eraser) selectedBrush = previousPen; mode = CanvasMode.Write }
    fun circle(what: Circling) { writeAgain(); canvas?.deselectObject(); selectedObjectId = null; selectedBlockId = null; studyTools.picks.loops = emptyList(); laser.on = false; endReview(); studying = false; studyTools.rounds = false; studyTools.circling = what; mode = CanvasMode.Lasso; sheet = null }
    /** Puts the chosen exercise on a page of its own among the mistakes of the folder, and opens it beside to solve it. */
    fun saveMistake(picked: ObjectClipboard = circled()) {
        val chosen = picked.takeIf { !it.isEmpty() } ?: ObjectClipboard(page.images, page.texts, page.strokes, page.blocks.filter { it.kind != InkBlock.Cover })
        if (chosen.isEmpty()) { message = resources.getString(R.string.study_page_empty); return }
        val title = repository.library.folders.firstOrNull { it.id == latestNotebook.folderId }?.let { resources.getString(R.string.mistakes_of, it.name) } ?: resources.getString(R.string.mistakes_title)
        val kept = context.getSharedPreferences("study", Context.MODE_PRIVATE)
        val shape = FullPageShape.read(preferences, context)?.first ?: context.displayPortraitAspect()
        val made = MistakePage.of(chosen, canvas?.pageShape ?: shape, shape, resources.getString(R.string.mistake_wrong), resources.getString(R.string.mistake_solution),
            InkText(text = latestNotebook.title, kind = "link-note", target = notebook.id, size = 12f))
        val book = StudyNotebooks.mistakes(kept, latestNotebook.folderId, repository.notebooks, title)
        writeAgain()
        val id = if (book != null) { repository.savePage(book.id, made); book.id }
            else Notebook(title = title, folderId = latestNotebook.folderId, pages = listOf(made)).also { repository.saveNotes(listOf(it) + repository.notebooks); StudyNotebooks.keepMistakes(kept, it.folderId, it.id) }.id
        AppAnalytics.event("study_tool", "kind" to "mistake")
        if (inSplitView || id == notebook.id) message = resources.getString(R.string.mistake_saved) else { web.close(); beside.open(notebook.id, id, made.id) }
    }
    fun startRound(answers: Set<String>) {
        canvas?.flushInput()
        val next = StudyRounds.start(page, answers)
        writeAgain()
        if (next == page) { message = resources.getString(R.string.study_page_empty); return }
        applyPage(next); activeLayer = startLayer(next.layers); studyTools.rounds = true
        AppAnalytics.event("study_tool", "kind" to "round")
    }
    /** An empty sheet over the note, to write what is remembered of it; then both show side by side. */
    fun writeFromMemory() {
        canvas?.flushInput(); endReview(); writeAgain()
        val kept = context.getSharedPreferences("study", Context.MODE_PRIVATE)
        val sheetPage = NotebookPage(paperColor = page.paperColor)
        val book = StudyNotebooks.memory(kept, notebook.id, repository.notebooks)
        val last = book?.pages?.last()
        val id = when {
            book == null -> Notebook(title = resources.getString(R.string.memory_title, latestNotebook.title), folderId = latestNotebook.folderId, pages = listOf(sheetPage)).also { repository.saveNotes(listOf(it) + repository.notebooks); StudyNotebooks.keepMemory(kept, notebook.id, it.id) }.id
            last!!.strokes.isEmpty() && last.texts.isEmpty() -> book.id
            else -> { repository.savePage(book.id, sheetPage); book.id }
        }
        web.close(); beside.open(notebook.id, id, if (book != null && id == book.id && last!!.strokes.isEmpty() && last.texts.isEmpty()) last.id else sheetPage.id); beside.alone = true
        AppAnalytics.event("study_tool", "kind" to "memory")
    }
    /** Actions from the bar next to a selection that need the editor (clipboard, text editing, the full menu). */
    fun handleCanvasAction(action: CanvasAction) {
        when (action) {
            CanvasAction.Copy, CanvasAction.Cut -> if (canvas?.hasGroupSelection == true) {
                canvas?.groupItems()?.let { items ->
                    objectClipboard = StickyFold.whole(ObjectClipboard(items.images, items.texts, items.strokes, items.blocks), page); clipboard = emptyList()
                    if (action == CanvasAction.Cut) { canvas?.flushInput(); canvas?.runGroupAction(CanvasAction.Delete) }
                }
            } else if (selectedObjectId != null) {
                // A selected picture or text box.
                val id = selectedObjectId
                val image = page.images.firstOrNull { it.id == id && editableLayer(it.layerId) }
                val text = page.texts.firstOrNull { it.id == id && editableLayer(it.layerId) }
                if (image != null || text != null) {
                    objectClipboard = ObjectClipboard(listOfNotNull(image), listOfNotNull(text)); clipboard = emptyList()
                    if (action == CanvasAction.Cut) {
                        canvas?.flushInput()
                        applyPage(page.copy(images = page.images.filterNot { it.id == id }, texts = page.texts.filterNot { it.id == id }))
                        canvas?.deselectObject(); selectedObjectId = null
                    }
                }
            } else {
                clipboard = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }; objectClipboard = ObjectClipboard()
                if (action == CanvasAction.Cut) { canvas?.flushInput(); deleteSelection() }
            }
            CanvasAction.Paste -> paste()
            CanvasAction.Fill -> sheet = when (page.blocks.firstOrNull { it.id == selectedBlockId }?.kind) {
                InkBlock.Sticky -> "note"; InkBlock.Table -> "table style"; else -> "selection style" }
            CanvasAction.Arrange -> sheet = "arrange"
            CanvasAction.More -> sheet = "selection"
            CanvasAction.SearchWeb -> page.texts.firstOrNull { it.id == selectedObjectId }?.let { assist.searchText(it.text) }
            CanvasAction.Connector, CanvasAction.Words -> openConnectSheet(connectSheet, action, selectedIds)
            CanvasAction.Straighten -> {
                canvas?.flushInput()
                val writing = writingStrokes(page).filter { it.id in selectedIds && editableLayer(it.layerId) }
                val shape = canvas?.pageShape ?: 1.6f; val limited = !notebook.infiniteCanvas || endlessPage
                scope.launch {
                    val straight = withContext(Dispatchers.Default) { StraightWriting.straightened(writing, shape, limited) }
                    if (straight === writing) { message = resources.getString(R.string.editor_straight_already); return@launch }
                    // What changed meanwhile stays as it is now.
                    val was = writing.associateBy { it.id }; val moved = straight.associateBy { it.id }
                    applyPage(page.copy(strokes = page.strokes.map { if (it === was[it.id]) moved.getValue(it.id) else it }))
                }
            }
            CanvasAction.ToText -> { canvas?.flushInput(); sheet = "to text" }
            CanvasAction.Edit -> if (page.blocks.any { it.id == selectedBlockId && it.kind == InkBlock.Table }) sheet = "table"
                else page.blocks.firstOrNull { it.id == selectedBlockId && it.kind == InkBlock.Sticky }?.let { sheet = "note" }
                ?: page.texts.firstOrNull { it.id == selectedObjectId && it.kind == "plain" }?.let { editingTextId = it.id; draft = it.text; sheet = "edit text" }
            else -> Unit
        }
    }
    ConnectSheets(connectSheet, page, { canvas }, { message = it }, ::pickPageColor)
    if (sheet == "pressure") PressureDialog(threshold, profileName, pressureCurveEnabled, pressureCurve,
        velocityCurveEnabled, velocityCurve, tiltCurveEnabled, tiltCurve,
        onProfile = { profileName = it.name; threshold = it.threshold },
        onThreshold = { threshold = it; profileName = pressureProfiles.firstOrNull { p -> abs(p.threshold - it) < .005f }?.name ?: "Custom" },
        onPressureEnabled = { pressureCurveEnabled = it }, onPressureCurve = { pressureCurve = it },
        onVelocityEnabled = { velocityCurveEnabled = it }, onVelocityCurve = { velocityCurve = it },
        onTiltEnabled = { tiltCurveEnabled = it }, onTiltCurve = { tiltCurve = it },
        onDismiss = { sheet = null })

    val dialog = sheet
    /** Every tool the bar can hold; with [all], also the ones the person has not put on it (shown under More). */
    /** Back to the pen, whatever tool was in use: only one of them has the page. */
    fun startLaser() { writeAgain(); sheet = null; showBrush = false }
    // Beautify works on what a pen writes: with the laser, the eraser or another tool it waits, and does not show as on.
    val beautifying = beautify && mode == CanvasMode.Write && !selectedBrush.eraser && !laser.on
    fun startBeautify() { laser.on = false; writeAgain(); if (!beautify) setBeautify(true) }
    fun railItems(all: Boolean, signs: Boolean = false): List<RailItem> {
        fun has(id: String) = all || id in toolbarTools
        return buildList {
            if (has("Template") && !notebook.infiniteCanvas) add(RailItem("Template") { InkRailButton(InkIcon.Template, stringResource(R.string.editor_rail_template), { openToolPanel("templates") }) })
            if (notebook.infiniteCanvas) add(RailItem("Paper") { InkRailButton(InkIcon.Template, stringResource(R.string.editor_rail_paper), { sheet = "paper" }) })
            if (notebook.infiniteCanvas) add(RailItem("Pins") { InkRailButton(InkIcon.Tag, stringResource(R.string.editor_rail_pins), { sheet = "pins" }) })
            if (notebook.infiniteCanvas) add(RailItem("Pan") { InkRailButton(InkIcon.Hand, stringResource(R.string.editor_rail_pan), { canvas?.flushInput(); mode = if (mode == CanvasMode.Pan) CanvasMode.Write else CanvasMode.Pan }, mode == CanvasMode.Pan) })
            if (has("Layers")) add(RailItem("Layers") { InkRailButton(InkIcon.Layers, stringResource(R.string.editor_rail_layers), { openToolPanel("layers") }) })
            if (has("Shapes")) add(RailItem("Shapes", active = mode == CanvasMode.Shape) { InkRailButton(InkIcon.Shapes, stringResource(R.string.editor_rail_shapes), { canvas?.flushInput(); laser.endFor("shapes"); if (mode == CanvasMode.Shape) sheet = "shapes" else { mode = CanvasMode.Shape; if (selectedBrush.eraser) selectedBrush = previousPen; selectedIds = emptySet() } }, mode == CanvasMode.Shape,
                symbol = { if (!all && (shapePicked || mode == CanvasMode.Shape)) ShapeGlyph(shape, Modifier.size(22.dp, 20.dp), it) else InkSymbol(InkIcon.Shapes, color = it) }) })
            if (has("Lasso")) add(RailItem("Lasso", active = mode == CanvasMode.Lasso) { InkRailButton(InkIcon.Lasso, stringResource(R.string.editor_rail_lasso), {
                    canvas?.flushInput(); laser.endFor("lasso")
                    if (mode == CanvasMode.Lasso) sheet = "lasso" else { mode = CanvasMode.Lasso; selectedIds = emptySet() }
                }, mode == CanvasMode.Lasso) })
            if (has("Fill")) add(RailItem("Fill", active = mode == CanvasMode.Fill) { InkRailButton(InkIcon.Fill, stringResource(R.string.editor_rail_fill), { canvas?.flushInput(); laser.endFor("fill"); if (selectedIds.isNotEmpty()) { mode = CanvasMode.Fill; sheet = "selection style" } else if (mode == CanvasMode.Fill) sheet = "fill" else mode = CanvasMode.Fill }, mode == CanvasMode.Fill) })
            if (has("Laser")) add(RailItem("Laser", active = laser.on) { LaserButton(laser, ::startLaser, opensAtSign = all && toolsAtSide) })
            if (has("Beautify")) add(RailItem("Beautify", active = beautifying) { BeautifyButton(beautify, { if (it) startBeautify() else setBeautify(false) }, waiting = beautify && !beautifying, ink = beautifyInk, onInk = ::setBeautifyInk, size = beautifySize, onSize = ::setBeautifySize, checks = signs || !toolsAtSide) })
            if (has("Pressure")) add(RailItem("Pressure") { InkRailButton(InkIcon.Pressure, stringResource(R.string.editor_rail_pressure), { openToolPanel("pressure") }) })
            if (has("Gestures")) add(RailItem("Gestures") { InkRailButton(InkIcon.Hand, stringResource(R.string.editor_rail_gestures), { openToolPanel("gestures") }) })
            if (has("Table")) add(RailItem("Table") { InkRailButton(InkIcon.Table, stringResource(R.string.editor_rail_table), { openToolPanel("table") }) })
            if (has("Stickers")) add(RailItem("Stickers") { InkRailButton(InkIcon.Sticker, stringResource(R.string.editor_rail_stickers), { openToolPanel("stickers") }) })
            if (has("Sticky")) add(RailItem("Sticky") { InkRailButton(InkIcon.Sticky, stringResource(R.string.editor_rail_sticky), { addStickyNote() }) })
            if (has("Timer")) add(RailItem("Timer", active = timerPlan.isNotEmpty()) { InkRailButton(InkIcon.Timer, stringResource(R.string.timer_title), { openToolPanel("timer") }, timerPlan.isNotEmpty()) })
            if (has("Stamps")) add(RailItem("Stamps") { InkRailButton(InkIcon.Stamp, stringResource(R.string.editor_rail_stamps), { openToolPanel("stamps") }, sheet == "stamps") })
            if (has("Study")) add(RailItem("Study", active = studying || mode == CanvasMode.Cover) { InkRailButton(InkIcon.Study, stringResource(R.string.editor_rail_study), { openToolPanel("study") }, studying || mode == CanvasMode.Cover) })
            if (has("Ask") && chat != null) add(RailItem("Ask", active = chat.open) { InkRailButton(InkIcon.Chat, stringResource(R.string.chat_tool), { canvas?.flushInput(); sheet = null; if (chat.open) chat.close() else { web.close(); beside.close(); chat.show() } }, chat.open, tag = "rail-ask") })
            if (has("Ruler")) add(RailItem("Ruler", active = rulerOn) { InkRailButton(InkIcon.Ruler, stringResource(R.string.editor_rail_ruler), { canvas?.flushInput(); rulerOn = !rulerOn }, rulerOn) })
            if (has("Zoom")) add(RailItem("Zoom") { InkRailButton(InkIcon.Zoom, "${(zoom * 100).toInt()}%", { openToolPanel("zoom") }, mode == CanvasMode.Pan) })
            if (has("Page layout") && !notebook.infiniteCanvas) add(RailItem("Page layout") { InkRailButton(InkIcon.Pages, stringResource(R.string.editor_rail_page), { openToolPanel("page layout") }) })
            if (has("Text")) add(RailItem("Text") { InkRailButton(InkIcon.Text, stringResource(R.string.editor_rail_text), {
                    // Nothing to choose from yet: straight to typing.
                    openToolPanel("text")
                    if (page.texts.isEmpty() && requireEditableLayer()) { editingTextId = null; draft = ""; sheet = "edit text" }
                }) })
            if (has("Insert")) add(RailItem("Insert") { InkRailButton(InkIcon.Insert, stringResource(R.string.editor_rail_insert), { openToolPanel("insert") }) })
            if (has("Web")) add(RailItem("Web", active = web.open) { InkRailButton(InkIcon.Web, stringResource(R.string.web_tool), { canvas?.flushInput(); sheet = null; if (web.open) web.close() else { beside.close(); web.show() } }, web.open) })
            if (has("Beside") && !inSplitView) add(RailItem("Beside", active = beside.noteId != null) { InkRailButton(InkIcon.WebSplit, stringResource(R.string.beside_tool), {
                canvas?.flushInput(); sheet = null
                val known = beside.partner(notebook.id)?.takeIf { id -> repository.notebooks.any { it.id == id && it.deletedAt == 0L } }
                if (beside.noteId != null) beside.close() else { web.close(); if (known != null) beside.open(notebook.id, known) else beside.choosing = true }
            }, beside.noteId != null, tag = "rail-side-by-side") })
            if (has("Pages") && !notebook.infiniteCanvas) add(RailItem("Pages") { InkRailButton(InkIcon.PageGrid, stringResource(R.string.tools_tool_pages), { canvas?.flushInput(); focusMode = false; showPages = true }) })
            if (has("Page +") && !notebook.infiniteCanvas) add(RailItem("Page +") { InkRailButton(InkIcon.AddPage, stringResource(R.string.editor_rail_page_add), { openToolPanel("page+") }) })
            if (has("Share")) add(RailItem("Share") { InkRailButton(InkIcon.Share, stringResource(R.string.editor_rail_share), { openToolPanel("share & export") }) })
            if (toolsAtSide && has(HideTools)) add(RailItem(HideTools) { FoldRail(railOnRight, railFold) })
        }
    }
    // The later sheets are a lambda of their own: all of them in one pass the JVM's 64 KB method limit.
    val pageSheets: @Composable androidx.compose.foundation.layout.ColumnScope.(String) -> Unit = { dialog ->
        when (dialog) {
            "insert" -> {
                fun tile(id: String, icon: InkIcon, label: Int, onClick: () -> Unit) = RailItem(id) { InkRailButton(icon, stringResource(label), onClick, tag = "insert-$id") }
                fun pick(kind: String, type: String) { importKind = kind; importPageId = page.id; importLayerId = activeLayer; sheet = null; insertFile.launch(arrayOf(type)) }
                ToolTiles(listOf(
                    R.string.editor_insert_media to listOfNotNull(
                        tile("image", InkIcon.Picture, R.string.editor_image) { if (requireEditableLayer()) pick("image", "image/*") },
                        tile("photo", InkIcon.Camera, R.string.editor_take_photo) { if (requireEditableLayer()) { importKind = "photo"; importPageId = page.id; importLayerId = activeLayer; sheet = null; try { takePhoto.launch(CameraCapture.target(context)) } catch (_: android.content.ActivityNotFoundException) { importKind = null; message = resources.getString(R.string.editor_error_camera) } catch (error: SecurityException) { AppAnalytics.recordFailure(error, "camera-refused"); importKind = null; message = resources.getString(R.string.editor_error_camera) /* refused, e.g. inside an app cloner whose camera permission is off */ } } },
                        tile("video", InkIcon.Video, R.string.video_title) { if (requireEditableLayer()) { draft = ""; sheet = "video" } },
                        tile("scan", InkIcon.Scan, R.string.scan_paper) { if (requireEditableLayer()) { sheet = null; scanPaper() } }.takeIf { canScanPaper(context) },
                        tile("record", InkIcon.Microphone, if (recording) R.string.editor_stop_recording else R.string.editor_record_audio) {
                            if (recording) stopRecording()
                            else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
                            else microphone.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        tile("attachment", InkIcon.Insert, R.string.editor_attachment) { pick("attachment", "*/*") },
                    ),
                    R.string.editor_insert_page to listOf(
                        tile("sticky", InkIcon.Sticky, R.string.editor_sticky_note) { addStickyNote() },
                        tile("table", InkIcon.Table, R.string.editor_rail_table) { sheet = "table" },
                        tile("stickers", InkIcon.Sticker, R.string.editor_rail_stickers) { sheet = "stickers" },
                        tile("stamps", InkIcon.Stamp, R.string.editor_rail_stamps) { sheet = "stamps" },
                        tile("code", InkIcon.Code, R.string.editor_code_block) { addCodeBlock() },
                        tile("date", InkIcon.Clock, R.string.editor_date_time) { if (requireEditableLayer()) { editingTextId = null; sheet = "timestamp" } },
                    ),
                    R.string.editor_insert_links to listOf(
                        tile("link-note", InkIcon.Pages, R.string.editor_link_notes) { sheet = "link notes" },
                        tile("link-file", InkIcon.LinkFile, R.string.editor_link_file) { pick("link-file", "*/*") },
                        tile("link-website", InkIcon.Globe, R.string.editor_link_website) { draft = "https://"; sheet = "website link" },
                    ),
                ))
            }
            "attachments" -> {
                if (notebook.attachments.isEmpty()) Text(stringResource(R.string.editor_no_attachments), fontSize = 13.sp, color = ChromeMuted)
                notebook.attachments.forEach { attachment ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(attachment.name, Modifier.weight(1f).clickable { runCatching { files.openAttachment(attachment) }.onFailure { message = resources.getString(R.string.editor_error_no_app) } }, fontSize = 13.sp)
                        InkToolButton(InkIcon.Trash, stringResource(R.string.editor_remove_attachment), { onNotebookChange(notebook.copy(attachments = notebook.attachments.filterNot { it.id == attachment.id })) }, tag = english.getString(R.string.editor_remove_attachment))
                    }
                }
            }
            "recordings" -> {
                val recordings = notebook.attachments.filter { it.mimeType.startsWith("audio/") }
                if (recordings.isEmpty()) Text(stringResource(R.string.editor_no_recordings), fontSize = 13.sp, color = ChromeMuted)
                recordings.forEach { attachment -> ToolAction(InkIcon.Microphone, attachment.name.removeSuffix(".m4a"), stringResource(R.string.editor_play_recording)) {
                    activeAudio = attachment; sheet = null
                } }
            }
            "page+" -> {
                Text(stringResource(R.string.editor_add_a_page), fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Before", "After", "Last Page").forEach { position -> FilterChip(selected = pagePlacement == position, onClick = { pagePlacement = position }, label = { Text(stringResource(when (position) { "Before" -> R.string.editor_place_before; "Last Page" -> R.string.editor_place_last; else -> R.string.editor_place_after })) }) }
                }
                Text(stringResource(R.string.editor_tap_paper_hint), fontSize = 11.sp, color = ChromeMuted)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(R.string.editor_paper_blank to "blank", R.string.editor_paper_ruled to "lined", R.string.editor_paper_grid to "grid", R.string.editor_paper_daily to "daily").forEach { (nameRes, id) ->
                        val name = stringResource(nameRes)
                        val addDescription = stringResource(R.string.editor_add_template_page, name)
                        Column(Modifier.width(100.dp).clip(RoundedCornerShape(12.dp)).background(FolioColors.Surface).border(1.dp, ChromeLine, RoundedCornerShape(12.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { insertTemplatePage(id, pagePlacement); sheet = null }
                            .testTag("page-plus-$id").semantics { contentDescription = addDescription }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(6.dp)).border(1.dp, FolioColors.SurfaceRaised, RoundedCornerShape(6.dp))) {
                                NotebookPageThumbnail(NotebookPage(template = id, paperColor = page.paperColor), Modifier.fillMaxSize().background(FolioColors.Page))
                                Box(Modifier.align(Alignment.Center).size(28.dp).clip(CircleShape).background(FolioColors.Sage), contentAlignment = Alignment.Center) {
                                    Text("+", color = FolioColors.OnAccent, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Text(name, Modifier.padding(top = 6.dp), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                ToolAction(InkIcon.Template, stringResource(R.string.editor_more_templates)) { sheet = "templates" }
                ToolAction(InkIcon.Pages, stringResource(R.string.editor_from_notebook)) { sheet = "page from notebook" }
                ToolAction(InkIcon.Paper, stringResource(R.string.editor_from_images)) { if (requireEditableLayer()) { importKind = "page-image"; importPageId = page.id; importLayerId = activeLayer; sheet = null; insertFile.launch(arrayOf("image/*")) } }
                ToolAction(InkIcon.Insert, stringResource(R.string.editor_from_pdf)) { importKind = "pdf"; importPageId = page.id; importLayerId = activeLayer; sheet = null; insertFile.launch(arrayOf("application/pdf")) }
            }
            "page from notebook" -> {
                repository.notebooks.filter { it.id != notebook.id && it.deletedAt == 0L }.forEach { source ->
                    ToolAction(InkIcon.Pages, source.title, stringResource(R.string.editor_add_first_page_here)) {
                        val original = source.pages.firstOrNull()
                        if (original != null) {
                            val clone = original.copy(id = java.util.UUID.randomUUID().toString(), day = 0)
                            val pages = notebook.pages.toMutableList(); val at = when(pagePlacement) { "Before" -> safeIndex; "Last Page" -> pages.size; else -> safeIndex + 1 }
                            pages.add(at.coerceIn(0, pages.size), clone); onNotebookChange(notebook.copy(pages = pages, updatedAt = System.currentTimeMillis())); pageIndex = at
                        }
                        sheet = null
                    }
                }
                if (repository.notebooks.none { it.id != notebook.id && it.deletedAt == 0L }) Text(stringResource(R.string.editor_no_other_notebooks), fontSize = 12.sp, color = ChromeMuted)
            }
            "link notes" -> {
                repository.notebooks.filter { it.id != notebook.id && it.deletedAt == 0L }.forEach { target -> ToolAction(InkIcon.Pages, target.title, stringResource(R.string.editor_link_to_page_one)) {
                    val (x, y) = nextMarkerPosition()
                    val linkText = InkText(text = target.title, x = x, y = y, layerId = activeLayer, kind = "link-note", target = target.id)
                    if (requireEditableLayer()) applyPage(page.copy(texts = page.texts + linkText)); sheet = null
                } }
                if (repository.notebooks.none { it.id != notebook.id && it.deletedAt == 0L }) Text(stringResource(R.string.editor_create_notebook_to_link), fontSize = 12.sp, color = ChromeMuted)
            }
            "video" -> AddVideo(draft, { draft = it }, onLink = ::addVideo) { importKind = "video"; importPageId = page.id; importLayerId = activeLayer; sheet = null; insertFile.launch(arrayOf("video/*")) }
            "website link" -> {
                OutlinedTextField(draft, { draft = it }, label = { Text(stringResource(R.string.editor_website_url)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val address = webAddress(draft)
                TextButton(enabled = address != null, onClick = {
                    val video = address?.let(VideoLink::of)
                    if (video != null && requireEditableLayer()) { addVideo(video); return@TextButton }
                    if (address != null && requireEditableLayer()) {
                        val (x, y) = nextMarkerPosition()
                        applyPage(page.copy(texts = page.texts + InkText(text = Uri.parse(address).host ?: address, x = x, y = y, layerId = activeLayer, kind = "link-web", target = address)))
                    }
                    sheet = null
                }) { Text(stringResource(R.string.editor_add_link)) }
            }
            "share & export" -> {
                ToolAction(InkIcon.Pages, stringResource(R.string.editor_save_pdf), pluralStringResource(R.plurals.editor_all_pages_count, notebook.pages.size, notebook.pages.size)) { export("pdf") }
                ToolAction(InkIcon.Paper, stringResource(R.string.editor_save_png), stringResource(R.string.editor_current_page)) { export("png") }
                ToolAction(InkIcon.Save, stringResource(R.string.editor_save_backup), stringResource(R.string.editor_save_backup_detail)) { export("folio") }
                ToolAction(InkIcon.Share, stringResource(R.string.editor_share_pdf)) { export("pdf", true) }
                ToolAction(InkIcon.Share, stringResource(R.string.editor_share_current_page)) { export("png", true) }
                if (notebook.pages.size > 1 && !notebook.infiniteCanvas) ToolAction(InkIcon.PageGrid, stringResource(R.string.editor_choose_pdf_pages), stringResource(R.string.editor_choose_pdf_pages_detail)) {
                    canvas?.flushInput(); sheet = null; focusMode = false; choosingPages = true; showPages = true
                }
            }
            "zoom" -> {
                ZoomControls(zoom, if (notebook.infiniteCanvas && !endlessPage) MIN_INFINITE_ZOOM else .25f,
                    if (notebook.infiniteCanvas && !endlessPage) CanvasZoomLevels else PageZoomLevels) { canvas?.setZoom(it) }
                if (notebook.infiniteCanvas && !endlessPage) {
                    // Issue #14: the zoom every canvas opens at (unless it opens on a pin), saved in the editor preferences.
                    HorizontalDivider(Modifier.padding(top = 6.dp), color = ChromeLine)
                    Text(stringResource(R.string.editor_canvas_opening_zoom), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeInk)
                    ZoomLevelRow(CanvasZoomLevels, canvasOpeningZoom) { canvasOpeningZoom = it; preferences.edit().putFloat("canvas-opening-zoom", it).apply() }
                    HorizontalDivider(Modifier.padding(bottom = 2.dp), color = ChromeLine)
                }
                ToolAction(InkIcon.Zoom, stringResource(R.string.editor_zoom_window), stringResource(R.string.editor_zoom_window_detail)) {
                    canvas?.flushInput(); mode = CanvasMode.ZoomWindow; sheet = null
                    if (zoomBox == null) zoomBox = android.graphics.RectF(.1f, .08f, .6f, .08f + .5f * zoomRatio)
                }
                ToolAction(InkIcon.RectangleSelect, stringResource(R.string.editor_free_zoom), stringResource(R.string.editor_free_zoom_detail)) {
                    canvas?.flushInput(); mode = CanvasMode.FreeZoom; sheet = null
                }
                // The infinite canvas has no page to fit: its one fit shows all of its content.
                if (notebook.infiniteCanvas) ToolAction(InkIcon.Search, stringResource(R.string.tools_canvas_back_to_content)) { canvas?.locateContent(); sheet = null }
                else Text(stringResource(R.string.editor_fit), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ChromeMuted)
                if (!notebook.infiniteCanvas) PageFitRows(pageFit.fit, ::fitPage)
                ToolAction(InkIcon.Hand, stringResource(R.string.editor_pan_tool), stringResource(R.string.editor_pan_tool_detail)) { mode = CanvasMode.Pan; sheet = null }
            }
            "drawing scale" -> {
                Text(stringResource(R.string.editor_drawing_scale_help), fontSize = 12.sp, color = ChromeMuted)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrawingScale.scales.forEach { scale ->
                        androidx.compose.material3.FilterChip(selected = drawingScale == scale, onClick = {
                            drawingScale = scale; preferences.edit().putInt("drawing-scale-${notebook.id}", scale).apply()
                        }, label = { Text(DrawingScale.name(scale)) }, modifier = Modifier.heightIn(min = 48.dp).testTag("drawing-scale-$scale"))
                    }
                }
            }
            "timer" -> {
                FocusTimer.plans.forEach { plan ->
                    ToolAction(InkIcon.Timer, timerPlanName(plan.id), if (plan.rounds > 1) stringResource(R.string.timer_crazy_8s_detail) else null) {
                        timerPlan = plan.id; timerStart = android.os.SystemClock.elapsedRealtime(); timerPaused = -1L; sheet = null
                        preferences.edit().putString("timerPlan", plan.id).apply()
                    }
                }
                if (timerPlan.isNotEmpty()) ToolAction(InkIcon.Close, stringResource(R.string.timer_stop)) { timerPlan = ""; sheet = null }
            }
            "stamps" -> {
                val groups = remember(recentStamps.isEmpty()) { (if (recentStamps.isEmpty()) emptyList() else listOf(RECENT_STAMPS)) + Professions.stampGroups(profession) }
                val group = stampGroup.takeIf { it in groups } ?: groups.first { it != RECENT_STAMPS }
                StampPicker(groups, group, { stampGroup = it; preferences.edit().putString("stampGroup", it).apply() }, recentStamps, ::addStamp)
            }
            "study" -> {
                val due = remember(notebook) { dueFlashcards(notebook) }
                StudyPanel(page, due, nextCards(notebook), beside = !inSplitView, onReview = { startReview(due) }, onCover = { startCovering() },
                    onPractice = { canvas?.flushInput(); studying = true; revealedCovers = emptyList(); reviewing = false; reviewQueue = emptyList(); if (mode == CanvasMode.Cover) mode = CanvasMode.Write; sheet = null },
                    onMistake = { circle(Circling.Mistake) }, onMemory = { sheet = null; writeFromMemory() },
                    onRounds = { if (StudyRounds.rounds(page).isEmpty()) circle(Circling.Answers) else { sheet = null; studyTools.rounds = true } })
                StudyHelp()
            }
            "gestures" -> {
                ToolToggle(stringResource(R.string.editor_write_with_finger), "", fingerDrawing, { fingerDrawing = it })
                ToolToggle(stringResource(R.string.editor_touch_zoom), "", pinchToZoom, { pinchToZoom = it })
                ToolToggle(stringResource(R.string.editor_swipe_pages), "", horizontalPageSwipe, { horizontalPageSwipe = it })
                FingerTapSettings(penButtons, { penButtons = it })
                ToolToggle(stringResource(R.string.hold_setting), stringResource(R.string.hold_setting_detail), longPressSelectEnabled, { longPressSelectEnabled = it })
                ToolToggle(stringResource(R.string.editor_hold_for_shapes), stringResource(R.string.editor_hold_for_shapes_detail), holdForShapes, { holdForShapes = it })
                HoldGestureSettings(holds, holdForShapes) { holds = it }
                ToolToggle(stringResource(R.string.editor_straight_highlighter), stringResource(R.string.editor_straight_highlighter_detail), straightHighlighter, { straightHighlighter = it })
                ToolToggle(stringResource(R.string.editor_scribble_erase), stringResource(R.string.editor_scribble_erase_detail), scribble.on, { scribble.turn(it) })
                PenButtonsSettings(penButtons, { penButtons = it }, Modifier.padding(vertical = 8.dp))
            }
            "customize toolbar" -> {
                ToolsPlaceChoice(toolsPlace) { toolsPlace = it; it.save(preferences); railFold.folded = false }
                if (toolsPlace != ToolsPlace.Top) ToolToggle(stringResource(R.string.editor_show_note_tabs), stringResource(R.string.editor_show_note_tabs_detail), showNoteTabs, {
                    showNoteTabs = it; preferences.edit().putBoolean("showNoteTabs", it).apply()
                })
                // Listed in the bar's own order: drag a grip here, or long-press the bar, to rearrange both.
                Text(stringResource(R.string.editor_toolbar_reorder_hint), fontSize = 12.sp, color = ChromeMuted)
                val tools = listOf("Template", "Layers", "Shapes", "Lasso", "Fill", "Laser", "Beautify", "Pressure", "Gestures", "Table", "Stickers", "Stamps", "Sticky", "Study", "Ask", "Timer", "Ruler", "Zoom", "Page layout", "Text", "Insert", "Web", "Beside", "Pages", "Page +", "Share", HideTools)
                    .filter { it != HideTools || toolsAtSide }.sortedBy { railOrder.indexOf(it) }
                ReorderableToolList(railOrder, tools, { railOrder = it }, { saveRailOrder(preferences, railOrder) }) { tool ->
                    Text(toolbarToolLabel(tool), Modifier.weight(1f), fontSize = 14.sp)
                    Switch(checked = tool in toolbarTools, onCheckedChange = { checked -> toolbarTools = if (checked) toolbarTools + tool else toolbarTools - tool; if (tool == "Laser" && !checked) laser.on = false; if (tool == "Beautify" && !checked) setBeautify(false); if (tool == "Study" && !checked) { endReview(); if (mode == CanvasMode.Cover) mode = CanvasMode.Write } })
                }
            }
            "page layout" -> {
                    listOf("Single Page", "Scroll").forEach { layout ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                        if (!notebook.infiniteCanvas) { canvas?.flushInput(); pageLayout = layout }
                    }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(if (layout == "Scroll") R.string.editor_layout_scroll else R.string.editor_layout_single_page), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(if (layout == "Scroll") stringResource(R.string.editor_layout_scroll_detail) else stringResource(R.string.editor_layout_single_detail), fontSize = 11.sp, color = ChromeMuted)
                        }
                            androidx.compose.material3.RadioButton(selected = effectivePageLayout == layout, onClick = {
                                if (!notebook.infiniteCanvas) { canvas?.flushInput(); pageLayout = layout }
                        })
                    }
                }
                HorizontalDivider(color = ChromeLine)
                if (effectivePageLayout == "Scroll") {
                    ToolToggle(stringResource(R.string.editor_page_boundary), stringResource(R.string.editor_page_boundary_detail), showPageBoundary, { showPageBoundary = it })
                    ToolToggle(stringResource(R.string.editor_single_finger_scroll), stringResource(R.string.editor_single_finger_scroll_detail), singleFingerSwipe, { singleFingerSwipe = it })
                }
            }
            "search" -> NotebookSearchPanel(notebook, draft, { draft = it }) { pageIndex = it; sheet = null; assist.showMatches(notebook.pages[it], draft) }
            "all tools" -> {
                val share = LocalShareNote.current
                fun action(id: String, icon: InkIcon, label: Int, onClick: () -> Unit) = RailItem(id) { InkRailButton(icon, stringResource(label), onClick, tag = "all-${stableControlSlug(id)}") }
                AllTools(railItems(all = true).filter { it.id != "Beautify" } + listOfNotNull(
                    if (clipboard.isNotEmpty()) action("Paste", InkIcon.Copy, R.string.editor_paste_strokes) { paste() } else null,
                    action("Clear", InkIcon.Eraser, if (notebook.infiniteCanvas) R.string.editor_clear_canvas else R.string.editor_clear_page) { sheet = "clear page" },
                    if (notebook.infiniteCanvas) null else action("Delete page", InkIcon.Trash, R.string.editor_delete_page) { actionPageId = page.id; sheet = "delete page" },
                    action("Search", InkIcon.Search, R.string.editor_search) { draft = ""; sheet = "search" },
                    share?.let { action("Browser", InkIcon.Screen, R.string.share_title) { sheet = null; it() } },
                    action("Rename", InkIcon.Rename, R.string.editor_rename) { draft = notebook.title; sheet = "rename" },
                    action("Tags", InkIcon.Tag, R.string.editor_sheet_tags) { selectedIds = emptySet(); draft = ""; sheet = "tags" },
                    action("Calendar", InkIcon.Calendar, R.string.calendar_name) { sheet = "calendar" },
                    action("Recordings", InkIcon.Microphone, R.string.editor_recordings) { sheet = "recordings" },
                    action("Spelling", InkIcon.Spelling, R.string.spelling_check) { sheet = null; assist.checkSpelling() },
                    action("Drawing scale", InkIcon.Dimension, R.string.editor_drawing_scale) { sheet = "drawing scale" },
                ), beautifying, { if (beautifying) setBeautify(false) else startBeautify(); sheet = null }, onChosen = { if (sheet == "all tools") sheet = null })
            }
            "clear page", "delete page" -> {
                Text(if (dialog == "clear page") stringResource(R.string.editor_clear_page_question) else stringResource(R.string.editor_delete_page_question), fontSize = 14.sp)
                TextButton(onClick = {
                    if (dialog == "clear page") {
                        canvas?.flushInput()
                        applyPage(page.copy(strokes = page.strokes.filterNot { editableLayer(it.layerId) }, texts = page.texts.filterNot { editableLayer(it.layerId) }, images = page.images.filterNot { editableLayer(it.layerId) }))
                        selectedIds = emptySet(); canvas?.deselectObject()
                    }
                    else {
                        val pages = notebook.pages.filterNot { it.id == actionPageId }
                        if (pages.isNotEmpty()) { onNotebookChange(notebook.copy(pages = pages, updatedAt = System.currentTimeMillis())); pageIndex = pageIndex.coerceAtMost(pages.lastIndex) }
                    }
                    sheet = null
                }) { Text(if (dialog == "clear page") stringResource(R.string.editor_clear_page) else stringResource(R.string.editor_delete_page)) }
            }
        }
    }
    if (dialog == "calendar") PageDayDialog(page.day, { sheet = null }) { canvas?.flushInput(); applyPage(page.copy(day = it)); sheet = null }
    if (dialog != null && dialog !in listOf("pressure", "image", "pdf", "attachment", "calendar")) {
        ToolDialog(if (dialog == "note" && page.blocks.firstOrNull { it.id == selectedBlockId }?.code == true) stringResource(R.string.editor_code_block) else editorSheetTitle(dialog), { sheet = null },
            expanded = dialog == "shapes", tall = dialog == "all tools", flush = dialog == "templates",
            // Stickers and stamps keep one size whichever tab is open (a short tab no longer shrinks the dialog).
            fixedHeight = if (dialog == "stickers" || dialog == "stamps") 520.dp else null,
            footer = if (dialog == "shapes") { {
                Button(onClick = { canvas?.flushInput(); mode = CanvasMode.Shape; if (selectedBrush.eraser) selectedBrush = previousPen; selectedIds = emptySet(); sheet = null }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.editor_draw_shape)) }
            } } else if (dialog == "all tools") { { ToolAction(InkIcon.Tools, stringResource(R.string.editor_customize_toolbar)) { sheet = "customize toolbar" } } } else null, tag = when (dialog) { "edit text" -> "Text box"; "to text" -> "Convert to text"; "tags" -> "Tags"; "outline" -> "Page outline"; else -> dialog.replaceFirstChar { it.uppercase() } }) {
            when (dialog) {
                "paper" -> {
                    val paper = com.allient.folio.InfinitePaper.parse(page.template) ?: com.allient.folio.InfinitePaper("blank")
                    fun set(next: com.allient.folio.InfinitePaper) { canvas?.flushInput(); applyPage(page.copy(template = next.template)) }
                    Text(stringResource(R.string.editor_paper_pattern), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.allient.folio.InfinitePaper.patterns.forEach { (id, label) ->
                            androidx.compose.material3.FilterChip(selected = paper.pattern == id, onClick = { set(paper.copy(pattern = id)) }, label = { Text(com.allient.folio.infinitePaperPatternName(id).removeSuffix(" paper"), fontSize = 12.sp) })
                        }
                    }
                    Text(stringResource(R.string.editor_paper_background), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    PaperColourSelect("paper-colour", stringResource(R.string.editor_paper_background), paper.color) { set(paper.copy(color = it)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_paper_spacing, paper.spacing), fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(88.dp))
                        androidx.compose.material3.Slider(paper.spacing.toFloat(), { set(paper.copy(spacing = it.roundToInt().coerceIn(1, 8))) }, Modifier.weight(1f), enabled = paper.pattern != "blank", valueRange = 1f..8f, steps = 6)
                    }
                }
                "table" -> TableSheet(tableDraft, { tableDraft = it }, ::addTable)
                "add note" -> AddStickyNote(preferences, ::addStickyNote)
                "stickers" -> StickerSheet(HomePreferencesStore.profession(context), ::addSticker)
                "pins" -> {
                    Text(stringResource(R.string.editor_pins_intro), fontSize = 12.sp, color = ChromeMuted)
                    Text(stringResource(R.string.editor_pins_help), fontSize = 12.sp)
                    TextButton(onClick = { pendingPin = Offset(viewportCenterX, viewportCenterY); editingPin = null; pinName = resources.getString(R.string.editor_pin_default_name, notebook.pins.size + 1) }) { Text(stringResource(R.string.editor_pin_current_view)) }
                    notebook.pins.forEach { pin ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            InkSymbol(InkIcon.Tag)
                            Text(pin.name, Modifier.weight(1f).clickable { canvas?.jumpTo(pin.x, pin.y, pin.zoom); sheet = null }.padding(12.dp), fontSize = 13.sp)
                            Box {
                                InkToolButton(InkIcon.More, stringResource(R.string.editor_pin_options, pin.name), { pinMenu = pin.id }, tag = english.getString(R.string.editor_pin_options, pin.name))
                                DropdownMenu(pinMenu == pin.id, { pinMenu = null }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.editor_rename)) }, onClick = { editingPin = pin; pinName = pin.name; pendingPin = Offset(pin.x, pin.y); pinMenu = null })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.editor_delete)) }, onClick = { latestOnChange(latestNotebook.copy(pins = latestNotebook.pins.filterNot { it.id == pin.id }, updatedAt = System.currentTimeMillis())); pinMenu = null })
                                }
                            }
                        }
                        HorizontalDivider(color = ChromeLine)
                    }
                    Text(pluralStringResource(R.plurals.editor_pin_count, notebook.pins.size, notebook.pins.size), fontSize = 11.sp, color = ChromeMuted)
                }
                "templates" -> {
                    var applyAll by rememberSaveable { mutableStateOf(false) }
                    val recentTemplates = notebook.pages.asReversed().map { it.template }.distinct().take(8)
                    TemplatesPanel(page, notebook, templateCategory, { templateCategory = it }, recentTemplates, ownFlow, applyAll, { applyAll = it },
                        onColour = { id ->
                            val stored = PagePaper.stored(id)
                            if (applyAll) changeAllPages { it.copy(paperColor = stored) }
                            else { canvas?.flushInput(); applyPage(page.copy(paperColor = stored)) }
                        },
                        onBuiltIn = { id ->
                            if (!applyAll) applyPage(page.withoutTemplatePicture().copy(template = id))
                            else if (latestNotebook.pages.any { it.templatePictures().isNotEmpty() }) confirmAllPages = id
                            else changeAllPages { it.copy(template = id) }
                            sheet = null
                        },
                        onOwn = { id ->
                            // Chosen from the library: the page gets its own copy on the locked Page layer, as for any picture chosen here.
                            if (applyAll && latestNotebook.pages.any { it.templatePictures().isNotEmpty() }) confirmAllPages = OWN_PREFIX + id
                            else { ownFlow.templates.find(id)?.let { repository.importTemplate(Uri.fromFile(it), notebook.id, page.id, 0, applyAll) }; sheet = null }
                        },
                        onRemoveOwn = {
                            if (applyAll) confirmAllPages = "" else applyPage(page.withoutTemplatePicture())
                            if (page.layers.none { it.id == activeLayer }) activeLayer = startLayer(page.layers)
                            sheet = null
                        })
                }
                "pens" -> BrushSettings(if (selectedBrush.eraser) previousPen else selectedBrush, brushState.options, ::updateBrush, ::deleteBrush, ::pickPageColor)
                "layers" -> LayerControls(page, activeLayer, { activeLayer = it }, ::applyPage)
                "shapes" -> {
                    val shapeWidthMm = brushWidthMillimetres(shapeWidth, drawingViewportWidthPx, panelXdpi)
                    val shapeMinMm = brushWidthMillimetres(.5f, drawingViewportWidthPx, panelXdpi)
                    val shapeMaxMm = brushWidthMillimetres(32f, drawingViewportWidthPx, panelXdpi)
                    ShapeChoices(shape) { kind ->
                        canvas?.flushInput(); shape = kind; shapePicked = true; mode = CanvasMode.Shape
                        if (selectedBrush.eraser) selectedBrush = previousPen
                        selectedIds = emptySet()
                    }
                    HorizontalDivider(color = ChromeLine)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_line_style), Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        ShapeLineStyleChoices(shapeLineStyle.name.lowercase(), Modifier) { shapeLineStyle = it }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.editor_line_width), Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(stringResource(R.string.editor_width_mm, shapeWidthMm), fontSize = 12.sp, color = ChromeMuted)
                    }
                    VariableWidthSlider(shapeWidthMm, shapeMinMm, shapeMaxMm, Modifier.fillMaxWidth().height(34.dp), stringResource(R.string.editor_shape_line_width)) { shapeWidth = brushWidthDocumentUnits(it, drawingViewportWidthPx, panelXdpi).coerceIn(.5f, 32f) }
                    HorizontalDivider(color = ChromeLine)
                    // A shape always keeps something visible: no border turns the fill on, no fill brings the border back.
                    InkColorOptions(shapeColor, { shapeColor = it; shapeBorderNone = false }, ::pickPageColor,
                        onClear = { shapeBorderNone = true; shapeFilled = true }, transparentSelected = shapeBorderNone, title = stringResource(R.string.editor_border))
                    HorizontalDivider(color = ChromeLine)
                    InkColorOptions(shapeFillColor, { shapeFillColor = it; shapeFilled = true }, ::pickPageColor,
                        onClear = { shapeFilled = false; shapeBorderNone = false }, transparentSelected = !shapeFilled, title = stringResource(R.string.editor_fill))
                }
                "eraser" -> EraserControls(eraserMode,
                    brushWidthMillimetres(eraserWidth, drawingViewportWidthPx, panelXdpi),
                    brushWidthMillimetres(4f, drawingViewportWidthPx, panelXdpi),
                    brushWidthMillimetres(80f, drawingViewportWidthPx, panelXdpi), eraseActiveLayerOnly, autoReturnToPen,
                    onMode = { eraserMode = it; selectEraser() }, onWidth = { eraserWidth = brushWidthDocumentUnits(it, drawingViewportWidthPx, panelXdpi).coerceIn(4f, 80f) },
                    onScope = { eraseActiveLayerOnly = it }, onAutoReturn = { autoReturnToPen = it },
                    onClearLayer = { sheet = "erase layer ink" }, onClearAll = { sheet = "erase all ink" })
                "erase layer ink", "erase all ink" -> {
                    Text(if (dialog == "erase layer ink") stringResource(R.string.editor_clear_layer_question) else stringResource(R.string.editor_clear_all_layers_question), fontSize = 14.sp)
                    Text(stringResource(R.string.editor_clear_layers_detail), fontSize = 12.sp, color = ChromeMuted)
                    TextButton(onClick = {
                        canvas?.flushInput()
                        val shouldClear = { layerId: String -> dialog == "erase all ink" || layerId == activeLayer }
                        applyPage(page.copy(strokes = page.strokes.filterNot { shouldClear(it.layerId) },
                            texts = page.texts.filterNot { shouldClear(it.layerId) },
                            images = page.images.filterNot { shouldClear(it.layerId) }))
                        selectedIds = emptySet(); sheet = null
                        if (autoReturnToPen) { selectedBrush = previousPen; mode = CanvasMode.Write }
                    }) { Text(stringResource(R.string.editor_clear_layer)) }
                }
                "lasso" -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LassoKind.entries.forEach { kind -> DrawingChoice(when (kind) { LassoKind.Smart -> stringResource(R.string.editor_lasso_smart); LassoKind.Freeform -> stringResource(R.string.editor_lasso_freehand); LassoKind.Rectangle -> stringResource(R.string.editor_lasso_rectangle) }, kind == lassoKind, {
                                canvas?.flushInput(); lassoKind = kind; kind.save(preferences); mode = CanvasMode.Lasso; selectedIds = emptySet(); sheet = null
                            }, Modifier.weight(1f), tag = when (kind) { LassoKind.Smart -> "Smart lasso"; LassoKind.Freeform -> "Freehand"; LassoKind.Rectangle -> "Rectangle" }) { InkSymbol(if (kind == LassoKind.Rectangle) InkIcon.RectangleSelect else InkIcon.Lasso) } }
                        }
                        ToolAction(InkIcon.Layers, stringResource(R.string.editor_select_all)) {
                            selectedIds = page.strokes.filter { editableLayer(it.layerId) }.map { it.id }.toSet()
                            mode = CanvasMode.Lasso; sheet = null
                        }
                        ToolToggle(stringResource(R.string.editor_lasso_auto_switch), "", lassoAutoSwitch, { lassoAutoSwitch = it })
                    }
                    if (clipboard.isNotEmpty()) ToolAction(InkIcon.Copy, stringResource(R.string.editor_paste_strokes)) { paste(); sheet = null }
                }
                "selection" -> {
                    // Only what the bar beside the selection does not already show, grouped by what it does: change it,
                    // stack it, file it.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolTile(InkIcon.Cut, stringResource(R.string.editor_cut), Modifier.weight(1f)) { canvas?.flushInput(); clipboard = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }; deleteSelection(); sheet = null }
                        ToolTile(InkIcon.Hand, stringResource(R.string.editor_move_selection), Modifier.weight(1f)) { canvas?.flushInput(); mode = CanvasMode.MoveSelection; sheet = null }
                        // Resizing keeps the panel open, so it can be tapped until the size is right.
                        ToolTile(InkIcon.Add, stringResource(R.string.editor_larger), Modifier.weight(1f)) { transformSelection(scale = 1.1f) }
                        ToolTile(InkIcon.Minus, stringResource(R.string.editor_smaller), Modifier.weight(1f)) { transformSelection(scale = 1f / 1.1f) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolTile(InkIcon.BringFront, stringResource(R.string.editor_bring_to_front), Modifier.weight(1f)) {
                            canvas?.flushInput(); applyPage(page.copy(strokes = page.strokes.filterNot { it.id in selectedIds } + page.strokes.filter { it.id in selectedIds })); sheet = null
                        }
                        ToolTile(InkIcon.SendBack, stringResource(R.string.editor_send_to_back), Modifier.weight(1f)) {
                            canvas?.flushInput(); applyPage(page.copy(strokes = page.strokes.filter { it.id in selectedIds } + page.strokes.filterNot { it.id in selectedIds })); sheet = null
                        }
                    }
                    Column {
                        ToolAction(InkIcon.Layers, stringResource(R.string.editor_move_to_layer)) { sheet = "selection layer" }
                        if (chat != null) ToolAction(InkIcon.Chat, stringResource(R.string.chat_ask_this)) { canvas?.flushInput(); chat.askInk(page.strokes.filter { it.id in selectedIds }); selectedIds = emptySet(); web.close(); beside.close(); sheet = null }
                        ToolAction(InkIcon.Web, stringResource(R.string.web_search_web)) { canvas?.flushInput(); assist.searchInk(page.strokes.filter { it.id in selectedIds }); sheet = null }
                        ToolAction(InkIcon.Spelling, stringResource(R.string.spelling_check)) { val ids = selectedIds; canvas?.flushInput(); selectedIds = emptySet(); assist.checkSpelling(ids); sheet = null }
                        ToolAction(InkIcon.Tag, stringResource(R.string.editor_tag_selection)) { draft = ""; sheet = "tags" }
                        ToolAction(InkIcon.Cards, stringResource(R.string.editor_make_flashcard), stringResource(R.string.editor_make_flashcard_detail)) {
                            canvas?.flushInput(); if (canvas?.coverSelection() == true) selectedIds = emptySet(); sheet = null
                        }
                        ToolAction(InkIcon.Mistake, stringResource(R.string.mistake_save), stringResource(R.string.mistake_save_detail)) { sheet = null; saveMistake() }
                        ToolAction(InkIcon.Close, stringResource(R.string.editor_deselect)) { selectedIds = emptySet(); if (mode == CanvasMode.MoveSelection) mode = CanvasMode.Lasso; sheet = null }
                    }
                }
                "arrange" -> {
                    val target = selectedObjectId ?: selectedBlockId
                    fun move(step: PageOrder.Move) { canvas?.flushInput(); target?.let { applyPage(PageOrder.reorder(page, it, step)) } }
                    Text(stringResource(R.string.editor_arrange_help), fontSize = 12.sp, color = ChromeMuted)
                    ToolAction(InkIcon.BringFront, stringResource(R.string.editor_bring_to_front)) { move(PageOrder.Move.Front); sheet = null }
                    ToolAction(InkIcon.BringFront, stringResource(R.string.editor_bring_forward), stringResource(R.string.editor_one_step_up)) { move(PageOrder.Move.Forward) }
                    ToolAction(InkIcon.SendBack, stringResource(R.string.editor_send_backward), stringResource(R.string.editor_one_step_down)) { move(PageOrder.Move.Backward) }
                    ToolAction(InkIcon.SendBack, stringResource(R.string.editor_send_to_back)) { move(PageOrder.Move.Back); sheet = null }
                    // A text box or picture can be a flashcard too: the cover hides it, to be asked later.
                    if (selectedObjectId != null) ToolAction(InkIcon.Cards, stringResource(R.string.editor_make_flashcard), stringResource(R.string.editor_make_flashcard_detail)) {
                        canvas?.flushInput(); canvas?.coverSelection(); sheet = null
                    }
                }
                "note" -> page.blocks.firstOrNull { it.id == selectedBlockId }?.let { block ->
                    StickyNoteEditor(block, { changed -> updateBlock { changed } }, onDone = { sheet = null },
                        pagePosition = if (notebook.infiniteCanvas || notebook.pages.size < 2) null else safeIndex to notebook.pages.size,
                        onMovePage = { direction ->
                            canvas?.flushInput()
                            val area = android.graphics.RectF(block.x, block.y, block.x + block.width, block.y + block.height)
                            fun inside(x: Float, y: Float) = area.contains(x, y)
                            // The same content a drag carries: ink, text and pictures whose centre is on the note.
                            val strokeIds = page.strokes.filter { s -> s.points.isNotEmpty() && inside((s.points.minOf { it.x } + s.points.maxOf { it.x }) / 2f, (s.points.minOf { it.y } + s.points.maxOf { it.y }) / 2f) }.map { it.id }.toSet()
                            val objectIds = (page.texts.filter { it.kind == "plain" && inside(it.x, it.y) }.map { it.id } + page.images.filter { inside(it.x + it.width / 2f, it.y + it.height / 2f) }.map { it.id }).toSet()
                            moveNoteToPage(page, block.id, direction, strokeIds, objectIds)
                        }) { id, text, styles ->
                        // The text is kept when the panel closes (the latest page, so style changes made meanwhile stay).
                        if (page.blocks.any { it.id == id && (it.text != text || it.styles != styles) }) applyPage(page.copy(blocks = page.blocks.map { if (it.id == id) it.copy(text = text, styles = styles) else it }))
                    }
                }
                "table" -> page.blocks.firstOrNull { it.id == selectedBlockId }?.let { block ->
                    TableStructureControls(block, cellSelection, { changed -> updateBlock { changed } }, { cellSelection = it; if (it == null) cellAnchor = null })
                }
                "table style" -> page.blocks.firstOrNull { it.id == selectedBlockId }?.let { block -> TableStyleControls(block) { changed -> updateBlock { changed } } }
                "to text" -> {
                    val strokes = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }
                    fun textBox(text: String, below: Boolean, choice: FontChoice) =
                        handwritingTextBox(context, strokes, text, below, choice, notebook.infiniteCanvas && !endlessPage, canvas?.pageShape ?: 1.6f)
                    ConvertToTextPanel(strokes, page.paperColor,
                        onReplace = { text, choice, asInk ->
                            canvas?.flushInput()
                            val (changed, letters) = replaceHandwriting(page, strokes, textBox(text, below = false, choice), asInk, canvas?.pageShape ?: 1.6f)
                            beautifyHandled += letters
                            applyPage(changed); selectedIds = letters; sheet = null
                        },
                        onAdd = { text, choice -> canvas?.flushInput(); applyPage(page.copy(texts = page.texts + textBox(text, below = true, choice))); sheet = null },
                        onCode = { text ->
                            canvas?.flushInput()
                            // The block takes the writing's place: as wide as it was (at least 40 % of the page), a line per row.
                            val points = strokes.flatMap { it.points }
                            val left = points.minOf { it.x }; val top = points.minOf { it.y }
                            val width = (points.maxOf { it.x } - left).coerceIn(.4f, 1f)
                            val lines = text.count { it == '\n' } + 1
                            val height = ((lines * 12f * 1.35f + 24f) / 600f / (canvas?.pageShape ?: 1.6f)).coerceIn(.05f, 1f)
                            val x = if (notebook.infiniteCanvas && !endlessPage) left else left.coerceIn(0f, 1f - width)
                            val y = if (notebook.infiniteCanvas) top else top.coerceIn(0f, (1f - height).coerceAtLeast(0f))
                            val block = newSticky(x, y, width, height, activeLayer).copy(code = true, fill = CodeFill, text = text, textSize = 12f, z = frontUnderInk())
                            applyPage(page.copy(strokes = page.strokes.filterNot { stroke -> strokes.any { it.id == stroke.id } }, blocks = page.blocks + block))
                            selectedIds = emptySet(); selectedBlockId = block.id; sheet = null
                        },
)
                }
                "selection layer" -> LayerControls(page, activeLayer, { activeLayer = it }, ::applyPage,
                    onChooseDestination = { updated, destination ->
                        canvas?.flushInput()
                        applyPage(updated.copy(strokes = updated.strokes.map {
                            if (it.id in selectedIds && editableLayer(it.layerId)) it.copy(layerId = destination) else it
                        }))
                        activeLayer = destination; sheet = null
                    })
                "delete selection" -> {
                    val selection = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }
                    val question = if (selection.size == 1) stringResource(
                        if (selection.single().engine == "shape-v1") { if (selection.single().points.size <= 2) R.string.editor_delete_line_question else R.string.editor_delete_shape_question } else R.string.editor_delete_trace_question
                    ) else pluralStringResource(R.plurals.editor_delete_selection_question, selection.size, selection.size)
                    Text(question, fontSize = 14.sp)
                    Text(stringResource(R.string.editor_delete_undo_hint), fontSize = 12.sp, color = ChromeMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { sheet = null }) { Text(stringResource(R.string.editor_no)) }
                        TextButton(onClick = { deleteSelection(); sheet = null }) { Text(stringResource(R.string.editor_yes_delete)) }
                    }
                }
                "selection style" -> {
                    val selection = page.strokes.filter { it.id in selectedIds && editableLayer(it.layerId) }
                    val fillable = selection.filter { it.points.size >= 3 && !ShapeConnections.isConnector(it) && (if (SolidPen.isCoded(it)) SolidPen.fills(it.points).isNotEmpty() else it.filled ||
                        (kotlin.math.abs(it.points.first().x - it.points.last().x) < .003f && kotlin.math.abs(it.points.first().y - it.points.last().y) < .003f)) }.map { it.id }.toSet()
                    var editingFill by remember { mutableStateOf(fillable.isNotEmpty()) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        listOf(true to stringResource(R.string.editor_fill), false to stringResource(R.string.editor_border)).forEach { (fill, label) ->
                            val chosen = editingFill == fill
                            Surface(shape = RoundedCornerShape(14.dp), color = if (chosen) FolioColors.AccentSoft else FolioColors.SurfaceRaised,
                                border = androidx.compose.foundation.BorderStroke(1.dp, if (chosen) FolioColors.SageStrong else ChromeLine),
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).selectable(selected = chosen, enabled = !fill || fillable.isNotEmpty(), role = Role.RadioButton, onClick = { editingFill = fill })) {
                                Text(label, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), color = ChromeInk, fontSize = 13.sp)
                            }
                        }
                    }
                    val first = selection.firstOrNull()
                    val currentColor = if (editingFill) first?.fillColor ?: first?.color ?: fillColor else first?.color ?: shapeColor
                    InkColorOptions(currentColor, { color ->
                        applyPage(page.copy(strokes = page.strokes.map { stroke ->
                            when {
                                stroke.id !in selectedIds || !editableLayer(stroke.layerId) -> stroke
                                editingFill && stroke.id in fillable -> stroke.copy(filled = true, fillColor = color)
                                !editingFill -> stroke.copy(color = color,
                                    fillColor = if (stroke.filled && stroke.fillColor == null && !ShapeConnections.isConnector(stroke)) stroke.color else stroke.fillColor)
                                else -> stroke
                            }
                        }))
                    }, ::pickPageColor, onClear = if (editingFill) { {
                        applyPage(page.copy(strokes = page.strokes.map { if (it.id in fillable) it.copy(filled = false, fillColor = null,
                            color = if (it.color ushr 24 == 0) it.color or 0xFF000000.toInt() else it.color) else it }))
                    } } else if (selection.any { it.filled }) { {
                        applyPage(page.copy(strokes = page.strokes.map { if (it.id in selectedIds && it.filled && editableLayer(it.layerId))
                            it.copy(color = it.color and 0xFFFFFF, fillColor = it.fillColor ?: it.color) else it }))
                    } } else null, transparentSelected = if (editingFill) selection.filter { it.id in fillable }.all { !it.filled }
                        else selection.isNotEmpty() && selection.all { android.graphics.Color.alpha(it.color) == 0 })
                    if (!editingFill) {
                        var width by remember(first?.id, first?.width) { mutableFloatStateOf(first?.width ?: 3f) }
                        val widthMm = brushWidthMillimetres(width, drawingViewportWidthPx, panelXdpi)
                        Text(stringResource(R.string.editor_border_width_mm, widthMm), fontSize = 13.sp)
                        Slider(value = width.coerceIn(.5f, 32f), onValueChange = { width = it }, valueRange = .5f..32f,
                            onValueChangeFinished = { applyPage(page.copy(strokes = page.strokes.map {
                                if (it.id in selectedIds && editableLayer(it.layerId)) it.copy(width = width) else it
                            })) })
                        ShapeLineStyleChoices(first?.lineStyle ?: "solid") { style ->
                            applyPage(page.copy(strokes = page.strokes.map { if (it.id in selectedIds && editableLayer(it.layerId)) it.copy(lineStyle = style.name.lowercase()) else it }))
                        }
                    }
                    Text(stringResource(R.string.editor_fill_border_help), fontSize = 12.sp, color = ChromeMuted)
                }
                "selection color" -> {
                    val current = page.strokes.firstOrNull { it.id in selectedIds }?.color ?: 0xFF252525.toInt()
                    InkColorOptions(current, { color ->
                        applyPage(page.copy(strokes = page.strokes.map { if (it.id in selectedIds && editableLayer(it.layerId)) it.copy(color = (it.color and 0xFF000000.toInt()) or (color and 0xFFFFFF)) else it }))
                    }, ::pickPageColor)
                }
                "fill" -> {
                    InkColorOptions(fillColor, { fillColor = it }, ::pickPageColor)
                    Text(stringResource(R.string.editor_fill_help), fontSize = 12.sp, color = ChromeMuted)
                    Button(onClick = { mode = CanvasMode.Fill; sheet = null }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.editor_use_fill)) }
                }
                "text" -> {
                    ToolAction(InkIcon.Add, stringResource(R.string.editor_add_text_box)) { if (requireEditableLayer()) { editingTextId = null; draft = ""; sheet = "edit text" } }
                    ToolAction(InkIcon.Hand, stringResource(R.string.editor_arrange_objects), stringResource(R.string.editor_arrange_objects_detail)) { mode = CanvasMode.Objects; sheet = null }
                    page.texts.forEach { text ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text.text.take(60), Modifier.weight(1f).clickable { editingTextId = text.id; draft = text.text; sheet = "edit text" }, fontSize = 13.sp)
                            InkToolButton(InkIcon.Trash, stringResource(R.string.editor_delete_text_box), { if (editableLayer(text.layerId)) applyPage(page.copy(texts = page.texts.filterNot { it.id == text.id })) }, enabled = editableLayer(text.layerId), tag = english.getString(R.string.editor_delete_text_box))
                        }
                    }
                    Text(stringResource(R.string.editor_text_boxes_hint), fontSize = 11.sp, color = ChromeMuted)
                }
                "card" -> editingText?.let { card ->
                    CardEditor(card, notebook, repository.notebooks) { edited ->
                        canvas?.flushInput()
                        applyPage(page.copy(texts = page.texts.map { if (it.id == edited.id) it.copy(text = edited.text, target = edited.target, fill = edited.fill, color = edited.color) else it }))
                        sheet = null
                    }
                }
                "timestamp" -> DateCardEditor(editingText?.takeIf { it.kind == "timestamp" }) { marker, words, moment ->
                    val updated = marker?.copy(text = words, target = moment)
                        ?: nextMarkerPosition().let { (x, y) -> InkText(text = words, x = x, y = y, layerId = activeLayer, kind = "timestamp", target = moment, boxWidth = .45f) }
                    applyPage(page.copy(texts = page.texts.filterNot { it.id == updated.id } + updated))
                    sheet = null
                }
                "tags" -> NotebookTags(notebook, writingTags, repository.notebooks.filter { it.id != notebook.id },
                    selected = if (selectedIds.isEmpty()) null else page.strokes.filter { it.id in selectedIds }.flatMap { it.tags }.distinct(), strokes = selectedIds.size,
                    onAdd = { tag ->
                        if (selectedIds.isNotEmpty()) applyPage(page.copy(strokes = page.strokes.map { if (it.id in selectedIds) it.copy(tags = (it.tags + tag).distinct()) else it }))
                        else onNotebookChange(notebook.copy(tags = (notebook.tags + tag).distinct(), updatedAt = System.currentTimeMillis()))
                    },
                    onRemove = { tag ->
                        if (selectedIds.isNotEmpty()) applyPage(page.copy(strokes = page.strokes.map { if (it.id in selectedIds && tag in it.tags) it.copy(tags = it.tags - tag) else it }))
                        else onNotebookChange(notebook.copy(tags = notebook.tags - tag, updatedAt = System.currentTimeMillis()))
                    },
                    onRemoveFromWriting = ::untagWriting, onPage = { pageIndex = it; sheet = null })
                "edit text", "rename", "outline" -> {
                    // Kept with its selection so a symbol goes in at the caret; follows the draft when it changes elsewhere.
                    var field by remember(dialog) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(draft, androidx.compose.ui.text.TextRange(draft.length))) }
                    if (field.text != draft) field = androidx.compose.ui.text.input.TextFieldValue(draft, androidx.compose.ui.text.TextRange(draft.length))
                    var styles by remember(dialog) { mutableStateOf(if (dialog == "edit text") editingText?.styles.orEmpty() else "") }
                    WithStyledPaste { paste -> OutlinedTextField(field, { now ->
                        if (dialog == "edit text") paste.read(field, now, styles).let { (read, worn) -> field = read; styles = worn } else field = now
                        draft = field.text
                    }, visualTransformation = StyledField(styles), modifier = Modifier.fillMaxWidth().testTag("text-field-$dialog"), label = { Text(when(dialog) { "edit text" -> stringResource(R.string.editor_field_text); "rename" -> stringResource(R.string.editor_field_notebook_name); else -> stringResource(R.string.editor_field_outline) }) }, singleLine = dialog != "edit text", maxLines = if (dialog == "edit text") 10 else 1) }
                    if (dialog == "edit text") {
                        val baseText = editingText
                        var size by remember(baseText?.id) { mutableFloatStateOf(baseText?.size?.takeIf { it.isFinite() } ?: 22f) }
                        var textColor by remember(baseText?.id) { mutableIntStateOf(baseText?.color ?: 0xFF252525.toInt()) }
                        var font by remember(baseText?.id) { mutableStateOf(baseText?.font ?: "Sans") }
                        // An imported document's own font files stay until a built-in font is picked.
                        var fontFiles by remember(baseText?.id) { mutableStateOf(baseText?.fontFiles.orEmpty()) }
                        var bold by remember(baseText?.id) { mutableStateOf(baseText?.bold ?: false) }
                        var italic by remember(baseText?.id) { mutableStateOf(baseText?.italic ?: false) }
                        var underline by remember(baseText?.id) { mutableStateOf(baseText?.underline ?: false) }
                        var alignment by remember(baseText?.id) { mutableStateOf(baseText?.alignment ?: "Start") }
                        var lineSpacing by remember(baseText?.id) { mutableFloatStateOf(baseText?.lineSpacing?.takeIf { it.isFinite() } ?: 1f) }
                        var showTextColors by remember(baseText?.id) { mutableStateOf(false) }
                        val chosenFont = FontChoice.of(font, fontFiles)
                        // An imported document's own face stays on offer after trying another one.
                        val documentFiles = remember(baseText?.id) { FontChoice.of(baseText?.font ?: "Sans", baseText?.fontFiles.orEmpty()).files }
                        FontSelector(chosenFont, { choice -> font = choice.builtIn; fontFiles = choice.storedFiles(context) }, documentFiles, sample = draft)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            // With words selected, only they change.
                            val chosen = field.selection.takeIf { !it.collapsed }
                            fun worn(flag: Int) = chosen?.let { range -> TextStyles.flags(styles, draft).let { all -> (range.min until range.max).all { all[it] and flag != 0 } } } == true
                            fun wear(flag: Int) = chosen?.also { styles = TextStyles.toggled(styles, draft, it.min, it.max, flag) } != null
                            FilterChip(selected = bold || worn(TextStyles.BOLD), onClick = { if (bold || !wear(TextStyles.BOLD)) bold = !bold }, label = { Text(stringResource(R.string.editor_bold), fontWeight = FontWeight.Bold) })
                            FilterChip(selected = italic || worn(TextStyles.ITALIC), onClick = { if (italic || !wear(TextStyles.ITALIC)) italic = !italic }, label = { Text(stringResource(R.string.editor_italic), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) })
                            FilterChip(selected = underline || worn(TextStyles.UNDERLINE), onClick = { if (underline || !wear(TextStyles.UNDERLINE)) underline = !underline }, label = { Text(stringResource(R.string.editor_underline), textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline) })
                        }
                        var showSymbols by rememberSaveable { mutableStateOf(false) }
                        OutlinedButton(onClick = { showSymbols = !showSymbols }, modifier = Modifier.fillMaxWidth().testTag("text-symbols"), shape = RoundedCornerShape(12.dp)) {
                            Text(if (showSymbols) stringResource(R.string.editor_hide_symbols) else stringResource(R.string.editor_symbols))
                        }
                        if (showSymbols) SymbolPicker({ symbol ->
                            val (text, caret) = ClinicalSymbols.insert(field.text, field.selection.start, field.selection.end, symbol)
                            field = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(caret)); styles = TextStyles.adjusted(styles, draft, text); draft = text
                        }, Modifier.fillMaxWidth())
                        // New text starts here; the default colour turns light only on bare dark paper.
                        val newTextY = (.15f + page.texts.size * .07f).coerceAtMost(.85f)
                        val textAspect = canvas?.let { if (it.pageAspect > 0f) it.pageAspect else null } ?: pageHeightRatio(notebook.widePageAspect ?: 0f)
                        val onBarePaper = page.barePaperAt(baseText?.x ?: .16f, (baseText?.y ?: newTextY) - .005f, textAspect)
                        val shownColor = if (baseText == null) page.inkAt(.16f, newTextY - .005f, textAspect, textColor) else textColor
                        // The words as they will look on the page: face, style and colour.
                        if (draft.isNotBlank()) Text(StyledWords.annotated(StyledText(draft, styles)), Modifier.fillMaxWidth().background(if (onBarePaper) Color(PagePaper.argb(page.paperColor)) else FolioColors.Page, RoundedCornerShape(12.dp)).padding(12.dp),
                            fontFamily = remember(chosenFont) { chosenFont.family(context) }, fontSize = 24.sp, color = Color(shownColor), maxLines = 4,
                            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                            textDecoration = if (underline) androidx.compose.ui.text.style.TextDecoration.Underline else null)
                        OutlinedButton(onClick = { showTextColors = !showTextColors }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Box(Modifier.size(18.dp).clip(CircleShape).background(Color(shownColor)).border(1.dp, ChromeLine, CircleShape))
                            Spacer(Modifier.width(8.dp)); Text(if (showTextColors) stringResource(R.string.editor_hide_colors) else stringResource(R.string.editor_text_color))
                        }
                        if (showTextColors) InkColorOptions(textColor, { textColor = it }, ::pickPageColor)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.editor_alignment), fontSize = 12.sp, color = ChromeMuted)
                            listOf("Start", "Center", "End").forEach { option -> FilterChip(selected = alignment == option, onClick = { alignment = option }, label = { Text(stringResource(when (option) { "Center" -> R.string.editor_align_center; "End" -> R.string.editor_align_end; else -> R.string.editor_align_start })) }) }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.editor_line_spacing_value, lineSpacing), fontSize = 12.sp)
                            Slider(value = lineSpacing, onValueChange = { lineSpacing = it }, valueRange = .7f..2f)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.editor_text_size_value, size.toInt()), fontSize = 12.sp)
                            Slider(value = size, onValueChange = { size = it }, valueRange = 12f..96f)
                        }
                        Button(enabled = draft.isNotBlank(), onClick = {
                            if (!editableLayer(editingText?.layerId ?: activeLayer)) { message = resources.getString(R.string.editor_error_choose_layer); return@Button }
                            val text = (editingText ?: InkText(text = draft, layerId = activeLayer, y = newTextY)).copy(text = draft, styles = styles, size = size, color = shownColor, font = font, fontFiles = fontFiles, bold = bold, italic = italic, underline = underline, alignment = alignment, lineSpacing = lineSpacing)
                            // Long lines break at the page's edge, like in a text area, so the text stays on the page and selectable.
                            val fitted = HandwritingLayout.fit(text, if (notebook.infiniteCanvas && !endlessPage) .9f else (.97f - text.x).coerceAtLeast(.25f))
                            applyPage(page.copy(texts = page.texts.filterNot { it.id == fitted.id } + fitted)); sheet = null
                        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.editor_apply_text)) }
                    } else {
                        TextButton(enabled = dialog == "outline" || draft.isNotBlank(), onClick = {
                            when(dialog) {
                                "rename" -> onNotebookChange(notebook.copy(title = draft.trim(), updatedAt = System.currentTimeMillis()))
                                "outline" -> {
                                    val target = notebook.pages.firstOrNull { it.id == actionPageId } ?: page
                                    val changed = target.copy(outline = draft.trim())
                                    if (target.id == page.id) applyPage(changed) else replacePage(changed)
                                }
                            }
                            sheet = null
                        }) { Text(stringResource(R.string.editor_save)) }
                    }
                }
                else -> pageSheets(dialog)
            }
        }
    }
    confirmAllPages?.let { template ->
        AlertDialog(onDismissRequest = { confirmAllPages = null }, title = { Text(stringResource(R.string.editor_template_remove_all_title)) },
            text = { Text(stringResource(R.string.editor_template_remove_all_text)) },
            confirmButton = { TextButton(onClick = {
                if (template.startsWith(OWN_PREFIX)) ownFlow.templates.find(template.removePrefix(OWN_PREFIX))?.let { repository.importTemplate(Uri.fromFile(it), notebook.id, page.id, 0, true); sheet = null }
                else changeAllPages { target -> target.withoutTemplatePicture().let { if (template.isEmpty()) it else it.copy(template = template) } }
                confirmAllPages = null
            }, modifier = Modifier.testTag("confirm-remove-templates")) { Text(stringResource(R.string.editor_template_remove_all_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmAllPages = null }) { Text(stringResource(R.string.editor_cancel)) } })
    }
    ownFlow.Dialogs()
    templatePdf?.let { uri ->
        val target = importPageId
        fun close() { templatePdf = null; importPageId = null }
        PdfPageDialog(templatePdfPages, key = uri, onUse = { number -> if (target != null) repository.importTemplate(Uri.parse(uri), notebook.id, target, number - 1, templateForAll); close() }, onDismiss = ::close)
    }
    message?.let { text -> AlertDialog(onDismissRequest = { message = null }, title = { Text("Folio") }, text = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(R.string.editor_ok)) } }) }
    pendingPin?.let { location -> AlertDialog(onDismissRequest = { pendingPin = null }, title = { Text(if (editingPin == null) stringResource(R.string.editor_add_pin) else stringResource(R.string.editor_rename_pin)) },
        text = { OutlinedTextField(pinName, { pinName = it }, label = { Text(stringResource(R.string.editor_pin_name)) }, singleLine = true) },
        confirmButton = { TextButton(enabled = pinName.isNotBlank(), onClick = {
            val current = latestNotebook
            val pin = editingPin?.copy(name = pinName.trim()) ?: CanvasPin(name = pinName.trim(), x = location.x, y = location.y, zoom = zoom)
            latestOnChange(current.copy(pins = if (editingPin == null) current.pins + pin else current.pins.map { if (it.id == pin.id) pin else it }, updatedAt = System.currentTimeMillis()))
            pendingPin = null; editingPin = null
        }) { Text(stringResource(R.string.editor_save_pin)) } }, dismissButton = { TextButton(onClick = { pendingPin = null }) { Text(stringResource(R.string.editor_cancel)) } }) }
    markerToDelete?.let { id -> AlertDialog(
        onDismissRequest = { markerToDelete = null },
        title = { Text(stringResource(R.string.editor_remove_marker_question)) },
        text = { Text(stringResource(R.string.editor_remove_marker_detail)) },
        confirmButton = { TextButton(onClick = {
            canvas?.flushInput()
            applyPage(page.copy(texts = page.texts.filterNot { it.id == id && editableLayer(it.layerId) }))
            canvas?.deselectObject(); markerToDelete = null
        }) { Text(stringResource(R.string.editor_remove)) } },
        dismissButton = { TextButton(onClick = { markerToDelete = null }) { Text(stringResource(R.string.editor_cancel)) } },
    ) }

    @Composable fun Rail() {
        // Last in the order it stands at the foot, where it never scrolls away; moved up, it goes with the others.
        val hideAtFoot = railOrder.lastOrNull() == HideTools && HideTools in toolbarTools
        val items = railItems(all = false).filterNot { hideAtFoot && it.id == HideTools }
        Column(Modifier.width(RailWidth).fillMaxHeight().background(FolioColors.Surface)) {
            ReorderableRail(railOrder, items, { railOrder = it }, { saveRailOrder(preferences, railOrder) }) {
                InkRailButton(InkIcon.ToolCase, stringResource(R.string.editor_all_tools_short), { openToolPanel("all tools") }, sheet == "all tools", tag = "rail-tools")
                if (hideAtFoot) FoldRail(railOnRight, railFold)
            }
        }
    }
    // A lambda of its own keeps this function under the JVM's 64 KB limit.
    val bars: @Composable () -> Unit = {
        val screenWidthDp = LocalConfiguration.current.screenWidthDp
        val compactBar = screenWidthDp < 600
        @Composable fun Places() = EditorPlaceBar(compactBar, notebook.title, if (showNoteTabs) ({
                DocumentTabs(recentNotes, notebook.id,
                    listTitle = stringResource(R.string.editor_recent_notes), tagPrefix = "notebook-note", height = PlaceBarHeight,
                    onHideTabs = { showNoteTabs = false; preferences.edit().putBoolean("showNoteTabs", false).apply() },
                    onCloseOthers = {
                        closedNoteTabs = (closedNoteTabs + recentNotes.map { it.id }.filter { it != notebook.id }).toList().takeLast(128).toSet()
                        preferences.edit().putStringSet("closedNoteTabs", closedNoteTabs).apply()
                    },
                    onSelect = { id -> if (id != notebook.id) { save(); onNavigateNotebook(id, null) } },
                    onClose = { id ->
                        closedNoteTabs = (closedNoteTabs + id).toList().takeLast(128).toSet()
                        preferences.edit().putStringSet("closedNoteTabs", closedNoteTabs).apply()
                        if (id == notebook.id) {
                            save()
                            val next = recentNotes.firstOrNull { it.id != id }
                            if (next == null) onBack() else onNavigateNotebook(next.id, null)
                        }
                    },
                )
            }) else null, backLabel, onBack = { save(); onBack() }, undo = if (undoStack.isNotEmpty() || beside.undoes(false)) ::undo else null, redo = if (redoStack.isNotEmpty() || beside.redoes(false)) ::redo else null,
            page = if (notebook.infiniteCanvas) -1 else safeIndex, pageCount = notebook.pages.size, onPage = { canvas?.flushInput(); pageIndex = it }, onPages = { canvas?.flushInput(); showPages = true },
            onAddPage = { addPage("Last Page") }, onPins = { sheet = "pins" }, saveFailed = saveError != null, onSaveAgain = { message = saveError; save() }, onFocus = { focusMode = true; sheet = null },
            tags = (notebook.tags + writingTags.keys).distinctBy { it.lowercase() }, onTags = { canvas?.flushInput(); selectedIds = emptySet(); sheet = "tags" })
        @Composable fun Write() = EditorWriteBar(brushState.presets.size, compactBar, writing = mode == CanvasMode.Write && !selectedBrush.eraser && !laser.on, brush = selectedBrush, erasing = selectedBrush.eraser && mode == CanvasMode.Write && sheet == null,
            undo = if (undoStack.isNotEmpty() || beside.undoes(false)) ::undo else null, redo = if (redoStack.isNotEmpty() || beside.redoes(false)) ::redo else null,
            onEraser = { laser.on = false; if (selectedBrush.eraser && mode == CanvasMode.Write) sheet = "eraser" else selectEraser() },
            scribbleSign = { ScribbleSign(scribble, undoStack.lastOrNull(), ::undo, tag = english.getString(R.string.editor_scribble_erase)) },
            scribbling = scribble.on && scribble.signed, on = if (toolsAtSide) railItems(all = true, signs = true).filter { it.active && it.id !in PageModes } else emptyList(),
            optionsIcon = when (mode) {
                CanvasMode.Shape -> { { ShapeGlyph(shape, Modifier.size(22.dp, 20.dp), FolioColors.SageStrong) } }
                CanvasMode.Lasso, CanvasMode.MoveSelection -> { { InkSymbol(InkIcon.Lasso, Modifier.size(20.dp), FolioColors.SageStrong) } }
                CanvasMode.Fill -> { { InkSymbol(InkIcon.Fill, Modifier.size(20.dp), FolioColors.SageStrong) } }
                else -> null
            },
            tools = if (toolsPlace != ToolsPlace.Bar) null else railItems(all = false), order = railOrder, allOpen = sheet == "all tools", onAll = { openToolPanel("all tools") }, onBrush = ::updateBrush, onPenSettings = { sheet = null; showBrush = true },
            options = activeToolLabel(mode, selectedBrush.eraser, shape, shapeFilled, lassoKind, eraserMode, short = LocalConfiguration.current.screenWidthDp < 840), optionsColour = if (mode == CanvasMode.Fill) fillColor else null, onOptions = { sheet = activeToolSheet(mode) }, end = if (toolsPlace == ToolsPlace.Top) ({ FoldTop(railFold, it) }) else null) { pens ->
            BrushPresetBar(brushState.presets, selectedBrush.presetId, highlighted = !laser.on && !selectedBrush.eraser && mode == CanvasMode.Write && sheet == null,
                    reselectOpensSettings = mode == CanvasMode.Write && !laser.on, maxVisible = pens, settingsOpen = showBrush, onSettingsOpenChange = { showBrush = it },
                    onSelect = { brush -> laser.on = false; selectedBrush = brush; mode = CanvasMode.Write; selectedIds = emptySet() }, onMove = brushState::move, edit = { EditPensButton(brushState) }) {
                    BrushSettings(selectedBrush, brushState.options, ::updateBrush, ::deleteBrush, ::pickPageColor)
                }
        }
        if (toolsPlace == ToolsPlace.Top) TopTools(notebook.title, compactBar, writeBarWidth(brushState.presets.size), if (notebook.infiniteCanvas) Color(PagePaper.argb(InfinitePaper.parse(page.template)?.color.orEmpty())) else FolioColors.Desk,
            railItems(all = false), railOrder, railFold.folded, { StartPlace(backLabel, { save(); onBack() }, { canvas?.flushInput(); draft = ""; sheet = "search" }, compactBar, if (undoStack.isNotEmpty() || beside.undoes(false)) ::undo else null, if (redoStack.isNotEmpty() || beside.redoes(false)) ::redo else null) },
            { PagePlace(40.dp, 52.dp, 44.dp, if (notebook.infiniteCanvas) -1 else safeIndex, notebook.pages.size, { canvas?.flushInput(); pageIndex = it }, { canvas?.flushInput(); showPages = true }, { addPage("Last Page") }, { sheet = "pins" }, saveError != null, { message = saveError; save() }, { focusMode = true; sheet = null }) },
            startWidth = if (compactBar) 132.dp else 88.dp, pageWidth = (if (notebook.infiniteCanvas) 92.dp else if (notebook.pages.size < 100) 178.dp else 210.dp) + if (saveError != null) 48.dp else 0.dp) { Write() }
        else { Places(); Write() }
    }
    Box(Modifier.fillMaxSize().background(FolioColors.Surface)) {
        Column(Modifier.fillMaxSize()) {
            if (!focusMode) {
                bars()
                if (toolsPlace != ToolsPlace.Top) Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
            }
            AssistantSplit(chat, Modifier.weight(1f).fillMaxWidth()) { BesideSplit(beside, besideHost, notebook, preferences, Modifier.fillMaxSize()) { WebSplit(web, Modifier.fillMaxSize(), assist::sendPage, assist::addPicture) { Row(Modifier.fillMaxSize()) {
                if (!focusMode && railShown && !railOnRight) { Rail(); Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeLine)) }
                val spellingMarks = assist.marks(page)
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().onSizeChanged { drawingViewportWidthPx = it.width; drawingViewportHeightPx = it.height }) {
                    val fastScroll = remember { FastScrollState() }
                    // Scroll layout with a writing tool: the list scrolls and pinches for the pages without consuming the
                    // fingers, so a pen landing beside a hand still reaches its page (see DocumentPenState).
                    val penState = remember { DocumentPenState() }
                    val sharesPen = effectivePageLayout == "Scroll" && !notebook.infiniteCanvas && mode == CanvasMode.Write
                    val takeFingers = { penState.pinched = true; penState.takeFingers() }
                    Box(Modifier.fillMaxSize().fastScrollDrag(fastScroll, stylusDrags = mode == CanvasMode.Pan && !laser.on,
                        take = if (sharesPen && !laser.on) takeFingers else null)
                        // On the right the fast-scroll handle, while it shows, has the edge.
                        .railTabTouch(!focusMode && toolsAtSide && railFold.folded, railOnRight, railFold) { time -> fastScroll.pen.near(time) || (railOnRight && fastScroll.thumb?.isAttached == true) }) {
                    val documentRuler = remember { DocumentRulerState() }
                    Box(Modifier.fillMaxSize().fingerTaps(penButtons, ::penButton).laserPointer(laser, fingerDrawing).documentRuler(documentRuler, rulerOn && effectivePageLayout == "Scroll", { documentZoom }, penState::blocks)) {
                        if (effectivePageLayout == "Scroll") {
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                                // Pages (not the infinite canvas) share one zoom: each page is drawn pageHeight × zoom tall and the
                                // list scrolls through them, like a PDF viewer, instead of each page zooming inside its own box.
                                val sharedZoom = !notebook.infiniteCanvas
                                // Pages are sheets on the grey desk: a margin at the sides and a gap between them show where one ends.
                                val sheetMargin = if (sharedZoom) 1.dp else 0.dp
                                val sheetGap = if (sharedZoom) 2.dp else 0.dp
                                // The rail's divider line already edges the page on its side; a margin there too looked wider than the other side.
                                val railBeside = !focusMode && railShown
                                val pageWidth = maxWidth - sheetMargin * 2
                                val pageHeight = (if (pageAspect > 0f) maxWidth * pageAspect else maxHeight) * (pageWidth / maxWidth)
                                val pageShape = pageHeight / pageWidth
                                val pageStartPx = with(androidx.compose.ui.platform.LocalDensity.current) { (if (railBeside && !railOnRight) 0.dp else sheetMargin).toPx() }
                                val pageWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { pageWidth.toPx() }
                                val pageGapSumPx = with(androidx.compose.ui.platform.LocalDensity.current) { sheetGap.toPx() }
                                val pinchAnchor = remember(pageListState) { PinchListAnchor(pageListState) }
                                fun zoomLimit(factor: Float) = (documentZoom * factor).coerceIn(.25f, 5f) / documentZoom
                                LazyColumn(state = pageListState, modifier = Modifier.fillMaxSize().then(if (sharedZoom) Modifier.background(Color(PAGE_DESK_COLOR)) else Modifier)
                                    .documentPinch(sharedZoom && pinchToZoom, ::zoomLimit, blocked = if (sharesPen) penState::blocks else null,
                                        take = if (sharesPen) takeFingers else null, onPenCalledOff = { penState.displacedDown = true }, held = documentRuler::held) { factor, from, to ->
                                        // One relayout, with the point that was between the fingers left where they ended.
                                        val next = documentZoom * factor
                                        fun bounded(x: Float, at: Float) = if (at <= 1f) pageWidthPx * (1f - at) / 2f else x.coerceIn(pageWidthPx * (1f - at), 0f)
                                        val pan = bounded(documentPanX, documentZoom)
                                        documentPanX = bounded((to.x - pageStartPx) - (from.x - pageStartPx - pan) * factor, next)
                                        pageListState.zoomAround(factor, from.y, to.y, pageGapSumPx)
                                        documentZoom = next; zoom = next
                                    }
                                    // Before the pull's layer, so the finger is not measured against pages that move with it.
                                    .then(if (!sharesPen) Modifier else Modifier.penDocumentScroll(pageListState, penState,
                                        // One finger scrolls only when it cannot write and one-finger scrolling is on.
                                        fingerDrawing = fingerDrawing || !singleFingerSwipe, enabled = true,
                                        onSideways = { dx ->
                                            val room = pageWidthPx * (1f - documentZoom)
                                            if (room < 0f) documentPanX = (documentPanX + dx).coerceIn(room, 0f)
                                            room < 0f
                                        },
                                        // A lambda: ::scrollPages compares equal across compositions and would keep the first threshold.
                                        scroll = { scrollPages(it) },
                                        onEnd = { val pulled = scrollAddPull > 0f; releaseScrollPull(); pulled },
                                        takeOne = true))
                                    .graphicsLayer { translationY = -scrollAddPull }.nestedScroll(scrollPullConnection),
                                    userScrollEnabled = !sharesPen && !fingerDrawing && (notebook.infiniteCanvas || singleFingerSwipe)) {
                                    items(notebook.pages, key = { it.id }) { model ->
                                        val index = notebook.pages.indexOfFirst { it.id == model.id }
                                        // No placement animation with a shared zoom: pages would slide to their new places after every pinch.
                                        Column(Modifier.fillMaxWidth().then(if (sharedZoom) Modifier else Modifier.animateItem())
                                            .padding(start = if (railBeside && !railOnRight) 0.dp else sheetMargin, end = if (railBeside && railOnRight) 0.dp else sheetMargin, top = sheetGap / 2, bottom = if (index == notebook.pages.lastIndex) sheetGap else sheetGap / 2)
                                            .then(if (sharedZoom) Modifier.background(Color(PagePaper.argb(model.paperColor))).border(1.dp, if (showPageBoundary) FolioColors.PageFrameStrong else FolioColors.PageFrame) else Modifier)) {
                                        NotebookPageCanvas(
                                            model = model, isActive = model.id == page.id,
                                            pageHeight = if (sharedZoom) pageHeight * documentZoom else pageHeight,
                                            documentViewport = if (sharedZoom) Triple(pageShape, documentZoom, documentPanX) else null,
                                            penState = if (sharesPen) penState else null, documentRuler = documentRuler,
                                            swipeEnabled = if (notebook.infiniteCanvas) !fingerDrawing else singleFingerSwipe && !fingerDrawing,
                                            stackedCanvas = true, brush = selectedBrush, threshold = threshold,
                                            pressureCurve = pressureCurve, pressureCurveEnabled = pressureCurveEnabled,
                                            velocityCurveEnabled = velocityCurveEnabled, velocityCurve = velocityCurve,
                                            tiltCurveEnabled = tiltCurveEnabled, tiltCurve = tiltCurve,
                                            mode = mode, shape = shape, shapeFilled = shapeFilled, shapeFillColor = shapeFillColor, shapeBorderNone = shapeBorderNone, shapeColor = shapeColor, shapeWidth = shapeWidth,
                                            shapeLineStyle = shapeLineStyle, fillColor = fillColor, eraserMode = eraserMode, eraserWidth = eraserWidth,
                                            eraseActiveLayerOnly = eraseActiveLayerOnly, lassoKind = lassoKind, picks = studyTools.circling?.let { studyTools.picks }, fingerDrawing = fingerDrawing, pinchToZoom = pinchToZoom,
                                            penButtons = penButtons, onPenButton = { penButton(it) },
                                            holdForShapes = holdForShapes, holds = holds, scribble = scribble, straightHighlighter = straightHighlighter, unwritten = unwritten,
                                            spelling = if (model.id == page.id) spellingMarks else emptyList(), onSpellingTapped = assist::pick,
                                            activeLayerId = if (model.id == page.id) activeLayer else model.layers.takeIf { it.isNotEmpty() }?.let(::startLayer) ?: "ink",
                                            selectedIds = if (model.id == page.id) selectedIds else emptySet(),
                                            onVerticalFingerScroll = ::scrollPages, onVerticalFingerScrollEnd = ::releaseScrollPull,
                                            pageSwipeEnabled = effectivePageLayout == "Single Page" && !notebook.infiniteCanvas && horizontalPageSwipe,
                                            longPressSelectEnabled = longPressSelectEnabled,
                                            onLongPressSelection = { isObject -> if (model.id == page.id) { mode = if (isObject) CanvasMode.Objects else CanvasMode.MoveSelection; sheet = null } },
                                            onEmbeddedAction = { item -> if (model.id == page.id) openEmbedded(item) },
                                            onHorizontalFingerSwipe = { delta ->
                                                val destination = safeIndex + delta
                                                if (destination in notebook.pages.indices) { canvas?.flushInput(); pageIndex = destination }
                                            },
                                            onCanvas = { view -> view.onHeldHere = { touchedPage = index; pageIndex = index }; view.hold.menu = held; view.onHeldPaper = held::open; view.onImageDrop = { uri, point, aspect -> dropImage(uri, model.id, point, aspect) }; if (model.id == page.id) { canvas = view; view.connectTo(connectSheet) } },
                                            onPageChange = { changed ->
                                                if (model.id == page.id) applyPage(changed) else replacePage(changed)
                                                if (model.id != page.id) { touchedPage = index; pageIndex = index }
                                            },
                                            onStrokesCut = { beautifyHandled += it },
                                            onSelection = { ids ->
                                                if (ids.isNotEmpty()) { touchedPage = index; pageIndex = index }
                                                selectedIds = ids
                                                if (ids.isEmpty() && mode == CanvasMode.MoveSelection) mode = CanvasMode.Lasso
                                                if (ids.isNotEmpty() && lassoAutoSwitch && mode == CanvasMode.Lasso) { selectedBrush = previousPen; mode = CanvasMode.Write }
                                            },
                                            onObjectSelection = { id, text -> if (model.id == page.id) { selectedObjectId = id; selectedObjectIsText = text } },
                                            onBlockSelection = { id -> if (id != selectedBlockId) { cellSelection = null; cellAnchor = null }; selectedBlockId = id },
                                            onBlockPastEdge = if (notebook.infiniteCanvas) null else { blocks, strokes, texts, images, id, direction, strokeIds, objectIds ->
                                                moveNoteToPage(model.copy(blocks = blocks, strokes = strokes, texts = texts, images = images), id, direction, strokeIds, objectIds)
                                            },
                                            onCanvasAction = { handleCanvasAction(it) }, canPaste = clipboard.isNotEmpty() || !objectClipboard.isEmpty(),
                                            onColorPicked = { picked ->
                                                val receiver = pageColorReceiver; pageColorReceiver = null
                                                mode = colorReturnMode; sheet = colorReturnSheet; receiver?.invoke(picked)
                                            },
                                            onZoom = { view, value ->
                                                if (sharedZoom) {
                                                    val shift = view.takeDocumentShift()
                                                    documentZoom = value; documentPanX = view.documentPanX; zoom = value
                                                    // A two-finger drag's vertical part moves the page list, not the page.
                                                    if (shift != 0f) pinchAnchor.shift(index, shift)
                                                } else if (model.id == page.id) { zoom = value; viewportCenterX = view.viewportCenterX; viewportCenterY = view.viewportCenterY }
                                            },
                                            onEraseFinished = { if (autoReturnToPen) { selectedBrush = previousPen; mode = CanvasMode.Write } },
                                            studying = studying, revealedCovers = revealedCovers.toSet(), onCoverTapped = ::toggleCover, currentCover = if (reviewing) reviewQueue.firstOrNull() else null, drawingScale = drawingScale,
                                            onCoverRefused = { message = resources.getString(R.string.editor_error_choose_layer) },
                                        )
                                        }
                                    }
                                }
                                if (scrollAddPull > 0f) AddPageReveal({ scrollAddPull }, scrollAddThresholdPx, overPage = false, Modifier.align(Alignment.BottomCenter), vertical = true)
                            }
                        } else {
                            val pageSlide = remember { Animatable(0f) }
                            LaunchedEffect(page.id) {
                                if (slideInPageId == page.id) { pageSlide.snapTo(1f); pageSlide.animateTo(0f, tween(380, easing = FastOutSlowInEasing)) }
                                slideInPageId = null
                            }
                            // Read the drag offset only in draw-phase lambdas so a drag never recomposes the editor.
                            val shiftSign by remember { derivedStateOf { kotlin.math.sign(pageShift.value) } }
                            if (shiftSign != 0f) Box(Modifier.fillMaxSize().background(FolioColors.SurfaceRaised))
                            landingSnapshot?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
                            val onLastPage = safeIndex >= notebook.pages.lastIndex
                            // On the last page the incoming neighbour is the blank page a release would add, so releasing just
                            // finishes the same slide instead of swapping a placeholder for the page.
                            val neighbourSnapshot = when {
                                shiftSign < 0f -> nextSnapshot
                                shiftSign > 0f -> previousSnapshot
                                else -> null
                            }
                            if (neighbourSnapshot != null) {
                                androidx.compose.foundation.Image(neighbourSnapshot, null, Modifier.fillMaxSize().graphicsLayer {
                                    val shift = pageShift.value
                                    translationX = shift + if (shift < 0f) size.width + pageGapPx else -size.width - pageGapPx
                                }.pageEdges { true }.testTag("page-drag-neighbour"), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
                            }
                            androidx.compose.animation.AnimatedVisibility(shiftSign < 0f && onLastPage && !addingPage, Modifier.align(Alignment.CenterEnd),
                                enter = androidx.compose.animation.fadeIn(tween(90)), exit = androidx.compose.animation.fadeOut(tween(180))) {
                                AddPageReveal({ -pageShift.value - pageGapPx }, pageTurnThresholdPx - pageGapPx, overPage = neighbourSnapshot != null)
                            }
                            key(page.id) {
                                AndroidView(factory = { ctx -> InkCanvasView(ctx) { updated -> applyPage(page.copy(strokes = updated)) }.also { canvas = it } },
                                    update = { view ->
                                        view.onStrokesChanged = { updated -> applyPage(page.copy(strokes = updated.filter { stroke -> page.layers.any { it.id == stroke.layerId } })) }
                                        view.onObjectsChanged = { texts, images -> applyPage(page.copy(texts = texts, images = images)) }
                                        view.onObjectSelectionChanged = { id, text -> selectedObjectId = id; selectedObjectIsText = text }
                                        view.onCanvasAction = { handleCanvasAction(it) }; view.onGroupAction = { handleCanvasAction(it) }; view.canPaste = clipboard.isNotEmpty() || !objectClipboard.isEmpty(); view.connectTo(connectSheet)
                                        view.onImageDrop = { uri, point, aspect -> dropImage(uri, page.id, point, aspect) }
                                        view.brush = selectedBrush; view.threshold = threshold
                                        view.infiniteCanvas = notebook.infiniteCanvas
                                        view.documentAspect = pageAspect
                                        view.pageWidthPx = landscapePageWidthPx
                                        view.onAddPin = { location -> editingPin = null; pendingPin = location; pinName = resources.getString(R.string.editor_pin_default_name, latestNotebook.pins.size + 1) }
                                        view.pressureCurve = pressureCurve; view.pressureCurveEnabled = pressureCurveEnabled
                                        view.velocityCurveEnabled = velocityCurveEnabled; view.velocityCurve = velocityCurve
                                        view.tiltCurveEnabled = tiltCurveEnabled; view.tiltCurve = tiltCurve
                                        view.mode = mode; view.shapeKind = shape; view.shapeFilled = shapeFilled; view.shapeFillColor = shapeFillColor; view.shapeBorderNone = shapeBorderNone; view.shapeColor = shapeColor; view.shapeWidth = shapeWidth; view.shapeLineStyle = shapeLineStyle; view.fillColor = fillColor; view.onColorPicked = { picked -> val receiver = pageColorReceiver; pageColorReceiver = null; mode = colorReturnMode; sheet = colorReturnSheet; receiver?.invoke(picked) }; view.eraserMode = eraserMode
                                        view.rulerVisible = rulerOn
                                        view.selectedBlockId = selectedBlockId
                                        view.selectedCells = cellSelection
                                        view.onBlockTap = { id, tapX, tapY ->
                                            page.blocks.firstOrNull { it.id == id && it.kind == InkBlock.Table }?.cellAt(tapX, tapY)?.let { (row, column) ->
                                                val anchor = cellAnchor; val current = cellSelection
                                                if (anchor == null || current == null) { cellAnchor = row to column; cellSelection = listOf(row, column, row, column) }
                                                else if (current[0] == current[2] && current[1] == current[3] && anchor == (row to column)) { cellAnchor = null; cellSelection = null }
                                                else cellSelection = page.blocks.first { it.id == id }.expandToMerges(listOf(anchor.first, anchor.second, row, column))
                                            }
                                        }
                                        view.onBlockSelectionChanged = { id -> if (id != selectedBlockId) { cellSelection = null; cellAnchor = null }; selectedBlockId = id }
                                        view.onBlocksChanged = { updatedBlocks, updatedStrokes, updatedTexts, updatedImages -> applyPage(page.copy(blocks = updatedBlocks, strokes = updatedStrokes, texts = updatedTexts, images = updatedImages)) }
                                        view.onGroupChanged = { updatedStrokes, updatedTexts, updatedImages, updatedBlocks -> applyPage(page.copy(strokes = updatedStrokes, texts = updatedTexts, images = updatedImages, blocks = updatedBlocks)) }
                                        view.video.onProblem = { message = resources.getString(it) }; view.onNoteFolded = { applyPage(page.copy(strokes = it.strokes, texts = it.texts, images = it.images, blocks = it.blocks, layers = it.layers)) }
                                        view.zoomWindow = zoomBox; view.zoomWindowRatio = zoomRatio; view.onZoomWindowChanged = { zoomBox = it }
                                        view.eraserWidth = eraserWidth; view.eraseActiveLayerOnly = eraseActiveLayerOnly; view.lassoKind = lassoKind; view.picks = studyTools.circling?.let { studyTools.picks }
                                        view.onEraseFinished = { if (autoReturnToPen) { selectedBrush = previousPen; mode = CanvasMode.Write } }
                                        view.layers = page.layers; view.activeLayerId = activeLayer; view.template = page.template; view.paperColor = page.paperColor
                                        view.fingerDrawing = fingerDrawing; view.pinchToZoomEnabled = pinchToZoom
                                        view.penButtons = penButtons; view.onPenButton = { penButton(it) }
                                        view.holdForShapes = holdForShapes; view.holdErases = holds.erases; view.holdMillis = holds.millis; view.scribbleErases = scribble.on; view.onScribbleErased = scribble::erased; view.straightHighlighter = straightHighlighter
                                        view.unwritten = unwritten; view.spelling.marks = spellingMarks; view.spelling.onTap = assist::pick
                                        view.onPenDown = { if (FingerDrawing.penUsed(preferences)) { fingerDrawing = false; android.widget.Toast.makeText(context, R.string.pen_detected_finger_writing_off, android.widget.Toast.LENGTH_LONG).show() } }
                                        view.singlePageFingerSwipeEnabled = effectivePageLayout == "Single Page" && !notebook.infiniteCanvas && horizontalPageSwipe
                                        view.hold.enabled = longPressSelectEnabled; view.hold.menu = held; view.onHeldPaper = held::open
                                        view.onLongPressSelection = { isObject ->
                                            mode = if (isObject) CanvasMode.Objects else CanvasMode.MoveSelection
                                            sheet = null
                                        }
                                        view.onEmbeddedAction = ::openEmbedded
                                        view.onHorizontalFingerSwipe = { delta ->
                                            val destination = safeIndex + delta
                                            if (destination in notebook.pages.indices) { view.flushInput(); pageIndex = destination }
                                        }
                                        view.onPageDrag = if (!notebook.infiniteCanvas) ::onPageDrag else null
                                        view.studying = studying; view.revealedCovers = revealedCovers.toSet(); view.onCoverTapped = ::toggleCover; view.currentCover = if (reviewing) reviewQueue.firstOrNull() else null; view.drawingScale = drawingScale
                                        view.onCoverRefused = { message = resources.getString(R.string.editor_error_choose_layer) }
                                        // Live erasing and drags are published once at gesture completion.
                                        if (!view.hasPendingEdits) { view.texts = page.texts; view.images = page.images; view.blocks = page.blocks; view.strokes = page.strokes }
                                        view.onStrokesCut = { beautifyHandled += it }
                                        view.selectedStrokeIds = selectedIds; view.onSelectionChanged = { ids ->
                                            selectedIds = ids
                                            if (ids.isEmpty() && mode == CanvasMode.MoveSelection) mode = CanvasMode.Lasso
                                            if (ids.isNotEmpty() && lassoAutoSwitch && mode == CanvasMode.Lasso) { selectedBrush = previousPen; mode = CanvasMode.Write }
                                        }
                                        view.onZoomChanged = { zoom = it; viewportCenterX = view.viewportCenterX; viewportCenterY = view.viewportCenterY }
                                }, modifier = Modifier.fillMaxSize().graphicsLayer { translationY = pageSlide.value * size.height; translationX = pageShift.value }.clipToBounds().background(Color(PagePaper.argb(page.paperColor)))
                                    .pageEdges { pageShift.value != 0f })
                            }
                        }
                    }
                    if (effectivePageLayout == "Scroll" && !notebook.infiniteCanvas) FastScrollHandle(fastScroll, pageListState, Modifier.padding(vertical = 8.dp), onDragging = { fastScrolling = it })
                    if (beautify && selectedIds.isEmpty() && !laser.on) LiveBeautify(page, beautifyHandled,
                        editable = { editableLayer(it.layerId) }, writing = { canvas?.writing == true }, tallest = { canvas?.tallestLetter ?: tallestLetter(0f, 1f) },
                        replace = { strokes, text, replacing ->
                            val shape = canvas?.pageShape ?: 1.6f
                            val sizeOf = { auto: Float ->
                                if (beautifySize > 0f) beautifySize else HandwritingLayout.steady(auto, beautifyLastSize[0].takeIf { it > 0f }).also { beautifyLastSize[0] = it }
                            }
                            val typed = handwritingTextBox(context, strokes, text, below = false, fontCovering(context, text, HandFont.saved(context)), notebook.infiniteCanvas && !endlessPage, shape, sizeOf)
                            // With one size for everything, lines also line up on the left edge of the one above.
                            // A word read again with a sign added later takes the place of what it became before ([replacing]).
                            val texts = page.texts.filterNot { it.id in replacing }
                            val box = if (beautifySize > 0f) HandwritingLayout.alignLeft(typed, texts, shape) else typed
                            val rest = page.strokes.filterNot { stroke -> stroke.id in replacing || strokes.any { it.id == stroke.id } }
                            if (beautifyInk) {
                                // The letters are new ink: they are not read again.
                                val letters = HandwritingLayout.glyphs(box, strokes.first(), shape)
                                beautifyHandled += letters.map { it.id }
                                applyPage(page.copy(strokes = rest + letters, texts = texts))
                                letters.map { it.id }
                            } else {
                                applyPage(page.copy(strokes = rest, texts = texts + box))
                                listOf(box.id)
                            }
                        })
                    }
                    zoomBox?.let { box ->
                        fun moveBox(next: android.graphics.RectF) { zoomBox = next }
                        fun step(direction: Int) {
                            val w = box.width(); val h = box.height()
                            var left = box.left + direction * w * .9f; var top = box.top
                            if (!notebook.infiniteCanvas) {
                                if (left + w > 1.001f) { left = 0f; top += h * .9f } else if (left < 0f) { left = (1f - w).coerceAtLeast(0f); top -= h * .9f }
                                top = top.coerceIn(0f, (1f - h).coerceAtLeast(0f))
                            }
                            moveBox(android.graphics.RectF(left, top, left + w, top + h))
                        }
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.4f)
                            .shadow(10.dp, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(FolioColors.Surface, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).testTag("zoom-window-panel")) {
                            Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                InkToolButton(InkIcon.Locate, stringResource(R.string.editor_zoom_box_to_view), {
                                    val w = box.width(); val h = box.height()
                                    moveBox(android.graphics.RectF(viewportCenterX - w / 2f, viewportCenterY - h / 2f, viewportCenterX + w / 2f, viewportCenterY + h / 2f).let { if (notebook.infiniteCanvas) it else android.graphics.RectF((it.left).coerceIn(0f, 1f - w), it.top.coerceIn(0f, (1f - h).coerceAtLeast(0f)), it.left.coerceIn(0f, 1f - w) + w, it.top.coerceIn(0f, (1f - h).coerceAtLeast(0f)) + h) })
                                }, tag = english.getString(R.string.editor_zoom_box_to_view))
                                Spacer(Modifier.weight(1f))
                                InkToolButton(InkIcon.Previous, stringResource(R.string.editor_zoom_box_left), { step(-1) }, tag = english.getString(R.string.editor_zoom_box_left))
                                InkToolButton(InkIcon.Next, stringResource(R.string.editor_zoom_box_right), { step(1) }, tag = english.getString(R.string.editor_zoom_box_right))
                                InkToolButton(InkIcon.Undo, stringResource(R.string.editor_undo), { undo() }, tag = english.getString(R.string.editor_undo))
                                InkToolButton(InkIcon.Redo, stringResource(R.string.editor_redo), { redo() }, tag = english.getString(R.string.editor_redo))
                                InkToolButton(InkIcon.Close, stringResource(R.string.editor_close_zoom_window), { zoomBox = null; if (mode == CanvasMode.ZoomWindow) mode = CanvasMode.Write }, tag = english.getString(R.string.editor_close_zoom_window))
                            }
                            HorizontalDivider(color = ChromeLine)
                            AndroidView(factory = { ctx -> InkCanvasView(ctx) { updated -> applyPage(page.copy(strokes = updated)) } },
                                modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { zoomPanelSize = it }, update = { view ->
                                    view.onStrokesChanged = { updated -> applyPage(page.copy(strokes = updated.filter { stroke -> page.layers.any { it.id == stroke.layerId } })) }
                                    view.infiniteCanvas = notebook.infiniteCanvas
                                    view.documentAspect = canvas?.pageAspect ?: 0f
                                    view.mode = CanvasMode.Write; view.fingerDrawing = true; view.pinchToZoomEnabled = false
                                    view.brush = selectedBrush; view.threshold = threshold
                                    view.pressureCurve = pressureCurve; view.pressureCurveEnabled = pressureCurveEnabled
                                    view.velocityCurveEnabled = velocityCurveEnabled; view.velocityCurve = velocityCurve
                                    view.tiltCurveEnabled = tiltCurveEnabled; view.tiltCurve = tiltCurve
                                    view.layers = page.layers; view.activeLayerId = activeLayer; view.template = page.template; view.paperColor = page.paperColor; view.surfaceBlocks = page.blocks
                                    if (!view.hasPendingEdits) { view.texts = page.texts; view.images = page.images; view.strokes = page.strokes }
                                    if (zoomPanelSize.width > 0) view.showRegion(box)
                                })
                        }
                    }
                    if (mode == CanvasMode.ColorPicker) Surface(Modifier.align(Alignment.TopCenter).padding(12.dp), shape = RoundedCornerShape(24.dp), shadowElevation = 3.dp) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            InkSymbol(InkIcon.Eyedropper, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.editor_tap_color), fontSize = 12.sp)
                            TextButton(onClick = { pageColorReceiver = null; mode = colorReturnMode; sheet = colorReturnSheet }) { Text(stringResource(R.string.editor_cancel)) }
                        }
                    }
                    if (notebook.infiniteCanvas) InfiniteCanvasNavigator(page, notebook.pins, viewportCenterX, viewportCenterY, zoom,
                        spanY = canvas?.viewportSpanY ?: 1f,
                        onJump = { x, y -> canvas?.jumpTo(x, y) }, onLocate = { canvas?.locateContent() }, onPins = { sheet = "pins" }, onZoom = { openToolPanel("zoom") },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp))
                    if (zoom > 1.01f && !notebook.infiniteCanvas) {
                        val zoomResetLabel = stringResource(R.string.editor_zoom_reset_description, (zoom * 100).toInt())
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                                .clickable { resetZoom() }
                                .semantics { contentDescription = zoomResetLabel },
                            shape = RoundedCornerShape(20.dp),
                            color = FolioColors.SurfaceRaised,
                            border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine),
                            shadowElevation = 2.dp,
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${(zoom * 100).toInt()}%", fontSize = 12.sp, color = ChromeInk)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.editor_reset), fontSize = 12.sp, color = FolioColors.Sage)
                            }
                        }
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                            shape = RoundedCornerShape(8.dp), color = FolioColors.SurfaceRaised,
                            border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine), shadowElevation = 2.dp,
                        ) {
                            Canvas(Modifier.size(112.dp, 76.dp).padding(8.dp).pointerInput(canvas, zoom) {
                                detectDragGestures(onDrag = { change, _ ->
                                    change.consume()
                                    val pageX = (change.position.x / size.width).coerceIn(0f, 1f)
                                    val pageY = (change.position.y / size.height).coerceIn(0f, 1f)
                                    canvas?.panToFraction(pageX, pageY)
                                }, onDragStart = { position ->
                                    canvas?.panToFraction((position.x / size.width).coerceIn(0f, 1f), (position.y / size.height).coerceIn(0f, 1f))
                                })
                            }) {
                                drawRect(ChromeLine, style = Stroke(1.dp.toPx()))
                                val viewWidth = (1f / zoom).coerceIn(.08f, 1f)
                                val viewHeight = viewWidth
                                val left = (viewportCenterX - viewWidth / 2f).coerceIn(0f, 1f - viewWidth)
                                val top = (viewportCenterY - viewHeight / 2f).coerceIn(0f, 1f - viewHeight)
                                drawRect(FolioColors.Selection.copy(alpha = .4f), topLeft = Offset(left * size.width, top * size.height),
                                    size = androidx.compose.ui.geometry.Size(viewWidth * size.width, viewHeight * size.height))
                                drawRect(FolioColors.Selection, topLeft = Offset(left * size.width, top * size.height),
                                    size = androidx.compose.ui.geometry.Size(viewWidth * size.width, viewHeight * size.height), style = Stroke(2.dp.toPx()))
                            }
                        }
                    }
                    // The bar shows these where it has room; a phone and focus mode keep them in a corner of the page.
                    val toolLabel = activeToolLabel(mode, selectedBrush.eraser, shape, shapeFilled, lassoKind, eraserMode)
                    if (toolLabel != null && (focusMode || LocalConfiguration.current.screenWidthDp < 600)) {
                        val toolOptionsLabel = stringResource(R.string.editor_tool_options_description)
                        var chipDrag by remember { mutableStateOf(Offset.Zero) }
                        var chipCenter by remember { mutableStateOf(Offset.Zero) }
                        var chipParent by remember { mutableStateOf(IntSize.Zero) }
                        val chipAlignment = when (toolChipCorner) { 0 -> Alignment.TopStart; 1 -> Alignment.TopEnd; 3 -> Alignment.BottomEnd; else -> Alignment.BottomStart }
                        Surface(Modifier.align(chipAlignment).padding(12.dp)
                            .offset { IntOffset(chipDrag.x.roundToInt(), chipDrag.y.roundToInt()) }
                            .onGloballyPositioned { coordinates ->
                                chipCenter = coordinates.positionInParent() + Offset(coordinates.size.width / 2f, coordinates.size.height / 2f)
                                chipParent = coordinates.parentLayoutCoordinates?.size ?: IntSize.Zero
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(onDragEnd = {
                                    // Snap to the nearest corner so the chip never rests over the middle of the page.
                                    toolChipCorner = (if (chipCenter.x > chipParent.width / 2f) 1 else 0) + (if (chipCenter.y > chipParent.height / 2f) 2 else 0)
                                    preferences.edit().putInt("tool-chip-corner", toolChipCorner).apply()
                                    chipDrag = Offset.Zero
                                }, onDragCancel = { chipDrag = Offset.Zero }) { change, amount -> change.consume(); chipDrag += amount }
                            }
                            .semantics { contentDescription = toolOptionsLabel },
                            shape = RoundedCornerShape(20.dp), shadowElevation = if (chipDrag != Offset.Zero) 6.dp else 0.dp,
                            color = FolioColors.SurfaceRaised, border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine)) {
                            TextButton(onClick = { sheet = activeToolSheet(mode) }) {
                                if (mode == CanvasMode.Fill) ColourDot(fillColor)
                                Text(toolLabel, fontSize = 11.sp, color = ChromeInk)
                                Spacer(Modifier.width(8.dp)); InkSymbol(InkIcon.Tools, Modifier.size(16.dp))
                            }
                        }
                    }
                    // After Cut or Copy the selection is gone; this chip keeps Paste one tap away until the clipboard is cleared.
                    if ((clipboard.isNotEmpty() || !objectClipboard.isEmpty()) && selectedIds.isEmpty() && selectedObjectId == null) {
                        Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp), shape = RoundedCornerShape(22.dp), shadowElevation = 4.dp,
                            border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine), color = FolioColors.Surface) {
                            Row(Modifier.padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = ::paste, modifier = Modifier.testTag("action-paste-clipboard")) {
                                    InkSymbol(InkIcon.Paste, Modifier.size(20.dp), ChromeInk)
                                    Spacer(Modifier.width(8.dp))
                                    Text(pluralStringResource(R.plurals.editor_paste_items, clipboard.size + objectClipboard.size, clipboard.size + objectClipboard.size), color = ChromeInk, fontSize = 14.sp)
                                }
                                InkToolButton(InkIcon.Close, stringResource(R.string.editor_clear_clipboard), { clipboard = emptyList(); objectClipboard = ObjectClipboard() }, tag = english.getString(R.string.editor_clear_clipboard))
                            }
                        }
                    }
                    // Images and plain text use the bar next to the selection; cards (dates, recordings, links) keep this one.
                    val selectedCard = page.texts.firstOrNull { it.id == selectedObjectId && it.kind != "plain" }
                    if (selectedObjectId != null && selectedCard != null) {
                        val selectedText: InkText? = selectedCard
                        Surface(Modifier.align(Alignment.TopCenter).padding(10.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 3.dp) {
                            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(when (selectedText?.kind) { "timestamp" -> R.string.editor_card_date; "audio" -> R.string.editor_card_recording; "link-note", "link-web", "link-file" -> R.string.editor_card_link; else -> if (selectedObjectIsText) R.string.editor_text_box else R.string.editor_image }), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                if (selectedText != null) InkToolButton(InkIcon.Rename, stringResource(R.string.editor_edit_selected), {
                                    editingTextId = selectedText.id; draft = selectedText.text
                                    sheet = when (selectedText.kind) { "timestamp" -> "timestamp"; in NamedCards -> "card"; else -> "edit text" }
                                }, tag = english.getString(R.string.editor_edit_selected))
                                if (selectedText == null || selectedText.kind == "plain") {
                                    InkToolButton(InkIcon.FlipHorizontal, stringResource(R.string.editor_mirror_horizontal), { transformObject(flipX = true) }, tag = english.getString(R.string.editor_mirror_horizontal))
                                    InkToolButton(InkIcon.FlipVertical, stringResource(R.string.editor_mirror_vertical), { transformObject(flipY = true) }, tag = english.getString(R.string.editor_mirror_vertical))
                                    InkToolButton(InkIcon.Rotate, stringResource(R.string.editor_rotate_left), { transformObject(rotation = -90f) }, tag = english.getString(R.string.editor_rotate_left))
                                    InkToolButton(InkIcon.RotateRight, stringResource(R.string.editor_rotate_right), { transformObject(rotation = 90f) }, tag = english.getString(R.string.editor_rotate_right))
                                }
                                if (selectedText != null && selectedText.kind in NamedCards) InkToolButton(InkIcon.Next, stringResource(R.string.editor_open_selected), { openEmbedded(selectedText) }, tag = english.getString(R.string.editor_open_selected))
                                InkToolButton(InkIcon.Trash, if (selectedText?.kind != "plain" && selectedText != null) stringResource(R.string.editor_remove_marker) else stringResource(R.string.editor_delete_selected_object), {
                                    if (selectedText != null && selectedText.kind != "plain") markerToDelete = selectedText.id
                                    else {
                                        canvas?.flushInput()
                                        applyPage(page.copy(texts = page.texts.filterNot { it.id == selectedObjectId && editableLayer(it.layerId) },
                                            images = page.images.filterNot { it.id == selectedObjectId && editableLayer(it.layerId) }))
                                        canvas?.deselectObject()
                                    }
                                }, tag = if (selectedText?.kind != "plain" && selectedText != null) "Remove marker" else "Delete selected object")
                                InkToolButton(InkIcon.Close, stringResource(R.string.editor_deselect_object), { canvas?.deselectObject() }, tag = english.getString(R.string.editor_deselect_object))
                            }
                        }
                    }
                    if (!focusMode && toolsAtSide && railFold.folded) RailTab(railOnRight, railFold, Modifier.align(if (railOnRight) Alignment.BottomEnd else Alignment.BottomStart).padding(bottom = TabBottom))
                    if (focusMode) {
                        val pageLabel = stringResource(R.string.editor_rail_page_add)
                        NoteToolbox(brushState.options, selectedBrush, writing = mode == CanvasMode.Write && !selectedBrush.eraser && !laser.on, erasing = mode == CanvasMode.Write && selectedBrush.eraser && !laser.on,
                            onBrush = { brush -> laser.on = false; selectedBrush = brush; mode = CanvasMode.Write; selectedIds = emptySet() }, onBrushChange = ::updateBrush,
                            onExit = { focusMode = false }, undo = if (undoStack.isNotEmpty() || beside.undoes(false)) ::undo else null, redo = if (redoStack.isNotEmpty() || beside.redoes(false)) ::redo else null,
                            onEraser = { laser.on = false; if (selectedBrush.eraser && mode == CanvasMode.Write) sheet = "eraser" else selectEraser() },
                            // The rail's own buttons, so each works and is set here as it is there.
                            items = railItems(all = true, signs = true).map { if (it.id == "Page +") RailItem(it.id) { InkRailButton(InkIcon.AddPage, pageLabel, ::addPage) } else it },
                            allOpen = sheet == "all tools", onAll = { openToolPanel("all tools") }, onRestoreBrushes = brushState::restore,
                            brushSettings = { BrushSettings(selectedBrush, brushState.options, ::updateBrush, ::deleteBrush, ::pickPageColor) })
                    }
                    if (recording) Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp).widthIn(max = 420.dp).fillMaxWidth(),
                        color = FolioColors.Surface, shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp,
                        border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine)) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                InkSymbol(InkIcon.Microphone, Modifier.size(20.dp), FolioColors.Recording)
                                Text(stringResource(when (repository.recordingStatus) {
                                    RecordingStatus.Starting -> R.string.editor_recording_starting
                                    RecordingStatus.Pausing -> R.string.editor_recording_pausing
                                    RecordingStatus.Paused -> R.string.editor_recording_paused
                                    RecordingStatus.Resuming -> R.string.editor_recording_resuming
                                    RecordingStatus.Stopping -> R.string.editor_recording_saving
                                    else -> R.string.editor_recording_active
                                }), Modifier.weight(1f).padding(start = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text("%d:%02d".format(Locale.US, recordingElapsed / 60_000, (recordingElapsed / 1_000) % 60), fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            if (repository.recordingStatus == RecordingStatus.Paused) HorizontalDivider(thickness = 3.dp, color = ChromeLine)
                            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = FolioColors.Recording)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = {
                                    if (repository.recordingStatus == RecordingStatus.Paused) repository.resumeRecording(notebook.id)
                                    else repository.pauseRecording(notebook.id)
                                }, enabled = repository.recordingStatus in listOf(RecordingStatus.Recording, RecordingStatus.Paused)) {
                                    Text(if (repository.recordingStatus == RecordingStatus.Paused) stringResource(R.string.editor_resume) else stringResource(R.string.editor_pause))
                                }
                                TextButton(onClick = ::stopRecording, enabled = repository.recordingStatus in listOf(RecordingStatus.Recording, RecordingStatus.Paused)) { Text(stringResource(R.string.editor_finish)) }
                            }
                        }
                    }
                    activeAudio?.let { attachment ->
                        RecordingMiniPlayer(attachment, onClose = { activeAudio = null }, Modifier.align(Alignment.BottomCenter).padding(12.dp),
                            onText = { lectureOf = attachment.id }, onUnwritten = { unwritten = it })
                    }
                    LecturePanel(lectureOf, latestNotebook, repository.lecture, files, page.paperColor, onDismiss = { lectureOf = null }) { added ->
                        canvas?.flushInput()
                        changePages(added.fold(latestNotebook to safeIndex + 1) { (note, at), page -> note.withPageInserted(at, page) to at + 1 }.first, added.first().id)
                    }
                    SpellingLayer(assist, page)
                    if (timerPlan.isNotEmpty()) TimerChip(TimerRun(timerPlan, timerStart, timerPaused), { timerStart = it.startedAt; timerPaused = it.pausedAt },
                        onStop = { timerPlan = "" }, modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp))
                    if (reviewing) {
                        val current = reviewQueue.firstOrNull()
                        // A card deleted during the review is skipped.
                        LaunchedEffect(current, notebook) {
                            if (current != null && notebook.pages.none { p -> p.blocks.any { it.id == current } }) {
                                reviewQueue = reviewQueue.drop(1); reviewQueue.firstOrNull()?.let { showCard(it) }
                            }
                        }
                        val block = current?.let { id -> notebook.pages.firstNotNullOfOrNull { p -> p.blocks.firstOrNull { it.id == id } } }
                        ReviewBar(position = reviewAsked.coerceAtMost(reviewTotal), total = reviewTotal, answered = current != null && current in revealedCovers,
                            review = block?.let { SpacedRepetition.decode(it.review) }, latest = current?.let(::cardLatest), finished = current == null,
                            onShow = { current?.let { revealedCovers = (revealedCovers + it).distinct() } },
                            onGrade = ::gradeCard, onDone = { canvas?.flushInput(); endReview() },
                            // Away from the card, so the bar never lies over its question.
                            low = block != null && block.y < .5f, next = if (current == null) nextCards(notebook) else null)
                    } else if (studyTools.circling != null) CirclingBar(studyTools.circling!!, chosen = !studyTools.picks.of(page).isEmpty(), any = page.strokes.isNotEmpty() || studyTools.circling == Circling.Mistake, onCancel = { studyTools.circling = null; writeAgain() }, modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                        onGo = { canvas?.flushInput(); val what = studyTools.circling; val picked = studyTools.picks.of(page); studyTools.circling = null
                            if (what == Circling.Mistake) saveMistake(picked) else startRound((picked.strokes.map { it.id } + picked.texts.map { it.id } + picked.images.map { it.id } + picked.blocks.map { it.id }).toSet()) })
                    else if (studyTools.rounds && StudyRounds.rounds(page).isNotEmpty()) RoundsBar(page, onShow = { canvas?.flushInput(); applyPage(StudyRounds.show(page, it)) }, onNew = { startRound(emptySet()) },
                        onDone = { canvas?.flushInput(); studyTools.rounds = false; StudyRounds.end(page).let { if (it != page) { applyPage(it); activeLayer = startLayer(it.layers) } } }, modifier = Modifier.align(Alignment.TopCenter).padding(12.dp))
                    else if (studying || mode == CanvasMode.Cover) {
                        val pageCovers = page.blocks.filter { it.kind == InkBlock.Cover }.map { it.id }
                        val shown = pageCovers.count { it in revealedCovers }
                        StudyBar(onTry = { canvas?.flushInput(); mode = CanvasMode.Write; studying = true; revealedCovers = emptyList() }, covering = mode == CanvasMode.Cover && !studying, revealed = shown, total = pageCovers.size,
                            onRevealAll = { revealedCovers = (revealedCovers + notebook.pages.flatMap { p -> p.blocks.filter { it.kind == InkBlock.Cover }.map { it.id } }).distinct() },
                            onHideAll = { revealedCovers = emptyList() },
                            onDone = { canvas?.flushInput(); if (studying) { studying = false; revealedCovers = emptyList() } else mode = CanvasMode.Write },
                            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp))
                    }
                    CardsMadeBar(page, covering = mode == CanvasMode.Cover, busy = studying || reviewing || studyTools.circling != null || studyTools.rounds, onReview = ::startReview,
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp), onCoverAnswers = { canvas?.flushInput(); applyPage(CardPaper.covered(page)) })
                }
                if (!focusMode && railShown && railOnRight) { Box(Modifier.width(1.dp).fillMaxHeight().background(ChromeLine)); Rail() }
            } } } }
        }
        if (beside.choosing) BesidePicker(notebook, repository.notebooks, onPick = { beside.open(notebook.id, it) }, onDraft = { beside.open(notebook.id, besideHost.draft()) }) { beside.choosing = false }
        if (showPages && !focusMode) {
            NotebookPageManager(notebook, page.id,
                onSelect = { id -> canvas?.flushInput(); pageIndex = notebook.pages.indexOfFirst { it.id == id }.coerceAtLeast(0); showPages = false; choosingPages = false },
                onClose = { showPages = false; choosingPages = false }, onAdd = ::addPage, onPageAction = ::pageAction, onMovePage = ::movePage,
                onPdf = { ids, share -> export("pdf", share, ids) }, startSelecting = choosingPages,
                onPagesColour = { ids, colour ->
                    // Several pages change at once, so (as for every page at once) the undo steps start over.
                    canvas?.flushInput()
                    undoStack = emptyList(); redoStack = emptyList()
                    val pages = pagesWithPaperColour(latestNotebook.pages.map { if (it.id == page.id) page else it }, ids, colour)
                    pages.firstOrNull { it.id == page.id }?.let { page = it }
                    onNotebookChange(latestNotebook.copy(pages = pages, updatedAt = System.currentTimeMillis()))
                },
                onDeletePages = { ids ->
                    canvas?.flushInput()
                    val current = latestNotebook.pages.map { if (it.id == page.id) page else it }
                    val kept = current.filterNot { it.id in ids }
                    if (kept.isNotEmpty() && !notebook.infiniteCanvas) {
                        // Stay on the current page if it survives, otherwise on the nearest earlier page that does.
                        val anchor = current.subList(0, safeIndex + 1).lastOrNull { it.id !in ids } ?: kept.first()
                        onNotebookChange(latestNotebook.copy(pages = kept, updatedAt = System.currentTimeMillis()))
                        pageIndex = kept.indexOfFirst { it.id == anchor.id }.coerceAtLeast(0)
                    }
                })
        }
        busy?.let { label ->
            Box(Modifier.fillMaxSize().background(FolioColors.Surface.copy(alpha = .87f)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(Modifier.size(26.dp)); Text(label, Modifier.padding(top = 14.dp), fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun NotebookPageCanvas(
    model: NotebookPage,
    isActive: Boolean,
    pageHeight: androidx.compose.ui.unit.Dp,
    swipeEnabled: Boolean,
    stackedCanvas: Boolean,
    brush: BrushStyle,
    threshold: Float,
    pressureCurve: ResponseCurve,
    pressureCurveEnabled: Boolean,
    velocityCurveEnabled: Boolean,
    velocityCurve: ResponseCurve,
    tiltCurveEnabled: Boolean,
    tiltCurve: ResponseCurve,
    mode: CanvasMode,
    shape: ShapeKind,
    shapeFilled: Boolean,
    shapeFillColor: Int,
    shapeBorderNone: Boolean,
    shapeColor: Int,
    shapeWidth: Float,
    shapeLineStyle: ShapeLineStyle,
    fillColor: Int,
    eraserMode: EraserMode,
    eraserWidth: Float,
    eraseActiveLayerOnly: Boolean,
    lassoKind: LassoKind,
    picks: CirclePicks?,
    fingerDrawing: Boolean,
    penButtons: PenButtonSettings,
    onPenButton: (PenClickAction) -> Unit,
    holdForShapes: Boolean,
    holds: HoldGestures,
    scribble: ScribbleErase,
    straightHighlighter: Boolean,
    unwritten: Set<String>,
    spelling: List<SpellingMark>,
    onSpellingTapped: (String) -> Unit,
    pinchToZoom: Boolean,
    pageSwipeEnabled: Boolean,
    longPressSelectEnabled: Boolean,
    onLongPressSelection: (Boolean) -> Unit,
    onEmbeddedAction: (InkText) -> Unit,
    onHorizontalFingerSwipe: (Int) -> Unit,
    activeLayerId: String,
    selectedIds: Set<String>,
    onVerticalFingerScroll: (Float) -> Unit,
    onVerticalFingerScrollEnd: () -> Unit = {},
    onCanvas: (InkCanvasView) -> Unit,
    onPageChange: (NotebookPage) -> Unit,
    onSelection: (Set<String>) -> Unit,
    onStrokesCut: (List<String>) -> Unit,
    onObjectSelection: (String?, Boolean) -> Unit,
    /** Scroll layout's shared zoom: (page height / width, zoom, horizontal offset), or null for a page with its own zoom. */
    documentViewport: Triple<Float, Float, Float>? = null,
    penState: DocumentPenState? = null,
    documentRuler: DocumentRulerState? = null,
    onBlockSelection: (String?) -> Unit,
    onBlockPastEdge: ((List<InkBlock>, List<InkStroke>, List<InkText>, List<InkImage>, String, Int, Set<String>, Set<String>) -> Unit)? = null,
    onCanvasAction: (CanvasAction) -> Unit,
    canPaste: Boolean,
    onColorPicked: (Int) -> Unit,
    onZoom: (InkCanvasView, Float) -> Unit,
    onEraseFinished: () -> Unit,
    studying: Boolean = false,
    revealedCovers: Set<String> = emptySet(),
    currentCover: String? = null,
    drawingScale: Int = 1,
    onCoverTapped: (String) -> Unit = {},
    onCoverRefused: () -> Unit = {},
) {
    key(model.id) {
        AndroidView(
            factory = { ctx -> InkCanvasView(ctx) { updated -> onPageChange(model.copy(strokes = updated)) } },
            update = { view ->
                // First, so a page scrolled into view lays out at the document's zoom and never reports its own default.
                view.documentZoom = documentViewport != null
                view.penState = penState; view.documentRuler = documentRuler
                documentViewport?.let { (shape, zoom, x) -> view.documentAspect = shape; view.applyDocumentViewport(zoom, x) }
                onCanvas(view)
                view.onStrokesChanged = { updated -> onPageChange(model.copy(strokes = updated.filter { s -> model.layers.any { it.id == s.layerId } })) }
                view.onObjectsChanged = { texts, images -> onPageChange(model.copy(texts = texts, images = images)) }
                view.onObjectSelectionChanged = { id, isText -> if (isActive) onObjectSelection(id, isText) }
                // Tables and sticky notes (issue #15: the Scroll layout never drew them).
                view.onBlocksChanged = { blocks, strokes, texts, images -> onPageChange(model.copy(blocks = blocks, strokes = strokes, texts = texts, images = images)) }
                view.onGroupChanged = { strokes, texts, images, blocks -> onPageChange(model.copy(strokes = strokes, texts = texts, images = images, blocks = blocks)) }
                view.onNoteFolded = { onPageChange(model.copy(strokes = it.strokes, texts = it.texts, images = it.images, blocks = it.blocks, layers = it.layers)) }
                view.onBlockSelectionChanged = { id -> if (isActive) onBlockSelection(id) }
                view.onBlockPastEdge = onBlockPastEdge
                view.onCanvasAction = { if (isActive) onCanvasAction(it) }; view.canPaste = canPaste
                view.brush = brush; view.threshold = threshold
                view.pressureCurve = pressureCurve; view.pressureCurveEnabled = pressureCurveEnabled
                view.velocityCurveEnabled = velocityCurveEnabled; view.velocityCurve = velocityCurve
                view.tiltCurveEnabled = tiltCurveEnabled; view.tiltCurve = tiltCurve
                view.mode = mode; view.shapeKind = shape; view.shapeFilled = shapeFilled; view.shapeFillColor = shapeFillColor; view.shapeBorderNone = shapeBorderNone; view.shapeColor = shapeColor
                view.shapeWidth = shapeWidth; view.shapeLineStyle = shapeLineStyle; view.fillColor = fillColor
                view.onColorPicked = onColorPicked; view.eraserMode = eraserMode; view.eraserWidth = eraserWidth
                view.eraseActiveLayerOnly = eraseActiveLayerOnly; view.lassoKind = lassoKind; view.picks = picks
                view.onEraseFinished = onEraseFinished
                view.layers = model.layers; view.activeLayerId = activeLayerId; view.template = model.template; view.paperColor = model.paperColor
                view.fingerDrawing = fingerDrawing; view.pinchToZoomEnabled = pinchToZoom; view.singleFingerVerticalSwipe = swipeEnabled
                view.penButtons = penButtons; view.onPenButton = onPenButton
                view.holdForShapes = holdForShapes; view.holdErases = holds.erases; view.holdMillis = holds.millis; view.scribbleErases = scribble.on; view.onScribbleErased = scribble::erased; view.straightHighlighter = straightHighlighter; view.unwritten = unwritten
                view.spelling.marks = spelling; view.spelling.onTap = onSpellingTapped
                view.twoFingerVerticalScroll = stackedCanvas
                view.singlePageFingerSwipeEnabled = pageSwipeEnabled; view.onHorizontalFingerSwipe = onHorizontalFingerSwipe
                view.hold.enabled = longPressSelectEnabled
                view.onLongPressSelection = { isObject -> if (isActive) onLongPressSelection(isObject) }
                view.onEmbeddedAction = { item -> if (isActive) onEmbeddedAction(item) }
                view.onVerticalFingerScroll = onVerticalFingerScroll
                view.onVerticalFingerScrollEnd = onVerticalFingerScrollEnd
                if (!view.hasPendingEdits) { view.texts = model.texts; view.images = model.images; view.blocks = model.blocks; view.strokes = model.strokes }
                view.selectedStrokeIds = selectedIds
                view.onStrokesCut = onStrokesCut; view.onSelectionChanged = { onSelection(it) }
                view.onZoomChanged = { onZoom(view, it) }
                view.studying = studying; view.revealedCovers = revealedCovers; view.onCoverTapped = onCoverTapped; view.onCoverRefused = onCoverRefused; view.currentCover = currentCover; view.drawingScale = drawingScale
            },
            modifier = Modifier.fillMaxWidth().height(pageHeight).clipToBounds().background(Color(PagePaper.argb(model.paperColor))),
        )
    }
}

@Composable
private fun RecordingMiniPlayer(attachment: NoteAttachment, onClose: () -> Unit, modifier: Modifier = Modifier, onText: () -> Unit = {}, onUnwritten: (Set<String>) -> Unit = {}) {
    val english = rememberEnglishResources(); val context = LocalContext.current
    var ready by remember(attachment.id) { mutableStateOf(false) }
    var playing by remember(attachment.id) { mutableStateOf(false) }
    var duration by remember(attachment.id) { mutableIntStateOf(0) }
    var position by remember(attachment.id) { mutableIntStateOf(0) }
    var error by remember(attachment.id) { mutableStateOf(false) }
    val player = remember(attachment.id) { MediaPlayer() }
    val editorSettings = remember { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    var speed by remember { mutableFloatStateOf(editorSettings.getFloat("recordingSpeed", 1f)) }
    // Setting the speed of a paused player starts it, so it is set only when it plays.
    fun play() { player.start(); runCatching { player.playbackParams = player.playbackParams.setSpeed(speed) }; playing = true }
    DisposableEffect(player) {
        try {
            player.setDataSource(attachment.path)
            player.setOnPreparedListener {
                ready = true; duration = it.duration.coerceAtLeast(0)
                play()
            }
            player.setOnCompletionListener { playing = false; position = duration }
            player.prepareAsync()
        } catch (_: Exception) { error = true }
        onDispose { runCatching { player.release() } }
    }
    // Ink written later in the recording than the moment playing. Nothing fades before playback starts or once it ends.
    val unwritten = if (!ready || (!playing && (position <= 0 || position >= duration))) emptySet()
        else attachment.inkTimes.filterValues { it > position }.keys
    LaunchedEffect(unwritten) { onUnwritten(unwritten) }
    DisposableEffect(attachment.id) { onDispose { onUnwritten(emptySet()) } }
    LaunchedEffect(player, playing) {
        while (playing) {
            position = runCatching { player.currentPosition }.getOrDefault(position)
            delay(300)
        }
    }
    fun clock(milliseconds: Int): String = "%d:%02d".format(Locale.US, milliseconds / 60_000, (milliseconds / 1_000) % 60)
    Surface(modifier.widthIn(max = 420.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp,
        color = FolioColors.Surface, border = androidx.compose.foundation.BorderStroke(1.dp, ChromeLine)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InkSymbol(InkIcon.Microphone, Modifier.size(20.dp))
                Text(attachment.name.removeSuffix(".m4a"), Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                // The panel is read, not listened to: the recording waits meanwhile.
                InkToolButton(InkIcon.Transcript, stringResource(R.string.lecture_title), { if (playing) { player.pause(); playing = false }; onText() }, Modifier.testTag("recording-text"))
                InkToolButton(InkIcon.Close, stringResource(R.string.editor_close_player), onClose, tag = english.getString(R.string.editor_close_player))
            }
            if (error) Text(stringResource(R.string.editor_error_play_recording), fontSize = 12.sp)
            else {
                Slider(value = position.coerceIn(0, duration.coerceAtLeast(1)).toFloat(),
                    onValueChange = { value -> position = value.toInt(); if (ready) player.seekTo(position) },
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(), enabled = ready, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${clock(position)} / ${clock(duration)}", fontSize = 11.sp, modifier = Modifier.weight(1f))
                    TextButton(enabled = ready, onClick = { position = (position - 10_000).coerceAtLeast(0); player.seekTo(position) }) { Text("−10s") }
                    TextButton(enabled = ready, onClick = {
                        if (playing) { player.pause(); playing = false }
                        else { if (position >= duration) { position = 0; player.seekTo(0) }; play() }
                    }) { Text(if (playing) stringResource(R.string.editor_pause) else stringResource(R.string.editor_play)) }
                    TextButton(enabled = ready, onClick = { position = (position + 10_000).coerceAtMost(duration); player.seekTo(position) }) { Text("+10s") }
                    SpeedButton(speed, { speed = it; editorSettings.edit().putFloat("recordingSpeed", it).apply(); if (playing) play() }, "recording-speed")
                }
            }
        }
    }
}

private fun Notebook.withPageStrokes(pageId: String, strokes: List<InkStroke>): Notebook = copy(
    updatedAt = System.currentTimeMillis(),
    pages = pages.map { if (it.id == pageId) it.copy(strokes = strokes) else it },
)

/** Thin monochrome slider matching [VariableWidthSlider]; Material's default track is too heavy for tool panels. */
@Composable
internal fun LineSlider(value: Float, range: ClosedFloatingPointRange<Float>, label: String, modifier: Modifier = Modifier, onValueChange: (Float) -> Unit) {
    val currentChange by rememberUpdatedState(onValueChange)
    val span = (range.endInclusive - range.start).coerceAtLeast(.0001f)
    Canvas(
        modifier.fillMaxWidth().height(28.dp).semantics {
            contentDescription = label
            stateDescription = "${((value - range.start) / span * 100).roundToInt()}%"
        }.pointerInput(range) {
            fun update(x: Float) {
                val inset = 9.dp.toPx()
                currentChange(range.start + span * ((x - inset) / (size.width - inset * 2f).coerceAtLeast(1f)).coerceIn(0f, 1f))
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                update(down.position.x)
                drag(down.id) { change -> update(change.position.x); change.consume() }
            }
        },
    ) {
        val left = 9.dp.toPx(); val right = size.width - left; val center = size.height / 2f
        val thumb = Offset(left + (right - left) * ((value - range.start) / span).coerceIn(0f, 1f), center)
        drawLine(ChromeLine, Offset(left, center), Offset(right, center), 3.dp.toPx(), cap = StrokeCap.Round)
        drawLine(ChromeInk, Offset(left, center), Offset(thumb.x, center), 3.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(FolioColors.Knob, 9.dp.toPx(), thumb)
        drawCircle(FolioColors.Muted, 9.dp.toPx(), thumb, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
internal fun VariableWidthSlider(value: Float, minimum: Float, maximum: Float, modifier: Modifier = Modifier,
                                accessibilityLabel: String = stringResource(R.string.editor_line_width), onValueChange: (Float) -> Unit) {
    val currentChange by rememberUpdatedState(onValueChange)
    val widthState = stringResource(R.string.editor_width_mm_short, value)
    Canvas(
        modifier.semantics {
            contentDescription = accessibilityLabel
            stateDescription = widthState
        }.pointerInput(minimum, maximum) {
            fun update(x: Float) {
                val inset = 8.dp.toPx()
                val fraction = ((x - inset) / (size.width - inset * 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                currentChange(minimum + (maximum - minimum) * fraction)
            }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                update(down.position.x)
                drag(down.id) { change -> update(change.position.x); change.consume() }
            }
        },
    ) {
        val left = 8.dp.toPx()
        val right = size.width - left
        val center = size.height / 2f
        val fraction = ((value - minimum) / (maximum - minimum).coerceAtLeast(.001f)).coerceIn(0f, 1f)
        val thin = 1.dp.toPx()
        val thick = 9.dp.toPx()
        val path = Path().apply {
            moveTo(left, center - thin / 2f)
            lineTo(right, center - thick / 2f)
            lineTo(right, center + thick / 2f)
            lineTo(left, center + thin / 2f)
            close()
        }
        drawPath(path, ChromeInk)
        val thumb = Offset(left + (right - left) * fraction, center)
        drawCircle(FolioColors.Knob, 9.dp.toPx(), thumb)
        drawCircle(FolioColors.Muted, 9.dp.toPx(), thumb, style = Stroke(1.5.dp.toPx()))
    }
}

/** Thin vertical lines on the left and right page edges while [visible] (read at draw time). */
private fun Modifier.pageEdges(visible: () -> Boolean) = drawWithContent {
    drawContent()
    if (visible()) {
        val stroke = 1.dp.toPx()
        drawRect(FolioColors.PageEdge, size = androidx.compose.ui.geometry.Size(stroke, size.height))
        drawRect(FolioColors.PageEdge, topLeft = Offset(size.width - stroke, 0f), size = androidx.compose.ui.geometry.Size(stroke, size.height))
    }
}

@Composable
private fun AddPageReveal(revealPxOf: () -> Float, thresholdPx: Float, overPage: Boolean, modifier: Modifier = Modifier, vertical: Boolean = false) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val revealPx = revealPxOf().coerceAtLeast(0f)
    val armed = revealPx >= thresholdPx
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(armed) { if (armed) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
    val progress = (revealPx / thresholdPx).coerceIn(0f, 1f)
    val scale by androidx.compose.animation.core.animateFloatAsState(if (armed) 1.08f else .72f + .28f * progress, label = "add-page-scale")
    val sage = FolioColors.Sage
    val revealDp = with(density) { revealPx.toDp() }
    Box((if (vertical) modifier.fillMaxWidth().height(revealDp) else modifier.fillMaxHeight().width(revealDp)).clipToBounds()
        .background(if (overPage) FolioColors.Sage.copy(alpha = .06f + .06f * progress) else FolioColors.SurfaceRaised).testTag("add-page-reveal"),
        contentAlignment = Alignment.Center) {
        Column(Modifier.requiredWidth(200.dp).graphicsLayer { alpha = progress }, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InkSymbol(InkIcon.Previous, Modifier.graphicsLayer { if (vertical) { rotationZ = 90f; translationY = (1f - progress) * 18f } else translationX = (1f - progress) * 18f }, color = sage)
                Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.size(64.dp).clip(CircleShape).background(if (armed) sage else FolioColors.AccentSoft),
                    contentAlignment = Alignment.Center) {
                    InkSymbol(InkIcon.AddPage, Modifier.size(30.dp), color = if (armed) FolioColors.OnAccent else sage)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(if (armed) stringResource(R.string.editor_release_to_add_page) else stringResource(R.string.editor_swipe_to_add_page), color = if (armed) ChromeInk else ChromeMuted, fontSize = 13.sp)
        }
    }
}

/** Title of an editor sheet; [sheet] is the internal sheet identifier, never shown as is when a title exists. */
@Composable
private fun editorSheetTitle(sheet: String): String = when (sheet) {
    "paper" -> stringResource(R.string.editor_rail_paper)
    "table" -> stringResource(R.string.editor_rail_table)
    "stickers" -> stringResource(R.string.editor_rail_stickers)
    "video" -> stringResource(R.string.video_title)
    "add note" -> stringResource(R.string.editor_sticky_note)
    "pins" -> stringResource(R.string.editor_rail_pins)
    "templates" -> stringResource(R.string.editor_sheet_templates)
    "pens" -> stringResource(R.string.editor_sheet_pens)
    "layers" -> stringResource(R.string.editor_rail_layers)
    "shapes" -> stringResource(R.string.editor_rail_shapes)
    "eraser" -> stringResource(R.string.editor_eraser)
    "erase layer ink" -> stringResource(R.string.editor_sheet_erase_layer_ink)
    "erase all ink" -> stringResource(R.string.editor_sheet_erase_all_ink)
    "all tools" -> stringResource(R.string.editor_all_tools)
    "lasso" -> stringResource(R.string.editor_rail_lasso)
    "selection" -> stringResource(R.string.editor_sheet_selection)
    "arrange" -> stringResource(R.string.editor_sheet_arrange)
    "note" -> stringResource(R.string.block_sticky_note)
    "table style" -> stringResource(R.string.editor_sheet_table_style)
    "to text" -> stringResource(R.string.editor_convert_to_text)
    "selection layer" -> stringResource(R.string.editor_sheet_selection_layer)
    "delete selection" -> stringResource(R.string.editor_sheet_delete_selection)
    "selection style" -> stringResource(R.string.editor_sheet_selection_style)
    "selection color" -> stringResource(R.string.editor_sheet_selection_color)
    "fill" -> stringResource(R.string.editor_fill)
    "text" -> stringResource(R.string.editor_rail_text)
    "card" -> stringResource(R.string.editor_sheet_card)
    "timestamp" -> stringResource(R.string.editor_date_time)
    "edit text" -> stringResource(R.string.editor_text_box)
    "rename" -> stringResource(R.string.editor_rename)
    "tags" -> stringResource(R.string.editor_sheet_tags)
    "outline" -> stringResource(R.string.editor_sheet_outline)
    "insert" -> stringResource(R.string.editor_rail_insert)
    "attachments" -> stringResource(R.string.editor_sheet_attachments)
    "recordings" -> stringResource(R.string.editor_recordings)
    "page+" -> stringResource(R.string.editor_sheet_page_add)
    "page from notebook" -> stringResource(R.string.editor_sheet_page_from_notebook)
    "link notes" -> stringResource(R.string.editor_link_notes)
    "website link" -> stringResource(R.string.editor_sheet_website_link)
    "share & export" -> stringResource(R.string.editor_sheet_share_export)
    "zoom" -> stringResource(R.string.editor_sheet_zoom)
    "gestures" -> stringResource(R.string.editor_rail_gestures)
    "study" -> stringResource(R.string.editor_study_title)
    "stamps" -> stringResource(R.string.editor_stamps_title)
    "timer" -> stringResource(R.string.timer_title)
    "drawing scale" -> stringResource(R.string.editor_drawing_scale)
    "customize toolbar" -> stringResource(R.string.editor_customize_toolbar)
    "page layout" -> stringResource(R.string.editor_tool_page_layout)
    "search" -> stringResource(R.string.editor_search)
    "clear page" -> stringResource(R.string.editor_clear_page)
    "delete page" -> stringResource(R.string.editor_delete_page)
    else -> sheet.replaceFirstChar { it.uppercase() }
}

/** Display name of a toolbar tool; [tool] is the English identifier stored in the `toolbarTools` preference. */
@Composable
internal fun toolbarToolLabel(tool: String): String = when (tool) {
    "Template" -> stringResource(R.string.editor_rail_template)
    "Layers" -> stringResource(R.string.editor_rail_layers)
    "Shapes" -> stringResource(R.string.editor_rail_shapes)
    "Lasso" -> stringResource(R.string.editor_rail_lasso)
    "Fill" -> stringResource(R.string.editor_fill)
    "Laser" -> stringResource(R.string.tools_laser)
    "Beautify" -> stringResource(R.string.editor_beautify)
    "Pressure" -> stringResource(R.string.editor_rail_pressure)
    "Gestures" -> stringResource(R.string.editor_rail_gestures)
    "Table" -> stringResource(R.string.editor_rail_table)
    "Stickers" -> stringResource(R.string.editor_rail_stickers)
    "Sticky" -> stringResource(R.string.editor_sticky_note)
    "Study" -> stringResource(R.string.editor_rail_study)
    "Ask" -> stringResource(R.string.chat_tool)
    "Stamps" -> stringResource(R.string.editor_rail_stamps)
    "Timer" -> stringResource(R.string.timer_title)
    "Ruler" -> stringResource(R.string.editor_rail_ruler)
    "Pages" -> stringResource(R.string.tools_tool_pages)
    "Zoom" -> stringResource(R.string.editor_sheet_zoom)
    "Page layout" -> stringResource(R.string.editor_tool_page_layout)
    "Text" -> stringResource(R.string.editor_rail_text)
    "Insert" -> stringResource(R.string.editor_rail_insert)
    "Web" -> stringResource(R.string.web_tool)
    "Beside" -> stringResource(R.string.beside_tool)
    "Page +" -> stringResource(R.string.editor_rail_page_add)
    "Share" -> stringResource(R.string.editor_rail_share)
    HideTools -> stringResource(R.string.editor_hide_tools)
    else -> tool
}

/**
 * The layer the pen writes on when a page opens: the first one, unless it is locked or hidden (an imported Word or
 * PowerPoint page puts its design on a locked first layer); then "ink" if it can be drawn on, else the first that can.
 */
internal fun startLayer(layers: List<InkLayer>): String {
    val editable = { layer: InkLayer -> layer.visible && !layer.locked }
    // While a page is solved again, the pen writes in the round on the screen.
    StudyRounds.rounds(NotebookPage(layers = layers)).lastOrNull(editable)?.let { return it.id }
    val first = layers.first()
    if (editable(first)) return first.id
    return (layers.firstOrNull { it.id == "ink" && editable(it) } ?: layers.firstOrNull(editable) ?: first).id
}

/** A text box over the handwriting: same left edge and line breaks, size from a written line, kept on the page. */
internal fun handwritingTextBox(context: android.content.Context, strokes: List<InkStroke>, text: String, below: Boolean, choice: FontChoice, infinite: Boolean, shape: Float, sizeOf: (Float) -> Float = { it }): InkText {
    val points = strokes.flatMap { it.points }
    val left = points.minOf { it.x }
    val top = points.minOf { it.y }; val bottom = points.maxOf { it.y }
    val files = choice.storedFiles(context)
    val size = sizeOf(HandwritingLayout.size(strokes, text, InkText(text = text, x = 0f, y = 0f, font = choice.builtIn, fontFiles = files), shape))
    // The baseline that puts the top of the first line's letters where the top of the writing was.
    val rise = HandwritingLayout.letters(text.lineSequence().first(), InkText(text = text, x = 0f, y = 0f, size = size, font = choice.builtIn, fontFiles = files)).top
    val baseline = (if (below) bottom + .01f else top) - rise / (600f * shape)
    // The text starts where the writing did. Only when its longest word would pass the page's right edge does it move left, by just enough.
    val shaped = InkText(text = text, x = 0f, y = baseline, size = size, layerId = strokes.first().layerId,
        color = strokes.first().color, font = choice.builtIn, fontFiles = files)
    val longestWord = text.split(' ', '\n').maxOf { HandwritingLayout.width(it, shaped) } + .02f
    val x = if (infinite) left else left.coerceIn(0f, (.97f - longestWord).coerceAtLeast(0f))
    val block = shaped.copy(x = x)
    // An infinite canvas has no edge: a line written zoomed out is wider than a page and stays one line.
    return HandwritingLayout.fit(block, if (infinite) maxOf(.9f, (points.maxOf { it.x } - left) * 1.1f) else .97f - x)
}
/** Marks a confirmation that applies one of the user's own templates to all pages (the rest of the text is the template's file name). */
private const val OWN_PREFIX = "custom:"
