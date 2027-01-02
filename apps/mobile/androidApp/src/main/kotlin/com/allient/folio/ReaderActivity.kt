@file:OptIn(org.readium.r2.shared.ExperimentalReadiumApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.allient.folio

import android.content.Intent
import com.composables.icons.lucide.*

import android.os.Bundle
import android.view.*
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.animation.core.animateDecay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.allient.folio.reader.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.*
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.publication.*
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.getOrElse
import java.io.File
import kotlin.math.roundToInt

class ReaderActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocales.wrap(newBase))
    private lateinit var model: ReaderViewModel
    private lateinit var assistant: AssistantState
    // The notebook library is loaded only when study mode (or linking a notebook) needs it, not every time a book opens.
    private var notebookRepositoryOrNull: NotebookViewModel? = null
    private val notebookRepository: NotebookViewModel get() = notebookRepositoryOrNull
        ?: ViewModelProvider(this)[NotebookViewModel::class.java].also { notebookRepositoryOrNull = it; if (::model.isInitialized) model.notebooksTouched = true }
    private var pdf: PdfReaderSession? by mutableStateOf(null)
    private var pdfContents by mutableStateOf<List<ReaderContentsEntry>>(emptyList())
    private var publication: Publication? by mutableStateOf(null)
    private var navigator: EpubNavigatorFragment? by mutableStateOf(null)
    private var selected: PdfSelection? by mutableStateOf(null)
    private var page by mutableIntStateOf(0)
    private var engineError: String? by mutableStateOf(null)
    private var engineLoading by mutableStateOf(true)
    private var epubProgress by mutableDoubleStateOf(0.0)
    private val settings by lazy { getSharedPreferences("reader-preferences", MODE_PRIVATE) }
    /** The notebook's preferences: the reader draws with the same, shared brush presets. */
    private val editorPrefs by lazy { getSharedPreferences("editor", MODE_PRIVATE) }
    // Set by the composition: a pen button click, and pen-away or page keys (see PenButtonSettings).
    private var penClick: (PenClickAction) -> Unit = {}
    private var penAwayKey: ((PenKey) -> Boolean)? = null

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        handlePenAwayKey(event, penAwayKey.takeIf { pdf != null }) || super.dispatchKeyEvent(event)
    private var fontScale by mutableDoubleStateOf(1.0)
    private var themeName by mutableStateOf("Light")
    private var scroll by mutableStateOf(false)
    private var lineHeight by mutableDoubleStateOf(1.5)
    /** The space beside the words of an EPUB; 1 is the book's usual one. */
    private var epubMargins by mutableDoubleStateOf(1.0)
    private val penFilter = PenPressureFilter()
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean = penFilter.dispatch(event) { super.dispatchTouchEvent(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        PenSettings.init(this)
        AppAnalytics.init(this)
        AppAnalytics.screen("reader")
        // Native navigators are rebuilt from persisted locators, never restored without a Publication.
        super.onCreate(null)
        selected = savedInstanceState?.getString("selectionAnchor")?.let { PdfSelection(it, savedInstanceState.getString("selectionText").orEmpty()) }
        enableEdgeToEdge()
        setReaderImmersive()
        fontScale = settings.getFloat("fontScale", 1f).toDouble()
        themeName = settings.getString("theme", "Light") ?: "Light"
        scroll = settings.getBoolean("scroll", false)
        lineHeight = settings.getFloat("lineHeight", 1.5f).toDouble()
        epubMargins = settings.getFloat("epubMargins", 1f).toDouble()
        requestedOrientation = readerOrientation(settings.getInt("readerLandscape", 0))
        model = ViewModelProvider(this)[ReaderViewModel::class.java]
        assistant = ViewModelProvider(this)[AssistantState::class.java]
        lifecycleScope.launch {
            try {
                model.load(requireNotNull(intent.getStringExtra("documentId")))
                val document = requireNotNull(model.current) { getString(R.string.reader_error_not_in_library) }
                check(File(document.path).isFile) { getString(R.string.reader_error_file_missing) }
                if (document.format == "pdf") {
                    pdf = withContext(Dispatchers.IO) { PdfReaderSession(File(document.path)) }.also { it.order = ReadingOrder(it.pageCount, document.pageOrder) }
                    pdfContents = withContext(Dispatchers.IO) {
                        try { pdf!!.contents({ getString(R.string.reader_page_number, it) }, getString(R.string.reader_section)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) { AppAnalytics.recordError(error, "pdf_contents"); emptyList() }
                    }
                    page = document.locator.takeIf { it.isNotBlank() }?.let { JSONObject(it).optInt("page") }?.coerceIn(0, pdf!!.pageCount - 1) ?: 0
                } else publication = withContext(Dispatchers.IO) { EpubReaderEngine.open(this@ReaderActivity, File(document.path)) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { engineError = error.userMessage(resources, R.string.reader_error_open) }
            catch (error: OutOfMemoryError) { AppAnalytics.recordError(error, "reader-open"); engineError = getString(R.string.reader_error_memory_open) }
            finally { engineLoading = false }
        }
        setContent {
            val appStyle = HomePreferencesStore(this).read()
            // The Dark page colour is an EPUB's: a PDF has its own Page theme, and its screen follows the app.
            val epub = (model.current?.format ?: intent.getStringExtra("format")) == "epub"
            val dark = folioDark(appStyle) || (epub && themeName == "Dark")
            // In the light theme the reader's controls are ink, not the accent.
            FolioTheme(appStyle, dark, { if (dark) this else copy(primary = FolioColors.Ink, secondary = FolioColors.Muted, tertiary = primary) }) {
                ThemedWindow(dark)
                androidx.compose.runtime.CompositionLocalProvider(LocalPenThreshold provides PenSettings.thresholdState.floatValue) {
                    val study = StudyStore.get(this)
                    Column(Modifier.fillMaxSize().background(FolioColors.Background)) {
                        // The session's clock keeps its own strip above the book, and the controls' window starts under it.
                        StudySessionBar(study, onNext = { studyNext = true; finish() }, Modifier.onSizeChanged { sessionBarHeight = it.height })
                        if (study.run == null) SideEffect { sessionBarHeight = 0 }
                        Box(Modifier.weight(1f)) {
                            val web = rememberWebPanel(remember { getSharedPreferences("editor", MODE_PRIVATE) })
                            if (assistant.open || assistant.working != null) AssistantWithBook()
                            AssistantSplit(assistant, Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { WebSplit(web, Modifier.fillMaxSize(), onPagePicture = null, onAddPicture = null) { ReaderContent(web) } }
                            BrowserShare.current?.let { BrowserShareUi(it, 72.dp) }
                            ComputerLink.current?.let { ComputerLinkUi(it, 72.dp) }
                        }
                    }
                }
            }
        }
    }
    /** Gives the assistant the open book, and the notebooks once it is opened: cards about a book are a note. */
    @Composable private fun AssistantWithBook() {
        val notes = remember { notebookRepository }
        DisposableEffect(Unit) {
            assistant.desk = AssistantDesk(notes, book = AssistantDesk.OpenBook({ model.current },
                page = { if (pdf != null) page else publication?.readingOrder?.indexOfFirst { link -> navigator?.currentLocator?.value?.href?.let { link.url().isEquivalent(it) } == true }?.coerceAtLeast(0) ?: 0 },
                turn = { to -> if (pdf != null) goToPage(to) else publication?.let { book -> book.readingOrder.getOrNull(to)?.let(book::locatorFromLink) }?.let { leavePlace(); navigator?.go(it) } },
                mark = { words -> val session = pdf; val on = page
                    val found = if (session == null || words.isBlank()) null else withContext(Dispatchers.IO) { session.searchPage(on, words.trim()).firstOrNull() }
                    val id = model.current?.id
                    if (found == null || id == null) false else { model.save(marked(PdfSelection(found.anchor, found.match), id, null, MarkStyle.Highlight, MarkStyle.Highlight.color(settings))); true } }))
            onDispose { assistant.desk = AssistantDesk(null) }
        }
    }
    // API 36+ displays may ignore app orientation requests even at phone-sized
    // window widths (for example a resized tablet). Follow the display to avoid letterboxing.
    private fun supportsLandscapeLock() = android.os.Build.VERSION.SDK_INT < 36
    private fun readerOrientation(direction: Int): Int = when {
        !supportsLandscapeLock() -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        direction == 1 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        direction == 2 -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setReaderImmersive()
    }
    private fun setReaderImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, !settings.getBoolean("gestureSystemBars", true))
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (settings.getBoolean("gestureSystemBars", true)) hide(WindowInsetsCompat.Type.systemBars())
            else show(WindowInsetsCompat.Type.systemBars())
        }
    }
    private fun preferences() = EpubPreferences(fontSize = fontScale, theme = when (themeName) { "Dark" -> Theme.DARK; "Sepia" -> Theme.SEPIA; else -> Theme.LIGHT }, scroll = scroll, lineHeight = lineHeight, pageMargins = epubMargins)
    private fun applyPreferences() {
        navigator?.submitPreferences(preferences())
        settings.edit().putFloat("fontScale",fontScale.toFloat()).putString("theme",themeName).putBoolean("scroll",scroll).putFloat("lineHeight", lineHeight.toFloat()).putFloat("epubMargins", epubMargins.toFloat()).apply()
    }
    private fun currentAnchor(): String? = if (pdf != null) JSONObject().put("page",page).toString() else navigator?.currentLocator?.value?.toJSON()?.toString()
    /** [searchQuote] is set for search results only, so the match opens as a selection; saved marks just open their page. */
    private fun jump(anchor: String) {
        selected = null
        if (pdf != null) goToPage(JSONObject(anchor).getInt("page"))
        else Locator.fromJSON(JSONObject(anchor))?.let { leavePlace(); navigator?.go(it) }
    }
    /** Remembers where the person is before a jump, for the way back. Turning pages is no jump. */
    private fun leavePlace() { currentAnchor()?.let { model.places.leave(model.current?.id, it) } }
    /** Where the pages of the open PDF stand for the person; [page] is always the page of the file. */
    private val order get() = pdf?.order ?: ReadingOrder(0)
    private fun goToPage(target: Int) {
        val next = target.coerceIn(0, (pdf?.pageCount ?: return) - 1)
        if (next != page) { leavePlace(); page = next }
    }
    private fun walkPlaces(forward: Boolean) {
        val place = model.places.walk(model.current?.id, currentAnchor() ?: return, forward) ?: return
        selected = null
        val session = pdf
        if (session != null) page = JSONObject(place).getInt("page").coerceIn(0, session.pageCount - 1)
        else Locator.fromJSON(JSONObject(place))?.let { navigator?.go(it) }
    }
    /** A place on the trail in a word: its page, or how much of an EPUB lies before it. */
    private fun placeLabel(place: String?): String? = place?.let { JSONObject(it) }?.let { json ->
        if (pdf != null) "${order.of(json.optInt("page")) + 1}"
        else Locator.fromJSON(json)?.locations?.let { readerPercent(epubFraction(it.totalProgression, it.progression)) }
    }
    @Composable private fun ReaderContent(web: WebPanelState) {
        val scope = rememberCoroutineScope()
        val doc = model.current
        var panel by rememberSaveable { mutableStateOf<String?>(null) }
        var chromeVisible by rememberSaveable { mutableStateOf(intent.getBooleanExtra("showReaderControls", false)) }
        var showProgress by rememberSaveable { mutableStateOf(true) }
        var showBookTabs by remember { mutableStateOf(settings.getBoolean("showBookTabs", true)) }
        var readerTab by rememberSaveable { mutableStateOf("Progress") }
        var penSettings by remember { mutableStateOf(false) }
        var brushMenu by remember { mutableStateOf(false) }
        if (penSettings) GlobalPenSettingsDialog { penSettings = false }
        var gestures by remember { mutableStateOf(ReaderGesturePreferences.read(settings)) }
        var fingerDrawing by remember { mutableStateOf(FingerDrawing.read(editorPrefs)) }
        LaunchedEffect(fingerDrawing) { editorPrefs.edit().putBoolean(FingerDrawing.KEY, fingerDrawing).apply() }
        var straightHighlighter by remember { mutableStateOf(editorPrefs.getBoolean("straightHighlighter", false)) }
        LaunchedEffect(straightHighlighter) { editorPrefs.edit().putBoolean("straightHighlighter", straightHighlighter).apply() }
        // The notebook's laser pointer, with the same saved colour, shape and fade time.
        val laser = remember { LaserState(editorPrefs) }
        // Pen buttons, shared with notebooks (Gestures → Pen buttons).
        var penButtons by remember { mutableStateOf(PenButtonSettings.read(editorPrefs)) }
        LaunchedEffect(penButtons) { penButtons.save(editorPrefs) }
        // The same choice as the notebook's eraser has.
        var autoReturnToPen by remember { mutableStateOf(editorPrefs.getBoolean("autoReturnToPen", false)) }
        LaunchedEffect(gestures) { gestures.save(settings); setReaderImmersive() }
        BackHandler(enabled = !gestures.back) { chromeVisible = true; panel = "Gestures" }
        var openTabIds by remember {
            val ids = runCatching { org.json.JSONArray(settings.getString("openBookTabs", "[]")) }.getOrElse { org.json.JSONArray() }
            mutableStateOf((List(ids.length()) { ids.optString(it) }.filter { it.isNotBlank() } + listOfNotNull(intent.getStringExtra("documentId"))).distinct().takeLast(12))
        }
        LaunchedEffect(openTabIds) { settings.edit().putString("openBookTabs", org.json.JSONArray(openTabIds).toString()).apply() }
        val openBooks = openTabIds.mapNotNull { id -> (model.documents + listOfNotNull(doc)).firstOrNull { it.id == id && it.deletedAt == 0L } }
        fun switchBook(id: String) {
            if (id == doc?.id) return
            saveReadingPosition()
            panel = null
            intent.putExtra("documentId", id).putExtra("format", model.documents.firstOrNull { it.id == id }?.format).putExtra("showReaderControls", true)
            recreate()
        }
        var contentsTab by rememberSaveable { mutableStateOf("TOC") }
        var expandedContents by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
        // Contents panel: full width or a side panel, the order of every list, the text filter, the kind filter of Annotations and the page whose handwriting is about to be deleted.
        var contentsFull by rememberSaveable { mutableStateOf(false) }
        // Top-bar tools the person turned off in More → Customize toolbar (ids: Eraser, Laser, History, Bookmark, Gestures, Doc). They show in More instead.
        var hiddenBarTools by remember { mutableStateOf(settings.getStringSet("hiddenBarTools", null)?.toSet() ?: emptySet()) }
        var barToolOrder by remember { mutableStateOf(savedBarToolOrder(settings.getString("barToolOrder", "").orEmpty())) }
        fun setBarTool(id: String, shown: Boolean) { hiddenBarTools = if (shown) hiddenBarTools - id else hiddenBarTools + id; settings.edit().putStringSet("hiddenBarTools", hiddenBarTools).apply() }
        var contentsReverse by rememberSaveable { mutableStateOf(false) }
        var contentsQuery by rememberSaveable { mutableStateOf("") }
        var annotationFilter by rememberSaveable { mutableStateOf("All") }
        var deletingInkPage by rememberSaveable { mutableStateOf<Int?>(null) }
        // What the handwriting says (page to words), read by the recognizer once the person types a word in Handwriting.
        var inkWords by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
        var readingInk by remember { mutableStateOf(false) }
        var inkReadFailed by remember { mutableStateOf(false) }
        // A bookmark's own title lives in its `quote` (blank = the default: the chapter, or the section, it is in).
        var renamingBookmark by rememberSaveable { mutableStateOf<String?>(null) }
        var bookmarkTitleDraft by rememberSaveable { mutableStateOf("") }
        val epubContents = remember(publication) {
            val targets = mutableMapOf<String, Link>()
            fun convert(links: List<Link>, parent: String = "epub"): List<ReaderContentsEntry> = links.mapIndexed { index, link ->
                val id = "$parent-$index"
                targets[id] = link
                ReaderContentsEntry(id, link.title?.takeIf { it.isNotBlank() } ?: getString(R.string.reader_chapter_number, index + 1), children = convert(link.children, id))
            }
            convert(publication?.tableOfContents.orEmpty().ifEmpty { publication?.readingOrder.orEmpty() }) to targets
        }
        val outline = if (pdf != null) pdfContents else epubContents.first
        val activeChapter = if (pdf != null) currentReaderChapter(pdfContents, page) else null
        var drawingToolbar by rememberSaveable { mutableStateOf(false) }
        var drawingPopup by rememberSaveable { mutableStateOf<String?>(null) }
        var splitHorizontal by rememberSaveable { mutableStateOf(settings.getBoolean("splitHorizontal", true)) }
        var pdfScroll by rememberSaveable { mutableStateOf(settings.getBoolean("pdfScroll", false)) }
        val zoomState = remember { PdfZoomState(settings) { pdfScroll } }
        var pdfZoom by zoomState
        // Continuous scroll: the zoom while a pinch runs (pdfZoom is saved when it ends) and the pan every page shares (issue #13).
        var pdfLiveZoom by remember { mutableFloatStateOf(pdfZoom) }
        var pdfPanX by remember { mutableFloatStateOf(0f) }
        val listOffset = remember { intArrayOf(0) } // Where the list starts in its page, after an area of it was chosen.
        var pdfMargin by rememberSaveable { mutableFloatStateOf(settings.getFloat("pdfMargin", 0f).coerceIn(0f, 16f)) }
        var pdfContrast by rememberSaveable { mutableFloatStateOf(settings.getFloat("pdfContrast", 1f)) }
        var pdfBrightness by rememberSaveable { mutableFloatStateOf(settings.getFloat("pdfBrightness", 0f)) }
        var pdfEmbolden by rememberSaveable { mutableIntStateOf(settings.getInt("pdfEmbolden", 0).coerceIn(0, 5)) }
        var pdfSharpen by rememberSaveable { mutableIntStateOf(settings.getInt("pdfSharpen", 0).coerceIn(0, 5)) }
        var pdfBleach by rememberSaveable { mutableIntStateOf(settings.getInt("pdfBleach", 0).coerceIn(0, 100)) }
        var pdfDarken by rememberSaveable { mutableIntStateOf(settings.getInt("pdfDarken", 0).coerceIn(0, 100)) }
        var pdfSmoothing by rememberSaveable { mutableStateOf(settings.getBoolean("pdfSmoothing", true)) }
        // Dark pages: "auto" follows the app theme, so a person who reads in dark mode gets dark pages without asking; "on" and "off" are their choice.
        var pdfNight by rememberSaveable { mutableStateOf(settings.getString("pdfNight", "auto") ?: "auto") }
        val nightPages = pdfNight == "on" || (pdfNight == "auto" && FolioColors.dark)
        LaunchedEffect(pdfNight) { settings.edit().putString("pdfNight", pdfNight).apply() }
        // Dark pages keep the colours of pictures (issue #31); on by default.
        var pdfNightImages by rememberSaveable { mutableStateOf(settings.getBoolean("pdfNightImages", true)) }
        LaunchedEffect(pdfNightImages) { settings.edit().putBoolean("pdfNightImages", pdfNightImages).apply() }
        val imageAdjustments = ReaderImageAdjustments(pdfEmbolden, pdfSharpen, pdfBleach, pdfDarken, pdfSmoothing)
        LaunchedEffect(imageAdjustments) {
            settings.edit().putInt("pdfEmbolden", pdfEmbolden).putInt("pdfSharpen", pdfSharpen)
                .putInt("pdfBleach", pdfBleach).putInt("pdfDarken", pdfDarken).putBoolean("pdfSmoothing", pdfSmoothing).apply()
        }
        LaunchedEffect(pdfZoom, pdfScroll) { if (!pdfScroll) pdfLiveZoom = pdfZoom; if (pdfZoom <= 1f) pdfPanX = 0f }
        var pdfSpread by rememberSaveable { mutableStateOf(settings.getBoolean("pdfSpread", false)) }
        // Kept with the book: whether its first page is a cover says nothing about the next one.
        var pdfCover by remember(intent.getStringExtra("documentId")) { mutableStateOf(settings.getBoolean("cover.${intent.getStringExtra("documentId")}", false)) }
        var pdfRtl by rememberSaveable { mutableStateOf(settings.getBoolean("pdfRtl", false)) }
        var pdfContentFit by rememberSaveable { mutableStateOf(settings.getBoolean("pdfContentFit", false)) }
        var pdfFitWidth by rememberSaveable { mutableStateOf(settings.getBoolean("pdfFitWidth", false)) }
        var pdfEnhancement by rememberSaveable { mutableFloatStateOf(settings.getFloat("pdfEnhancement", 0f).coerceIn(0f, 17f)) }
        var pdfCrop by rememberSaveable { mutableStateOf(settings.getString("pdfCrop", "") ?: "") }
        var pendingCrop by rememberSaveable { mutableStateOf("") }
        val cropRect = remember(pdfCrop) { pdfCrop.split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 4 }?.let { android.graphics.RectF(it[0], it[1], it[2], it[3]) } }
        LaunchedEffect(pdfMargin, pdfContrast, pdfBrightness, pdfScroll, pdfSpread, pdfRtl, pdfFitWidth, pdfContentFit, pdfEnhancement, pdfCrop, splitHorizontal) {
            settings.edit().putFloat("pdfMargin", pdfMargin)
                .putFloat("pdfContrast", pdfContrast).putFloat("pdfBrightness", pdfBrightness)
                .putBoolean("pdfScroll", pdfScroll).putBoolean("pdfSpread", pdfSpread).putBoolean("pdfRtl", pdfRtl)
                .putBoolean("pdfContentFit", pdfContentFit).putBoolean("pdfFitWidth", pdfFitWidth).putFloat("pdfEnhancement", pdfEnhancement)
                .putString("pdfCrop", pdfCrop).putBoolean("splitHorizontal", splitHorizontal).apply()
        }
        val inkHistory = remember { ReaderInkHistory() }
        var eraserMode by remember { mutableStateOf(EraserMode.entries.firstOrNull { it.name == settings.getString("eraserMode", "") } ?: EraserMode.Stroke) }
        var eraserMm by remember { mutableFloatStateOf(settings.getFloat("eraserMm", READER_ERASER_MM)) }
        var bottomChromeHeight by remember { mutableIntStateOf(0) }
        var topChromeHeight by remember { mutableIntStateOf(0) }
        // Where the selection popup sits, so page taps and swipes underneath it are left to the popup.
        var selectionBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        var selectionTextBounds by remember { mutableStateOf<Pair<String, androidx.compose.ui.geometry.Rect>?>(null) }
        var tool by rememberSaveable { mutableStateOf("Read") }
        val brushState = rememberBrushPresetsState(editorPrefs)
        // Restores the reader's last pen once per loaded preset state (rotation and relaunch keep it).
        val restoredBrush = remember(brushState) { settings.getString("reader-selected-brush", null)?.let { id -> brushState.presets.firstOrNull { it.presetId == id } ?: brushes.firstOrNull { !it.eraser && it.presetId == id } }?.also { brushState.selected = it } }
        val penBrush = restoredBrush.let { brushState.selected }
        LaunchedEffect(penBrush.presetId) { settings.edit().putString("reader-selected-brush", penBrush.presetId).apply() }
        // The book pens (pen, highlighter, pencil on tablets) shown in the reader top bar.
        val compactReader = LocalConfiguration.current.screenWidthDp < 600
        val readerSlots = readerBrushes(brushState.presets, brushState.selected)
        // Drawing keeps only the reader top bar on screen (no floating bar); the rest of the chrome hides so the page takes ink.
        var readerNotice by remember { mutableStateOf<String?>(null) }
        /** A page without words the person tried to select on: the bars offer to recognize it. */
        var picturePage by remember { mutableIntStateOf(-1) }
        // Picking a pen keeps the bar on screen. With "Hide the bar while writing" on it hides at the first stroke; a finger tap in
        // the middle of the page or on the tab at the top shows it again. Tapping the selected pen again deselects it and shows the controls.
        var drawingBarShown by remember { mutableStateOf(false) }
        // The top bar lives in the reader's control window while reading and in the main window while writing. When
        // writing stops, the writing copy stays a moment so the bar never blinks while the other one fades in.
        var barHandoff by remember { mutableStateOf(false) }
        LaunchedEffect(barHandoff) { if (barHandoff) { delay(320); barHandoff = false } }
        fun startDrawing(brush: BrushStyle) {
            laser.on = false
            brushState.selected = brush; tool = "Pen"; drawingToolbar = true; drawingPopup = null
            drawingBarShown = true
            // The writing bar appears first and the controls window closes a moment later, so the bar never blinks.
            if (chromeVisible) scope.launch { delay(160); chromeVisible = false } else chromeVisible = false
        }
        /** Puts the pen down and lets a finger or the pen mark words by dragging over them. */
        fun selectText() { laser.on = false; tool = "Select"; drawingToolbar = false; drawingPopup = null; drawingBarShown = false; chromeVisible = false; panel = null }
        fun stopDrawing() {
            laser.on = false
            barHandoff = drawingBarShown && pdf != null
            tool = "Read"; drawingToolbar = false; drawingPopup = null; drawingBarShown = false; chromeVisible = true
        }
        fun toggleEraser() {
            // As the pens and the notebook: a tap uses it, another opens what can be changed.
            if (tool == "Eraser") drawingPopup = if (drawingPopup == null) "Eraser" else null
            else { laser.on = false; tool = "Eraser"; drawingToolbar = true; chromeVisible = false; drawingBarShown = true; drawingPopup = null }
        }
        // The laser keeps the bar in the page's own window, as the pens do: the controls window would take its strokes.
        var laserUsed by remember { mutableStateOf(false) }
        LaunchedEffect(laser.on) {
            if (laser.on) laserUsed = true else if (laserUsed && !drawingToolbar) { laserUsed = false; chromeVisible = true }
        }
        // Continuous scroll stays while a pen or the eraser is picked; the pages on screen share what they know of the pen.
        val pdfList = pdfScroll && !pdfSpread && tool in listOf("Read", "Pen", "Eraser")
        val penState = remember { DocumentPenState() }
        // The book's list, for the controls window: while it shows it covers the page, so it hands vertical drags on to the list.
        val voice = remember { ReadAloud(this@ReaderActivity, lifecycleScope, intent.getStringExtra("documentId")) }
        fun readAloud() {
            AppAnalytics.event("read_aloud", "format" to if (pdf != null) "pdf" else "epub")
            panel = null; chromeVisible = false; selected = null
            pdf?.let { voice.start(SpokenPdf(it), page); return }
            val book = publication ?: return
            scope.launch { (navigator?.firstVisibleElementLocator() ?: navigator?.currentLocator?.value)?.let { voice.start(SpokenEpub(book, it), 0) } }
        }
        val pdfListHolder = remember { arrayOfNulls<androidx.compose.foundation.lazy.LazyListState>(1) }
        val pdfHandleHolder = remember { arrayOfNulls<FastScrollState>(1) }
        var pagesOnScreen by remember { mutableStateOf(emptyList<Int>()) }
        val passage = remember { PassageState() }
        // A PDF read by parts: one page alone, so not in the scrolling view nor with two pages.
        val byParts = remember(intent.getStringExtra("documentId")) { PartsReading(settings, intent.getStringExtra("documentId"), model.places) }
        val partsOn = pdf != null && byParts.parts != null && !pdfScroll && !pdfSpread && !tool.startsWith("Marquee")
        var partsDialog by rememberSaveable { mutableStateOf<PartsMode?>(null) }
        val screens = remember { PageScreens() }
        fun turnPage(forward: Boolean) {
            val session = pdf ?: return
            val alone = !partsOn && !(pdfSpread && tool == "Read")
            // An enlarged page is read to its end first, and the page before opens at its last screen.
            if (alone && !pdfList) { if (screens.step(page, forward)) return; if (!forward) order.next(page, -1)?.let { screens.open(it, Landing.End) } }
            val list = pdfListHolder[0]
            if (pdfList && list != null) { scope.launch {
                if (!list.scrollScreen(order.of(page), forward, ReaderChromeBands.STATUS_DP * resources.displayMetrics.density)) page = order.turn(page, if (forward) 1 else -1)
            }; return }
            page = if (partsOn) byParts.turn(session, page, cropRect, forward) else if (pdfSpread && tool == "Read") order.at(Spreads(session.pageCount, pdfCover).turn(order.of(page), forward))
                else order.turn(page, if (forward) 1 else -1)
        }
        // A note opened by a link stands beside the book without becoming the book's own notebook.
        var linkedNote by rememberSaveable { mutableStateOf<String?>(null) }
        var noteAnchor by rememberSaveable { mutableStateOf<String?>(null) }
        var noteQuote by rememberSaveable { mutableStateOf("") }
        var noteDraft by rememberSaveable { mutableStateOf("") }
        var translating by rememberSaveable { mutableStateOf<String?>(null) }
        var editingId by rememberSaveable { mutableStateOf<String?>(null) }
        val search = model.search.also { intent.getStringExtra("documentId")?.let(it::use) }
        var jumpDialog by rememberSaveable { mutableStateOf(false) }
        var pageDraft by rememberSaveable { mutableStateOf("") }
        var scrubPage by remember { mutableFloatStateOf(order.of(page).toFloat()) }
        // EPUB progress slider: the book's reading positions (about one per screen of text), read once off the main thread.
        var epubScrub by remember { mutableFloatStateOf(epubProgress.toFloat()) }
        var epubScrubbing by remember { mutableStateOf(false) }
        val epubPositions by produceState<List<org.readium.r2.shared.publication.Locator>>(emptyList(), publication) {
            value = publication?.let { book -> try { withContext(Dispatchers.IO) { book.positions() } } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() } }.orEmpty()
        }
        LaunchedEffect(epubProgress) { if (!epubScrubbing) epubScrub = epubProgress.toFloat() }
        var exporting by remember { mutableStateOf(false) }
        var exportProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
        var exportJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        var recognizing by remember { mutableStateOf(false) }
        var splitContent by rememberSaveable { mutableStateOf(settings.getString("splitContent", "Handwritten Notes") ?: "Handwritten Notes") }
        var splitDocumentId by rememberSaveable { mutableStateOf(settings.getString("splitDocumentId", null)) }
        var splitStartPage by rememberSaveable { mutableIntStateOf(settings.getInt("splitStartPage", 0)) }
        var landscapeDirection by rememberSaveable { mutableIntStateOf(if (supportsLandscapeLock()) settings.getInt("readerLandscape", 0) else 0) }
        var splitNoteDraft by rememberSaveable(doc?.id) { mutableStateOf(settings.getString("split-note-draft.${doc?.id}", "") ?: "") }
        var studyMode by rememberSaveable { mutableStateOf(settings.getBoolean("splitActive", false) && settings.getString("splitOwner", null) == intent.getStringExtra("documentId")) }
        // Each book has its own notebook: with one id for all of them, the notes on a book went into the notebook of the one read before it.
        // Not saved with the screen, which stays when another book is opened in it.
        val studyBook = intent.getStringExtra("documentId")
        var studyNotebookId by remember { mutableStateOf(settings.getString("splitNotebook.$studyBook", null) ?: settings.getString("splitNotebookId", null).takeIf { settings.getString("splitOwner", null) == studyBook }) }
        LaunchedEffect(studyMode, splitContent, splitDocumentId, splitStartPage, studyNotebookId) {
            settings.edit().putBoolean("splitActive", studyMode).putString("splitOwner", intent.getStringExtra("documentId"))
                .putString("splitContent", splitContent).putString("splitDocumentId", splitDocumentId)
                .putInt("splitStartPage", splitStartPage).putString("splitNotebookId", studyNotebookId).apply { if (studyNotebookId != null) putString("splitNotebook.$studyBook", studyNotebookId) }.apply()
        }
        val nav = navigator
        val currentLocator by produceState<Locator?>(null, nav) { nav?.currentLocator?.collect { value = it } }
        val studyNotebook = (linkedNote ?: studyNotebookId)?.let { id -> notebookRepository.notebooks.firstOrNull { it.id == id && it.deletedAt == 0L } }
        BackHandler(enabled = tool.startsWith("Marquee")) { pendingCrop = ""; tool = "Read"; chromeVisible = true }
        BackHandler(enabled = selected != null) { selected = null; navigator?.clearSelection() }
        BackHandler(enabled = search.open >= 0 && !chromeVisible && panel == null) { search.close() }
        BackHandler(enabled=studyMode) { studyMode=false }
        LaunchedEffect(studyMode) { if (!studyMode) linkedNote = null }
        BackHandler(enabled = laser.on) { laser.on = false }
        BackHandler(enabled = drawingToolbar && !studyMode) { drawingToolbar = false; drawingPopup = null; tool = "Read" }
        fun handlePageTap(x: Float, y: Float, width: Float, height: Float): Boolean {
            if (selected != null) { passage.leave(); selected = null; navigator?.clearSelection(); return true }
            if (drawingToolbar || laser.on) return false
            if (chromeVisible) {
                // The native PDF/EPUB view fills the screen beneath the Compose controls.
                // Leave taps in the overlay bands for those controls; only a tap on the
                // actual reading area dismisses the chrome.
                val overlayTop = 0f
                val overlayBottom = dp(ReaderChromeBands.BOTTOM_DP)
                if (y < overlayTop || y > height - overlayBottom) return false
                chromeVisible = false
                return true
            }
            when (val action = gestures.tapZones.at(x / width, y / height, pdfRtl)) {
                TapAction.Menu -> chromeVisible = true
                TapAction.Next, TapAction.Previous -> {
                    if (!gestures.sides) return false
                    val forward = action == TapAction.Next
                    if (pdf != null) turnPage(forward) else if (forward) nav?.goForward(true) else nav?.goBackward(true)
                }
                TapAction.Nothing -> return false
            }
            return true
        }
        fun openStudyMode() {
            linkedNote = null
            splitContent = "Handwritten Notes"
            val source = doc ?: return
            scope.launch {
                snapshotFlow { notebookRepository.loading }.first { !it }
                val pageReference = if (pdf != null) getString(R.string.reader_split_context_pdf, order.of(page) + 1)
                    else getString(R.string.reader_split_context_epub, readerPercent(epubProgress))
                val contextLine = getString(R.string.reader_split_context_line, source.title, pageReference)
                fun contextPage() = NotebookPage(texts=buildList {
                    add(InkText(text=contextLine,x=.08f,y=.06f,size=17f,color=0xFF626262.toInt(),bold=true))
                    selected?.text?.takeIf { it.isNotBlank() }?.let { add(InkText(text=it,x=.08f,y=.12f,size=14f,color=0xFF464646.toInt())) }
                },outline=contextLine)
                val title=getString(R.string.reader_split_notebook_title, source.title)
                // Notebooks made before translations were titled in English; still find them.
                val legacyTitle="Notes · ${source.title}"
                val existing=studyNotebookId?.let { id -> notebookRepository.notebooks.firstOrNull { it.id==id && it.deletedAt==0L } }
                    ?: notebookRepository.notebooks.firstOrNull { (it.title==title || it.title==legacyTitle) && it.deletedAt==0L }
                if (existing != null) {
                    studyNotebookId=existing.id
                    val last=existing.pages.firstOrNull { it.id==existing.lastViewedPageId } ?: existing.pages.lastOrNull()
                    if (last?.outline != contextLine) {
                        val pageNote=contextPage()
                        val updated=existing.copy(pages=existing.pages+pageNote,lastViewedPageId=pageNote.id,updatedAt=System.currentTimeMillis())
                        notebookRepository.saveNotes(notebookRepository.notebooks.map { if(it.id==updated.id)updated else it })
                    }
                    studyMode=true
                    return@launch
                }
                val pageNote=contextPage()
                val note=Notebook(title=title,pages=listOf(pageNote),lastViewedPageId=pageNote.id)
                notebookRepository.saveNotes(notebookRepository.notebooks+note)
                studyNotebookId=note.id
                studyMode=true
            }
        }
        val bookmark = currentAnchor()?.let { anchor -> model.annotations.firstOrNull { it.kind == AnnotationKind.BOOKMARK && it.anchor == anchor } }
        fun toggleBookmark() {
            if (bookmark != null) model.remove(bookmark)
            else currentAnchor()?.let { model.annotate(AnnotationKind.BOOKMARK, it, note = if (pdf != null) getString(R.string.reader_page_number, order.of(page) + 1) else nav?.currentLocator?.value?.title.orEmpty()) }
        }
        LaunchedEffect(nav) {
            if (nav != null) {
                @OptIn(FlowPreview::class)
                nav.currentLocator.debounce(350).collect { locator ->
                    epubProgress = epubFraction(locator.locations.totalProgression, locator.locations.progression)
                    model.position(locator.toJSON().toString(), epubProgress)
                }
            }
        }
        LaunchedEffect(page,pdf,pdf?.order) {
            scrubPage = order.of(page).toFloat()
            pdf?.let { model.position(JSONObject().put("page",page).toString(), it.order.progress(page)) }
        }
        LaunchedEffect(nav, model.annotations, passage.openCovers) {
            val marks = model.annotations.filter { it.kind == AnnotationKind.HIGHLIGHT || it.kind == AnnotationKind.UNDERLINE }
            // First, so that a tap on a bubble is not taken by the mark under it.
            nav?.applyDecorations(marks.filter { it.note.isNotBlank() }.mapNotNull { a -> Locator.fromJSON(JSONObject(a.anchor))?.let { Decoration(a.id, it, EpubNote(a.color)) } }, "notes")
            nav?.applyDecorations(marks.mapNotNull { a ->
                Locator.fromJSON(JSONObject(a.anchor))?.let { locator -> Decoration(a.id, locator, epubDecoration(a, a.id in passage.openCovers)) }
            }, "annotations")
        }
        fun openMark(mark: ReaderAnnotation) {
            val words = passageOf(mark)
            navigator?.clearSelection()
            passage.work(words, mark); selected = words; chromeVisible = false
        }
        /** A tap on a mark: a covered passage is shown or hidden, any other opens the bar, as the bubble of a [note] does. */
        fun tapMark(mark: ReaderAnnotation, note: Boolean = false): Boolean {
            // What is read aloud or was searched for is painted as a mark, and is none.
            if (laser.on || passage.justLeft(mark) || model.annotations.none { it.id == mark.id }) return false
            if (selected != null && passage.mark(selected, model.annotations)?.id == mark.id) return false
            if (mark.markStyle == MarkStyle.Cover && !note) { selected = null; passage.toggleCover(mark) }
            else if (mark.markStyle == MarkStyle.Word && !note) { navigator?.clearSelection(); selected = passageOf(mark); passage.window = "word"; passage.tappedWord = true; chromeVisible = false }
            else openMark(mark)
            return true
        }
        DisposableEffect(nav) {
            val listener = object : org.readium.r2.navigator.DecorableNavigator.Listener {
                override fun onDecorationActivated(event: org.readium.r2.navigator.DecorableNavigator.OnActivatedEvent): Boolean {
                    val mark = model.annotations.firstOrNull { it.id == event.decoration.id } ?: return false
                    val rect = event.rect ?: return false
                    // The page calls this on a thread of its own.
                    runOnUiThread {
                        passage.tap?.cancel()
                        val location = IntArray(2).also { nav?.view?.getLocationInWindow(it) }
                        selectionTextBounds = passageOf(mark).anchor to androidx.compose.ui.geometry.Rect(rect.left + location[0], rect.top + location[1], rect.right + location[0], rect.bottom + location[1])
                        tapMark(mark, event.group == "notes")
                    }
                    return true
                }
            }
            nav?.addDecorationListener("notes", listener); nav?.addDecorationListener("annotations", listener)
            onDispose { nav?.removeDecorationListener(listener) }
        }
        fun editNote(anchor: String, quote: String = "", existing: ReaderAnnotation? = null) {
            noteAnchor = anchor; noteQuote = quote; noteDraft = existing?.note.orEmpty(); editingId = existing?.id
        }
        // Words chosen on a web page become a reading note on the page of the book.
        web.onText = { words, _ -> currentAnchor()?.let { editNote(it); noteDraft = words } }
        fun openWeb(address: String) { selected = null; navigator?.clearSelection(); chromeVisible = false; panel = null; web.go(address); AppAnalytics.event("reader_passage", "kind" to "translate_web") }
        val wordActions = WordActions(web = { word -> passage.window = null; passage.dictionary = null; selected = null; navigator?.clearSelection(); chromeVisible = false; panel = null; web.search(word, SearchEngine.Wiktionary) },
            online = { address -> passage.window = null; passage.dictionary = null; openWeb(address) },
            otherApp = { word -> startActivity(lookUpIntent(word, getString(R.string.reader_look_up))) })
        fun searchWeb(words: String) { selected = null; navigator?.clearSelection(); chromeVisible = false; panel = null; web.search(words); AppAnalytics.event("reader_passage", "kind" to "web") }
        fun openLink(link: PassageLink) {
            when (link) {
                is PassageLink.Page -> {
                    val target = link.page
                    if (pdf != null) { selected = null; goToPage(target) }
                    else epubPositions.getOrNull(target)?.let { selected = null; leavePlace(); navigator?.go(it) }
                }
                is PassageLink.Web -> when (val address = webLink(link.address)) {
                    is WebLink.Open -> { selected = null; web.go(link.address) }
                    is WebLink.Upgrade -> { selected = null; web.go(address.address) }
                    else -> Unit
                }
                is PassageLink.Book -> if (model.documents.any { it.id == link.id && it.deletedAt == 0L }) {
                    selected = null; splitDocumentId = link.id; splitStartPage = 0; splitContent = "Another Doc"; studyMode = true
                }
                is PassageLink.Note -> if (notebookRepository.notebooks.any { it.id == link.id && it.deletedAt == 0L }) {
                    selected = null; linkedNote = link.id; splitContent = "Handwritten Notes"; studyMode = true
                }
            }
        }
        fun export(kind: String) {
            AppAnalytics.event("book_exported", "format" to kind)
            if (doc == null || exporting) return
            exporting = true
            exportProgress = null
            val notes = model.annotations.toList(); val markdown = model.exportNotes()
            exportJob = scope.launch {
                try {
                    val file = withContext(Dispatchers.IO) {
                        val dir = File(cacheDir,"exports").apply { mkdirs() }
                        val name = doc.title.toSafeFileName("Book")
                        when (kind) {
                            "pdf" -> ReaderExport.annotatedPdf(this@ReaderActivity, doc, notes, File(dir,"$name (annotated).pdf"))
                            "adjusted" -> {
                                // Marks first (the annotated copy), then every page drawn through the reader's adjustments.
                                val marked = if (notes.any { it.kind != AnnotationKind.BOOKMARK } || doc.pageOrder.isNotEmpty()) ReaderExport.annotatedPdf(this@ReaderActivity, doc, notes, File(dir,"$name (marked).pdf")) else File(doc.path)
                                try { ReaderAdjustedExport.render(marked, imageAdjustments, pdfContrast, pdfBrightness, pdfEnhancement, File(dir,"$name (adjusted).pdf")) { done, total -> exportProgress = done to total } }
                                finally { if (marked.path != doc.path) marked.delete() }
                            }
                            else -> File(dir,"$name (notes).md").apply { writeText(markdown) }
                        }
                    }
                    NotebookFiles(this@ReaderActivity).shareFile(file, if (kind == "notes") "text/markdown" else "application/pdf")
                } catch (error: Exception) { if (error is CancellationException) throw error; model.error = error.userMessage(resources, R.string.reader_error_export) }
                // An Error, not an Exception: without this a book with huge amounts of ink took the whole app down.
                catch (error: OutOfMemoryError) { AppAnalytics.recordError(error, "reader-export"); model.error = getString(R.string.reader_error_export_memory) }
                finally { exporting = false; exportProgress = null; exportJob = null }
            }
        }
        fun recognizeScannedPage() {
            AppAnalytics.event("ocr_run")
            val session = pdf ?: return
            val index = page
            recognizing = true
            scope.launch {
                try {
                    val count = session.recognize(index)
                    tool = "Select"
                    chromeVisible = true
                    readerNotice = if (count > 0) resources.getQuantityString(R.plurals.reader_ocr_recognized, count, count, order.of(index) + 1) else getString(R.string.reader_ocr_none)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { model.error = error.userMessage(resources, R.string.reader_error_ocr) }
                finally { recognizing = false; panel = null }
            }
        }
        val barHidden = pdf != null && drawingToolbar && !drawingBarShown && !chromeVisible && panel == null && selected == null
        Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) { BoxWithConstraints(Modifier.fillMaxSize()) {
            val readerHeight = maxHeight
            val readerWidth = maxWidth
            @Composable fun ReaderPane(modifier: Modifier) { BoxWithConstraints(modifier.topBarTabTouch(barHidden, penState::blocks) { drawingBarShown = true }) {
            val paneWidth = maxWidth
            val paneHeight = maxHeight
            Box(Modifier.fillMaxSize()) {
            val pageTop = readerPageTop()
            Box(Modifier.fillMaxSize().padding(top = pageTop)) {
            when {
                    engineLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    engineError != null -> Column(Modifier.align(Alignment.Center).padding(28.dp)) { Text(stringResource(R.string.reader_error_open_title),style=MaterialTheme.typography.titleLarge); Text(engineError.orEmpty(),Modifier.padding(top=12.dp)); TextButton(onClick={finish()}) { Text(stringResource(R.string.reader_back_to_library)) } }
                    pdf != null -> {
                        val session = pdf!!
                        val records = model.annotations + listOfNotNull(selected?.let { ReaderAnnotation("selection",doc!!.id,AnnotationKind.HIGHLIGHT,it.anchor,color=if (passage.mark(it, model.annotations) != null) 0 else 0xFF76B9EF.toInt(),createdAt=0) },
                            voice.line?.anchor?.let { ReaderAnnotation("read-aloud", doc!!.id, AnnotationKind.HIGHLIGHT, it, color = 0xFFF2C230.toInt(), createdAt = 0) },
                            search.hit?.anchor?.let { ReaderAnnotation("search-hit", doc!!.id, AnnotationKind.HIGHLIGHT, it, color = 0xFFF2C230.toInt(), createdAt = 0) })
                        @Composable fun PdfPage(index: Int, modifier: Modifier, baseHeightPx: Float = 0f, onDocumentZoom: ((Float, Float, Float) -> Unit)? = null) {
                        // Parts divide what the page holds, not its margins, and need its shape.
                        val measured = pdfContentFit || partsOn
                        // Kept by page: a state that outlived the turn gave the next page the last one's margins for a moment.
                        var fittedContent by remember(session, index, measured) { mutableStateOf(session.knownContentBounds(index).takeIf { measured && session.knownAspect(index) != null }) }
                        var unfitted by remember(session, index, measured) { mutableStateOf(false) }
                        LaunchedEffect(session, index, measured) {
                            if (measured && fittedContent == null) {
                                try { fittedContent = withContext(Dispatchers.IO) { session.aspect(index); session.contentBounds(index) } }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (error: Exception) { unfitted = true; model.error = error.userMessage(resources, R.string.reader_error_fit) }
                            }
                        }
                        val part = if (partsOn && fittedContent != null) byParts.step(session, index, cropRect)?.first?.box?.toRectF() else null
                        AndroidView(factory={PdfPageReaderView(it)},update={ view -> view.arrange({
                            view.penState = penState
                            view.landingFor = screens::landing
                            view.show(session,index,records); view.tool=tool; view.eraserMode = eraserMode; view.eraserWidth = eraserMm / 25.4f * resources.displayMetrics.xdpi; view.chromeVisible=chromeVisible; view.brush=penBrush; view.inkColor=penBrush.color
                            view.cropFor = { neighbour ->
                                if (partsOn) try {
                                    withContext(Dispatchers.IO) { session.aspect(neighbour); session.contentBounds(neighbour) }
                                    byParts.step(session, neighbour, cropRect)?.first?.box?.toRectF()
                                } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
                                else cropRect ?: if (pdfContentFit) {
                                    try { withContext(Dispatchers.IO) { session.contentBounds(neighbour) } }
                                    catch (cancelled: CancellationException) { throw cancelled }
                                    catch (error: Exception) { null }
                                } else null
                            }
                            view.setLayout(part == null && pdfContentFit && pdfFitWidth, part ?: cropRect ?: fittedContent.takeIf { pdfContentFit }, pdfEnhancement, pdfList || (pdfSpread && tool == "Read"), pdfRtl,
                                alignTop = part == null && pdfContentFit && cropRect == null, clipCrop = part == null && cropRect != null)
                            view.partOutline = part != null
                            view.foot = if (part == null && onDocumentZoom == null && showProgress) ReaderChromeBands.STATUS_DP * view.resources.displayMetrics.density else 0f
                            if (onDocumentZoom == null && !(pdfSpread && tool == "Read")) screens.use(view)
                            // Selecting text while scrolling shows one page alone, whose own 1 is the whole page.
                            view.setDisplay(if (onDocumentZoom == null) pdfZoom.coerceAtLeast(1f) else pdfZoom, pdfMargin, pdfContrast, pdfBrightness)
                            view.nightPages = nightPages; view.sepiaPages = pdfNight == "sepia"
                            view.keepImageColours = pdfNightImages
                            view.setImageAdjustments(imageAdjustments)
                            view.documentZoom = onDocumentZoom != null
                            if (onDocumentZoom != null) { view.onDocumentZoom = onDocumentZoom; view.applyDocumentViewport(pdfLiveZoom, pdfPanX, baseHeightPx) }
                            view.gestures = gestures; view.fingerDrawing = fingerDrawing; view.straightHighlighter = straightHighlighter
                            view.penButtons = penButtons; view.onPenButton = { penClick(it) }
                            // A pen button held for Pan moves the continuous list (its own scrolling is off while a pen is picked).
                            view.onPenPan = if (onDocumentZoom == null) null else { dx, dy ->
                                pdfListHolder[0]?.dispatchRawDelta(-dy)
                                val paneWidthPx = view.width.toFloat()
                                val limit = (paneWidthPx * (pdfLiveZoom - 1f) / 2f).coerceAtLeast(0f)
                                pdfPanX = (pdfPanX + dx).coerceIn(-limit, limit)
                            }
                            view.onPenDown = { if (FingerDrawing.penUsed(editorPrefs)) { fingerDrawing = false; android.widget.Toast.makeText(this@ReaderActivity, R.string.pen_detected_finger_writing_off, android.widget.Toast.LENGTH_LONG).show() } }
                            view.onShowControls = { chromeVisible = true }
                            view.onZoomChange = { pdfZoom = if (it <= 1f) zoomState.smallest else it }
                            view.setCropSelection(pendingCrop.split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 4 }?.let { android.graphics.RectF(it[0], it[1], it[2], it[3]) })
                            view.onCrop = { rect -> pendingCrop = "${rect.left},${rect.top},${rect.right},${rect.bottom}" }
                            view.onMarqueeZoom = { zoom, spot ->
                                pdfSpread = false // The area is of one page, so that page is shown alone.
                                if (pdfScroll) { listOffset[0] = spot.offset; pdfPanX = spot.panX; pdfZoom = spot.zoom; pdfLiveZoom = pdfZoom } else pdfZoom = zoom
                                tool = "Read"; readerTab = "Progress"
                            }
                            view.onEraseFinished = { if (autoReturnToPen) startDrawing(brushState.selected) }
                            view.onInkErased = { removed, left -> inkHistory.did(removed, left); model.replace(removed, left) }
                            view.onPageTurn = { forward ->
                                turnPage(forward)
                                selected = null
                            }
                            // Two pages are one to the person: the middle is where they meet, not the middle of each.
                            val right = pdfSpread && Spreads(session.pageCount, pdfCover).let { it.pages(it.of(order.of(index))) }.indexOf(order.of(index)) == if (pdfRtl) 0 else 1
                            view.onPageTap = { x, y, width, height ->
                                if (pdfSpread) handlePageTap(if (right) x + width else x, y, width * 2, height) else handlePageTap(x, y, width, height)
                            }
                            view.drawingTapToggles = gestures.hideBarWhileWriting || !drawingBarShown
                            view.onWriting = { if (gestures.hideBarWhileWriting && drawingToolbar && drawingPopup == null) drawingBarShown = false }
                            view.onDrawingTap = { drawingBarShown = !drawingBarShown; drawingPopup = null }
                            view.onSelectionBounds = { anchor, rect ->
                                if (selected?.anchor == anchor) selectionTextBounds = anchor to androidx.compose.ui.geometry.Rect(rect.left, rect.top, rect.right, rect.bottom)
                            }
                            view.openCovers = passage.openCovers
                            view.onMarkTap = { mark, note -> tapMark(mark, note) }
                            view.onSelectionMoved = { moved ->
                                val mark = passage.mark(selected, model.annotations)
                                selected = moved; chromeVisible = false
                                if (mark != null) marked(moved, mark.documentId, mark, mark.markStyle ?: MarkStyle.Highlight, mark.color).let { model.save(it); passage.work(moved, it) }
                            }
                            view.onSelection={selection -> selected=selection
                                // Words nobody can see are not selected one by one: a long press on a cover is for the cover.
                                if (selection != null) overlappingPdfMarks(selection, model.annotations).firstOrNull { it.markStyle == MarkStyle.Cover && it.id !in passage.openCovers }?.let(::openMark)
                                if(selection != null) chromeVisible=false;
                                // Between the words of a page nothing happens. A page without any is a picture: its words can be recognized first.
                                if (selection == null) scope.launch {
                                    val words = try { withContext(Dispatchers.IO) { session.textLines(index).isNotEmpty() } } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { true }
                                    if (!words) { picturePage = index; tool = "Read"; chromeVisible = true }
                                }
                            }
                            view.onInk={ anchor -> model.annotate(AnnotationKind.INK,anchor,color=penBrush.color)?.let { inkHistory.did(emptyList(), listOf(it)) } }; view.onError={model.error=it}
                        }) { !measured || fittedContent != null || unfitted || (cropRect != null && !partsOn) } },modifier=modifier.clipToBounds())
                        }
                        Box(Modifier.fillMaxSize().fingerTaps(penButtons) { penClick(it) }.laserPointer(laser, fingerDrawing)) {
                        if (pdfSpread && tool == "Read") {
                            val spreads = Spreads(session.pageCount, pdfCover)
                            val tapAt by rememberUpdatedState { x: Float, y: Float, width: Float, height: Float -> handlePageTap(x, y, width, height) }
                            key(pdfCover) {
                            val pager = rememberPagerState(initialPage = spreads.of(order.of(page)), pageCount = { spreads.count })
                            LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { page = order.at(spreads.first(it)) } }
                            LaunchedEffect(page, session.order) { if (pager.currentPage != spreads.of(order.of(page))) pager.scrollToPage(spreads.of(order.of(page))) }
                            HorizontalPager(pager, Modifier.fillMaxSize(), reverseLayout = pdfRtl, userScrollEnabled = gestures.slide) { spread ->
                                val fold = MaterialTheme.colorScheme.outlineVariant
                                // The line where the pages meet is drawn over them: a gap there took no taps.
                                Row(Modifier.fillMaxSize().drawWithContent { drawContent(); drawLine(fold, androidx.compose.ui.geometry.Offset(size.width / 2, 0f), androidx.compose.ui.geometry.Offset(size.width / 2, size.height), 1.dp.toPx()) }) {
                                    val pair = spreads.pages(spread).let { if (pdfRtl) it.reversed() else it }
                                    pair.forEachIndexed { side, place ->
                                        if (place != null) PdfPage(order.at(place), Modifier.weight(1f).fillMaxHeight())
                                        // The empty place beside a cover or the last page takes taps as a page does.
                                        else Spacer(Modifier.weight(1f).fillMaxHeight().pointerInput(spread, side) {
                                            detectTapGestures { tapAt(it.x + side * size.width, it.y, size.width * 2f, size.height.toFloat()) }
                                        })
                                    }
                                }
                            }
                            }
                        } else if (pdfList && !measureWholePage(session, page, zoomState, paneWidth, paneHeight - pageTop) { pdfLiveZoom = pdfZoom }) {
                            // The first page's shape is a moment away: nothing is drawn at a zoom that would change at once.
                        } else if (pdfList) {
                            val listState = rememberLazyListState(order.of(page), listOffset[0].coerceAtLeast(0))
                            LaunchedEffect(listState) { if (listOffset[0] < 0) listState.scrollToItem(order.of(page), listOffset[0]); listOffset[0] = 0 }
                            pdfListHolder[0] = listState
                            var fastScrolling by remember { mutableStateOf(false) }
                            fun mostVisiblePlace(): Int {
                                val layout = listState.layoutInfo
                                return layout.visibleItemsInfo.maxByOrNull { item ->
                                    (minOf(item.offset + item.size, layout.viewportEndOffset) - maxOf(item.offset, layout.viewportStartOffset)).coerceAtLeast(0)
                                }?.index ?: listState.firstVisibleItemIndex
                            }
                            LaunchedEffect(listState) {
                                snapshotFlow { mostVisiblePlace() }.collect { page = order.at(it) }
                            }
                            LaunchedEffect(listState) {
                                snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { order.at(it.index) } }.collect { pagesOnScreen = it }
                            }
                            LaunchedEffect(page, session.order) {
                                if (!fastScrolling && order.of(page) != mostVisiblePlace()) listState.scrollToItem(order.of(page))
                            }
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            // Zoom buttons (a pinch has already moved pdfLiveZoom): every page grows by the same ratio, so keep the
                            // middle of the screen on the same spot of the book.
                            LaunchedEffect(pdfZoom) {
                                if (pdfLiveZoom != pdfZoom) {
                                    val ratio = pdfZoom / pdfLiveZoom
                                    val middle = listState.layoutInfo.viewportSize.height / 2f
                                    val offset = ((listState.firstVisibleItemScrollOffset + middle) * ratio - middle).coerceAtLeast(0f)
                                    pdfLiveZoom = pdfZoom
                                    listState.requestScrollToItem(listState.firstVisibleItemIndex, offset.roundToInt())
                                }
                            }
                            val paneWidthPx = with(density) { paneWidth.toPx() }
                            val fastScroll = remember { FastScrollState() }
                            pdfHandleHolder[0] = fastScroll
                            // What the caches hold was rendered for one zoom, margin, crop and width: after a change it can never hit again.
                            LaunchedEffect(pdfLiveZoom, pdfMargin, pdfContentFit, pdfFitWidth, cropRect, paneWidthPx) { PdfPageCache.sharp.clear() }
                            // Preload: pages just beyond the screen (2 ahead, 1 behind) at the width their views will ask for, one at a time.
                            // A scroll, a pinch or the fast-scroll handle restarts it, which
                            // cancels the page in flight between pages; the 120 ms wait keeps it off while the list is moving.
                            val preloadState = remember { intArrayOf(-1, 1) }
                            LaunchedEffect(listState, session, pdfLiveZoom, pdfMargin, pdfContentFit, pdfFitWidth, cropRect, imageAdjustments, paneWidthPx, fastScrolling) {
                                if (fastScrolling) return@LaunchedEffect
                                val inset = 24f + pdfMargin * density.density
                                val fitWidthOn = pdfContentFit && pdfFitWidth
                                val viewWidth = paneWidthPx.roundToInt().toFloat()
                                suspend fun widthFor(index: Int): Int? {
                                    val ratio = withContext(Dispatchers.IO) { session.aspect(index) }
                                    val box = cropRect ?: if (pdfContentFit) {
                                        try { withContext(Dispatchers.IO) { session.contentBounds(index) } }
                                        catch (cancelled: CancellationException) { throw cancelled }
                                        catch (error: Exception) { return null }
                                    } else null
                                    val crop = box ?: android.graphics.RectF(0f, 0f, 1f, 1f)
                                    val slot = if (cropRect == null && fitWidthOn && box != null) fitWidthSlotHeight(paneWidthPx, inset, ratio, box.width(), box.height()) else paneWidthPx / ratio
                                    val visible = pdfVisibleWidth(viewWidth, slot, inset, ratio, crop.width(), crop.height(), fitWidthOn, pdfLiveZoom)
                                    return pdfRenderKeyWidth(pdfPageWidth(visible, crop.width()))
                                }
                                snapshotFlow { listState.layoutInfo.visibleItemsInfo.let { v -> if (v.isEmpty()) null else v.first().index to v.last().index } }
                                    .collectLatest { range ->
                                        if (range == null) return@collectLatest
                                        val (first, last) = range
                                        if (preloadState[0] >= 0 && first != preloadState[0]) preloadState[1] = if (first > preloadState[0]) 1 else -1
                                        preloadState[0] = first
                                        delay(120)
                                        PdfPagePreloader.run(session, this@ReaderActivity, first, last, preloadState[1], imageAdjustments, ::widthFor)
                                    }
                            }
                            Box(Modifier.fillMaxSize().fastScrollDrag(fastScroll, stylusDrags = tool == "Read", blocked = { tool != "Read" && penState.blocks(it) },
                                take = if (tool == "Read") null else ({ penState.pinched = true; penState.takeFingers() }))) {
                            LazyColumn(Modifier.fillMaxSize().documentPinch(gestures.pinch, { factor -> (pdfLiveZoom * factor).coerceIn(zoomState.smallest, PdfScrollZoom.LARGEST) / pdfLiveZoom },
                                blocked = if (tool == "Read") null else penState::blocks,
                                take = if (tool == "Read") null else ({ penState.pinched = true; penState.takeFingers() }),
                                onPenCalledOff = { penState.displacedDown = true }) { factor, from, to ->
                                // One relayout; the zoom is saved and the pages are rendered sharp at the new size.
                                val next = pdfLiveZoom * factor
                                val limit = (paneWidthPx * next - paneWidthPx) / 2f
                                val centre = paneWidthPx / 2f
                                pdfPanX = ((to.x - centre) - (from.x - centre - pdfPanX) * factor).coerceIn(-limit.coerceAtLeast(0f), limit.coerceAtLeast(0f))
                                listState.zoomAround(factor, from.y, to.y)
                                pdfLiveZoom = next; pdfZoom = next
                            }.then(if (tool == "Read") Modifier else Modifier.penDocumentScroll(listState, penState, fingerDrawing, gestures.slide,
                                onSideways = { dx ->
                                    val limit = (paneWidthPx * (pdfLiveZoom - 1f) / 2f).coerceAtLeast(0f)
                                    pdfPanX = (pdfPanX + dx).coerceIn(-limit, limit)
                                    limit > 0f
                                },
                                onTurn = { forward -> page = order.turn(page, if (forward != pdfRtl) 1 else -1) }
                            )), state = listState, userScrollEnabled = gestures.slide && tool == "Read") {
                                items(session.pageCount) { place ->
                                    val index = order.at(place)
                                    var ratio by remember(session, index) { mutableFloatStateOf(session.knownAspect(index) ?: .707f) }
                                    // With Fit Width the page is trimmed to its content and scaled up to the width: the slot must be as tall as that.
                                    var fitted by remember(session, index, pdfContentFit, pdfFitWidth) { mutableStateOf(if (pdfContentFit && pdfFitWidth && cropRect == null) session.knownContentBounds(index) else null) }
                                    LaunchedEffect(session, index, pdfContentFit, pdfFitWidth) {
                                        ratio = withContext(Dispatchers.IO) { session.aspect(index) }
                                        fitted = if (pdfContentFit && pdfFitWidth && cropRect == null) {
                                            try { withContext(Dispatchers.IO) { session.contentBounds(index) } }
                                            catch (cancelled: CancellationException) { throw cancelled }
                                            catch (error: Exception) { null }
                                        } else null
                                    }
                                    // Every page is drawn at the book's zoom, so a pinch zooms the whole book and the list scrolls through it.
                                    val baseHeight = fitted?.let { box ->
                                        with(density) { fitWidthSlotHeight(paneWidth.toPx(), 24f + pdfMargin * density.density, ratio, box.width(), box.height()).toDp() }
                                    } ?: (paneWidth / ratio)
                                    // A sideways drag on a zoomed page pans every page.
                                    // A thin dashed line marks where one page ends: darker grey on a light page, lighter on a dark one (it lies over the page, so it follows the page theme, not the app theme).
                                    val lastPage = place == session.pageCount - 1
                                    PdfPage(index, Modifier.fillMaxWidth().height(baseHeight * pdfLiveZoom).drawWithContent {
                                        drawContent()
                                        if (!lastPage) drawLine(if (nightPages) androidx.compose.ui.graphics.Color(0xFFB0B0B0).copy(alpha = .45f) else androidx.compose.ui.graphics.Color(0xFF606060).copy(alpha = .5f), androidx.compose.ui.geometry.Offset(0f, size.height - .5.dp.toPx()),
                                            androidx.compose.ui.geometry.Offset(size.width, size.height - .5.dp.toPx()), strokeWidth = 1.dp.toPx(),
                                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                                    }, with(density) { baseHeight.toPx() }) { _, x, _ -> pdfPanX = x }
                                }
                            }
                            // Below the writing bar, which covers the top of the page, and above the status line.
                            val coveredTop = if (drawingToolbar && drawingBarShown) with(density) { topChromeHeight.toDp() } - pageTop else 0.dp
                            FastScrollHandle(fastScroll, listState, Modifier.padding(top = coveredTop.coerceAtLeast(0.dp) + 8.dp, bottom = 40.dp), onDragging = { dragging -> if (dragging) leavePlace(); fastScrolling = dragging })
                            }
                        } else {
                            // The writing bar stays while a pen is in hand, so the page is fitted under it and its first lines can be written on.
                            // A bar that comes and goes (reading, or hidden while writing) lies over the page instead: showing it never moves the text.
                            val underBar = drawingToolbar && drawingBarShown && !gestures.hideBarWhileWriting
                            val room = with(androidx.compose.ui.platform.LocalDensity.current) {
                                val inset = 24f + pdfMargin * density
                                (paneWidth.toPx() - inset).coerceAtLeast(1f) / ((paneHeight - pageTop - ReaderChromeBands.STATUS_DP.dp).toPx() - inset).coerceAtLeast(1f)
                            }
                            SideEffect { byParts.viewAspect = room }
                            PdfPage(page, Modifier.fillMaxSize().padding(top = if (underBar) (PlaceBarHeight + EditorBarHeight + 1.dp - pageTop) else 0.dp,
                                bottom = if (partsOn) ReaderChromeBands.STATUS_DP.dp else 0.dp)) // The end of a part is text, not a margin the line below may cover.
                        }
                        }
                    }
                    publication != null -> AndroidView(factory={ context ->
                        FragmentContainerView(context).apply {
                            id = READER_CONTAINER_ID
                            // The words selected in the book, shown with Folio's own toolbar as in PDFs. Android's floating menu stays empty.
                            suspend fun showSelection() {
                                val selection = navigator?.currentSelection() ?: run { selected = null; return }
                                val view = navigator?.view
                                val location = IntArray(2).also { view?.getLocationInWindow(it) }
                                val rect = selection.rect ?: android.graphics.RectF(0f, (view?.height ?: 0) * .4f, (view?.width ?: 0).toFloat(), (view?.height ?: 0) * .45f)
                                val words = PdfSelection(selection.locator.toJSON().toString(), selection.locator.text.highlight.orEmpty())
                                selectionTextBounds = words.anchor to androidx.compose.ui.geometry.Rect(rect.left + location[0], rect.top + location[1], rect.right + location[0], rect.bottom + location[1])
                                selected = words; chromeVisible = false
                                fun near(mark: ReaderAnnotation) = Locator.fromJSON(JSONObject(mark.anchor))?.let { it.href == selection.locator.href && kotlin.math.abs((it.locations.progression ?: 0.0) - (selection.locator.locations.progression ?: 0.0)) < .02 } == true
                                model.annotations.firstOrNull { it.markStyle == MarkStyle.Cover && it.id !in passage.openCovers && words.text.trim() in it.quote && near(it) }?.let { cover ->
                                    selectionTextBounds = passageOf(cover).anchor to selectionTextBounds!!.second; openMark(cover)
                                }
                            }
                            var showing: kotlinx.coroutines.Job? = null
                            fun follow(wait: Long) { showing?.cancel(); showing = scope.launch { delay(wait); showSelection() } }
                            val callback = object : ActionMode.Callback {
                                override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean { menu.clear(); follow(0); return true }
                                // Called again each time a handle is moved.
                                override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean { menu.clear(); follow(80); return true }
                                // A tap elsewhere ends the selection, and the toolbar with it; it stays while words are still selected.
                                // A passage that has become a mark keeps its toolbar without them.
                                override fun onDestroyActionMode(mode: ActionMode) { if (selected != null && passage.mark(selected, model.annotations) == null) follow(150) }
                                override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
                            }
                            val factory=EpubNavigatorFactory(publication!!).createFragmentFactory(
                                initialLocator=doc?.locator?.takeIf { it.isNotBlank() }?.let { Locator.fromJSON(JSONObject(it)) },
                                initialPreferences=preferences(),configuration=EpubNavigatorFragment.Configuration(decorationTemplates=epubMarkTemplates(),selectionActionModeCallback=callback),
                                listener=object:EpubNavigatorFragment.Listener {
                                    override fun shouldFollowInternalLink(link: Link, context: org.readium.r2.navigator.HyperlinkNavigator.LinkContext?): Boolean { runOnUiThread { leavePlace() }; return true }
                                    override fun onExternalLinkActivated(url: org.readium.r2.shared.util.AbsoluteUrl) {
                                        val uri=android.net.Uri.parse(url.toString())
                                        if(uri.scheme in listOf("https","http","mailto")) try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,uri)) } catch(error:android.content.ActivityNotFoundException){model.error=getString(R.string.reader_error_no_app_link)}
                                    }
                                    override fun onResourceLoadFailed(href: org.readium.r2.shared.util.Url,error: org.readium.r2.shared.util.data.ReadError) { android.util.Log.w("Folio", "Could not load chapter ${href}: ${error.message}"); model.error=getString(R.string.error_reader_chapter) }
                                })
                            val fragment=factory.instantiate(classLoader,EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
                            post {
                                if (isAttachedToWindow && !isFinishing && !supportFragmentManager.isStateSaved) {
                                    supportFragmentManager.beginTransaction().replace(id,fragment,"reader-epub").commitNow()
                                    navigator=fragment
                                }
                            }
                        }
                    // The words start at the top and end above the line with the time and the place (R.dimen.readium_navigator_epub_vertical_padding is in both).
                    },modifier=Modifier.fillMaxSize().padding(bottom = if (showProgress) ReaderChromeBands.STATUS_DP.dp - androidx.compose.ui.res.dimensionResource(R.dimen.readium_navigator_epub_vertical_padding) else 0.dp).clipToBounds().pointerInput(scroll,nav,chromeVisible,gestures) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var handled = false
                            var turnedPage = false
                            while (!handled) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val delta = change.position - down.position
                                val horizontal = kotlin.math.abs(delta.x)
                                val vertical = kotlin.math.abs(delta.y)
                                if (!gestures.slide && (horizontal > 18.dp.toPx() || vertical > 18.dp.toPx())) change.consume()
                                if (gestures.bottom && !change.pressed && down.position.y > size.height - 48.dp.toPx() && delta.y < -48.dp.toPx() && vertical > horizontal) {
                                    chromeVisible = true; change.consume(); handled = true
                                } else if (gestures.slide && !scroll && horizontal >= maxOf(48.dp.toPx(), size.width * .12f) && horizontal > vertical * 1.25f) {
                                    change.consume()
                                    if (delta.x < 0) nav?.goForward(true) else nav?.goBackward(true)
                                    turnedPage = true
                                    handled = true
                                } else if (!change.pressed) {
                                    // Letting go after holding a word is no tap: it would end the selection it just made.
                                    // Nor is a touch that was called off, which arrives already consumed ([HeldTouch.cancel]).
                                    val held = change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                                    val tapped = !turnedPage && !held && !change.isConsumed && horizontal < 18.dp.toPx() && vertical < 18.dp.toPx()
                                    if (tapped && selected == null && !chromeVisible && model.annotations.any { it.kind == AnnotationKind.HIGHLIGHT || it.kind == AnnotationKind.UNDERLINE }) {
                                        // The page itself knows whether there is a mark under the finger, and says so a moment later.
                                        val x = down.position.x; val y = down.position.y; val width = size.width.toFloat(); val height = size.height.toFloat()
                                        passage.tap?.cancel(); passage.tap = scope.launch { delay(220); handlePageTap(x, y, width, height) }
                                    } else if (tapped &&
                                        handlePageTap(down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat())
                                    ) change.consume()
                                    handled = true
                                }
                            }
                        }
                    })
                }
            }
            }
            if (tool == "MarqueeCrop") Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth().zIndex(4f), shadowElevation = 3.dp) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.reader_crop_hint), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.reader_marquee_crop), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { pendingCrop = ""; tool = "Read"; chromeVisible = true }) { Text(stringResource(R.string.reader_cancel)) }
                        TextButton(enabled = pendingCrop.isNotBlank(), onClick = { pdfCrop = pendingCrop; pdfContentFit = false; zoomState.rest(fitWidth = false); pdfFitWidth = false; pendingCrop = ""; tool = "Read"; readerTab = "Progress" }) {
                            InkSymbol(InkIcon.Saved, Modifier.size(24.dp)); Text(stringResource(R.string.reader_apply_crop))
                        }
                    }
                }
            }
            if (voice.open && !chromeVisible) ReadAloudBar(voice, ::openVoiceSettings, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 40.dp).zIndex(3f))
            ReadAloudFollower(voice, page, { page = it }, pdfListHolder, screens.takeUnless { pdfList || pdfSpread || partsOn })
            if (search.open >= 0 && !chromeVisible && panel == null && selected == null) BookSearchBar(search, { panel = "Search" }, (if (search.atFoot) Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp)
                else Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (voice.open) 104.dp else 40.dp)).zIndex(3f))
            SearchFollower(search, page, { page = it }, if (pdfScroll) pdfListHolder else arrayOfNulls(1), byParts.takeIf { partsOn }, cropRect, screens.takeUnless { pdfList || pdfSpread || partsOn })
            if (!chromeVisible && showProgress && selected == null) {
                ReaderStatusLine(
                    position = if (pdf != null) "${order.of(page) + 1}/${pdf!!.pageCount}" + (if (partsOn) byParts.step(pdf!!, page, cropRect)?.let { " (${it.second})" }.orEmpty() else "") else readerPercent(epubProgress),
                    // The chapter title never swaps for a "Saving…" label: that flickered after every stroke.
                    chapter = (activeChapter?.title ?: currentLocator?.title).orEmpty().takeUnless { it == doc?.title }.orEmpty(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            val pageInk = model.annotations.filter { it.kind == AnnotationKind.INK && it.page == page }
            // In continuous scroll the last stroke may be on a neighbour of the current page: Undo takes the newest on screen.
            val undoPages = if (pdfList && pagesOnScreen.isNotEmpty()) pagesOnScreen else listOf(page)
            fun allInk() = model.annotations.filter { it.kind == AnnotationKind.INK }
            fun undoInk() { scope.launch {
                // Undo stays enabled while a stroke is still being saved; it simply waits for the save, so the button never blinks.
                snapshotFlow { model.pendingWrites }.first { it == 0 }
                inkHistory.undo(undoPages, allInk())?.let { model.replace(removed = it.added, added = it.removed) }
            } }
            fun penEraser() { tool = "Eraser"; drawingToolbar = true; chromeVisible = false; drawingBarShown = true }
            var previousTool by remember { mutableStateOf<String?>(null) }
            var currentTool by remember { mutableStateOf(tool) }
            LaunchedEffect(tool) { if (tool != currentTool) { previousTool = currentTool; currentTool = tool } }
            fun redoLastInk() { if (inkHistory.canRedo) scope.launch { snapshotFlow { model.pendingWrites }.first { it == 0 }; inkHistory.redo()?.let { model.replace(it.removed, it.added) } } }
            SideEffect {
                penClick = { action ->
                    if (pdf != null) when (action) {
                        PenClickAction.SwitchEraser -> if (tool == "Pen") penEraser() else startDrawing(brushState.selected)
                        PenClickAction.PreviousTool -> when (previousTool) {
                            "Pen" -> startDrawing(brushState.selected)
                            "Eraser" -> penEraser()
                            "Read" -> stopDrawing()
                            else -> Unit
                        }
                        PenClickAction.Undo -> undoInk()
                        PenClickAction.Redo -> redoLastInk()
                        PenClickAction.PenPicker -> penSettings = true
                        PenClickAction.Lasso, PenClickAction.None -> Unit // the reader has no lasso
                    }
                }
                penAwayKey = { key ->
                    val action = penButtons.awayAction(key)
                    when (action) {
                        PenAwayAction.NextPage -> { turnPage(true); selected = null }
                        PenAwayAction.PreviousPage -> { turnPage(false); selected = null }
                        else -> action.click?.let { penClick(it) }
                    }
                    true
                }
            }
            // The reader top bar: one scrolling row after the back arrow. PDF pens sit in it: one tap picks a pen and
            // starts writing with only this bar on screen, the pen in use is sage, and tapping it again returns to
            // reading. Undo and redo join the row while writing. Phones put the pens and everyday actions first.
            // The bar is made anew when a pen is taken or put down: the tools stay as far along as they were.
            val toolsAt = remember { IntArray(1) }
            val topChrome: @Composable () -> Unit = {
            val drawing = drawingToolbar && pdf != null && (tool == "Pen" || tool == "Eraser")
            ReaderPlaceBar(doc?.title.orEmpty(), if (showBookTabs && !compactReader) ({
                DocumentTabs(openBooks.map { DocumentTab(it.id, it.title, it.format.uppercase()) }, doc?.id,
                    listTitle = stringResource(R.string.reader_open_books), tagPrefix = "reader-book", listButtonTag = "reader-open-books-list", closeTagPrefix = "reader-close-tab", height = PlaceBarHeight,
                    onHideTabs = { showBookTabs = false; settings.edit().putBoolean("showBookTabs", false).apply() },
                    onCloseOthers = {
                        val remaining = listOfNotNull(doc?.id)
                        openTabIds = remaining
                        settings.edit().putString("openBookTabs", org.json.JSONArray(remaining).toString()).apply()
                    },
                    // The tab of the open book opens the others, as a second tap on a tool changes it.
                    onSelect = { id -> if (id == doc?.id) panel = "Books" else switchBook(id) }, onClose = { id ->
                    val remaining = openTabIds - id
                    openTabIds = remaining
                    settings.edit().putString("openBookTabs", org.json.JSONArray(remaining).toString()).apply()
                    if (id == doc?.id) {
                        val next = openBooks.lastOrNull { it.id != id }
                        if (next == null) finish() else switchBook(next.id)
                    }
                })
            }) else null, { finish() }, if (pdf != null && (drawing || !compactReader)) order.of(page) else -1, pdf?.pageCount ?: 0, { page = order.at(it.coerceIn(0, (pdf?.pageCount ?: 1) - 1)) }, { pageDraft = (order.of(page) + 1).toString(); jumpDialog = true },
                onTitle = { panel = "Books" }, marked = if ("Bookmark" in hiddenBarTools) null else bookmark != null, canMark = currentAnchor() != null, onMark = { toggleBookmark() },
                // EPUBs have no ink: their notes entry opens the highlights and notes list.
                onNotes = if (pdf == null) ({ panel = "Annotations" }) else null,
                // A phone has room for one of them: the page while writing, Search while reading.
                onSearch = if (drawing && compactReader) null else ({ if (drawing) stopDrawing(); panel = "Search" }), onMore = { panel = "More" })
            if (doc != null) BoxWithConstraints(Modifier.fillMaxWidth().height(EditorBarHeight).background(FolioColors.Surface)) {
                val roomy = maxWidth >= 1080.dp
                val penCount = if (roomy) MOST_PENS else pensShown(maxWidth - 183.dp)
                Row(Modifier.fillMaxSize().padding(start = 4.dp, end = 4.dp, top = EditorBarTop), verticalAlignment = Alignment.CenterVertically) {
                if (pdf != null) {
                // Always there, so nothing shifts when a pen is picked: marked while reading, it puts the pen down.
                ReaderReadAction(active = !drawing && !laser.on) { laser.on = false; if (drawing) stopDrawing() }
                ReaderBarDivider()
                ReaderBrushButtons(readerSlots, brushState, drawing = tool == "Pen", visible = penCount,
                    onBrush = ::startDrawing, onBrushChange = { brush -> brushState.update(brush); tool = "Pen" }, settings = brushMenu, onSettings = { brushMenu = it })
                }
                // Where the tools don't all fit, a faded edge says that there are more.
                val tools = rememberScrollState(toolsAt[0])
                LaunchedEffect(tools) { snapshotFlow { tools.value }.collect { toolsAt[0] = it } }
                Row(Modifier.weight(1f).horizontalFadeEdges(tools, tools.canScrollBackward || tools.canScrollForward, fade = 24.dp).horizontalScroll(tools), verticalAlignment = Alignment.CenterVertically) {
                    val eraser: @Composable () -> Unit = {
                        if (pdf != null && "Eraser" !in hiddenBarTools) { ReaderBarDivider(); BarEraser(tool == "Eraser", "reader eraser", if (compactReader) 48.dp else BarSlot) { toggleEraser() } }
                    }
                    // After the bookmark. Turning it on puts the pen down: the laser reads, it never marks the book.
                    val laserAction: @Composable () -> Unit = {
                        if (pdf != null && "Laser" !in hiddenBarTools) LaserButton(laser, { tool = "Read"; drawingToolbar = false; drawingPopup = null; drawingBarShown = false; chromeVisible = false; selected = null }) { onClick ->
                            InkRailButton(InkIcon.Laser, stringResource(R.string.tools_laser_short), onClick, laser.on, tag = "reader-laser-pointer")
                        }
                    }
                    // Tablets keep undo and redo in the row all the time (off while reading) so nothing shifts when a pen
                    // is picked; phones are too narrow for that and show them only while writing.
                    val history: @Composable () -> Unit = {
                        if ("History" !in hiddenBarTools && (drawing || !compactReader)) {
                            val historySlot = if (compactReader) 48.dp else HistorySlot
                            ReaderBarDivider()
                            InkToolButton(InkIcon.Undo, stringResource(R.string.reader_undo), { undoInk() }, Modifier.testTag("reader-undo"), enabled = drawing && inkHistory.canUndo(undoPages, allInk()), buttonSize = historySlot, iconSize = BarIcon)
                            InkToolButton(InkIcon.Redo, stringResource(R.string.reader_redo), { redoLastInk() }, Modifier.testTag("reader-redo"), enabled = drawing && inkHistory.canRedo, buttonSize = historySlot, iconSize = BarIcon)
                        }
                    }
                    val gesturesAction: @Composable () -> Unit = { if ("Gestures" !in hiddenBarTools) InkRailButton(InkIcon.Hand, stringResource(R.string.reader_gestures), { panel = "Gestures" }, tag = "reader-gestures") }
                    // The tools in the order set in More → Customize toolbar (drag to reorder); the bookmark keeps its place in the row above.
                    // What is done with the book, for an EPUB too: on its pages a pen cannot write, so its notebook stands beside it.
                    val bookAction: @Composable (String) -> Unit = { id -> if (id !in hiddenBarTools) when (id) {
                        "Notebook" -> InkRailButton(InkIcon.SplitHandwriting, stringResource(R.string.reader_tool_notebook), { if (studyMode) studyMode = false else { chromeVisible = false; openStudyMode() } }, studyMode && splitContent == "Handwritten Notes", tag = "reader-notebook")
                        "Note" -> InkRailButton(InkIcon.Rename, stringResource(R.string.reader_kind_note), { currentAnchor()?.let { editNote(it) } }, tag = "reader-note")
                        "Select" -> InkRailButton(InkIcon.Text, stringResource(R.string.reader_select), { selectText() }, tool == "Select", tag = "reader-select")
                        "Ask" -> InkRailButton(InkIcon.Chat, stringResource(R.string.chat_tool), { chromeVisible = false; panel = null; if (assistant.open) assistant.close() else { web.close(); assistant.show() } }, assistant.open, tag = "reader-ask")
                        "Listen" -> InkRailButton(InkIcon.Listen, stringResource(R.string.reader_tool_listen), { readAloud() }, tag = "reader-listen")
                    } }
                    barToolOrder.filter { (pdf != null || it !in PDF_BAR_TOOLS) && (it != "Ask" || AssistantState.offered) }.forEach { id ->
                        key(id) {
                            when (id) {
                                "Notebook", "Note", "Select", "Listen", "Ask" -> bookAction(id)
                                "Eraser" -> eraser(); "Laser" -> laserAction(); "History" -> history()
                                "Gestures" -> gesturesAction()
                            }
                        }
                    }
                }
                if (drawing && tool == "Pen" && !compactReader) QuickStyle(brushState.selected, other = false, onAll = { brushMenu = true }) { brushState.update(it) }
                if (drawing) InkToolButton(InkIcon.PanelTopClose, stringResource(R.string.reader_hide_bar), { drawingBarShown = false; drawingPopup = null }, Modifier.testTag("reader-hide-bar"), buttonSize = 48.dp, iconSize = BarIcon)
                }
            }
            HorizontalDivider()
            }
            if (barHidden) TopBarTab(Modifier.align(Alignment.TopCenter).zIndex(1f)) { drawingBarShown = true }
            if (pdf != null && ((drawingToolbar && drawingBarShown) || (laser.on && !chromeVisible) || (barHandoff && chromeVisible))) {
                Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().testTag("reader-drawing-bar").onSizeChanged { topChromeHeight = it.height }.background(MaterialTheme.colorScheme.surface).zIndex(1f)) { topChrome() }
            }
            if (drawingToolbar && !chromeVisible && pdf != null && drawingBarShown) {
                drawingPopup?.let { popup ->
                    Surface(Modifier.align(Alignment.TopCenter).padding(top = with(androidx.compose.ui.platform.LocalDensity.current) { topChromeHeight.toDp() } + 8.dp, start = 16.dp, end = 16.dp).widthIn(max = 480.dp).zIndex(2f),
                        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shadowElevation = 3.dp) {
                        Column {
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.reader_eraser), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                InkToolButton(InkIcon.Close, stringResource(R.string.reader_close_eraser_options), { drawingPopup = null }, Modifier.actionTag("Close eraser options"), buttonSize = 48.dp)
                            }
                            HorizontalDivider()
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                EraserKinds(eraserMode, eraserMm, 1f, 20f, onMode = { eraserMode = it; settings.edit().putString("eraserMode", it.name).apply() },
                                    onWidth = { eraserMm = it; settings.edit().putFloat("eraserMm", it).apply() })
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth().clickable { drawingPopup = "Clear" }.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                InkSymbol(InkIcon.Trash, color = MaterialTheme.colorScheme.onSurface); Text(stringResource(R.string.reader_erase_page_ink), Modifier.padding(start = 16.dp))
                            }
                            HorizontalDivider()
                            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                                ToolToggle(stringResource(R.string.tools_auto_deselect_eraser), stringResource(R.string.tools_auto_deselect_eraser_hint), autoReturnToPen) {
                                    autoReturnToPen = it; editorPrefs.edit().putBoolean("autoReturnToPen", it).apply()
                                }
                            }
                            if (popup == "Clear") Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.reader_clear_page_question), Modifier.weight(1f)); TextButton(onClick = { inkHistory.did(pageInk, emptyList()); model.replace(pageInk, emptyList()); drawingPopup = null }) { Text(stringResource(R.string.reader_erase_all)) }
                            }
                        }
                    }
                }
            }
            selected?.let { selection ->
                val overlapping = remember(selection, model.annotations) { if (pdf != null) overlappingPdfMarks(selection, model.annotations) else emptyList() }
                val textBounds = selectionTextBounds?.takeIf { it.first == selection.anchor }?.second
                val density = androidx.compose.ui.platform.LocalDensity.current
                val margin = with(density) { 12.dp.roundToPx() }
                // Wide enough clearance that the selection handles (above the first line, below the last) stay reachable.
                val gap = with(density) { 40.dp.roundToPx() }
                var toolbarDrag by remember { mutableStateOf(androidx.compose.ui.unit.IntOffset.Zero) }
                val toolbarGeometry = remember { object { var base = androidx.compose.ui.unit.IntOffset.Zero; var toolbar = androidx.compose.ui.unit.IntSize.Zero; var window = androidx.compose.ui.unit.IntSize.Zero } }
                val positionProvider = remember(textBounds, margin, gap, toolbarDrag) {
                    object : androidx.compose.ui.window.PopupPositionProvider {
                        override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                            val base = selectionToolbarPosition(textBounds ?: androidx.compose.ui.geometry.Rect.Zero, windowSize, popupContentSize, margin, gap)
                            toolbarGeometry.base = base; toolbarGeometry.toolbar = popupContentSize; toolbarGeometry.window = windowSize
                            return draggedToolbarPosition(base, toolbarDrag, windowSize, popupContentSize, margin)
                        }
                    }
                }
                if (textBounds != null) androidx.compose.ui.window.Popup(popupPositionProvider = positionProvider) { PenReach {
                    Surface(Modifier.width(minOf(readerWidth - 24.dp, if (passage.window == "word") WordPanelWidth else SelectionBarWidth).coerceAtLeast(1.dp)).zIndex(2f),
                        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 6.dp) {
                        val mark = passage.mark(selection, model.annotations)
                        val link = mark?.link?.let(PassageLink::of)
                        fun leave() { selected = null; navigator?.clearSelection() }
                        if (passage.window == "word") { WordBeside(passage, selection, doc?.id.orEmpty(), wordActions, ::leave); return@Surface }
                        fun put(changed: ReaderAnnotation) { passage.work(selection, changed); model.save(changed); navigator?.clearSelection() }
                        // Colours are read again whenever one is chosen.
                        var chosen by remember { mutableIntStateOf(0) }
                        ReaderSelectionToolbar(mark?.markStyle, colorOf = { style -> chosen; if (mark != null && style == mark.markStyle) mark.color else style.color(settings) },
                            onStyle = { style -> put(marked(selection, doc?.id.orEmpty(), mark, style, style.color(settings))) },
                            onColor = { style, value -> style.rememberColor(settings, value); chosen++; put(marked(selection, doc?.id.orEmpty(), mark, style, value)) },
                            canRemove = mark != null || overlapping.isNotEmpty(),
                            onRemove = { if (mark != null) model.remove(mark) else overlapping.forEach(model::remove); leave() },
                            actions = PassageActions(
                                copy = {
                                    getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.reader_clip_passage), selection.text))
                                    leave()
                                },
                                note = { editNote(selection.anchor, selection.text, mark) },
                                translate = { translating = selection.text; AppAnalytics.event("reader_passage", "kind" to "translate") },
                                web = { searchWeb(selection.text) },
                                listen = {
                                    AppAnalytics.event("reader_passage", "kind" to "listen")
                                    val book = publication; val session = pdf
                                    if (session != null) voice.startPassage(SpokenPdf(session), page, selection.text, anchor = selection.anchor)
                                    else if (book != null) Locator.fromJSON(JSONObject(selection.anchor))?.let { voice.startPassage(SpokenEpub(book, it), 0, selection.text, locator = it) }
                                    leave()
                                },
                                search = { search.query = selection.text.take(200); leave(); panel = "Search" },
                                lookUp = { passage.window = "word"; passage.tappedWord = false; AppAnalytics.event("reader_passage", "kind" to "dictionary") },
                                card = { passage.window = "card"; AppAnalytics.event("reader_passage", "kind" to "card") },
                                link = { passage.window = "link" },
                            ),
                            onDrag = { delta ->
                                val next = toolbarDrag + androidx.compose.ui.unit.IntOffset(delta.x.toInt(), delta.y.toInt())
                                toolbarDrag = draggedToolbarPosition(toolbarGeometry.base, next, toolbarGeometry.window, toolbarGeometry.toolbar, margin) - toolbarGeometry.base
                            },
                            onDismiss = { leave() }, note = mark?.note.orEmpty(),
                            linkLabel = link?.let { target -> linkLabel(target, order, { id -> model.documents.firstOrNull { it.id == id && it.deletedAt == 0L }?.title }, { id -> notebookRepository.notebooks.firstOrNull { it.id == id && it.deletedAt == 0L }?.title }) },
                            onOpenLink = { link?.let(::openLink) },
                            onUnlink = { mark?.let { put(marked(selection, it.documentId, it, it.markStyle ?: MarkStyle.Highlight, it.color, link = null)) } },
                        )
                    }
                } }
            }

            if (panel == null && chromeVisible && selected == null) Dialog(
                onDismissRequest = { chromeVisible = false; selected = null },
                // No dim from the first frame on: taken off only once the window exists, it can show for a moment as a dark page.
                properties = DialogProperties(usePlatformDefaultWidth = false, scrimAlpha = 0f),
            ) {
                val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
                SideEffect {
                    dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    // No zoom/fade on this window: the top bar also exists in the main window while writing, and the two
                    // copies would show through each other as a flicker.
                    dialogWindow?.setWindowAnimations(0)
                    // The session bar stays reachable: the controls cover the book, not the clock above it.
                    dialogWindow?.setGravity(android.view.Gravity.BOTTOM)
                    dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
                }
                // This window has key focus while the controls show (Read mode), so pen buttons and page keys arrive here,
                // not at the activity.
                DisposableEffect(dialogWindow) {
                    val original = dialogWindow?.callback
                    if (original != null) dialogWindow.callback = object : android.view.Window.Callback by original {
                        override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
                            handlePenAwayKey(event, penAwayKey.takeIf { pdf != null }) || original.dispatchKeyEvent(event)
                    }
                    onDispose { if (original != null) dialogWindow.callback = original }
                }
                val flingScope = rememberCoroutineScope()
                val controlsView = androidx.compose.ui.platform.LocalView.current
                var controlsRoot by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                Box(
                    Modifier.fillMaxSize().layout { measurable, constraints ->
                        val room = (constraints.maxHeight - sessionBarHeight).coerceAtLeast(0)
                        val placeable = measurable.measure(constraints.copy(minHeight = room, maxHeight = room))
                        layout(placeable.width, room) { placeable.place(0, 0) }
                    }.semantics { testTagsAsResourceId = true }.onGloballyPositioned { controlsRoot = it }.background(Color.Transparent).pointerInput(chromeVisible, panel, readerTab) {
                        if (chromeVisible) awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var finished = false
                            // This window covers the page, so a drag along a continuously scrolling book is handed to its list here:
                            // without it the book stood still, in Read mode, for as long as the controls showed (issue #13).
                            val list = if (pdf != null && pdfList && tool == "Read" && gestures.slide) pdfListHolder[0] else null
                            val inPage = down.position.y >= topChromeHeight && down.position.y <= size.height - bottomChromeHeight && selected == null && readerTab != "Contents"
                            val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
                            var scrolling = false
                            // The handle lives in the window below: a touch on it, or at the edge that brings it up, is worked out in screen coordinates.
                            val handle = if (pdf != null && pdfList && tool == "Read") pdfHandleHolder[0] else null
                            val here = controlsRoot?.takeIf { it.isAttached }?.onScreen(controlsView)
                            if (handle != null && here != null && down.type == androidx.compose.ui.input.pointer.PointerType.Touch) {
                                val screenDown = here + down.position
                                val host = handle.view
                                val container = handle.container?.takeIf { it.isAttached }
                                if (host != null && container != null && screenDown.x >= container.onScreen(host).x + container.size.width - FastScrollMetrics.edgeStrip.toPx()) handle.reveal()
                                val thumb = handle.thumb?.takeIf { it.isAttached }
                                val track = handle.track?.takeIf { it.isAttached }
                                if (host != null && thumb != null && track != null) {
                                    val onThumb = screenDown - thumb.onScreen(host)
                                    if (onThumb.x in 0f..thumb.size.width.toFloat() && onThumb.y in 0f..thumb.size.height.toFloat()) {
                                        dragThumb(handle, down, onThumb, { position -> (here + position).y - track.onScreen(host).y }, { false }, { false }) { it.consume() }
                                        return@awaitEachGesture
                                    }
                                }
                            }
                            // A finger held still on the words selects them, as it does without the bars.
                            val hold = if (here != null && inPage && (pdf == null || gestures.clickLongPress)) HeldTouch(window).also { it.down(down, here + down.position) } else null
                            var still = hold != null
                            try { while (!finished) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val held = still && change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                                if (hold != null && here != null && held) {
                                    if (change.pressed) hold.move(change, here + change.position) else { hold.up(change, here + change.position); finished = true }
                                    change.consume()
                                    continue
                                }
                                if (still && (event.changes.size > 1 || (change.position - down.position).getDistance() > viewConfiguration.touchSlop)) { still = false; hold?.cancel() }
                                if (list != null && inPage && change.pressed && event.changes.size == 1) {
                                    velocity.addPosition(change.uptimeMillis, change.position)
                                    val travel = change.position - down.position
                                    if (!scrolling && kotlin.math.abs(travel.y) > viewConfiguration.touchSlop && kotlin.math.abs(travel.y) > kotlin.math.abs(travel.x)) scrolling = true
                                    if (scrolling) { list.dispatchRawDelta(-(change.position.y - change.previousPosition.y)); change.consume() }
                                }
                                if (list != null && scrolling && !change.pressed) {
                                    val speed = velocity.calculateVelocity().y
                                    flingScope.launch { list.scroll { var last = 0f; androidx.compose.animation.core.AnimationState(0f, -speed).animateDecay(androidx.compose.animation.core.exponentialDecay<Float>()) { scrollBy(value - last); last = value } } }
                                    change.consume(); break
                                }
                                if (!change.pressed) {
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    val onPopup = selected != null && selectionBounds?.contains(down.position) == true
                                    val onPage = !onPopup && readerTab != "Contents" && down.position.y >= topChromeHeight && down.position.y <= size.height - bottomChromeHeight
                                    if (gestures.slide && onPage && kotlin.math.abs(dx) > maxOf(48.dp.toPx(), size.width * .12f) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.25f) {
                                        if (pdf != null) turnPage((dx < 0f) != pdfRtl)
                                        else if (dx < 0f) nav?.goForward(true) else nav?.goBackward(true)
                                        change.consume()
                                    } else if (onPage && kotlin.math.abs(dx) < 18.dp.toPx() && kotlin.math.abs(dy) < 18.dp.toPx()) {
                                        chromeVisible = false
                                        change.consume()
                                    }
                                    finished = true
                                }
                            } } finally { hold?.cancel() }
                        }
                    },
                ) {
            if (chromeVisible) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().onSizeChanged { topChromeHeight = it.height }.background(MaterialTheme.colorScheme.surface).zIndex(1f)) { PenReach { Column {
            topChrome()
            if (tool == "Select" && pdf != null && selected == null) Text(stringResource(R.string.reader_hint_select),Modifier.padding(horizontal=16.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
            if (chromeVisible && tool == "Pen" && !drawingToolbar && pdf != null) Text(stringResource(R.string.reader_hint_pen),Modifier.padding(horizontal=16.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
            if (chromeVisible && pdf != null && picturePage == page) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("reader-page-is-picture"), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.reader_page_is_picture), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { if (!recognizing) { picturePage = -1; recognizeScannedPage() } }) { Text(stringResource(R.string.reader_recognize)) }
                TextButton(onClick = { picturePage = -1 }) { Text(stringResource(R.string.reader_dismiss)) }
            }
            if (chromeVisible) readerNotice?.let { notice -> Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) { Text(notice,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall);TextButton(onClick={readerNotice=null}){Text(stringResource(R.string.reader_dismiss))} } }
            } } }
            if (chromeVisible && selected == null && readerTab != "Contents") Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = paneHeight * .65f).onSizeChanged { bottomChromeHeight = it.height }.zIndex(1f)) {
            if (readerTab in ReaderPanels) Box(Modifier.weight(1f, fill = false).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // Beside the card is the page: a tap there puts the card away.
            Spacer(Modifier.matchParentSize().clickable(interactionSource = null, indication = null) { readerTab = "Progress" })
            PenReach { ReaderDisplayCard(readerTab, { readerTab = it }, { readerTab = "Progress" }, Modifier.padding(12.dp)) {
            when (readerTab) {
                "Format" -> {
                    if (pdf != null) {
                        ReaderFormatRow(stringResource(R.string.reader_page_display)) {
                            ReaderAction(InkIcon.Paper, stringResource(R.string.reader_single_page), Modifier.width(ReaderFormatCell), active = !pdfScroll && !pdfSpread, tag = "Single-page") { pdfScroll = false; pdfSpread = false }
                            ReaderAction(InkIcon.ReaderScroll, stringResource(R.string.reader_scrolling_view), Modifier.width(ReaderFormatCell), active = pdfScroll, tag = "Scrolling View") { pdfScroll = true; pdfSpread = false; pdfLiveZoom = pdfZoom }
                            ReaderAction(InkIcon.ReaderLtr, stringResource(R.string.reader_ltr), Modifier.width(ReaderFormatCell), active = pdfSpread && !pdfRtl, tag = "LTR") { pdfRtl = false; pdfSpread = true; pdfScroll = false; pdfZoom = 1f }
                            ReaderAction(InkIcon.ReaderRtl, stringResource(R.string.reader_rtl), Modifier.width(ReaderFormatCell), active = pdfSpread && pdfRtl, tag = "RTL") { pdfRtl = true; pdfSpread = true; pdfScroll = false; pdfZoom = 1f }
                            if (pdfSpread) ReaderAction(InkIcon.ReaderBookCover, stringResource(R.string.reader_cover_alone), Modifier.width(ReaderFormatCell), active = pdfCover, tag = "Cover alone") {
                                pdfCover = !pdfCover; settings.edit().putBoolean("cover.${doc?.id}", pdfCover).apply()
                            }
                        }
                        ReaderPartsRow(byParts.parts.takeIf { !pdfScroll && !pdfSpread }, { byParts.use(null) }, { partsDialog = it })
                        ReaderFormatRow(stringResource(R.string.reader_zoom)) {
                            ReaderAction(InkIcon.ZoomIn, stringResource(R.string.reader_zoom_in), Modifier.width(ReaderFormatCell), tag = "Zoom In") { pdfZoom = (pdfZoom + .25f).coerceAtMost(4f) }
                            ReaderAction(InkIcon.ZoomOut, stringResource(R.string.reader_zoom_out), Modifier.width(ReaderFormatCell), tag = "Zoom Out") { pdfZoom = (pdfZoom - .25f).coerceAtLeast(zoomState.smallest) }
                            ReaderAction(InkIcon.MarqueeZoom, stringResource(R.string.reader_marquee_zoom), Modifier.width(ReaderFormatCell), tag = "Marquee Zoom") { tool = "MarqueeZoom"; chromeVisible = false; readerNotice = getString(R.string.reader_marquee_zoom_hint) }
                            if (pdfZoom != zoomState.resting(pdfContentFit && pdfFitWidth)) ReaderAction(InkIcon.Rotate, stringResource(R.string.reader_reset_zoom), Modifier.width(ReaderFormatCell), tag = "Reset Zoom") { pdfZoom = zoomState.resting(pdfContentFit && pdfFitWidth) }
                        }
                        ReaderFormatRow(stringResource(R.string.reader_crop)) {
                            if (cropRect == null) {
                                ReaderAction(InkIcon.Expand, stringResource(R.string.reader_fit_screen), Modifier.width(ReaderFormatCell), active = pdfContentFit && !pdfFitWidth, tag = "Fit Screen") { pdfContentFit = true; pdfFitWidth = false; zoomState.rest(fitWidth = false) }
                                ReaderAction(InkIcon.FitWidth, stringResource(R.string.reader_fit_width), Modifier.width(ReaderFormatCell), active = pdfContentFit && pdfFitWidth, tag = "Fit Width") { pdfContentFit = true; pdfFitWidth = true; zoomState.rest(fitWidth = true) }
                            }
                            ReaderAction(InkIcon.Crop, stringResource(R.string.reader_marquee_crop), Modifier.width(ReaderFormatCell), tag = "Marquee Crop") { pendingCrop = ""; tool = "MarqueeCrop"; pdfScroll = false; chromeVisible = false }
                            ReaderAction(InkIcon.Rotate, stringResource(R.string.reader_reset), Modifier.width(ReaderFormatCell), tag = "Reset") { pdfCrop = ""; pdfContentFit = false; pdfFitWidth = false; zoomState.rest(fitWidth = false); pdfMargin = 0f }
                        }
                        ReaderSettingRow(stringResource(R.string.reader_margin), pdfMargin, 0f..16f) { pdfMargin = it.roundToInt().toFloat() }
                        ReaderSettingRow(stringResource(R.string.reader_text_enhancement), pdfEnhancement, 0f..17f) { pdfEnhancement = it.roundToInt().toFloat() }
                    } else {
                        ReaderSettingRow(stringResource(R.string.reader_text_size), (fontScale * 100).toFloat(), 70f..200f) { fontScale = it / 100.0; applyPreferences() }
                        ReaderSettingRow(stringResource(R.string.reader_line_spacing), (lineHeight * 100).toFloat(), 120f..220f) { lineHeight = it / 100.0; applyPreferences() }
                        ReaderSettingRow(stringResource(R.string.reader_margin), (epubMargins * 100).toFloat(), 0f..200f) { epubMargins = it / 100.0; applyPreferences() }
                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.reader_continuous_scrolling), Modifier.weight(1f)); Switch(scroll, { scroll = it; applyPreferences() }) }
                    }
                }
                "Contrast" -> {
                    // A PDF's page has its own choice, which may follow the app; an EPUB's is the book's page colour.
                    if (pdf == null) ReaderThemeRow(themeName) { themeName = it; applyPreferences() }
                    else {
                        ReaderThemeRow(if (nightPages) "Dark" else if (pdfNight == "sepia") "Sepia" else "Light") { pdfNight = when (it) { "Dark" -> "on"; "Sepia" -> "sepia"; else -> "off" } }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            val follow = stringResource(R.string.reader_page_theme_auto)
                            Text(follow, Modifier.weight(1f), fontSize = 14.sp)
                            Switch(pdfNight == "auto", { pdfNight = if (it) "auto" else if (nightPages) "on" else "off" }, modifier = Modifier.testTag("reader-page-theme-auto").semantics { contentDescription = follow })
                        }
                        ReaderContrastRow(stringResource(R.string.reader_embolden), pdfEmbolden, 5, "bold", tag = "Embolden") { pdfEmbolden = it }
                        ReaderContrastRow(stringResource(R.string.reader_sharpen), pdfSharpen, 5, "sharpen", tag = "Sharpen Img") { pdfSharpen = it }
                        ReaderContrastRow(stringResource(R.string.reader_watermark_bleaching), pdfBleach, 100, "bleach", tag = "Watermark Bleaching") { pdfBleach = it }
                        ReaderContrastRow(stringResource(R.string.reader_dark_color_enhancement), pdfDarken, 100, "dark", tag = "Dark Color Enhancement") { pdfDarken = it }
                        ReaderBrightnessRow(stringResource(R.string.reader_brightness), pdfBrightness) { pdfBrightness = it }
                        if (nightPages) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                            val keepImages = stringResource(R.string.reader_keep_image_colours)
                            Text(keepImages, Modifier.weight(1f), fontSize = 14.sp)
                            Switch(pdfNightImages, { pdfNightImages = it }, modifier = Modifier.testTag("reader-keep-image-colours").semantics { contentDescription = keepImages })
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                            val smoothing = stringResource(R.string.reader_image_smoothing)
                            Text(smoothing, Modifier.weight(1f), fontSize = 14.sp)
                            Switch(pdfSmoothing, { pdfSmoothing = it }, modifier = Modifier.testTag("reader-image-smoothing").semantics { contentDescription = smoothing })
                        }
                        TextButton(onClick = {
                            pdfEmbolden = 0; pdfSharpen = 0; pdfBleach = 0; pdfDarken = 0; pdfSmoothing = true; pdfNight = "auto"; pdfNightImages = true
                            pdfContrast = 1f; pdfBrightness = 0f; pdfEnhancement = 0f
                        }, Modifier.align(Alignment.End).padding(end = 16.dp).testTag("reader-reset-contrast")) { Text(stringResource(R.string.reader_reset)) }
                    }
                }
                "Split View" -> {
                    // Wider columns than the other tab's: the names are longer, and four fill the card.
                    FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                        ReaderAction(InkIcon.SplitCurrent, stringResource(R.string.reader_split_current_doc), Modifier.width(120.dp), active = studyMode && splitContent == "Current Doc", enabled = doc != null && !engineLoading, tag = "Current Doc") {
                            splitContent = "Current Doc"; splitDocumentId = doc?.id; splitStartPage = page; studyMode = true; chromeVisible = false
                        }
                        ReaderAction(InkIcon.SplitAnother, stringResource(R.string.reader_split_another_doc), Modifier.width(120.dp), active = studyMode && splitContent == "Another Doc", tag = "Another Doc") { panel = "Split document" }
                        ReaderAction(InkIcon.SplitHandwriting, stringResource(R.string.reader_split_handwritten_notes), Modifier.width(120.dp), active = studyMode && splitContent == "Handwritten Notes", enabled = !engineLoading, tag = "Handwritten Notes") { chromeVisible = false; openStudyMode() }
                        ReaderAction(InkIcon.SplitText, stringResource(R.string.reader_split_text_notes), Modifier.width(120.dp), active = studyMode && splitContent == "Text Notes", enabled = doc != null, tag = "Text Notes") { splitContent = "Text Notes"; studyMode = true; chromeVisible = false }
                    }
                    ReaderFormatRow(stringResource(R.string.reader_split_style)) {
                        ReaderAction(InkIcon.SplitHorizontal, stringResource(R.string.reader_horizontal), Modifier.width(120.dp), active = splitHorizontal, tag = "Horizontal") { splitHorizontal = true }
                        ReaderAction(InkIcon.SplitVertical, stringResource(R.string.reader_vertical), Modifier.width(120.dp), active = !splitHorizontal, tag = "Vertical") { splitHorizontal = false }
                    }
                    ReaderFormatRow(stringResource(R.string.reader_landscape_orientation)) {
                        listOf(Triple("Auto", R.string.reader_landscape_auto, 0), Triple("Landscape left", R.string.reader_landscape_left, 1),
                            Triple("Landscape right", R.string.reader_landscape_right, 2)).forEach { (tag, label, value) ->
                            ReaderAction(if (value == 2) InkIcon.LandscapeRight else InkIcon.LandscapeLeft, stringResource(label), Modifier.width(120.dp), active = landscapeDirection == value, enabled = value == 0 || supportsLandscapeLock(), tag = tag) {
                                landscapeDirection = value
                                settings.edit().putInt("readerLandscape", value).apply()
                                requestedOrientation = readerOrientation(value)
                            }
                        }
                    }
                    if (!supportsLandscapeLock()) Text(stringResource(R.string.reader_landscape_hint),
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                    if (studyMode) TextButton(onClick = { studyMode = false }, Modifier.align(Alignment.End).padding(end = 16.dp)) { Text(stringResource(R.string.reader_close_split_view)) }
                }
            }
            } }
            }
            if (voice.open) ReadAloudBar(voice, ::openVoiceSettings, Modifier.align(Alignment.CenterHorizontally).padding(12.dp))
            if (search.open >= 0) BookSearchBar(search, { panel = "Search" }, Modifier.align(Alignment.CenterHorizontally).padding(12.dp))
            val trail = model.places.trail(doc?.id)
            ReaderWay(placeLabel(trail.back.lastOrNull()), placeLabel(trail.ahead.lastOrNull()), pdf != null, ::walkPlaces)
            HorizontalDivider(color = ChromeLine)
            Box(Modifier.background(MaterialTheme.colorScheme.surface)) {
                ReaderFootBar((activeChapter?.title ?: currentLocator?.title).orEmpty(), { contentsTab = "TOC"; readerTab = "Contents" }, readerTab, if (pdf != null) scrubPage.roundToInt().toFloat() else 0f, pdf?.pageCount ?: 0, if (pdf == null) (if (epubScrubbing) epubScrub else epubProgress.toFloat()) else null,
                    // While the slider is dragged the number follows the finger; the page itself changes when it is let go.
                    onScrub = { scrubPage = it }, onScrubbed = { goToPage(order.at(scrubPage.roundToInt())) },
                    onStep = { by ->
                        selected = null
                        if (pdf != null) page = if (pdfSpread) order.at(Spreads(pdf!!.pageCount, pdfCover).turn(order.of(page), by > 0)) else order.turn(page, by) else if (by > 0) nav?.goForward(true) else nav?.goBackward(true)
                    },
                    canStep = pdf != null || nav != null, onJump = { pageDraft = (order.of(page) + 1).toString(); jumpDialog = true },
                    onContents = { readerTab = "Contents" }, onDisplay = { readerTab = if (readerTab in ReaderPanels) "Progress" else "Format" },
                    onProgress = if (epubPositions.size > 1 && nav != null) { value -> epubScrubbing = true; epubScrub = value } else null,
                    onProgressed = {
                        epubScrubbing = false
                        epubPositions.takeIf { it.isNotEmpty() }?.let { it[(epubScrub.coerceIn(0f, 1f) * (it.size - 1)).roundToInt()] }?.let { selected = null; leavePlace(); nav?.go(it, true) }
                    })
            }
            }
            if (chromeVisible && selected == null && readerTab == "Contents") {
                val closeContents = stringResource(R.string.reader_close_contents)
                renamingBookmark?.let { id ->
                    val mark = model.annotations.firstOrNull { it.id == id }
                    if (mark == null) renamingBookmark = null else AlertDialog(onDismissRequest = { renamingBookmark = null },
                        title = { Text(stringResource(R.string.reader_rename_bookmark)) },
                        text = { OutlinedTextField(bookmarkTitleDraft, { bookmarkTitleDraft = it.take(200) }, Modifier.fillMaxWidth().testTag("reader-bookmark-title"), singleLine = false, maxLines = 4,
                            supportingText = { Text(stringResource(R.string.reader_rename_bookmark_hint)) }) },
                        confirmButton = { TextButton(onClick = { model.save(mark.copy(quote = bookmarkTitleDraft.trim(), updatedAt = System.currentTimeMillis())); renamingBookmark = null }) { Text(stringResource(R.string.reader_save)) } },
                        dismissButton = { TextButton(onClick = { renamingBookmark = null }) { Text(stringResource(R.string.reader_cancel)) } })
                }
                deletingInkPage?.let { inkPage ->
                    AlertDialog(onDismissRequest = { deletingInkPage = null }, text = { Text(stringResource(R.string.reader_delete_page_ink)) },
                        confirmButton = { TextButton(onClick = { model.annotations.filter { it.kind == AnnotationKind.INK && it.page == inkPage }.forEach(model::remove); deletingInkPage = null }) { Text(stringResource(R.string.reader_delete)) } },
                        dismissButton = { TextButton(onClick = { deletingInkPage = null }) { Text(stringResource(R.string.reader_cancel)) } })
                }
                Box(Modifier.fillMaxSize().zIndex(2f).clickable { readerTab = "Progress"; chromeVisible = false }
                    .semantics { contentDescription = closeContents }.testTag("reader-contents-backdrop"))
                Surface(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(if (contentsFull) 1f else if (readerWidth >= 600.dp) .68f else .9f).zIndex(3f), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Column {
                        Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.reader_contents), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if (contentsTab == "TOC" && outline.any { it.children.isNotEmpty() }) {
                                val parents = contentsParentIds(outline)
                                val allOpen = parents.isNotEmpty() && expandedContents.containsAll(parents)
                                val label = stringResource(if (allOpen) R.string.reader_contents_collapse_all else R.string.reader_contents_expand_all)
                                IconButton(onClick = { expandedContents = ArrayList(if (allOpen) emptyList() else parents) }, Modifier.testTag("reader-contents-toggle-all").semantics { contentDescription = label }) {
                                    Icon(if (allOpen) Lucide.ChevronsDownUp else Lucide.ChevronsUpDown, null, Modifier.size(22.dp))
                                }
                            }
                            val orderLabel = stringResource(if (contentsReverse) R.string.reader_contents_order_last else R.string.reader_contents_order_first)
                            IconButton(onClick = { contentsReverse = !contentsReverse }, Modifier.testTag("reader-contents-order").semantics { contentDescription = orderLabel }) {
                                Icon(Lucide.ArrowUpDown, null, Modifier.size(22.dp), tint = if (contentsReverse) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                            }
                            val sizeLabel = stringResource(if (contentsFull) R.string.reader_contents_side_panel else R.string.reader_contents_full_width)
                            IconButton(onClick = { contentsFull = !contentsFull }, Modifier.testTag("reader-contents-full").semantics { contentDescription = sizeLabel }) {
                                Icon(if (contentsFull) Lucide.Minimize2 else Lucide.Maximize2, null, Modifier.size(22.dp))
                            }
                            InkToolButton(InkIcon.Close, closeContents, { readerTab = "Progress" }, Modifier.actionTag("Close contents"), buttonSize = 48.dp, tint = MaterialTheme.colorScheme.onSurface)
                        }
                        HorizontalDivider()
                        OutlinedTextField(contentsQuery, { contentsQuery = it.take(100) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("reader-contents-filter"), singleLine = true,
                            placeholder = { Text(stringResource(R.string.reader_contents_filter)) }, leadingIcon = { Icon(Lucide.Search, null, Modifier.size(20.dp)) },
                            trailingIcon = if (contentsQuery.isNotEmpty()) ({ IconButton(onClick = { contentsQuery = "" }) { Icon(Lucide.X, stringResource(R.string.search_clear), Modifier.size(20.dp)) } }) else null)
                        if (contentsTab == "Annotations") Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("All" to R.string.reader_filter_all, "Highlight" to R.string.reader_highlight, "Underline" to R.string.reader_underline, "Note" to R.string.reader_filter_notes).forEach { (id, text) ->
                                FilterChip(annotationFilter == id, { annotationFilter = id }, { Text(stringResource(text)) }, Modifier.testTag("reader-annotation-filter-$id"))
                            }
                        } }
                        HorizontalDivider()
                        val inkSearch = contentsTab == "Handwriting" && contentsQuery.isNotBlank() && pdf != null && doc != null
                        LaunchedEffect(inkSearch, model.annotations, doc?.id) {
                            val session = pdf; val book = doc
                            if (!inkSearch || session == null || book == null) return@LaunchedEffect
                            readingInk = true; inkReadFailed = false
                            val language = HandwritingRecognizer.language(this@ReaderActivity)
                            try {
                                ReaderInkText(this@ReaderActivity, book.id).update(session, model.annotations, language, { HandwritingRecognizer.recognizeLines(it, language).firstOrNull().orEmpty() }) { inkWords = it }
                            } catch (error: kotlinx.coroutines.CancellationException) { throw error
                            } catch (error: Throwable) { inkReadFailed = true
                            } finally { readingInk = false }
                        }
                        // Grouped once per change of the ink, not on every frame of the grid's scroll.
                        val inkPages = remember(order, model.annotations, inkWords, contentsTab, contentsQuery, contentsReverse, columnsForInk(contentsFull, readerWidth)) {
                            if (contentsTab != "Handwriting") emptyList() else {
                                val q = contentsQuery.trim()
                                model.annotations.filter { it.kind == AnnotationKind.INK && (q.isEmpty() || inkWords[it.page]?.contains(q, ignoreCase = true) == true) }
                                    .groupBy { it.page }.toList().sortedBy { order.of(it.first) }.let { if (contentsReverse) it.asReversed() else it }
                                    .chunked(columnsForInk(contentsFull, readerWidth))
                            }
                        }
                        val pagesOf = pdf.takeIf { contentsTab == "Pages" }
                        // Over the whole width the panel hides the page, so picking one shows it.
                        if (pagesOf != null) PagesGrid(pagesOf, page, model.annotations, contentsQuery, contentsReverse, Modifier.weight(1f), { pagesOf.order = it; model.reorder(it) }) { goToPage(it); if (contentsFull) { readerTab = "Progress"; chromeVisible = false } }
                        else LazyColumn(Modifier.weight(1f)) {
                            if (contentsTab == "TOC" || contentsTab == "Pages") {
                                if (outline.isNotEmpty()) {
                                    val query = contentsQuery.trim()
                                    val ordered = if (contentsReverse) reversedContents(outline) else outline
                                    val rows = if (query.isEmpty()) visibleReaderContents(ordered, expandedContents.toSet())
                                        else flattenContents(ordered).filter { it.title.contains(query, ignoreCase = true) }.map { com.allient.folio.reader.ReaderContentsRow(it, 0) }
                                    if (rows.isEmpty()) item { Text(stringResource(R.string.reader_no_matches), Modifier.padding(24.dp), fontSize = 14.sp) }
                                    items(rows, key = { it.entry.id }) { row ->
                                        val entry = row.entry
                                        val active = activeChapter?.id == entry.id
                                        val toggleLabel = stringResource(if (entry.id in expandedContents) R.string.reader_collapse_chapter else R.string.reader_expand_chapter, entry.title)
                                        Row(Modifier.fillMaxWidth().background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                            .padding(start = (12 + row.depth.coerceAtMost(6) * 16).dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (entry.children.isNotEmpty() && query.isEmpty()) IconButton(onClick = {
                                                expandedContents = ArrayList(if (entry.id in expandedContents) expandedContents - entry.id else expandedContents + entry.id)
                                            }, modifier = Modifier.testTag("reader-toc-toggle-${entry.id}").semantics { contentDescription = toggleLabel }) {
                                                Icon(if (entry.id in expandedContents) Lucide.ChevronDown else Lucide.ChevronRight, null, Modifier.size(24.dp))
                                            } else Spacer(Modifier.width(12.dp))
                                            Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable {
                                                if (pdf != null && entry.pageIndex != null) { goToPage(requireNotNull(entry.pageIndex)) }
                                                else if (pdf == null) epubContents.second[entry.id]?.let { leavePlace(); nav?.go(it) }
                                                else expandedContents = ArrayList(if (entry.id in expandedContents) expandedContents - entry.id else expandedContents + entry.id)
                                            }.padding(vertical = 12.dp).testTag("reader-toc-${entry.id}"), verticalAlignment = Alignment.CenterVertically) {
                                                Text(entry.title, Modifier.weight(1f), fontWeight = if (active || entry.children.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                                entry.pageIndex?.let { Text("${order.of(it) + 1}", Modifier.padding(start = 12.dp), fontSize = 12.sp) }
                                            }
                                        }
                                        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                                    }
                                } else if (pdf != null) {
                                    item { Text(stringResource(R.string.reader_no_outline), Modifier.padding(20.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    val numbers = (0 until pdf!!.pageCount).let { if (contentsReverse) it.reversed() else it.toList() }.filter { contentsQuery.isBlank() || (it + 1).toString().contains(contentsQuery.trim()) }
                                    items(numbers) { place ->
                                        val index = order.at(place)
                                        Row(Modifier.fillMaxWidth().clickable { page = index }.padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(stringResource(R.string.reader_page_number, place + 1), Modifier.weight(1f), fontWeight = if (page == index) FontWeight.SemiBold else FontWeight.Normal)
                                            Text("${place + 1}", fontSize = 13.sp)
                                        }; HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                                    }
                                } else item { Text(stringResource(R.string.reader_no_toc), Modifier.padding(20.dp)) }
                            } else {
                                val query = contentsQuery.trim()
                                val marks = model.annotations.filter { when (contentsTab) { "Bookmarks" -> it.kind == AnnotationKind.BOOKMARK; "Handwriting" -> it.kind == AnnotationKind.INK; else -> it.kind != AnnotationKind.BOOKMARK && it.kind != AnnotationKind.INK } }
                                    .filter { contentsTab != "Annotations" || annotationFilter == "All" || it.kind.name.equals(annotationFilter, ignoreCase = true) }
                                    .filter { contentsTab == "Handwriting" || query.isEmpty() || it.note.contains(query, true) || it.quote.contains(query, true) ||
                                        (contentsTab == "Bookmarks" && pdf != null && it.page >= 0 && currentReaderChapter(outline, it.page)?.title?.contains(query, true) == true) ||
                                        (it.page >= 0 && (order.of(it.page) + 1).toString().contains(query)) }
                                    .let { list -> (if (pdf != null) list.sortedWith(compareBy({ order.of(it.page) }, { it.createdAt })) else list).let { if (contentsReverse) it.asReversed() else it } }
                                if (contentsTab == "Handwriting" && readingInk) item { Text(stringResource(R.string.reader_reading_handwriting), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                if (contentsTab == "Handwriting" && inkReadFailed) item { Text(stringResource(R.string.reader_reading_handwriting_failed), Modifier.padding(20.dp), fontSize = 13.sp) }
                                else if (contentsTab == "Handwriting" && query.isNotEmpty() && inkPages.isEmpty() && !readingInk) item { Text(stringResource(R.string.reader_no_matches), Modifier.padding(24.dp), fontSize = 14.sp) }
                                if (marks.isEmpty() && query.isNotEmpty() && contentsTab != "Handwriting") item { Text(stringResource(R.string.reader_no_matches), Modifier.padding(24.dp), fontSize = 14.sp) }
                                else if (marks.isEmpty()) item { Text(stringResource(when (contentsTab) { "Bookmarks" -> R.string.reader_empty_bookmarks; "Handwriting" -> R.string.reader_empty_handwriting; else -> R.string.reader_empty_annotations }), Modifier.padding(24.dp), fontSize = 14.sp) }
                                if (contentsTab == "Handwriting") {
                                    // One row per page with ink, with a small picture of the page; the list is lazy, so a book with ink on hundreds of pages renders only what is on screen.
                                    val session = pdf
                                    if (session != null) {
                                        val columns = columnsForInk(contentsFull, readerWidth)
                                        items(inkPages, key = { row -> row.first().first }) { row ->
                                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                row.forEach { (inkPage, strokes) ->
                                                    PageCell(session, inkPage, strokes.map { it.anchor }, strokes.map { it.color }, page == inkPage, Modifier.weight(1f), "reader-handwriting-page-$inkPage", { goToPage(inkPage) }, { deletingInkPage = inkPage })
                                                }
                                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                            }
                                        }
                                    }
                                } else items(marks, key = { it.id }) { mark ->
                                    if (mark.kind == AnnotationKind.BOOKMARK) {
                                        val session = pdf
                                        val index = if (session != null) JSONObject(mark.anchor).optInt("page") else null
                                        val number = index?.let { stringResource(R.string.reader_page_number, order.of(it) + 1) }
                                        // Pdfium waits its turn behind rendering, so the page's words are read off the main thread.
                                        val preview by produceState<String?>(null, session, index) {
                                            if (session != null && index != null) value = withContext(Dispatchers.IO) { runCatching { bookmarkPreview(session.pageText(index)) }.getOrNull() }
                                        }
                                        val chapterTitle = if (session != null && index != null) currentReaderChapter(outline, index)?.title else null
                                        val defaultTitle = if (session != null) chapterTitle ?: preview ?: number.orEmpty()
                                            else mark.note.ifBlank { stringResource(R.string.reader_saved_location) }
                                        val title = mark.quote.ifBlank { defaultTitle }
                                        BookmarkRow(title, mark.createdAt, number, onOpen = { jump(mark.anchor) },
                                            onRename = { bookmarkTitleDraft = mark.quote.ifBlank { defaultTitle }; renamingBookmark = mark.id }, onDelete = { model.remove(mark) })
                                        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                                        return@items
                                    }
                                    val markPage = mark.page
                                    AnnotationRow(mark.quote, mark.note, mark.createdAt, if (pdf != null && markPage >= 0) stringResource(R.string.reader_page_number, order.of(markPage) + 1) else null,
                                        if (contentsFull) 8 else 3, { jump(mark.anchor) }, { model.remove(mark) })
                                    HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                                }
                            }
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth()) {
                            // A page with sections for the outline and a notebook with a pen for handwriting; the bookmark and the marks keep Folio's own glyphs.
                            (if (pdf != null) listOf("TOC", "Pages", "Bookmarks", "Annotations", "Handwriting") else listOf("TOC", "Bookmarks", "Annotations", "Handwriting")).forEach { name ->
                                val tabModifier = Modifier.weight(1f).padding(vertical = 6.dp)
                                val select = { contentsTab = name }
                                when (name) {
                                    "TOC" -> ReaderAction(Lucide.TableOfContents, readerContentsTabLabel(name), tabModifier, active = contentsTab == name, tag = name) { select() }
                                    "Pages" -> ReaderAction(Lucide.LayoutGrid, readerContentsTabLabel(name), tabModifier, active = contentsTab == name, tag = name) { select() }
                                    "Handwriting" -> ReaderAction(Lucide.FilePenLine, readerContentsTabLabel(name), tabModifier, active = contentsTab == name, tag = name) { select() }
                                    else -> ReaderAction(if (name == "Bookmarks") InkIcon.ReaderBookmark else InkIcon.ReaderHighlight, readerContentsTabLabel(name), tabModifier, active = contentsTab == name, tag = name) { select() }
                                }
                            }
                        }
                    }
                }
            }
                }
                // Beside the box, not in it: the box takes the touches on the page for itself.
                BrowserShare.current?.let { share ->
                    DisposableEffect(share) { share.signInDialog = true; onDispose { share.signInDialog = false } }
                    BrowserShareSign(share, with(androidx.compose.ui.platform.LocalDensity.current) { bottomChromeHeight.toDp() })
                }
                ComputerLink.current?.let { link ->
                    DisposableEffect(link) { link.signInDialog = true; onDispose { link.signInDialog = false } }
                    ComputerLinkSign(link, with(androidx.compose.ui.platform.LocalDensity.current) { bottomChromeHeight.toDp() })
                }
            }
            } }
            if (studyMode && (splitContent != "Handwritten Notes" || studyNotebook != null)) {
                val notePane: @Composable (Modifier) -> Unit = { paneModifier ->
                    Column(paneModifier) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (splitContent in listOf("Current Doc", "Another Doc")) model.documents.firstOrNull { it.id == splitDocumentId }?.title ?: doc?.title.orEmpty() else readerSplitLabel(splitContent),
                            Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        InkToolButton(InkIcon.Close, stringResource(R.string.reader_close_split_view), { studyMode = false }, Modifier.actionTag("Close split view"), buttonSize = 48.dp, tint = MaterialTheme.colorScheme.onSurface)
                    }
                    HorizontalDivider()
                    when (splitContent) {
                        "Current Doc", "Another Doc" -> {
                            val second = model.documents.firstOrNull { it.id == splitDocumentId } ?: doc
                            second?.let { key(it.id) { ReaderComparisonPane(it, splitStartPage, supportFragmentManager, Modifier.weight(1f).fillMaxWidth()) } }
                        }
                        "Text Notes" -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                            OutlinedTextField(splitNoteDraft, onValueChange = { value ->
                                splitNoteDraft = value.take(100_000)
                                settings.edit().putString("split-note-draft.${doc?.id}", splitNoteDraft).apply()
                            }, label = { Text(stringResource(R.string.reader_write_note)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
                            TextButton(enabled = splitNoteDraft.isNotBlank() && currentAnchor() != null && model.pendingWrites == 0, onClick = {
                                val anchor = currentAnchor()
                                if (anchor != null && doc != null) {
                                    val draft = splitNoteDraft
                                    val id = java.util.UUID.randomUUID().toString()
                                    model.save(ReaderAnnotation(id, doc.id, AnnotationKind.NOTE, anchor, note = draft, createdAt = System.currentTimeMillis()))
                                    scope.launch {
                                        snapshotFlow { model.pendingWrites }.first { it == 0 }
                                        if (model.annotations.any { it.id == id } && splitNoteDraft == draft) {
                                            splitNoteDraft = ""; settings.edit().remove("split-note-draft.${doc.id}").apply()
                                        }
                                    }
                                }
                            }) { Text(stringResource(R.string.reader_save_note_here)) }
                            model.annotations.filter { it.kind == AnnotationKind.NOTE }.forEach { note ->
                                HorizontalDivider()
                                Text(note.note, Modifier.fillMaxWidth().clickable { jump(note.anchor) }.padding(vertical = 12.dp))
                                TextButton(onClick = { editNote(note.anchor, note.quote, note) }) { Text(stringResource(R.string.reader_edit_note)) }
                            }
                        }
                        else -> NotebookEditor(
                        notebook=studyNotebook!!,
                        inSplitView=true,
                        repository=notebookRepository,
                        onBack={studyMode=false},
                        onNavigateNotebook={id, pageId ->
                            notebookRepository.notebooks.firstOrNull { it.id == id && it.deletedAt == 0L }?.let { target ->
                                notebookRepository.markOpened(id, pageId)
                                if (linkedNote != null) linkedNote = id else studyNotebookId = id
                            }
                        },
                        onNotebookChange={changed -> notebookRepository.saveNotes(notebookRepository.notebooks.map { if(it.id==changed.id) changed else it })},
                        saveError=notebookRepository.saveError,
                        backLabel=stringResource(R.string.reader_back_to_reading),
                    )
                    }
                    }
                }
                if (splitHorizontal) Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) { ReaderPane(Modifier.fillMaxSize()) }
                    VerticalDivider()
                    Box(Modifier.weight(1f).fillMaxHeight()) { notePane(Modifier.fillMaxSize()) }
                } else Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { ReaderPane(Modifier.fillMaxSize()) }
                    HorizontalDivider()
                    Box(Modifier.weight(1f).fillMaxWidth()) { notePane(Modifier.fillMaxSize()) }
                }
            } else ReaderPane(Modifier.fillMaxSize())
        } }
        panel?.let { active -> ModalBottomSheet(onDismissRequest={search.leaveList();panel=null}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = active in setOf("Gestures", "Search", "Books"))) { PenReach {
            Column(Modifier.semantics { testTagsAsResourceId = true }.fillMaxWidth().padding(horizontal=24.dp).padding(bottom=24.dp).heightIn(max=600.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(readerPanelTitle(active), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    InkToolButton(InkIcon.Close, stringResource(R.string.tools_close), { search.leaveList(); panel = null }, Modifier.testTag("reader-panel-close"), buttonSize = 48.dp)
                }
                when(active) {
                    "Split document" -> LazyColumn {
                        val choices = model.documents.filter { it.deletedAt == 0L && it.id != doc?.id }
                        if (choices.isEmpty()) item { Text(stringResource(R.string.reader_split_import_first), Modifier.padding(vertical = 20.dp)) }
                        items(choices, key = { it.id }) { book ->
                            Text(book.title, Modifier.fillMaxWidth().clickable {
                                splitDocumentId = book.id; splitStartPage = book.locator.takeIf { it.isNotBlank() && book.format == "pdf" }?.let { JSONObject(it).optInt("page") } ?: 0
                                splitContent = "Another Doc"; studyMode = true; panel = null; chromeVisible = false
                            }.padding(vertical = 18.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            HorizontalDivider()
                        }
                    }
                    "Pen settings" -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(stringResource(R.string.reader_pen_settings_hint), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
                        BrushSettings(brushState.selected, brushState.options, { brush -> brushState.update(brush) },
                            onDelete = { brushState.delete() })
                    }
                    "Books" -> BooksPanel(model.documents.filter { it.deletedAt == 0L }, doc, pdf?.pageCount, model.pendingWrites > 0) { switchBook(it) }
                    "Gestures" -> {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        ToolGroup(R.string.reader_gestures_reading, first = true)
                        TapZonesRow(gestures.tapZones) { gestures = gestures.copy(tapZones = it, sides = true) }
                        ReaderGestureToggle(stringResource(R.string.reader_gesture_sides), gestures.sides, tag = "Side Gestures") { gestures = gestures.copy(sides = it) }
                        ReaderGestureToggle(stringResource(R.string.reader_gesture_slide), gestures.slide, tag = "Slide / Drag the page") { gestures = gestures.copy(slide = it) }
                        if (pdf != null) {
                            ReaderGestureToggle(stringResource(R.string.reader_gesture_pinch), gestures.pinch, tag = "Pinch-to-zoom") { gestures = gestures.copy(pinch = it) }
                            // An EPUB's page is a web page, which always selects a held word.
                            ReaderGestureToggle(stringResource(R.string.reader_gesture_click), gestures.clickLongPress, tag = "Click / Long Press") { gestures = gestures.copy(clickLongPress = it) }
                        }
                        ReaderGestureToggle(stringResource(R.string.reader_gesture_bottom), gestures.bottom, tag = "Bottom Gestures") { gestures = gestures.copy(bottom = it) }
                        ReaderGestureToggle(stringResource(R.string.reader_gesture_system_bars), gestures.systemBars, tag = "System Bar Gestures") { gestures = gestures.copy(systemBars = it) }
                        ReaderGestureToggle(stringResource(R.string.reader_gesture_back), gestures.back, tag = "Back Button") { gestures = gestures.copy(back = it) }
                        if (pdf != null) {
                            Spacer(Modifier.height(12.dp))
                            ToolGroup(R.string.reader_gestures_writing)
                            ReaderGestureToggle(stringResource(R.string.editor_write_with_finger), fingerDrawing, tag = "Write with finger") { fingerDrawing = it }
                            FingerTapSettings(penButtons, { penButtons = it }, lasso = false); HorizontalDivider()
                            ReaderGestureToggle(stringResource(R.string.editor_straight_highlighter), straightHighlighter, tag = "Straight highlighter") { straightHighlighter = it }
                            ReaderGestureToggle(stringResource(R.string.reader_hide_bar_writing), gestures.hideBarWhileWriting, tag = "Hide the bar while writing") {
                                gestures = gestures.copy(hideBarWhileWriting = it)
                                if (!it && drawingToolbar) drawingBarShown = true
                            }
                            PenButtonsSettings(penButtons, { penButtons = it }, Modifier.padding(vertical = 8.dp))
                        }
                        }
                    }
                    "More" -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        val canExport = !exporting && model.pendingWrites == 0
                        ToolGroup(R.string.reader_more_book, first = true)
                        if ("Note" in hiddenBarTools) ToolAction(InkIcon.Rename, stringResource(R.string.reader_add_note_here), more = false) { currentAnchor()?.let { editNote(it) }; panel = null }
                        if ("Listen" in hiddenBarTools) Box(Modifier.testTag("reader-read-aloud")) { ToolAction(InkIcon.Listen, stringResource(R.string.read_aloud), more = false) { readAloud() } }
                        ToolAction(InkIcon.SplitHorizontal, stringResource(R.string.reader_tab_split_view), more = false) { panel = null; chromeVisible = true; readerTab = "Split View" }
                        if ("Bookmark" in hiddenBarTools && currentAnchor() != null) ToolAction(if (bookmark != null) InkIcon.ReaderBookmarked else InkIcon.ReaderBookmark, stringResource(if (bookmark != null) R.string.reader_remove_bookmark else R.string.reader_bookmark), more = false) { toggleBookmark(); panel = null }
                        if (pdf != null && "Select" in hiddenBarTools) ToolAction(InkIcon.Text, stringResource(R.string.reader_select), more = false) { selectText() }
                        if (pdf != null) ToolAction(InkIcon.Search, stringResource(if (recognizing) R.string.reader_recognizing else R.string.reader_recognize_scanned), more = false) { if (!recognizing) recognizeScannedPage() }
                        Box(Modifier.testTag("reader-open-another")) { ToolAction(InkIcon.LinkFile, stringResource(R.string.reader_open_another), more = false) { panel = "Books" } }
                        Box(Modifier.testTag("reader-vocabulary")) { ToolAction(InkIcon.Text, stringResource(R.string.reader_vocabulary), more = false) { panel = null; selected = null; passage.dictionary = "vocabulary" } }
                        ToolGroup(R.string.reader_more_export)
                        ToolAction(InkIcon.Share, stringResource(R.string.reader_export_reading_notes), more = false) { if (canExport) { export("notes"); panel = null } }
                        if (pdf != null) ToolAction(InkIcon.ReaderHighlight, stringResource(R.string.reader_export_annotated_pdf), more = false) { if (canExport) { export("pdf"); panel = null } }
                        if (pdf != null && ReaderAdjustedExport.isActive(imageAdjustments, pdfContrast, pdfBrightness, pdfEnhancement)) Box(Modifier.testTag("export-adjusted-pdf")) {
                            ToolAction(InkIcon.Picture, stringResource(R.string.reader_export_adjusted_pdf), more = false) { if (canExport) { export("adjusted"); panel = null } }
                        }
                        Text(stringResource(R.string.reader_original_unchanged), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ToolGroup(R.string.reader_more_tools)
                        // What is turned off in the top bar shows here instead, so nothing becomes unreachable.
                        if (pdf != null && "Eraser" in hiddenBarTools) ToolAction(InkIcon.Eraser, stringResource(R.string.reader_eraser), more = false) { panel = null; toggleEraser() }
                        if (pdf != null && "Laser" in hiddenBarTools) ToolAction(InkIcon.Laser, stringResource(R.string.tools_laser_short), more = false) { panel = null; laser.on = !laser.on; if (laser.on) { tool = "Read"; drawingToolbar = false; drawingPopup = null; drawingBarShown = false; chromeVisible = false; selected = null } }
                        if ("Gestures" in hiddenBarTools) ToolAction(InkIcon.Hand, stringResource(R.string.reader_gestures), more = false) { panel = "Gestures" }
                        if (pdf != null) ToolAction(InkIcon.Pen, stringResource(R.string.reader_pen_settings_named, brushState.selected.label), more = false) { panel = "Pen settings" }
                        Box(Modifier.testTag("reader-customize-toolbar")) { ToolAction(InkIcon.Tools, stringResource(R.string.reader_customize_toolbar), more = false) { panel = "Customize toolbar" } }
                        ReaderGestureToggle(stringResource(R.string.reader_show_book_tabs), showBookTabs, tag = "Show book tabs") { showBookTabs = it; settings.edit().putBoolean("showBookTabs", it).apply() }
                        ReaderGestureToggle(stringResource(R.string.reader_show_footer), showProgress, tag = "Show reading footer") { showProgress = it }
                    }
                    "Customize toolbar" -> {
                        Text(stringResource(R.string.reader_customize_toolbar_hint), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
                        val labels = mapOf("Eraser" to R.string.reader_eraser, "Laser" to R.string.tools_laser_short, "History" to R.string.reader_undo_redo,
                            "Bookmark" to R.string.reader_bookmark, "Gestures" to R.string.reader_gestures,
                            "Notebook" to R.string.reader_tool_notebook, "Note" to R.string.reader_kind_note, "Select" to R.string.reader_select, "Listen" to R.string.reader_tool_listen, "Ask" to R.string.chat_tool)
                        val rows = barToolOrder.filter { (pdf != null || it !in PDF_BAR_TOOLS) && (it != "Ask" || AssistantState.offered) }
                        ReorderableToolList(barToolOrder, rows, { barToolOrder = it }, { settings.edit().putString("barToolOrder", barToolOrder.joinToString(",")).apply() }) { id ->
                            Text(stringResource(labels.getValue(id)), Modifier.weight(1f), fontSize = 14.sp)
                            Switch(id !in hiddenBarTools, { setBarTool(id, it) }, Modifier.testTag("reader-bar-$id"))
                        }
                    }
                    "Appearance" -> {
                        Text(stringResource(R.string.reader_text_size_value, readerPercent(fontScale)))
                        Slider(value=fontScale.toFloat(),onValueChange={fontScale=it.toDouble();applyPreferences()},valueRange=.7f..2f)
                        Text(stringResource(R.string.reader_line_spacing))
                        Slider(value=lineHeight.toFloat(),onValueChange={lineHeight=it.toDouble();applyPreferences()},valueRange=1.2f..2.2f)
                        Row { listOf("Light","Sepia","Dark").forEach { name -> FilterChip(selected=themeName==name,onClick={themeName=name;applyPreferences()},label={Text(readerThemeLabel(name))},modifier=Modifier.padding(end=8.dp)) } }
                        Row(verticalAlignment=Alignment.CenterVertically) { Text(stringResource(R.string.reader_continuous_scrolling),Modifier.weight(1f)); Switch(checked=scroll,onCheckedChange={scroll=it;applyPreferences()}) }
                    }
                    "Annotations" -> {
                        if(model.annotations.isEmpty()) Text(stringResource(R.string.reader_annotations_empty))
                        LazyColumn { items(model.annotations,key={it.id}) { a ->
                            Column(Modifier.fillMaxWidth().clickable { jump(a.anchor); panel=null }.padding(vertical=12.dp)) {
                                Text(readerKindLabel(a.kind),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
                                if(a.quote.isNotBlank()) Text(a.quote,maxLines=3,overflow=TextOverflow.Ellipsis)
                                if(a.note.isNotBlank()) Text(a.note,style=MaterialTheme.typography.bodyMedium)
                                Row { TextButton(onClick={editNote(a.anchor,a.quote,a)}) { Text(stringResource(R.string.reader_edit_note)) }; TextButton(onClick={model.remove(a)}) { Text(stringResource(R.string.reader_delete)) } }
                            }; HorizontalDivider()
                        } }
                    }
                    "Contents" -> {
                        if(pdf!=null) {
                            Text(stringResource(R.string.reader_go_to_a_page),style=MaterialTheme.typography.bodyMedium)
                            TextButton(onClick={pageDraft=(order.of(page)+1).toString();jumpDialog=true;panel=null}) { Text(stringResource(R.string.reader_page_of, order.of(page)+1, pdf!!.pageCount)) }
                        } else {
                            fun flatten(links: List<Link>,depth: Int=0): List<Pair<Link,Int>> = links.flatMap { listOf(it to depth)+flatten(it.children,depth+1) }
                            val contents=flatten(publication?.tableOfContents.orEmpty().ifEmpty { publication?.readingOrder.orEmpty() })
                            LazyColumn { items(contents.size) { index -> val (link,depth)=contents[index]
                                Text(link.title ?: stringResource(R.string.reader_chapter_number, index+1),Modifier.fillMaxWidth().clickable { nav?.go(link);panel=null }.padding(start=(depth*12).dp,top=14.dp,bottom=14.dp))
                            } }
                        }
                    }
                    "Search" -> BookSearchPanel(search, order, {
                        val session = pdf; val book = publication
                        search.start(scope, { model.error = it.userMessage(resources, R.string.error_reader_search) }) { words, found ->
                            if (session != null) findInPdf(session, words, found) else if (book != null) findInEpub(book, words, found)
                        }
                    }) { index ->
                        // Going through what was found is one jump: the way back leads to where the person was before it.
                        if (search.open < 0 && search.results[index].page != page) leavePlace()
                        search.show(index); selected = null; panel = null; chromeVisible = false
                    }
                }
            }
        } } }
        translating?.let { passage ->
            TranslationDialog(passage, doc?.id.orEmpty(), bookLanguage = ::bookLanguage, onNote = { words -> translating = null; (selected?.anchor ?: currentAnchor())?.let { editNote(it, passage); noteDraft = words } },
                onOnline = { address -> translating = null; openWeb(address) }, onDismiss = { translating = null })
        }
        noteAnchor?.let { anchor -> AlertDialog(onDismissRequest={noteAnchor=null},title={Text(stringResource(if(editingId==null) R.string.reader_add_reading_note else R.string.reader_edit_note))},text={Column {
            if(noteQuote.isNotBlank())Text(noteQuote,maxLines=3,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(bottom=12.dp))
            OutlinedTextField(value=noteDraft,onValueChange={noteDraft=it},label={Text(stringResource(R.string.reader_your_note))},minLines=3,maxLines=8)
        }},confirmButton={TextButton(onClick={
            val existing=model.annotations.firstOrNull { it.id==editingId }
            if(existing!=null)model.save(existing.copy(note=noteDraft,updatedAt=System.currentTimeMillis()))
            else model.annotate(if(noteQuote.isBlank())AnnotationKind.NOTE else AnnotationKind.HIGHLIGHT,anchor,noteQuote,noteDraft,MarkStyle.Highlight.color(settings))
            noteAnchor=null;selected=null;navigator?.clearSelection()
        },enabled=noteDraft.isNotBlank()){Text(stringResource(R.string.reader_save_note))}},dismissButton={TextButton(onClick={noteAnchor=null}){Text(stringResource(R.string.reader_cancel))}}) }
        PassageWindows(passage, doc)
        WordWindow(passage, doc?.id.orEmpty(), wordActions)
        if (passage.window == "link") selected?.let { words ->
            val mark = passage.mark(words, model.annotations)
            LinkDialog(mark?.link?.let(PassageLink::of), order, pdf?.pageCount ?: epubPositions.size, model.documents.filter { it.deletedAt == 0L && it.id != doc?.id }.map { it.id to it.title },
                notebookRepository.notebooks.filter { it.deletedAt == 0L }.sortedByDescending { it.updatedAt }.map { it.id to it.title }, onLink = { link ->
                    val style = mark?.markStyle ?: MarkStyle.Solid
                    val linked = marked(words, doc?.id.orEmpty(), mark, style, mark?.color ?: style.color(settings), link.stored())
                    passage.work(words, linked); model.save(linked); navigator?.clearSelection(); passage.window = null
                }, onDismiss = { passage.window = null })
        }
        partsDialog?.let { mode -> pdf?.let { session -> PartsDialog(session, page, cropRect, mode, byParts.parts, { parts ->
            partsDialog = null; byParts.use(parts); pdfScroll = false; pdfSpread = false; pdfZoom = 1f; readerTab = "Progress"; chromeVisible = false // Straight to the first part.
        }) { partsDialog = null } } }
        if(jumpDialog)AlertDialog(onDismissRequest={jumpDialog=false},title={Text(stringResource(R.string.reader_go_to_page))},text={OutlinedTextField(value=pageDraft,onValueChange={pageDraft=it.filter(Char::isDigit)},label={Text(stringResource(R.string.reader_page_range, pdf?.pageCount ?: 0))},singleLine=true)},confirmButton={TextButton(onClick={goToPage(order.at(pageDraft.toInt()-1));selected=null;jumpDialog=false},enabled=pageDraft.toIntOrNull()?.let { it in 1..(pdf?.pageCount?:0) }==true){Text(stringResource(R.string.reader_go))}},dismissButton={TextButton(onClick={jumpDialog=false}){Text(stringResource(R.string.reader_cancel))}})
        model.error?.let { message -> AlertDialog(onDismissRequest={model.error=null},title={Text(stringResource(R.string.reader_title))},text={Text(message)},confirmButton={TextButton(onClick={model.error=null}){Text(stringResource(R.string.reader_ok))}}) }
        if(exporting)BasicAlertDialog(onDismissRequest={}) { Surface { Column(Modifier.padding(24.dp)) { Row(verticalAlignment=Alignment.CenterVertically) { CircularProgressIndicator();Text(exportProgress?.let { stringResource(R.string.reader_preparing_export_page,it.first,it.second) } ?: stringResource(R.string.reader_preparing_export),Modifier.padding(start=16.dp)) }
            if(exportProgress!=null) TextButton(onClick={exportJob?.cancel()},modifier=Modifier.align(Alignment.End).testTag("export-cancel")) { Text(stringResource(R.string.reader_cancel_export)) } } } }
    }
    /** What the book is written in: as it says itself, or as its page reads. */
    private suspend fun bookLanguage(): String? = publication?.metadata?.languages?.firstOrNull()
        ?: pdf?.let { book -> withContext(Dispatchers.IO) { book.pageText(page) }.take(2_000).takeIf(::tellsItsLanguage)?.let { BookTranslator.identify(it) } }
    @Composable private fun PassageWindows(passage: PassageState, doc: com.allient.folio.reader.ReaderDocument?) {
        if (passage.window == "card") selected?.let { CardDialog(it.text, doc?.title.orEmpty(), doc?.author.orEmpty(), doc?.coverPath.orEmpty()) { passage.window = null } }
    }
    private fun saveWord(passage: PdfSelection, documentId: String, mark: ReaderAnnotation?, meaning: WordMeaning?) {
        if (mark == null) AppAnalytics.event("reader_passage", "kind" to "vocabulary")
        model.save(wordMark(passage, documentId, mark, meaning))
    }
    /** The dictionary beside the selected word. Closing it goes back to the bar it was opened from. */
    @Composable private fun WordBeside(passage: PassageState, words: PdfSelection, documentId: String, actions: WordActions, onLeave: () -> Unit) {
        // Gone with its word, so the next selection starts with the bar.
        DisposableEffect(Unit) { onDispose { if (selected == null && passage.window == "word") passage.window = null } }
        val saved = remember(words, model.annotations) { savedWord(words, model.annotations) }
        WordPanel(wordIn(words.text), documentId, ::bookLanguage, saved?.meaning, { saveWord(words, documentId, saved, it) }, { saved?.let(model::remove) }, actions,
            onFull = { passage.dictionary = it }, onDismiss = { passage.window = null; if (passage.tappedWord) onLeave() })
    }
    /** The whole dictionary, from the word or from More. */
    @Composable private fun WordWindow(passage: PassageState, documentId: String, actions: WordActions) {
        val start = passage.dictionary ?: return
        val words = selected
        val saved = remember(words, model.annotations) { words?.let { savedWord(it, model.annotations) } }
        WordScreen(start, words?.text?.let(::wordIn), documentId, ::bookLanguage, saved?.meaning, { meaning -> words?.let { saveWord(it, documentId, saved, meaning) } }, { saved?.let(model::remove) },
            actions, model::words, model.annotations, model::forgetWords, ::shareWords) { passage.dictionary = null }
    }
    private fun shareWords(words: List<com.allient.folio.reader.VocabularyWord>) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { File(File(cacheDir, "exports").apply { mkdirs() }, "Vocabulary.txt").apply { writeText(com.allient.folio.reader.vocabularyText(words)) } }
                NotebookFiles(this@ReaderActivity).shareFile(file, "text/plain")
            } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) { model.error = error.userMessage(resources, R.string.reader_error_export) }
        }
    }

    /** Android's own voice settings, where a voice for another language can be added. */
    private fun openVoiceSettings() {
        try { startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS")) }
        catch (_: android.content.ActivityNotFoundException) { startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
    }

    /**
     * Keeps the sentence being read in sight, unless the person has turned to another page meanwhile. The reading stops
     * when the reader leaves the screen, and the screen stays on while it goes on.
     */
    @Composable private fun ReadAloudFollower(voice: ReadAloud, page: Int, onPage: (Int) -> Unit, list: Array<androidx.compose.foundation.lazy.LazyListState?>, screens: PageScreens?) {
        val view = LocalView.current
        DisposableEffect(voice.playing) { view.keepScreenOn = voice.playing; listening = voice.playing; onDispose { view.keepScreenOn = false; listening = false } }
        LaunchedEffect(model.current?.id) { recordReading() }
        DisposableEffect(voice) {
            val watch = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) voice.pause() }
            lifecycle.addObserver(watch)
            onDispose { lifecycle.removeObserver(watch); voice.close() }
        }
        val shown by rememberUpdatedState(page)
        var before by remember { mutableStateOf<SpokenLine?>(null) }
        LaunchedEffect(voice.line) {
            val now = voice.line; val last = before; before = now
            val nav = navigator
            if (nav != null) {
                val mark = now?.locator
                nav.applyDecorations(listOfNotNull(mark?.let { Decoration("read-aloud", it, Decoration.Style.Highlight(0xFFF2C230.toInt())) }), "read-aloud")
                // In a scrolling book the text moves once per paragraph, not at every sentence.
                if (mark != null && last != null && (!scroll || last.paragraph != now.paragraph || last.part != now.part)) nav.go(mark)
            }
            if (now?.anchor == null || (last != null && last.part != shown && now.part != shown)) return@LaunchedEffect
            if (shown != now.part) onPage(now.part)
            val state = list[0]
            val session = pdf ?: return@LaunchedEffect
            if (state == null && screens == null) return@LaunchedEffect
            val top = withContext(Dispatchers.IO) { session.project(now.part, now.anchor) }.flatten().minOfOrNull { it.y } ?: return@LaunchedEffect
            if (screens != null) screens.reveal(now.part, top) else state?.showLine(order.of(now.part), top)
        }
    }

    /** Takes the book to the result being looked at and marks it, in the view the book is read in. */
    @Composable private fun SearchFollower(search: BookSearch, page: Int, onPage: (Int) -> Unit, list: Array<androidx.compose.foundation.lazy.LazyListState?>, parts: PartsReading?, crop: android.graphics.RectF?, screens: PageScreens?) {
        val shown by rememberUpdatedState(page)
        LaunchedEffect(search.open, navigator) {
            val hit = search.hit
            val moves = hit != null && search.followed != search.open
            search.followed = search.open
            navigator?.let { nav ->
                val place = hit?.let { Locator.fromJSON(JSONObject(it.anchor)) }
                nav.applyDecorations(listOfNotNull(place?.let { Decoration("search-hit", it, Decoration.Style.Highlight(0xFFF2C230.toInt())) }), "search")
                if (place != null && moves) nav.go(place)
            }
            val session = pdf ?: return@LaunchedEffect
            if (hit == null || !moves) return@LaunchedEffect
            if (shown != hit.page) onPage(hit.page)
            val middle = withContext(Dispatchers.IO) { if (parts != null) { session.aspect(hit.page); session.contentBounds(hit.page) }; session.middleOf(hit) }
            search.atFoot = middle != null && parts == null && list[0] == null && middle.y > .75f
            if (middle == null) return@LaunchedEffect
            if (parts != null) parts.show(session, hit.page, crop, middle.x, middle.y) else if (screens != null) screens.reveal(hit.page, middle.y) else list[0]?.showLine(order.of(hit.page), middle.y)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selected?.let { outState.putString("selectionAnchor", it.anchor); outState.putString("selectionText", it.text) }
    }
    private fun saveReadingPosition() {
        if (!::model.isInitialized) return
        pdf?.let { model.position(JSONObject().put("page", page).toString(), it.order.progress(page)) }
        navigator?.currentLocator?.value?.let { locator -> model.position(locator.toJSON().toString(), locator.locations.totalProgression ?: locator.locations.progression ?: 0.0) }
    }
    override fun onPause() { releasePenKeys(); saveReadingPosition(); recordReading(leaving = true); super.onPause() }
    override fun onResume() {
        super.onResume()
        readingClock.start(android.os.SystemClock.elapsedRealtime())
        readingTicks = lifecycleScope.launch { while (true) { delay(READING_TICK_MS); recordReading() } }
    }
    override fun onUserInteraction() { super.onUserInteraction(); readingClock.touch(android.os.SystemClock.elapsedRealtime()) }

    // Reading time for a statistics page to come (ReadingStatistics): on the device only.
    private val readingClock = ReadingClock()
    private var readingTicks: Job? = null
    /** The book the running time belongs to, and whether it is being read aloud: then nobody has to touch the screen. */
    private var readingBook: ReaderDocument? = null
    private var listening = false
    private fun recordReading(leaving: Boolean = false) {
        if (!::model.isInitialized) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (listening) readingClock.touch(now)
        val millis = if (leaving) { readingTicks?.cancel(); readingClock.stop(now) } else readingClock.take(now)
        val before = readingBook; readingBook = model.current
        // Time before a book was there (it was loading) belongs to none.
        val book = before ?: return
        if (millis <= 0) return
        val here = book.id == model.current?.id
        val pages = pdf?.pageCount
        val progress = when { !here -> book.progress; pages != null -> order.progress(page); else -> epubProgress }
        val atEnd = here && if (pages != null) order.of(page) >= pages - 1 else progress >= EPUB_END
        val time = ReadingTime(book, studyToday(), System.currentTimeMillis(), millis, progress, atEnd)
        val app = applicationContext
        ReaderWrites.scope.launch {
            try { ReadingStatistics(app).use { it.add(time) } } catch (error: Exception) { if (error is CancellationException) throw error; AppAnalytics.recordFailure(error, "reading_statistics") }
        }
    }
    // Low memory: the page caches are the first thing to give back (they refill by themselves when the reader needs pages).
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) PdfPageCache.clearAll() }
    override fun onLowMemory() { super.onLowMemory(); PdfPageCache.clearAll() }
    override fun onDestroy() {
        val session=pdf; val book=publication
        super.onDestroy()
        ReaderWrites.scope.launch { session?.close();book?.close() }
    }
    private var finishRequested = false
    /** The study session moved on: the library opens its next step once this closes. */
    private var studyNext = false
    private var sessionBarHeight by mutableIntStateOf(0)
    /** Tells the library whether notebooks changed, and finishes once their writes are on disk so it reads them. */
    override fun finish() {
        if (finishRequested) return
        finishRequested = true
        val touched = !::model.isInitialized || model.notebooksTouched
        val changed = !::model.isInitialized || (touched && notebookRepository.changedNotes)
        setResult(RESULT_OK, Intent().putExtra(EXTRA_NOTEBOOKS_CHANGED, changed).putExtra(EXTRA_STUDY_NEXT, studyNext))
        if (changed && touched) notebookRepository.afterPendingWrites(::finishNow) else finishNow()
    }
    private fun finishNow() = super.finish()
    companion object {
        private const val READER_CONTAINER_ID=0x4b4e0001
        const val EXTRA_STUDY_NEXT = "com.allient.folio.extra.STUDY_NEXT"
        const val EXTRA_NOTEBOOKS_CHANGED = "com.allient.folio.extra.NOTEBOOKS_CHANGED"
    }
}

