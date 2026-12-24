package com.allient.folio

import android.annotation.SuppressLint
import android.content.Context
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.print.PdfPrinter
import android.print.PrintAttributes
import android.util.Log
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** MIME types of the legacy (97–2003) Office formats, imported as typed text by [NotebookFiles.importLegacyOfficePages]. */
internal const val LEGACY_WORD_MIME = "application/msword"
internal const val LEGACY_POWERPOINT_MIME = "application/vnd.ms-powerpoint"

/** Word and PowerPoint files and Anki decks, by extension: the reader can't show them, so they always become notebooks. */
internal val NOTEBOOK_ONLY_IMPORTS: Map<String, String> = OfficeRenderer.Kind.entries.associate { it.extension to it.mimeType } +
    mapOf("doc" to LEGACY_WORD_MIME, "ppt" to LEGACY_POWERPOINT_MIME) + AnkiImport.extensions.associateWith { AnkiImport.MIME }

/**
 * Lays out a Word (.docx) or PowerPoint (.pptx) file and prints it to a PDF, fully offline: an off-screen WebView
 * runs the bundled renderer in `assets/office` (docx-preview, @pptx-editor.dev/core, metric-compatible fonts) and
 * Android's print adapter writes one PDF page per document page or slide. Nothing leaves the device: the page is
 * served by [WebViewAssetLoader] and every other request gets an empty response (listed in [blockedRequests]).
 */
internal class OfficeRenderer(private val context: Context) {
    enum class Kind(val extension: String, val mimeType: String) {
        Docx("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        Pptx("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    }

    /** Requests the renderer tried to make outside the bundled assets and the input file (always refused). */
    val blockedRequests: List<String> get() = synchronized(blocked) { blocked.toList() }
    private val blocked = Collections.synchronizedList(mutableListOf<String>())
    private val main = Handler(Looper.getMainLooper())

    /**
     * Renders [source] into [target] (a PDF). Blocks the calling worker thread (never the main thread) until the PDF
     * is written or [timeoutMs] passes. Failures are [UserInputException]s with a translatable message.
     * With [liftText], the text is taken off the pages (the PDF keeps only the design) and returned as blocks with
     * their font files; the caller owns those files ([OfficeText.deleteFiles]).
     */
    fun renderToPdf(source: File, kind: Kind, target: File, allowFontDownload: Boolean = false, liftText: Boolean = false, timeoutMs: Long = TIMEOUT_MS): OfficeText? {
        check(Looper.myLooper() != Looper.getMainLooper()) { "OfficeRenderer.renderToPdf must not run on the main thread" }
        val latch = CountDownLatch(1)
        var failure: Throwable? = null
        var webView: WebView? = null
        val cancel = CancellationSignal()
        val collector = OfficeText.Collector(context.cacheDir)
        var text: OfficeText? = null
        val fonts = OfficeFonts(context).forDocument(source, allowFontDownload)
        if (fonts.isNotEmpty()) Log.i(TAG, "Fonts for the document's scripts: ${fonts.joinToString { "${it.family} ${it.weight} (${it.origin})" }}")
        fun complete(error: Throwable?) { if (latch.count > 0L) { failure = error; latch.countDown() } }
        main.post {
            try { webView = createWebView(source, kind, fonts, liftText, collector, { text = it }, target, cancel, ::complete) }
            catch (error: Throwable) { complete(error) }
        }
        try {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                cancel.cancel()
                throw UserInputException(R.string.error_office_timeout, "Rendering the ${kind.extension} file took longer than ${timeoutMs / 1000} s.")
            }
            failure?.let { error ->
                if (error is UserInputException) throw error
                throw UserInputException(R.string.error_office_unreadable, "Could not render the ${kind.extension} file: ${error.message}", cause = error)
            }
            return text
        } catch (error: Throwable) {
            collector.discard()
            text?.deleteFiles()
            throw error
        } finally {
            main.post { webView?.run { stopLoading(); removeJavascriptInterface(BRIDGE); destroy() } }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(
        source: File, kind: Kind, fonts: List<OfficeFonts.Font>, liftText: Boolean, collector: OfficeText.Collector, onText: (OfficeText?) -> Unit,
        target: File, cancel: CancellationSignal, complete: (Throwable?) -> Unit,
    ): WebView {
        val loader = WebViewAssetLoader.Builder()
            // The renderer fetches its input relative to the page: ./input/document.
            .addPathHandler("/assets/office/input/") { path ->
                if (path == "document") WebResourceResponse(kind.mimeType, null, source.inputStream()) else null
            }
            // Fonts for the scripts the bundled ones lack (OfficeFonts): ./fonts/index.json lists them as ./fonts/<n>.
            .addPathHandler("/assets/office/fonts/") { path ->
                when {
                    path == "index.json" -> {
                        val list = org.json.JSONArray()
                        fonts.forEachIndexed { index, font ->
                            list.put(JSONObject().put("file", index.toString()).put("family", font.family).put("weight", font.weight).put("style", "normal"))
                        }
                        WebResourceResponse("application/json", "utf-8", ByteArrayInputStream(list.toString().toByteArray()))
                    }
                    else -> path.toIntOrNull()?.let(fonts::getOrNull)?.let { font ->
                        try { WebResourceResponse("font/ttf", null, font.open()) } catch (error: java.io.IOException) { Log.w(TAG, "Font ${font.origin} unreadable", error); null }
                    }
                }
            }
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        val webView = WebView(context)
        webView.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            // The renderer lays out at CSS pixels; keep the viewport 1:1 so print sizes match.
            useWideViewPort = false
            loadWithOverviewMode = false
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) WebSettingsCompat.setSafeBrowsingEnabled(webView.settings, false)
        // Off screen: give it a size so layout and rendering run, and keep it out of accessibility.
        webView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        webView.measure(View.MeasureSpec.makeMeasureSpec(VIEW_WIDTH, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(VIEW_HEIGHT, View.MeasureSpec.EXACTLY))
        webView.layout(0, 0, VIEW_WIDTH, VIEW_HEIGHT)
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val url = request.url
                if (url.scheme == "https" && url.host == WebViewAssetLoader.DEFAULT_DOMAIN) loader.shouldInterceptRequest(url)?.let { return it }
                blocked += url.toString()
                Log.w(TAG, "Blocked request from the Office renderer: ${url.scheme}://${url.host}")
                return WebResourceResponse("text/plain", null, 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
            // A document too large for the renderer process must fail the import, not crash the app.
            @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.O)
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                complete(IllegalStateException("Renderer process gone (crashed: ${detail.didCrash()})"))
                return true
            }
        }
        webView.addJavascriptInterface(Bridge(collector) { json -> main.post { onRendered(webView, json, collector, onText, target, cancel, complete) } }, BRIDGE)
        webView.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/office/index.html?kind=${kind.extension}${if (liftText) "&text=1" else ""}")
        return webView
    }

