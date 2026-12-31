package com.allient.folio.assistant

import com.allient.folio.JArray
import com.allient.folio.JObject

/** One step of a conversation, as Folio keeps it. A conversation only ever grows: services check and cache what came before. */
sealed interface ChatStep

/** What the person asked, with where they were in Folio when they did. */
class Asked(val text: String, val place: String = "") : ChatStep

/** What the model answered. [raw] is the answer as its service sent it, given back unchanged with the next question. */
class Answered(val text: String, val calls: List<ToolCall>, val raw: JArray) : ChatStep

/** What the tools of the answer before found or did, all of them together. */
class Results(val results: List<ToolResult>) : ChatStep

/** A tool the model wants used. [input] is null when what it sent was no JSON object. */
class ToolCall(val id: String, val name: String, val input: JObject?)

/** What a tool says to the model; [picture] is a JPEG in Base64. */
class ToolResult(val callId: String, val text: String, val failed: Boolean = false, val picture: String? = null)

/** The tokens of one request: [input] holds [cached], which costs a fraction. */
data class Tokens(val input: Int = 0, val cached: Int = 0, val output: Int = 0) {
    val total get() = input + output
    operator fun plus(other: Tokens) = Tokens(input + other.input, cached + other.cached, output + other.output)
}

enum class Stop { Done, UseTools, TooLong, Refused }

/** A whole answer read from the stream. */
class Reply(val answer: Answered, val stop: Stop, val tokens: Tokens)

enum class Trouble { Key, Model, Limit, Money, Offline, Busy, Refused, TooLong, /** The page cannot be written on. */ Page, Other }

/** Why there was no answer. [detail] is the service's own short words, shown to the person and never logged. */
class AssistantException(val trouble: Trouble, val detail: String = "") : Exception(trouble.name)

/** What an HTTP request came back with: an error's text when [status] is no success. */
class HttpReply(val status: Int, val error: String = "")

/** Sends requests; the platform has the connection. A failed connection is an [AssistantException] with [Trouble.Offline]. */
interface AssistantTransport {
    /** Posts [body] and gives each line of the answer to [onLine] as it comes. */
    suspend fun post(url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit): HttpReply
    suspend fun get(url: String, headers: Map<String, String>): Pair<HttpReply, String>
}
