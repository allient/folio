package com.allient.folio

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.text.StaticLayout
import android.text.TextPaint
import com.github.luben.zstd.ZstdInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONObject

/**
 * An Anki deck (.apkg, or a whole collection, .colpkg) as a notebook of flashcards: questions on the page, each answer
 * under a study cover that keeps the card's schedule. The file comes from anywhere, so it is untrusted: sizes are
 * bounded, names in it are only looked up and never used as paths, and its database is a copy in the cache, opened with
 * an error handler that touches nothing. Sounds are left out. Call [read] on a worker thread.
 */
internal class AnkiImport(private val context: Context) {
    class Deck(val pages: List<NotebookPage>, val cards: Int)

    private class Card(val question: AnkiSide, val answer: AnkiSide, val deck: String, val review: String, val suspended: Boolean)

    fun read(apkg: File, today: Int = studyToday()): Deck {
        val database = File(context.cacheDir, "anki-${UUID.randomUUID()}.db")
        val written = ArrayList<File>()
        try {
            val zip = try { ZipFile(apkg) } catch (error: java.io.IOException) { throw notAnki(error) }
            zip.use {
                // Every new export also holds a dummy collection.anki2 that only says "update Anki", so the newest one wins.
                val entry = listOf("collection.anki21b", "collection.anki21", "collection.anki2").firstNotNullOfOrNull(zip::getEntry) ?: throw notAnki()
                val packed = entry.name.endsWith("b")
                zip.getInputStream(entry).use { unpack(it, packed, database, MAX_DATABASE) { block, count -> patch(block, count) } }
                val cards = try { cards(database, today) } catch (error: android.database.SQLException) { throw damaged(error) } catch (error: org.json.JSONException) { throw damaged(error) }
                requireUser(cards.isNotEmpty(), R.string.error_anki_empty) { "The deck has no cards with a question." }
                val media = media(zip, packed)
                return Deck(AnkiPages(pictures(zip, packed, media, cards.flatMap { it.question.pictures + it.answer.pictures }.distinct(), written))
                    .layOut(cards.map { AnkiPages.Card(it.question, it.answer, it.deck, it.review, covered = !it.suspended) }), cards.size)
            }
        } catch (error: Throwable) {
            written.forEach(File::delete)
            if (error is IllegalArgumentException && error !is UserMessage) throw damaged(error)
            throw error
        } finally { SQLiteDatabase.deleteDatabase(database) }
    }

    private fun notAnki(cause: Throwable? = null) = UserInputException(R.string.error_anki_not_anki, "This file is not an Anki deck.", cause = cause)
    private fun damaged(cause: Throwable) = UserInputException(R.string.error_anki_damaged, "The Anki deck could not be read.", cause = cause)

    // ---- The archive

    private fun unpack(source: InputStream, zstd: Boolean, target: File, limit: Long, change: ((ByteArray, Int) -> Unit)? = null) {
        val input = if (zstd) ZstdInputStream(source) else source
        target.outputStream().use { output ->
            // Blocks of a whole number of pages keep the text to patch away from most joins; the last bytes are carried over.
            val block = ByteArray(1 shl 20); var kept = 0; var total = 0L
            while (true) {
                val count = input.read(block, kept, block.size - kept)
                if (count > 0) { total += count; requireUser(total <= limit, R.string.error_file_too_large) { "Too large." } }
                val have = kept + maxOf(count, 0)
                if (count >= 0 && have < block.size) { kept = have; continue }
                change?.invoke(block, have)
                val carry = if (count < 0 || change == null) 0 else PATCH.size - 1
                output.write(block, 0, have - carry)
                block.copyInto(block, 0, have - carry, have); kept = carry
                if (count < 0) return
            }
        }
    }

    private var firstBlock = true
    /**
     * Newer collections sort some names with a collation only Anki has, and SQLite then refuses the whole table. The same
     * number of letters says NOCASE instead (names are never looked up by order here), and the header leaves WAL mode.
     */
    private fun patch(block: ByteArray, count: Int) {
        if (firstBlock) { firstBlock = false; if (count > 19 && block[18].toInt() == 2) { block[18] = 1; block[19] = 1 } }
        var i = 0
        while (i <= count - PATCH.size) {
            if (block[i] == PATCH[0] && PATCH.indices.all { block[i + it] == PATCH[it] }) { PLAIN.copyInto(block, i); i += PATCH.size } else i++
        }
    }

