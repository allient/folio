package com.allient.folio.assistant

import com.allient.folio.JArray
import com.allient.folio.JObject
import com.allient.folio.JsonFormatException
import com.allient.folio.NotebookJsonReader

internal fun jObject(vararg fields: Pair<String, Any?>) = JObject().apply { for ((name, value) in fields) if (value != null) put(name, value) }
internal fun jArray(items: Iterable<Any>) = JArray().apply { items.forEach(::put) }
internal fun JArray.objects(): List<JObject> = (0 until length).mapNotNull(::optObject)
internal fun parseObject(text: String): JObject? = try { NotebookJsonReader().metadata(text) } catch (_: JsonFormatException) { null }

/** Turns a conversation into a request of one kind of service, and its stream of events back into an answer. */
interface AssistantWire {
    fun url(setup: AssistantSetup): String
    fun headers(setup: AssistantSetup, key: String): Map<String, String>
    fun body(setup: AssistantSetup, system: String, tools: List<AssistantTool>, steps: List<ChatStep>): String
    fun reader(onText: (String) -> Unit): ReplyReader

    companion object { fun of(kind: ApiKind): AssistantWire = if (kind == ApiKind.Claude) ClaudeWire else ChatWire }
}

/** Reads the `data:` lines of a stream. */
abstract class ReplyReader {
    fun line(line: String) {
        if (!line.startsWith("data:")) return
        val data = line.substring(5).trim()
        if (data.isEmpty() || data == "[DONE]") return
        event(parseObject(data) ?: return)
    }
    protected abstract fun event(event: JObject)

    /** The answer, or an exception when the stream ended before it did. */
    abstract fun finish(): Reply
}

private fun asked(step: Asked) = if (step.place.isEmpty()) step.text else "<place>\n${step.place}\n</place>\n${step.text}"

/** Anthropic's Messages API. Its answers go back exactly as they came, thinking included. */
internal object ClaudeWire : AssistantWire {
    override fun url(setup: AssistantSetup) = "${setup.address}/messages"

    override fun headers(setup: AssistantSetup, key: String) = buildMap {
        put("x-api-key", key); put("anthropic-version", "2026-10-21")
        if (fallsBack(setup.model)) put("anthropic-beta", "server-side-fallback-2026-07-01")
    }

    /** Models that take the effort setting: those of the fifth generation. */
    private fun fifth(model: String) = Regex("claude-[a-z]+-5(-.*)?").matches(model)
    private fun fallsBack(model: String) = fifth(model) && !model.startsWith("claude-haiku") && model != "claude-sonnet-5"

    override fun body(setup: AssistantSetup, system: String, tools: List<AssistantTool>, steps: List<ChatStep>) = jObject(
        "model" to setup.model, "max_tokens" to 32_000, "stream" to true,
        // The tools, the instructions and the conversation so far are read again from the service's cache.
        "cache_control" to jObject("type" to "ephemeral"),
        "output_config" to if (fifth(setup.model)) jObject("effort" to "low") else null,
        "fallbacks" to if (fallsBack(setup.model)) "default" else null,
        "tools" to jArray(tools.map { jObject("name" to it.name, "description" to it.description, "input_schema" to it.schema, "eager_input_streaming" to true) }),
        "system" to system,
        "messages" to jArray(steps.map { step ->
            when (step) {
                is Asked -> jObject("role" to "user", "content" to asked(step))
                is Answered -> jObject("role" to "assistant", "content" to step.raw)
                is Results -> jObject("role" to "user", "content" to jArray(step.results.map(::result)))
            }
        }),
    ).toString()

    private fun result(result: ToolResult): JObject {
        val text = result.text.ifEmpty { "Done" }
        val content: Any = result.picture?.let { picture ->
            jArray(listOf(jObject("type" to "text", "text" to text), jObject("type" to "image", "source" to jObject("type" to "base64", "media_type" to "image/jpeg", "data" to picture))))
        } ?: text
        return jObject("type" to "tool_result", "tool_use_id" to result.callId, "content" to content, "is_error" to if (result.failed) true else null)
    }

