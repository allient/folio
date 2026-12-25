package com.allient.folio.desktop

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * Keeps two Folios from using the same kept notes: Windows starts the app again for every double-clicked file. The first holds
 * a lock in [data], which the system gives back however it ends; another one leaves its file for the first and ends.
 */
internal class OneFolio(private val data: File) {
    private val asked = File(data, "asked")
    private var lock: FileLock? = null

    /** True when no other Folio is open. Also where the system has no locks: better two than none. */
    fun first(): Boolean {
        val channel = try { data.mkdirs(); FileChannel.open(File(data, "open.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE) } catch (_: IOException) { return true }
        lock = try { channel.tryLock() ?: return false.also { channel.close() } } catch (_: OverlappingFileLockException) { channel.close(); return false } catch (_: IOException) { channel.close(); return true }
        // Left by a run that ended before it heard them. A fresh one stays: it was asked while that run was closing, or just now.
        runCatching { asked.listFiles { file -> file.lastModified() < System.currentTimeMillis() - FRESH_MS }?.forEach { it.delete() } }
        return true
    }

    /** Asks the open Folio to show itself, with [file] when there is one. Nothing more can be done when that fails. */
    fun ask(file: File?) { try { write(file) } catch (_: IOException) { } }

    private fun write(file: File?) {
        asked.mkdirs()
        val part = File(asked, "${UUID.randomUUID()}.part")
        part.writeText(file?.absolutePath.orEmpty())
        Files.move(part.toPath(), File(asked, "${part.nameWithoutExtension}.ask").toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    /** What others asked for since the last time: null for nothing, else the last file, if any. */
    fun heard(): Asked? {
        val all = asked.listFiles { file -> file.name.endsWith(".ask") }?.sortedBy { it.lastModified() }.orEmpty()
        val files = all.mapNotNull { file -> runCatching { file.readText() }.getOrNull().also { file.delete() } }
        return if (all.isEmpty()) null else Asked(files.lastOrNull { it.isNotEmpty() }?.let(::File))
    }
    class Asked(val file: File?)

    fun close() { lock?.run { release(); acquiredBy().close() }; lock = null }

    private companion object { const val FRESH_MS = 30_000L }
}
