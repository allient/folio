package com.allient.folio.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key, "HmacSHA256")); parts.forEach(::update); doFinal()
}
internal fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }

/** Diffie-Hellman on P-256, the curve every Android version Folio runs on has. Points travel as their two coordinates. */
internal object Curve {
    const val POINT = 64
    // From a key, because Android has AlgorithmParameters for EC only since version 8.
    private val parameters: ECParameterSpec by lazy { (pair().public as ECPublicKey).params }

    fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }

    fun encode(pair: KeyPair): ByteArray = (pair.public as ECPublicKey).w.let { fixed(it.affineX) + fixed(it.affineY) }

    fun agree(mine: KeyPair, theirs: ByteArray): ByteArray {
        if (theirs.size != POINT) throw IOException("Bad key")
        val x = BigInteger(1, theirs.copyOfRange(0, 32)); val y = BigInteger(1, theirs.copyOfRange(32, 64))
        // A point that is not on the curve would leak the private key.
        val p = (parameters.curve.field as ECFieldFp).p
        val onCurve = x < p && y < p && (y * y - (x * x * x + parameters.curve.a * x + parameters.curve.b)).mod(p).signum() == 0
        if (!onCurve) throw IOException("Bad key")
        val key = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), parameters))
        return KeyAgreement.getInstance("ECDH").run { init(mine.private); doPhase(key, true); generateSecret() }
    }

    private fun fixed(value: BigInteger): ByteArray {
        val bytes = value.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
        return ByteArray(32 - bytes.size) + bytes
    }
}

internal class Message(val type: Int, val body: ByteArray)

/**
 * Encrypted messages after the handshake: AES-256-GCM with one key per direction and a counter as nonce, so a changed,
 * repeated, dropped or reordered message is refused.
 */
internal class SecureChannel(private val input: DataInputStream, private val output: DataOutputStream, private val sendKey: ByteArray, private val receiveKey: ByteArray) {
    private var sent = 0L
    private var received = 0L

    private fun cipher(mode: Int, key: ByteArray, count: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(count).array()))
    }

    fun send(type: Int, body: ByteArray = ByteArray(0), length: Int = body.size) {
        val cipher = cipher(Cipher.ENCRYPT_MODE, sendKey, sent++)
        val head = cipher.update(byteArrayOf(type.toByte())) ?: ByteArray(0)
        val rest = cipher.doFinal(body, 0, length)
        output.writeInt(head.size + rest.size); output.write(head); output.write(rest); output.flush()
    }

    fun receive(): Message {
        val size = input.readInt()
        if (size !in 17..MAX_BODY + 17) throw IOException("Bad message")
        val sealed = ByteArray(size).also(input::readFully)
        val plain = try { cipher(Cipher.DECRYPT_MODE, receiveKey, received++).doFinal(sealed) } catch (error: GeneralSecurityException) { throw IOException("The message was changed or has another key", error) }
        return Message(plain[0].toInt(), plain.copyOfRange(1, plain.size))
    }

    companion object { const val MAX_BODY = 64 * 1024 }
}
