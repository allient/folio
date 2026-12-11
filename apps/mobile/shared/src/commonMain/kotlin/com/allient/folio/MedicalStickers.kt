package com.allient.folio

/**
 * Line-drawn anatomy outlines offered as stickers, original to Folio. Each is a few strokes in a 100 x 100 box, drawn as
 * smooth curves through the points ([smoothed]); the host draws them into a transparent picture like an emoji sticker, so
 * a note stores an ordinary image and nothing in the notebook format changes.
 */
object AnatomyDiagrams {
    /** One line of a diagram: points as x, y pairs; [closed] joins the last point back to the first; [dashed] for hidden lines. */
    class Stroke(val points: FloatArray, val closed: Boolean = false, val dashed: Boolean = false)

    /** A diagram: its id (stored in the sticker picker only, never in notes), strokes and dots (x, y, radius). */
    class Diagram(val id: String, val strokes: List<Stroke>, val dots: List<Triple<Float, Float, Float>> = emptyList())

    /** The id prefix the sticker picker uses for diagrams, beside plain emoji. */
    const val PREFIX = "diagram:"

    private fun open(vararg p: Float) = Stroke(p)
    private fun closed(vararg p: Float) = Stroke(p, closed = true)
    private fun dashed(vararg p: Float) = Stroke(p, dashed = true)

    /** The outer line of a standing body seen from the front or back, arms a little away from the sides. */
    private val bodyLeft = floatArrayOf(
        47f, 16.5f, 46.5f, 20f, 38f, 21.5f, 32.5f, 24.5f, 30f, 31f, 27.5f, 44f, 25f, 56f,
        23f, 60.5f, 24f, 63.5f, 26.5f, 62.5f, 27.8f, 57.5f, 30f, 46f, 32.5f, 37f, 34.5f, 34f,
        35f, 41f, 34f, 48f, 35.5f, 56f, 36.2f, 70f, 37f, 84f, 37f, 91.5f,
        33.5f, 94.5f, 35.5f, 96.5f, 41.5f, 96f, 42.6f, 92f, 43.2f, 84f, 45f, 70f, 48f, 58.5f, 50f, 57f,
    )

    /** [bodyLeft] mirrored about the middle and walked back up, so the two halves make one closed outline. */
    private val body: FloatArray = run {
        val half = bodyLeft
        val right = FloatArray(half.size - 2)
        // Skip the shared middle point (the crotch) and walk the left side backwards, mirrored.
        var j = 0
        for (i in (half.size / 2 - 2) downTo 0) { right[j++] = 100f - half[i * 2]; right[j++] = half[i * 2 + 1] }
        half + right
    }

    val all: List<Diagram> = listOf(
        Diagram("body-front", listOf(Stroke(body, closed = true)), listOf(Triple(50f, 9.8f, 6.4f), Triple(50f, 45f, .7f))),
        Diagram(
            "body-back",
            listOf(Stroke(body, closed = true), dashed(50f, 22f, 50f, 50f), open(50f, 51f, 50f, 56f), open(44f, 55.5f, 47f, 57f, 50f, 56f), open(56f, 55.5f, 53f, 57f, 50f, 56f)),
            listOf(Triple(50f, 9.8f, 6.4f)),
        ),
        Diagram(
            "lungs",
            listOf(
                open(50f, 6f, 50f, 30f), open(50f, 30f, 46.5f, 34f, 43f, 38f), open(50f, 30f, 53.5f, 34f, 57f, 38f),
                closed(40f, 19f, 34f, 26f, 29f, 40f, 26f, 57f, 26.5f, 72f, 31f, 78.5f, 40f, 76.5f, 46f, 72f, 47.5f, 55f, 46.5f, 38f, 43.5f, 24f),
                open(30f, 49f, 38f, 47.5f, 46.5f, 46f), open(44.5f, 32f, 36f, 48f, 28f, 66f),
                closed(60f, 19f, 56.5f, 24f, 54f, 38f, 53.5f, 50f, 56.5f, 57f, 54f, 65f, 55f, 72f, 61f, 76.5f, 70f, 78.5f, 74f, 72f, 74f, 57f, 71f, 40f, 66f, 26f),
                open(56f, 32f, 64f, 47f, 72.5f, 65f),
            ),
        ),
        Diagram(
            "heart",
            listOf(
                closed(36f, 33f, 29f, 42f, 28f, 56f, 33f, 68f, 45f, 80f, 59f, 89f, 67f, 83f, 72f, 69f, 72.5f, 53f, 67f, 41f, 58f, 34.5f, 47f, 33f),
                open(47f, 34f, 47f, 20f, 52f, 13.5f, 60f, 13f, 65f, 17f, 66f, 30f),
                open(52.5f, 34f, 52.5f, 22f, 56f, 19f, 60f, 19.5f, 60.5f, 33f),
                open(51f, 15f, 50f, 7f), open(56f, 13f, 56.5f, 5.5f), open(61f, 13.5f, 63f, 6.5f),
                open(38f, 34f, 38f, 13f), open(42f, 34f, 42f, 13f),
                open(58f, 36f, 64f, 27f, 74f, 26f), open(61f, 37f, 66f, 31f, 74f, 30.5f),
                dashed(57f, 40f, 58f, 60f, 61f, 86f),
            ),
        ),
        Diagram(
            "kidney",
            listOf(
                closed(41f, 13f, 31f, 20f, 26f, 38f, 27f, 60f, 34f, 79f, 45f, 87f, 54f, 81f, 56f, 67f, 51f, 57f, 50.5f, 46f, 55.5f, 37f, 56f, 24f, 49f, 14f),
                open(51f, 46f, 62f, 45f, 76f, 43f), open(51f, 51.5f, 62f, 52f, 76f, 51f),
                open(51.5f, 55f, 58f, 62f, 63f, 75f, 64f, 95f),
                closed(46f, 42f, 39f, 46f, 38f, 53f, 42f, 58f, 49f, 55f, 49f, 46f),
            ),
        ),
        Diagram(
            "tooth",
            listOf(
                closed(
                    30f, 20f, 36f, 13.5f, 44f, 18f, 50f, 13.5f, 56f, 18f, 64f, 13.5f, 70f, 20f, 72f, 35f, 68f, 48f, 66f, 70f, 62f, 86f,
                    57f, 88f, 54f, 70f, 50f, 58f, 46f, 70f, 43f, 88f, 38f, 86f, 34f, 70f, 32f, 48f, 28f, 35f,
                ),
                dashed(31f, 44f, 50f, 45.5f, 69f, 44f),
                closed(44f, 30f, 41f, 42f, 43f, 52f, 50f, 50f, 57f, 52f, 59f, 42f, 56f, 30f, 50f, 32f),
            ),
        ),
    )

