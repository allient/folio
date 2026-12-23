package com.allient.folio

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Fonts the user adds for typed and converted text, copied into `files/media/user-fonts` as `<name>__<hash>.ttf` and used
 * through [InkText.fontFiles], so drawing, export and backups treat them like any document font.
 *
 * A font file is untrusted input for the system's font engine. Only plain TrueType and OpenType files up to [MAX_BYTES]
 * whose table directory stays inside the file are accepted, and Android has to load them before they are kept. That
 * rejects wrong, damaged and truncated files; it cannot rule out a flaw in the system's engine, which system updates fix.
 *
 * Google Fonts and most font sites hand out a ZIP, so one is accepted as it is: each family inside gives one font, its
 * regular style. Entries are read one at a time under the same limits and their paths are never used.
 */
internal class UserFonts(private val directory: File) {
    constructor(context: Context) : this(File(context.filesDir, "media/user-fonts"))

    sealed interface Result {
        data class Added(val file: File) : Result
        data object NotAFont : Result
        /** A ZIP without a usable font in it. */
        data object NoFontInZip : Result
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

    /**
     * Fetches [family] from Google Fonts and keeps it; null when it has no font of that name. Google's names are
     * case-sensitive, so a name typed in small letters is tried again with capitals.
     */
    fun addFromGoogle(context: Context, family: String): Result? {
        val capitals = family.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
        for (name in listOf(family, capitals).distinct()) when (val answer = GoogleFonts.fetch(context, name)) {
            is GoogleFonts.Answer.Found -> return try {
                context.contentResolver.openInputStream(answer.uri)?.use { addFont(name, it) } ?: Result.Failed
            } catch (error: Exception) {
                AppAnalytics.recordError(error, "google_font")
                Result.Failed
            }
            GoogleFonts.Answer.Unavailable -> return Result.Failed
            GoogleFonts.Answer.Unknown -> Unit
        }
        return null
    }

    /** A font file, or a ZIP holding fonts; the first four bytes tell which, never the name. */
    fun add(displayName: String, source: InputStream): Result {
        val input = PushbackInputStream(source, 4)
        val head = ByteArray(4)
        var read = 0
        while (read < 4) { val count = input.read(head, read, 4 - read); if (count < 0) break; read += count }
        input.unread(head, 0, read)
        return if (read == 4 && ByteBuffer.wrap(head).getInt() == ZIP_MAGIC) addZip(input) else addFont(displayName, input)
    }

    private fun addZip(source: InputStream): Result {
        val archive = File(directory, "${UUID.randomUUID()}.part")
        return try {
            directory.mkdirs()
            var size = 0L
            archive.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    size += read
                    if (size > MAX_ZIP_BYTES) return Result.TooLarge
                    out.write(buffer, 0, read)
                }
            }
            ZipFile(archive).use { zip ->
                val families = zip.entries().asSequence().take(MAX_ZIP_ENTRIES)
                    .filter { !it.isDirectory && !it.name.startsWith("__MACOSX") && it.name.substringAfterLast('.').lowercase() in setOf("ttf", "otf") }
                    .groupBy { familyKey(it.name.substringAfterLast('/')) }
                val results = families.values.take(MAX_ZIP_FAMILIES).map { entries ->
                    val regular = entries.minWith(compareBy({ styleRank(it.name.substringAfterLast('/')) }, { it.name.substringAfterLast('/').length }))
                    zip.getInputStream(regular).use { addFont(familyName(regular.name.substringAfterLast('/')), it) }
                }
                results.firstOrNull { it is Result.Added } ?: results.firstOrNull { it == Result.TooLarge } ?: Result.NoFontInZip
            }
        } catch (error: ZipException) {
            Result.NoFontInZip
        } catch (error: Exception) {
            AppAnalytics.recordError(error, "user_font_zip")
            Result.Failed
        } finally {
            archive.delete()
        }
    }

    /** Google names a family's widths and sizes "Roboto_Condensed-Regular.ttf": they count as Roboto. */
    private fun familyKey(file: String) = familyName(file).let { if ('-' in file) it.substringBefore('_') else it }

    /** "PlayfairDisplay-Regular.ttf" and "Caveat-VariableFont_wght.ttf" are named by what comes before the style. */
    private fun familyName(file: String) = file.substringBeforeLast('.').substringBefore('-').replace(Regex("_\\d+pt.*"), "")
        .replace(Regex("(?<=\\p{Ll})(?=\\p{Lu})"), " ")

    /** Regular first, then the variable font (which opens at its regular weight), then anything upright. */
    private fun styleRank(file: String): Int = when {
        file.contains("Italic", ignoreCase = true) -> 3
        file.contains("-Regular", ignoreCase = true) -> 0
        file.contains("VariableFont", ignoreCase = true) || '-' !in file -> 1
        else -> 2
    }

    private fun addFont(displayName: String, source: InputStream): Result {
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
        const val MAX_ZIP_BYTES = 100L * 1024 * 1024
        private const val MAX_ZIP_ENTRIES = 2000
        private const val MAX_ZIP_FAMILIES = 20
        private const val ZIP_MAGIC = 0x504B0304
    }
}
