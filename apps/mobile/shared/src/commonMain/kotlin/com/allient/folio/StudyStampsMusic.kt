package com.allient.folio

/** Music stamps: clefs, notes, rests, accidentals and a few marks. */
internal object StudyStampsMusic {
    private const val G = Stamps.MUSIC

    /** A notehead tilted like printed ones, its centre at [cx], [cy]. */
    private fun head(cx: Float, cy: Float) = ellipsePoints(cx, cy, 15f, 10.5f, -22f, steps = 28)

    /** A filled notehead with its stem up on the right, the stem's top at [top]. */
    private fun StampBuilder.blackNote(cx: Float, cy: Float, top: Float) {
        filled(head(cx, cy), gap = 2f, angle = -22f)
        line(cx + 14.2f, cy - 3f, cx + 14.2f, top)
    }

    val all: List<Stamps.Stamp> = listOf(
        stamp("treble-clef", G) {
            curve(
                53f, 61f, 56f, 54f, 48f, 47f, 35f, 52f, 31f, 64f, 40f, 75f, 56f, 76f, 68f, 66f, 65f, 51f, 54f, 41f,
                44f, 32f, 40f, 21f, 44f, 10f, 51f, 4f, 57f, 8f, 56f, 17f, 50f, 26f, 49f, 36f, 51f, 52f, 53f, 70f,
                55f, 86f, 52f, 94f, 45f, 95f, 41f, 90f,
            )
            filled(ellipsePoints(44f, 89f, 4f, 4f, steps = 16), gap = 1.8f)
        },
        stamp("bass-clef", G) {
            filled(ellipsePoints(29f, 40f, 6.5f, 6.5f, steps = 20), gap = 2f)
            curve(23f, 38f, 26f, 24f, 40f, 15f, 58f, 17f, 70f, 30f, 68f, 50f, 58f, 64f, 42f, 76f, 20f, 90f)
            solidDot(84f, 32f, 3.5f); solidDot(84f, 48f, 3.5f)
        },
        stamp("whole-note", G) {
            ellipse(50f, 50f, 32f, 21f)
            tiltedEllipse(50f, 50f, 17f, 10f, -55f)
        },
        stamp("half-note", G) {
            polygon(head(38f, 80f))
            tiltedEllipse(38f, 80f, 11f, 5f, -22f)
            line(52.2f, 77f, 52.2f, 4f)
        },
        stamp("quarter-note", G) { blackNote(38f, 80f, 4f) },
        stamp("eighth-note", G) {
            blackNote(32f, 80f, 4f)
            curve(46.2f, 4f, 49f, 16f, 60f, 26f, 70f, 38f, 70f, 52f, 64f, 64f)
            curve(46.2f, 11f, 50f, 22f, 60f, 32f, 66f, 42f, 67f, 52f, 64f, 64f)
        },
        stamp("beamed-eighths", G) {
            blackNote(22f, 82f, 18f)
            blackNote(66f, 72f, 8f)
            filled(floatArrayOf(36.2f, 18f, 80.2f, 8f, 80.2f, 18f, 36.2f, 28f), gap = 2f, angle = -12.8f)
        },
        stamp("whole-rest", G) {
            line(8f, 40f, 92f, 40f)
            filled(rectPoints(30f, 40f, 40f, 17f), gap = 2.2f, angle = 0f)
        },
        stamp("half-rest", G) {
            line(8f, 60f, 92f, 60f)
            filled(rectPoints(30f, 43f, 40f, 17f), gap = 2.2f, angle = 0f)
        },
        stamp("quarter-rest", G) {
            line(38f, 4f, 59f, 29f)
            filled(floatArrayOf(55f, 23f, 63f, 31f, 48f, 50f, 40f, 42f), gap = 2f, angle = -50f)
            line(44f, 46f, 62f, 68f)
            curve(62f, 68f, 48f, 62f, 39f, 70f, 42f, 84f, 54f, 95f)
        },
        stamp("sharp", G) {
            line(40f, 4f, 40f, 90f); line(60f, 10f, 60f, 96f)
            filled(floatArrayOf(24f, 38f, 76f, 27f, 76f, 36f, 24f, 47f), gap = 2f, angle = -12f)
            filled(floatArrayOf(24f, 66f, 76f, 55f, 76f, 64f, 24f, 75f), gap = 2f, angle = -12f)
        },
        stamp("flat", G) {
            line(34f, 4f, 34f, 95f)
            curve(34f, 62f, 46f, 50f, 62f, 50f, 68f, 60f, 60f, 76f, 34f, 95f)
            curve(34f, 67f, 46f, 57f, 57f, 58f, 59f, 66f, 52f, 78f, 34f, 91f)
        },
        stamp("natural", G) {
            line(38f, 4f, 38f, 74f); line(62f, 26f, 62f, 96f)
            filled(floatArrayOf(38f, 36f, 62f, 30f, 62f, 39f, 38f, 45f), gap = 2f, angle = -14f)
            filled(floatArrayOf(38f, 62f, 62f, 56f, 62f, 65f, 38f, 71f), gap = 2f, angle = -14f)
        },
        stamp("chord-box", G) {
            for (i in 0 until 6) line(20f + 12f * i, 18f, 20f + 12f * i, 90f)
            rect(20f, 15f, 60f, 3f)
            for (i in 1..5) line(20f, 18f + 14.4f * i, 80f, 18f + 14.4f * i)
            line(16.5f, 4.5f, 23.5f, 11.5f); line(23.5f, 4.5f, 16.5f, 11.5f)
            circle(56f, 8f, 3.2f); circle(80f, 8f, 3.2f)
            solidDot(32f, 54f, 4.5f); solidDot(44f, 39.6f, 4.5f); solidDot(68f, 25.2f, 4.5f)
        },
        stamp("repeat-sign", G) {
            for (i in 0 until 5) line(6f, 20f + 15f * i, 94f, 20f + 15f * i)
            line(70f, 20f, 70f, 80f)
            filled(rectPoints(78f, 20f, 7f, 60f), gap = 2f, angle = 90f)
            solidDot(58f, 42.5f, 3.5f); solidDot(58f, 57.5f, 3.5f)
        },
        stamp("fermata", G) {
            arc(50f, 70f, 42f, 42f, 180f, 360f)
            arc(50f, 70f, 42f, 34f, 180f, 360f)
            filled(ellipsePoints(50f, 62f, 5.5f, 5.5f, steps = 20), gap = 1.8f)
        },
        stamp("crescendo", G) { line(94f, 26f, 6f, 50f, 94f, 74f) },
    )
}
