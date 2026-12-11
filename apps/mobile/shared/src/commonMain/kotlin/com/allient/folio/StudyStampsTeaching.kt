package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Teaching stamps: marks and rewards for checking work. */
internal object StudyStampsTeaching {
    private const val G = Stamps.TEACHING

    /** The classic heart curve, 84 wide, its cusp at the top and point at the bottom. */
    private val heart: FloatArray = traced(71) { t ->
        val a = 2.0 * PI * t * 71 / 72
        val s = sin(a)
        val x = 16 * s * s * s
        val y = 13 * cos(a) - 5 * cos(2 * a) - 2 * cos(3 * a) - cos(4 * a)
        (50 + x * 2.6).toFloat() to (43 - y * 2.6).toFloat()
    }

    val all: List<Stamps.Stamp> = listOf(
        stamp("star", G) { polygon(starPoints(50f, 54f, 46f, 19f)) },
        stamp("tick", G) { shape(5f, 54f, 16f, 43f, 36f, 62f, 83f, 12f, 95f, 23f, 36f, 85f) },
        stamp("plus-tick", G) {
            shape(4f, 62f, 14f, 52f, 32f, 70f, 62f, 34f, 72f, 43f, 32f, 90f)
            shape(78f, 7f, 86f, 7f, 86f, 18f, 96f, 18f, 96f, 26f, 86f, 26f, 86f, 37f, 78f, 37f, 78f, 26f, 68f, 26f, 68f, 18f, 78f, 18f)
        },
        stamp("smiley", G) {
            circle(50f, 50f, 45f)
            ellipse(35f, 37f, 4.5f, 7f); ellipse(65f, 37f, 4.5f, 7f)
            arc(50f, 50f, 28f, 26f, 22f, 158f)
            line(19f, 57f, 25f, 61f); line(81f, 57f, 75f, 61f)
        },
        stamp("thumbs-up", G) {
            rect(5f, 46f, 16f, 46f)
            curve(
                21f, 50f, 33f, 46f, 40f, 38f, 43f, 24f, 46f, 11f, 51f, 7f, 57f, 11f, 58f, 24f, 55f, 38f, 66f, 40f, 82f, 40f,
                90f, 46f, 82f, 52f, 90f, 58f, 83f, 64f, 89f, 70f, 81f, 76f, 86f, 82f, 77f, 90f, 60f, 92f, 21f, 92f,
            )
            line(83f, 52f, 70f, 52f); line(84f, 64f, 71f, 64f); line(82f, 76f, 71f, 76f)
        },
        stamp("trophy", G) {
            line(23f, 6f, 77f, 6f)
            curve(23f, 6f, 24f, 28f, 33f, 42f, 46f, 48f)
            curve(77f, 6f, 76f, 28f, 67f, 42f, 54f, 48f)
            curve(24f, 12f, 10f, 11f, 8f, 23f, 16f, 34f, 30f, 38f)
            curve(76f, 12f, 90f, 11f, 92f, 23f, 84f, 34f, 70f, 38f)
            line(46f, 48f, 46f, 62f, 38f, 70f); line(54f, 48f, 54f, 62f, 62f, 70f)
            rect(34f, 70f, 32f, 9f)
            rect(27f, 79f, 46f, 14f)
            polygon(starPoints(50f, 25f, 10f, 4.2f))
        },
        stamp("medal", G) {
            shape(22f, 4f, 37f, 4f, 55f, 46f, 43f, 48f)
            shape(63f, 4f, 78f, 4f, 57f, 48f, 45f, 46f)
            circle(50f, 70f, 26f)
            circle(50f, 70f, 19f)
            polygon(starPoints(50f, 71f, 12f, 5f))
        },
        stamp("rosette", G) {
            polygon(scallops(50f, 37f, 27f, 12, 5f))
            circle(50f, 37f, 20f)
            circle(50f, 37f, 14f)
            line(35f, 60f, 25f, 94f, 31.5f, 88f, 38f, 96f, 46f, 64.5f)
            line(65f, 60f, 75f, 94f, 68.5f, 88f, 62f, 96f, 54f, 64.5f)
        },
        stamp("rocket", G) {
            turned(40f) {
                curve(40f, 74f, 40f, 40f, 42f, 22f, 50f, 4f, 58f, 22f, 60f, 40f, 60f, 74f)
                line(40f, 74f, 60f, 74f)
                circle(50f, 36f, 6.5f)
                shape(40f, 52f, 27f, 66f, 27f, 82f, 40f, 72f)
                shape(60f, 52f, 73f, 66f, 73f, 82f, 60f, 72f)
                shape(44f, 74f, 56f, 74f, 58f, 80f, 42f, 80f)
                curve(44f, 82f, 45f, 89f, 50f, 98f, 55f, 89f, 56f, 82f)
            }
        },
        stamp("lightbulb", G) {
            curve(40f, 72f, 40f, 64f, 33f, 56f, 28f, 45f, 30f, 32f, 39f, 22f, 50f, 19f, 61f, 22f, 70f, 32f, 72f, 45f, 67f, 56f, 60f, 64f, 60f, 72f)
            rect(40f, 72f, 20f, 14f)
            line(40f, 77f, 60f, 76f); line(40f, 82f, 60f, 81f)
            curve(44f, 86f, 46f, 92f, 54f, 92f, 56f, 86f)
            line(46f, 72f, 44f, 54f); line(54f, 72f, 56f, 54f)
            polyline(traced(24) { t -> 44f + 12f * t to 54f - 4f * kotlin.math.abs(sin(3f * PI.toFloat() * t)) })
            for (a in listOf(200f, 235f, 270f, 305f, 340f)) {
                val t = a * PI.toFloat() / 180f
                line(50f + 30f * cos(t), 42f + 30f * sin(t), 50f + 38f * cos(t), 42f + 38f * sin(t))
            }
        },
        stamp("heart-shape", G) { polygon(heart) },
    )
}