    private fun small(zip: ZipFile, name: String, zstd: Boolean): ByteArray? = zip.getEntry(name)?.let { entry ->
        zip.getInputStream(entry).use { raw ->
            val input = if (zstd) ZstdInputStream(raw) else raw
            val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(65536)
            while (true) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n); requireUser(out.size() <= MAX_MEDIA_LIST, R.string.error_file_too_large) { "Too large." } }
            out.toByteArray()
        }
    }

    /** File name to the entry that holds it. */
    private fun media(zip: ZipFile, latest: Boolean): Map<String, String> {
        val bytes = small(zip, "media", latest) ?: return emptyMap()
        val names = HashMap<String, String>()
        if (latest) {
            var index = 0
            ProtoFields(bytes).read(part = { field, entry -> if (field == 1) { val at = index++; ProtoFields(entry).read(part = { f, name -> if (f == 1) names[name.decodeToString()] = at.toString() }) } })
        } else runCatching { JSONObject(bytes.decodeToString()) }.getOrNull()?.let { map -> map.keys().forEach { names[map.optString(it)] = it } }
        return names
    }

    /** Copies the pictures the cards use into the app; one that is missing, not a picture or too large is left out. */
    private fun pictures(zip: ZipFile, zstd: Boolean, media: Map<String, String>, wanted: List<String>, written: MutableList<File>): Map<String, AnkiPages.Picture> {
        val folder = File(context.filesDir, "media").apply { mkdirs() }
        val found = HashMap<String, AnkiPages.Picture>(); var total = 0L
        for (name in wanted) {
            val entry = (media[name] ?: media[Uri.decode(name)])?.let(zip::getEntry) ?: continue
            if (total > MAX_PICTURES) break
            val file = File(folder, "${UUID.randomUUID()}_anki"); written += file
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val ok = runCatching { zip.getInputStream(entry).use { unpack(it, zstd, file, MAX_PICTURE) } }.onFailure { if (it is OutOfMemoryError) throw it }.isSuccess
            if (ok) BitmapFactory.decodeFile(file.path, bounds)
            if (!ok || bounds.outWidth <= 0 || bounds.outHeight <= 0) { file.delete(); written -= file; continue }
            total += file.length()
            found[name] = AnkiPages.Picture(file.absolutePath, bounds.outWidth, bounds.outHeight)
        }
        return found
    }

    // ---- The collection

    private fun cards(file: File, today: Int): List<Card> {
        // Android's own handler deletes a database it finds damaged; this one leaves it to the caller.
        val database = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { }
        database.use { db ->
            fun <T> all(sql: String, row: (android.database.Cursor) -> T): List<T> = db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }
            val count = db.rawQuery("SELECT count(*) FROM cards", null).use { it.moveToFirst(); it.getInt(0) }
            requireUser(count <= MAX_CARDS, R.string.error_anki_too_many, count, MAX_CARDS) { "Too many cards: $count" }
            val newer = all("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'notetypes'") { 1 }.isNotEmpty()
            val models = HashMap<Long, AnkiModel>(); val decks = HashMap<Long, String>()
            if (newer) {
                val fields = all("SELECT ntid, name FROM fields ORDER BY ntid, ord") { it.getLong(0) to it.getString(1) }.groupBy({ it.first }, { it.second })
                val templates = all("SELECT ntid, config FROM templates ORDER BY ntid, ord") { it.getLong(0) to formats(it.getBlob(1)) }.groupBy({ it.first }, { it.second })
                all("SELECT id, config FROM notetypes") { row ->
                    var cloze = false
                    ProtoFields(row.getBlob(1)).read(number = { f, v -> if (f == 1) cloze = v == 1L })
                    models[row.getLong(0)] = AnkiModel(fields[row.getLong(0)].orEmpty(), templates[row.getLong(0)].orEmpty(), cloze)
                }
                all("SELECT id, name FROM decks") { decks[it.getLong(0)] = it.getString(1).replace(AnkiCards.SEPARATOR.toString(), " / ") }
            } else {
                val types = JSONObject(long(db, "models"))
                types.keys().forEach { id ->
                    val type = types.getJSONObject(id); val names = type.getJSONArray("flds"); val templates = type.getJSONArray("tmpls")
                    models[id.toLongOrNull() ?: return@forEach] = AnkiModel((0 until names.length()).map { names.getJSONObject(it).getString("name") },
                        (0 until templates.length()).map { templates.getJSONObject(it).let { t -> t.getString("qfmt") to t.getString("afmt") } }, type.optInt("type") == 1)
                }
                val list = JSONObject(long(db, "decks"))
                list.keys().forEach { id -> decks[id.toLongOrNull() ?: return@forEach] = list.getJSONObject(id).optString("name").replace("::", " / ") }
            }
            val created = all("SELECT crt FROM col LIMIT 1") { it.getLong(0) }.firstOrNull() ?: 0L
            val start = java.time.Instant.ofEpochSecond(created).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay().toInt()
            return all("""SELECT n.mid, substr(n.flds, 1, $MAX_FIELDS), c.ord, c.type, c.queue, CASE WHEN c.odid != 0 THEN c.odue ELSE c.due END, c.ivl, c.factor, c.reps, c.lapses,
                CASE WHEN c.odid != 0 THEN c.odid ELSE c.did END AS home FROM cards c JOIN notes n ON n.id = c.nid ORDER BY home, c.id""") { row ->
                val sides = models[row.getLong(0)]?.let { AnkiCards.card(it, row.getString(1).split(AnkiCards.SEPARATOR), row.getInt(2)) }
                sides?.let { (question, answer) ->
                    val review = AnkiCards.review(row.getInt(3), row.getInt(4), row.getLong(5), row.getInt(6), row.getInt(7), row.getInt(8), row.getInt(9), start, today)
                    Card(question, answer, decks[row.getLong(10)].orEmpty(), review?.let(SpacedRepetition::encode).orEmpty(), row.getInt(4) == -1)
                }
            }.filterNotNull()
        }
    }

    private fun formats(config: ByteArray): Pair<String, String> {
        var question = ""; var answer = ""
        ProtoFields(config).read(part = { field, text -> if (field == 1) question = text.decodeToString() else if (field == 2) answer = text.decodeToString() })
        return question to answer
    }

    /** A column of `col` too long for one cursor row (note types carry their styles), read in parts. */
    private fun long(db: SQLiteDatabase, column: String): String = buildString {
        while (true) {
            val part = db.rawQuery("SELECT substr($column, ${length + 1}, 200000) FROM col LIMIT 1", null).use { if (it.moveToFirst()) it.getString(0).orEmpty() else "" }
            append(part)
            requireUser(length <= MAX_MEDIA_LIST, R.string.error_file_too_large) { "Too large." }
            if (part.length < 200_000) break
        }
    }

    companion object {
        const val MIME = "application/apkg"
        val extensions = setOf("apkg", "colpkg")
        const val MAX_CARDS = 5000
        private const val MAX_DATABASE = 512L * 1024 * 1024
        private const val MAX_MEDIA_LIST = 32 * 1024 * 1024
        private const val MAX_PICTURE = 20L * 1024 * 1024
        private const val MAX_PICTURES = 512L * 1024 * 1024
        private const val MAX_FIELDS = 100_000
        private val PATCH = "COLLATE unicase".toByteArray()
        private val PLAIN = "COLLATE nocase ".toByteArray()
    }
}

