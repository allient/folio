package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Science stamps: chemistry rings and bonds, glassware, physics and maths figures. */
internal object StudyStampsScience {
    private const val G = Stamps.SCIENCE
    private const val TAU = (2.0 * PI).toFloat()

    val all: List<Stamps.Stamp> = listOf(
        stamp("benzene", G) {
            polygon(regularPoints(50f, 50f, 44f, 6))
            circle(50f, 50f, 26f)
        },
        stamp("cyclohexane", G) { polygon(regularPoints(50f, 50f, 44f, 6)) },
        stamp("cyclopentane", G) { polygon(regularPoints(50f, 54f, 46f, 5)) },
        stamp("single-bond", G) { line(10f, 50f, 90f, 50f) },
        stamp("double-bond", G) { line(10f, 43f, 90f, 43f); line(10f, 57f, 90f, 57f) },
        stamp("triple-bond", G) { line(10f, 38f, 90f, 38f); line(10f, 50f, 90f, 50f); line(10f, 62f, 90f, 62f) },
        stamp("beaker", G) {
            line(15f, 6f, 21f, 12f, 21f, 88f)
            arc(27f, 88f, 6f, 6f, 180f, 90f)
            line(27f, 94f, 73f, 94f)
            arc(73f, 88f, 6f, 6f, 90f, 0f)
            line(79f, 88f, 79f, 10f, 82f, 7f)
            for (i in 0 until 4) line(21f, 30f + 16f * i, if (i % 2 == 0) 33f else 28f, 30f + 16f * i)
            line(21f, 50f, 79f, 50f)
        },
        stamp("erlenmeyer-flask", G) {
            line(38f, 5f, 62f, 5f)
            line(42f, 5f, 42f, 34f, 13f, 87f, 17f, 94f, 83f, 94f, 87f, 87f, 58f, 34f, 58f, 5f)
            line(24.8f, 66f, 75.2f, 66f)
        },
        stamp("test-tube", G) {
            turned(20f) {
                ellipse(50f, 8f, 14f, 3f)
                line(38f, 8f, 38f, 76f); line(62f, 8f, 62f, 76f)
                arc(50f, 76f, 12f, 12f, 180f, 0f)
                line(38f, 54f, 62f, 54f)
            }
        },
        stamp("round-flask", G) {
            arc(50f, 64f, 30f, 30f, 281.5f, 618.5f)
            line(44f, 34.6f, 44f, 8f); line(56f, 34.6f, 56f, 8f)
            ellipse(50f, 7f, 8.5f, 2.5f)
            line(20.6f, 70f, 79.4f, 70f)
        },
        stamp("funnel", G) {
            ellipse(50f, 13f, 41f, 6.5f)
            line(9f, 13f, 44f, 58f, 44f, 90f)
            line(91f, 13f, 56f, 58f, 56f, 95f)
            line(44f, 90f, 56f, 95f)
        },
        stamp("burette", G) {
            ellipse(50f, 4f, 7f, 2f)
            line(43f, 4f, 43f, 72f); line(57f, 4f, 57f, 72f)
            for (i in 0 until 10) line(43f, 10f + 6f * i, if (i % 2 == 0) 50f else 47f, 10f + 6f * i)
            rect(40f, 72f, 20f, 8f)
            line(28f, 76f, 40f, 76f); line(60f, 76f, 72f, 76f)
            rect(24f, 73f, 4f, 6f); rect(72f, 73f, 4f, 6f)
            line(45f, 80f, 48.5f, 96f, 51.5f, 96f, 55f, 80f)
        },
        stamp("bunsen-burner", G) {
            shape(22f, 95f, 78f, 95f, 69f, 87f, 31f, 87f)
            line(43f, 87f, 43f, 40f); line(57f, 87f, 57f, 40f)
            line(41f, 40f, 59f, 40f)
            rect(41f, 64f, 18f, 9f)
            ellipse(50f, 68.5f, 3.5f, 2.2f)
            line(16f, 78f, 43f, 78f); line(16f, 84f, 43f, 84f)
            curve(43f, 38f, 38f, 28f, 42f, 17f, 50f, 3f, 58f, 17f, 62f, 28f, 57f, 38f)
            curve(46.5f, 38f, 45f, 30f, 50f, 18f, 55f, 30f, 53.5f, 38f)
        },
        stamp("atom", G) {
            filled(ellipsePoints(50f, 50f, 7f, 7f, steps = 20), gap = 2.4f)
            circle(50f, 50f, 20f); circle(50f, 50f, 32f); circle(50f, 50f, 44f)
            for ((r, a) in listOf(20f to 300f, 20f to 120f, 32f to 20f, 32f to 160f, 32f to 250f, 44f to 205f, 44f to 70f, 44f to 330f)) {
                val t = a * PI.toFloat() / 180f
                solidDot(50f + r * cos(t), 50f + r * sin(t), 3f)
            }
        },
        stamp("magnet", G) {
            line(86f, 8f, 86f, 50f); arc(50f, 50f, 36f, 36f, 0f, 180f); line(14f, 50f, 14f, 8f)
            line(68f, 8f, 68f, 50f); arc(50f, 50f, 18f, 18f, 0f, 180f); line(32f, 50f, 32f, 8f)
            line(14f, 8f, 32f, 8f); line(68f, 8f, 86f, 8f)
            line(14f, 24f, 32f, 24f); line(68f, 24f, 86f, 24f)
            hatch(rectPoints(14f, 8f, 18f, 16f), gap = 3.5f)
        },
        stamp("convex-lens", G) {
            arc(124.67f, 50f, 86.67f, 86.67f, 149.5f, 210.5f)
            arc(-24.67f, 50f, 86.67f, 86.67f, -30.5f, 30.5f)
            dashed(2f, 50f, 98f, 50f)
            line(2f, 30f, 50f, 30f, 92f, 50f)
            line(2f, 70f, 50f, 70f, 92f, 50f)
            solidDot(92f, 50f, 1.8f)
        },
        stamp("concave-lens", G) {
            line(30f, 6f, 70f, 6f); line(30f, 94f, 70f, 94f)
            arc(-44.67f, 50f, 86.67f, 86.67f, -30.5f, 30.5f)
            arc(144.67f, 50f, 86.67f, 86.67f, 149.5f, 210.5f)
            line(2f, 30f, 50f, 30f, 96f, 8f)
            line(2f, 70f, 50f, 70f, 96f, 92f)
            dashed(50f, 30f, 10f, 50f, 50f, 70f)
            solidDot(10f, 50f, 1.8f)
        },
        stamp("prism", G) {
            shape(50f, 8f, 90f, 82f, 10f, 82f)
            line(2f, 58f, 30f, 45f)
            line(30f, 45f, 66f, 38f)
            for (i in 0 until 4) line(66f, 38f, 98f, 46f + 8f * i)
        },
        stamp("spring", G) {
            line(24f, 8f, 76f, 8f)
            for (i in 0 until 7) line(28f + 7f * i, 8f, 32f + 7f * i, 3f)
            line(50f, 8f, 50f, 14f)
            polyline(traced(96) { t -> 50f + 17f * sin(TAU * 6f * t) to 9f + 52f * t + 5f * cos(TAU * 6f * t) })
            line(50f, 66f, 50f, 72f)
            rect(33f, 72f, 34f, 24f)
        },
        stamp("axes-3d", G) {
            arrow(38f, 62f, 38f, 4f, 6f)
            arrow(38f, 62f, 96f, 62f, 6f)
            arrow(38f, 62f, 6f, 94f, 6f)
        },
        stamp("axes-2d", G) {
            arrow(6f, 76f, 96f, 76f, 6f)
            arrow(22f, 94f, 22f, 4f, 6f)
            for (i in 1..4) { line(22f + 15f * i, 74f, 22f + 15f * i, 78f); line(20f, 76f - 14f * i, 24f, 76f - 14f * i) }
        },
        stamp("sine-wave", G) {
            arrow(4f, 50f, 97f, 50f, 5f)
            arrow(8f, 94f, 8f, 4f, 5f)
            polyline(traced(64) { t -> 8f + 84f * t to 50f - 32f * sin(TAU * t) })
        },
        stamp("unit-circle", G) {
            arrow(3f, 50f, 97f, 50f, 5f)
            arrow(50f, 97f, 50f, 3f, 5f)
            circle(50f, 50f, 36f)
            line(50f, 50f, 77.6f, 26.9f)
            dashed(77.6f, 26.9f, 77.6f, 50f)
            arc(50f, 50f, 11f, 11f, -40f, 0f)
            solidDot(77.6f, 26.9f, 1.8f)
        },
        stamp("right-triangle", G) {
            shape(10f, 88f, 92f, 88f, 10f, 12f)
            line(10f, 77f, 21f, 77f, 21f, 88f)
            arc(92f, 88f, 17f, 17f, 180f, 222.8f)
        },
    )
}
