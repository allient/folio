package com.allient.folio

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * Fonts the user adds for typed and converted text, copied into `files/media/user-fonts` as `<name>__<hash>.ttf` and used
 * through [InkText.fontFiles], so drawing, export and backups treat them like any document font.
 *
 * A font file is untrusted input for the system's font engine. Only plain TrueType and OpenType files up to [MAX_BYTES]
 * whose table directory stays inside the file are accepted, and Android has to load them before they are kept. That
 * rejects wrong, damaged and truncated files; it cannot rule out a flaw in the system's engine, which system updates fix.
 */
internal class UserFonts(private val directory: File) {
    constructor(context: Context) : this(File(context.filesDir, "media/user-fonts"))

    sealed interface Result {
        data class Added(val file: File) : Result
        data object NotAFont : Result
        data object TooLarge : Result
        data object Failed : Result
    }

    /** The fonts on offer, by name. Removed ones are not listed but keep their file. */
    fun list(): List<File> = directory.listFiles().orEmpty()
        .filter { it.isFile && it.extension == "ttf" && !hiddenMark(it).exists() }
        .sortedBy { label(it).lowercase() }

    fun label(file: File): String = file.nameWithoutExtension.substringBeforeLast("__")

    /** Takes the font off the list. The file stays, so notes written with it keep their look. */
    fun remove(file: File) { if (file.parentFile == directory) hiddenMark(file).createNewFile() }

    /** Copies the picked document in; [Result.Failed] when it cannot be read. */
    fun add(context: Context, uri: Uri): Result = try {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        context.contentResolver.openInputStream(uri)?.use { add(name.orEmpty(), it) } ?: Result.Failed
    } catch (error: Exception) {
        AppAnalytics.recordError(error, "user_font")
        Result.Failed
    }

    fun add(displayName: String, source: InputStream): Result {
        val partial = File(directory, "${UUID.randomUUID()}.part")
        return try {
            directory.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0
            partial.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    size += read
                    if (size > MAX_BYTES) return Result.TooLarge
                    digest.update(buffer, 0, read); out.write(buffer, 0, read)
                }
            }
            if (!looksLikeFont(partial) || !loads(partial)) return Result.NotAFont
            val hash = digest.digest().take(8).joinToString("") { "%02x".format(it) }
            val existing = directory.listFiles().orEmpty().firstOrNull { it.name.endsWith("__$hash.ttf") }
            val target = existing ?: File(directory, "${safeName(displayName)}__$hash.ttf")
            if (existing == null && !partial.renameTo(target)) return Result.Failed
            hiddenMark(target).delete()
            Result.Added(target)
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "user_font")
            Result.Failed
        } finally {
            partial.delete()
        }
    }

    private fun hiddenMark(font: File) = File(directory, "${font.name}.hidden")

    /** Never the name as given: letters, digits, spaces and dashes only, so it cannot leave the folder. */
    private fun safeName(displayName: String): String = displayName.substringAfterLast('/').substringBeforeLast('.')
        .replace(Regex("[^\\p{L}\\p{M}\\p{N} -]+"), " ").replace(Regex(" +"), " ").trim().take(40).trim().ifEmpty { "Font" }

    /** A TrueType or OpenType header whose tables all lie inside the file; web fonts and collections are refused. */
    private fun looksLikeFont(file: File): Boolean {
        val data = ByteBuffer.wrap(file.readBytes())
        if (data.capacity() < 12) return false
        val version = data.getInt(0)
        if (version != 0x00010000 && version != tag("OTTO") && version != tag("true")) return false
        val tables = data.getShort(4).toInt() and 0xFFFF
        if (tables !in 1..200 || 12 + tables * 16 > data.capacity()) return false
        val found = HashSet<Int>()
        repeat(tables) { index ->
            val record = 12 + index * 16
            val offset = data.getInt(record + 8).toLong() and 0xFFFFFFFFL
            val length = data.getInt(record + 12).toLong() and 0xFFFFFFFFL
            if (offset + length > data.capacity()) return false
            found += data.getInt(record)
        }
        return listOf("cmap", "head", "hhea", "hmtx", "maxp").all { tag(it) in found }
    }

    private fun tag(name: String) = name.fold(0) { value, char -> (value shl 8) or char.code }

    private fun loads(file: File): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Typeface.Builder(file).build() != null
        else Typeface.createFromFile(file) != Typeface.DEFAULT
    }.getOrDefault(false)

    companion object {
        const val MAX_BYTES = 20 * 1024 * 1024
    }
}
