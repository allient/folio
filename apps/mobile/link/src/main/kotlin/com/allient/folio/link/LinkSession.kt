package com.allient.folio.link

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One allowed computer, from the tablet's side: news go out as they come, questions are answered in their order. */
internal class LinkSession(private val socket: Socket, private val channel: SecureChannel, private val peer: String, private val tablet: TabletSide) : Closeable {
    private val wanted = LinkedBlockingQueue<() -> ViewReply?>(MAX_WANTED)
    @Volatile private var dirty = true
    /** Down once the computer is gone. */
    private val gone = CountDownLatch(1)
    private val sending = ReentrantLock()
    /** When the message now going out was begun, or 0. */
    @Volatile private var sendingSince = 0L

    fun changed() { dirty = true; wanted.offer { null } }

    /** Serves until the computer is gone. */
    fun serve(threads: ExecutorService) {
        try {
            threads.execute(::listen)
            threads.execute(::keepAlive)
        } catch (_: java.util.concurrent.RejectedExecutionException) { close(); return }
        try {
            tablet.connected(peer)
            while (gone.count > 0) {
                // One piece of news at a time, so a question never waits for a whole library.
                val news = if (dirty) { dirty = false; tablet.news()?.also { dirty = true } } else null
                news?.let(::send)
                (if (news != null) wanted.poll() else wanted.poll(1, TimeUnit.SECONDS))?.invoke()?.let(::send)
            }
        } catch (_: Exception) { } finally {
            close(); gone.await(5, TimeUnit.SECONDS)
            wanted.clear(); incoming?.drop(); arrived.forEach { it.drop() }
            tablet.left(peer)
        }
    }

    private var incoming: Incoming? = null
    /** Books that are here whole but not taken into the library yet. */
    private val arrived = java.util.concurrent.CopyOnWriteArrayList<Incoming>()

    private fun want(answer: () -> ViewReply?) { if (!wanted.offer(answer)) throw IOException("Too many requests") }

    private fun listen() {
        try {
            while (true) {
                val message = channel.receive()
                when (message.type) {
                    PONG -> Unit
                    DATA -> {
                        val book = incoming ?: throw IOException("Unknown request")
                        if (book.add(message.body)) {
                            arrived += book; incoming = null
                            want { ViewReply(LinkReply.BOOK, index = if (book.take()) 1 else 0).also { arrived -= book } }
                        }
                    }
                    ASK -> {
                        if (message.body.isEmpty()) throw IOException("Unknown request")
                        val ask = message.body[0].toInt(); val body = message.body.copyOfRange(1, message.body.size)
                        if (ask == LinkAsk.BOOK) {
                            if (incoming != null || body.size < 9) throw IOException("Bad book")
                            val size = ByteBuffer.wrap(body).long
                            if (size <= 0) throw IOException("Bad book")
                            incoming = Incoming(tablet.expectBook(String(body, 8, body.size - 8), size), size)
                        } else want { tablet.answer(ask, body) }
                    }
                    else -> throw IOException("Unknown request")
                }
            }
        } catch (_: Exception) { } finally { socket.close(); gone.countDown() }
    }

    /** A book on its way here. Without a [file] it is read and dropped: the computer is sending it already. */
    private inner class Incoming(private val file: File?, private var left: Long) {
        private var output = file?.let { try { it.outputStream() } catch (_: IOException) { null } }
        fun add(bytes: ByteArray): Boolean {
            left -= bytes.size
            if (left < 0) throw IOException("More than promised")
            try { output?.write(bytes) } catch (_: IOException) { output?.close(); output = null }
            if (left == 0L) output?.close()
            return left == 0L
        }
        fun take() = try { file != null && output != null && tablet.takeBook(file) } finally { drop() }
        fun drop() { runCatching { output?.close() }; file?.run { delete(); parentFile?.delete() } }
    }

    /** On its own thread, because writing down a big page can take longer than the computer waits. */
    private fun keepAlive() {
        while (!gone.await(PING_MS, TimeUnit.MILLISECONDS)) {
            val since = sendingSince
            // The computer answers but does not read.
            if (since != 0L && System.nanoTime() - since > SILENCE_MS * 1_000_000L) { socket.close(); return }
            if (sending.tryLock()) try { channel.send(PING) } catch (_: IOException) { return } finally { sending.unlock() }
        }
    }

    private fun send(type: Int, body: ByteArray, length: Int = body.size) = sending.withLock {
        sendingSince = System.nanoTime()
        try { channel.send(type, body, length) } finally { sendingSince = 0 }
    }

    private fun send(reply: ViewReply) = reply.body().use { input ->
        send(BLOB, ByteBuffer.allocate(15).put(reply.kind.toByte()).putShort(reply.index.toShort()).putInt(reply.revision).putLong(reply.size).array())
        var left = reply.size
        val buffer = ByteArray(SecureChannel.MAX_BODY)
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) throw IOException("Less than promised")
            send(DATA, buffer, read); left -= read
        }
    }

    override fun close() = socket.close()

    private companion object { const val PING_MS = 9_000L; const val MAX_WANTED = 64 }
}
