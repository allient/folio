package com.allient.folio

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** A file a website asked for: answered once, with files or with nothing. */
internal class WebFileRequest(val pictures: Boolean, val params: WebChromeClient.FileChooserParams, private var reply: ValueCallback<Array<Uri>>?) {
    fun answer(files: Array<Uri>?) { reply?.onReceiveValue(files); reply = null }
}

/**
 * The mini browser of a note (issue #36). It opens beside the note or as a small window over it, searches with the chosen
 * engine and holds what its dialogs wait for. The address is never written to disk by Folio, reported or logged.
 */
@Stable
internal class WebPanelState(private val preferences: SharedPreferences, open: Boolean = false, address: String = "") : WebPageEvents {
    var open by mutableStateOf(open)
        private set
    /** What is shown, "" for the start screen. */
    var address by mutableStateOf(address)
        private set
    var progress by mutableIntStateOf(100)
        private set
    var problem by mutableStateOf<WebProblem?>(null)
        private set
    var floating by mutableStateOf(preferences.getBoolean("webFloating", false))
        private set
    var engine by mutableStateOf(SearchEngine.of(preferences.getString("webEngine", null)))
        private set
    /** The panel's share of the room when it is beside the note. */
    var portion by mutableFloatStateOf(preferences.getFloat("webPortion", .5f).coerceIn(PORTIONS))
        private set
    /** The small window's place and size, as parts of the room. */
    var window by mutableStateOf(WindowBox(preferences.getFloat("webX", 1f), preferences.getFloat("webY", 0f), preferences.getFloat("webWidth", .55f), preferences.getFloat("webHeight", .5f)))
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    /** Changes when the page needs a new view: the old one's process died. */
    var generation by mutableIntStateOf(0)
        private set
    var notice by mutableStateOf<Int?>(null)
    var outside by mutableStateOf<String?>(null)
    var picture by mutableStateOf<String?>(null)
    var fileRequest by mutableStateOf<WebFileRequest?>(null)
        private set
    /** Text chosen on a page, for the note. */
    var onText: (String) -> Unit = {}
    var view: NoteWebView? = null

    /** The note shares the room with the panel, so its page is not the shape of a full page. */
    val split: Boolean get() = open && !floating
    val blank: Boolean get() = address.isEmpty() && problem == null

    private var roomChangedAt = 0L
    private fun roomChanged() { roomChangedAt = android.os.SystemClock.uptimeMillis() }
    /**
     * True while the note's pages take their new size. In the Scroll layout they are the old size in the new room for a
     * frame, and the page that fills it then is not one the person went to: following it would lose the undo steps.
     */
    val settling: Boolean get() = android.os.SystemClock.uptimeMillis() - roomChangedAt < 600

    fun show() { roomChanged(); open = true }

    fun close() {
        roomChanged()
        open = false; address = ""; problem = null; progress = 100; canGoBack = false; canGoForward = false
        outside = null; picture = null; notice = null
        answerFile(null)
    }

    /** Opens the panel with a search for [text]. */
    fun search(text: String) { if (text.isNotBlank()) go(searchUrl(text, engine)) }

    fun go(target: String) {
        if (!open) roomChanged()
        open = true; problem = null; address = target; progress = 0
        view?.open(target)
    }

    fun float(value: Boolean) { roomChanged(); floating = value; preferences.edit().putBoolean("webFloating", value).apply() }
    fun searchWith(value: SearchEngine) { engine = value; preferences.edit().putString("webEngine", value.id).apply() }
    fun share(value: Float) { roomChanged(); portion = value.coerceIn(PORTIONS); preferences.edit().putFloat("webPortion", portion).apply() }
    fun place(value: WindowBox) {
        window = value
        preferences.edit().putFloat("webX", value.x).putFloat("webY", value.y).putFloat("webWidth", value.width).putFloat("webHeight", value.height).apply()
    }
    fun answerFile(files: Array<Uri>?) { fileRequest?.answer(files); fileRequest = null }
    fun clear() { view?.clearBrowsingData(); address = ""; problem = null; notice = R.string.web_cleared }
    fun reload() { problem = null; progress = 0; view?.let { if (it.url.isNullOrEmpty() || it.url == NoteWebView.BLANK) it.open(address) else it.reload() } }

