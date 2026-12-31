package com.allient.folio

import com.allient.folio.assistant.AssistantTransport
import com.allient.folio.assistant.HttpReply
import org.json.JSONArray
import org.json.JSONObject

/** Answers as Claude's API does, without a network: [reply] gets what was asked and what the tools have said since. */
internal class FakeAssistant(private val slow: Long = 0, private val reply: (question: String, results: List<String>) -> Any) : AssistantTransport {
    val bodies = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    @Volatile var status = 200

    /** What [reply] may give besides a text. */
    class Use(val tool: String, val input: JSONObject = JSONObject())

    override suspend fun get(url: String, headers: Map<String, String>) =
        if (status == 200) HttpReply(200) to """{"data":[{"id":"claude-opus-5-6"},{"id":"claude-sonnet-5-6"}]}""" else HttpReply(status, """{"error":{"type":"authentication_error","message":"bad key"}}""") to ""

    override suspend fun post(url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit): HttpReply {
        val json = JSONObject(body); bodies += json
        if (status != 200) return HttpReply(status, """{"error":{"type":"x","message":"no"}}""")
        val messages = json.getJSONArray("messages"); var question = ""; val results = mutableListOf<String>()
        for (index in 0 until messages.length()) {
            val message = messages.getJSONObject(index); if (message.getString("role") != "user") continue
            val content = message.get("content")
            if (content is String) { question = content; results.clear() } else for (at in 0 until (content as JSONArray).length()) {
                val block = content.getJSONObject(at)
                if (block.getString("type") == "tool_result") results += block.get("content").toString() else if (block.getString("type") == "text") { question = block.getString("text"); results.clear() }
            }
        }
        if (slow > 0) kotlinx.coroutines.delay(slow)
        fun event(text: String) { onLine("event: x"); onLine("data: $text"); onLine("") }
        event("""{"type":"message_start","message":{"usage":{"input_tokens":900,"output_tokens":1}}}""")
        val answer = reply(question, results).let { if (it is Use) listOf(it) else it }
        when (val said = answer) {
            is List<*> -> said.filterIsInstance<Use>().forEachIndexed { at, use ->
                event("""{"type":"content_block_start","index":$at,"content_block":{"type":"tool_use","id":"t${bodies.size}-$at","name":"${use.tool}","input":{}}}""")
                event(JSONObject().put("type", "content_block_delta").put("index", at).put("delta", JSONObject().put("type", "input_json_delta").put("partial_json", use.input.toString())).toString())
            }
            else -> {
                event("""{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""")
                said.toString().chunked(24).forEach { piece ->
                    event(JSONObject().put("type", "content_block_delta").put("index", 0).put("delta", JSONObject().put("type", "text_delta").put("text", piece)).toString())
                    if (slow > 0) kotlinx.coroutines.delay(40)
                }
            }
        }
        event("""{"type":"content_block_stop","index":0}""")
        val used = answer is List<*>
        event("""{"type":"message_delta","delta":{"stop_reason":"${if (used) "tool_use" else "end_turn"}"},"usage":{"output_tokens":40}}""")
        event("""{"type":"message_stop"}""")
        return HttpReply(200)
    }
}
