package com.allient.folio

import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.allient.folio.assistant.AssistantService
import com.allient.folio.assistant.AssistantSetup
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The assistant beside a note, against a service that is not there. */
@RunWith(AndroidJUnit4::class)
class AssistantScreenTest : WebPanelScreen() {
    private val kept = context.getSharedPreferences("assistant", 0)
    private val before = kept.all.toMap()
    private val store = AssistantStore.get(context)

    @Before fun connected() { AssistantState.offered = true; editor.edit().putBoolean("chatTyping", true).commit(); instrumentation.runOnMainSync { store.save(AssistantSetup(AssistantService.Claude, "", "claude-opus-5-6"), "not-a-key") } }
    @After fun putBack() { AssistantState.offered = false; AssistantState.connection = ::AssistantHttp; instrumentation.runOnMainSync { store.forget() }; restore(kept, before) }

    // Before anything can be asked: no test may ever reach a real service.
    @Before fun offline() { AssistantState.connection = { FakeAssistant { _, _ -> "Nobody is there" } } }
    private fun use(fake: FakeAssistant): AssistantState { lateinit var state: AssistantState
        screen.onActivity { state = ViewModelProvider(it as MainActivity)[AssistantState::class.java]; state.transport = fake }; return state }
    private fun ask(state: AssistantState, text: String) { instrumentation.runOnMainSync { state.ask(text) }; await("the answer") { state.working == null } }
    private fun saved(): Notebook { Thread.sleep(1500); return NotebookStorage(context).load().single { it.id == id } }
    private val page = NotebookPage(texts = listOf(InkText(text = "Water boils at 100 degrees", x = .1f, y = .1f, size = 20f), InkText(text = "Ice melts at 0", x = .1f, y = .2f, size = 20f)))

    // Not in the releases yet: with a key saved there is still no way to it.
    @Test fun nothingShowsWhileItIsNotOffered() { AssistantState.offered = false
        notebook("Single", listOf(page)) { assertNull(node("rail-ask")); tap("rail-tools"); await("the tools") { node("more-tools") != null }; assertNull(node("all-ask")); assertNull(node("rail-ask")) }
        assertFalse("Ask" in initialToolbarTools(null, true, true, true)); assertFalse("Ask" in initialToolbarTools(setOf("Pan"), true, true, true, askAdded = false)) }

    @Test fun itReadsErasesAndUndoes() = notebook("Single", listOf(page)) {
        val fake = FakeAssistant { _, results -> when (results.size) {
            0 -> FakeAssistant.Use("read_pages")
            1 -> FakeAssistant.Use("erase", JSONObject().put("parts", JSONArray().put(Regex("\\[(\\w+)] [^\\[]*Ice").find(results[0])!!.groupValues[1])))
            else -> "The line about ice is gone." } }
        openTool("rail-ask"); await("the panel") { node("chat-panel") != null }
        val state = use(fake); ask(state, "Erase the line about ice")
        assertTrue(fake.bodies[1].toString(), "Water boils" in fake.bodies[1].getJSONArray("messages").toString())
        assertEquals(listOf("Water boils at 100 degrees"), saved().pages.single().texts.map { it.text })
        tap("chat-undo"); assertEquals("Undo brings back what was erased", 2, saved().pages.single().texts.size)
        assertFalse("the key is only in its header", fake.bodies.any { "not-a-key" in it.toString() })
    }

    @Test fun aChartIsDrawnAndCardsAreANoteOfTheirOwn() = notebook("Scroll", listOf(page, NotebookPage())) {
        fun box(id: String, text: String) = JSONObject().put("id", id).put("text", text)
        fun card(q: String, a: String) = JSONObject().put("question", q).put("answer", a)
        val fake = FakeAssistant { question, results -> when {
            results.isNotEmpty() -> "Done."
            "chart" in question -> FakeAssistant.Use("draw_chart", JSONObject().put("boxes", JSONArray(listOf(box("a", "Heat"), box("b", "Steam")))).put("arrows", JSONArray(listOf(JSONObject().put("from", "a").put("to", "b")))))
            else -> FakeAssistant.Use("make_cards", JSONObject().put("title", "Assistant probe").put("cards", JSONArray(listOf(card("When does water boil?", "At 100 degrees"), card("When does ice melt?", "At 0"))))) } }
        openTool("rail-ask"); val state = use(fake)
        ask(state, "chart"); saved().pages.first().let { assertEquals("two boxes and an arrow", 3, it.strokes.size); assertEquals(4, it.texts.size) }
        ask(state, "cards")
        try {
            Thread.sleep(1500); val made = NotebookStorage(context).load().single { it.title == "Assistant probe" }
            assertEquals(2, flashcards(made).size)
            tap("chat-open"); await("the cards") { state.desk.open?.note?.invoke()?.id == made.id }
            assertTrue("the conversation goes along", node("chat-panel") != null && state.entries.isNotEmpty())
        } finally { val storage = NotebookStorage(context); screen.close(); storage.save(storage.load().filterNot { it.title == "Assistant probe" }) }
    }

    @Test fun anAnswerGoesOnThePageForNothingAndANewPageIsTakenBack() = notebook("Single", listOf(NotebookPage(template = CardPaper.ID))) {
        val fake = FakeAssistant { _, _ -> "Water boils at **100 degrees** at sea level, and at less on a mountain, because the air there presses less." }
        openTool("rail-ask"); val state = use(fake); ask(state, "Why?")
        tap("chat-write"); await("it is written") { state.working == null && state.entries.last() is ChatEntry.Done }
        saved().let { assertEquals("not over the paper of cards", 2, it.pages.size); assertEquals("blank", it.pages[1].template); assertTrue(it.pages[1].texts.joinToString(" ") { t -> t.text }.startsWith("Water boils at 100 degrees")) }
        assertEquals("nothing was asked for it", 1, fake.bodies.size)
        tap("chat-undo"); assertEquals(1, saved().pages.size)
    }

