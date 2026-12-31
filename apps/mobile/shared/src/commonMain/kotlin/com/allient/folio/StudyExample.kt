package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The example notebook of Study, "The universe": a page whose answers are cards already, a page to cover answers on, and an
 * exercise that went wrong. It is an ordinary notebook, so it can be written on, changed and deleted like any other.
 */
object StudyExample {
    /** Its words, in the language of the app. The hints name the buttons as the app does. */
    class Words(
        val title: String, val heading: String, val questions: List<Pair<String, String>>, val planet: String,
        val turn: String, val turnHint: String, val turnQuestions: List<Pair<String, String>>,
        val wrong: String, val wrongHint: String, val exercise: String, val answer: String, val solution: String,
    )

    /** The shape a review shows a portrait page in; close to that of every device, so circles look round. */
    private const val RATIO = 1.6f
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
        fun asked(all: List<Pair<String, String>>, top: Float) = all.flatMapIndexed { index, (question, answer) ->
            val y = top + index * STEP
            listOf(line("${index + 1}. $question", y, 20f), line(answer, y + UNDER, 22f, answers, SIDE + .05f))
        }

        val quiz = page(line(words.heading, .08f, 34f)).let { it.copy(
            texts = it.texts + asked(words.questions, TOP) + line(words.planet, .945f, 18f, answers, EARTH - .055f),
            strokes = planets(ink),
            blocks = words.questions.indices.map { index -> cover(SIDE + .03f, TOP + index * STEP + UNDER - .031f, .6f, .046f) } + cover(EARTH - .075f, .917f, .19f, .042f)) }
        val turn = page(line(words.turn, LOW, 34f), line(wrapped(words.turnHint), LOW + .05f, 17f, quiet)).let { it.copy(texts = it.texts + asked(words.turnQuestions, .34f)) }
        val wrong = page(line(words.wrong, LOW, 30f), line(wrapped(words.wrongHint), LOW + .05f, 17f, quiet),
            line(words.exercise, .34f, 20f), line(words.answer, .43f, 22f, red, SIDE + .05f), line(words.solution, .68f, 20f, answers))
        return Notebook(title = words.title, pages = listOf(quiz, turn, wrong))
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

    private const val TOP = .165f
    /** Under the bar that shows while cards are made. */
    private const val LOW = .16f
    private const val STEP = .125f
    private const val UNDER = .048f
    private const val EARTH = .42f
    private val Closing = setOf("，", "。", "、", "”", "？", "！", "：")

    private fun cover(x: Float, y: Float, width: Float, height: Float) = InkBlock(kind = InkBlock.Cover, x = x, y = y, width = width, height = height, fill = CoverFill,
        headerRow = false, headerColumn = false, borderColor = CoverFill, z = PageOrder.INK + 1f)

    /** The Sun and the planets in a row, in their order; Earth's name under it is a card too. */
    private fun planets(ink: Int): List<InkStroke> {
        val y = .86f
        fun round(x: Float, radius: Float, fill: Int, flat: Float = 1f) = InkStroke("Fineliner", ink, 1.4f, (0..48).map { step ->
            val turn = step / 48.0 * 2 * PI
            InkPoint(x + radius * cos(turn).toFloat(), y + radius * flat * sin(turn).toFloat() / RATIO, 1f)
        }, engine = "shape-v1", filled = fill != 0, fillColor = fill.takeIf { it != 0 })
        return listOf(round(.15f, .065f, 0xFFF5B83D.toInt()), round(.255f, .012f, 0xFFB5ADA5.toInt()), round(.33f, .02f, 0xFFE3BE86.toInt()), round(EARTH, .023f, 0xFF4B8FD6.toInt()),
            round(.5f, .016f, 0xFFD0684B.toInt()), round(.61f, .05f, 0xFFDDB28C.toInt()), round(.76f, .038f, 0xFFE8D19B.toInt()), round(.76f, .066f, 0, .28f),
            round(.87f, .026f, 0xFF9FD3DB.toInt()), round(.94f, .025f, 0xFF5B7FD0.toInt()))
    }
}
