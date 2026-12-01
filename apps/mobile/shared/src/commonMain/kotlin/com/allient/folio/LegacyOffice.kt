package com.allient.folio

/**
 * Text of legacy Microsoft Office files (Word 97–2003 `.doc`, PowerPoint 97–2003 `.ppt`), read without any library:
 * both are OLE compound files ([CompoundFile]); Word keeps its text in a piece table, PowerPoint in text atoms inside
 * each slide. Only the text is read (formatting, images and charts are left out), so the result can be laid out as
 * typed-text pages like an EPUB.
 */
class LegacyOfficeException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason { NotOffice, Encrypted, Unsupported }
}

/** Paragraphs of the main text of a Word 97–2003 document. Field codes are dropped and their results kept. */
fun legacyWordParagraphs(bytes: ByteArray): List<String> {
    val file = CompoundFile(bytes)
    val word = file.stream("WordDocument") ?: notOffice("No WordDocument stream")
    if (word.u16(0) != 0xA5EC) notOffice("Not a Word binary document")
    if (word.u16(2) < 0x00C0) throw LegacyOfficeException(LegacyOfficeException.Reason.Unsupported, "Word 95 and older documents are not supported")
    val flags = word.u16(0x0A)
    if (flags and 0x0100 != 0) throw LegacyOfficeException(LegacyOfficeException.Reason.Encrypted, "The document is password protected")
    val table = file.stream(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: notOffice("No table stream")
    // FIB: fixed base (32 bytes), then three counted arrays: FibRgW, FibRgLw (ccpText is its 4th value), FibRgFcLcb (fcClx/lcbClx is pair 33).
    val longsAt = 32 + 2 + word.u16(32) * 2
    val longs = word.u16(longsAt)
    val ccpText = word.i32(longsAt + 2 + 3 * 4)
    val pairsAt = longsAt + 2 + longs * 4
    if (word.u16(pairsAt) <= 33) notOffice("FIB too short")
    val fcClx = word.i32(pairsAt + 2 + 33 * 8)
    val lcbClx = word.i32(pairsAt + 2 + 33 * 8 + 4)
    if (ccpText < 0 || fcClx < 0 || lcbClx <= 0 || fcClx.toLong() + lcbClx > table.size) notOffice("Bad piece table location")

    // Clx: any number of Prc (0x01, int16 size, grpprl) and then one Pcdt (0x02, int32 size, PlcPcd).
    var position = fcClx
    val end = fcClx + lcbClx
    while (position < end && table[position].toInt() == 0x01) position += 3 + table.i16(position + 1).coerceAtLeast(0)
    if (position >= end || table[position].toInt() != 0x02) notOffice("No piece table")
    val plcSize = table.i32(position + 1)
    val plc = position + 5
    if (plcSize < 4 || plc.toLong() + plcSize > end) notOffice("Bad piece table")
    val pieces = (plcSize - 4) / 12
    val text = StringBuilder()
    for (index in 0 until pieces) {
        val cpStart = table.i32(plc + index * 4)
        val cpEnd = minOf(table.i32(plc + (index + 1) * 4), ccpText)
        if (cpStart >= ccpText) break
        if (cpEnd <= cpStart || cpStart < 0) continue
        val count = cpEnd - cpStart
        val fcValue = table.i32(plc + (pieces + 1) * 4 + index * 8 + 2)
        val compressed = fcValue and 0x40000000 != 0
        val fc = fcValue and 0x3FFFFFFF
        if (compressed) {
            val start = fc / 2
            if (start.toLong() + count > word.size) notOffice("Piece outside the document")
            for (offset in 0 until count) text.append(cp1252(word[start + offset].toInt() and 0xFF))
        } else {
            if (fc.toLong() + count * 2L > word.size) notOffice("Piece outside the document")
            for (offset in 0 until count) text.append(word.u16(fc + offset * 2).toChar())
        }
    }
    return wordParagraphs(text)
}

/** Paragraphs of Word's raw text: `\r` ends a paragraph, fields keep only their result, control marks are dropped. */
internal fun wordParagraphs(raw: CharSequence): List<String> {
    val paragraphs = mutableListOf<String>()
    val current = StringBuilder()
    // One entry per open field: false while in its code (hidden), true once the separator starts its result.
    val fields = ArrayList<Boolean>()
    fun flush() { cleanParagraph(current)?.let(paragraphs::add); current.clear() }
    for (char in raw) {
        when (char) {
            '\u0013' -> { fields.add(false); continue }
            '\u0014' -> { if (fields.isNotEmpty()) fields[fields.lastIndex] = true; continue }
            '\u0015' -> { if (fields.isNotEmpty()) fields.removeAt(fields.lastIndex); continue }
        }
        if (fields.any { !it }) continue
        when (char) {
            // Paragraph mark, line break, page/section break and table cell/row ends all start a new line.
            '\r', '\n', '\u000B', '\u000C', '\u0007' -> flush()
            '\t' -> current.append(' ')
            '\u001E' -> current.append('-')
            else -> if (char >= ' ') current.append(char)
        }
    }
    flush()
    return paragraphs
}

/**
 * Text of each slide of a PowerPoint 97–2003 presentation, in presentation order, as paragraphs. Slides are found
 * through the persist directory of the latest save; when that is unreadable, slides are read in file order.
 */
fun legacyPowerPointSlides(bytes: ByteArray): List<List<String>> {
    val file = CompoundFile(bytes)
    if (file.stream("EncryptedSummary") != null) throw LegacyOfficeException(LegacyOfficeException.Reason.Encrypted, "The presentation is password protected")
    val document = file.stream("PowerPoint Document") ?: notOffice("No PowerPoint Document stream")
    val ordered = runCatching { file.stream("Current User")?.let { slidesByPersist(document, it) } }.getOrNull()
    if (!ordered.isNullOrEmpty()) return ordered
    val slides = mutableListOf<List<String>>()
    forEachRecord(document, 0, document.size, depth = 0) { type, _, body, length ->
        if (type == SLIDE) { slides += textIn(document, body, body + length); false } else type == DOCUMENT
    }
    if (slides.isEmpty()) notOffice("No slides")
    return slides
}

private const val DOCUMENT = 0x03E8
private const val SLIDE = 0x03EE
private const val SLIDE_PERSIST = 0x03F3
private const val USER_EDIT = 0x0FF5
private const val PERSIST_DIRECTORY = 0x1772
private const val SLIDE_LIST_WITH_TEXT = 0x0FF0
private const val TEXT_CHARS = 0x0FA0
private const val TEXT_BYTES = 0x0FA8

private fun slidesByPersist(document: ByteArray, currentUser: ByteArray): List<List<String>>? {
    val persist = HashMap<Int, Int>()
    var documentRef = -1
    var edit = currentUser.i32(16)
    val seen = HashSet<Int>()
    // Newest save first; an older save's entry never replaces a newer one.
    while (edit > 0 && edit + 8 <= document.size && seen.add(edit)) {
        if (document.u16(edit + 2) != USER_EDIT) return null
        val body = edit + 8
        if (documentRef < 0) documentRef = document.i32(body + 16)
        val directory = document.i32(body + 12)
        if (directory < 0 || directory + 8 > document.size || document.u16(directory + 2) != PERSIST_DIRECTORY) return null
        var position = directory + 8
        val end = minOf(document.size, position + document.i32(directory + 4))
        while (position + 4 <= end) {
            val header = document.i32(position)
            val first = header and 0xFFFFF
            val count = header ushr 20
            position += 4
            for (k in 0 until count) {
                if (position + 4 > end) break
                persist.getOrPut(first + k) { document.i32(position) }
                position += 4
            }
        }
        edit = document.i32(body + 8)
    }
    val documentAt = persist[documentRef] ?: return null
    if (documentAt < 0 || documentAt + 8 > document.size || document.u16(documentAt + 2) != DOCUMENT) return null

    // The slide list (instance 0) names each slide in order and holds the text of its placeholders (title, body).
    val slides = mutableListOf<Pair<Int, MutableList<String>>>()
    forEachRecord(document, documentAt + 8, documentAt + 8 + document.i32(documentAt + 4), depth = 0) { type, instance, body, length ->
        if (type == SLIDE_LIST_WITH_TEXT && instance == 0) {
            forEachRecord(document, body, body + length, depth = 1) { childType, _, childBody, childLength ->
                when (childType) {
                    SLIDE_PERSIST -> slides += document.i32(childBody) to mutableListOf()
                    TEXT_CHARS, TEXT_BYTES -> slides.lastOrNull()?.second?.addAll(atomParagraphs(document, childType, childBody, childLength))
                }
                false
            }
        }
        false
    }
    if (slides.isEmpty()) return null
    return slides.map { (ref, placeholders) ->
        val at = persist[ref]
        val own = if (at != null && at >= 0 && at + 8 <= document.size && document.u16(at + 2) == SLIDE) textIn(document, at + 8, at + 8 + document.i32(at + 4)) else emptyList()
        placeholders + own.filter { it !in placeholders }
    }
}

/** Every paragraph of the text atoms anywhere inside a record range (slides keep text boxes in their drawing). */
private fun textIn(document: ByteArray, start: Int, end: Int): List<String> {
    val paragraphs = mutableListOf<String>()
    forEachRecord(document, start, end, depth = 0) { type, _, body, length ->
        if (type == TEXT_CHARS || type == TEXT_BYTES) paragraphs += atomParagraphs(document, type, body, length)
        true
    }
    return paragraphs
}

private fun atomParagraphs(document: ByteArray, type: Int, body: Int, length: Int): List<String> {
    val text = StringBuilder()
    if (type == TEXT_CHARS) for (offset in 0 until length / 2) text.append(document.u16(body + offset * 2).toChar())
    else for (offset in 0 until length) text.append((document[body + offset].toInt() and 0xFF).toChar())
    return text.split('\r', '\u000B').mapNotNull { cleanParagraph(StringBuilder(it)) }
}

/**
 * Walks the records in [start, end). [visit] gets the type, instance, body offset and body length, and returns true
 * to descend into a container. Malformed lengths stop the walk instead of reading outside the range.
 */
private fun forEachRecord(data: ByteArray, start: Int, end: Int, depth: Int, visit: (type: Int, instance: Int, body: Int, length: Int) -> Boolean) {
    if (depth > 32) return
    val limit = minOf(end, data.size)
    var position = start
    while (position + 8 <= limit) {
        val versionAndInstance = data.u16(position)
        val type = data.u16(position + 2)
        val length = data.i32(position + 4)
        val body = position + 8
        if (length < 0 || body.toLong() + length > limit) return
        val descend = visit(type, versionAndInstance ushr 4, body, length)
        if (descend && versionAndInstance and 0xF == 0xF) forEachRecord(data, body, body + length, depth + 1, visit)
        position = body + length
    }
}

private fun cleanParagraph(text: StringBuilder): String? {
    val clean = StringBuilder()
    var space = false
    for (char in text) {
        val visible = when {
            char == ' ' || char == '\t' -> ' '
            char < ' ' || char == '￿' -> continue
            else -> char
        }
        if (visible == ' ') { space = clean.isNotEmpty(); continue }
        if (space) { clean.append(' '); space = false }
        clean.append(visible)
    }
    return clean.toString().ifEmpty { null }
}

private fun notOffice(message: String): Nothing = throw LegacyOfficeException(LegacyOfficeException.Reason.NotOffice, message)

private val cp1252High = charArrayOf(
    '€', '\u0081', '‚', 'ƒ', '„', '…', '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', '\u008D', 'Ž', '\u008F',
    '\u0090', '‘', '’', '“', '”', '•', '–', '—', '˜', '™', 'š', '›', 'œ', '\u009D', 'ž', 'Ÿ',
)

private fun cp1252(code: Int): Char = if (code in 0x80..0x9F) cp1252High[code - 0x80] else code.toChar()

private fun ByteArray.u16(offset: Int): Int {
    if (offset < 0 || offset + 2 > size) throw LegacyOfficeException(LegacyOfficeException.Reason.NotOffice, "Read outside the file")
    return (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)
}

private fun ByteArray.i16(offset: Int): Int = u16(offset).toShort().toInt()

private fun ByteArray.i32(offset: Int): Int = u16(offset) or (u16(offset + 2) shl 16)

/**
 * Minimal reader for OLE compound files (MS-CFB): the FAT, the mini stream and the root storage's streams. Sector
 * chains are bounded by the file size, so a corrupt or looping chain fails instead of hanging.
 */
internal class CompoundFile(private val data: ByteArray) {
    private val sectorShift: Int
    private val sectorSize: Int
    private val fat: IntArray
    private val miniFat: IntArray
    private val miniStream: ByteArray
    private val miniCutoff: Int
    private val rootStreams: Map<String, Pair<Int, Int>>

    init {
        if (data.size < 512 || !SIGNATURE.indices.all { data[it] == SIGNATURE[it] }) notOffice("Not an Office 97–2003 file")
        sectorShift = data.u16(0x1E)
        if (sectorShift != 9 && sectorShift != 12) notOffice("Bad sector size")
        sectorSize = 1 shl sectorShift
        miniCutoff = data.i32(0x38)
        val sectorCount = (data.size - sectorSize + sectorSize - 1) / sectorSize

        // FAT sector numbers: 109 in the header, the rest in the DIFAT chain.
        val fatSectors = ArrayList<Int>()
        for (index in 0 until 109) data.i32(0x4C + index * 4).takeIf { it in 0 until sectorCount }?.let(fatSectors::add)
        var difat = data.i32(0x44)
        var guard = 0
        while (difat in 0 until sectorCount && guard++ < sectorCount) {
            val base = offset(difat)
            val perSector = sectorSize / 4 - 1
            for (index in 0 until perSector) data.i32(base + index * 4).takeIf { it in 0 until sectorCount }?.let(fatSectors::add)
            difat = data.i32(base + perSector * 4)
        }
        val perFatSector = sectorSize / 4
        fat = IntArray(fatSectors.size * perFatSector)
        fatSectors.forEachIndexed { sector, number -> for (index in 0 until perFatSector) fat[sector * perFatSector + index] = data.i32(offset(number) + index * 4) }

        val directory = read(chain(data.i32(0x30), sectorCount), Int.MAX_VALUE)
        val entries = directory.size / 128
        fun entryAt(index: Int) = index * 128
        if (entries == 0 || directory[0x42].toInt() != 5) notOffice("No root storage")
        miniStream = read(chain(directory.i32(0x74), sectorCount), directory.i32(0x78))
        miniFat = read(chain(data.i32(0x3C), sectorCount), Int.MAX_VALUE).let { bytes -> IntArray(bytes.size / 4) { bytes.i32(it * 4) } }

        // The root's children form a red-black tree: walk it through left/right siblings.
        val streams = HashMap<String, Pair<Int, Int>>()
        val pending = ArrayDeque<Int>().apply { add(directory.i32(0x4C)) }
        val visited = HashSet<Int>()
        while (pending.isNotEmpty()) {
            val index = pending.removeFirst()
            if (index !in 0 until entries || !visited.add(index)) continue
            val at = entryAt(index)
            val nameLength = (directory.u16(at + 0x40) / 2 - 1).coerceIn(0, 31)
            val name = CharArray(nameLength) { directory.u16(at + it * 2).toChar() }.concatToString()
            if (directory[at + 0x42].toInt() == 2) streams[name.lowercase()] = directory.i32(at + 0x74) to directory.i32(at + 0x78)
            pending.add(directory.i32(at + 0x44)); pending.add(directory.i32(at + 0x48))
        }
        rootStreams = streams
    }

    /** A stream directly inside the root storage (case-insensitive), or null. */
    fun stream(name: String): ByteArray? {
        val (start, size) = rootStreams[name.lowercase()] ?: return null
        if (size < 0) notOffice("Bad stream size")
        if (size < miniCutoff) {
            val out = ByteArray(size)
            var written = 0
            var sector = start
            var guard = 0
            while (written < size) {
                if (sector !in miniFat.indices || guard++ > miniFat.size) notOffice("Bad mini stream chain")
                val from = sector * 64
                val count = minOf(64, size - written)
                if (from + count > miniStream.size) notOffice("Mini stream too short")
                miniStream.copyInto(out, written, from, from + count)
                written += count
                sector = miniFat[sector]
            }
            return out
        }
        return read(chain(start, fat.size), size).also { if (it.size < size) notOffice("Stream too short") }
    }

    private fun offset(sector: Int): Int = (sector + 1) shl sectorShift

    private fun chain(start: Int, limit: Int): List<Int> {
        val sectors = ArrayList<Int>()
        var sector = start
        while (sector in fat.indices) {
            if (sectors.size > limit) notOffice("Sector chain loops")
            sectors += sector
            sector = fat[sector]
        }
        return sectors
    }

    private fun read(sectors: List<Int>, size: Int): ByteArray {
        val total = minOf(size.toLong(), sectors.size.toLong() * sectorSize).toInt()
        val out = ByteArray(total)
        var written = 0
        for (sector in sectors) {
            if (written >= total) break
            val from = offset(sector)
            val count = minOf(sectorSize, total - written, data.size - from)
            if (count <= 0) notOffice("Sector outside the file")
            data.copyInto(out, written, from, from + count)
            written += count
        }
        return if (written == total) out else out.copyOf(written)
    }

    private companion object {
        val SIGNATURE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
    }
}
