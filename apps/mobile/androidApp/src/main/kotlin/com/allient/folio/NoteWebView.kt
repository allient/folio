package com.allient.folio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.Navigation
import androidx.webkit.NavigationListener
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONTokener

/** What the page shown in the mini browser tells its panel. */
internal interface WebPageEvents {
    /** The page of [address] is the one on the screen now. Nothing else says so: a page asked for may never come. */
    fun onShown(address: String)
    /** Nothing is loading any more, whether or not a page came. */
    fun onSettled()
    fun onProgress(percent: Int)
    /** [address] didn't open. With [replaced] the page before it is gone too. */
    fun onProblem(problem: WebProblem, address: String, replaced: Boolean)
    /** The page's process died: the view can't be used any more. */
    fun onGone()
    fun onOutside(address: String)
    fun onNotice(message: Int)
    fun onPicture(address: String)
    fun onFileAsked(accept: List<String>, params: WebChromeClient.FileChooserParams, answer: ValueCallback<Array<Uri>>)
    /** Text for the note; [whole] is false when it was cut. */
    fun onAddText(text: String, whole: Boolean)
    fun onSearchText(text: String)
    fun onMessage(message: WebMessageBox)
}

internal enum class WebProblem { NotFound, NotSecure, Certificate, Stopped }

/** A message a page shows (alert, confirm, prompt) from [site]. The page waits until it is answered, once. */
internal class WebMessageBox(val kind: Kind, val site: String, text: String?, default: String?, private var reply: JsResult?) {
    enum class Kind { Alert, Confirm, Prompt }
    val text = text.orEmpty().take(1000); val default = default.orEmpty().take(1000)
    fun answer(yes: Boolean, words: String = "") {
        val waiting = reply ?: return
        reply = null
        if (!yes) waiting.cancel() else if (waiting is JsPromptResult) waiting.confirm(words) else waiting.confirm()
    }
}

