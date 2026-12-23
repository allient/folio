package com.allient.folio

import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.openZip
import okio.use

private const val MAX_FONT_BYTES = 20L * 1024 * 1024
private const val MAX_ZIP_BYTES = 100L * 1024 * 1024

/** A font copied out of a ZIP to [path], and the name of its family. */
class UnpackedFont(val name: String, val path: String)

/**
 * The regular style of each family in the ZIP at [path], copied into [folder] under names of our own: entry paths are
 * never used. Entries are read under a limit, so one that says less than it holds stops there. Empty without any font.
 */
fun unpackFonts(path: String, folder: String): List<UnpackedFont> = try {
    val system = FileSystem.SYSTEM
    if ((system.metadata(path.toPath()).size ?: Long.MAX_VALUE) > MAX_ZIP_BYTES) emptyList() else {
        val zip = system.openZip(path.toPath())
        system.createDirectories(folder.toPath())
        zip.listRecursively("/".toPath()).take(2000).toList()
            .filter { "__MACOSX" !in it.toString() && it.name.substringAfterLast('.').lowercase() in setOf("ttf", "otf") }
            .groupBy { FontFiles.familyKey(it.name) }.values.take(20).mapNotNull { files ->
                val regular = files.minWith(compareBy(FontFiles.regularFirst) { it.name })
                val target = "$folder/${newId()}.ttf"
                val bytes = Buffer()
                zip.source(regular).buffer().use { source -> while (bytes.size <= MAX_FONT_BYTES && source.read(bytes, 64 * 1024) >= 0) Unit }
                if (bytes.size > MAX_FONT_BYTES) null else {
                    system.sink(target.toPath()).buffer().use { it.writeAll(bytes) }
                    UnpackedFont(FontFiles.familyName(regular.name), target)
                }
            }
    }
} catch (_: IOException) {
    emptyList()
} catch (_: IllegalArgumentException) {
    emptyList()
}