    private fun onRendered(
        webView: WebView, json: String, collector: OfficeText.Collector, onText: (OfficeText?) -> Unit,
        target: File, cancel: CancellationSignal, complete: (Throwable?) -> Unit,
    ) {
        try {
            val result = JSONObject(json)
            onText(collector.text(result))
            if (!result.optBoolean("ok")) { complete(IllegalStateException("Renderer: ${result.optString("error")}")); return }
            Log.d(TAG, "Rendered ${result.optInt("sections")} sections; fonts: ${result.optJSONArray("fonts")}")
            val widthPt = result.getDouble("widthPt"); val heightPt = result.getDouble("heightPt")
            require(widthPt > 0 && heightPt > 0) { "Renderer reported an empty page size" }
            val media = PrintAttributes.MediaSize("folio-office", "Document", (widthPt / 72.0 * 1000).roundToInt(), (heightPt / 72.0 * 1000).roundToInt())
            val attributes = PrintAttributes.Builder()
                .setMediaSize(media)
                .setResolution(PrintAttributes.Resolution("folio", "Folio", 300, 300))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()
            PdfPrinter(attributes).print(webView.createPrintDocumentAdapter("folio-office"), target, cancel, complete)
        } catch (error: Throwable) { complete(error) }
    }

    /**
     * The renderer page calls `FolioOffice.face(id, base64)` for each font file its lifted text uses, then
     * `FolioOffice.done(json)` once, after the layout and fonts settle.
     */
    private class Bridge(private val collector: OfficeText.Collector, private val onDone: (String) -> Unit) {
        @JavascriptInterface fun face(id: String, base64: String) = collector.add(id, base64)
        @JavascriptInterface fun done(json: String) = onDone(json)
    }

    private companion object {
        const val TAG = "OfficeRenderer"
        const val BRIDGE = "FolioOffice"
        const val TIMEOUT_MS = 120_000L
        const val VIEW_WIDTH = 1200
        const val VIEW_HEIGHT = 1920
    }
}
