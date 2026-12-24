package com.allient.folio.desktop

import org.junit.Assume.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import kotlin.io.path.createTempDirectory
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

internal class MemoryVault : KeyVault {
    var key: ByteArray? = null
    var refuses = false
    /** Holds the key back, as the system does while it asks the person. */
    var asking: java.util.concurrent.CountDownLatch? = null
    override fun load(): ByteArray? { asking?.await(); if (refuses) throw IOException("refused"); return key }
    override fun save(key: ByteArray) { if (refuses) throw IOException("refused"); this.key = key }
    override fun delete() { key = null }
}

class KeptLibraryTest {
    @Test fun theSystemIsAskedForTheKeyOnceWhileFolioRuns() {
        var asked = 0; val inner = MemoryVault()
        val vault = ReadOnceVault(object : KeyVault by inner { override fun load(): ByteArray? { asked++; return inner.load() } })
        inner.key = byteArrayOf(1, 2)
        vault.load()!!.fill(0)
        repeat(3) { assertContentEquals(byteArrayOf(1, 2), vault.load()) }
        assertEquals(1, asked)
        vault.save(byteArrayOf(3)); assertContentEquals(byteArrayOf(3), vault.load()); assertContentEquals(byteArrayOf(3), inner.key); assertEquals(1, asked)
        vault.delete(); assertEquals(null, vault.load()); assertEquals(null, inner.key)
        inner.refuses = true; assertFailsWith<IOException> { vault.load() }
    }

    private val directory = createTempDirectory("folio-kept-test").toFile()
    private val key = ByteArray(32).also(SecureRandom()::nextBytes)
    private val file = File(directory, "a.enc")
    @AfterTest fun clean() { directory.deleteRecursively() }

    private fun read(key: ByteArray = this.key) = ByteArrayOutputStream().also { EncryptedFile.read(file, key, it) }.toByteArray()

    @Test fun everySizeComesBackAsItWas() {
        val piece = 64 * 1024
        for (size in listOf(0, 1, piece - 1, piece, piece + 1, piece * 2, piece * 3 + 7)) {
            val bytes = Random(size).nextBytes(size)
            EncryptedFile.write(file, key, bytes.inputStream())
            assertContentEquals(bytes, read(), "$size bytes")
        }
        assertEquals(listOf("a.enc"), directory.list()!!.toList())
    }

    @Test fun anotherKeyAndEveryKindOfChangeAreRefused() {
        val piece = 64 * 1024 + 16; val head = 16
        EncryptedFile.write(file, key, Random(1).nextBytes(64 * 1024 * 3).inputStream())
        val good = file.readBytes()
        assertFailsWith<IOException> { read(ByteArray(32)) }
        fun refused(what: String, bytes: ByteArray) { file.writeBytes(bytes); assertFailsWith<IOException>(what) { read() } }
        for (at in listOf(0, 10, head, head + piece + 5, good.size - 1)) refused("byte $at", good.copyOf().also { it[at] = (it[at] + 1).toByte() })
        refused("the last piece missing", good.copyOf(head + piece * 2))
        refused("cut inside a piece", good.copyOf(good.size - 9))
        refused("only the head", good.copyOf(head))
        refused("swapped", good.copyOfRange(0, head) + good.copyOfRange(head + piece, head + piece * 2) + good.copyOfRange(head, head + piece) + good.copyOfRange(head + piece * 2, good.size))
        refused("something after the end", good + ByteArray(40))
    }

    @Test fun theKeptFileSaysNothingOfTheNotesOrTheirName() {
        val vault = MemoryVault(); val kept = KeptLibrary(directory, vault)
        val source = File(directory, "Diagnosis.folio").apply { writeText("PK secret words ".repeat(9000)) }
        kept.keep(source, "Diagnosis")
        val stored = File(directory, "library.enc").readText(Charsets.ISO_8859_1)
        assertFalse("secret" in stored || "Diagnosis" in stored)
        val back = File(directory, "back")
        assertEquals("Diagnosis", kept.restore(back)); assertEquals(source.readText(), back.readText())
        // Kept twice: same key, nothing in common.
        kept.keep(source, "Diagnosis")
        assertFalse(File(directory, "library.enc").readText(Charsets.ISO_8859_1).substring(16, 80) == stored.substring(16, 80))
        // Without the key nobody opens it, from the next start on.
        vault.delete()
        assertFailsWith<IOException> { KeptLibrary(directory, vault).restore(back) }
    }

    @Test fun theMacKeychainKeepsAKey() {
        assumeTrue(System.getProperty("os.name").startsWith("Mac"))
        val vault = MacKeychain("com.allient.folio.desktop.test-${ProcessHandle.current().pid()}")
        try {
            assertNull(vault.load())
            vault.save(key); assertContentEquals(key, vault.load())
            val other = key.reversedArray(); vault.save(other); assertContentEquals(other, vault.load())
        } finally { vault.delete() }
        assertNull(vault.load())
    }
}
