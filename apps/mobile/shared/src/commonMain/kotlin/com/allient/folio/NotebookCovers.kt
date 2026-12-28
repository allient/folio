package com.allient.folio

/**
 * Notebook covers ([Notebook.cover]). A cover is stored as an id: a cloth colour (one of [CLOTHS] or "#RRGGBB") or one of
 * Folio's own drawings, "art:<name>", drawn by `drawCoverArt`. A picture of the person's own is a file ([Notebook.coverImage]).
 * In the screens both are one text, the choice: an id, or [OWN] and the file.
 */
object NotebookCovers {
    /** Height / width of every cover: a book standing on a shelf, whatever the shape of its pages. */
    const val SHAPE = 1.4142f
    const val OWN = "own:"
    private const val ART = "art:"
    private const val MAX_ID = 40

    /** The first six are the folder colours, by name; the rest are written as they are. */
    val CLOTHS = listOf("sage", "blue", "lavender", "rose", "peach", "sand", "#1F7F8C", "#3E7CC9", "#6B5BB5", "#C2487E", "#6B4A35", "#3E4347",
        "#ADCDBD", "#AECFF4", "#C5BCEC", "#EDB7C7", "#F1C3A5", "#E9D48E")

    /** The shelves in the order shown; "own" is the person's own pictures. */
    val shelves = listOf("own", "general", "colour", "art", "illustration", "nature", "food", "learn", "planner", "write", "work", "medical", "design", "code", "architecture", "teaching", "science", "music")

    /** [shelves] with the shelf of the person's field first after their own, as the paper templates do. */
    fun shelves(profession: String): List<String> {
        val field = Professions.byId(profession)?.shelf?.lowercase()?.takeIf { it in shelves } ?: return shelves
        return listOf("own", field) + shelves.filter { it != "own" && it != field }
    }

    /** Details of paintings and prints in the public domain (CC0, Cleveland Museum of Art), in `files/covers`; see docs/features/notebook-covers.md. */
    val PAINTINGS = listOf("poplars", "fuji", "bouquet", "sea-cliff", "rain-bridge", "roses", "garden-house", "twilight", "plane-trees", "water-lilies", "fire-sky", "spring-flowers")

    private val art = mapOf(
        "general" to listOf("linen", "kraft", "stripes", "dots", "gingham", "composition"),
        "food" to listOf("strawberries", "citrus", "avocado", "coffee", "watermelon", "cherries", "pineapples", "olives", "apples", "breakfast", "toast", "snacks"),
        "nature" to listOf("mountains", "waves", "leaves", "desert", "night", "meadow"),
        "art" to PAINTINGS + listOf("shapes", "cutouts", "terrazzo", "arches", "blocks", "brushwork"),
        "illustration" to listOf("cat-nap", "cat-read", "cat-work", "cat-music", "cat-write", "cat-coffee", "cat", "rocket", "balloon", "whale", "planet", "plant"),
        "learn" to listOf("books", "pencils", "lightbulb", "backpack", "graduation", "owl", "ruler-set", "paper-planes"),
        "planner" to listOf("calendar", "checklist", "clock", "week", "sun-moon", "hourglass", "goal", "moon-phases"),
        "write" to listOf("nib", "typewriter", "letters", "quill", "ink-bottle", "open-book", "speech-bubbles", "book-spines"),
        "work" to listOf("briefcase", "chart", "sticky-wall", "skyline", "desk", "donut-chart", "gears", "team"),
        "medical" to listOf("heartbeat", "stethoscope", "pills", "lungs", "brain", "bandages", "teeth", "first-aid"),
        "design" to listOf("swatches", "bezier", "wireframe", "palette", "golden-spiral", "layer-stack", "tiles", "colour-wheel"),
        "code" to listOf("braces", "code-lines", "branches", "terminal", "robot", "circuit", "key-caps", "pixel-heart", "neural-net", "ai-chat", "ai-mind", "cloud", "headset", "drone", "satellite"),
        "architecture" to listOf("blueprint", "facade", "isometric", "compass", "columns", "stairs", "bridge", "house"),
        "teaching" to listOf("blackboard", "globe", "abacus", "school", "pencil-cup", "gold-stars", "school-bus", "puzzle"),
        "science" to listOf("flask", "atom", "helix", "microscope", "molecules", "orbits", "magnet", "cells", "galaxy", "planets", "black-hole", "telescope", "earth-layers", "volcano", "crystals", "strata", "contours", "cradle", "prism"),
        "music" to listOf("vinyl", "score", "piano", "guitar", "headphones", "cassette", "equalizer", "drums"),
    )

    fun onShelf(shelf: String): List<String> = if (shelf == "colour") CLOTHS else art[shelf].orEmpty().map { ART + it }

    val all: List<String> get() = shelves.flatMap(::onShelf)

    /** The name of the drawing in [cover], or null when it is a colour. */
    fun artOf(cover: String): String? = cover.takeIf { it.startsWith(ART) }?.removePrefix(ART)

    /**
     * [value] as it is kept: anything that is no cover is "". A drawing this version does not know stays, so that saving
     * the note here does not take it away from the version that does; it is drawn as plain cloth.
     */
    fun stored(value: String): String = when {
        value in CLOTHS -> value
        PagePaper.isHex(value) -> value.uppercase()
        value.length <= MAX_ID && value.startsWith(ART) && value.length > ART.length && value.drop(ART.length).all { it in 'a'..'z' || it in '0'..'9' || it == '-' } -> value
        else -> ""
    }

    /** The choice a note shows now; see [with]. */
    fun choiceOf(note: Notebook): String = choice(note.cover, note.coverImage)
    fun choice(cover: String, image: String): String = if (image.isNotEmpty()) OWN + image else cover
    fun ownImage(choice: String): String? = choice.takeIf { it.startsWith(OWN) }?.removePrefix(OWN)?.takeIf { it.isNotEmpty() }
}

/** This note with the cover [choice]; an own picture must already be the note's own copy. */
fun Notebook.withCover(choice: String): Notebook = NotebookCovers.ownImage(choice).let { image ->
    copy(cover = if (image == null) NotebookCovers.stored(choice) else "", coverImage = image.orEmpty())
}