    override fun onAddress(address: String) {
        // The browser's own empty page is the start screen; a failed page keeps the address that failed.
        if (address != NoteWebView.BLANK && address.isNotEmpty() && problem == null) this.address = address
        canGoBack = view?.canGoBack() == true; canGoForward = view?.canGoForward() == true
    }
    override fun onProgress(percent: Int) { progress = percent }
    override fun onProblem(problem: WebProblem) { this.problem = problem; progress = 100 }
    override fun onGone() { view = null; generation++; notice = R.string.web_gone }
    override fun onOutside(address: String) { outside = address }
    override fun onNotice(message: Int) { notice = message }
    override fun onPicture(address: String) { picture = address }
    override fun onFileAsked(accept: List<String>, params: WebChromeClient.FileChooserParams, answer: ValueCallback<Array<Uri>>) {
        answerFile(null)
        fileRequest = WebFileRequest(takesPictures(accept), params, answer)
    }
    override fun onAddText(text: String) = onText(text)
    override fun onSearchText(text: String) = search(text)

    /** Where the small window is ([x] and [y]: 0 at the start and top, 1 at the end and bottom of the free room) and its size. */
    data class WindowBox(val x: Float, val y: Float, val width: Float, val height: Float)

    companion object {
        val PORTIONS = .25f.. .75f
    }
}

@Composable
internal fun rememberWebPanel(preferences: SharedPreferences): WebPanelState =
    rememberSaveable(saver = listSaver({ listOf(it.open, it.address) }, { WebPanelState(preferences, it[0] as Boolean, it[1] as String) })) { WebPanelState(preferences) }

private val DividerSize = 24.dp
private val SmallestWindow = 280.dp
private val SmallestWindowHeight = 260.dp