/**
 * The page of the mini browser. A website is not trusted: only https, no files or content of the app, no bridge from its
 * scripts to Folio, no camera, microphone or location, no downloads. It keeps its cookies and storage in a profile of its
 * own where the WebView allows it, apart from the live boards' ([clearBrowsingData]).
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class NoteWebView(context: Context, private val events: WebPageEvents) : WebView(context) {
    private var emptyHistory = false
    /** The last http address opened over https while a page was loading. */
    private var upgraded: String? = null
    /** The page asked for last, by the person or by the page. Set on the browser's own threads too. */
    @Volatile private var wanted = ""
    /** The page whose place the browser's error page takes: that is not a page that opened. Only until the next page is asked for, which can be the same one. */
    @Volatile private var failed: String? = null

    init {
        // Before anything else touches the view, or it stays in the shared profile.
        if (ownProfile) {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE).serviceWorkerController.serviceWorkerWebSettings.run { allowFileAccess = false; allowContentAccess = false }
            WebViewCompat.setProfile(this, PROFILE)
        }
        harden(settings)
        cookies().setAcceptThirdPartyCookies(this, false)
        webViewClient = Client()
        webChromeClient = Chrome()
        // An address that brings no page can end without a word to the two above.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.NAVIGATION_LISTENER)) WebViewCompat.addNavigationListener(this, Endings())
        setDownloadListener { _, _, _, _, _ -> events.onSettled(); events.onNotice(R.string.web_no_downloads) }
        setOnLongClickListener { pictureUnderFinger() }
        isFocusableInTouchMode = true
    }

    private fun cookies(): CookieManager = if (ownProfile) WebViewCompat.getProfile(this).cookieManager else CookieManager.getInstance()

    private fun harden(settings: WebSettings) = with(settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION") run { allowFileAccessFromFileURLs = false; allowUniversalAccessFromFileURLs = false }
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // A new window opens in this same view.
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        setGeolocationEnabled(false)
        mediaPlaybackRequiresUserGesture = true
        if (Build.VERSION.SDK_INT >= 26) {
            safeBrowsingEnabled = true
            // The panel has its own Search the web; the system's opens another app.
            disabledActionModeMenuItems = WebSettings.MENU_ITEM_WEB_SEARCH
        }
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = true
        displayZoomControls = false
    }

    /** Opens [address] when it may be opened here. */
    fun open(address: String) {
        when (val link = webLink(address)) {
            WebLink.Open -> { wanted = address; loadUrl(address) }
            is WebLink.Upgrade -> { wanted = link.address; loadUrl(link.address) }
            // One too long to be read, or handed to another app, is no use to anybody.
            WebLink.Outside -> if (address == keptAddress(address)) events.onOutside(address) else events.onNotice(R.string.web_link_refused)
            WebLink.Refused -> events.onNotice(R.string.web_link_refused)
        }
    }

    private fun pictureUnderFinger(): Boolean {
        val hit = hitTestResult
        if (hit.type != HitTestResult.IMAGE_TYPE && hit.type != HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return false
        // On a picture that is a link, the hit may name the link: the node says where the picture itself is.
        val answer = Handler(Looper.getMainLooper()) { message ->
            (message.data.getString("src") ?: hit.extra)?.let(events::onPicture)
            true
        }.obtainMessage()
        requestFocusNodeHref(answer)
        return true
    }

    /** The words selected on the page, given to [use], and whether they are all there: a page can hold a book. */
    private fun selection(use: (String, Boolean) -> Unit) = evaluateJavascript("window.getSelection().toString().slice(0,${LONGEST_TEXT + 1})") { json ->
        // The page can change what its own functions answer: the limit counts here.
        val read = if (json == null || json.length > LONGEST_TEXT * 8) null else runCatching { JSONTokener(json).nextValue() as? String }.getOrNull()
        val text = read.orEmpty().take(LONGEST_TEXT).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim()
        if (text.isEmpty()) events.onNotice(R.string.web_text_none) else use(text, read.orEmpty().length <= LONGEST_TEXT)
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? =
        super.startActionMode(callback?.let(::NoteItems), type)

    /** The usual bar over selected words, with Folio's two actions first. */
    private inner class NoteItems(private val inner: ActionMode.Callback) : ActionMode.Callback2() {
        private fun addItems(menu: Menu) {
            if (menu.findItem(ADD_TO_NOTE) != null) return
            menu.add(Menu.NONE, ADD_TO_NOTE, 0, R.string.web_add_to_note).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            menu.add(Menu.NONE, SEARCH_WEB, 1, R.string.web_search_web).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean = inner.onCreateActionMode(mode, menu).also { if (it) addItems(menu) }
        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean { val changed = inner.onPrepareActionMode(mode, menu); addItems(menu); return changed }
        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val use: (String, Boolean) -> Unit = when (item.itemId) { ADD_TO_NOTE -> events::onAddText; SEARCH_WEB -> { text, _ -> events.onSearchText(text) }; else -> return inner.onActionItemClicked(mode, item) }
            // Closing the bar clears the selection, so it is read first.
            selection { text, whole -> mode.finish(); use(text, whole) }
            return true
        }
        override fun onDestroyActionMode(mode: ActionMode) = inner.onDestroyActionMode(mode)
        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (inner is ActionMode.Callback2) inner.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
        }
    }

    /** Forgets cookies, storage, cache and history of the mini browser. What live boards keep stays. */
    fun clearBrowsingData() {
        stopLoading()
        emptyHistory = true
        loadUrl(BLANK)
        clearCache(true)
        clearFormData()
        cookies().run { removeAllCookies(null); flush() }
        if (ownProfile) {
            val profile = WebViewCompat.getProfile(this)
            profile.webStorage.let {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(it) {} else it.deleteAllData()
            }
        } else WebStorage.getInstance().run {
            // An older WebView keeps one storage for the whole app: the boards' part of it is left alone.
            getOrigins { origins -> origins?.keys?.filterIsInstance<String>()?.filterNot(::isLiveBoardOrigin)?.forEach(::deleteOrigin) }
        }
    }

    /** Lets the page go, for good. */
    fun end() {
        stopLoading(); (parent as? android.view.ViewGroup)?.removeView(this)
        destroy()
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) { wanted = request.url.toString(); failed = null }
            return null
        }
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val address = request.url.toString()
            if (!request.isForMainFrame) return webLink(address) != WebLink.Open && request.url.scheme !in FrameSchemes
            if (webLink(address) == WebLink.Open) { wanted = address; return false }
            (webLink(address) as? WebLink.Upgrade)?.let {
                // The secure page sends back to the plain one: there is no secure one to show.
                if (it.address == upgraded) events.onProblem(WebProblem.NotSecure, address, false) else { upgraded = it.address; wanted = it.address; loadUrl(it.address) }
                return true
            }
            // A script can't throw the person out to another app or fill the panel with notices.
            if (request.hasGesture()) open(address)
            return true
        }
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            // Links are checked above; a form or a redirect that slips through is stopped here.
            if (url != null && webLink(url) is WebLink.Upgrade) { stopLoading(); events.onProblem(WebProblem.NotSecure, url, false) }
        }
        /** Called when a page takes the screen, and only then: the one place the address may come from. */
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            val error = url != null && url == failed
            failed = null
            if (error) return
            events.onShown(url.orEmpty())
        }
        // Also called for pages that never opened, so [url] says nothing about what is on the screen.
        override fun onPageFinished(view: WebView, url: String?) {
            if (emptyHistory && url == BLANK) { emptyHistory = false; clearHistory() }
            upgraded = null
            events.onSettled()
        }
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val address = request.url.toString()
            failed = address
            events.onProblem(if (webLink(address) is WebLink.Upgrade) WebProblem.NotSecure else WebProblem.NotFound, address, true)
        }
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // A picture or script with a bad certificate is only left out; the page asked for is said.
            val address = error.url.orEmpty()
            if (siteName(address).isNotEmpty() && siteName(address) == siteName(wanted)) events.onProblem(WebProblem.Certificate, address, false)
        }
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { events.onGone(); return true }
    }

    /** Says when the page asked for last turns out to bring none. */
    private inner class Endings : NavigationListener {
        private var last: Navigation? = null
        override fun onNavigationStarted(navigation: Navigation) { last = navigation }
        override fun onNavigationCompleted(navigation: Navigation) { if (navigation == last && !navigation.didCommit()) events.onSettled() }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = events.onProgress(newProgress)
        override fun onPermissionRequest(request: PermissionRequest) { request.deny(); events.onNotice(R.string.web_no_permissions) }
        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        override fun onShowFileChooser(view: WebView, answer: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            events.onFileAsked(params.acceptTypes?.toList().orEmpty(), params, answer)
            return true
        }
        private fun ask(kind: WebMessageBox.Kind, url: String?, text: String?, default: String?, reply: JsResult): Boolean { events.onMessage(WebMessageBox(kind, siteName(url.orEmpty()), text, default, reply)); return true }
        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult) = ask(WebMessageBox.Kind.Alert, url, message, null, result)
        override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult) = ask(WebMessageBox.Kind.Confirm, url, message, null, result)
        override fun onJsPrompt(view: WebView, url: String?, message: String?, default: String?, result: JsPromptResult) = ask(WebMessageBox.Kind.Prompt, url, message, default, result)
        /** A page can't keep the person from leaving it. */
        override fun onJsBeforeUnload(view: WebView, url: String?, message: String?, result: JsResult): Boolean { result.confirm(); return true }
        // What a page writes to its console may hold what the person reads: it never reaches the system log.
        override fun onConsoleMessage(message: android.webkit.ConsoleMessage) = true
    }

    companion object {
        const val BLANK = "about:blank"
        /** The mini browser's own cookies and storage. */
        const val PROFILE = "web"
        /** More words than any page of a note holds. */
        const val LONGEST_TEXT = 20_000
        private const val ADD_TO_NOTE = 0x0F0110
        private const val SEARCH_WEB = 0x0F0111
        private val FrameSchemes = setOf("about", "data", "blob")
        val ownProfile: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }
}

/** Whether [origin] ("https://excalidraw.com") keeps live boards. */
internal fun isLiveBoardOrigin(origin: String): Boolean = siteName(origin).substringBefore(':').let { it == "excalidraw.com" || it.endsWith(".excalidraw.com") }
