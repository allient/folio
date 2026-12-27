package com.allient.folio.link

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The name Folio is announced under on the local network (mDNS). */
const val LINK_SERVICE = "_folio._tcp"

internal const val HELLO = 1
internal const val ACCEPTED = 2
internal const val REFUSED = 3
/** The computer is there and wants the notes. */
internal const val START = 4
internal const val DATA = 6
internal const val PING = 9
internal const val PONG = 10
internal const val BLOB = 20
internal const val ASK = 21

private const val GREETING_MS = 10_000
/** How long the tablet waits for the person at a new computer. */
private const val COMPARING_MS = 120_000L
/** Time for the person to compare the codes. */
private const val PATIENCE_MS = 5 * 60_000
/** Both sides hear from the other every few seconds, so after this long it is gone. */
internal const val SILENCE_MS = 60_000

class LinkRefusedException : IOException("The person refused")

/** What a computer asks for. A tablet answers [LinkReply.NONE] to what it does not know, as Folio up to 1.0.62 does to [BOOK] and [SUGGEST]. */
object LinkAsk { const val PAGE = 1; const val FILE = 2; const val BOOK = 3; const val SUGGEST = 4; const val WITHDRAW = 5; const val ADD = 6 }

/**
 * The answers. Smaller numbers are news, which nobody asked for: a computer up to 1.0.62 hangs up on a kind it does not know,
 * so a new kind may only go to a computer that asked for something new.
 */
object LinkReply { const val PAGE = 101; const val FILE = 102; const val NONE = 103; const val BOOK = 104; const val SUGGESTED = 105; const val ADDED = 106 }

/** What the tablet does when a computer calls. Everything runs on the server's own threads and may take its time. */
interface TabletSide {
    val name: String
    fun paired(): List<PairedDevice>
    fun remember(device: PairedDevice)
    /** Asks the person whether the computer [name] shows the same [code]. The question is withdrawn once [gone]: the computer hung up. */
    fun approve(name: String, code: String, gone: () -> Boolean): Boolean
    /** Too many calls ended without a yes: no new computer is answered until sharing starts again. */
    fun blocked()
    /** [computer] is there from now on and knows nothing yet. The one before it has left. */
    fun connected(computer: PairedDevice)
    fun left(computer: PairedDevice)
    /** Something the computer does not know yet, or null when there is nothing; then it is asked again after [LinkServer.changed]. */
    fun news(): ViewReply?
    /** The answer to a [LinkAsk]. Decides itself what the computer may have: it can ask for anything. */
    fun answer(ask: Int, body: ByteArray): ViewReply
    /** As in [ViewerSide.expectFile], in a folder of its own, which goes away with the file. */
    fun expectFile(about: String, size: Long): File?
    /** As in [ViewerSide.takeFile]. */
    fun takeFile(about: String, file: File): Int
}

/** Answers computers until it is closed. One is served at a time: the one allowed last. */
class LinkServer internal constructor(private val tablet: TabletSide, port: Int, private val silence: Int) : Closeable {
    constructor(tablet: TabletSide, port: Int = 0) : this(tablet, port, SILENCE_MS)

    private val server = ServerSocket(port, 4)
    @Volatile private var talking: Socket? = null
    @Volatile private var closed = false
    @Volatile private var session: LinkSession? = null
    val port: Int get() = server.localPort
    /** Codes shown to callers since the last yes. */
    private var unanswered = 0
    private val timer = Timer("folio-link-timer", true)
    private val threads = Executors.newCachedThreadPool { Thread(it, "folio-link-work").apply { isDaemon = true } }
    /** One thread, so a computer is served only after the one before was let go. */
    private val serving = Executors.newSingleThreadExecutor { Thread(it, "folio-link-serve").apply { isDaemon = true } }

    fun start() {
        Thread({
            while (!closed) {
                val socket = try { server.accept() } catch (_: IOException) { if (closed) break; Thread.sleep(200); continue }
                talking = socket
                if (closed) socket.close()
                val stays = try { answer(socket) } catch (_: Exception) { false }
                talking = null
                if (!stays) socket.close()
            }
        }, "folio-link").apply { isDaemon = true }.start()
    }