/** [note] with the mini browser beside it, above it on a tall screen, or in a small window over it. */
@Composable
internal fun WebSplit(web: WebPanelState, modifier: Modifier, onPagePicture: () -> Unit, onAddPicture: (String) -> Unit, note: @Composable () -> Unit) {
    val density = LocalDensity.current
    val rootView = LocalView.current
    var room by remember { mutableStateOf(IntSize.Zero) }
    var roomBottom by remember { mutableFloatStateOf(0f) }
    val beside = room.width > room.height
    val divider = with(density) { DividerSize.roundToPx() }
    val along = if (beside) room.width else room.height
    val share = ((along - divider) * web.portion).roundToInt().coerceAtLeast(0)
    val taken = with(density) { (if (web.split) share + divider else 0).toDp() }
    // The part of the room the keyboard covers.
    val keyboard = (WindowInsets.ime.getBottom(density) - (rootView.rootView.height - roomBottom)).roundToInt().coerceIn(0, room.height / 2)
    Box(modifier.clipToBounds().onSizeChanged { room = it }.onGloballyPositioned { roomBottom = it.positionInWindow().y + it.size.height }) {
        Box(Modifier.fillMaxSize().padding(top = if (beside) 0.dp else taken, end = if (beside) taken else 0.dp)) { note() }
        if (!web.open || room == IntSize.Zero) return@Box
        // One place in the composition for both looks, so switching never loads the page again.
        val smallest = with(density) { IntSize(SmallestWindow.roundToPx().coerceAtMost(room.width), SmallestWindowHeight.roundToPx().coerceAtMost(room.height)) }
        fun size(box: WebPanelState.WindowBox) = IntSize((room.width * box.width).roundToInt().coerceIn(smallest.width, room.width), (room.height * box.height).roundToInt().coerceIn(smallest.height, room.height))
        var drag by remember { mutableStateOf(Offset.Zero) }
        var growth by remember { mutableStateOf(Offset.Zero) }
        val windowSize = size(web.window).let { IntSize((it.width + growth.x.roundToInt()).coerceIn(smallest.width, room.width), (it.height + growth.y.roundToInt()).coerceIn(smallest.height, room.height)) }
        val free = IntSize(room.width - windowSize.width, room.height - windowSize.height)
        // While the window grows its corner stays: the place is a part of the free room, which shrinks meanwhile.
        val started = size(web.window)
        val corner = Offset((room.width - started.width) * web.window.x + drag.x, (room.height - started.height) * web.window.y + drag.y)
        val at = IntOffset(corner.x.roundToInt().coerceIn(0, free.width), corner.y.roundToInt().coerceIn(0, minOf(free.height, (room.height - keyboard - windowSize.height).coerceAtLeast(0))))
        fun settle() {
            web.place(WebPanelState.WindowBox(if (free.width > 0) at.x / free.width.toFloat() else 0f, if (free.height > 0) at.y / free.height.toFloat() else 0f,
                windowSize.width / room.width.toFloat(), windowSize.height / room.height.toFloat()))
            drag = Offset.Zero; growth = Offset.Zero
        }
        val latestSettle by rememberUpdatedState<() -> Unit> { settle() }
        val panelSize = when {
            web.floating -> IntSize(windowSize.width, windowSize.height.coerceAtMost(room.height - keyboard))
            beside -> IntSize(share, room.height - keyboard)
            else -> IntSize(room.width, share)
        }
        val place = if (web.floating) at else IntOffset(if (beside) room.width - share else 0, 0)
        val shape = if (web.floating) MaterialTheme.shapes.large else RoundedCornerShape(0.dp)
        Surface(Modifier.offset { place }.size(with(density) { panelSize.width.toDp() }, with(density) { panelSize.height.toDp() }).testTag("web-panel"),
            shape = shape, color = FolioColors.Surface, shadowElevation = if (web.floating) 10.dp else 0.dp, border = if (web.floating) BorderStroke(1.dp, ChromeLine) else null) {
            Box {
                Column(Modifier.fillMaxSize()) {
                    val moving = if (!web.floating) Modifier else Modifier.pointerInput(Unit) {
                        detectDragGestures(onDragEnd = { latestSettle() }, onDragCancel = { latestSettle() }) { change, amount -> change.consume(); drag += amount }
                    }
                    WebBar(web, moving, narrow = with(density) { panelSize.width.toDp() } < 560.dp)
                    WebPage(web, Modifier.weight(1f).fillMaxWidth())
                    if (web.floating) Box(Modifier.fillMaxWidth().height(20.dp).background(FolioColors.Surface))
                }
                if (web.floating) {
                    val label = stringResource(R.string.web_resize)
                    Box(Modifier.align(Alignment.BottomEnd).size(48.dp).testTag("web-resize").semantics { contentDescription = label }.pointerInput(Unit) {
                        detectDragGestures(onDragEnd = { latestSettle() }, onDragCancel = { latestSettle() }) { change, amount -> change.consume(); growth += amount }
                    }, contentAlignment = Alignment.BottomEnd) { InkSymbol(InkIcon.ResizeCorner, Modifier.padding(3.dp).size(16.dp), ChromeMuted) }
                }
            }
        }
        if (web.split) SplitDivider(beside, along, share, divider, web)
        WebDialogs(web, onPagePicture, onAddPicture)
        WebNotice(web, Modifier.align(Alignment.BottomCenter))
        BackHandler { if (web.view?.hasFocus() == true && web.canGoBack) web.view?.goBack() else web.close() }
    }
}

