package com.allient.folio

import kotlin.math.PI
import kotlin.math.sin

/** Flowchart symbols and software diagram pieces (UML, systems, devices). */
internal object WorkStampsFlow {
    private const val F = Stamps.FLOWCHART
    private const val S = Stamps.SOFTWARE

    val flowchart: List<Stamps.Stamp> = with(WorkDraw) {
        listOf(
            stamp("process", F) { rect(8f, 28f, 84f, 44f) },
            stamp("terminator", F) { roundRect(6f, 30f, 88f, 40f, 20f) },
            stamp("decision", F) { shape(50f, 12f, 92f, 50f, 50f, 88f, 8f, 50f) },
            stamp("data", F) { shape(24f, 28f, 94f, 28f, 76f, 72f, 6f, 72f) },
            stamp("database", F) {
                ellipse(50f, 22f, 30f, 9f); line(20f, 22f, 20f, 78f); line(80f, 22f, 80f, 78f); arc(50f, 78f, 30f, 9f, 0f, 180f)
            },
            stamp("document", F) {
                val wave = FloatArray(50) { i ->
                    val x = 90f - 80f * (i / 2) / 24f
                    if (i % 2 == 0) x else 72f - 8f * sin(2.0 * PI * (90f - x) / 80f).toFloat()
                }
                shape(*join(floatArrayOf(10f, 72f, 10f, 22f, 90f, 22f), wave))
            },
            stamp("subroutine", F) { rect(8f, 28f, 84f, 44f); line(18f, 28f, 18f, 72f); line(82f, 28f, 82f, 72f) },
            stamp("connector", F) { circle(50f, 50f, 26f) },
            stamp("manual-input", F) { shape(8f, 42f, 92f, 24f, 92f, 76f, 8f, 76f) },
            stamp("delay", F) { shape(*join(floatArrayOf(10f, 74f, 10f, 26f), arcPts(62f, 50f, 28f, 24f, -90f, 90f, 24))) },
        )
    }