    /** The notes, or what is open, changed. */
    fun changed() { session?.changed() }

    /** Ends the connection of the computer with this pairing. Called after it is gone from [TabletSide.paired]. */
    fun forget(id: String) { synchronized(letting) { session?.takeIf { it.computer.id == id } }?.close() }
    /** Held while a computer is let in, so that it is either refused or already there to be cut off by [forget]. */
    private val letting = Any()

    private fun closeIn(socket: Socket, ms: Long) = object : TimerTask() { override fun run() = socket.close() }.also { timer.schedule(it, ms) }

    /** Whether the caller was allowed and is being served, on another thread. */
    private fun answer(socket: Socket): Boolean {
        socket.soTimeout = GREETING_MS; socket.tcpNoDelay = true
        // The timeout above is per read; this one is for the whole greeting.
        val late = closeIn(socket, GREETING_MS * 2L)
        val input = PatientInput(socket.getInputStream(), silence)
        val shake = Handshake.asTablet(input, socket.getOutputStream(), tablet.name, tablet.paired()) {
            if (unanswered >= MAX_UNANSWERED) { tablet.blocked(); throw IOException("Too many attempts") }
            unanswered++
        }
        // Proves the computer has the keys, and for a paired one the secret, before anybody is asked.
        if (shake.channel.receive().type != HELLO) throw IOException("Bad greeting")
        if (!late.cancel()) return false
        socket.soTimeout = PATIENCE_MS
        // The computer says nothing until it is allowed, so an answer to this before then means it hung up.
        val request = threads.submit(Callable { shake.channel.receive() })
        if (shake.known == null && !tablet.approve(shake.peer, shake.code, request::isDone)) {
            // A computer that never reads must not hold the next one up.
            closeIn(socket, REFUSING_MS)
            if (!request.isDone) shake.channel.send(REFUSED)
            return false
        }
        if (closed || request.isDone) return false
        if (shake.known != null && !isPaired(shake.known)) return false
        // The person compares the codes on a new computer too.
        val slow = closeIn(socket, if (shake.known == null) COMPARING_MS else GREETING_MS.toLong())
        shake.channel.send(ACCEPTED)
        if (request.get().type != START || !slow.cancel()) throw IOException("Unknown request")
        // Only now: the computer is there and has the pairing too.
        val computer = shake.known ?: shake.pairedDevice().also { unanswered = 0; tablet.remember(it) }
        socket.soTimeout = silence
        val next = LinkSession(socket, shake.channel, computer, tablet, input, silence)
        synchronized(letting) {
            if (!isPaired(computer)) return false
            session?.close(); session = next
        }
        if (closed) return false
        serving.execute { try { next.serve(threads) } finally { if (session === next) session = null } }
        return true
    }

    private fun isPaired(computer: PairedDevice) = tablet.paired().any { it.id == computer.id }

    override fun close() {
        closed = true; server.close(); talking?.close(); session?.close()
        timer.cancel(); serving.shutdown(); threads.shutdown()
    }

    companion object { const val MAX_UNANSWERED = 5; private const val REFUSING_MS = 5_000L }
}

/** The computer's call to a tablet. Closing it from another thread ends whatever it is waiting for. */
class LinkCall internal constructor(private val silence: Int) : Closeable {
    constructor() : this(SILENCE_MS)

    private val socket = Socket()
    private lateinit var channel: SecureChannel
    private var reading: LinkBlob? = null