/** The bar between the note and the page. Both are laid out again only when it is let go: resizing a full page of ink on each move is slow. */
@Composable
private fun BoxScope.SplitDivider(beside: Boolean, along: Int, share: Int, thickness: Int, web: WebPanelState) {
    var moved by remember { mutableFloatStateOf(0f) }
    val label = stringResource(R.string.web_divider)
    val latest by rememberUpdatedState { by: Float -> web.share((share + if (beside) -by else by) / (along - thickness).coerceAtLeast(1)) }
    val start = if (beside) along - share - thickness else share
    val length = DividerSize
    Box((if (beside) Modifier.fillMaxHeight().width(length) else Modifier.fillMaxWidth().height(length))
        .graphicsLayer { if (beside) translationX = start + moved else translationY = start + moved }
        .background(FolioColors.SurfaceRaised).testTag("web-divider").semantics { contentDescription = label }
        .pointerInput(beside) {
            // The bar moves under the finger, so what is added up are the finger's own steps.
            detectDragGestures(onDragEnd = { latest(moved); moved = 0f }, onDragCancel = { moved = 0f }) { change, amount ->
                change.consume(); moved += if (beside) amount.x else amount.y
            }
        }, contentAlignment = Alignment.Center) {
        Box((if (beside) Modifier.size(4.dp, 40.dp) else Modifier.size(40.dp, 4.dp)).background(ChromeMuted, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun WebBar(web: WebPanelState, moving: Modifier, narrow: Boolean) {
    @Composable fun pages() {
        InkToolButton(InkIcon.Back, stringResource(R.string.web_back), { web.view?.goBack() }, enabled = web.canGoBack, buttonSize = 48.dp, tag = "Web back")
        InkToolButton(InkIcon.Forward, stringResource(R.string.web_forward), { web.view?.goForward() }, enabled = web.canGoForward, buttonSize = 48.dp, tag = "Web forward")
        if (web.progress < 100) InkToolButton(InkIcon.WebStop, stringResource(R.string.web_stop), { web.view?.stopLoading(); web.onProgress(100) }, buttonSize = 48.dp, tag = "Web stop")
        else InkToolButton(InkIcon.RotateRight, stringResource(R.string.web_reload), { web.reload() }, enabled = !web.blank, buttonSize = 48.dp, tag = "Web reload")
    }
    @Composable fun panel() {
        if (web.floating) InkToolButton(InkIcon.WebSplit, stringResource(R.string.web_beside), { web.float(false) }, buttonSize = 48.dp, tag = "Web beside")
        else InkToolButton(InkIcon.WebWindow, stringResource(R.string.web_window), { web.float(true) }, buttonSize = 48.dp, tag = "Web window")
        WebMenu(web)
        InkToolButton(InkIcon.Close, stringResource(R.string.web_close), { web.close() }, buttonSize = 48.dp, tag = "Web close")
    }
    Column(moving.fillMaxWidth().background(FolioColors.Surface)) {
        if (web.floating) Box(Modifier.fillMaxWidth().height(12.dp).testTag("web-move"), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.size(40.dp, 4.dp).background(ChromeMuted, RoundedCornerShape(2.dp)))
        }
        if (narrow) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { pages(); Spacer(Modifier.weight(1f)); panel() }
            AddressField(web, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp))
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { pages(); AddressField(web, Modifier.weight(1f).padding(horizontal = 6.dp)); panel() }
        if (web.progress < 100) LinearProgressIndicator({ web.progress / 100f }, Modifier.fillMaxWidth().height(2.dp)) else Box(Modifier.fillMaxWidth().height(2.dp)) {
            HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = ChromeLine)
        }
    }
}

/** One field for addresses and searches. At rest it names the site the page is really on. */
@Composable
private fun AddressField(web: WebPanelState, modifier: Modifier) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    val hint = stringResource(R.string.web_field)
    val site = siteName(web.address)
    BasicTextField(if (editing) field else TextFieldValue(site), { if (editing) field = it },
        modifier.height(48.dp).padding(vertical = 3.dp).background(FolioColors.SurfaceRaised, RoundedCornerShape(21.dp)).testTag("web-address").semantics { contentDescription = hint }
            .onFocusChanged {
                if (it.isFocused && !editing) field = TextFieldValue(web.address, TextRange(0, web.address.length))
                editing = it.isFocused
            },
        singleLine = true, textStyle = TextStyle(color = ChromeInk, fontSize = 15.sp), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { webTarget(field.text, web.engine)?.let(web::go); focus.clearFocus() }),
        decorationBox = { inner ->
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (if (editing) field.text.isEmpty() else site.isEmpty()) Text(hint, color = ChromeMuted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            }
        })
}

