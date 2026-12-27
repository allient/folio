package com.allient.folio

import android.app.Activity
import android.app.UiAutomation
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.link.LinkAsk
import com.allient.folio.link.LinkCall
import com.allient.folio.link.LinkReply
import com.allient.folio.link.PairedDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** A text a computer suggests, through the whole app: the question over the open note, the yes, and Undo (issue #39). */
class SuggestionDialogTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val before = PairedComputers(context).all().map { it.id }
    private val id = "suggest-${UUID.randomUUID()}"
    private lateinit var screen: ActivityScenario<out Activity>

    @Before fun setUp() {
        instrumentation.uiAutomation.run { serviceInfo = serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS } }
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            instrumentation.uiAutomation.setRotation(rotation); Thread.sleep(1500)
            val picture = instrumentation.uiAutomation.takeScreenshot()
            val portrait = picture.height > picture.width; picture.recycle()
            if (portrait) break
        }
    }
    @After fun tearDown() {
        instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        val storage = NotebookStorage(context); storage.save(storage.load().filterNot { it.id == id })
        PairedComputers(context).run { all().filter { it.id !in before }.forEach { forget(it.id) } }
    }

    @Test fun anAcceptedTextIsInTheOpenNoteAndCanBeUndone() {
        val page = NotebookPage(texts = listOf(InkText(text = "Already here", x = .1f, y = .1f)))
        val storage = NotebookStorage(context)
        storage.save(storage.load().filterNot { it.id == id } + Notebook(id = id, title = "Suggestion probe", updatedAt = System.currentTimeMillis() + 100_000, pages = listOf(page)))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            screen = scenario
            tap("create-notebook"); tap("FolioDrop"); tap("browser-share-tab-app"); tap("browser-share-app-start")
            await("sharing") { ComputerLink.current?.address != null }
            val link = ComputerLink.current!!
            LinkCall().use { computer ->
                val connected = CompletableFuture.supplyAsync { computer.connect("127.0.0.1", link.address!!.substringAfterLast(':').toInt(), "Test computer", emptyList(), { _, _ -> CompletableFuture.completedFuture(true) }, { _: PairedDevice -> }) }
                await("the code") { link.state is LinkState.Asking }; Thread.sleep(BrowserShare.READING_MS + 200)
                tap("computer-link-yes"); connected.get(20, TimeUnit.SECONDS)
                var end: SuggestionEnd? = null; val news = CompletableFuture<SuggestionEnd>()
                Thread { runCatching<Unit> { while (end == null) computer.next()?.let { blob ->
                    if (blob.kind == LinkReply.SUGGESTED) assertEquals(SuggestionEnd.Asked.ordinal, blob.index)
                    if (blob.kind == FeedNews.SUGGESTION) { end = SuggestionAnswer.read(String(blob.bytes(1000))).end.also(news::complete) }
                } } }.start()
                await("connected") { link.state is LinkState.Connected }
                tap("computer-link-back"); tap("notebook-$id"); await("the editor") { node("action-undo") != null }; Thread.sleep(1000)
                val text = "Suggested by an assistant: the mitral valve has two leaflets, the tricuspid valve has three.\n" + List(12) { "${it + 1}. Another line to read" }.joinToString("\n")
                computer.ask(LinkAsk.SUGGEST, Suggestion.of("s", id, page.id, false, text)!!.json())
                await("the question") { node("suggestion-text")?.text?.toString() == text }
                assertEquals("nothing is there before the yes", listOf(page), pages())
                Thread.sleep(BrowserShare.READING_MS + 300); tap("suggestion-yes")
                assertEquals(SuggestionEnd.Added, news.get(10, TimeUnit.SECONDS))
                await("the text in the note") { pages().single().texts.size == 2 }
                assertEquals(page.texts[0], pages().single().texts[0])
                tap("action-undo")
                await("Undo") { pages().single().texts == page.texts }
            }
        }
    }

    private fun pages() = NotebookStorage(context).load().first { it.id == id }.pages

    private fun node(tag: String): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
            node == null -> null
            // A menu's entries have no ids there.
            node.viewIdResourceName?.endsWith(tag) == true || node.text?.toString() == tag -> node
            else -> (0 until node.childCount).firstNotNullOfOrNull { find(node.getChild(it)) }
        }
        return find(instrumentation.uiAutomation.rootInActiveWindow) ?: instrumentation.uiAutomation.windows.firstNotNullOfOrNull { find(it.root) }
    }
    private fun await(what: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (!ready()) { if (SystemClock.uptimeMillis() > deadline) error("No $what"); Thread.sleep(200) }
    }
    private fun tap(tag: String) {
        // Where it came to rest.
        var at: Rect? = null; var still = 0
        await(tag) { val last = at; at = node(tag)?.let { node -> Rect().also(node::getBoundsInScreen) }; still = if (at != null && at == last) still + 1 else 0; still >= 3 }
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at!!.exactCenterX(), at!!.exactCenterY(), 0)
            .let { it.source = InputDevice.SOURCE_TOUCHSCREEN; instrumentation.uiAutomation.injectInputEvent(it, true); it.recycle() }
    }
}
