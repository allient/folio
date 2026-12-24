package com.allient.folio

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup file only its password opens. Around the ordinary `.folio` archive stands:
 *
 * `FOLIOSEA` · version (1 byte) · rounds (4) · salt (16) · file salt (16) · check (16), then the archive in pieces of
 * [PIECE] bytes, each AES-256-GCM with a 16-byte tag.
 *
 * The password and salt give a master key (PBKDF2, HMAC-SHA256); the file salt gives each file a key of its own, so a
 * piece's number can be its nonce. The number and whether it is the last piece are part of that nonce and the header is
 * authenticated with every piece, so pieces cannot be changed, moved, repeated or left out unnoticed. [Key.check] tells
 * a wrong password from a damaged file.
 */
internal object SealedBackup {
    private val MAGIC = "FOLIOSEA".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    private const val PIECE = 64 * 1024
    private const val TAG = 16
    private const val HEADER = 8 + 1 + 4 + 16 + 16 + 16
    const val ROUNDS = 600_000
    const val SHORTEST_PASSWORD = 8

    /** What a password comes to with its [salt]; this, never the password, is kept on the device. */
    class Key(val master: ByteArray, val salt: ByteArray, val rounds: Int) {
        internal fun file(fileSalt: ByteArray) = SecretKeySpec(mac(master, "folio backup data".toByteArray() + fileSalt), "AES")
        internal val check: ByteArray get() = mac(master, "folio backup check".toByteArray()).copyOf(16)
    }

    class WrongPassword : UserInputException(R.string.error_backup_password, "The password does not open this backup.")

    fun key(password: String, salt: ByteArray = random(16), rounds: Int = ROUNDS): Key {
        val text = java.text.Normalizer.normalize(password, java.text.Normalizer.Form.NFC)
        // The platform's own PBKDF2 is many times faster, but it is missing before Android 8.
        val master = if (Build.VERSION.SDK_INT >= 26) {
            val spec = PBEKeySpec(text.toCharArray(), salt, rounds, 256)
            try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        } else pbkdf2(text.toByteArray(), salt, rounds)
        return Key(master, salt, rounds)
    }

    /** PBKDF2 with HMAC-SHA256 for one block (32 bytes), which is all AES-256 needs. */
    internal fun pbkdf2(password: ByteArray, salt: ByteArray, rounds: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        mac.update(salt); var last = mac.doFinal(byteArrayOf(0, 0, 0, 1)); val out = last.copyOf()
        repeat(rounds - 1) { last = mac.doFinal(last); for (i in out.indices) out[i] = (out[i].toInt() xor last[i].toInt()).toByte() }
        return out
    }

    fun isSealed(start: ByteArray) = start.size >= MAGIC.size && start.copyOf(MAGIC.size).contentEquals(MAGIC)
    fun isSealed(input: InputStream): Boolean = isSealed(ByteArray(MAGIC.size).also { input.fill(it) })

    fun seal(output: OutputStream, key: Key): OutputStream = Sealing(output, key)

    /**
     * The archive inside [input], or [input] itself when it is not sealed. [keyFor] gives the key for a file's salt and
     * rounds; with null, or a key that does not fit, it throws [WrongPassword].
     */
    fun open(input: InputStream, keyFor: (salt: ByteArray, rounds: Int) -> Key?): InputStream {
        val source = PushbackInputStream(input, MAGIC.size); val start = ByteArray(MAGIC.size); val count = source.fill(start)
        if (count < MAGIC.size || !isSealed(start)) { source.unread(start, 0, count); return source }
        val rest = ByteArray(HEADER - MAGIC.size)
        if (source.fill(rest) < rest.size) throw damaged()
        val header = ByteBuffer.wrap(rest)
        if (header.get().toInt() != VERSION) throw UserInputException(R.string.error_backup_newer, "This backup was made by a newer version of Folio.")
        val rounds = header.int; val salt = ByteArray(16).also(header::get); val fileSalt = ByteArray(16).also(header::get); val check = ByteArray(16).also(header::get)
        // A damaged or hostile file must not make the device count for hours.
        if (rounds !in 1..10_000_000) throw damaged()
        val key = keyFor(salt, rounds) ?: throw WrongPassword()
        if (!MessageDigest.isEqual(check, key.check)) throw WrongPassword()
        return Opening(source, key.file(fileSalt), start + rest)
    }

