package com.allient.folio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Architecture plan symbols (walls, doors, furniture, fixtures, annotation marks) and a few elevation figures. */
internal object WorkStampsArchitecture {
    private const val A = Stamps.ARCHITECTURE

    /** A cut wall piece: outline and hatching. */
    private fun StampBuilder.wallPiece(x: Float, y: Float, w: Float, h: Float) = with(WorkDraw) {
        rect(x, y, w, h); hatch(rectPts(x, y, w, h), gap = 3.5f)
    }

    val all: List<Stamps.Stamp> = with(WorkDraw) {
        listOf(
            stamp("wall", A) { rect(6f, 40f, 88f, 20f); hatch(rectPts(6f, 40f, 88f, 20f), gap = 5f) },
            stamp("door", A) {
                wallPiece(4f, 72f, 16f, 8f); wallPiece(80f, 72f, 16f, 8f)
                rect(20f, 16f, 4f, 60f); arc(20f, 76f, 60f, 60f, -90f, 0f)
            },
            stamp("double-door", A) {
                wallPiece(2f, 72f, 12f, 8f); wallPiece(86f, 72f, 12f, 8f)
                rect(14f, 40f, 3f, 36f); arc(14f, 76f, 36f, 36f, -90f, 0f)
                rect(83f, 40f, 3f, 36f); arc(86f, 76f, 36f, 36f, 180f, 270f)
            },
            stamp("sliding-door", A) {
                wallPiece(4f, 44f, 16f, 12f); wallPiece(80f, 44f, 16f, 12f)
                rect(20f, 44f, 34f, 5f); rect(46f, 51f, 34f, 5f)
                arrow(30f, 34f, 46f, 34f, 4f); arrow(70f, 66f, 54f, 66f, 4f)
            },
            stamp("window", A) {
                wallPiece(4f, 42f, 18f, 16f); wallPiece(78f, 42f, 18f, 16f)
                rect(22f, 42f, 56f, 16f); line(22f, 48f, 78f, 48f); line(22f, 52f, 78f, 52f)
            },
            stamp("stairs", A) {
                rect(22f, 6f, 56f, 88f)
                for (i in 1..10) line(22f, 6f + i * 8f, 78f, 6f + i * 8f)
                circle(50f, 88f, 2f); arrow(50f, 86f, 50f, 12f, 7f)
            },
            stamp("bed", A) {
                rect(24f, 6f, 52f, 88f); roundRect(31f, 11f, 38f, 15f, 4f)
                line(24f, 34f, 76f, 34f); line(58f, 34f, 76f, 52f)
            },
            stamp("double-bed", A) {
                rect(10f, 6f, 80f, 88f); roundRect(15f, 11f, 32f, 15f, 4f); roundRect(53f, 11f, 32f, 15f, 4f)
                line(10f, 34f, 90f, 34f); line(70f, 34f, 90f, 54f)
            },
            stamp("sofa", A) {
                roundRect(6f, 24f, 88f, 14f, 3f); roundRect(6f, 38f, 13f, 38f, 3f); roundRect(81f, 38f, 13f, 38f, 3f)
                for (i in 0..2) roundRect(19f + i * 20.67f, 38f, 20.67f, 34f, 2f)
            },
            stamp("armchair", A) {
                roundRect(16f, 16f, 68f, 16f, 4f); roundRect(16f, 32f, 15f, 50f, 4f); roundRect(69f, 32f, 15f, 50f, 4f)
                roundRect(31f, 32f, 38f, 44f, 4f)
            },
            stamp("dining-table", A) {
                rect(20f, 32f, 60f, 36f)
                for (x in listOf(28f, 56f)) {
                    roundRect(x, 16f, 16f, 13f, 2f); line(x, 20f, x + 16f, 20f)
                    roundRect(x, 71f, 16f, 13f, 2f); line(x, 80f, x + 16f, 80f)
                }
                roundRect(4f, 42f, 13f, 16f, 2f); line(8f, 42f, 8f, 58f)
                roundRect(83f, 42f, 13f, 16f, 2f); line(92f, 42f, 92f, 58f)
            },
            stamp("desk", A) {
                rect(8f, 14f, 84f, 36f); rect(34f, 20f, 32f, 5f); rect(40f, 34f, 20f, 8f)
                roundRect(37f, 56f, 26f, 24f, 4f); roundRect(35f, 82f, 30f, 7f, 3f)
            },
            stamp("toilet", A) {
                rect(28f, 8f, 44f, 16f); line(38f, 24f, 38f, 36.3f); line(62f, 24f, 62f, 36.3f)
                ellipse(50f, 60f, 19f, 28f); ellipse(50f, 63f, 12f, 19f)
            },
            stamp("sink", A) {
                roundRect(12f, 20f, 76f, 60f, 6f); ellipse(50f, 56f, 28f, 18f)
                line(50f, 26f, 50f, 42f); circle(40f, 28f, 3f); circle(60f, 28f, 3f); circle(50f, 58f, 2.5f)
            },
            stamp("bathtub", A) {
                roundRect(8f, 24f, 84f, 52f, 4f); roundRect(14f, 30f, 72f, 40f, 18f)
                circle(24f, 50f, 2.5f); line(9f, 46f, 14f, 46f); line(9f, 54f, 14f, 54f)
            },
            stamp("shower", A) {
                rect(14f, 14f, 72f, 72f); circle(50f, 50f, 4f)
                for ((x, y) in listOf(14f to 14f, 86f to 14f, 86f to 86f, 14f to 86f)) {
                    line(x, y, 50f + (x - 50f) / 36f * 2.83f, 50f + (y - 50f) / 36f * 2.83f)
                }
                arc(50f, 14f, 8f, 8f, 0f, 180f)
            },
            stamp("kitchen-hob", A) {
                rect(6f, 16f, 88f, 68f); roundRect(14f, 22f, 72f, 56f, 3f)
                circle(34f, 38f, 9f); circle(34f, 38f, 4.5f)
                circle(66f, 38f, 7f); circle(66f, 38f, 3f)
                circle(34f, 62f, 7f); circle(34f, 62f, 3f)
                circle(66f, 62f, 9f); circle(66f, 62f, 4.5f)
            },
            stamp("fridge", A) {
                rect(30f, 8f, 40f, 44f); rect(33f, 11f, 34f, 35f)
                for (a in listOf(0f, 60f, 120f)) {
                    val r = a * PI.toFloat() / 180f; val dx = 9f * cos(r); val dy = 9f * sin(r)
                    line(50f - dx, 28.5f - dy, 50f + dx, 28.5f + dy)
                }
                dashed(30f, 52f, 30f, 92f); arc(30f, 52f, 40f, 40f, 0f, 90f, dashed = true)
            },
            stamp("north-arrow", A) {
                circle(50f, 58f, 26f)
                shape(50f, 22f, 61f, 82f, 50f, 72f, 39f, 82f); line(50f, 22f, 50f, 72f)
                hatch(floatArrayOf(50f, 22f, 50f, 72f, 39f, 82f), angle = 30f, gap = 2.6f)
                line(44f, 16f, 44f, 4f, 56f, 16f, 56f, 4f)
            },
            stamp("scale-bar", A) {
                rect(6f, 46f, 88f, 10f)
                for (x in listOf(28f, 50f, 72f)) line(x, 46f, x, 56f)
                hatch(rectPts(6f, 46f, 22f, 10f), rectPts(50f, 46f, 22f, 10f), gap = 3f)
                for (x in listOf(6f, 50f, 94f)) line(x, 46f, x, 37f)
                for (x in listOf(28f, 72f)) line(x, 46f, x, 41f)
            },
            stamp("section-marker", A) {
                dashed(4f, 50f, 40f, 50f)
                circle(60f, 50f, 20f); line(40f, 50f, 80f, 50f)
                line(43.82f, 61.76f, 60f, 84f, 76.18f, 61.76f)
                hatch(join(floatArrayOf(76.18f, 61.76f, 60f, 84f, 43.82f, 61.76f), arcPts(60f, 50f, 20f, 20f, 144f, 36f, 12)), gap = 2.6f)
            },
            stamp("level-marker", A) {
                line(6f, 72f, 94f, 72f)
                shape(22f, 46f, 50f, 46f, 36f, 72f); hatch(floatArrayOf(36f, 46f, 50f, 46f, 36f, 72f), angle = 90f, gap = 2.6f)
                line(50f, 46f, 90f, 46f)
            },
            stamp("tree-plan", A) {
                val n = 120
                shape(*FloatArray(n * 2) { i ->
                    val t = (i / 2) * 2.0 * PI / n; val r = 36.0 + 6.0 * abs(sin(t * 5.0))
                    if (i % 2 == 0) (50.0 + r * cos(t)).toFloat() else (50.0 + r * sin(t)).toFloat()
                })
                circle(50f, 50f, 3.5f)
                for (k in 0 until 5) {
                    val t = (k * 72.0 + 20.0) * PI / 180.0; val c = cos(t).toFloat(); val s = sin(t).toFloat()
                    line(50f + 4f * c, 50f + 4f * s, 50f + 24f * c, 50f + 24f * s)
                    val f = (k * 72.0 + 45.0) * PI / 180.0
                    line(50f + 14f * c, 50f + 14f * s, 50f + 14f * c + 9f * cos(f).toFloat(), 50f + 14f * s + 9f * sin(f).toFloat())
                }
            },
            stamp("tree-elevation", A) {
                shape(*cloudPts(listOf(
                    floatArrayOf(70f, 46f, 16f), floatArrayOf(58f, 62f, 13f), floatArrayOf(42f, 62f, 13f), floatArrayOf(30f, 46f, 16f),
                    floatArrayOf(36f, 26f, 15f), floatArrayOf(52f, 20f, 15f), floatArrayOf(66f, 28f, 14f),
                ), ring = true))
                line(46f, 92f, 47f, 70f, 40f, 58f); line(47f, 70f, 47f, 64f)
                line(54f, 92f, 53f, 72f, 62f, 56f); line(53f, 72f, 53f, 64f)
                line(30f, 92f, 70f, 92f)
            },
            stamp("person-elevation", A) {
                circle(50f, 12f, 7f)
                shape(46f, 20f, 40f, 22f, 36f, 26f, 33f, 50f, 36f, 50f, 39f, 32f, 40f, 54f, 41f, 93f, 48f, 93f, 49f, 60f,
                    51f, 60f, 52f, 93f, 59f, 93f, 60f, 54f, 61f, 32f, 64f, 50f, 67f, 50f, 64f, 26f, 60f, 22f, 54f, 20f)
            },
            stamp("car-plan", A) {
                roundRect(28f, 4f, 44f, 92f, 12f)
                shape(33f, 30f, 67f, 30f, 63f, 40f, 37f, 40f)
                line(37f, 40f, 37f, 70f); line(63f, 40f, 63f, 70f)
                shape(37f, 70f, 63f, 70f, 66f, 80f, 34f, 80f)
                shape(28f, 32f, 22f, 31f, 22f, 37f, 28f, 37f); shape(72f, 32f, 78f, 31f, 78f, 37f, 72f, 37f)
                curve(34f, 12f, 50f, 8f, 66f, 12f)
            },
        )
    }
}
