package com.allient.folio

/** The largest text size a note keeps: writing converted with the page zoomed out is many times bigger than at 100 %. */
const val LARGEST_TEXT_SIZE = 20_000f

/**
 * Reads notebooks and pages from JSON text of any size, one page at a time. This is the reading half of [NotebookJson]:
 * every value falls back to a default and is clamped to its range the way it always was, so a notebook written by any
 * earlier version, or by a damaged backup, opens as before (`LegacyNotebookReader` in the Android tests is the
 * reference both are compared with).
 *
 * [fontFileUsable] says whether a text's font file can still be used (the file exists inside the app's media folder);
 * a font that is gone is left out so the text falls back to its built-in face.
 */
class NotebookJsonReader(private val fontFileUsable: (String) -> Boolean = { true }) {

    /** A whole notebook from its text, what `NotebookJson.notebook` wrote. */
    fun parse(text: String): Notebook = read({ StringCharSource(text) }, Long.MAX_VALUE, Long.MAX_VALUE, {}, {})

    /**
     * Reads a notebook and hands each page to [onPage] without keeping it; returns the note without pages.
     * [open] is called twice: first for the note's own fields (coordinates depend on "infiniteCanvas", wherever that
     * key sits), then for the pages. [visit] sees every object before it is read (to check and rewrite file paths).
     * The note's fields together may take [metadataChars] and each page [pageChars]; going over calls [onExceeded], which throws.
     */
    fun readStream(open: () -> CharSource, metadataChars: Long, pageChars: Long, onExceeded: () -> Unit, visit: (JObject) -> Unit, onPage: (NotebookPage) -> Unit): Notebook =
        readNote(readPages(open, metadataChars, pageChars, onExceeded, visit, onPage), emptyList())

    /** [readStream] keeping the pages. */
    fun read(open: () -> CharSource, metadataChars: Long, pageChars: Long, onExceeded: () -> Unit, visit: (JObject) -> Unit): Notebook {
        val pages = mutableListOf<NotebookPage>()
        val metadata = readPages(open, metadataChars, pageChars, onExceeded, visit) { pages.add(it) }
        return readNote(metadata, pages)
    }

    /** The note's own fields, as stored in its row. */
    fun metadata(text: String): JObject = readObject(JsonPull(StringCharSource(text)), -1, false)

    /** One stored page, its stroke points as [PointArrays]. Anything after the page's closing brace is ignored. */
    fun pageObject(source: CharSource): JObject = readObject(JsonPull(source), 0, false)

