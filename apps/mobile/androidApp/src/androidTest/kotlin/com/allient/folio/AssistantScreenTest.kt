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

    @Before fun connected() { editor.edit().putBoolean("chatTyping", true).commit(); instrumentation.runOnMainSync { store.save(AssistantSetup(AssistantService.Claude, "", "claude-opus-5-6"), "not-a-key") } }
    @After fun putBack() { instrumentation.runOnMainSync { store.forget() }; restore(kept, before) }

    private fun use(fake: FakeAssistant): AssistantState { lateinit var state: AssistantState
        screen.onActivity { state = ViewModelProvider(it as MainActivity)[AssistantState::class.java]; state.transport = fake }; return state }
    private fun ask(state: AssistantState, text: String) { instrumentation.runOnMainSync { state.ask(text) }; await("the answer") { state.working == null } }
    private fun saved(): Notebook { Thread.sleep(1500); return NotebookStorage(context).load().single { it.id == id } }
    private val page = NotebookPage(texts = listOf(InkText(text = "Water boils at 100 degrees", x = .1f, y = .1f, size = 20f), InkText(text = "Ice melts at 0", x = .1f, y = .2f, size = 20f)))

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
