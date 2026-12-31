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
internal class WebFileRequest(val site: String, val pictures: Boolean, val params: WebChromeClient.FileChooserParams, private var reply: ValueCallback<Array<Uri>>?) {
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
    /** The page that is on the screen, "" for the start screen. Never one that was only asked for. */
    var address by mutableStateOf("")
        private set
    /** What the person asked for and has not come yet; shown as loading. */
    var pending by mutableStateOf(address.ifEmpty { null })
        private set
    /** The address [problem] is about. */
    private var failed = ""
    /** Whether the browser's own error page took the place of the page before. */
    private var replaced = false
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
    var message by mutableStateOf<WebMessageBox?>(null)
        private set
    /** Messages since the person last went somewhere; [silenced] counts those refused after they stopped them. */
    private var messages = 0
    private var silenced = -1
    val tooManyMessages: Boolean get() = messages > 2
    private val crashes = ArrayDeque<Long>()
    /** Text chosen on a page, for the note, and whether it is all of it. */
    var onText: (String, Boolean) -> Unit = { _, _ -> }
    var view: NoteWebView? = null

    /** The note shares the room with the panel, so its page is not the shape of a full page. */
    val split: Boolean get() = open && !floating
    val blank: Boolean get() = address.isEmpty() && problem == null
    /** What is saved with the screen, to open it again. */
    val kept: String get() = pending ?: failed.takeIf { problem != null } ?: address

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
        open = false; address = ""; pending = null; problem = null; progress = 100; canGoBack = false; canGoForward = false
        outside = null; picture = null; notice = null
        answerFile(null); quiet()
    }

    /** Opens the panel with a search for [text]. */
    fun search(text: String, with: SearchEngine = engine) { if (text.isNotBlank()) { go(searchUrl(text, with, language)); asked = text } }

    /** The words last searched for, while nothing else was opened from the field; only in memory. */
    private var asked: String? = null
    private val language get() = java.util.Locale.getDefault().language

    /** Opens what was typed: an address, or a search. */
    fun openTyped(text: String) { val target = webTarget(text, engine, language) ?: return; go(target); asked = text.takeIf { target == searchUrl(it, engine, language) } }

    fun go(target: String) {
        if (!open) roomChanged()
        quiet(); asked = null
        open = true; problem = null; pending = keptAddress(target).ifEmpty { null }; progress = 0
        view?.open(target)
    }

    /** Gives the new [made] page its first address. */
    fun begin(made: NoteWebView) {
        view = made
        if (problem == null) pending?.let { progress = 0; made.open(it) }
    }

    /** The page before; from an error, whatever was there before it. */
    fun back() {
        quiet()
        if (problem != null) {
            problem = null
            if (!replaced) return
            if (view?.canGoBack() != true) { address = ""; return }
        }
        view?.goBack()
    }
    fun forward() { quiet(); problem = null; view?.goForward() }
    fun stop() { view?.stopLoading(); onSettled() }

    /** The person went somewhere: what the page asked is refused, and messages are heard again. */
    private fun quiet() { message?.answer(false); message = null; messages = 0; silenced = -1 }

    fun float(value: Boolean) { roomChanged(); floating = value; preferences.edit().putBoolean("webFloating", value).apply() }
    /** Searches with [value] from now on, and again for what was asked. */
    fun searchWith(value: SearchEngine) { engine = value; preferences.edit().putString("webEngine", value.id).apply(); if (open) asked?.let(::search) }
    fun share(value: Float) { roomChanged(); portion = value.coerceIn(PORTIONS); preferences.edit().putFloat("webPortion", portion).apply() }
    fun place(value: WindowBox) {
        window = value
        preferences.edit().putFloat("webX", value.x).putFloat("webY", value.y).putFloat("webWidth", value.width).putFloat("webHeight", value.height).apply()
    }
    /** Answers [request] and no other: what was chosen for one website never goes to the next that asks. */
    fun answerFile(files: Array<Uri>?, request: WebFileRequest? = fileRequest) { request?.answer(files); if (request === fileRequest) fileRequest = null }
    fun clear() { quiet(); view?.clearBrowsingData(); address = ""; pending = null; problem = null; notice = R.string.web_cleared }
    fun reload() {
        if (problem != null) go(failed)
        else if (address.isNotEmpty()) { quiet(); progress = 0; view?.reload() }
    }

    override fun onShown(address: String) {
        // Only https pages open here; the browser's own empty page, whatever it is called, is the start screen.
        val site = siteName(this.address)
        this.address = if (siteName(address).isEmpty()) "" else keptAddress(address)
        if (siteName(this.address) != site) { answerFile(null); outside = null; picture = null }
        pending = null; problem = null
        moves()
    }
    override fun onSettled() { pending = null; progress = 100; moves() }
    private fun moves() { canGoBack = view?.canGoBack() == true; canGoForward = view?.canGoForward() == true }
    // An address that brings no page (a file, an empty answer) ends with this alone.
    override fun onProgress(percent: Int) { if (percent >= 100) onSettled() else progress = percent }
    override fun onProblem(problem: WebProblem, address: String, replaced: Boolean) {
        // The browser gives up a page whose certificate was refused as "not found" right after.
        if (this.problem == WebProblem.Certificate && problem == WebProblem.NotFound) { this.replaced = replaced; return }
        quiet(); answerFile(null)
        this.problem = problem; this.replaced = replaced; failed = keptAddress(address); pending = null; progress = 100
        moves()
    }
    override fun onGone() {
        quiet(); answerFile(null)
        val now = android.os.SystemClock.uptimeMillis()
        crashes.addLast(now); while (now - crashes.first() > CRASH_MILLIS) crashes.removeFirst()
        view = null; canGoBack = false; canGoForward = false
        val last = kept; address = ""
        // A page that brings its process down each time is not opened for ever.
        if (crashes.size > CRASHES) leave(last) else { pending = last.ifEmpty { null }; notice = R.string.web_gone; generation++ }
    }
    /** Ends the page: a new, empty view takes its place, and [last] is opened again only when the person says so. */
    private fun leave(last: String) {
        view = null; address = ""; canGoBack = false; canGoForward = false
        problem = WebProblem.Stopped; failed = last; replaced = true; pending = null; progress = 100
        generation++
    }
    override fun onMessage(message: WebMessageBox) {
        if (silenced >= 0) {
            message.answer(false)
            // It goes on asking: the page itself is ended, or its loop would keep the screen busy.
            if (++silenced == STUBBORN) leave(address)
            return
        }
        this.message?.answer(false)
        messages++; this.message = message
    }
    fun answerMessage(yes: Boolean, words: String = "") { message?.answer(yes, words); message = null }
    fun stopMessages() { silenced = 0; answerMessage(false) }
    override fun onOutside(address: String) { outside = address }
    override fun onNotice(message: Int) { notice = message }
    override fun onPicture(address: String) { picture = address }
    override fun onFileAsked(accept: List<String>, params: WebChromeClient.FileChooserParams, answer: ValueCallback<Array<Uri>>) {
        answerFile(null)
        fileRequest = WebFileRequest(siteName(address), takesPictures(accept), params, answer)
    }
    override fun onAddText(text: String, whole: Boolean) = onText(text, whole)
    override fun onSearchText(text: String) = search(text)

    /** Where the small window is ([x] and [y]: 0 at the start and top, 1 at the end and bottom of the free room) and its size. */
    data class WindowBox(val x: Float, val y: Float, val width: Float, val height: Float)

    companion object {
        val PORTIONS = SplitShares
        /** A page may crash this often within [CRASH_MILLIS] and be opened again. */
        private const val CRASHES = 2
        private const val CRASH_MILLIS = 60_000L
        /** Messages refused after the person stopped them before the page is ended. */
        private const val STUBBORN = 20
    }
}