    private fun readPages(open: () -> CharSource, metadataChars: Long, pageChars: Long, onExceeded: () -> Unit, visit: (JObject) -> Unit, onPage: (NotebookPage) -> Unit): JObject {
        val metadata = JObject()
        var pagesSeen = false
        BudgetedSource(open(), metadataChars, onExceeded).let { input ->
            try {
                val reader = JsonPull(input)
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (key == "pages") {
                        require(!pagesSeen && reader.peek() == JsonToken.BEGIN_ARRAY) { "Invalid Folio note: pages" }
                        pagesSeen = true
                        val left = input.remaining
                        input.remaining = Long.MAX_VALUE
                        reader.skipValue()
                        input.remaining = left
                    } else metadata.put(key, readValue(reader, -1))
                }
                reader.endObject()
                // Read to the end, so a cut or oversized stream is noticed.
                input.remaining = Long.MAX_VALUE
                input.drain()
            } finally { input.close() }
        }
        require(pagesSeen) { "Invalid Folio note: missing pages" }
        visit(metadata)
        BudgetedSource(open(), Long.MAX_VALUE, onExceeded).let { input ->
            try {
                val reader = JsonPull(input)
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() != "pages") { reader.skipValue(); continue }
                    reader.beginArray()
                    while (true) {
                        input.remaining = pageChars
                        if (!reader.hasNext()) break
                        val page = readObject(reader, 0, true)
                        visit(page)
                        onPage(readPage(page, metadata))
                    }
                    input.remaining = Long.MAX_VALUE
                    reader.endArray()
                }
            } finally { input.close() }
        }
        return metadata
    }

    // depth 0 = the page, 1 = an element of its "strokes" array, -1 = anything else.
    private fun readObject(reader: JsonPull, depth: Int, strict: Boolean): JObject {
        val result = JObject()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            when {
                depth == 1 && key == "points" && reader.peek() == JsonToken.BEGIN_ARRAY -> result.put(key, readPointArrays(reader, strict))
                depth == 0 && key == "strokes" && reader.peek() == JsonToken.BEGIN_ARRAY -> {
                    val strokes = JArray()
                    reader.beginArray()
                    while (reader.hasNext()) strokes.put(if (reader.peek() == JsonToken.BEGIN_OBJECT) readObject(reader, 1, strict) else readValue(reader, -1))
                    reader.endArray()
                    result.put(key, strokes)
                }
                else -> result.put(key, readValue(reader, -1))
            }
        }
        reader.endObject()
        return result
    }

    private fun readPointArrays(reader: JsonPull, strict: Boolean): PointArrays {
        var size = 0
        var x = DoubleArray(64); var y = DoubleArray(64); var pressure = DoubleArray(64); var elapsed = LongArray(64)
        reader.beginArray()
        while (reader.hasNext()) {
            if (size == x.size) { val n = size * 2; x = x.copyOf(n); y = y.copyOf(n); pressure = pressure.copyOf(n); elapsed = elapsed.copyOf(n) }
            var px = Double.NaN; var py = Double.NaN; var pp = Double.NaN; var pt = 0L
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                if (strict) throw JsonFormatException("Invalid stroke point")
                reader.skipValue(); continue
            }
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                // Numbers are read directly; a quoted number (never written by Folio) still converts as before.
                val number = when (reader.peek()) {
                    JsonToken.NUMBER -> reader.nextDouble()
                    JsonToken.STRING -> reader.nextString().trim().toDoubleOrNull() ?: Double.NaN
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

    /** Any value as a tree. A number is an Int, Long or Double as its text says. */
    fun readValue(reader: JsonPull, depth: Int): Any {
        fun number(text: String): Any {
            if (text.any { it == '.' || it == 'e' || it == 'E' }) return text.toDoubleOrNull() ?: throw JsonFormatException("Malformed JSON: bad number")
            return text.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } ?: text.toDoubleOrNull() ?: throw JsonFormatException("Malformed JSON: bad number")
        }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> readObject(reader, depth, false)
            JsonToken.BEGIN_ARRAY -> JArray().also { array -> reader.beginArray(); while (reader.hasNext()) array.put(readValue(reader, -1)); reader.endArray() }
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> number(reader.nextNumberText())
            JsonToken.BOOLEAN -> reader.nextBoolean()
            JsonToken.NULL -> { reader.nextNull(); JNull }
            else -> throw JsonFormatException("Unexpected JSON in notebook page: ${reader.peek()}")
        }
    }

    /** True when the page or one of its layers, strokes, texts, images or blocks has no stored id ([readPage] makes one up). */
    fun lacksIds(page: JObject): Boolean {
        fun missing(item: JObject) = item.optString("id", "").isBlank()
        if (missing(page)) return true
        return listOf("layers", "strokes", "texts", "images", "blocks").any { key ->
            val items = page.optArray(key) ?: return@any false
            (0 until items.length).any { items.optObject(it)?.let(::missing) ?: false }
        }
    }

    private fun readPoints(stroke: JObject, note: JObject): List<InkPoint> {
        val compact = stroke.opt("points") as? PointArrays
            ?: return stroke.objects("points").map { point -> InkPoint(point.coordinate("x", note), point.coordinate("y", note), point.unit("pressure"), point.optLong("elapsedMillis", 0).coerceIn(0L, 86_400_000L)) }
        // Same rules as the object path above: missing or non-finite values fall back to 0, then the same ranges.
        val infinite = note.optBoolean("infiniteCanvas", false)
        fun coordinate(value: Double) = finite(if (value.isNaN()) 0f else value.toFloat()).let { if (infinite) it.coerceIn(-100000f, 100000f) else it.coerceIn(0f, 1f) }
        return List(compact.size) { i ->
            InkPoint(coordinate(compact.x[i]), coordinate(compact.y[i]),
                finite(if (compact.pressure[i].isNaN()) 0f else compact.pressure[i].toFloat()).coerceIn(0f, 1f),
                compact.elapsed[i].coerceIn(0L, 86_400_000L))
        }
    }

    /** A text's font files that can still be used; a missing one (deleted, or a damaged backup) is left out. */
    private fun fontFiles(text: JObject): List<String> {
        val fonts = text.optArray("fonts") ?: return emptyList()
        return (0 until fonts.length).mapNotNull { index ->
            fonts.optObject(index)?.optString("path", "")?.takeIf { path -> path.isNotBlank() && fontFileUsable(path) }
        }.distinct()
    }

    fun readPage(page: JObject, note: JObject): NotebookPage {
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
                image.optObject("video")?.optString("path", "").orEmpty(), image.optString("link", ""))
        }
        val blocks = page.objects("blocks").map { block ->
            fun fractions(key: String) = block.optArray(key)?.let { a -> (0 until a.length).map { a.optDouble(it, 0.0).toFloat().coerceIn(.001f, 1f) } }.orEmpty()
            InkBlock(block.id(), block.optString("kind", InkBlock.Table), block.coordinate("x", note, .2f), block.coordinate("y", note, .2f),
                block.number("width", .5f, .01f, 4f), block.number("height", .3f, .01f, 4f), block.layer(), block.optInt("fill", 0),
                block.optString("text", ""), block.number("textSize", 16f, 6f, 96f), fractions("rows"), fractions("columns"),
                block.optBoolean("headerRow", true), block.optBoolean("headerColumn", true), block.number("borderWidth", 3f, 0f, 16f),
                block.optInt("borderColor", 0xFF8E8E93.toInt()), block.optInt("headerFill", 0xFFC0C0C3.toInt()),
                block.optArray("merges")?.let { a -> (0 until a.length).mapNotNull { i -> a.optArray(i)?.takeIf { it.length == 4 }?.let { m -> List(4) { k -> m.optInt(k) } } } }.orEmpty(),
                block.number("z", 1f, -1e6f, 1e6f), block.optInt("textColor", 0), block.optString("review", "").take(200), block.optBoolean("code", false), block.optString("folded", "").take(200), block.optString("styles", ""))
        }
        val referencedLayers = (strokes.map { it.layerId } + texts.map { it.layerId } + images.map { it.layerId } + blocks.map { it.layerId }).distinct()
        val recoveredLayers = referencedLayers.filter { id -> layers.none { it.id == id } }.map { InkLayer(id = it, name = "Recovered layer") }
        return NotebookPage(page.id(), strokes, page.optString("template", "blank"), layers + recoveredLayers, texts, images, page.optString("outline", ""), blocks,
            PagePaper.stored(page.optString("paperColor", "")), CalendarDays.stored(page.optInt("day", 0)))
    }

    /** [pages], when given, were already read one by one; otherwise they come from the note's "pages". */
    fun readNote(note: JObject, pages: List<NotebookPage>? = null): Notebook = Notebook(
        id = note.id(),
        title = note.optString("title", "Untitled note"),
        updatedAt = note.optLong("updatedAt", nowMillis()).coerceAtLeast(0),
        pages = (pages ?: note.objects("pages").map { page -> readPage(page, note) }).ifEmpty { listOf(NotebookPage()) },
        folderId = note.optString("folderId", "").ifBlank { null },
        favorite = note.optBoolean("favorite", false),
        openedAt = note.optLong("openedAt", 0),
        lastViewedPageId = note.optString("lastViewedPageId", "").ifBlank { null },
        infiniteCanvas = note.optBoolean("infiniteCanvas", false),
        canvasVersion = note.optInt("canvasVersion", 0),
        createdAt = note.optLong("createdAt", 0).takeIf { it > 0 } ?: note.optLong("updatedAt", nowMillis()).coerceAtLeast(0),
        deletedAt = note.optLong("deletedAt", 0).coerceAtLeast(0),
        pageAspect = note.optDouble("pageAspect", 0.0).toFloat().takeIf { it in WIDE_PAGE_ASPECT_RANGE } ?: 0f,
        cover = NotebookCovers.stored(note.optString("cover", "")),
        coverImage = note.optObject("coverPicture")?.optString("path", "").orEmpty(),
        calendar = note.optInt("calendar", 0).takeIf { it in 1970..2199 } ?: 0,
        // One that cannot be on a day is left out; the rest of the note is read as always.
        events = note.optArray("events")?.let { list -> (0 until list.length).mapNotNull { index ->
            val event = list.optObject(index) ?: return@mapNotNull null
            val day = CalendarDays.stored(event.optInt("day", 0)); if (day == 0) return@mapNotNull null
            CalendarEvent(event.id(), day, event.optString("title", "").take(CalendarEvent.MAX_TITLE), event.optInt("minute", -1).takeIf { it in 0 until 1_440 } ?: -1,
                event.optInt("remind", -1).takeIf { it in 0..525_600 } ?: -1, event.optString("repeat", "").takeIf { it in CalendarEvent.REPEATS }.orEmpty(), event.optLong("edited", 0).coerceAtLeast(0), event.optBoolean("todo", false), event.optInt("doneOn", -1).takeIf { it in CalendarDays.RANGE } ?: -1, event.optInt("length", 0).takeIf { it in 1..1_440 } ?: 0)
        } }.orEmpty(),
        pins = note.objects("pins").map { CanvasPin(it.id(), it.optString("name", "Pin"), it.number("x", .5f, -100000f, 100000f), it.number("y", .5f, -100000f, 100000f), it.number("zoom", 1f, .1f, 5f)) },
        tags = note.strings("tags"),
        attachments = note.objects("attachments").map {
            NoteAttachment(it.id(), it.optString("name", "Attachment"), it.optString("path", ""), it.optString("mimeType", "application/octet-stream"),
                inkTimes = it.optObject("inkTimes")?.let { times ->
                    times.keys().associateWith { id -> times.optLong(id).coerceAtLeast(0) }
                }.orEmpty(), transcript = it.optString("transcript", ""))
        },
    ).let { if (it.infiniteCanvas && it.canvasVersion == 0) migrateInfiniteCanvas(it) else it }

    private fun JObject.id() = optString("id", "").ifBlank { newId() }
    private fun JObject.layer() = optString("layerId", "ink").ifBlank { "ink" }
    private fun JObject.unit(key: String, default: Float = 0f) = number(key, default, 0f, 1f)
    private fun JObject.coordinate(key: String, note: JObject, default: Float = 0f) =
        if (note.optBoolean("infiniteCanvas", false)) number(key, default, -100000f, 100000f) else unit(key, default)
    private fun JObject.number(key: String, default: Float, min: Float, max: Float): Float =
        finite(optDouble(key, default.toDouble()).toFloat(), default).coerceIn(min, max)
    private fun finite(value: Float, default: Float = 0f) = if (value.isFinite()) value else default
    private fun JObject.objects(key: String): List<JObject> {
        if (!has(key)) return emptyList()
        val items = getArray(key)
        return List(items.length) { items.getObject(it) }
    }
    private fun JObject.strings(key: String): List<String> {
        if (!has(key)) return emptyList()
        val items = getArray(key)
        return List(items.length) { items.getString(it) }.filter { it.isNotBlank() }.distinct()
    }
}
