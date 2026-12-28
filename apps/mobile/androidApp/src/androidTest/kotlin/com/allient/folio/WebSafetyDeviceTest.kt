package com.allient.folio

import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.MotionEvent
import android.webkit.WebChromeClient
import android.webkit.WebResourceResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** What a hostile website tries on the mini browser: another site's address, a crash, a screen with no way out. */
class WebSafetyDeviceTest : WebPanelScreen() {
    private val home = "https://evil.test/"
    private fun nothing(): () -> WebResourceResponse = { WebResourceResponse(null, null, 204, "No Content", emptyMap(), ByteArray(0).inputStream()) }
    private fun file(): () -> WebResourceResponse = { WebResourceResponse("application/octet-stream", null, 200, "OK", mapOf("Content-Disposition" to "attachment; filename=a.bin"), ByteArray(10).inputStream()) }

    @Test fun theFieldNamesOnlyTheSiteWhosePageIsShown() = notebook("Single Page") {
        openWeb()
        val slow = java.util.concurrent.CountDownLatch(1)
        serve(mapOf(home to html("<p>evil</p>"), "https://bank.test/none" to nothing(), "https://bank.test/file" to file(), "https://bank.test/slow" to { slow.await(); nothing()() }, "https://good.test/" to html("<p>good</p>")))
        open(home); assertEquals("evil.test", shown())
        script("location.href='https://bank.test/none'"); Thread.sleep(1500)
        assertEquals("a script that leads nowhere", "evil.test", shown())
        for (address in listOf("https://bank.test/none", "https://bank.test/file")) { type(address); Thread.sleep(1500); assertEquals("typed: $address", "evil.test", shown()) }
        type("https://bank.test/slow"); Thread.sleep(500)
        assertTrue("marked as loading: ${shown()}", shown().let { it != "bank.test" && "bank.test" in it })
        tap("action-web-stop"); Thread.sleep(700); slow.countDown()
        assertEquals("stopped", "evil.test", shown())
        script("history.pushState(0,'','/a/https://bank.test/')"); Thread.sleep(500); assertEquals("evil.test", shown())
        script("const f=document.createElement('form');f.method='POST';f.action='about:blank?https://bank.test/';document.body.append(f);f.submit()"); Thread.sleep(1500)
        assertFalse("a form to an empty page: ${shown()}", "bank" in shown())
        open("https://good.test/"); assertEquals("good.test", shown())
    }

    @Test fun aBadCertificateIsSaidAndItsAddressIsNotShown() = notebook("Single Page") {
        openWeb()
        badServer { port ->
            serve(mapOf(home to html("<p>evil</p>")))
            open(home); script("location.href='https://localhost:$port/'")
            await("the error") { node("web-retry") != null }
            assertEquals("evil.test", shown())
            back()
            assertNull(node("web-retry")); assertEquals("evil.test", shown()); assertNotNull(web())
        }
    }

    @Test fun theEndOfALongSiteStaysInTheSmallWindow() = notebook("Single Page") {
        openWeb(); tap("action-web-window"); Thread.sleep(800)
        val long = "www.bank.com." + "account-".repeat(6) + "login." + "secure-".repeat(7) + "area.evil.test"
        serve(mapOf("https://$long/" to html("<p>evil</p>")))
        open("https://$long/")
        assertTrue(shown(), shown().endsWith("evil.test")); assertFalse("cut where it would not fit: ${shown()}", "bank.com" in shown())
    }

    @Test fun aHugeAddressIsNotKept() = notebook("Single Page") {
        openWeb()
        serve(mapOf(home to html("<p>evil</p>")))
        open(home); script("history.pushState(0,'','/'+'a'.repeat(1500000))"); Thread.sleep(2500)
        val size = instrumentation.run {
            var bytes = 0
            screen.onActivity { activity -> val state = Bundle(); callActivityOnSaveInstanceState(activity, state); val parcel = Parcel.obtain(); state.writeToParcel(parcel, 0); bytes = parcel.dataSize(); parcel.recycle() }
            bytes
        }
        assertTrue("$size bytes", size < 200_000)
        assertEquals("evil.test", shown())
    }

    @Test fun backLeavesTheErrorScreen() = notebook("Single Page") {
        openWeb()
        serve(mapOf(home to html("<p>evil</p>")))
        open(home); open("https://nowhere.invalid/")
        await("the error") { node("web-retry") != null }
        tap("action-web-back"); Thread.sleep(1200)
        assertNull("the page before is back", node("web-retry")); assertEquals("evil.test", shown())
        // With nothing before it, the way out is the start screen, and then the note.
        tap("action-web-close"); Thread.sleep(700); openWeb(); open("https://nowhere.invalid/")
        await("the error") { node("web-retry") != null }
        back(); assertNull(node("web-retry")); assertNotNull(web())
        back(); assertNull(web())
    }