/** Reading themes are stored by their English name ("Light", "Sepia", "Dark") in `reader-preferences`; this is the shown name. */
@Composable internal fun readerThemeLabel(name: String): String = when (name) {
    "Light" -> stringResource(R.string.reader_theme_light)
    "Sepia" -> stringResource(R.string.reader_theme_sepia)
    "Dark" -> stringResource(R.string.reader_theme_dark)
    else -> name
}

/** The Contents sheet's tabs ("TOC", "Bookmarks", …) are state keys and test tags; this is the shown name. */
@Composable private fun readerContentsTabLabel(name: String): String = when (name) {
    "TOC" -> stringResource(R.string.reader_toc)
    "Pages" -> stringResource(R.string.reader_page_display)
    "Bookmarks" -> stringResource(R.string.reader_bookmarks)
    "Annotations" -> stringResource(R.string.reader_annotations)
    "Handwriting" -> stringResource(R.string.reader_handwriting)
    else -> name
}

/** Split view content is stored by its English name (`splitContent` in `reader-preferences`); this is the shown name. */
@Composable private fun readerSplitLabel(content: String): String = when (content) {
    "Current Doc" -> stringResource(R.string.reader_split_current_doc)
    "Another Doc" -> stringResource(R.string.reader_split_another_doc)
    "Handwritten Notes" -> stringResource(R.string.reader_split_handwritten_notes)
    "Text Notes" -> stringResource(R.string.reader_split_text_notes)
    else -> content
}

