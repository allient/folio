package com.allient.folio.link

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What a browser asks for. The numbers are part of the protocol (`packages/viewer/src/link.ts`). */
object ViewAsk { const val PAGE = 1; const val OPEN = 2; const val THUMB = 3; const val PDF = 4; const val SEARCH = 5; const val BOOK = 6; const val CHANGE = 7; const val COVER = 8; const val FILE = 9; const val ADD = 10 }

/** Something for the browser: [kind] is a number of [ViewReply.Companion], [body] its content, read once. */
class ViewReply(val kind: Int, val size: Long, val index: Int = 0, val revision: Int = 0, val body: () -> InputStream) {
    constructor(kind: Int, bytes: ByteArray = ByteArray(0), index: Int = 0, revision: Int = 0) : this(kind, bytes.size.toLong(), index, revision, { bytes.inputStream() })
    companion object { const val NOTE = 0; const val PAGE = 1; const val NONE = 2; const val LIBRARY = 3; const val THUMB = 4; const val PDF = 5; const val FOUND = 6; const val BOOK = 7; const val FILE = 8; const val CHANGED = 9 }
}

/** What the tablet does for a browser. Called on the server's threads, for one browser at a time. */
interface ViewerSide {
    val name: String
    /** As in [TabletSide.approve]. */
    fun approve(name: String, code: String, gone: () -> Boolean): Boolean
    fun blocked()
    fun watching(name: String)
    fun left(name: String)
    /** What the browser does not know yet, after [ViewServer.changed]. The first time for a browser: everything. */
    fun news(): List<ViewReply>
    /** The answer to a [ViewAsk]; null when it is only news ([ViewAsk.OPEN]). Decides itself what the browser may have: it can ask for anything. */
    fun answer(ask: Int, body: ByteArray): ViewReply?
    /** Where a book of [size] bytes goes while it arrives, or null when it is not wanted. */
    fun expectBook(name: String, size: Long): File?
    /** Takes the whole book into the library; the file is deleted afterwards. */
    fun takeBook(file: File): Boolean
    /** As [expectBook], for a file the browser says more [about] ([ViewAsk.ADD]): JSON, as the browser wrote it. */
    fun expectFile(about: String, size: Long): File?
    /** Takes the whole file; it is deleted afterwards. The answer is the [ViewReply.index] of a [ViewReply.BOOK]: 1 when it was added. */
    fun takeFile(about: String, file: File): Int
}

/**
 * Shows notes in a browser on the same network. The web app comes from [site], a page nobody on this network can change,
 * and calls back here with a WebSocket. Everything in it is encrypted by the same handshake as in [LinkServer], because the
 * WebSocket itself can't be: no browser trusts a certificate of a device at home.
 *
 * With [offline] on, the same web app ([page]) also comes from here, for a computer without internet. Somebody on the
 * network could then change it on its way, so it is off unless the person asks for it.
 */
class ViewServer(private val side: ViewerSide, port: Int, private val site: String, private val testing: Boolean, private val page: () -> ByteArray) : Closeable {
    private val server = try { ServerSocket(port, 8) } catch (_: IOException) { ServerSocket(0, 8) }
    val port: Int get() = server.localPort
    @Volatile var offline = false
    @Volatile private var closed = false
    private val open = Collections.synchronizedSet(HashSet<Socket>())
    private val threads = Executors.newCachedThreadPool { Thread(it, "folio-view").apply { isDaemon = true } }
    private val timer = Timer("folio-view-timer", true)
    private val room = Semaphore(MAX_CALLS)
    /** One browser at a time is served; the next waits for the last answer to the one before. */
    private val showing = Semaphore(1)
    /** One browser at a time shows its code. */
    private val asking = Semaphore(1)
    private var unanswered = 0
    @Volatile private var viewer: Viewer? = null

    fun start() {
        threads.execute {
            while (!closed) {
                val socket = try { server.accept() } catch (_: IOException) { if (closed) break; Thread.sleep(200); continue }
                // One address can not take every place.
                if (synchronized(open) { open.count { it.inetAddress == socket.inetAddress } } >= MAX_FROM_ONE || !room.tryAcquire()) { socket.close(); continue }
                open += socket
                if (closed) socket.close()
                try { threads.execute { try { socket.use(::answer) } catch (_: Exception) { } finally { open -= socket; room.release() } } }
                catch (_: java.util.concurrent.RejectedExecutionException) { socket.close() }
            }
        }
    }

