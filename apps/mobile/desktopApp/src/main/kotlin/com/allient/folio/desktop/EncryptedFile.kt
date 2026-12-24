package com.allient.folio.desktop

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A file encrypted with AES-256-GCM in pieces, so a big library is never held in memory. Each piece is authenticated with
 * its number and whether it is the last: a changed, reordered, missing or cut-off piece is refused.
 *
 * Layout: [MAGIC], 7 random bytes (new for every file), then pieces of [PIECE] bytes, each followed by its 16-byte tag.
 */
internal object EncryptedFile {
    const val KEY_BYTES = 32
    private val MAGIC = "FOLIOENC1".toByteArray()
    private const val PIECE = 64 * 1024
    private const val TAG = 16

    private fun cipher(mode: Int, key: ByteArray, prefix: ByteArray, number: Int, last: Boolean) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(number).put(if (last) 1 else 0).array()
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, nonce))
        updateAAD(MAGIC)
    }

    /** Encrypts [from] into [to], which is replaced only once everything is written. */
    fun write(to: File, key: ByteArray, from: InputStream) {
        val part = File(to.path + ".part")
        try {
            part.outputStream().use { file ->
                val out = file.buffered()
                val prefix = ByteArray(7).also(SecureRandom()::nextBytes)
                out.write(MAGIC); out.write(prefix)
                var number = 0; var piece = from.readNBytes(PIECE)
                while (true) {
                    val next = if (piece.size < PIECE) ByteArray(0) else from.readNBytes(PIECE)
                    val last = next.isEmpty()
                    out.write(cipher(Cipher.ENCRYPT_MODE, key, prefix, number++, last).doFinal(piece))
                    if (last) break
                    piece = next
                }
                out.flush(); file.fd.sync()
            }
            Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally { part.delete() }
    }

    /** Decrypts [from] into [to]. Throws when the key is not its key or the file was changed; what [to] got must then be thrown away. */
    fun read(from: File, key: ByteArray, to: OutputStream) = DataInputStream(from.inputStream().buffered()).use { source ->
        try {
            if (!source.readNBytes(MAGIC.size).contentEquals(MAGIC)) throw IOException("Not an encrypted Folio file")
            val prefix = source.readNBytes(7)
            if (prefix.size < 7) throw IOException("The file is cut off")
            var number = 0; var piece = source.readNBytes(PIECE + TAG)
            while (true) {
                if (piece.size < TAG) throw IOException("The file is cut off")
                val next = if (piece.size < PIECE + TAG) ByteArray(0) else source.readNBytes(PIECE + TAG)
                to.write(cipher(Cipher.DECRYPT_MODE, key, prefix, number++, next.isEmpty()).doFinal(piece))
                if (next.isEmpty()) break
                piece = next
            }
        } catch (error: GeneralSecurityException) {
            throw IOException("The file was changed or has another key", error)
        }
    }
}