    override fun reader(onText: (String) -> Unit) = object : ReplyReader() {
        private val blocks = mutableListOf<JObject>()
        private val parts = mutableMapOf<Int, StringBuilder>()
        private var stop = ""
        private var input = 0; private var cached = 0; private var output = 0
        private var ended = false

        override fun event(event: JObject) {
            val index = event.optInt("index")
            when (event.optString("type")) {
                "message_start" -> event.optObject("message")?.optObject("usage")?.let(::usage)
                "content_block_start" -> event.optObject("content_block")?.let { block ->
                    blocks += block; parts[index] = StringBuilder()
                    if (block.optString("type") == "text") block.optString("text").let { if (it.isNotEmpty()) { parts.getValue(index).append(it); onText(it) } }
                }
                "content_block_delta" -> event.optObject("delta")?.let { delta ->
                    val block = blocks.getOrNull(index) ?: return
                    when (delta.optString("type")) {
                        "text_delta" -> delta.optString("text").let { parts.getValue(index).append(it); onText(it) }
                        "input_json_delta" -> parts.getValue(index).append(delta.optString("partial_json"))
                        "thinking_delta" -> parts.getValue(index).append(delta.optString("thinking"))
                        "signature_delta" -> block.put("signature", block.optString("signature") + delta.optString("signature"))
                    }
                }
                "message_delta" -> { event.optObject("delta")?.optString("stop_reason")?.let { stop = it }; event.optObject("usage")?.let(::usage) }
                "message_stop" -> ended = true
                "error" -> throw trouble(event.optObject("error")?.optString("type").orEmpty(), event.optObject("error")?.optString("message").orEmpty())
            }
        }

        private fun usage(usage: JObject) {
            val read = usage.optInt("cache_read_input_tokens", cached)
            if (usage.has("input_tokens")) input = usage.optInt("input_tokens") + read + usage.optInt("cache_creation_input_tokens")
            cached = read; output = usage.optInt("output_tokens", output)
        }

        override fun finish(): Reply {
            if (!ended) throw AssistantException(Trouble.Offline)
            val calls = mutableListOf<ToolCall>(); val text = StringBuilder()
            blocks.forEachIndexed { index, block ->
                val part = parts.getValue(index).toString()
                when (block.optString("type")) {
                    "text" -> { block.put("text", part); text.append(part) }
                    "thinking" -> block.put("thinking", block.optString("thinking") + part)
                    "tool_use" -> {
                        val parsed = if (part.isBlank()) block.optObject("input") ?: JObject() else parseObject(part)
                        block.put("input", parsed ?: JObject()); calls += ToolCall(block.optString("id"), block.optString("name"), parsed)
                    }
                }
            }
            // An empty text block may not be sent back.
            val raw = jArray(blocks.filterNot { it.optString("type") == "text" && it.optString("text").isEmpty() })
            val how = when (stop) { "tool_use" -> Stop.UseTools; "max_tokens", "model_context_window_exceeded" -> Stop.TooLong; "refusal" -> Stop.Refused; else -> Stop.Done }
            return Reply(Answered(text.toString(), calls, raw), how, Tokens(input, cached, output))
        }
    }

    private fun trouble(type: String, message: String) = AssistantException(
        when (type) { "authentication_error", "permission_error" -> Trouble.Key; "rate_limit_error" -> Trouble.Limit; "overloaded_error", "api_error" -> Trouble.Busy; else -> Trouble.Other }, message.take(200))
}

/** Chat completions, as OpenAI, Gemini, OpenRouter and most servers of one's own offer them. */
internal object ChatWire : AssistantWire {
    override fun url(setup: AssistantSetup) = "${setup.address}/chat/completions"
    override fun headers(setup: AssistantSetup, key: String) = mapOf("Authorization" to "Bearer $key")