    val ids: List<String> = all.map { it.id }

    fun byId(id: String): Diagram? = all.firstOrNull { it.id == id.removePrefix(PREFIX) }

    /**
     * A smooth curve through [stroke]'s points as path commands: quadratic segments that pass through each midpoint and bend
     * at each point, so the curve stays inside the points' hull. Each command is "M x y", "Q cx cy x y", "L x y" or "Z".
     */
    fun smoothed(stroke: Stroke): List<FloatArray> {
        val p = stroke.points; val n = p.size / 2
        if (n < 2) return emptyList()
        fun mid(a: Int, b: Int) = floatArrayOf((p[a * 2] + p[b * 2]) / 2f, (p[a * 2 + 1] + p[b * 2 + 1]) / 2f)
        val out = mutableListOf<FloatArray>()
        if (n == 2) { out += floatArrayOf(MOVE, p[0], p[1]); out += floatArrayOf(LINE, p[2], p[3]); return out }
        if (stroke.closed) {
            val start = mid(n - 1, 0)
            out += floatArrayOf(MOVE, start[0], start[1])
            for (i in 0 until n) { val m = mid(i, (i + 1) % n); out += floatArrayOf(QUAD, p[i * 2], p[i * 2 + 1], m[0], m[1]) }
            out += floatArrayOf(CLOSE)
        } else {
            out += floatArrayOf(MOVE, p[0], p[1])
            for (i in 1 until n - 1) { val m = mid(i, i + 1); out += floatArrayOf(QUAD, p[i * 2], p[i * 2 + 1], m[0], m[1]) }
            out += floatArrayOf(LINE, p[(n - 1) * 2], p[(n - 1) * 2 + 1])
        }
        return out
    }

    const val MOVE = 0f
    const val LINE = 1f
    const val QUAD = 2f
    const val CLOSE = 3f
}

/**
 * Shorthand that clinical notes use, offered as one-tap symbols in the text box editor: changes and direction, sex, none,
 * prescription, and the Latin abbreviations written with a bar (c̄ with, s̄ without, ā before, p̄ after, q̄ every, x̄ except).
 */
object ClinicalSymbols {
    val all: List<String> = listOf(
        "↑", "↓", "→", "←", "↔", "Δ", "℞", "Ø", "♂", "♀", "±", "≈", "≠", "≤", "≥", "°", "µ", "×", "∴", "∵", "~",
        "⊕", "⊖", "✓", "½", "¼", "c̄", "s̄", "ā", "p̄", "q̄", "x̄",
    )

    /** [text] with [symbol] put in place of the selection [start]..[end]; returns the new text and the caret after the symbol. */
    fun insert(text: String, start: Int, end: Int, symbol: String): Pair<String, Int> {
        val a = minOf(start, end).coerceIn(0, text.length); val b = maxOf(start, end).coerceIn(0, text.length)
        return (text.substring(0, a) + symbol + text.substring(b)) to a + symbol.length
    }
}
