package com.allient.folio.assistant

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What the screen hears while an answer is made. */
interface AssistantListener {
    fun onText(piece: String)
    fun onTool(name: String)
    fun onDone(what: String)
    /** What was shown of an answer that is being asked for again no longer counts. */
    fun onAgain()
}

/**
 * One conversation: asks the service, runs the tools it wants and asks again until it has an answer.
 *
 * What it does to spend little: the instructions and tools never change, so the service's cache holds them; tools give short answers,
 * cut before they are first sent and never afterwards (changing what was sent loses the cache, which costs more than it saves); a
 * question may take [MAX_ROUNDS] requests at most; and a conversation that has grown past [LONG_TOKENS] goes on as a new one that
 * remembers only what was said.
 */
class AssistantAgent(private val transport: AssistantTransport, private val system: String, private val tools: () -> List<AssistantTool>) {
    private val steps = mutableListOf<ChatStep>()
    private var lastSize = 0
    var spent = Tokens(); private set
    val empty get() = steps.isEmpty()

    fun clear() { steps.clear(); lastSize = 0; spent = Tokens() }

    suspend fun ask(setup: AssistantSetup, key: String, text: String, place: String, listener: AssistantListener): String {
        if (lastSize > LONG_TOKENS) shorten()
        val before = steps.size
        steps += Asked(text, place)
        try {
            val offered = tools()
            repeat(MAX_ROUNDS) { round ->
                // The tools stay in the last request too, as taking them away would lose the cache; it is told to finish instead.
                if (round == MAX_ROUNDS - 1) steps += Asked("Answer now with what you have, without tools.")
                val reply = request(setup, key, offered, listener)
                lastSize = reply.tokens.total; spent += reply.tokens
                when (reply.stop) {
                    Stop.Refused -> throw AssistantException(Trouble.Refused)
                    Stop.TooLong -> throw AssistantException(Trouble.TooLong)
                    Stop.Done -> { steps += Answered(reply.answer.text, emptyList(), reply.answer.raw); return reply.answer.text }
                    Stop.UseTools -> { steps += reply.answer; steps += Results(use(reply.answer.calls, offered, listener)) }
                }
            }
            throw AssistantException(Trouble.TooLong)
        } catch (error: Throwable) {
            // A question nothing came of is taken back; one whose tools did something stays, so the next answer knows of it.
            if (steps.size == before + 1) steps.removeAt(before)
            throw error
        }
    }

    private suspend fun use(calls: List<ToolCall>, offered: List<AssistantTool>, listener: AssistantListener): List<ToolResult> {
        val results = mutableListOf<ToolResult>()
        try {
            for (call in calls) {
                val tool = offered.firstOrNull { it.name == call.name }
                val wrong = if (tool == null) "There is no tool ${call.name}" else if (call.input == null) "The input was not valid JSON" else tool.complaint(call.input)
                val answer = if (wrong != null) ToolAnswer.failed(wrong) else {
                    listener.onTool(call.name)
                    try { tool!!.run(call.input!!) } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { ToolAnswer.failed("That did not work") }
                }
                answer.done?.let(listener::onDone)
                results += ToolResult(call.id, cut(answer.text), answer.failed, answer.picture)
            }
        } catch (stopped: CancellationException) {
            // Every call needs its result, or the conversation could not go on.
            steps += Results(results + calls.drop(results.size).map { ToolResult(it.id, "Stopped by the person", failed = true) })
            throw stopped
        }
        return results
    }

    private suspend fun request(setup: AssistantSetup, key: String, offered: List<AssistantTool>, listener: AssistantListener): Reply {
        val wire = AssistantWire.of(setup.kind)
        // Pages and pictures make it long: not on the screen's thread.
        val body = withContext(Dispatchers.Default) { wire.body(setup, system, offered, steps) }
        var wait = 1_000L
        repeat(TRIES) { attempt ->
            var shown = false
            val reader = wire.reader { shown = true; listener.onText(it) }
            val trouble = try {
                val reply = transport.post(wire.url(setup), wire.headers(setup, key), body, reader::line)
                if (reply.status in 200..299) return reader.finish()
                trouble(reply)
            } catch (error: AssistantException) { error }
            if (attempt == TRIES - 1 || trouble.trouble !in setOf(Trouble.Busy, Trouble.Limit, Trouble.Offline)) throw trouble
            if (shown) listener.onAgain()
            delay(wait); wait *= 3
        }
        throw AssistantException(Trouble.Busy)
    }

    /** Goes on as a new conversation with the last things said, without what tools read. */
    private fun shorten() {
        val said = steps.filter { it is Asked || it is Answered && it.calls.isEmpty() && it.text.isNotBlank() }.takeLast(KEEP_STEPS).dropWhile { it is Answered }
        val words = said.joinToString("\n") { if (it is Asked) "Person: ${it.text}" else "You: ${cut((it as Answered).text, 600)}" }
        steps.clear(); lastSize = 0
        if (words.isNotEmpty()) {
            steps += Asked("Earlier in this conversation:\n$words")
        }
    }

    companion object {
        const val MAX_ROUNDS = 16
        const val LONG_TOKENS = 60_000
        const val RESULT_CHARS = 6_000
        private const val KEEP_STEPS = 8
        private const val TRIES = 3

        /** [text] at most [length] long, and saying so when it was longer. */
        fun cut(text: String, length: Int = RESULT_CHARS) = if (text.length <= length) text else text.take(length) + "\n[cut: ${text.length - length} more characters]"

        internal fun trouble(reply: HttpReply): AssistantException {
            val error = parseObject(reply.error)?.let { it.optObject("error") ?: it }
            val said = error?.optString("message").orEmpty().take(200)
            val name = error?.optString("code").orEmpty() + error?.optString("type").orEmpty()
            return AssistantException(when {
                reply.status == 402 || "insufficient_quota" in name || "billing" in name -> Trouble.Money
                reply.status == 401 || reply.status == 403 -> Trouble.Key
                reply.status == 404 -> Trouble.Model
                reply.status == 429 -> Trouble.Limit
                reply.status >= 500 -> Trouble.Busy
                else -> Trouble.Other
            }, said)
        }

        /** The models of a service, for the person to choose from; asking for them also tells whether the key is right. */
        suspend fun models(transport: AssistantTransport, setup: AssistantSetup, key: String): List<String> {
            val address = setup.address ?: throw AssistantException(Trouble.Other)
            val (reply, text) = transport.get(if (setup.kind == ApiKind.Claude) "$address/models?limit=100" else "$address/models", AssistantWire.of(setup.kind).headers(setup, key))
            if (reply.status !in 200..299) throw trouble(reply)
            return parseObject(text)?.optArray("data")?.objects().orEmpty().map { it.optString("id").removePrefix("models/") }.filter { it.isNotBlank() }.distinct()
        }
    }
}