@Composable
private fun WebMenu(web: WebPanelState) {
    var menu by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box {
        InkToolButton(InkIcon.More, stringResource(R.string.web_more), { menu = true }, buttonSize = 48.dp, tag = "Web more")
        // No penPressureFilter: it swallows the pen lifting, so a pen tap would never click (see LaserButton).
        DropdownMenu(menu, { menu = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            DropdownMenuItem({ Text(stringResource(R.string.web_open_in_browser)) }, { menu = false; web.view?.url?.let { openOutside(context, web, it) } },
                Modifier.testTag("web-open-in-browser"), enabled = !web.blank)
            HorizontalDivider(color = ChromeLine)
            Text(stringResource(R.string.web_search_with), Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp), fontSize = 12.sp, color = ChromeMuted)
            SearchEngine.entries.forEach { engine ->
                DropdownMenuItem({ Text(engine.site) }, { web.searchWith(engine); menu = false }, Modifier.testTag("web-engine-${engine.id}"),
                    leadingIcon = { RadioButton(web.engine == engine, null) })
            }
            HorizontalDivider(color = ChromeLine)
            DropdownMenuItem({ Text(stringResource(R.string.web_clear)) }, { menu = false; clearing = true }, Modifier.testTag("web-clear"))
        }
    }
    if (clearing) AlertDialog({ clearing = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }, title = { Text(stringResource(R.string.web_clear)) }, text = { Text(stringResource(R.string.web_clear_detail)) },
        confirmButton = { TextButton({ clearing = false; web.clear() }, Modifier.testTag("web-clear-confirm")) { Text(stringResource(R.string.web_clear_confirm)) } },
        dismissButton = { TextButton({ clearing = false }) { Text(stringResource(R.string.editor_cancel)) } })
}

private fun openOutside(context: Context, web: WebPanelState, address: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)) }
    catch (_: ActivityNotFoundException) { web.notice = R.string.web_no_app }
    catch (_: SecurityException) { web.notice = R.string.web_no_app }
}

/** The page itself, made when the panel opens and destroyed when it closes. */
@Composable
private fun WebPage(web: WebPanelState, modifier: Modifier) = Box(modifier.clipToBounds()) {
    val context = LocalContext.current
    key(web.generation) {
        // A device can have no WebView, or be updating it.
        val view = remember { runCatching { NoteWebView(context, web) }.getOrNull()?.also { made -> web.view = made; web.address.takeIf(String::isNotEmpty)?.let(made::open) } }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(view, lifecycle) {
            val observer = LifecycleEventObserver { _, event -> when (event) { Lifecycle.Event.ON_PAUSE -> view?.onPause(); Lifecycle.Event.ON_RESUME -> view?.onResume(); else -> Unit } }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                web.answerFile(null)
                if (web.view === view) web.view = null
                view?.run { stopLoading(); (parent as? android.view.ViewGroup)?.removeView(this); destroy() }
                val app = context.applicationContext
                Thread { WebPictures.clean(app, pages = true) }.start()
            }
        }
        when {
            view == null -> WebMessage(stringResource(R.string.web_missing), null)
            else -> {
                AndroidView({ view }, Modifier.fillMaxSize().testTag("web-page"))
                val problem = web.problem
                if (problem != null) Column(Modifier.fillMaxSize().background(FolioColors.Surface)) {
                    WebMessage(stringResource(R.string.web_problem), stringResource(if (problem == WebProblem.NotSecure) R.string.web_problem_secure else R.string.web_problem_detail)) {
                        Button({ web.reload() }, Modifier.testTag("web-retry")) { Text(stringResource(R.string.main_try_again)) }
                    }
                } else if (web.blank) Box(Modifier.fillMaxSize().background(FolioColors.Surface)) { WebMessage(stringResource(R.string.web_start), stringResource(R.string.web_start_detail)) }
            }
        }
    }
}

