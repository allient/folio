package com.allient.folio

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/** One article: [parts] are a type letter of StarDict and its text (`m` plain, `h` HTML, `t` how it sounds…). */
internal class WordArticle(val dictionary: String, val word: String, val parts: List<Pair<Char, String>>)

/**
 * The dictionaries the person added, all on the device. They come as StarDict files, which are untrusted: only the bytes of
 * the three files are used, never a name or path of an archive, and everything has a limit.
 */
internal class StarDictionaries(private val context: Context) {
    class Dictionary(val folder: File, val name: String, val sequence: String)
    class NotADictionary : Exception()

    private val root = File(context.filesDir, "dictionaries")

    fun all(): List<Dictionary> = root.listFiles().orEmpty().filter { File(it, INFO).isFile }.mapNotNull { folder ->
        runCatching { File(folder, INFO).readLines().let { Dictionary(folder, it[0], it.getOrElse(1) { "" }) } }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun remove(dictionary: Dictionary) { File(dictionary.folder, INFO).delete(); dictionary.folder.deleteRecursively() }

    fun find(word: String): List<WordArticle> = all().flatMap { dictionary -> runCatching { find(dictionary, word) }.getOrDefault(emptyList()) }

    private fun find(dictionary: Dictionary, word: String): List<WordArticle> =
        SQLiteDatabase.openDatabase(File(dictionary.folder, WORDS).path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { }.use { words ->
            RandomAccessFile(File(dictionary.folder, TEXT), "r").use { text ->
                dictionaryForms(word).firstNotNullOfOrNull { form ->
                    words.rawQuery("SELECT word, start, size FROM words WHERE key = ? ORDER BY word = ? DESC, id LIMIT 8", arrayOf(form, word.trim())).use { row ->
                        buildList {
                            while (row.moveToNext()) {
                                val start = row.getLong(1); val size = row.getInt(2)
                                if (start < 0 || size !in 1..LONGEST_ARTICLE || start + size > text.length()) continue
                                val bytes = ByteArray(size); text.seek(start); text.readFully(bytes)
                                starDictFields(bytes, dictionary.sequence).takeIf { it.isNotEmpty() }?.let { add(WordArticle(dictionary.name, row.getString(0), it)) }
                            }
                        }.ifEmpty { null }
                    }
                }.orEmpty()
            }
        }

    /** Adds what [files] hold: a ZIP, or the loose files. Says how many dictionaries came; [checkActive] throws when it is called off. */
    fun add(files: List<Uri>, checkActive: () -> Unit): Int {
        root.mkdirs(); root.listFiles().orEmpty().filter { it.name.startsWith(COMING) }.forEach { it.deleteRecursively() }
        val coming = File(root, COMING + UUID.randomUUID()).apply { mkdirs() }
        try {
            // Every file is given a name of ours; its own only says what it is and which files belong together.
            val found = mutableMapOf<String, MutableMap<String, File>>()
            fun take(name: String, input: InputStream) {
                val file = name.substringAfterLast('/').lowercase()
                val kind = KINDS.firstOrNull { file.endsWith(it.first) } ?: return
                val set = found.getOrPut(file.removeSuffix(kind.first)) { mutableMapOf() }
                if (found.size > 20 || kind.second in set) return
                val target = File(coming, "${UUID.randomUUID()}")
                val plain = if (kind.first.endsWith("z")) GZIPInputStream(input, 1 shl 16) else input
                target.outputStream().use { copy(plain, it, LIMITS.getValue(kind.second), checkActive) }
                set[kind.second] = target
            }
            files.take(20).forEach { uri ->
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment.orEmpty()
                val input = BufferedInputStream(context.contentResolver.openInputStream(uri) ?: throw NotADictionary(), 1 shl 16)
                input.use {
                    it.mark(4); val zip = it.read() == 'P'.code && it.read() == 'K'.code; it.reset()
                    if (zip) ZipInputStream(it).let { archive -> while (true) { val entry = archive.nextEntry ?: break; if (!entry.isDirectory) take(entry.name, archive) } }
                    else take(name, it)
                }
            }
            val whole = found.values.filter { "ifo" in it && "idx" in it && "dict" in it }
            if (whole.isEmpty()) throw NotADictionary()
            val ready = whole.map { set -> build(File(coming, "${UUID.randomUUID()}").apply { mkdirs() }, set, checkActive) }
            ready.forEach { if (!it.renameTo(File(root, it.name))) throw java.io.IOException("Could not keep the dictionary") }
            return ready.size
        } finally { coming.deleteRecursively() }
    }

    private fun build(folder: File, set: Map<String, File>, checkActive: () -> Unit): File {
        val lines = set.getValue("ifo").readText().lines()
        if (!lines.first().trim('\uFEFF').startsWith("StarDict's dict ifo file")) throw NotADictionary()
        val info = lines.drop(1).filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val wide = info["idxoffsetbits"] == "64"
        SQLiteDatabase.openOrCreateDatabase(File(folder, WORDS), null).use { db ->
            db.execSQL("CREATE TABLE words (id INTEGER PRIMARY KEY, word TEXT NOT NULL, key TEXT NOT NULL, start INTEGER NOT NULL, size INTEGER NOT NULL)")
            db.beginTransaction()
            try {
                var count = 0L
                val insert = db.compileStatement("INSERT INTO words (id, word, key, start, size) VALUES (?, ?, ?, ?, ?)")
                each(set.getValue("idx"), checkActive) { word, input ->
                    val start = if (wide) input.readLong() else input.readInt().toLong() and 0xFFFFFFFFL
                    insert.bindLong(1, count++); insert.bindString(2, word); insert.bindString(3, word.lowercase()); insert.bindLong(4, start); insert.bindLong(5, input.readInt().toLong()); insert.executeInsert()
                }
                if (count == 0L) throw NotADictionary()
                val also = db.compileStatement("INSERT INTO words (word, key, start, size) SELECT ?, ?, start, size FROM words WHERE id = ?")
                set["syn"]?.let { each(it, checkActive) { word, input -> also.bindString(1, word); also.bindString(2, word.lowercase()); also.bindLong(3, input.readInt().toLong()); also.executeInsert() } }
                db.execSQL("CREATE INDEX by_key ON words (key)")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        if (!set.getValue("dict").renameTo(File(folder, TEXT))) throw java.io.IOException("Could not keep the dictionary")
        // Written last: a folder without it is no dictionary.
        val name = info["bookname"].orEmpty().filterNot { it.isISOControl() }.take(80).ifBlank { "StarDict" }
        File(folder, INFO).writeText(name + "\n" + info["sametypesequence"].orEmpty().filter(Char::isLetter).take(16))
        return folder
    }

    /** Each word of an index, which ends with a zero byte; [rest] reads what follows it. */
    private fun each(file: File, checkActive: () -> Unit, rest: (String, DataInputStream) -> Unit) = DataInputStream(BufferedInputStream(file.inputStream(), 1 shl 16)).use { input ->
        val word = ByteArray(LONGEST_WORD); var count = 0
        while (true) {
            var length = 0
            while (true) {
                val byte = input.read()
                if (byte < 0) { if (length == 0) return@use else throw NotADictionary() }
                if (byte == 0) break
                if (length == LONGEST_WORD) throw NotADictionary()
                word[length++] = byte.toByte()
            }
            if (++count > MOST_WORDS) throw NotADictionary()
            if (count % 5_000 == 0) checkActive()
            try { rest(String(word, 0, length, Charsets.UTF_8), input) } catch (_: EOFException) { throw NotADictionary() }
        }
    }

    private fun copy(input: InputStream, output: OutputStream, limit: Long, checkActive: () -> Unit) {
        val buffer = ByteArray(1 shl 16); var total = 0L
        while (true) {
            val read = input.read(buffer); if (read < 0) break
            total += read; if (total > limit) throw NotADictionary()
            checkActive(); output.write(buffer, 0, read)
        }
    }

    private companion object {
        const val INFO = "about.txt"; const val WORDS = "words.db"; const val TEXT = "articles"; const val COMING = "coming-"
        const val LONGEST_WORD = 1024; const val LONGEST_ARTICLE = 1_000_000; const val MOST_WORDS = 5_000_000
        val KINDS = listOf(".ifo" to "ifo", ".idx" to "idx", ".idx.gz" to "idx", ".dict" to "dict", ".dict.dz" to "dict", ".syn" to "syn")
        val LIMITS = mapOf("ifo" to 64_000L, "idx" to 200_000_000L, "dict" to 800_000_000L, "syn" to 200_000_000L)
    }
}
