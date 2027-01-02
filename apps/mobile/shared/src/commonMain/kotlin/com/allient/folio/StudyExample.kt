package com.allient.folio

/**
 * The example notebook of Study, "The universe": a page whose answers are cards already, a page to cover answers on, and an
 * exercise that went wrong. It is an ordinary notebook, so it can be written on, changed and deleted like any other.
 */
object StudyExample {
    /** Its words, in the language of the app. The hints name the buttons as the app does. */
    class Words(
        val title: String, val heading: String, val questions: List<Pair<String, String>>, val planetQuestion: String, val planet: String,
        val turn: String, val turnHint: String, val turnQuestions: List<Pair<String, String>>,
        val wrong: String, val wrongHint: String, val exercise: String, val answer: String, val solution: String,
    )

    private const val SIDE = .08f
    /** What fits on a line at the size of a question, counted by [units]. */
    const val LINE = 50

    fun notebook(words: Words, dark: Boolean, fontFiles: List<String> = emptyList()): Notebook {
        val paper = PagePaper.stored(NewNoteMemory().startColour(dark))
        val ink = if (dark) 0xFFE8ECEA.toInt() else 0xFF252525.toInt()
        val answers = if (dark) 0xFF8FCBB9.toInt() else 0xFF1F5FA8.toInt()
        val quiet = if (dark) 0xFFA9B5B1.toInt() else 0xFF5B6764.toInt()
        val red = if (dark) 0xFFF08A7E.toInt() else 0xFFC0392B.toInt()
        fun line(text: String, y: Float, size: Float, color: Int = ink, x: Float = SIDE) = InkText(text = text, x = x, y = y, size = size, color = color, boxWidth = .84f, fontFiles = fontFiles)
        fun page(vararg texts: InkText) = NotebookPage(paperColor = paper, texts = texts.toList())
        fun asked(all: List<Pair<String, String>>, top: Float, first: Int = 1) = all.flatMapIndexed { index, (question, answer) ->
            val y = top + index * STEP
            listOf(line("${index + first}. $question", y, 20f), line(answer, y + UNDER, 22f, answers, SIDE + .05f))
        }

        val quiz = page(line(words.heading, .08f, 34f)).let { it.copy(
            // The drawing is part of the question: locked, so solving the page again never takes it for an answer.
            layers = listOf(InkLayer(ART, words.title, locked = true)) + it.layers,
            texts = it.texts + line("1. ${words.planetQuestion}", .138f, 20f) + asked(words.questions, TOP, 2) + line(words.planet, .311f, 17f, 0xFFEAF0FA.toInt(), EARTH - units(words.planet) * .0065f),
            strokes = SolarSystemArt.strokes().map { stroke -> stroke.copy(layerId = ART) },
            blocks = words.questions.indices.map { index -> cover(SIDE + .03f, TOP + index * STEP + UNDER - .031f, coverWidth(words.questions[index].second), .046f) } + cover(EARTH - EARTH_COVER / 2, .283f, EARTH_COVER, .04f)) }
        val turn = page(line(words.turn, LOW, 34f), line(wrapped(words.turnHint), LOW + .05f, 17f, quiet)).let { it.copy(texts = it.texts + asked(words.turnQuestions, .34f)) }
        val wrong = page(line(words.wrong, LOW, 30f), line(wrapped(words.wrongHint), LOW + .05f, 17f, quiet),
            line(words.exercise, .34f, 20f), line(words.answer, .43f, 22f, red, SIDE + .05f), line(words.solution, .68f, 20f, answers))
        return Notebook(title = words.title, pages = listOf(quiz, turn, wrong))
    }

    /**
     * [note] with its planets back. They used to lie among the person's ink, so solving the page again hid them with the
     * answers of the first round. Anything else of the page stays as it is, and a note with its planets in sight is returned as it came.
     */
    fun mended(note: Notebook): Notebook {
        val page = note.pages.firstOrNull() ?: return note
        val hidden = StudyRounds.rounds(page).filterNot { it.visible }.map { it.id }.toSet()
        val art = page.strokes.filter { it.layerId in hidden && SolarSystemArt.drew(it) }.map { it.id }.toSet()
        if (art.isEmpty()) return note
        val layers = if (page.layers.any { it.id == ART }) page.layers else listOf(InkLayer(ART, note.title, locked = true)) + page.layers
        val whole = page.copy(layers = layers, strokes = page.strokes.map { if (it.id in art) it.copy(layerId = ART) else it })
        return note.copy(pages = listOf(whole) + note.pages.drop(1))
    }

    /** The example with its own cards new again, to go through it once more. */
    fun again(note: Notebook): Notebook = note.copy(pages = note.pages.mapIndexed { index, page ->
        if (index > 0) page else page.copy(blocks = page.blocks.map { if (it.kind == InkBlock.Cover) it.copy(review = "") else it }) })

    /** The page to cover answers on, while nothing is covered there. */
    fun turn(note: Notebook): NotebookPage? = note.pages.getOrNull(1)?.takeIf { page -> page.texts.isNotEmpty() && page.blocks.none { it.kind == InkBlock.Cover } }

    /** How wide [text] is, in letters; those of Chinese count twice. */
    fun units(text: String): Int = text.sumOf { if (it.code >= 0x2E80) 2.toInt() else 1.toInt() }

    /** [text] in lines that fit the page: broken at spaces, or anywhere in a script without them. */
    fun wrapped(text: String, limit: Int = LINE + 6): String {
        val lines = mutableListOf("")
        Regex("[\\u2E80-\\uFFFF]|[^\\s\\u2E80-\\uFFFF]+|\\s+").findAll(text).map { it.value }.forEach { part ->
            if (units(lines.last() + part.trimEnd()) > limit && part.isNotBlank() && part !in Closing) lines += part else lines[lines.lastIndex] += part
        }
        return lines.joinToString("\n") { it.trim() }
    }

    /** The layer of the drawing. */
    private const val ART = "example-art"
    private const val TOP = .415f
    /** Under the bar that shows while cards are made. */
    private const val LOW = .16f
    private const val STEP = .108f
    private const val UNDER = .048f
    private const val EARTH = SolarSystemArt.EARTH
    private const val EARTH_COVER = .16f
    private val Closing = setOf("，", "。", "、", "”", "？", "！", "：")

    private fun cover(x: Float, y: Float, width: Float, height: Float) = InkBlock(kind = InkBlock.Cover, x = x, y = y, width = width, height = height, fill = CoverFill,
        headerRow = false, headerColumn = false, borderColor = CoverFill, z = PageOrder.INK + 1f)

    /** As wide as what is written under it, so a page of answers does not become a wall of equal bars. */
    private fun coverWidth(answer: String): Float {
        val letter = if (answer.any { it.code >= 0x2E80 }) .021f else .0155f
        return (.07f + units(answer) * letter).coerceIn(.18f, .8f)
    }
}