    /**
     * Calls the tablet and returns its name once it said yes. When the two are not paired yet, [onCode] gets the code to show
     * and returns the person's answer here, which may take its time: anybody can answer to a tablet's name, so nothing is told
     * to the other side before that yes. Then [onPaired] is called. Throws [LinkRefusedException] when the tablet said no.
     */
    fun connect(host: String, port: Int, name: String, paired: List<PairedDevice>, onCode: (tablet: String, code: String) -> Future<Boolean>, onPaired: (PairedDevice) -> Unit): String {
        socket.connect(InetSocketAddress(host, port), GREETING_MS)
        socket.soTimeout = GREETING_MS; socket.tcpNoDelay = true
        val shake = Handshake.asComputer(socket, name, paired)
        channel = shake.channel
        channel.send(HELLO)
        val same = if (shake.known == null) onCode(shake.peer, shake.code) else null
        socket.soTimeout = PATIENCE_MS
        when (channel.receive().type) { ACCEPTED -> Unit; REFUSED -> throw LinkRefusedException(); else -> throw IOException("Bad answer") }
        if (same != null) {
            // Less than the tablet waits, or a late yes would pair with one that has hung up.
            val yes = try { same.get(COMPARING_MS - GREETING_MS, TimeUnit.MILLISECONDS) } catch (_: TimeoutException) { false } catch (_: ExecutionException) { false }
            if (!yes) { close(); throw IOException("The codes were not compared") }
            onPaired(shake.pairedDevice())
        }
        channel.send(START)
        socket.soTimeout = silence
        return shake.peer
    }

    /** What the tablet sent next: news or, in the order of the questions, an answer. Null every few seconds while it has nothing to say. */
    fun next(): LinkBlob? {
        reading?.skip(); reading = null
        val message = receive()
        if (message.type == PING) return null
        if (message.type != BLOB || message.body.size != 15) throw IOException("Bad answer")
        val head = ByteBuffer.wrap(message.body)
        val kind = head.get().toInt(); val index = head.short.toInt(); head.int
        val size = head.long
        if (size < 0) throw IOException("Bad answer")
        return LinkBlob(kind, index, size) { var data = receive(); while (data.type == PING) data = receive(); if (data.type != DATA) throw IOException("Bad answer"); data.body }.also { reading = it }
    }

    private fun receive(): Message = channel.receive().also { if (it.type == PING) send(PONG) }
    /** The tablet's news are read on one thread while a file goes out on another. */
    @Synchronized private fun send(type: Int, body: ByteArray = ByteArray(0), length: Int = body.size) = channel.send(type, body, length)

    fun ask(kind: Int, body: String) = send(ASK, byteArrayOf(kind.toByte()) + body.toByteArray())

    /** Sends a file with what the tablet should know [about] it; what became of it comes as the index of [LinkReply.ADDED]. One after the other. */
    fun sendFile(about: String, size: Long, from: InputStream, onProgress: (Float) -> Unit) {
        send(ASK, ByteBuffer.allocate(9).put(LinkAsk.ADD.toByte()).putLong(size).array() + about.toByteArray())
        val buffer = ByteArray(SecureChannel.MAX_BODY)
        var left = size; var told = -1
        while (left > 0) {
            val read = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            // The tablet waits for the size it was told, so a file that got shorter ends the call.
            if (read < 0) { close(); throw IOException("The file changed") }
            send(DATA, buffer, read); left -= read
            val percent = ((size - left) * 100 / size).toInt()
            if (percent != told) { told = percent; onProgress(percent / 100f) }
        }
    }

    override fun close() = socket.close()
}

/** Something the tablet sent. Its content is read once, or skipped. */
class LinkBlob internal constructor(val kind: Int, val index: Int, val size: Long, private val receive: () -> ByteArray) {
    private var left = size

    private fun read(each: (ByteArray) -> Unit) {
        while (left > 0) {
            val data = receive()
            if (data.isEmpty() || data.size > left) throw IOException("More than promised")
            left -= data.size; each(data)
        }
    }

    fun bytes(limit: Long): ByteArray {
        if (size > limit) throw IOException("Too much")
        val all = ByteArray(size.toInt()); var at = 0
        read { it.copyInto(all, at); at += it.size }
        return all
    }
    fun save(to: File, limit: Long) {
        if (size > limit) throw IOException("Too much")
        to.outputStream().use { output -> read(output::write) }
    }
    internal fun skip() = read { }
}
