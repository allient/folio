package com.allient.folio

/** Interface wireframing: controls, screens, icons and touch gestures. Text is drawn as plain lines. */
internal object WorkStampsInterface {
    private const val I = Stamps.INTERFACE

    val all: List<Stamps.Stamp> = with(WorkDraw) {
        listOf(
            stamp("button", I) { roundRect(8f, 32f, 84f, 36f, 10f); line(32f, 50f, 68f, 50f) },
            stamp("text-field", I) {
                line(8f, 24f, 36f, 24f)
                roundRect(6f, 32f, 88f, 36f, 4f); line(16f, 50f, 54f, 50f); line(60f, 42f, 60f, 58f)
            },
            stamp("search-bar", I) {
                roundRect(6f, 32f, 88f, 36f, 18f); circle(24f, 48f, 7f); line(29f, 53f, 34f, 58f); line(42f, 50f, 78f, 50f)
            },
            stamp("toggle", I) {
                roundRect(12f, 30f, 76f, 40f, 20f); circle(68f, 50f, 14f); hatch(circlePts(68f, 50f, 14f), gap = 3.2f)
            },
            stamp("checkbox", I) { roundRect(20f, 20f, 60f, 60f, 7f); line(33f, 51f, 45f, 63f, 68f, 37f) },
            stamp("radio-button", I) { circle(50f, 50f, 30f); circle(50f, 50f, 15f); hatch(circlePts(50f, 50f, 15f), gap = 3f) },
            stamp("slider", I) {
                roundRect(8f, 46f, 42f, 8f, 4f); line(66f, 50f, 92f, 50f); circle(58f, 50f, 9f)
            },
            stamp("top-bar", I) {
                rect(4f, 34f, 92f, 32f)
                line(11f, 43f, 23f, 43f); line(11f, 50f, 23f, 50f); line(11f, 57f, 23f, 57f)
                line(32f, 50f, 60f, 50f)
                circle(72f, 48f, 4.5f); line(75.2f, 51.2f, 78.5f, 54.5f)
                dot(88f, 43f, 1.3f); dot(88f, 50f, 1.3f); dot(88f, 57f, 1.3f)
            },
            stamp("tab-bar", I) {
                rect(4f, 30f, 92f, 40f)
                val xs = floatArrayOf(15.5f, 38.5f, 61.5f, 84.5f)
                roundRect(xs[0] - 9f, 37f, 18f, 17f, 8.5f)
                xs[0].let { x -> line(x - 6f, 46f, x, 40.5f, x + 6f, 46f); line(x - 4.5f, 44.5f, x - 4.5f, 51f, x + 4.5f, 51f, x + 4.5f, 44.5f) }
                xs[1].let { x -> circle(x - 1f, 44.5f, 4f); line(x + 2f, 47.5f, x + 5f, 50.5f) }
                xs[2].let { x -> shape(*heartPts(x, 46f, .36f, 32)) }
                xs[3].let { x -> circle(x, 43f, 3.2f); arc(x, 52f, 6f, 5f, 180f, 360f) }
                for (x in xs) line(x - 6f, 61f, x + 6f, 61f)
            },
            stamp("card", I) {
                roundRect(14f, 8f, 72f, 84f, 5f); line(14f, 46f, 86f, 46f)
                line(20f, 42f, 34f, 27f, 44f, 37f, 52f, 29f, 66f, 42f); circle(74f, 20f, 4f)
                line(22f, 56f, 62f, 56f); line(22f, 65f, 78f, 65f); line(22f, 73f, 68f, 73f)
                roundRect(58f, 80f, 20f, 7f, 3.5f)
            },
            stamp("image-placeholder", I) {
                rect(8f, 16f, 84f, 68f); circle(70f, 32f, 7f); line(8f, 76f, 34f, 46f, 52f, 66f, 64f, 54f, 92f, 80f)
            },
            stamp("modal-dialog", I) {
                rect(8f, 8f, 84f, 84f); roundRect(20f, 30f, 60f, 40f, 4f)
                hatch(rectPts(8f, 8f, 84f, 84f), rectPts(18f, 28f, 64f, 44f), gap = 7f)
                line(28f, 40f, 54f, 40f); line(28f, 49f, 72f, 49f); line(28f, 56f, 64f, 56f)
                line(50f, 63f, 58f, 63f); line(65f, 63f, 73f, 63f)
            },
            stamp("list-rows", I) {
                for ((i, y) in listOf(16f, 38f, 60f, 82f).withIndex()) {
                    circle(15f, y, 6f); line(27f, y - 3f, 70f, y - 3f); line(27f, y + 3f, 54f, y + 3f)
                    line(84f, y - 4f, 88f, y, 84f, y + 4f)
                    if (i < 3) line(8f, y + 11f, 92f, y + 11f)
                }
            },
            stamp("avatar", I) {
                circle(50f, 50f, 40f); circle(50f, 40f, 13f)
                clipped(arcPts(50f, 90f, 27f, 25f, 180f, 360f, 30), 50f, 50f, 40f)
            },
            stamp("menu-icon", I) { line(18f, 28f, 82f, 28f); line(18f, 50f, 82f, 50f); line(18f, 72f, 82f, 72f) },
            stamp("search-icon", I) { circle(42f, 42f, 26f); line(60.4f, 60.4f, 88f, 88f) },
            stamp("profile-icon", I) { circle(50f, 32f, 18f); line(*arcPts(50f, 94f, 34f, 34f, 192f, 348f, 24)) },
            stamp("back-icon", I) { line(86f, 50f, 16f, 50f); line(42f, 24f, 16f, 50f, 42f, 76f) },
            stamp("close-icon", I) { line(22f, 22f, 78f, 78f); line(78f, 22f, 22f, 78f) },
            stamp("home-icon", I) {
                line(10f, 48f, 50f, 12f, 90f, 48f); line(22f, 38f, 22f, 88f, 78f, 88f, 78f, 38f); line(42f, 88f, 42f, 64f, 58f, 64f, 58f, 88f)
            },
            stamp("settings-icon", I) {
                val gear = ArrayList<Float>()
                for (i in 0 until 8) {
                    val a = i * 45f
                    for ((r, d) in listOf(30f to -15f, 40f to -9f, 40f to 9f, 30f to 15f)) {
                        val p = arcPts(50f, 50f, r, r, a + d, a + d, 1); gear += p[0]; gear += p[1]
                    }
                }
                shape(*gear.toFloatArray()); circle(50f, 50f, 12f)
            },
            stamp("ui-heart", I) { shape(*heartPts(50f, 50f, 2.7f, 56)) },
            stamp("share-icon", I) {
                circle(72f, 22f, 10f); circle(28f, 50f, 10f); circle(72f, 78f, 10f)
                link(28f, 50f, 10f, 72f, 22f, 10f); link(28f, 50f, 10f, 72f, 78f, 10f)
            },
            stamp("tap-gesture", I) {
                hand(); arc(48f, 38f, 12f, 12f, 205f, 335f); arc(48f, 38f, 20f, 20f, 210f, 330f)
            },
            stamp("swipe-gesture", I) {
                hand(); twoWay(20f, 18f, 76f, 18f, 6f); line(14f, 30f, 24f, 30f); line(72f, 30f, 82f, 30f)
            },
            stamp("pinch-gesture", I) {
                circle(26f, 74f, 10f); hatch(circlePts(26f, 74f, 10f), gap = 3f)
                circle(74f, 26f, 10f); hatch(circlePts(74f, 26f, 10f), gap = 3f)
                arrow(35f, 65f, 46f, 54f, 6f); arrow(65f, 35f, 54f, 46f, 6f)
                dashed(12f, 88f, 19f, 81f); dashed(81f, 19f, 88f, 12f)
            },
            stamp("long-press-gesture", I) {
                hand(); arc(48f, 38f, 11f, 11f, 145f, 395f); arc(48f, 38f, 17f, 17f, 150f, 390f)
                arc(48f, 38f, 23f, 23f, 155f, 385f)
            },
            stamp("cursor-pointer", I) { shape(30f, 8f, 30f, 80f, 46f, 66f, 58f, 92f, 68f, 87f, 56f, 62f, 76f, 62f) },
        )
    }
}
