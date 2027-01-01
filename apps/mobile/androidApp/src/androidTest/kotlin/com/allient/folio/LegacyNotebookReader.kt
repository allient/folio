package com.allient.folio

import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * The org.json / android.util.JsonReader notebook reader that [NotebookJsonReader] replaced, frozen as the reference
 * for how every kind of stored value must read. Do not change it; `NotebookJsonReaderTest` compares both.
 */
object LegacyNotebookReader {
        /**
         * Reads notebook JSON of any size one page at a time, and hands each page to [onPage] without keeping it.
         * [open] is called twice: first for the note's own fields (coordinates depend on "infiniteCanvas", wherever that
         * key sits), then for the pages. [visit] sees every object before it is read (to check and rewrite file paths).
         * The note's fields together may take [metadataChars] and each page [pageChars]. Returns the note without pages.
         */
        fun readNotebookStream(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit, onPage: (NotebookPage) -> Unit): Notebook =
            readNote(readPages(open, metadataChars, pageChars, visit, onPage), emptyList())

        fun readPages(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit, onPage: (NotebookPage) -> Unit): JSONObject {
            val metadata = JSONObject()
            var pagesSeen = false
            BudgetReader(open(), metadataChars).use { input ->
                val reader = android.util.JsonReader(input).apply { isLenient = true }
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (key == "pages") {
                        require(!pagesSeen && reader.peek() == android.util.JsonToken.BEGIN_ARRAY) { "Invalid Folio note: pages" }
                        pagesSeen = true
                        val left = input.remaining
                        input.remaining = Long.MAX_VALUE
                        reader.skipValue()
                        input.remaining = left
                    } else metadata.put(key, readJsonValue(reader, -1))
                }
                reader.endObject()
                // Read to the end, so a cut or oversized stream is noticed.
                input.remaining = Long.MAX_VALUE
                input.drain()
            }
            require(pagesSeen) { "Invalid Folio note: missing pages" }
            visit(metadata)
            BudgetReader(open(), Long.MAX_VALUE).use { input ->
                val reader = android.util.JsonReader(input).apply { isLenient = true }
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != "pages") { reader.skipValue(); continue }
                    reader.beginArray()
                    while (true) {
                        input.remaining = pageChars
                        if (!reader.hasNext()) break
                        val page = readPageJson(reader, strict = true)
                        visit(page)
                        onPage(readPage(page, metadata))
                    }
                    input.remaining = Long.MAX_VALUE
                    reader.endArray()
                }
            }
            return metadata
        }

        /** [readNotebookStream] keeping the pages: what `deserializeNotebook` returns for the same text. */
        fun readNotebook(open: () -> java.io.Reader, metadataChars: Long, pageChars: Long, visit: (JSONObject) -> Unit): Notebook {
            val pages = mutableListOf<NotebookPage>()
            val metadata = readPages(open, metadataChars, pageChars, visit, pages::add)
            return readNote(metadata, pages)
        }

        /** Fails when more than [remaining] characters are read, so hostile data can't grow without bound. Skips a byte order mark. */
        class BudgetReader(private val source: java.io.Reader, var remaining: Long) : java.io.Reader() {
            private var start = true
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                var count = source.read(buffer, offset, length)
                if (start && count > 0) {
                    start = false
                    if (buffer[offset] == '\uFEFF') {
                        System.arraycopy(buffer, offset + 1, buffer, offset, count - 1)
                        count--
                        if (count == 0) return read(buffer, offset, length)
                    }
                }
                if (count > 0) {
                    if (remaining != Long.MAX_VALUE) remaining -= count
                    requireUser(remaining >= 0, R.string.error_backup_data_too_large) { "Notebook data exceeds the size limit." }
                }
                return count
            }
            fun drain() { val buffer = CharArray(8192); while (read(buffer, 0, buffer.size) >= 0) Unit }
            override fun close() = source.close()
        }
        fun deserializeNotebook(json: String): Notebook {
            val root = JSONObject(json)
            require(root.has("pages") && root.get("pages") is JSONArray) { "Invalid Folio note: missing pages" }
            return readNote(root)
        }

    fun readPoints(stroke: JSONObject, note: JSONObject): List<InkPoint> {
        val compact = stroke.opt("points") as? PointArrays
            ?: return stroke.objects("points").map { point -> InkPoint(point.coordinate("x", note), point.coordinate("y", note), point.unit("pressure"), point.optLong("elapsedMillis", 0).coerceIn(0L, 86_400_000L)) }
        // Same rules as the JSONObject path above: missing or non-finite values fall back to 0, then the same ranges.
        val infinite = note.optBoolean("infiniteCanvas", false)
        fun coordinate(value: Double) = finite(if (value.isNaN()) 0f else value.toFloat()).let { if (infinite) it.coerceIn(-100000f, 100000f) else it.coerceIn(0f, 1f) }
        return List(compact.size) { i ->
            InkPoint(coordinate(compact.x[i]), coordinate(compact.y[i]),
                finite(if (compact.pressure[i].isNaN()) 0f else compact.pressure[i].toFloat()).coerceIn(0f, 1f),
                compact.elapsed[i].coerceIn(0L, 86_400_000L))
        }
    }

    /**
     * A text's font files that can still be used: existing files inside an app media folder ("files/media"). A missing
     * file (deleted, or a damaged backup) is left out, so the text falls back to its built-in font and export still works.
     */
    fun fontFiles(text: JSONObject): List<String> {
        val fonts = text.optJSONArray("fonts") ?: return emptyList()
        return (0 until fonts.length()).mapNotNull { index ->
            fonts.optJSONObject(index)?.optString("path", "")?.takeIf { path ->
                path.isNotBlank() && runCatching { File(path).let { it.isFile && it.canonicalPath.contains("${File.separator}files${File.separator}media${File.separator}") } }.getOrDefault(false)
            }
        }.distinct()
    }

    /** True when the page or one of its layers, strokes, texts, images or blocks has no stored id (readPage makes one up). */
    fun lacksIds(page: JSONObject): Boolean {
        fun missing(item: JSONObject) = item.optString("id", "").isBlank()
        if (missing(page)) return true
        return listOf("layers", "strokes", "texts", "images", "blocks").any { key ->
            val items = page.optJSONArray(key) ?: return@any false
            (0 until items.length()).any { items.optJSONObject(it)?.let(::missing) ?: false }
        }
    }

    /** A stroke's points read straight from the stream: four primitives per point instead of a JSONObject and boxed numbers. */
    class PointArrays(val size: Int, val x: DoubleArray, val y: DoubleArray, val pressure: DoubleArray, val elapsed: LongArray)

    /**
     * Reads one page like JSONObject(text) would, except that each stroke's "points" become [PointArrays]. Values
     * keep JSONObject's types (Integer, Long or Double for numbers, NULL for null) so every other field reads the same.
     */
    fun readPageJson(input: java.io.Reader): JSONObject =
        // Like JSONObject(String), anything after the page's closing brace is ignored.
        readPageJson(android.util.JsonReader(input).apply { isLenient = true }, strict = false)

    /** With [strict] (imports), a point that is not an object is an error, as it is for `deserializeNotebook`. */
    fun readPageJson(reader: android.util.JsonReader, strict: Boolean): JSONObject = readJsonObject(reader, 0, strict)

    fun readPointArrays(reader: android.util.JsonReader, strict: Boolean): PointArrays {
        var size = 0
        var x = DoubleArray(64); var y = DoubleArray(64); var pressure = DoubleArray(64); var elapsed = LongArray(64)
        reader.beginArray()
        while (reader.hasNext()) {
            if (size == x.size) { val n = size * 2; x = x.copyOf(n); y = y.copyOf(n); pressure = pressure.copyOf(n); elapsed = elapsed.copyOf(n) }
            var px = Double.NaN; var py = Double.NaN; var pp = Double.NaN; var pt = 0L
            if (reader.peek() != android.util.JsonToken.BEGIN_OBJECT) {
                if (strict) throw org.json.JSONException("Invalid stroke point")
                reader.skipValue(); continue
            }
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                // Numbers are read directly; a quoted number (never written by Folio) still converts like org.json does.
                val number = when (reader.peek()) {
                    android.util.JsonToken.NUMBER -> reader.nextDouble()
                    android.util.JsonToken.STRING -> reader.nextString().trim().toDoubleOrNull() ?: Double.NaN
                    else -> { reader.skipValue(); Double.NaN }
                }
                when (key) {
                    "x" -> px = number
                    "y" -> py = number
                    "pressure" -> pp = number
                    "elapsedMillis" -> pt = if (number.isFinite()) number.toLong() else 0L
                }
            }
            reader.endObject()
            x[size] = px; y[size] = py; pressure[size] = pp; elapsed[size] = pt; size++
        }
        reader.endArray()
        return PointArrays(size, x, y, pressure, elapsed)
    }

    // depth 0 = the page, 1 = an element of its "strokes" array, -1 = anything else.
    fun readJsonObject(reader: android.util.JsonReader, depth: Int, strict: Boolean = false): JSONObject {
        val result = JSONObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            when {
                depth == 1 && key == "points" && reader.peek() == android.util.JsonToken.BEGIN_ARRAY -> result.put(key, readPointArrays(reader, strict))
                depth == 0 && key == "strokes" && reader.peek() == android.util.JsonToken.BEGIN_ARRAY -> {
                    val strokes = JSONArray()
                    reader.beginArray()
                    while (reader.hasNext()) strokes.put(if (reader.peek() == android.util.JsonToken.BEGIN_OBJECT) readJsonObject(reader, 1, strict) else readJsonValue(reader, -1))
                    reader.endArray()
                    result.put(key, strokes)
                }
                else -> result.put(key, readJsonValue(reader, -1))
            }
        }
        reader.endObject()
        return result
    }

    fun readJsonValue(reader: android.util.JsonReader, depth: Int): Any {
        fun number(text: String): Any = if (text.any { it == '.' || it == 'e' || it == 'E' }) text.toDouble()
            else text.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } ?: text.toDouble()
        return when (reader.peek()) {
            android.util.JsonToken.BEGIN_OBJECT -> readJsonObject(reader, depth)
            android.util.JsonToken.BEGIN_ARRAY -> JSONArray().also { array -> reader.beginArray(); while (reader.hasNext()) array.put(readJsonValue(reader, -1)); reader.endArray() }
            android.util.JsonToken.STRING -> reader.nextString()
            android.util.JsonToken.NUMBER -> number(reader.nextString())
            android.util.JsonToken.BOOLEAN -> reader.nextBoolean()
            android.util.JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
            else -> throw org.json.JSONException("Unexpected JSON in notebook page: ${reader.peek()}")
        }
    }

    fun readPage(page: JSONObject, note: JSONObject): NotebookPage {
        val layers = page.objects("layers").map { layer ->
            InkLayer(layer.id(), layer.optString("name", "Layer"), layer.optBoolean("visible", true), layer.optBoolean("locked", false))
        }.ifEmpty { listOf(InkLayer(id = "ink", name = "Layer 1")) }
        // Older notes have implicit "ink" layers. Preserve orphaned content rather than hiding it.
        val strokes = page.objects("strokes").map { stroke ->
            InkStroke(
                brush = stroke.optString("brush", "Pen"),
                color = stroke.optInt("color", 0xFF252525.toInt()),
                width = stroke.number("width", 3f, .01f, 256f),
                points = readPoints(stroke, note),
                id = stroke.id(), layerId = stroke.layer(), tags = stroke.strings("tags"), filled = stroke.optBoolean("filled", false), engine = stroke.optString("engine", "legacy"), lineStyle = stroke.optString("lineStyle", "solid"),
                fillColor = if (stroke.has("fillColor") && !stroke.isNull("fillColor")) stroke.getInt("fillColor") else null,
                texture = stroke.number("texture", .65f, 0f, 1f), grain = stroke.number("grain", 1f, .4f, 4f),
                angle = stroke.number("angle", 0f, -180f, 180f), variant = stroke.optString("variant", ""),
            )
        }
        val texts = page.objects("texts").map { text ->
            InkText(text.id(), text.optString("text", ""), text.coordinate("x", note, .15f), text.coordinate("y", note, .15f),
                text.number("size", 22f, 1f, LARGEST_TEXT_SIZE), text.optInt("color", 0xFF252525.toInt()), text.layer(),
                text.optString("font", "Sans"), text.optBoolean("bold", false), text.optBoolean("italic", false),
                text.optBoolean("underline", false), text.optString("alignment", "Start"), text.number("lineSpacing", 1f, .6f, 2.5f),
                text.optString("kind", "plain"), text.optString("target", ""), text.number("boxWidth", .32f, .08f, 1f),
                text.number("rotation", 0f, -360f, 360f), text.optBoolean("flipX", false), text.optBoolean("flipY", false), text.number("z", 3f, -1e6f, 1e6f),
                fontFiles(text), text.optInt("fill", 0), text.optString("styles", ""))
        }
        val images = page.objects("images").map { image ->
            InkImage(image.id(), image.optString("path", ""), image.coordinate("x", note, .1f), image.coordinate("y", note, .1f),
                image.number("width", .6f, .001f, 1f), image.number("height", .4f, .001f, 1f), image.layer(),
                image.number("rotation", 0f, -360f, 360f), image.optBoolean("flipX", false), image.optBoolean("flipY", false), image.number("z", 0f, -1e6f, 1e6f),
                image.optJSONObject("video")?.optString("path", "").orEmpty(), image.optString("link", ""))
        }
        val blocks = page.objects("blocks").map { block ->
            fun fractions(key: String) = block.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optDouble(it, 0.0).toFloat().coerceIn(.001f, 1f) } }.orEmpty()
            InkBlock(block.id(), block.optString("kind", InkBlock.Table), block.coordinate("x", note, .2f), block.coordinate("y", note, .2f),
                block.number("width", .5f, .01f, 4f), block.number("height", .3f, .01f, 4f), block.layer(), block.optInt("fill", 0),
                block.optString("text", ""), block.number("textSize", 16f, 6f, 96f), fractions("rows"), fractions("columns"),
                block.optBoolean("headerRow", true), block.optBoolean("headerColumn", true), block.number("borderWidth", 3f, 0f, 16f),
                block.optInt("borderColor", 0xFF8E8E93.toInt()), block.optInt("headerFill", 0xFFC0C0C3.toInt()),
                block.optJSONArray("merges")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.takeIf { it.length() == 4 }?.let { m -> List(4) { k -> m.optInt(k) } } } }.orEmpty(),
                block.number("z", 1f, -1e6f, 1e6f), block.optInt("textColor", 0), block.optString("review", "").take(200), block.optBoolean("code", false), block.optString("folded", "").take(200), block.optString("styles", ""))
        }
        val referencedLayers = (strokes.map { it.layerId } + texts.map { it.layerId } + images.map { it.layerId } + blocks.map { it.layerId }).distinct()
        val recoveredLayers = referencedLayers.filter { id -> layers.none { it.id == id } }.map { InkLayer(id = it, name = "Recovered layer") }
        return NotebookPage(page.id(), strokes, page.optString("template", "blank"), layers + recoveredLayers, texts, images, page.optString("outline", ""), blocks,
            PagePaper.stored(page.optString("paperColor", "")), CalendarDays.stored(page.optInt("day", 0)))
    }

    /** [pages], when given, were already read one by one (see load); otherwise they come from the note's "pages". */
    fun readNote(note: JSONObject, pages: List<NotebookPage>? = null): Notebook = Notebook(
        id = note.id(),
        title = note.optString("title", "Untitled note"),
        updatedAt = note.optLong("updatedAt", System.currentTimeMillis()).coerceAtLeast(0),
        pages = (pages ?: note.objects("pages").map { page -> readPage(page, note) }).ifEmpty { listOf(NotebookPage()) },
        folderId = note.optString("folderId", "").ifBlank { null },
        favorite = note.optBoolean("favorite", false),
        openedAt = note.optLong("openedAt", 0),
        lastViewedPageId = note.optString("lastViewedPageId", "").ifBlank { null },
        infiniteCanvas = note.optBoolean("infiniteCanvas", false),
        canvasVersion = note.optInt("canvasVersion", 0),
        createdAt = note.optLong("createdAt", 0).takeIf { it > 0 } ?: note.optLong("updatedAt", System.currentTimeMillis()).coerceAtLeast(0),
        deletedAt = note.optLong("deletedAt", 0).coerceAtLeast(0),
        pageAspect = note.optDouble("pageAspect", 0.0).toFloat().takeIf { it in WIDE_PAGE_ASPECT_RANGE } ?: 0f,
        cover = NotebookCovers.stored(note.optString("cover", "")),
        coverImage = note.optJSONObject("coverPicture")?.optString("path", "").orEmpty(),
        calendar = note.optInt("calendar", 0).takeIf { it in 1970..2199 } ?: 0,
        events = note.optJSONArray("events")?.let { list -> (0 until list.length()).mapNotNull { index ->
            val event = list.optJSONObject(index) ?: return@mapNotNull null
            val day = CalendarDays.stored(event.optInt("day", 0)); if (day == 0) return@mapNotNull null
            CalendarEvent(event.id(), day, event.optString("title", "").take(CalendarEvent.MAX_TITLE), event.optInt("minute", -1).takeIf { it in 0 until 1_440 } ?: -1,
                event.optInt("remind", -1).takeIf { it in 0..525_600 } ?: -1, event.optString("repeat", "").takeIf { it in CalendarEvent.REPEATS }.orEmpty(), event.optLong("edited", 0).coerceAtLeast(0), event.optBoolean("todo", false), event.optInt("doneOn", -1).takeIf { it in CalendarDays.RANGE } ?: -1, event.optInt("length", 0).takeIf { it in 1..1_440 } ?: 0)
        } }.orEmpty(),
        pins = note.objects("pins").map { CanvasPin(it.id(), it.optString("name", "Pin"), it.number("x", .5f, -100000f, 100000f), it.number("y", .5f, -100000f, 100000f), it.number("zoom", 1f, .1f, 5f)) },
        tags = note.strings("tags"),
        attachments = note.objects("attachments").map {
            NoteAttachment(it.id(), it.optString("name", "Attachment"), it.optString("path", ""), it.optString("mimeType", "application/octet-stream"),
                inkTimes = it.optJSONObject("inkTimes")?.let { times ->
                    times.keys().asSequence().associateWith { id -> times.optLong(id).coerceAtLeast(0) }
                }.orEmpty(), transcript = it.optString("transcript", ""))
        },
    ).let { if (it.infiniteCanvas && it.canvasVersion == 0) migrateInfiniteCanvas(it) else it }

    fun JSONObject.id() = optString("id", "").ifBlank { UUID.randomUUID().toString() }
    fun JSONObject.layer() = optString("layerId", "ink").ifBlank { "ink" }
    fun JSONObject.unit(key: String, default: Float = 0f) = number(key, default, 0f, 1f)
    fun JSONObject.coordinate(key: String, note: JSONObject, default: Float = 0f) =
        if (note.optBoolean("infiniteCanvas", false)) number(key, default, -100000f, 100000f) else unit(key, default)
    fun JSONObject.number(key: String, default: Float, min: Float, max: Float): Float =
        finite(optDouble(key, default.toDouble()).toFloat(), default).coerceIn(min, max)
    fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default
    fun JSONObject.objects(key: String): List<JSONObject> {
        if (!has(key)) return emptyList()
        val items = getJSONArray(key)
        return List(items.length()) { items.getJSONObject(it) }
    }
    fun JSONObject.strings(key: String): List<String> {
        if (!has(key)) return emptyList()
        val items = getJSONArray(key)
        return List(items.length()) { items.getString(it) }.filter { it.isNotBlank() }.distinct()
    }
}