/**
 * Lays cards out on square pages, several to a page: the question in bold, the answer below it under a cover. A square page
 * has the same shape on every device, so a cover always lies exactly over its answer.
 */
internal class AnkiPages(private val pictures: Map<String, Picture>) {
    class Picture(val path: String, val width: Int, val height: Int)
    class Card(val question: AnkiSide, val answer: AnkiSide, val deck: String, val review: String, val covered: Boolean = true)

    private class Block(val lines: List<String>, val size: Float, val bold: Boolean, val width: Float, val lineHeight: Float, val ascent: Float, val pictures: List<Pair<Picture, Float>>) {
        val textHeight get() = lines.size * lineHeight
        val pictureHeight get() = pictures.maxOfOrNull { it.second } ?: 0f
        val height get() = textHeight + if (pictures.isEmpty()) 0f else pictureHeight + if (lines.isEmpty()) 0f else GAP
        val pictureWidth get() = pictures.sumOf { (picture, height) -> (height * picture.width / picture.height).toDouble() }.toFloat() + GAP * (pictures.size - 1).coerceAtLeast(0)
    }

    fun layOut(cards: List<Card>): List<NotebookPage> {
        val pages = ArrayList<NotebookPage>()
        val texts = ArrayList<InkText>(); val images = ArrayList<InkImage>(); val covers = ArrayList<InkBlock>()
        var y = TOP; var outline = ""; var deck: String? = null
        val named = cards.map { it.deck }.distinct().size > 1
        fun finish() {
            if (texts.isEmpty() && images.isEmpty()) return
            pages += NotebookPage(texts = texts.toList(), images = images.toList(), blocks = covers.toList(), outline = outline)
            texts.clear(); images.clear(); covers.clear(); outline = ""; y = TOP
        }
        fun put(block: Block): Float {
            if (block.lines.isNotEmpty()) texts += InkText(text = block.lines.joinToString("\n"), x = LEFT / SIDE, y = (y + block.ascent) / SIDE, size = block.size, bold = block.bold, lineSpacing = SPACING, boxWidth = WIDTH / SIDE)
            var x = LEFT; val top = y + block.textHeight + if (block.lines.isEmpty()) 0f else GAP
            block.pictures.forEach { (picture, height) ->
                val width = height * picture.width / picture.height
                images += InkImage(path = picture.path, x = x / SIDE, y = top / SIDE, width = width / SIDE, height = height / SIDE)
                x += width + GAP
            }
            return block.height
        }
        for (card in cards) {
            if (deck != null && card.deck != deck) finish()
            deck = card.deck
            val (question, answer) = fitted(card)
            val height = question.height + BETWEEN + answer.height
            if (y > TOP && y + height > BOTTOM) finish()
            if (named && pages.lastOrNull()?.outline != card.deck && outline.isEmpty() && pages.none { it.outline == card.deck }) outline = card.deck
            y += put(question) + BETWEEN
            val top = y
            y += put(answer)
            if (card.covered) covers += InkBlock(kind = InkBlock.Cover, x = (LEFT - PAD) / SIDE, y = (top - PAD) / SIDE,
                width = (maxOf(answer.width, answer.pictureWidth, 90f) + 2 * PAD).coerceAtMost(SIDE - LEFT) / SIDE, height = (answer.height.coerceAtLeast(30f) + 2 * PAD) / SIDE,
                fill = CoverFill, headerRow = false, headerColumn = false, borderColor = CoverFill, z = PageOrder.INK + 1f, review = card.review)
            y += CARDS
        }
        finish()
        return pages
    }