@Composable
private fun WebMessage(title: String, detail: String?, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).semantics { liveRegion = LiveRegionMode.Polite },
    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ChromeInk, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    detail?.let { Text(it, Modifier.widthIn(max = 420.dp), fontSize = 14.sp, color = ChromeMuted, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    action()
}

/** What a page asks for and the person decides: a file, a picture for the note, another app. */
@Composable
private fun WebDialogs(web: WebPanelState, onPagePicture: () -> Unit, onAddPicture: (String) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        web.answerFile(if (result.resultCode == Activity.RESULT_OK) WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data) else null)
    }
    // Once the picker or the picture of the page is on its way, the question must not come back.
    var answering by remember(web.fileRequest) { mutableStateOf(false) }
    fun pick(request: WebFileRequest) {
        answering = true
        try { picker.launch(request.params.createIntent()) } catch (_: ActivityNotFoundException) { web.answerFile(null); web.notice = R.string.web_no_app }
    }
    web.fileRequest?.takeIf { !answering }?.let { request ->
        if (!request.pictures) LaunchedEffect(request) { pick(request) }
        else {
            val site = siteName(web.address)
            AlertDialog({ web.answerFile(null) }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("web-file"), title = { Text(stringResource(R.string.web_file_title)) }, text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebChoice(InkIcon.Paper, stringResource(R.string.web_file_page), stringResource(R.string.web_file_page_detail, site), "web-file-page") { answering = true; onPagePicture() }
                    WebChoice(InkIcon.Insert, stringResource(R.string.web_file_choose), stringResource(R.string.web_file_choose_detail), "web-file-choose") { pick(request) }
                }
            }, confirmButton = { TextButton({ web.answerFile(null) }) { Text(stringResource(R.string.editor_cancel)) } })
        }
    }
    web.picture?.let { picture ->
        AlertDialog({ web.picture = null }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("web-picture"), title = { Text(stringResource(R.string.web_picture_title)) },
            text = { Text(stringResource(R.string.web_picture_detail)) },
            confirmButton = { TextButton({ web.picture = null; onAddPicture(picture) }, Modifier.testTag("web-picture-add")) { Text(stringResource(R.string.web_picture_add)) } },
            dismissButton = { TextButton({ web.picture = null }) { Text(stringResource(R.string.editor_cancel)) } })
    }
    web.outside?.let { address ->
        AlertDialog({ web.outside = null }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("web-outside"), title = { Text(stringResource(R.string.web_outside_title)) },
            text = { Text(address, maxLines = 4, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton({ web.outside = null; openOutside(context, web, address) }) { Text(stringResource(R.string.web_outside_open)) } },
            dismissButton = { TextButton({ web.outside = null }) { Text(stringResource(R.string.editor_cancel)) } })
    }
}

@Composable
private fun WebChoice(icon: InkIcon, title: String, detail: String, tag: String, onClick: () -> Unit) =
    Surface(onClick, Modifier.fillMaxWidth().testTag(tag), shape = MaterialTheme.shapes.medium, color = FolioColors.Tile, border = BorderStroke(1.dp, ChromeLine)) {
        Row(Modifier.heightIn(min = 56.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            InkSymbol(icon)
            Column(Modifier.weight(1f)) { Text(title, fontSize = 15.sp, color = ChromeInk); Text(detail, fontSize = 13.sp, color = ChromeMuted) }
        }
    }

/** A short message that takes no focus and goes by itself. */
@Composable
private fun WebNotice(web: WebPanelState, modifier: Modifier) {
    val notice = web.notice ?: return
    LaunchedEffect(notice) { delay(5_000); web.notice = null }
    Surface(modifier.padding(16.dp).widthIn(max = 480.dp).testTag("web-notice").semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 6.dp) {
        Text(stringResource(notice), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 14.sp)
    }
}
