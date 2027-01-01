package com.allient.folio

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.net.http.SslError
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import java.util.UUID

/** Notes with the mini browser open, and hands to use them. */
abstract class WebPanelScreen {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val context: Context = instrumentation.targetContext
    protected val editor = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
    protected val savedEditor = editor.all.toMap()
    internal lateinit var screen: ActivityScenario<out Activity>
    protected val id = "web-panel-${UUID.randomUUID()}"

    @Before fun setUp() {
        editor.edit().putBoolean("penSeen", true).putBoolean("liveBeautify", false).remove(PageFitChoice.KEY).remove("webFloating").remove("webPortion")
            .remove("webX").remove("webY").remove("webWidth").remove("webHeight").commit()
        portrait()
    }

    @After fun tearDown() {
        portrait()
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id })
        restore(editor, savedEditor)
    }

    /** Taps [tag] among All tools, which may have to scroll to show it. */
    internal fun openTool(tag: String) {
        tap("rail-add"); await("the tools") { node("more-tools") != null }; Thread.sleep(500)
        repeat(12) { if (node(tag)?.let { bounds(it).height() > 30 } != true) { val b = bounds(node("more-tools")!!); drag(b.exactCenterX() to b.exactCenterY(), b.exactCenterX() to b.exactCenterY() - 250f) } }
        tap(tag)
    }

    internal fun openWeb() {
        openTool("rail-web"); await("the panel") { node("web-panel") != null && web() != null }; Thread.sleep(1000)
    }
    internal fun show(body: String) {
        instrumentation.runOnMainSync { web()!!.loadDataWithBaseURL("https://folio.test/", "<html><head><meta name=viewport content='width=device-width'></head><body>$body</body></html>", "text/html", "utf-8", "https://folio.test/") }
        Thread.sleep(1500)
    }
    /** The system's bar over the words is a window tests can't see into, so its button is pressed from here. */
    internal fun addSelection() {
        instrumentation.runOnMainSync {
            val bar = web()!!.startActionMode(object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true
                override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
                override fun onDestroyActionMode(mode: ActionMode) = Unit
            }, ActionMode.TYPE_FLOATING)!!
            val add = (0 until bar.menu.size()).map(bar.menu::getItem).single { it.title == context.getString(R.string.web_add_to_note) }
            bar.menu.performIdentifierAction(add.itemId, 0)
        }
    }
    internal fun title(): String { var title = ""; instrumentation.runOnMainSync { title = web()?.title.orEmpty() }; return title }
    internal fun pressPage() {
        val at = IntArray(2); instrumentation.runOnMainSync { web()!!.getLocationOnScreen(at) }
        val density = context.resources.displayMetrics.density; val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at[0] + 60 * density, at[1] + 30 * density); Thread.sleep(60); touch(down, MotionEvent.ACTION_UP, at[0] + 60 * density, at[1] + 30 * density)
    }
    internal fun web(): NoteWebView? {
        var found: NoteWebView? = null
        fun walk(view: View) { if (view is NoteWebView) found = view; if (view is ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        val look = { screen.onActivity { walk(it.window.decorView) } }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) android.view.inspector.WindowInspector.getGlobalWindowViews().forEach(::walk) else look()
        return found
    }

    internal fun notebook(layout: String, pages: List<NotebookPage> = List(3) { NotebookPage(texts = listOf(InkText(text = "$it", x = .05f, y = .02f, size = 12f))) }, infinite: Boolean = false, block: () -> Unit) {
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Web panel probe", updatedAt = System.currentTimeMillis() + 100_000,
            pages = pages, infiniteCanvas = infinite))
        editor.edit().putString("pageLayout", layout).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            screen = scenario
            tap("notebook-$id")
            await("editor") { pages().isNotEmpty() }
            Thread.sleep(1500)
            block()
        }
    }

    internal fun pages(): List<InkCanvasView> {
        val found = mutableListOf<InkCanvasView>()
        fun walk(view: View) { if (view is InkCanvasView && view.isShown && view.width > 0) found += view; if (view is ViewGroup) repeat(view.childCount) { walk(view.getChildAt(it)) } }
        screen.onActivity { walk(it.window.decorView) }
        return found
    }

    internal fun portrait() = rotate(landscape = false)
    internal fun landscape() = rotate(landscape = true)
    internal fun rotate(landscape: Boolean) {
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            instrumentation.uiAutomation.setRotation(rotation); Thread.sleep(1800)
            val display = context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0)
            @Suppress("DEPRECATION") val size = android.graphics.Point().also(display::getRealSize)
            if ((size.x > size.y) == landscape) return
        }
        error("The display does not turn")
    }

    internal fun node(tag: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            node.viewIdResourceName?.endsWith(tag) == true -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        // A scrolled list can stay in the cache as it was.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        // Before Android 14 the cache is emptied when the service's settings are set.
        else instrumentation.uiAutomation.run { serviceInfo = serviceInfo }
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
    /** A piece of text on the screen: what has no tag, as in a dialog. */
    internal fun words(text: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            node.text?.toString() == text -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        node("today") // Empties the cache.
        return find(instrumentation.uiAutomation.rootInActiveWindow)
    }
    internal fun press(text: String) {
        await(text) { words(text) != null }; Thread.sleep(400)
        val at = bounds(requireNotNull(words(text))); val down = android.os.SystemClock.uptimeMillis()
        touch(down, android.view.MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, android.view.MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
        Thread.sleep(500)
    }
    internal fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
    internal fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(200) }
    }
    internal fun tap(tag: String) {
        await(tag) { node(tag) != null }
        val at = bounds(requireNotNull(node(tag)))
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, at.exactCenterX(), at.exactCenterY()); touch(down, MotionEvent.ACTION_UP, at.exactCenterX(), at.exactCenterY())
    }
    internal fun drag(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        val down = SystemClock.uptimeMillis()
        touch(down, MotionEvent.ACTION_DOWN, from.first, from.second)
        for (step in 1..12) { Thread.sleep(16); touch(down, MotionEvent.ACTION_MOVE, from.first + (to.first - from.first) * step / 12, from.second + (to.second - from.second) * step / 12) }
        touch(down, MotionEvent.ACTION_UP, to.first, to.second); Thread.sleep(700)
    }
    /** A stroke of the pen. */
    internal fun write(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        val down = SystemClock.uptimeMillis()
        fun pen(action: Int, x: Float, y: Float) {
            val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
        }
        pen(MotionEvent.ACTION_DOWN, from.first, from.second)
        for (step in 1..12) { Thread.sleep(16); pen(MotionEvent.ACTION_MOVE, from.first + (to.first - from.first) * step / 12, from.second + (to.second - from.second) * step / 12) }
        pen(MotionEvent.ACTION_UP, to.first, to.second); Thread.sleep(700)
    }
    internal fun touch(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        instrumentation.uiAutomation.injectInputEvent(event, true); event.recycle()
    }
    internal fun restore(preferences: android.content.SharedPreferences, saved: Map<String, *>) = preferences.edit().clear().apply {
        saved.forEach { (key, value) -> when (value) {
            is String -> putString(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value)
            is Float -> putFloat(key, value); is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        } }
    }.commit()

    /** What the address field reads. */
    internal fun shown(): String {
        fun all(n: AccessibilityNodeInfo?): String {
            if (n == null) return ""
            return n.text?.toString().orEmpty() + (0 until n.childCount).joinToString("") { all(n.getChild(it)) }
        }
        return all(node("web-address"))
    }
    internal fun script(code: String) = instrumentation.runOnMainSync { web()!!.evaluateJavascript(code, null) }
    internal fun type(address: String) {
        tap("web-address"); Thread.sleep(500)
        val arguments = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, address) }
        check(requireNotNull(node("web-address")).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) { "Nothing typed" }; Thread.sleep(300)
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_ENTER); Thread.sleep(300)
    }
    internal fun back() { instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); Thread.sleep(900) }

    /** Answers the addresses of [answers] here, so that no test uses the internet; everything else goes to the page's own client. */
    internal fun serve(answers: Map<String, () -> WebResourceResponse?>) = instrumentation.runOnMainSync {
        val view = web()!!; val own = view.webViewClient
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = own.shouldOverrideUrlLoading(view, request)
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = own.shouldInterceptRequest(view, request) ?: answers[request.url.toString()]?.invoke()
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) = own.onPageStarted(view, url, favicon)
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = own.doUpdateVisitedHistory(view, url, isReload)
            override fun onPageFinished(view: WebView, url: String?) = own.onPageFinished(view, url)
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) = own.onReceivedError(view, request, error)
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) = own.onReceivedSslError(view, handler, error)
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail) = own.onRenderProcessGone(view, detail)
        }
    }
    internal fun html(body: String): () -> WebResourceResponse = { WebResourceResponse("text/html", "utf-8", "<html><head><meta name=viewport content='width=device-width'></head><body>$body</body></html>".byteInputStream()) }
    internal fun open(address: String) { instrumentation.runOnMainSync { web()!!.loadUrl(address) }; Thread.sleep(1500) }
}