    @Test fun toolsOfOneAnswerWorkOnThePageThatIsOpenThen() = notebook("Single", listOf(page, NotebookPage(texts = listOf(InkText(text = "Second", x = .1f, y = .1f, size = 20f))))) {
        val fake = FakeAssistant { question, results -> when { results.isNotEmpty() -> "Done."
            "clear" in question -> listOf(FakeAssistant.Use("go_to", JSONObject().put("page", 2)), FakeAssistant.Use("erase", JSONObject().put("everything", true)))
            else -> listOf("First new", "Second new").map { FakeAssistant.Use("write", JSONObject().put("text", it).put("new_page", true)) } } }
        openTool("rail-ask"); val state = use(fake)
        ask(state, "clear page 2"); saved().pages.let { assertEquals("the page that was open stays", 2, it[0].texts.size); assertEquals(0, it[1].texts.size) }
        ask(state, "write twice"); assertEquals(listOf("Water boils at 100 degrees", "", "First new", "Second new"), saved().pages.map { it.texts.firstOrNull()?.text.orEmpty() })
    }

    @Test fun aStoppedToolAndAnotherServiceLeaveAConversationThatGoesOn() = notebook("Single", listOf(page)) {
        val fake = FakeAssistant { question, results -> if ("look" in question && results.isEmpty()) FakeAssistant.Use("look_at_page") else "Done." }
        openTool("rail-ask"); val state = use(fake); instrumentation.runOnMainSync { state.ask("look") }
        val end = System.currentTimeMillis() + 10_000; var stopped = false
        while (!stopped && System.currentTimeMillis() < end) instrumentation.runOnMainSync { if (state.working == "look_at_page") { state.stop(); state.ask("never mind"); state.stop(); state.ask("and now"); stopped = true } }
        assertTrue(stopped); await("the answer") { state.working == null }
        val messages = fake.bodies.last().getJSONArray("messages"); val shape = (0 until messages.length()).map { messages.getJSONObject(it).let { m -> m.getString("role") + (if ("tool_result" in m.toString()) " result" else if ("tool_use" in m.toString()) " use" else "") } }
        assertEquals("the call has its result right after it", shape.indexOf("assistant use") + 1, shape.indexOf("user result")); assertTrue(shape.toString(), "assistant use" in shape)
        instrumentation.runOnMainSync { store.save(AssistantSetup(AssistantService.Custom, "https://example.com/v1", "m"), "other") }
        instrumentation.runOnMainSync { state.ask("hello") }; await("it ends") { state.working == null }
        assertFalse("the other service hears nothing of before", "and now" in fake.bodies.last().toString())
    }

    @Test fun itReadsAndMarksTheOpenBook() {
        val file = java.io.File(context.cacheDir, "assistant-probe.pdf")
        android.graphics.pdf.PdfDocument().run { val sheet = startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(600, 800, 1).create())
            sheet.canvas.drawText("Chlorophyll absorbs red light.", 60f, 100f, android.graphics.Paint().apply { textSize = 18f }); finishPage(sheet); file.outputStream().use(::writeTo); close() }
        val book = kotlinx.coroutines.runBlocking { ReaderStore(context).use { it.importDocument(android.net.Uri.fromFile(file)) } }
        val fake = FakeAssistant { _, results -> when (results.size) { 0 -> FakeAssistant.Use("read_book"); 1 -> FakeAssistant.Use("mark_in_book", JSONObject().put("words", "Chlorophyll absorbs")); else -> "Done." } }
        AssistantState.connection = { fake }
        try {
            androidx.test.core.app.ActivityScenario.launch<ReaderActivity>(android.content.Intent(context, ReaderActivity::class.java).putExtra("documentId", book.id).putExtra("format", "pdf")).use { scenario ->
                lateinit var state: AssistantState
                scenario.onActivity { state = ViewModelProvider(it)[AssistantState::class.java]; state.show() }
                await("the book") { state.desk.book?.document?.invoke() != null }; ask(state, "Mark it")
                assertTrue(fake.bodies[1].getJSONArray("messages").toString(), "absorbs red light" in fake.bodies[1].getJSONArray("messages").toString())
                await("the mark") { ReaderStore(context).use { it.annotations(book.id) }.singleOrNull()?.quote == "Chlorophyll absorbs" }
            }
        } finally { ReaderStore(context).use { it.deleteDocument(book.id) }; file.delete() }
    }

    @Test fun aWrongKeyIsToldAndTheQuestionKept() = notebook("Single", listOf(page)) {
        openTool("rail-ask"); val fake = FakeAssistant { _, _ -> "Hello" }; fake.status = 401; val state = use(fake)
        ask(state, "Hi"); await("the problem") { node("chat-problem") != null }
        fake.status = 200; tap("chat-again"); await("an answer") { words("Hello") != null }; assertNull(node("chat-problem"))
    }

    @Test fun theKeyIsKeptEncryptedForItsAddressOnly() {
        assertFalse(kept.all.values.any { "not-a-key" in it.toString() }); assertEquals("not-a-key", store.key())
        assertNull("another service never gets it", store.key(AssistantSetup(AssistantService.OpenAi, "", "x")))
        assertNull(store.key(AssistantSetup(AssistantService.Custom, "https://example.com/v1", "x")))
        instrumentation.runOnMainSync { store.forget() }; assertFalse(store.ready); assertTrue(kept.all.isEmpty())
    }
}