/** The title of a reader sheet; [panel] is its state key. */
@Composable private fun readerPanelTitle(panel: String): String = when (panel) {
    "Split document" -> stringResource(R.string.reader_split_document)
    "Pen settings" -> stringResource(R.string.reader_pen_settings)
    "Books" -> stringResource(R.string.reader_open_another)
    "Gestures" -> stringResource(R.string.reader_gestures)
    "More" -> stringResource(R.string.reader_more)
    "Customize toolbar" -> stringResource(R.string.reader_customize_toolbar)
    "Appearance" -> stringResource(R.string.reader_appearance)
    "Annotations" -> stringResource(R.string.reader_annotations)
    "Contents" -> stringResource(R.string.reader_contents)
    "Search" -> stringResource(R.string.reader_search)
    else -> panel
}

@Composable private fun readerKindLabel(kind: AnnotationKind): String = stringResource(when (kind) {
    AnnotationKind.HIGHLIGHT -> R.string.reader_kind_highlight
    AnnotationKind.UNDERLINE -> R.string.reader_kind_underline
    AnnotationKind.INK -> R.string.reader_kind_ink
    AnnotationKind.NOTE -> R.string.reader_kind_note
    AnnotationKind.BOOKMARK -> R.string.reader_kind_bookmark
})

/** How often reading time is written down, and how far into an EPUB its last page begins. */
private const val READING_TICK_MS = 30_000L
private const val EPUB_END = .98
/** As wide as the reader's eraser always was (32 dp). */
private const val READER_ERASER_MM = 5.1f
private val DEFAULT_BAR_TOOLS = listOf("Eraser", "History", "Bookmark", "Select", "Note", "Listen", "Notebook", "Ask", "Laser", "Gestures")
/** The default orders of earlier versions, which were also saved when nobody had moved a tool. */
private val EARLIER_BAR_TOOLS = setOf("Eraser,History,Bookmark,Select,Note,Listen,Notebook,Laser,Gestures", "Eraser,History,Bookmark,Laser,Gestures,Doc", "Eraser,History,Bookmark,Laser,Gestures",
    "Eraser,History,Bookmark,Laser,Notebook,Note,Select,Listen,Gestures", "Eraser,History,Bookmark,Laser,Gestures,Notebook,Note,Select,Listen")
/** Those that need a PDF: an EPUB has no pages to write on or select in this way. */
private val PDF_BAR_TOOLS = setOf("Eraser", "Laser", "History", "Select")
/** The top-bar tools in the saved order (comma separated ids); an id missing from it goes to the end, so a new tool is never lost. */
internal fun savedBarToolOrder(saved: String): List<String> {
    if (saved in EARLIER_BAR_TOOLS) return DEFAULT_BAR_TOOLS
    val known = saved.split(",").filter { it in DEFAULT_BAR_TOOLS }.distinct()
    return known + DEFAULT_BAR_TOOLS.filter { it !in known }
}
