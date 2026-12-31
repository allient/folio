package com.allient.folio

import com.allient.folio.assistant.AssistantException
import com.allient.folio.assistant.AssistantTransport
import com.allient.folio.assistant.HttpReply
import com.allient.folio.assistant.Trouble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The assistant's connection: https only, no redirects (they would take the key to another address), nothing kept or logged. */
internal class AssistantHttp : AssistantTransport {
    override suspend fun post(url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit): HttpReply = connected(url, headers) { connection ->
        val lines = Channel<String>(Channel.UNLIMITED)
        val reply = async(Dispatchers.IO) {
            try {
                connection.requestMethod = "POST"; connection.doOutput = true; connection.setRequestProperty("Content-Type", "application/json"); connection.setRequestProperty("Accept", "text/event-stream")
                val bytes = body.toByteArray(); connection.setFixedLengthStreamingMode(bytes.size); connection.outputStream.use { it.write(bytes) }
                val status = connection.responseCode
                if (status !in 200..299) return@async HttpReply(status, short(connection.errorStream))
                var length = 0L
                connection.inputStream.bufferedReader().useLines { all -> for (line in all) { length += line.length; if (length > MAX_CHARS) throw IOException("Too long"); lines.trySend(line) } }
                HttpReply(status)
            } catch (_: IOException) { throw AssistantException(Trouble.Offline) } finally { lines.close() }
        }
        for (line in lines) onLine(line)
        reply.await()
    }

    override suspend fun get(url: String, headers: Map<String, String>): Pair<HttpReply, String> = connected(url, headers) { connection ->
        async(Dispatchers.IO) {
            try {
                val status = connection.responseCode
                if (status !in 200..299) HttpReply(status, short(connection.errorStream)) to "" else HttpReply(status) to short(connection.inputStream, 4_000_000)
            } catch (_: IOException) { throw AssistantException(Trouble.Offline) }
        }.await()
    }

    private suspend fun <T> connected(url: String, headers: Map<String, String>, use: suspend kotlinx.coroutines.CoroutineScope.(HttpURLConnection) -> T): T = coroutineScope {
        require(url.startsWith("https://"))
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false; connection.useCaches = false; connection.connectTimeout = 20_000; connection.readTimeout = 180_000
        headers.forEach(connection::setRequestProperty)
        // Leaving, also when the person stops it, ends a read that is waiting.
        try { use(connection) } finally { runCatching { kotlin.concurrent.thread(isDaemon = true) { connection.disconnect() } } }
    }

    private fun short(stream: InputStream?, most: Int = 20_000): String = stream?.bufferedReader()?.use { reader ->
        val out = StringBuilder(); val piece = CharArray(8192)
        while (out.length < most) { val read = reader.read(piece); if (read < 0) break; out.append(piece, 0, read) }
        out.toString()
    }.orEmpty()

    private companion object { const val MAX_CHARS = 8_000_000L }
}
