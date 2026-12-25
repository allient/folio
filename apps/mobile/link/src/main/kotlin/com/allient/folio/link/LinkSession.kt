package com.allient.folio.link

import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** One allowed computer, from the tablet's side: news go out as they come, questions are answered in their order. */
internal class LinkSession(private val socket: Socket, private val channel: SecureChannel, val computer: PairedDevice, private val tablet: TabletSide, private val patience: PatientInput, private val silence: Int) : Closeable {
    private val wanted = LinkedBlockingQueue<() -> ViewReply?>()
    /** Questions of the computer that are not answered yet. */
    private val waiting = AtomicInteger()
    /** Whether the serving thread was woken already: many changes need one look. */
    private val woken = AtomicBoolean()
    @Volatile private var dirty = true
    /** Down once the computer is gone. */
    private val gone = CountDownLatch(1)
    private val sending = ReentrantLock()
    /** When the message now going out was begun, or 0. */
    @Volatile private var sendingSince = 0L

    fun changed() { dirty = true; if (woken.compareAndSet(false, true)) wanted += { woken.set(false); null } }

    /** Serves until the computer is gone. */
    fun serve(threads: ExecutorService) {
        try {
            threads.execute(::listen)
            threads.execute(::keepAlive)
        } catch (_: java.util.concurrent.RejectedExecutionException) { close(); return }
        try {
            tablet.connected(computer)
            while (gone.count > 0) {
                // One piece of news at a time, so a question never waits for a whole library.
                val news = if (dirty) { dirty = false; tablet.news()?.also { dirty = true } } else null
                news?.let(::send)
                (if (news != null) wanted.poll() else wanted.poll(1, TimeUnit.SECONDS))?.invoke()?.let(::send)
            }
        } catch (_: Exception) { } finally {
            close(); gone.await(5, TimeUnit.SECONDS)
            wanted.clear(); incoming?.drop(); arrived.forEach { it.drop() }
            tablet.left(computer)
        }
    }

    private var incoming: Incoming? = null
    /** Files that are here whole but not taken into the library yet. */
    private val arrived = java.util.concurrent.CopyOnWriteArrayList<Incoming>()

    private fun want(answer: () -> ViewReply?) {
        if (waiting.incrementAndGet() > MAX_WANTED) throw IOException("Too many requests")
        wanted += { waiting.decrementAndGet(); answer() }
    }

    private fun listen() {
        try {
            while (true) {
                val message = channel.receive()
                when (message.type) {
                    PONG -> Unit
                    DATA -> {
                        val file = incoming ?: throw IOException("Unknown request")
                        if (file.add(message.body)) {
                            arrived += file; incoming = null
                            want { ViewReply(LinkReply.ADDED, index = file.take()).also { arrived -= file } }
                        }
                    }
                    ASK -> {
                        if (message.body.isEmpty()) throw IOException("Unknown request")
                        val ask = message.body[0].toInt(); val body = message.body.copyOfRange(1, message.body.size)
                        if (ask == LinkAsk.ADD) {
                            if (incoming != null || body.size < 9) throw IOException("Bad file")
                            val size = ByteBuffer.wrap(body).long
                            if (size <= 0) throw IOException("Bad file")
                            val about = String(body, 8, body.size - 8)
                            incoming = Incoming(about, tablet.expectFile(about, size), size)
                        } else want { tablet.answer(ask, body) }
                    }
                    else -> throw IOException("Unknown request")
                }
            }
        } catch (_: Exception) { } finally { socket.close(); gone.countDown() }
    }

    /** A file on its way here. Without a [file] it is read and dropped: the computer is sending it already. */
    private inner class Incoming(private val about: String, private val file: File?, private var left: Long) {
        private var output = file?.let { try { it.outputStream() } catch (_: IOException) { null } }
        fun add(bytes: ByteArray): Boolean {
            left -= bytes.size
            if (left < 0) throw IOException("More than promised")
            try { output?.write(bytes) } catch (_: IOException) { output?.close(); output = null }
            if (left == 0L) output?.close()
            return left == 0L
        }
        fun take() = try { if (file != null && output != null) tablet.takeFile(about, file) else 0 } finally { drop() }
        fun drop() { runCatching { output?.close() }; file?.run { delete(); parentFile?.delete() } }
    }

    /** On its own thread, because writing down a big page can take longer than the computer waits. */
    private fun keepAlive() {
        while (!gone.await(silence * 3L / 20, TimeUnit.MILLISECONDS)) {
            val since = sendingSince
            // The computer answers but does not read.
            if (since != 0L && System.nanoTime() - since > silence * 1_000_000L) { socket.close(); return }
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
            // Its answers wait behind what is still on the way to it.
            if (reply.size > SecureChannel.MAX_BODY) patience.alive()
        }
    }

    override fun close() = socket.close()

    private companion object { const val MAX_WANTED = 64 }
}

/** Waits longer for the other side while something big goes out to it: a [silence] counts from the last piece that left ([alive]). */
internal class PatientInput(input: InputStream, private val silence: Int) : FilterInputStream(input) {
    @Volatile private var aliveAt = System.nanoTime() - silence * 1_000_000L
    fun alive() { aliveAt = System.nanoTime() }

    private inline fun patiently(read: () -> Int): Int {
        while (true) try { return read() } catch (error: SocketTimeoutException) { if (System.nanoTime() - aliveAt >= silence * 1_000_000L) throw error }
    }
    override fun read() = patiently { `in`.read() }
    override fun read(bytes: ByteArray, offset: Int, length: Int) = patiently { `in`.read(bytes, offset, length) }
}