    override fun body(setup: AssistantSetup, system: String, tools: List<AssistantTool>, steps: List<ChatStep>) = jObject(
        "model" to setup.model, "stream" to true, "stream_options" to jObject("include_usage" to true),
        "messages" to jArray(listOf(jObject("role" to "system", "content" to system)) + steps.flatMap(::messages)),
        "tools" to jArray(tools.map { jObject("type" to "function", "function" to jObject("name" to it.name, "description" to it.description, "parameters" to it.schema)) }),
    ).toString()

    private fun messages(step: ChatStep): List<JObject> = when (step) {
        is Asked -> listOf(jObject("role" to "user", "content" to asked(step)))
        is Answered -> listOf(jObject("role" to "assistant", "content" to step.text, "tool_calls" to step.raw.takeIf { it.length > 0 }))
        is Results -> step.results.map { jObject("role" to "tool", "tool_call_id" to it.callId, "content" to it.text.ifEmpty { "Done" }) } +
            // A tool's answer holds words only here, so its picture comes right after.
            step.results.mapNotNull { it.picture }.map { picture ->
                jObject("role" to "user", "content" to jArray(listOf(jObject("type" to "text", "text" to "The picture the tool made:"),
                    jObject("type" to "image_url", "image_url" to jObject("url" to "data:image/jpeg;base64,$picture")))))
            }
    }

    override fun reader(onText: (String) -> Unit) = object : ReplyReader() {
        private val text = StringBuilder()
        private val calls = mutableListOf<JObject>()
        private val places = mutableMapOf<Int, Int>()
        private val inputs = mutableListOf<StringBuilder>()
        private var stop: String? = null
        private var tokens = Tokens()

        override fun event(event: JObject) {
            event.optObject("error")?.let { throw AssistantException(Trouble.Other, it.optString("message").take(200)) }
            event.optObject("usage")?.let { tokens = Tokens(it.optInt("prompt_tokens"), it.optObject("prompt_tokens_details")?.optInt("cached_tokens") ?: 0, it.optInt("completion_tokens")) }
            val choice = event.optArray("choices")?.optObject(0) ?: return
            if (!choice.isNull("finish_reason")) stop = choice.optString("finish_reason")
            val delta = choice.optObject("delta") ?: return
            if (!delta.isNull("content")) delta.optString("content").let { if (it.isNotEmpty()) { text.append(it); onText(it) } }
            delta.optArray("tool_calls")?.objects()?.forEach(::call)
        }

        private fun call(part: JObject) {
            val id = if (part.isNull("id")) "" else part.optString("id")
            // Some services leave the index out and send each call whole.
            val place = if (part.has("index")) places[part.optInt("index")] else calls.indexOfFirst { it.optString("id") == id }.takeIf { it >= 0 }
            val at = place ?: calls.size.also { new ->
                if (part.has("index")) places[part.optInt("index")] = new
                calls += jObject("id" to id.ifEmpty { "call_$new" }, "type" to "function", "function" to jObject("name" to "", "arguments" to "")); inputs += StringBuilder()
            }
            // Whatever else came with a call goes back with it: Gemini signs its calls that way.
            for (name in part.keys()) if (name !in setOf("index", "id", "type", "function")) calls[at].put(name, part.get(name))
            val function = part.optObject("function") ?: return
            if (!function.isNull("name")) calls[at].getObject("function").let { it.put("name", it.optString("name") + function.optString("name")) }
            if (!function.isNull("arguments")) inputs[at].append(function.optString("arguments"))
        }

        override fun finish(): Reply {
            val end = stop ?: throw AssistantException(Trouble.Offline)
            val asked = calls.mapIndexed { index, call ->
                val function = call.getObject("function"); val written = inputs[index].toString().ifBlank { "{}" }; val input = parseObject(written)
                function.put("arguments", if (input == null) "{}" else written)
                ToolCall(call.optString("id"), function.optString("name"), input)
            }
            val how = when { end == "length" -> Stop.TooLong; end == "content_filter" -> Stop.Refused; asked.isNotEmpty() -> Stop.UseTools; else -> Stop.Done }
            return Reply(Answered(text.toString(), asked, jArray(calls)), how, tokens)
        }
    }
}