    /** The note or the page the person is on changed. */
    fun changed() { viewer?.changed() }

    private fun answer(socket: Socket) {
        socket.soTimeout = GREETING_MS; socket.tcpNoDelay = true
        // The timeout above is per read; this one is for all of the greeting.
        val late = object : TimerTask() { override fun run() = socket.close() }
        timer.schedule(late, GREETING_MS * 2L)
        val input = BufferedInputStream(socket.getInputStream())
        val request = HttpRequest.read(input)
        val host = request["host"].orEmpty()
        // A name instead of the address would be another site's page pointed at this device.
        val here = offline && Regex("[0-9.]+:$port").matches(host)
        when {
            request.method == "GET" && request.path == LINK_PATH && request["upgrade"].equals("websocket", ignoreCase = true) -> {
                val origin = request["origin"].orEmpty()
                val known = origin == site || (here && origin == "http://$host") || (testing && Regex("http://localhost:[0-9]+").matches(origin))
                if (!known) return reply(socket, "403 Forbidden")
                val web = WebSocket(input, socket.getOutputStream())
                web.accept(request["sec-websocket-key"] ?: return reply(socket, "400 Bad Request"))
                view(socket, web, late)
            }
            request.method == "GET" && here && request.path.substringBefore('?') == "/" -> reply(socket, "200 OK", page())
            else -> reply(socket, "404 Not Found")
        }
        late.cancel()
    }

    private fun reply(socket: Socket, status: String, body: ByteArray = ByteArray(0)) {
        val head = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().run { write(head.toByteArray()); write(body); flush() }
        socket.shutdownOutput()
    }

    private fun view(socket: Socket, web: WebSocket, late: TimerTask) {
        // A page that was loaded again calls before the call of the old one has ended.
        if (!asking.tryAcquire(3, TimeUnit.SECONDS)) return
        val next: Viewer
        try {
            val shake = Handshake.asTablet(web.input, web.output, Handshake.VIEW_MAGIC, side.name, emptyList()) {
                if (unanswered >= LinkServer.MAX_UNANSWERED) { side.blocked(); throw IOException("Too many attempts") }
                unanswered++
            }
            if (shake.channel.receive().type != HELLO) throw IOException("Bad greeting")
            if (!late.cancel()) return
            socket.soTimeout = PATIENCE_MS
            next = Viewer(socket, web, shake)
            val listening = threads.submit(Callable { next.listen() })
            if (!side.approve(shake.peer, shake.code, listening::isDone)) {
                // A browser that never reads must not hold the place of the next one.
                timer.schedule(object : TimerTask() { override fun run() = socket.close() }, REFUSING_MS)
                if (!listening.isDone) shake.channel.send(REFUSED)
                return
            }
            if (closed || listening.isDone) return
            unanswered = 0
            socket.soTimeout = SILENCE_MS
            // The one approved last is the one that sees the note.
            viewer?.close(); viewer = next
        } finally { asking.release() }
        showing.acquire()
        try {
            if (viewer !== next) return
            threads.execute(next::keepAlive)
            side.watching(next.shake.peer); next.talk()
        } finally {
            next.finish()
            if (viewer === next) { viewer = null; side.left(next.shake.peer) }
            showing.release()
        }
    }