@Composable
internal fun rememberWebPanel(preferences: SharedPreferences): WebPanelState =
    rememberSaveable(saver = listSaver({ listOf(it.open, it.kept) }, { WebPanelState(preferences, it[0] as Boolean, it[1] as String) })) { WebPanelState(preferences) }

internal val DividerSize = 24.dp
/** How much of the room the side next to a note can have. */
internal val SplitShares = .25f.. .75f
private val SmallestWindow = 280.dp
private val SmallestWindowHeight = 260.dp

/**
 * [note] with the mini browser beside it, above it on a tall screen, or in a small window over it. A book has no page to give
 * a website and takes no pictures: there [onPagePicture] and [onAddPicture] are null, and neither is offered.
 */
@Composable
internal fun WebSplit(web: WebPanelState, modifier: Modifier, onPagePicture: (() -> Unit)?, onAddPicture: ((String) -> Unit)?, note: @Composable () -> Unit) {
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
        if (web.split) SplitDivider(beside, along, share, divider, stringResource(R.string.web_divider), "web-divider", web::share)
        WebDialogs(web, onPagePicture, onAddPicture)
        WebNotice(web, Modifier.align(Alignment.BottomCenter))
        BackHandler { if (web.problem != null || (web.view?.hasFocus() == true && web.canGoBack)) web.back() else web.close() }
    }
}

