package com.allient.folio.link

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** The name Folio is announced under on the local network (mDNS). */
const val LINK_SERVICE = "_folio._tcp"

private const val HELLO = 1
private const val ACCEPTED = 2
private const val REFUSED = 3
private const val GET_LIBRARY = 4
private const val LIBRARY = 5
private const val DATA = 6
private const val END = 7
private const val FAILED = 8

private const val GREETING_MS = 10_000
/** Time for the person to compare the codes, and for the tablet to pack a big library. */
private const val PATIENCE_MS = 5 * 60_000

class LinkRefusedException : IOException("The person refused")

/** What the tablet does when a computer calls. Everything runs on the server's own thread and may take its time. */
interface TabletSide {
    val name: String
    fun paired(): List<PairedDevice>
    fun remember(device: PairedDevice)
    /** Asks the person whether the computer [name] shows the same [code]. The question is withdrawn once [gone]: the computer hung up. */
    fun approve(name: String, code: String, gone: () -> Boolean): Boolean
    /** Too many calls ended without a yes: no new computer is answered until sharing starts again. */
    fun blocked()
    /** Packs the library as a `.folio` file, which is deleted once sent. */
    fun library(): File
    fun sending(name: String, fraction: Float)
    fun sent(name: String)
    /** A connection that got as far as being allowed did not finish. */
    fun failed(error: Exception)
}

/** Answers computers, one at a time, until it is closed. */
class LinkServer(private val tablet: TabletSide, port: Int = 0) : Closeable {
    private val server = ServerSocket(port, 4)
    @Volatile private var talking: Socket? = null
    @Volatile private var closed = false
    val port: Int get() = server.localPort
    /** Codes shown to callers since the last yes. */
    private var unanswered = 0
    private val timer = Timer("folio-link-timer", true)
    private val reader = Executors.newCachedThreadPool { Thread(it, "folio-link-reader").apply { isDaemon = true } }

    fun start() {
        Thread({
            while (!closed) {
                val socket = try { server.accept() } catch (_: IOException) { if (closed) break; Thread.sleep(200); continue }
                talking = socket
                if (closed) socket.close()
                socket.use { answer(it) }
                talking = null
            }
        }, "folio-link").apply { isDaemon = true }.start()
    }

    private fun answer(socket: Socket) {
        var allowed = false
        try {
            socket.soTimeout = GREETING_MS
            // The timeout above is per read; this one is for the whole greeting.
            val late = object : TimerTask() { override fun run() = socket.close() }
            timer.schedule(late, GREETING_MS * 2L)
            val shake = Handshake.asTablet(socket, tablet.name, tablet.paired()) {
                if (unanswered >= MAX_UNANSWERED) { tablet.blocked(); throw IOException("Too many attempts") }
                unanswered++
            }
            // Proves the computer has the keys, and for a paired one the secret, before anybody is asked.
            if (shake.channel.receive().type != HELLO) throw IOException("Bad greeting")
            if (!late.cancel()) return
            socket.soTimeout = PATIENCE_MS
            // The computer says nothing until it is allowed, so an answer to this before then means it hung up.
            val request = reader.submit(Callable { shake.channel.receive() })
            if (shake.known == null && !tablet.approve(shake.peer, shake.code, request::isDone)) {
                if (!request.isDone) shake.channel.send(REFUSED)
                return
            }
            if (closed || request.isDone) return
            shake.channel.send(ACCEPTED)
            if (request.get().type != GET_LIBRARY) throw IOException("Unknown request")
            // Only now: the computer is there and has the pairing too.
            if (shake.known == null) { unanswered = 0; tablet.remember(shake.pairedDevice()) }
            allowed = true
            tablet.sending(shake.peer, 0f)
            val file = try { tablet.library() } catch (error: Exception) { shake.channel.send(FAILED); throw error }
            try { send(shake, file) } finally { file.delete() }
            tablet.sent(shake.peer)
        } catch (error: Exception) {
            if (allowed && !closed) tablet.failed(error)
        }
    }

    private fun send(shake: Handshake, file: File) {
        val size = file.length()
        shake.channel.send(LIBRARY, ByteBuffer.allocate(8).putLong(size).array())
        val buffer = ByteArray(SecureChannel.MAX_BODY)
        var done = 0L; var told = 0
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                shake.channel.send(DATA, buffer, read)
                done += read
                val percent = (done * 100 / size.coerceAtLeast(1)).toInt()
                if (percent != told) { told = percent; tablet.sending(shake.peer, percent / 100f) }
            }
        }
        shake.channel.send(END)
    }

    override fun close() { closed = true; server.close(); talking?.close(); timer.cancel(); reader.shutdown() }

    companion object { const val MAX_UNANSWERED = 5 }
}

/** The computer's call to a tablet. Closing it from another thread ends whatever it is waiting for. */
class LinkCall : Closeable {
    private val socket = Socket()

    /**
     * Gets the tablet's library into [target] and returns the tablet's name. [onCode] is called with the code to show when
     * the two are not paired yet, [onPaired] once the person agreed on the tablet. Throws [LinkRefusedException] when they did not.
     */
    fun library(host: String, port: Int, name: String, paired: List<PairedDevice>, target: File,
                onCode: (tablet: String, code: String) -> Unit, onPaired: (PairedDevice) -> Unit, onProgress: (Float) -> Unit): String {
        socket.connect(InetSocketAddress(host, port), GREETING_MS)
        socket.soTimeout = GREETING_MS
        val shake = Handshake.asComputer(socket, name, paired)
        shake.channel.send(HELLO)
        if (shake.known == null) onCode(shake.peer, shake.code)
        socket.soTimeout = PATIENCE_MS
        when (shake.channel.receive().type) { ACCEPTED -> Unit; REFUSED -> throw LinkRefusedException(); else -> throw IOException("Bad answer") }
        if (shake.known == null) onPaired(shake.pairedDevice())
        onProgress(0f)
        shake.channel.send(GET_LIBRARY)
        val head = shake.channel.receive()
        if (head.type != LIBRARY || head.body.size != 8) throw IOException("The tablet could not send its notes")
        val size = ByteBuffer.wrap(head.body).long
        if (size < 0 || size > target.absoluteFile.parentFile.usableSpace) throw IOException("Not enough space")
        socket.soTimeout = GREETING_MS * 3
        var done = 0L
        target.outputStream().use { output ->
            while (true) {
                val message = shake.channel.receive()
                if (message.type == END) break
                if (message.type != DATA) throw IOException("Bad answer")
                done += message.body.size
                if (done > size) throw IOException("More than promised")
                output.write(message.body)
                onProgress(done.toFloat() / size.coerceAtLeast(1))
            }
        }
        if (done != size) throw IOException("Less than promised")
        return shake.peer
    }

    override fun close() = socket.close()
}
