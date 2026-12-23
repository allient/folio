package com.allient.folio.desktop

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom

/**
 * The notes this computer keeps: the last library opened, encrypted, with its key in [vault]. The original stays with the
 * person (the tablet or the file), so a copy that can't be read is only opened again, never repaired.
 */
internal class KeptLibrary(private val directory: File, private val vault: KeyVault?) {
    private val file = File(directory, "library.enc")

    val exists get() = file.exists()

    /** Keeps [source] in place of what was kept. False where the system has no place for a key. */
    fun keep(source: File, name: String): Boolean {
        if (vault == null) return false
        directory.mkdirs()
        // Encrypted anyway, but nobody else on this computer needs it. Windows' own rules already keep AppData private.
        runCatching { Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwx------")) }
        val key = vault.load()?.takeIf { it.size == EncryptedFile.KEY_BYTES } ?: ByteArray(EncryptedFile.KEY_BYTES).also { SecureRandom().nextBytes(it); vault.save(it) }
        // The name goes inside too: it can say as much as a note.
        val title = name.toByteArray()
        val head = ByteBuffer.allocate(4 + title.size).putInt(title.size).put(title).array()
        source.inputStream().use { EncryptedFile.write(file, key, SequenceInputStream(ByteArrayInputStream(head), it)) }
        return true
    }

    /** Puts what is kept in [target] and returns its name. */
    fun restore(target: File): String {
        val key = vault?.load() ?: throw IOException("The key of the kept notes is gone")
        val plain = File(target.path + ".plain")
        try {
            plain.outputStream().buffered().use { EncryptedFile.read(file, key, it) }
            return DataInputStream(plain.inputStream().buffered()).use { source ->
                val length = source.readInt()
                if (length !in 0..MAX_NAME) throw IOException("The kept notes are damaged")
                val name = String(source.readNBytes(length))
                target.outputStream().use { source.copyTo(it) }
                name
            }
        } finally { plain.delete() }
    }

    /** Removes the notes and their key from this computer. */
    fun remove() {
        if (file.exists() && !file.delete()) throw IOException("The kept notes could not be deleted")
        vault?.delete()
    }

    companion object {
        private const val MAX_NAME = 64 * 1024

        /** Where this system keeps an app's own data. */
        fun directory(): File {
            val home = System.getProperty("user.home")
            return when {
                System.getProperty("os.name").startsWith("Mac") -> File(home, "Library/Application Support/Folio")
                System.getProperty("os.name").startsWith("Windows") -> File(System.getenv("LOCALAPPDATA") ?: "$home/AppData/Local", "Folio")
                else -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "folio")
            }
        }
    }
}
