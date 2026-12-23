package com.allient.folio.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom

/** The other device of a finished pairing. [secret] is known only to the two and lets them skip the code next time. */
class PairedDevice(val id: String, val name: String, val secret: ByteArray)

/**
 * How two devices agree on keys, with the tablet as the side that is called:
 *
 * 1. computer: its name and the ids of its pairings
 * 2. tablet: its name, which pairing it knows, and a hash that commits it to its key
 * 3. computer: its key
 * 4. tablet: its key, which must match the hash
 *
 * Devices that are not paired compare a six-digit [code] made from all of the above. The commitment is what makes six
 * digits enough: somebody in the middle has to fix a key before seeing the others, so every call is one guess in a million.
 * The tablet allows only a few calls that end without a yes ([LinkServer.MAX_UNANSWERED]), or they could call until the codes match. Paired devices mix their secret into the keys instead: without it
 * nothing can be read.
 */
internal class Handshake private constructor(val channel: SecureChannel, val peer: String, val known: PairedDevice?, val code: String, private val pairing: ByteArray) {
    /** What both keep once the person has agreed. */
    fun pairedDevice() = PairedDevice(sha256("id".toByteArray(), pairing).copyOf(ID).hex(), peer, pairing)

    companion object {
        private val MAGIC = "FOLIOLINK2".toByteArray()
        /** A browser that wants to see a note ([ViewServer]). */
        val VIEW_MAGIC = "FOLIOVIEW1".toByteArray()
        private const val NONCE = 16
        private const val ID = 16
        private const val MAX_FRAME = 1024
        private const val MAX_PAIRINGS = 16
        private val random = SecureRandom()

        fun asComputer(socket: Socket, name: String, paired: List<PairedDevice>) = asComputer(socket.getInputStream(), socket.getOutputStream(), MAGIC, name, paired)

        fun asComputer(from: InputStream, to: OutputStream, magic: ByteArray, name: String, paired: List<PairedDevice>): Handshake {
            val input = DataInputStream(from.buffered()); val output = DataOutputStream(to.buffered())
            val offered = paired.takeLast(MAX_PAIRINGS)
            val label = label(name).toByteArray()
            val one = magic + byteArrayOf(label.size.toByte()) + label + offered.fold(ByteArray(0)) { all, it -> all + it.id.unhex() }
            frame(output, one)
            val two = frame(input)
            if (two.size < 33) throw IOException("Bad answer")
            val known = two[0].toInt().let { if (it < 0) null else offered.getOrNull(it) ?: throw IOException("Bad answer") }
            val keys = Curve.pair()
            val three = Curve.encode(keys) + nonce()
            frame(output, three)
            val four = frame(input)
            if (four.size != Curve.POINT + NONCE || !sha256(four).contentEquals(two.copyOfRange(1, 33))) throw IOException("The key is not the one promised")
            return finish(input, output, Curve.agree(keys, four.copyOf(Curve.POINT)), listOf(one, two, three, four), known, String(two, 33, two.size - 33), computer = true)
        }

        /** [beforeReveal] is called right before the caller learns a new code and may throw to stop it. */
        fun asTablet(socket: Socket, name: String, paired: List<PairedDevice>, beforeReveal: () -> Unit = {}) =
            asTablet(socket.getInputStream(), socket.getOutputStream(), MAGIC, name, paired, beforeReveal)

        /** [magic] says what the caller wants to talk about: the same length for all, so that one call can't pass for another. */
        fun asTablet(from: InputStream, to: OutputStream, magic: ByteArray, name: String, paired: List<PairedDevice>, beforeReveal: () -> Unit): Handshake {
            val input = DataInputStream(from.buffered()); val output = DataOutputStream(to.buffered())
            val one = frame(input)
            val start = MAGIC.size + 1
            if (one.size < start || !one.copyOf(MAGIC.size).contentEquals(magic)) throw IOException("Not Folio")
            val ids = start + one[MAGIC.size].toInt()
            if (ids !in start..one.size || (one.size - ids) % ID != 0) throw IOException("Bad greeting")
            val offered = (ids until one.size step ID).map { one.copyOfRange(it, it + ID).hex() }
            val at = offered.indexOfFirst { id -> paired.any { it.id == id } }
            val keys = Curve.pair()
            val four = Curve.encode(keys) + nonce()
            val two = byteArrayOf(at.toByte()) + sha256(four) + label(name).toByteArray()
            frame(output, two)
            val three = frame(input)
            if (three.size != Curve.POINT + NONCE) throw IOException("Bad key")
            if (at < 0) beforeReveal()
            frame(output, four)
            val known = if (at < 0) null else paired.first { it.id == offered[at] }
            return finish(input, output, Curve.agree(keys, three.copyOf(Curve.POINT)), listOf(one, two, three, four), known, String(one, start, ids - start), computer = false)
        }

        private fun finish(input: DataInputStream, output: DataOutputStream, shared: ByteArray, frames: List<ByteArray>, known: PairedDevice?, peer: String, computer: Boolean): Handshake {
            // Each frame is hashed on its own, so bytes can't move from one to the next.
            val transcript = sha256(*frames.map { sha256(it) }.toTypedArray())
            val root = hmac(transcript, shared, known?.secret ?: ByteArray(0))
            fun derive(label: String) = hmac(root, label.toByteArray())
            val toTablet = derive("to tablet"); val toComputer = derive("to computer")
            val digits = (ByteBuffer.wrap(derive("code")).long ushr 1) % 1_000_000
            return Handshake(SecureChannel(input, output, if (computer) toTablet else toComputer, if (computer) toComputer else toTablet),
                label(peer), known, digits.toString().padStart(6, '0'), derive("pairing"))
        }

        /** A name safe to show: one short line, whatever the other side sent. */
        fun label(name: String): String = name.filter { !it.isISOControl() && it.category != CharCategory.FORMAT && it != '\uFFFD' }.trim().take(30).ifEmpty { "?" }

        private fun nonce() = ByteArray(NONCE).also(random::nextBytes)
        private fun frame(output: DataOutputStream, bytes: ByteArray) { output.writeShort(bytes.size); output.write(bytes); output.flush() }
        private fun frame(input: DataInputStream): ByteArray {
            val size = input.readUnsignedShort()
            if (size > MAX_FRAME) throw IOException("Bad greeting")
            return ByteArray(size).also(input::readFully)
        }
    }
}

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
fun String.unhex() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
