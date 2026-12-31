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
        val title: String, val heading: String, val questions: List<Pair<String, String>>, val planetQuestion: String, val planet: String,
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
        fun asked(all: List<Pair<String, String>>, top: Float, first: Int = 1) = all.flatMapIndexed { index, (question, answer) ->
            val y = top + index * STEP
            listOf(line("${index + first}. $question", y, 20f), line(answer, y + UNDER, 22f, answers, SIDE + .05f))
        }

        val quiz = page(line(words.heading, .08f, 34f)).let { it.copy(
            texts = it.texts + line("1. ${words.planetQuestion}", .138f, 20f) + asked(words.questions, TOP, 2) + line(words.planet, .311f, 17f, 0xFFEAF0FA.toInt(), EARTH - units(words.planet) * .0065f),
            strokes = sky(),
            blocks = words.questions.indices.map { index -> cover(SIDE + .03f, TOP + index * STEP + UNDER - .031f, coverWidth(words.questions[index].second), .046f) } + cover(EARTH - EARTH_COVER / 2, .283f, EARTH_COVER, .04f)) }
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

    private const val TOP = .415f
    /** Under the bar that shows while cards are made. */
    private const val LOW = .16f
    private const val STEP = .108f
    private const val UNDER = .048f
    private const val EARTH = .385f
    private const val EARTH_COVER = .16f
    private val Closing = setOf("，", "。", "、", "”", "？", "！", "：")

    private fun cover(x: Float, y: Float, width: Float, height: Float) = InkBlock(kind = InkBlock.Cover, x = x, y = y, width = width, height = height, fill = CoverFill,
        headerRow = false, headerColumn = false, borderColor = CoverFill, z = PageOrder.INK + 1f)

    /** As wide as what is written under it, so a page of answers does not become a wall of equal bars. */
    private fun coverWidth(answer: String): Float {
        val letter = if (answer.any { it.code >= 0x2E80 }) .021f else .0155f
        return (.07f + units(answer) * letter).coerceIn(.18f, .8f)
    }

    /** The night sky at the top of the page: the Sun and the planets in their order; Earth's name under it is a card too. */
    private fun sky(): List<InkStroke> {
        val y = .24f
        fun shape(points: List<InkPoint>, color: Int, fill: Int, width: Float = 1f) = InkStroke("Fineliner", color, width, points, engine = "shape-v1", filled = fill != 0, fillColor = fill.takeIf { it != 0 })
        fun round(x: Float, radius: Float, fill: Int, at: Float = y) = shape(arc(x, at, radius, radius / RATIO, 0.0, 2 * PI, 48), fill, fill)
        val corner = .025f; val left = .06f; val right = .94f; val top = .158f; val bottom = .345f; val tall = corner / RATIO
        val panel = arc(right - corner, bottom - tall, corner, tall, 0.0, PI / 2, 8) + arc(left + corner, bottom - tall, corner, tall, PI / 2, PI, 8) +
            arc(left + corner, top + tall, corner, tall, PI, PI * 1.5, 8) + arc(right - corner, top + tall, corner, tall, PI * 1.5, PI * 2, 8)
        val stars = listOf(.25f to .14f, .34f to .158f, .44f to .137f, .5f to .272f, .57f to .143f, .66f to .27f, .68f to .15f, .78f to .138f, .83f to .262f, .9f to .16f, .27f to .262f, .13f to .28f)
        return listOf(shape(panel + panel.first(), Night, Night), shape(listOf(InkPoint(.2f, y, 1f), InkPoint(.92f, y, 1f)), 0xFF40506E.toInt(), 0)) +
            stars.mapIndexed { index, (x, at) -> round(x, if (index % 3 == 0) .0028f else .0018f, 0xFFDDE4F2.toInt(), at + .04f) } +
            listOf(round(.145f, .06f, 0xFFF5B83D.toInt()), round(.235f, .011f, 0xFFB5ADA5.toInt()), round(.3f, .019f, 0xFFE3BE86.toInt()), round(EARTH, .023f, 0xFF5B9FE3.toInt()),
                round(.465f, .015f, 0xFFD9745A.toInt()), round(.57f, .048f, 0xFFDDB28C.toInt()), round(.71f, .036f, 0xFFE8D19B.toInt()),
                shape(arc(.71f, y, .062f, .062f * .28f / RATIO, 0.0, 2 * PI, 48), 0xFFF3E6C4.toInt(), 0, 1.6f),
                round(.81f, .025f, 0xFF9FD3DB.toInt()), round(.88f, .024f, 0xFF6F92E0.toInt()))
    }

    private fun arc(x: Float, y: Float, wide: Float, tall: Float, from: Double, to: Double, steps: Int) = (0..steps).map { step ->
        val turn = from + (to - from) * step / steps
        InkPoint(x + wide * cos(turn).toFloat(), y + tall * sin(turn).toFloat(), 1f)
    }

    private val Night = 0xFF1B2745.toInt()
}
