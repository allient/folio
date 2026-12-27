package com.allient.folio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONTokener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The page of the mini browser: what a website may and may not do. Pages are given as text, so no test uses the internet. */
class NoteWebViewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private class Events : WebPageEvents {
        val notices = mutableListOf<Int>(); val outside = mutableListOf<String>(); val texts = mutableListOf<String>(); val searches = mutableListOf<String>()
        val problems = mutableListOf<WebProblem>(); val accepted = mutableListOf<List<String>>(); val pictures = mutableListOf<String>()
        @Volatile var progress = 0
        override fun onShown(address: String) = Unit
        override fun onSettled() = Unit
        override fun onMessage(message: WebMessageBox) = message.answer(false)
        override fun onProgress(percent: Int) { progress = percent }
        override fun onProblem(problem: WebProblem, address: String, replaced: Boolean) { problems += problem }
        override fun onGone() = Unit
        override fun onOutside(address: String) { outside += address }
        override fun onNotice(message: Int) { notices += message }
        override fun onPicture(address: String) { pictures += address }
        override fun onFileAsked(accept: List<String>, params: WebChromeClient.FileChooserParams, answer: ValueCallback<Array<Uri>>) { accepted += accept; answer.onReceiveValue(null) }
        override fun onAddText(text: String, whole: Boolean) { texts += text }
        override fun onSearchText(text: String) { searches += text }
    }

    private fun page(body: String, test: (NoteWebView, Events) -> Unit) {
        val events = Events()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var view: NoteWebView
            scenario.onActivity { activity ->
                view = NoteWebView(activity, events)
                activity.setContentView(view)
                view.loadDataWithBaseURL(HOME, "<html><head><meta name=viewport content='width=device-width'></head><body style='margin:0'>$body</body></html>", "text/html", "utf-8", HOME)
            }
            await("the page") { script(view, "document.readyState") == "complete" && script(view, "document.body.children.length") != 0 }
            Thread.sleep(400)
            try { test(view, events) } finally { instrumentation.runOnMainSync { view.destroy() } }
        }
    }

    private fun script(view: NoteWebView, code: String): Any? {
        val latch = CountDownLatch(1); var answer: String? = null
        instrumentation.runOnMainSync { view.evaluateJavascript(code) { answer = it; latch.countDown() } }
        latch.await(5, TimeUnit.SECONDS)
        return answer?.let { JSONTokener(it).nextValue() }
    }
    private fun await(what: String, ready: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!ready()) { if (SystemClock.uptimeMillis() > end) error("No $what"); Thread.sleep(100) }
    }
    private fun press(view: NoteWebView, x: Float, y: Float, millis: Long = 60) {
        val at = IntArray(2); instrumentation.runOnMainSync { view.getLocationOnScreen(at) }
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at[0] + x, at[1] + y, 0).let { it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
        send(MotionEvent.ACTION_DOWN); Thread.sleep(millis); send(MotionEvent.ACTION_UP); Thread.sleep(700)
    }

    @Test fun aWebsiteGetsNothingOfTheDevice() = page("<p id=a>hello</p>") { view, events ->
        instrumentation.runOnMainSync {
            with(view.settings) {
                assertFalse(allowFileAccess); assertFalse(allowContentAccess)
                @Suppress("DEPRECATION") run { assertFalse(allowFileAccessFromFileURLs); assertFalse(allowUniversalAccessFromFileURLs) }
                assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, mixedContentMode)
                assertTrue(safeBrowsingEnabled)
            }
        }
        script(view, "window.r='';navigator.mediaDevices.getUserMedia({audio:true}).then(()=>r='yes',()=>r='no')")
        await("the refusal") { script(view, "r") == "no" }
        assertEquals(listOf(R.string.web_no_permissions), events.notices)
        script(view, "window.g='';navigator.geolocation.getCurrentPosition(()=>g='yes',()=>g='no')")
        await("the refusal of the place") { script(view, "g") == "no" }
    }

    @Test fun onlyHttpsOpensHere() = page("<a href='mailto:a@folio.test' style='display:block;height:150px;font-size:60px'>mail</a><a href='intent://x#Intent;end' style='display:block;height:150px;font-size:60px'>intent</a>" +
        "<a href='file:///sdcard/a.html' style='display:block;height:150px;font-size:60px'>file</a>") { view, events ->
        val density = context.resources.displayMetrics.density
        // A script alone can't leave for another app.
        script(view, "location.href='mailto:b@folio.test'"); Thread.sleep(500)
        press(view, 60f * density, 75f * density)
        assertEquals(listOf("mailto:a@folio.test"), events.outside)
        press(view, 60f * density, 225f * density)
        assertEquals(listOf(R.string.web_link_refused), events.notices)
        press(view, 60f * density, 375f * density)
        instrumentation.runOnMainSync { assertEquals(HOME, view.url) }
        instrumentation.runOnMainSync { view.open("content://com.allient.folio/x"); view.open("javascript:document.title='x'"); assertEquals(HOME, view.url) }
        assertEquals("", script(view, "document.title"))
    }

    @Test fun selectedWordsGoToTheNoteOrToASearch() = page("<p id=a>The quick “brown” fox</p>") { view, events ->
        script(view, "getSelection().selectAllChildren(document.getElementById('a'))")
        var mode: ActionMode? = null
        instrumentation.runOnMainSync {
            mode = view.startActionMode(object : ActionMode.Callback {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true
                override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
                override fun onDestroyActionMode(mode: ActionMode) = Unit
            }, ActionMode.TYPE_FLOATING)
        }
        val menu = requireNotNull(mode).menu
        val items = (0 until menu.size()).associate { menu.getItem(it).title.toString() to menu.getItem(it) }
        instrumentation.runOnMainSync { menu.performIdentifierAction(items.getValue(context.getString(R.string.web_search_web)).itemId, 0) }
        await("the search") { events.searches.isNotEmpty() }
        assertEquals(listOf("The quick “brown” fox"), events.searches)
    }

    @Test fun aFileIsOnlyAskedForAndAHeldPictureIsOffered() = page("<input type=file accept='image/*' style='display:block;width:300px;height:120px'><img style='display:block;width:200px;height:200px' src='${dot()}'>") { view, events ->
        val density = context.resources.displayMetrics.density
        press(view, 60f * density, 20f * density)
        assertEquals(listOf(listOf("image/*")), events.accepted)
        press(view, 100f * density, 220f * density, 900)
        assertEquals(listOf(dot()), events.pictures)
    }

    @Test fun clearingForgetsTheSiteButNotTheLiveBoards() = page("<p>x</p>") { view, _ ->
        assertEquals("1", script(view, "localStorage.a='1';document.cookie='c=1;Secure';localStorage.a"))
        instrumentation.runOnMainSync { view.clearBrowsingData() }
        Thread.sleep(1500)
        instrumentation.runOnMainSync { assertFalse(view.canGoBack()); view.loadDataWithBaseURL(HOME, "<p>x</p>", "text/html", "utf-8", HOME) }
        await("the page") { script(view, "location.host") == "folio.test" }
        assertEquals("", script(view, "(localStorage.a||'')+document.cookie"))
        assertTrue(isLiveBoardOrigin("https://excalidraw.com")); assertTrue(isLiveBoardOrigin("https://www.excalidraw.com/"))
        assertFalse(isLiveBoardOrigin("https://notexcalidraw.com")); assertFalse(isLiveBoardOrigin("https://excalidraw.com.evil.test"))
    }

    @Test fun picturesAreMadeSmallAndAnythingElseIsRefused() {
        val big = Bitmap.createBitmap(4000, 1000, Bitmap.Config.RGB_565).run { ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray() }
        val uri = WebPictures.save(context, big)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, size) }
        assertEquals(2560, size.outWidth); assertEquals(640, size.outHeight)
        val file = WebPictures.fetch(context, dot(), null)
        assertTrue(context.contentResolver.openInputStream(file)!!.use { it.read() } >= 0)
        for (bad in listOf("data:image/png;base64,aGVsbG8=", "data:text/html;base64,aGVsbG8=", "http://folio.test/a.png", "file:///data/a.png", "content://x/a.png"))
            assertThrows(bad, UserInputException::class.java) { WebPictures.fetch(context, bad, null) }
        assertThrows(UserInputException::class.java) { WebPictures.limited(ByteArrayInputStream(ByteArray(2000)), 1000) }
        assertEquals(1000, WebPictures.limited(ByteArrayInputStream(ByteArray(1000)), 1000).size)
    }

    @Test fun aPictureTakenSidewaysStandsUpright() {
        val file = java.io.File.createTempFile("sideways", ".jpg", context.cacheDir)
        val uri = try {
            file.outputStream().use { Bitmap.createBitmap(400, 200, Bitmap.Config.RGB_565).compress(Bitmap.CompressFormat.JPEG, 80, it) }
            androidx.exifinterface.media.ExifInterface(file.path).run { setAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
            WebPictures.save(context, file.readBytes())
        } finally { file.delete() }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, size) }
        assertEquals(200 to 400, size.outWidth to size.outHeight)
    }

    @Test fun textOfAWebsiteFitsThePage() {
        val page = NotebookPage()
        val (short, whole) = webTextBox("  one\n\n two ", page, "ink", false, 1.6f, .5f, .5f)
        assertEquals("one\ntwo", short.text); assertTrue(whole); assertEquals("ink", short.layerId)
        val (long, all) = webTextBox("A sentence of a long article. ".repeat(400), page, "ink", false, 1.6f, .5f, .5f)
        assertFalse(all)
        for (box in listOf(short, long)) {
            val last = InkSpelling.typedBox(box, box.text.lastIndexOf('\n') + 1, 3, 1.6f)
            val first = InkSpelling.typedBox(box, 0, 3, 1.6f)
            assertTrue("${first.top}..${last.bottom}", first.top >= 0f && last.bottom <= 1f && first.left >= 0f && box.x + box.boxWidth <= 1f)
        }
    }

    private fun dot(): String = "data:image/png;base64," + Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).run { eraseColor(0xFF2F7A68.toInt())
        ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.PNG, 100, it) } }.toByteArray().let { Base64.encodeToString(it, Base64.NO_WRAP) }

    private companion object { const val HOME = "https://folio.test/page" }
}