    private inner class Viewer(private val socket: Socket, private val web: WebSocket, val shake: Handshake) : Closeable {
        private val wanted = LinkedBlockingQueue<() -> ViewReply?>(MAX_WANTED)
        private val dirty = AtomicBoolean()
        private val arrived = Collections.synchronizedSet(HashSet<Incoming>())
        /** Down once the browser is gone. */
        private val silent = CountDownLatch(1)
        @Volatile private var allowed = false
        @Volatile private var ended = false

        fun changed() { if (dirty.compareAndSet(false, true)) wanted.offer { null } }
        private fun want(answer: () -> ViewReply?) { if (!wanted.offer(answer)) throw IOException("Too many requests") }

        /** Runs on its own thread until the browser is gone. */
        fun listen() {
            var book: Incoming? = null
            try {
                while (true) {
                    val message = shake.channel.receive()
                    if (!allowed) throw IOException("Not allowed yet")
                    if (message.type == DATA) {
                        val coming = book ?: throw IOException("Unknown request")
                        if (coming.add(message.body)) { book = null; want { ViewReply(ViewReply.BOOK, index = coming.take()) } }
                        continue
                    }
                    if (message.type != ASK || message.body.isEmpty()) throw IOException("Unknown request")
                    val ask = message.body[0].toInt(); val body = message.body.copyOfRange(1, message.body.size)
                    if (ask == ViewAsk.BOOK || ask == ViewAsk.ADD) {
                        if (book != null || body.size < 9) throw IOException("Bad book")
                        val size = ByteBuffer.wrap(body).long
                        if (size <= 0) throw IOException("Bad book")
                        val about = String(body, 8, body.size - 8)
                        book = (if (ask == ViewAsk.BOOK) Incoming(side.expectBook(about, size), size) { if (side.takeBook(it)) 1 else 0 }
                            else Incoming(side.expectFile(about, size), size) { side.takeFile(about, it) }).also { arrived += it }
                    } else want { side.answer(ask, body) }
                }
            } catch (_: IOException) { } finally { ended = true; book?.drop(); socket.close(); silent.countDown() }
        }

        /** A book on its way here. Without a [file] it is read and dropped: the browser is sending it already. */
        private inner class Incoming(private val file: File?, private var left: Long, private val taken: (File) -> Int) {
            private var output = file?.let { try { it.outputStream() } catch (_: IOException) { null } }
            fun add(bytes: ByteArray): Boolean {
                left -= bytes.size
                if (left < 0) throw IOException("More than promised")
                try { output?.write(bytes) } catch (_: IOException) { output?.close(); output = null }
                if (left == 0L) output?.close()
                return left == 0L
            }
            fun take() = try { if (file != null && output != null) taken(file) else 0 } finally { drop() }
            fun drop() { arrived -= this; runCatching { output?.close() }; file?.delete() }
        }

        fun talk() {
            allowed = true
            shake.channel.send(ACCEPTED)
            dirty.set(true)
            while (!ended) {
                // Asked on every turn: a full queue may have had no place for the news.
                if (dirty.compareAndSet(true, false)) side.news().forEach(::send)
                wanted.poll(1, TimeUnit.SECONDS)?.invoke()?.let(::send)
            }
        }

        /** On its own thread, because drawing or packing something can take longer than a browser waits. */
        fun keepAlive() { try { while (!silent.await(PING_MS, TimeUnit.MILLISECONDS)) web.ping() } catch (_: IOException) { } }

        /** Ends the call and drops the books that came but were not taken yet. */
        fun finish() { socket.close(); silent.await(5, TimeUnit.SECONDS); synchronized(arrived) { arrived.toList() }.forEach { it.drop() } }

        private fun send(reply: ViewReply) {
            // Opened first: closing it is what removes a file made for this answer.
            reply.body().use { input ->
                shake.channel.send(BLOB, ByteBuffer.allocate(15).put(reply.kind.toByte()).putShort(reply.index.toShort()).putInt(reply.revision).putLong(reply.size).array())
                var left = reply.size
                val buffer = ByteArray(SecureChannel.MAX_BODY)
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) throw IOException("Less than promised")
                    shake.channel.send(DATA, buffer, read); left -= read
                }
            }
        }

        override fun close() = socket.close()
    }

    override fun close() {
        closed = true; server.close()
        synchronized(open) { open.toList() }.forEach { it.close() }
        timer.cancel(); threads.shutdown()
    }

    companion object {
        const val PORT = 8785
        private const val LINK_PATH = "/link"
        private const val HELLO = 1; private const val ACCEPTED = 2; private const val REFUSED = 3; private const val DATA = 6
        private const val BLOB = 20; private const val ASK = 21
        private const val GREETING_MS = 10_000
        private const val PATIENCE_MS = 5 * 60_000
        private const val SILENCE_MS = 60_000
        private const val PING_MS = 9_000L
        private const val REFUSING_MS = 5_000L
        private const val MAX_CALLS = 24
        private const val MAX_FROM_ONE = 6
        private const val MAX_WANTED = 64
    }
}