    val software: List<Stamps.Stamp> = with(WorkDraw) {
        listOf(
            stamp("uml-class", S) {
                rect(16f, 8f, 68f, 84f); line(16f, 26f, 84f, 26f); line(16f, 56f, 84f, 56f)
                line(36f, 17f, 64f, 17f)
                line(23f, 35f, 66f, 35f); line(23f, 43f, 58f, 43f)
                line(23f, 65f, 72f, 65f); line(23f, 73f, 62f, 73f); line(23f, 81f, 68f, 81f)
            },
            stamp("uml-interface", S) {
                circle(20f, 50f, 12f); line(32f, 50f, 50f, 50f)
                rect(50f, 24f, 44f, 52f); line(50f, 40f, 94f, 40f)
                line(60f, 32f, 84f, 32f); line(57f, 50f, 86f, 50f); line(57f, 58f, 80f, 58f); line(57f, 66f, 84f, 66f)
            },
            stamp("lifeline", S) {
                rect(22f, 6f, 56f, 20f); line(36f, 16f, 64f, 16f)
                dashed(50f, 26f, 50f, 44f); rect(45f, 44f, 10f, 30f); dashed(50f, 74f, 50f, 94f)
            },
            stamp("actor", S) {
                circle(50f, 18f, 11f); line(50f, 29f, 50f, 62f); line(26f, 42f, 74f, 42f); line(30f, 92f, 50f, 62f, 70f, 92f)
            },
            stamp("state", S) {
                roundRect(10f, 24f, 80f, 52f, 14f); line(10f, 42f, 90f, 42f)
                line(36f, 33f, 64f, 33f); line(22f, 54f, 74f, 54f); line(22f, 63f, 60f, 63f)
            },
            stamp("initial-state", S) {
                circle(50f, 50f, 24f); hatch(circlePts(50f, 50f, 24f), gap = 3f)
            },
            stamp("final-state", S) {
                circle(50f, 50f, 32f); circle(50f, 50f, 20f); hatch(circlePts(50f, 50f, 20f), gap = 3f)
            },
            stamp("server", S) {
                rect(22f, 6f, 56f, 88f); line(22f, 35f, 78f, 35f); line(22f, 64f, 78f, 64f)
                for (top in listOf(6f, 35f, 64f)) {
                    dot(31f, top + 14.5f, 2f); dot(38f, top + 14.5f, 2f)
                    line(48f, top + 11f, 70f, top + 11f); line(48f, top + 18f, 70f, top + 18f)
                }
            },
            stamp("db-server", S) {
                ellipse(50f, 16f, 30f, 8f); line(20f, 16f, 20f, 80f); line(80f, 16f, 80f, 80f)
                arc(50f, 37f, 30f, 8f, 0f, 180f); arc(50f, 58f, 30f, 8f, 0f, 180f); arc(50f, 80f, 30f, 8f, 0f, 180f)
                dot(70f, 50f, 1.6f); dot(70f, 71f, 1.6f); dot(70f, 29f, 1.6f)
            },
            stamp("cloud", S) {
                shape(*cloudPts(listOf(
                    floatArrayOf(24f, 62f, 14f), floatArrayOf(38f, 46f, 15f), floatArrayOf(59f, 40f, 19f), floatArrayOf(78f, 60f, 16f),
                ), ring = false))
            },
            stamp("user", S) {
                circle(50f, 28f, 16f)
                shape(*arcPts(50f, 92f, 34f, 32f, 180f, 360f, 24))
                line(42f, 60.9f, 50f, 72f, 58f, 60.9f)
            },
            stamp("queue", S) {
                line(18f, 38f, 82f, 38f); line(18f, 72f, 82f, 72f)
                ellipse(82f, 55f, 7f, 17f); arc(18f, 55f, 7f, 17f, 90f, 270f)
                for (x in listOf(34f, 50f, 66f)) arc(x, 55f, 7f, 17f, -90f, 90f)
                arrow(30f, 22f, 70f, 22f, 6f)
            },
            stamp("load-balancer", S) {
                roundRect(28f, 8f, 44f, 24f, 4f)
                arrow(38f, 16f, 62f, 16f, 4f); arrow(62f, 24f, 38f, 24f, 4f)
                arrow(44f, 32f, 18f, 70f, 5f); arrow(50f, 32f, 50f, 70f, 5f); arrow(56f, 32f, 82f, 70f, 5f)
                rect(8f, 72f, 20f, 18f); rect(40f, 72f, 20f, 18f); rect(72f, 72f, 20f, 18f)
            },
            stamp("phone-device", S) {
                roundRect(28f, 6f, 44f, 88f, 8f); rect(32f, 16f, 36f, 64f); line(45f, 11f, 55f, 11f); circle(50f, 87f, 3f)
            },
            stamp("browser-window", S) {
                roundRect(6f, 14f, 88f, 72f, 4f); line(6f, 28f, 94f, 28f)
                dot(13f, 21f, 1.8f); dot(19f, 21f, 1.8f); dot(25f, 21f, 1.8f)
                roundRect(32f, 17f, 54f, 8f, 4f)
                rect(14f, 36f, 30f, 24f); line(52f, 38f, 86f, 38f); line(52f, 46f, 80f, 46f); line(52f, 54f, 84f, 54f)
                line(14f, 68f, 86f, 68f); line(14f, 76f, 70f, 76f)
            },
            stamp("api-gateway", S) {
                roundRect(36f, 12f, 28f, 76f, 4f)
                line(47f, 41f, 41f, 50f, 47f, 59f); line(53f, 41f, 59f, 50f, 53f, 59f)
                for (y in listOf(26f, 50f, 74f)) { arrow(6f, y, 34f, y, 5f); arrow(66f, y, 94f, y, 5f) }
            },
            stamp("cache", S) {
                ellipse(50f, 22f, 34f, 9f); line(16f, 22f, 16f, 76f); line(84f, 22f, 84f, 76f); arc(50f, 76f, 34f, 9f, 0f, 180f)
                shape(56f, 36f, 40f, 59f, 50f, 59f, 44f, 78f, 62f, 53f, 52f, 53f, 60f, 36f)
            },
            stamp("container", S) {
                rect(6f, 26f, 88f, 50f); line(6f, 32f, 94f, 32f); line(6f, 70f, 94f, 70f)
                for (i in 1..9) line(6f + i * 8.8f, 36f, 6f + i * 8.8f, 66f)
            },
        )
    }
}