/** The bar between the note and the page. Both are laid out again only when it is let go: resizing a full page of ink on each move is slow. */
@Composable
internal fun BoxScope.SplitDivider(beside: Boolean, along: Int, share: Int, thickness: Int, label: String, tag: String, onShare: (Float) -> Unit) {
    var moved by remember { mutableFloatStateOf(0f) }
    val latest by rememberUpdatedState { by: Float -> onShare((share + if (beside) -by else by) / (along - thickness).coerceAtLeast(1)) }
    val start = if (beside) along - share - thickness else share
    val length = DividerSize
    Box((if (beside) Modifier.fillMaxHeight().width(length) else Modifier.fillMaxWidth().height(length))
        .graphicsLayer { if (beside) translationX = start + moved else translationY = start + moved }
        .background(FolioColors.SurfaceRaised).testTag(tag).semantics { contentDescription = label }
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
        InkToolButton(InkIcon.Back, stringResource(R.string.web_back), { web.back() }, enabled = web.canGoBack || web.problem != null, buttonSize = 48.dp, tag = "Web back")
        InkToolButton(InkIcon.Forward, stringResource(R.string.web_forward), { web.forward() }, enabled = web.canGoForward, buttonSize = 48.dp, tag = "Web forward")
        if (web.progress < 100) InkToolButton(InkIcon.WebStop, stringResource(R.string.web_stop), { web.stop() }, buttonSize = 48.dp, tag = "Web stop")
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

/**
 * One field for addresses and searches. At rest it names the site whose page is on the screen; one that is still on its way
 * says so. A name too long for the field loses its beginning, never its end, which says whose site it is.
 */
@Composable
private fun AddressField(web: WebPanelState, modifier: Modifier) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue()) }
    val hint = stringResource(R.string.web_field)
    val waiting = web.pending
    // The browser gives names in other alphabets in their plain form (xn--…), which can't be mistaken; a typed one is made alike.
    val site = remember(web.address, waiting) { siteName(waiting ?: web.address).let { name -> if (waiting == null) name else runCatching { java.net.IDN.toASCII(name, java.net.IDN.ALLOW_UNASSIGNED) }.getOrDefault(name) } }
    val loading = stringResource(R.string.web_loading)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val written = TextStyle(color = ChromeInk, fontSize = 15.sp)
    BasicTextField(if (editing) field else TextFieldValue(""), { if (editing) field = it },
        modifier.height(48.dp).padding(vertical = 3.dp).background(FolioColors.SurfaceRaised, RoundedCornerShape(21.dp)).testTag("web-address").semantics { contentDescription = hint }
            .onFocusChanged {
                if (it.isFocused && !editing) web.kept.let { whole -> field = TextFieldValue(whole, TextRange(0, whole.length)) }
                editing = it.isFocused
            },
        singleLine = true, textStyle = written, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { web.openTyped(field.text); focus.clearFocus() }),
        decorationBox = { inner ->
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val room = constraints.maxWidth
                    fun line(name: String) = if (waiting == null) name else loading.format(name)
                    if (!editing && site.isNotEmpty()) Text(remember(site, waiting, room, loading) { line(shownSite(site) { measurer.measure(line(it), written, softWrap = false, maxLines = 1).size.width <= room }) },
                        Modifier.testTag("web-site"), style = written, color = if (waiting == null) ChromeInk else ChromeMuted, maxLines = 1, softWrap = false)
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
        DropdownMenu(menu, { menu = false }, Modifier.semantics { testTagsAsResourceId = true }) {
            DropdownMenuItem({ Text(stringResource(R.string.web_open_in_browser)) }, { menu = false; web.address.takeIf(String::isNotEmpty)?.let { openOutside(context, web, it) } },
                Modifier.testTag("web-open-in-browser"), enabled = web.address.isNotEmpty())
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
        val view = remember { runCatching { NoteWebView(context, web) }.getOrNull()?.also(web::begin) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(view, lifecycle) {
            val observer = LifecycleEventObserver { _, event -> when (event) { Lifecycle.Event.ON_PAUSE -> view?.onPause(); Lifecycle.Event.ON_RESUME -> view?.onResume(); else -> Unit } }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                web.answerFile(null); web.answerMessage(false)
                if (web.view === view) web.view = null
                view?.end()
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
                    WebMessage(stringResource(R.string.web_problem), stringResource(when (problem) {
                        WebProblem.NotSecure -> R.string.web_problem_secure; WebProblem.Certificate -> R.string.web_problem_certificate
                        WebProblem.Stopped -> R.string.web_problem_stopped; WebProblem.NotFound -> R.string.web_problem_detail
                    })) {
                        Button({ web.reload() }, Modifier.testTag("web-retry")) { Text(stringResource(R.string.main_try_again)) }
                    }
                } else if (web.blank) Box(Modifier.fillMaxSize().background(FolioColors.Surface)) { if (web.pending == null) WebMessage(stringResource(R.string.web_start), stringResource(R.string.web_start_detail)) }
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
private fun WebDialogs(web: WebPanelState, onPagePicture: (() -> Unit)?, onAddPicture: ((String) -> Unit)?) {
    val context = LocalContext.current
    // The request the system picker is open for; another website may ask meanwhile.
    var picking by remember { mutableStateOf<WebFileRequest?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        web.answerFile(if (result.resultCode == Activity.RESULT_OK) WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data) else null, picking)
        picking = null
    }
    // Once the picker or the picture of the page is on its way, the question must not come back.
    var answering by remember(web.fileRequest) { mutableStateOf(false) }
    fun pick(request: WebFileRequest) {
        answering = true; picking = request
        try { picker.launch(request.params.createIntent()) } catch (_: ActivityNotFoundException) { web.answerFile(null); web.notice = R.string.web_no_app }
    }
    web.fileRequest?.takeIf { !answering }?.let { request ->
        if (!request.pictures || onPagePicture == null) LaunchedEffect(request) { pick(request) }
        else {
            AlertDialog({ web.answerFile(null) }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("web-file"), title = { Text(stringResource(R.string.web_file_title)) }, text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebChoice(InkIcon.Paper, stringResource(R.string.web_file_page), stringResource(R.string.web_file_page_detail, request.site), "web-file-page") { answering = true; onPagePicture() }
                    WebChoice(InkIcon.Insert, stringResource(R.string.web_file_choose), stringResource(R.string.web_file_choose_detail), "web-file-choose") { pick(request) }
                }
            }, confirmButton = { TextButton({ web.answerFile(null) }) { Text(stringResource(R.string.editor_cancel)) } })
        }
    }
    web.message?.let { message ->
        var words by remember(message) { mutableStateOf(message.default) }
        AlertDialog({ web.answerMessage(false) }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("web-message"),
            title = { Text(stringResource(R.string.web_says, message.site.ifEmpty { stringResource(R.string.web_tool) }.takeLast(60)), maxLines = 3, overflow = TextOverflow.StartEllipsis) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message.text)
                if (message.kind == WebMessageBox.Kind.Prompt) OutlinedTextField(words, { words = it.take(1000) }, singleLine = true)
                if (web.tooManyMessages) TextButton({ web.stopMessages() }, Modifier.testTag("web-message-stop")) { Text(stringResource(R.string.web_says_stop)) }
            } },
            confirmButton = { TextButton({ web.answerMessage(true, words) }, Modifier.testTag("web-message-ok")) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = if (message.kind == WebMessageBox.Kind.Alert) null else { { TextButton({ web.answerMessage(false) }) { Text(stringResource(R.string.editor_cancel)) } } })
    }
    if (onAddPicture == null) LaunchedEffect(web.picture) { web.picture = null }
    else web.picture?.let { picture ->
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
