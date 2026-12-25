package com.allient.folio.link

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** The start of an HTTP request: its first line and headers (names in lower case). */
internal class HttpRequest(val method: String, val path: String, private val headers: Map<String, String>) {
    operator fun get(header: String) = headers[header]

    companion object {
        private const val MAX_HEAD = 16 * 1024

        fun read(input: InputStream): HttpRequest {
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) {
                val next = input.read()
                if (next < 0) throw EOFException()
                if (head.length >= MAX_HEAD) throw IOException("Long request")
                head.append(next.toChar())
            }
            val lines = head.trimEnd().split("\r\n")
            val first = lines.first().split(' ')
            if (first.size != 3 || !first[2].startsWith("HTTP/1.")) throw IOException("Not HTTP")
            return HttpRequest(first[0], first[1], lines.drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() })
        }
    }
}

/**
 * The server's end of a WebSocket, after the request was read from [from]: the bytes of its messages as two plain streams,
 * so that the same handshake and encryption run over it as between the tablet and the desktop app. What is flushed at once is one message.
 */
internal class WebSocket(from: InputStream, private val to: OutputStream) {
    private val source = DataInputStream(from)

    fun accept(key: String) {
        val answer = base64(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
        to.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $answer\r\n\r\n".toByteArray()); to.flush()
    }

    /** The browser answers by itself, which shows that it is still there. */
    fun ping() = frame(PING, ByteArray(0), 0)

    val input = object : InputStream() {
        private var left = 0
        private val mask = ByteArray(4)
        private var at = 0

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 255 }
        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (left == 0) if (!next()) return -1
            val read = source.read(target, offset, minOf(length, left))
            if (read < 0) return -1
            for (i in offset until offset + read) target[i] = (target[i].toInt() xor mask[at++ and 3].toInt()).toByte()
            left -= read
            return read
        }

        /** Goes to the next frame with data; false once the browser closed. */
        private fun next(): Boolean {
            val kind = source.read()
            if (kind < 0) return false
            val second = source.readUnsignedByte()
            // Browsers must mask what they send.
            if (second and 128 == 0) throw IOException("Not masked")
            val size = when (val short = second and 127) { 126 -> source.readUnsignedShort(); 127 -> source.readLong().let { if (it !in 0..MAX_FRAME) throw IOException("Long message"); it.toInt() }; else -> short }
            if (kind and 8 != 0 && size > 125) throw IOException("Long signal")
            source.readFully(mask); at = 0
            when (kind and 15) {
                CONTINUED, BINARY -> left = size
                CLOSE -> return false
                PING, PONG -> { val body = ByteArray(size).also(source::readFully); if (kind and 15 == PING) frame(PONG, ByteArray(size) { (body[it].toInt() xor mask[it and 3].toInt()).toByte() }, size) }
                else -> throw IOException("Unknown message")
            }
            return true
        }
    }

    val output = object : OutputStream() {
        private val waiting = java.io.ByteArrayOutputStream()
        override fun write(byte: Int) = waiting.write(byte)
        override fun write(bytes: ByteArray, offset: Int, length: Int) = waiting.write(bytes, offset, length)
        override fun flush() { if (waiting.size() > 0) { val bytes = waiting.toByteArray(); waiting.reset(); frame(BINARY, bytes, bytes.size) } }
    }

    @Synchronized private fun frame(kind: Int, bytes: ByteArray, size: Int) {
        val head = when {
            size < 126 -> byteArrayOf((128 or kind).toByte(), size.toByte())
            size < 65536 -> byteArrayOf((128 or kind).toByte(), 126, (size shr 8).toByte(), size.toByte())
            else -> byteArrayOf((128 or kind).toByte(), 127, 0, 0, 0, 0, (size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte())
        }
        to.write(head + bytes.copyOf(size)); to.flush()
    }

    private companion object {
        /** A piece of a book with its encryption takes a little more than 64 KB. It is read as it comes, never kept whole. */
        const val MAX_FRAME = 1L shl 20
        const val CONTINUED = 0; const val BINARY = 2; const val CLOSE = 8; const val PING = 9; const val PONG = 10
        const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        /** By hand: Android has java.util.Base64 only since version 8. */
        fun base64(bytes: ByteArray): String = bytes.toList().chunked(3).joinToString("") { three ->
            val bits = three.fold(0) { all, byte -> (all shl 8) or (byte.toInt() and 255) } shl (8 * (3 - three.size))
            (0..three.size).joinToString("") { LETTERS[(bits shr (18 - 6 * it)) and 63].toString() } + "=".repeat(3 - three.size)
        }
    }
}
