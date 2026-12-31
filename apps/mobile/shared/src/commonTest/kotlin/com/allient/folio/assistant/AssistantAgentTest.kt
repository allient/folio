package com.allient.folio.assistant

import com.allient.folio.JObject
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantAgentTest {
    private class Service(vararg val answers: Pair<Int, String>) : AssistantTransport {
        val bodies = mutableListOf<String>()
        val sent = mutableListOf<Pair<String, Map<String, String>>>()
        override suspend fun post(url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit): HttpReply {
            bodies += body; sent += url to headers
            val (status, text) = answers[minOf(bodies.size, answers.size) - 1]
            if (status != 200) return HttpReply(status, text)
            text.lines().forEach(onLine)
            return HttpReply(200)
        }
        override suspend fun get(url: String, headers: Map<String, String>) = HttpReply(200) to """{"data":[{"id":"models/a"},{"id":"b"}]}"""
    }
    private class Screen : AssistantListener {
        val heard = mutableListOf<String>()
        override fun onText(piece: String) { heard += "text:$piece" }
        override fun onTool(name: String) { heard += "tool:$name" }
        override fun onDone(what: String) { heard += "done:$what" }
        override fun onAgain() { heard += "again" }
    }

    private fun claude(vararg events: String) = 200 to events.joinToString("\n\n") { "event: x\ndata: $it" }
    private val start = """{"type":"message_start","message":{"usage":{"input_tokens":10,"cache_read_input_tokens":900,"cache_creation_input_tokens":90}}}"""
    private val end = """{"type":"message_stop"}"""
    private fun stop(reason: String) = """{"type":"message_delta","delta":{"stop_reason":"$reason"},"usage":{"output_tokens":7}}"""
    private val claudeCall = claude(start,
        """{"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}""",
        """{"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"abc"}}""",
        """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"t1","name":"add","input":{}}}""",
        """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"wor"}}""",
        """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"ds\":\"hi\"}"}}""", stop("tool_use"), end)
    private fun claudeText(text: String) = claude(start, """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
        """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"$text"}}""", stop("end_turn"), end)

    private val added = mutableListOf<String>()
    private val add = AssistantTool("add", "Adds words", listOf(Field("words", FieldKind.Text), Field("size", FieldKind.Whole, required = false))) { input: JObject ->
        added += input.getString("words"); ToolAnswer("Added", done = "Added words")
    }
    private val setup = AssistantSetup()

    @Test fun aToolIsUsedAndItsResultGoesBackWithTheAnswerUnchanged() = runTest {
        val service = Service(claudeCall, claudeText("Ready")); val screen = Screen()
        val agent = AssistantAgent(service, "Be brief") { listOf(add) }
        assertEquals("Ready", agent.ask(setup, "k", "Add hi", "page 1", screen))
        assertEquals(listOf("hi"), added)
        assertEquals(listOf("tool:add", "done:Added words", "text:Ready"), screen.heard)
        assertEquals("https://api.anthropic.com/v1/messages", service.sent[0].first); assertEquals("k", service.sent[0].second["x-api-key"])
        val messages = parseObject(service.bodies[1])!!.getArray("messages")
        val answer = messages.getObject(1).getArray("content")
        assertEquals("abc", answer.getObject(0).optString("signature")); assertEquals("hi", answer.getObject(1).getObject("input").optString("words"))
        assertEquals("t1", messages.getObject(2).getArray("content").getObject(0).optString("tool_use_id"))
        assertEquals(Tokens(2000, 1800, 14), agent.spent)
        // What was sent once is sent again byte for byte: the service's cache needs that.
        val first = service.bodies[0].substringAfter("\"messages\":[").substringBeforeLast("]}")
        assertTrue(service.bodies[1].contains(first)); assertFalse(service.bodies.any { "\"k\"" in it })
    }

    @Test fun chatCompletionsUseToolsToo() = runTest {
        val call = 200 to """
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"add","arguments":"{\"words\""},"extra_content":{"google":{"thought_signature":"s"}}}]}}]}
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":":\"yo\"}"}}]}}]}
            data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}]}
            data: {"choices":[],"usage":{"prompt_tokens":50,"completion_tokens":5,"prompt_tokens_details":{"cached_tokens":40}}}
            data: [DONE]""".trimIndent()
        val done = 200 to "data: {\"choices\":[{\"delta\":{\"content\":\"Ok\"},\"finish_reason\":\"stop\"}]}"
        val service = Service(call, done)
        val agent = AssistantAgent(service, "s") { listOf(add) }
        assertEquals("Ok", agent.ask(AssistantSetup(AssistantService.Custom, "my.host/v1/chat/completions", "m"), "k", "q", "", Screen()))
        assertEquals("https://my.host/v1/chat/completions", service.sent[0].first); assertEquals(listOf("yo"), added)
        val messages = parseObject(service.bodies[1])!!.getArray("messages")
        assertEquals("s", messages.getObject(2).getArray("tool_calls").getObject(0).getObject("extra_content").getObject("google").optString("thought_signature"))
        assertEquals("c1", messages.getObject(3).optString("tool_call_id")); assertEquals(Tokens(50, 40, 5), agent.spent)
    }

    @Test fun aWrongInputIsToldToTheModelAndNotRun() = runTest {
        val wrong = claude(start, """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"t1","name":"add","input":{}}}""", stop("tool_use"), end)
        val service = Service(wrong, claudeText("Sorry"))
        AssistantAgent(service, "s") { listOf(add) }.ask(setup, "k", "q", "", Screen())
        assertTrue(added.isEmpty()); assertTrue("\\\"words\\\" is missing" in service.bodies[1]); assertTrue("\"is_error\":true" in service.bodies[1])
    }

    @Test fun aBusyServiceIsAskedAgainAndAWrongKeyIsNot() = runTest {
        val busy = Service(529 to "", claudeText("Hi"))
        assertEquals("Hi", AssistantAgent(busy, "s") { emptyList() }.ask(setup, "k", "q", "", Screen())); assertEquals(2, busy.bodies.size)
        val refused = Service(401 to """{"error":{"type":"authentication_error","message":"invalid x-api-key"}}""")
        val agent = AssistantAgent(refused, "s") { emptyList() }
        assertEquals(Trouble.Key, assertFailsWith<AssistantException> { agent.ask(setup, "k", "q", "", Screen()) }.trouble)
        assertEquals(1, refused.bodies.size); assertTrue(agent.empty)
    }

    @Test fun aStreamThatBreaksOffIsNoAnswer() = runTest {
        val cut = claude(start, """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":"Ha"}}""")
        val screen = Screen()
        assertEquals("Whole", AssistantAgent(Service(cut, claudeText("Whole")), "s") { emptyList() }.ask(setup, "k", "q", "", screen))
        assertEquals(listOf("text:Ha", "again", "text:Whole"), screen.heard)
    }

    @Test fun aModelThatNeverStopsUsingToolsIsStopped() = runTest {
        val service = Service(claudeCall)
        assertEquals(Trouble.TooLong, assertFailsWith<AssistantException> { AssistantAgent(service, "s") { listOf(add) }.ask(setup, "k", "q", "", Screen()) }.trouble)
        assertEquals(AssistantAgent.MAX_ROUNDS, service.bodies.size); assertTrue("Answer now" in service.bodies.last())
    }

    @Test fun aLongConversationGoesOnWithWhatWasSaid() = runTest {
        val big = claude(start.replace("900", "90000"), """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":"Four"}}""", stop("end_turn"), end)
        val service = Service(big, claudeText("Yes")); val agent = AssistantAgent(service, "s") { emptyList() }
        agent.ask(setup, "k", "Two and two?", "", Screen()); agent.ask(setup, "k", "Sure?", "", Screen())
        assertTrue("Person: Two and two?" in service.bodies[1]); assertTrue("You: Four" in service.bodies[1]); assertFalse("\"assistant\"" in service.bodies[1])
    }

    @Test fun whatAToolSaysIsCut() { assertEquals("ab\n[cut: 3 more characters]", AssistantAgent.cut("abcde", 2)); assertEquals("abc", AssistantAgent.cut("abc", 3)) }

    @Test fun onlyASafeAddressIsTaken() {
        assertEquals("https://a.b/v1", AssistantSetup.cleanAddress(" https://a.b/v1/chat/completions/ "))
        for (bad in listOf("", "http://a.b", "https://user@a.b", "https://a.b?x=1", "https://nodot", "https://a .b", "ftp://a.b")) assertNull(AssistantSetup.cleanAddress(bad), bad)
    }

    @Test fun theModelsOfAServiceAreListed() = runTest { assertEquals(listOf("a", "b"), AssistantAgent.models(Service(), setup, "k")) }
}
