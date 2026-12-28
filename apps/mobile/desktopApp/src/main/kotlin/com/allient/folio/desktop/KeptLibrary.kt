package com.allient.folio.desktop

import com.allient.folio.link.PairedDevice
import com.allient.folio.link.hex
import com.allient.folio.link.unhex
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom

/**
 * The notes this computer keeps, encrypted, with their key in the system's vault: the last file opened, or what a tablet sent ([notes]),
 * whichever came last. The original stays with the person, so a copy that can't be read is only got again, never repaired.
 */
internal class KeptLibrary(private val directory: File, system: KeyVault?) {
    private val vault = system?.let(::ReadOnceVault)
    private val file = File(directory, "library.enc")
    private val tablets = File(directory, "tablets.enc")

    private val synced = File(directory, "notes")

    /** Whether notes can be shown from here. */
    val complete get() = file.exists() || KeptNotes.complete(synced)
    /** Whether there is anything to remove, also from a tablet that left halfway. */
    val exists get() = file.exists() || !synced.list().isNullOrEmpty()

    /** The notes of a tablet, kept piece by piece; null where the system has no place for a key. */
    @Synchronized fun notes(): KeptNotes? { prepare(); return KeptNotes(synced, key() ?: return null) }
    /** The notes of a tablet, when they are what is kept. */
    fun keptNotes(): KeptNotes? = if (!KeptNotes.complete(synced) || file.exists() && file.lastModified() > KeptNotes.age(synced)) null
        else KeptNotes(synced, vault?.load() ?: throw IOException("The key of the kept notes is gone"))
    /** Earlier versions of a note of the tablet, the newest first. */
    fun versions(note: String): List<KeptVersion> = keptNotes()?.versions()?.filter { it.note == note }?.asReversed().orEmpty()
    /** When the kept notes of a tablet were last written. */
    val writtenAt get() = KeptNotes.age(synced)
    /** The notes of a tablet took the place of the file. */
    @Synchronized fun dropFile() { file.delete() }

    private fun prepare() {
        directory.mkdirs()
        // Encrypted anyway, but nobody else on this computer needs it. Windows' own rules already keep AppData private.
        runCatching { Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwx------")) }
    }

    private fun key(): ByteArray? = vault?.run { load()?.takeIf { it.size == EncryptedFile.KEY_BYTES } ?: ByteArray(EncryptedFile.KEY_BYTES).also { SecureRandom().nextBytes(it); save(it) } }

    /** The tablets this computer is paired with, encrypted with the same key: whoever has their secrets can ask them for the notes. */
    fun tablets(): List<PairedDevice> = if (!tablets.exists()) emptyList() else runCatching {
        val key = vault?.load() ?: return emptyList()
        val lines = ByteArrayOutputStream().also { EncryptedFile.read(tablets, key, it) }.toString(Charsets.UTF_8).lines()
        lines.map { line -> line.split(' ', limit = 3).let { (id, secret, name) -> PairedDevice(id, name, secret.unhex()) } }
    }.getOrDefault(emptyList()) // unreadable: the tablet asks again

    @Synchronized fun remember(tablet: PairedDevice) {
        val key = key() ?: return
        directory.mkdirs()
        val all = (tablets().filter { it.id != tablet.id } + tablet).takeLast(16)
        EncryptedFile.write(tablets, key, all.joinToString("\n") { "${it.id} ${it.secret.hex()} ${it.name}" }.byteInputStream())
    }

    /** Keeps [source] in place of what was kept. False where the system has no place for a key. */
    @Synchronized fun keep(source: File, name: String): Boolean {
        prepare()
        val key = key() ?: return false
        // The name goes inside too: it can say as much as a note.
        val title = name.toByteArray()
        val head = ByteBuffer.allocate(4 + title.size).putInt(title.size).put(title).array()
        source.inputStream().use { EncryptedFile.write(file, key, SequenceInputStream(ByteArrayInputStream(head), it)) }
        synced.deleteRecursively()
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

    /** Removes the notes, the pairings and their key from this computer. */
    @Synchronized fun remove() {
        if (tablets.exists() && !tablets.delete()) throw IOException("The pairings could not be deleted")
        if (file.exists() && !file.delete() || !synced.deleteRecursively()) throw IOException("The kept notes could not be deleted")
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
