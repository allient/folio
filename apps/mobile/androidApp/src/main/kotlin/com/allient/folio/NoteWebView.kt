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
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONTokener

/** What the page shown in the mini browser tells its panel. */
internal interface WebPageEvents {
    fun onAddress(address: String)
    fun onProgress(percent: Int)
    fun onProblem(problem: WebProblem)
    /** The page's process died: the view can't be used any more. */
    fun onGone()
    fun onOutside(address: String)
    fun onNotice(message: Int)
    fun onPicture(address: String)
    fun onFileAsked(accept: List<String>, params: WebChromeClient.FileChooserParams, answer: ValueCallback<Array<Uri>>)
    fun onAddText(text: String)
    fun onSearchText(text: String)
}

internal enum class WebProblem { NotFound, NotSecure }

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
        setDownloadListener { _, _, _, _, _ -> events.onNotice(R.string.web_no_downloads) }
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
            WebLink.Open -> loadUrl(address)
            is WebLink.Upgrade -> loadUrl(link.address)
            WebLink.Outside -> events.onOutside(address)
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

    /** The words selected on the page, given to [use]. */
    private fun selection(use: (String) -> Unit) = evaluateJavascript("window.getSelection().toString()") { json ->
        val text = runCatching { JSONTokener(json).nextValue() as? String }.getOrNull()?.trim().orEmpty()
        if (text.isEmpty()) events.onNotice(R.string.web_text_none) else use(text)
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
            val use: (String) -> Unit = when (item.itemId) { ADD_TO_NOTE -> events::onAddText; SEARCH_WEB -> events::onSearchText; else -> return inner.onActionItemClicked(mode, item) }
            // Closing the bar clears the selection, so it is read first.
            selection { text -> mode.finish(); use(text) }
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

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val address = request.url.toString()
            if (!request.isForMainFrame) return webLink(address) != WebLink.Open && request.url.scheme !in FrameSchemes
            if (webLink(address) == WebLink.Open) return false
            (webLink(address) as? WebLink.Upgrade)?.let {
                // The secure page sends back to the plain one: there is no secure one to show.
                if (it.address == upgraded) events.onProblem(WebProblem.NotSecure) else { upgraded = it.address; loadUrl(it.address) }
                return true
            }
            // A script can't throw the person out to another app or fill the panel with notices.
            if (request.hasGesture()) open(address)
            return true
        }
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            // Links are checked above; a form or a redirect that slips through is stopped here.
            if (url != null && webLink(url) is WebLink.Upgrade) { stopLoading(); events.onProblem(WebProblem.NotSecure) }
            else events.onAddress(url.orEmpty())
        }
        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = events.onAddress(url.orEmpty())
        override fun onPageFinished(view: WebView, url: String?) {
            if (emptyHistory && url == BLANK) { emptyHistory = false; clearHistory() }
            upgraded = null
            events.onAddress(url.orEmpty())
            events.onProgress(100)
        }
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) events.onProblem(if (webLink(request.url.toString()) is WebLink.Upgrade) WebProblem.NotSecure else WebProblem.NotFound)
        }
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // A picture or script with a bad certificate is only left out; the page itself says why it stays empty.
            if (siteName(error.url.orEmpty()) == siteName(view.url ?: view.originalUrl ?: error.url.orEmpty())) events.onProblem(WebProblem.NotSecure)
        }
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { events.onGone(); return true }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = events.onProgress(newProgress)
        override fun onPermissionRequest(request: PermissionRequest) { request.deny(); events.onNotice(R.string.web_no_permissions) }
        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        override fun onShowFileChooser(view: WebView, answer: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            events.onFileAsked(params.acceptTypes?.toList().orEmpty(), params, answer)
            return true
        }
        // What a page writes to its console may hold what the person reads: it never reaches the system log.
        override fun onConsoleMessage(message: android.webkit.ConsoleMessage) = true
    }

    companion object {
        const val BLANK = "about:blank"
        /** The mini browser's own cookies and storage. */
        const val PROFILE = "web"
        private const val ADD_TO_NOTE = 0x0F0110
        private const val SEARCH_WEB = 0x0F0111
        private val FrameSchemes = setOf("about", "data", "blob")
        val ownProfile: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }
}

/** Whether [origin] ("https://excalidraw.com") keeps live boards. */
internal fun isLiveBoardOrigin(origin: String): Boolean = siteName(origin).substringBefore(':').let { it == "excalidraw.com" || it.endsWith(".excalidraw.com") }