    /** The page that failed opens after all: it is named, not the one before it, and nothing stays on top of it. */
    @Test fun aPageThatOpensOnTheNextTryIsNamed() = notebook("Single Page") {
        openWeb()
        val late = "https://evil.invalid/x"; var up = false
        serve(mapOf("https://bank.test/" to html("<p>bank</p>"), late to { if (up) html("<p>evil</p>")() else null }))
        open(late); await("the error") { node("web-retry") != null }
        up = true; tap("web-retry"); Thread.sleep(1500)
        assertNull("the first page of all", node("web-retry")); assertEquals("evil.invalid", shown())
        up = false; open("https://bank.test/"); assertEquals("bank.test", shown())
        script("location.href='$late'"); await("the error after a page") { node("web-retry") != null }
        up = true; tap("web-retry"); Thread.sleep(1500)
        assertNull(node("web-retry")); assertEquals("not the site before", "evil.invalid", shown())
        // By the page's own way too, without the button.
        up = false; open("https://bank.test/"); script("location.href='$late'"); await("the error once more") { node("web-retry") != null }
        back(); assertEquals("bank.test", shown())
        up = true; script("location.href='$late'"); Thread.sleep(1500)
        assertEquals("evil.invalid", shown())
    }

    @Test fun messagesOfAPageCanBeStopped() = notebook("Single Page") {
        openWeb()
        serve(mapOf(home to html("<p>evil</p>")))
        open(home); script("setTimeout(()=>{for(let i=0;i<100000;i++)alert(i)},0)")
        await("the first") { node("web-message-ok") != null }; tap("web-message-ok"); Thread.sleep(700)
        tap("web-message-ok"); Thread.sleep(700)
        tap("web-message-stop"); Thread.sleep(2500)
        assertNull(node("web-message-ok"))
        tap("action-web-close"); Thread.sleep(800); assertNull(web())
    }

    @Test fun aVeryLongSelectionIsCutAndDoesNotHoldTheScreen() {
        notebook("Single Page") {
            openWeb()
            show("<p id=a></p>")
            script("document.getElementById('a').textContent='word '.repeat(200000);getSelection().selectAllChildren(document.getElementById('a'))"); Thread.sleep(2500)
            var worst = 0L; var last = SystemClock.uptimeMillis(); var on = true
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            val beat = object : Runnable { override fun run() { val now = SystemClock.uptimeMillis(); worst = maxOf(worst, now - last); last = now; if (on) main.postDelayed(this, 16) } }
            last = SystemClock.uptimeMillis(); main.post(beat)
            addSelection(); await("the text on the page") { pages().single().texts.any { "word word" in it.text } }; on = false
            assertTrue("held for $worst ms", worst < 1000)
            assertTrue(pages().single().texts.maxOf { it.text.length } <= 20_000)
        }
    }

    @Test fun aPageThatKeepsCrashingIsNotOpenedForEver() = instrumentation.runOnMainSync {
        val state = WebPanelState(context.getSharedPreferences("web-test", 0), true, home)
        state.onGone(); assertNull("opened again", state.problem)
        state.onGone(); state.onGone()
        assertNotNull("left closed", state.problem)
    }

    @Test fun aPictureForOneWebsiteNeverAnswersTheNext() = instrumentation.runOnMainSync {
        val params = object : WebChromeClient.FileChooserParams() {
            override fun getMode() = MODE_OPEN
            override fun getAcceptTypes() = arrayOf("image/*")
            override fun isCaptureEnabled() = false
            override fun getTitle() = null
            override fun getFilenameHint() = null
            override fun createIntent() = android.content.Intent()
        }
        val state = WebPanelState(context.getSharedPreferences("web-test", 0), true, home)
        val first = mutableListOf<Array<Uri>?>(); val second = mutableListOf<Array<Uri>?>()
        state.onFileAsked(listOf("image/*"), params) { first += it }
        val chosen = state.fileRequest
        state.onFileAsked(listOf("image/*"), params) { second += it }
        state.answerFile(arrayOf(Uri.parse("content://page.png")), chosen)
        assertEquals(listOf<Any?>(null), first.toList()); assertTrue(second.isEmpty()); assertNotNull(state.fileRequest)
        // A page of another site takes the screen: the question goes with the page that asked.
        state.onShown("https://other.test/")
        assertNull(state.fileRequest); assertEquals(listOf<Any?>(null), second.toList())
    }

    /** A server whose certificate nobody vouches for. */
    private fun badServer(use: (Int) -> Unit) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val name = "web-safety-test"
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT).setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1, KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKeyPair()
        try {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, null) }
            val server = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }.serverSocketFactory.createServerSocket(0, 10, java.net.InetAddress.getByName("localhost"))
            thread(isDaemon = true) { while (!server.isClosed) runCatching { server.accept().use { it.getInputStream().read() } } }
            try { use(server.localPort) } finally { server.close() }
        } finally { store.deleteEntry(name) }
    }
}