    /**
     * Writes [plain] sealed to a file beside it, opens that file again and compares it with [plain]; only then is [plain]
     * deleted and the sealed file returned. A backup that cannot be opened is worse than none.
     */
    fun sealFile(plain: File, key: Key, checkActive: () -> Unit = {}): File {
        val sealed = ScratchFiles.claim(File(plain.parentFile, "${java.util.UUID.randomUUID()}.partial"))
        val target = File(plain.parentFile, "${plain.nameWithoutExtension}-${java.util.UUID.randomUUID()}.${plain.extension}")
        try {
            seal(sealed.outputStream().buffered(), key).use { out -> CheckedInput(plain.inputStream(), checkActive).use { it.copyTo(out, PIECE) } }
            fun sum(input: InputStream) = MessageDigest.getInstance("SHA-256").let { digest ->
                val buffer = ByteArray(PIECE)
                input.use { while (true) { checkActive(); val n = it.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
                digest.digest()
            }
            if (!sum(open(sealed.inputStream().buffered()) { _, _ -> key }).contentEquals(sum(plain.inputStream()))) throw UserIoException(R.string.error_backup_verify, "The protected backup does not match.")
            if (!sealed.renameTo(target)) throw UserIoException(R.string.error_backup_failed, "Could not finish the backup.")
            plain.delete()
            return target
        } catch (error: Throwable) { sealed.delete(); throw error } finally { ScratchFiles.release(sealed) }
    }

    private fun damaged() = UserInputException(R.string.error_backup_damaged, "The protected backup is damaged or incomplete.")
    private fun random(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)
    private fun mac(key: ByteArray, text: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(text)
    private fun nonce(number: Int, last: Boolean) = ByteBuffer.allocate(12).putInt(0).putInt(number).putInt(if (last) 1 else 0).array()
    private fun cipher(mode: Int, key: SecretKey, number: Int, last: Boolean, header: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG * 8, nonce(number, last))); updateAAD(header) }

    private fun InputStream.fill(into: ByteArray): Int {
        var at = 0
        while (at < into.size) { val n = read(into, at, into.size - at); if (n < 0) break; at += n }
        return at
    }

    private class Sealing(private val out: OutputStream, key: Key) : OutputStream() {
        private val fileSalt = random(16)
        private val header = ByteBuffer.allocate(HEADER).put(MAGIC).put(VERSION.toByte()).putInt(key.rounds).put(key.salt).put(fileSalt).put(key.check).array()
        private val file = key.file(fileSalt)
        private val piece = ByteArray(PIECE); private var held = 0; private var number = 0; private var closed = false
        init { out.write(header) }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off; var left = len
            while (left > 0) {
                // A full piece waits until more comes: the last one is sealed as the last.
                if (held == PIECE) flushPiece(last = false)
                val n = minOf(left, PIECE - held)
                System.arraycopy(b, from, piece, held, n); held += n; from += n; left -= n
            }
        }
        private fun flushPiece(last: Boolean) {
            if (number < 0) throw IOException("The backup is too large.")
            out.write(cipher(Cipher.ENCRYPT_MODE, file, number++, last, header).doFinal(piece, 0, held)); held = 0
        }
        override fun close() { if (closed) return; closed = true; out.use { flushPiece(last = true); it.flush() } }
    }

    private class Opening(private val source: PushbackInputStream, private val file: SecretKey, private val header: ByteArray) : InputStream() {
        private val sealed = ByteArray(PIECE + TAG); private var plain = ByteArray(0); private var at = 0; private var number = 0; private var done = false
        override fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255 }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (at == plain.size) { if (done) return -1; next() }
            val n = minOf(len, plain.size - at)
            System.arraycopy(plain, at, b, off, n); at += n
            return n
        }
        private fun next() {
            val count = source.fill(sealed)
            val after = if (count == sealed.size) source.read() else -1
            if (after >= 0) source.unread(after)
            done = after < 0
            if (count < TAG) throw damaged()
            plain = try { cipher(Cipher.DECRYPT_MODE, file, number++, done, header).doFinal(sealed, 0, count) } catch (_: AEADBadTagException) { throw damaged() }
            at = 0
        }
        override fun close() = source.close()
    }
}

/**
 * The key of this device's protected backups. The password itself is never stored: the key made from it is, wrapped by a key
 * that never leaves the Android Keystore, so the smart backup can write without asking. A sync folder has one of its own ([name]).
 */
internal class BackupPassword(context: Context, name: String = "backup-password") {
    private val preferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    val isSet: Boolean get() = preferences.contains(WRAPPED)

    /** Slow on purpose (about a second): never on the main thread. */
    fun set(password: String) = store(SealedBackup.key(password))

    fun store(key: SealedBackup.Key) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapper(create = true)) }
        val wrapped = cipher.doFinal(key.master)
        preferences.edit().putString(WRAPPED, text(wrapped)).putString(NONCE, text(cipher.iv)).putString(SALT, text(key.salt)).putInt(ROUNDS, key.rounds).apply()
    }

    /** The Keystore key stays: without the wrapped key beside it, it opens nothing. */
    fun clear() = preferences.edit().clear().apply()

    /** Null when no password is set. A key that cannot be read back is an error: a backup is then never written unprotected. */
    fun key(): SealedBackup.Key? {
        if (!isSet) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, checkNotNull(wrapper(create = false)), GCMParameterSpec(128, bytes(NONCE))) }
            SealedBackup.Key(cipher.doFinal(bytes(WRAPPED)), bytes(SALT), preferences.getInt(ROUNDS, SealedBackup.ROUNDS))
        } catch (error: Exception) { throw UserStateException(R.string.error_backup_password_lost, "The backup password must be set again.", cause = error) }
    }

    /** The key for a file, when that file was sealed with this device's password. */
    fun keyFor(salt: ByteArray): SealedBackup.Key? = runCatching { key() }.getOrNull()?.takeIf { it.salt.contentEquals(salt) }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun wrapper(create: Boolean): SecretKey? = (store().getKey(ALIAS, null) as? SecretKey) ?: if (!create) null else
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    private fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun bytes(name: String): ByteArray = Base64.decode(checkNotNull(preferences.getString(name, null)), Base64.NO_WRAP)

    private companion object {
        const val ALIAS = "folio-backup"
        const val WRAPPED = "key"; const val NONCE = "nonce"; const val SALT = "salt"; const val ROUNDS = "rounds"
    }
}