    /** The card at the normal size, or smaller until it fits a page of its own; past the smallest size the end is cut. */
    private fun fitted(card: Card): Pair<Block, Block> {
        var scale = 1f
        while (true) {
            val question = block(card.question, bold = true, scale); val answer = block(card.answer, bold = false, scale)
            if (question.height + BETWEEN + answer.height <= BOTTOM - TOP) return question to answer
            if (scale <= .5f) {
                val room = BOTTOM - TOP - BETWEEN
                return cut(question, room * .5f) to cut(answer, room - minOf(question.height, room * .5f))
            }
            scale -= .1f
        }
    }

    private fun cut(block: Block, height: Float): Block {
        if (block.height <= height) return block
        val lines = ((height - block.pictureHeight - GAP) / block.lineHeight).toInt().coerceAtLeast(1)
        return Block(block.lines.take(lines).mapIndexed { i, line -> if (i == lines - 1) "$line …" else line }, block.size, block.bold, block.width, block.lineHeight, block.ascent, block.pictures)
    }

    private fun block(side: AnkiSide, bold: Boolean, scale: Float): Block {
        val size = TEXT * scale
        val paint = TextPaint().apply { isAntiAlias = true; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL); textSize = size * SIDE / 600f }
        val layout = StaticLayout.Builder.obtain(side.text, 0, side.text.length, paint, WIDTH.toInt()).build()
        val lines = if (side.text.isEmpty()) emptyList() else (0 until layout.lineCount).map { side.text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trimEnd() }
        val shown = side.pictures.mapNotNull(pictures::get).take(4)
        // Pictures of one side stand beside each other, as large as the width and a third of the page allow, never enlarged much.
        val each = if (shown.isEmpty()) 0f else (WIDTH - GAP * (shown.size - 1)) / shown.sumOf { it.width.toDouble() / it.height }.toFloat()
        val height = minOf(each, PICTURE * scale, shown.maxOfOrNull { it.height * 2f } ?: 0f)
        return Block(lines, size, bold, lines.maxOfOrNull(paint::measureText) ?: 0f, paint.fontSpacing * SPACING, -paint.fontMetrics.ascent, shown.map { it to height })
    }

    companion object {
        const val ASPECT = 1f
        /** The page these numbers are measured on, in pixels. */
        private const val SIDE = 1200f
        private const val LEFT = 96f
        private const val WIDTH = 1008f
        private const val TOP = 72f
        private const val BOTTOM = 1140f
        private const val TEXT = 19f
        private const val SPACING = 1.2f
        private const val GAP = 18f
        private const val BETWEEN = 26f
        private const val PAD = 12f
        private const val CARDS = 62f
        private const val PICTURE = 400f
    }
}
