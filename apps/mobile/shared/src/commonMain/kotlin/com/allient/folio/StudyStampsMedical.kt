package com.allient.folio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Medical stamps beside the anatomy stickers: lab and genetics shorthand, fractures, regions, organs, cells and supplies. */
internal object StudyStampsMedical {
    private const val G = Stamps.MEDICAL

    /** A long bone's two ends (head and condyles), shaft 42..58 wide, the shaft sides left to each fracture. */
    private fun StampBuilder.boneEnds() {
        val top = floatArrayOf(42f, 30f, 41.5f, 22f, 35f, 16f, 33f, 9f, 39f, 4f, 46f, 6f, 50f, 9f, 54f, 6f, 61f, 4f, 67f, 9f, 65f, 16f, 58.5f, 22f, 58f, 30f)
        paths += Stamps.Path(top, smooth = true)
        paths += Stamps.Path(FloatArray(top.size) { if (it % 2 == 0) top[it] else 100f - top[it] }, smooth = true)
    }

    /** The trunk from the lower chest to the groin: sides, costal margin and inguinal lines. */
    private fun StampBuilder.torso() {
        val side = floatArrayOf(24f, 4f, 22f, 22f, 25f, 42f, 20f, 62f, 14f, 80f, 15f, 96f)
        paths += Stamps.Path(side, smooth = true); paths += Stamps.Path(mirrored(side), smooth = true)
        curve(24.5f, 36f, 34f, 27f, 44f, 17f, 50f, 14f, 56f, 17f, 66f, 27f, 75.5f, 36f)
        val groin = floatArrayOf(16f, 77f, 28f, 85f, 40f, 93f, 45f, 97f)
        paths += Stamps.Path(groin, smooth = true); paths += Stamps.Path(mirrored(groin), smooth = true)
    }

    /** A straight bone from x1, y1 to x2, y2, [w] wide at its ends and narrower along the shaft. */
    private fun StampBuilder.bone(x1: Float, y1: Float, x2: Float, y2: Float, w: Float) {
        val length = hypot(x2 - x1, y2 - y1); val dx = (x2 - x1) / length; val dy = (y2 - y1) / length
        val nx = -dy; val ny = dx; val k = length * .2f; val s = w * .42f
        shape(
            x1 + nx * w, y1 + ny * w, x1 + dx * k + nx * s, y1 + dy * k + ny * s, x2 - dx * k + nx * s, y2 - dy * k + ny * s, x2 + nx * w, y2 + ny * w,
            x2 - nx * w, y2 - ny * w, x2 - dx * k - nx * s, y2 - dy * k - ny * s, x1 + dx * k - nx * s, y1 + dy * k - ny * s, x1 - nx * w, y1 - ny * w,
        )
    }

    /** Lines added in [block] widened about the middle, so a fractured bone reads at tile size. */
    private fun StampBuilder.wideBone(block: StampBuilder.() -> Unit) = mapped({ x, y -> 50f + (x - 50f) * 1.3f to y }, block)

    val all: List<Stamps.Stamp> = listOf(
        stamp("lab-fishbone", G) {
            line(5f, 50f, 76f, 50f)
            line(29f, 30f, 29f, 70f); line(53f, 30f, 53f, 70f)
            line(94f, 27f, 76f, 50f, 94f, 73f)
        },
        stamp("cbc-fishbone", G) {
            line(6f, 26f, 30f, 50f, 6f, 74f)
            line(30f, 50f, 70f, 50f)
            line(94f, 26f, 70f, 50f, 94f, 74f)
        },
        stamp("ecg-complex", G) {
            line(3f, 64f, 15f, 64f)
            curve(15f, 64f, 19f, 54f, 26f, 54f, 30f, 64f)
            line(30f, 64f, 37f, 64f, 40f, 71f, 45f, 8f, 50.5f, 84f, 54.5f, 64f, 63f, 64f)
            curve(63f, 64f, 68f, 63f, 72f, 44f, 79f, 44f, 83f, 58f, 86f, 64f)
            line(86f, 64f, 97f, 64f)
        },
        stamp("pedigree", G) {
            rect(10f, 10f, 24f, 24f)
            circle(78f, 22f, 12f)
            line(34f, 22f, 66f, 22f)
            line(50f, 22f, 50f, 50f)
            line(22f, 50f, 78f, 50f)
            line(22f, 50f, 22f, 64f); line(78f, 50f, 78f, 64f)
            rect(10f, 64f, 24f, 24f)
            hatch(rectPoints(10f, 64f, 24f, 24f), gap = 4f)
            circle(78f, 76f, 12f)
        },
        stamp("fracture-transverse", G) {
            wideBone {
            boneEnds()
            line(42f, 30f, 42f, 48f); line(58f, 30f, 58f, 48f)
            line(42f, 48f, 45f, 50f, 48.5f, 47f, 52f, 50f, 55f, 47.5f, 58f, 48f)
            line(42f, 53f, 45f, 55f, 48.5f, 52f, 52f, 55f, 55f, 52.5f, 58f, 53f)
            line(42f, 53f, 42f, 70f); line(58f, 53f, 58f, 70f)
            }
        },
        stamp("fracture-oblique", G) {
            wideBone {
            boneEnds()
            line(42f, 30f, 42f, 38f); line(58f, 30f, 58f, 58f)
            line(42f, 38f, 58f, 58f)
            line(42f, 43f, 58f, 63f)
            line(42f, 43f, 42f, 70f); line(58f, 63f, 58f, 70f)
            }
        },
        stamp("fracture-spiral", G) {
            wideBone {
            boneEnds()
            line(42f, 30f, 42f, 64f); line(58f, 30f, 58f, 36f)
            curve(58f, 36f, 55f, 44f, 49f, 47f, 45f, 54f, 42f, 64f)
            curve(58f, 41f, 55f, 49f, 49f, 52f, 45f, 59f, 42f, 69f)
            line(42f, 69f, 42f, 70f); line(58f, 41f, 58f, 70f)
            }
        },
        stamp("fracture-comminuted", G) {
            wideBone {
            boneEnds()
            line(42f, 30f, 42f, 42f); line(58f, 30f, 58f, 40f)
            line(42f, 42f, 46f, 39f, 50f, 43f, 54f, 38f, 58f, 40f)
            shape(38f, 46f, 46f, 45f, 47f, 51f, 40f, 53f)
            shape(51f, 44.5f, 58f, 45f, 61f, 51f, 53f, 50f)
            shape(45f, 54f, 53f, 53f, 57f, 56f, 48f, 58f)
            line(42f, 61f, 46f, 64f, 50f, 60f, 54f, 63f, 58f, 61f)
            line(42f, 61f, 42f, 70f); line(58f, 61f, 58f, 70f)
            }
        },
        stamp("abdomen-quadrants", G) {
            torso()
            circle(50f, 54f, 2.2f)
            dashed(50f, 14f, 50f, 51.8f); dashed(50f, 56.2f, 50f, 94f)
            dashed(21.5f, 54f, 47.8f, 54f); dashed(52.2f, 54f, 78.5f, 54f)
        },
        stamp("abdomen-regions", G) {
            torso()
            circle(50f, 52f, 2.2f)
            dashed(37f, 8f, 37f, 92f); dashed(63f, 8f, 63f, 92f)
            dashed(24f, 37f, 76f, 37f); dashed(21f, 68f, 79f, 68f)
        },
        stamp("brain", G) {
            blob(
                8f, 46f, 10f, 31f, 20f, 17f, 36f, 8f, 56f, 5f, 74f, 9f, 87f, 19f, 94f, 33f, 93f, 47f, 88f, 57f,
                78f, 60f, 68f, 62f, 60f, 67f, 48f, 71f, 36f, 70f, 28f, 64f, 24f, 58f, 14f, 57f,
            )
            curve(26f, 58f, 36f, 53f, 48f, 50f, 58f, 46f, 66f, 39f)
            curve(59f, 6f, 55f, 14f, 57f, 21f, 53f, 29f, 54f, 36f, 51f, 44f)
            curve(47f, 8f, 44f, 16f, 46f, 23f, 42f, 31f)
            curve(68f, 10f, 66f, 18f, 64f, 25f, 64f, 33f)
            curve(66f, 30f, 74f, 30f, 81f, 37f, 86f, 46f)
            line(84f, 16f, 80f, 25f)
            curve(14f, 29f, 22f, 25f, 29f, 28f, 37f, 23f)
            curve(12f, 43f, 20f, 39f, 27f, 42f, 35f, 37f)
            curve(32f, 64f, 42f, 60f, 52f, 58f, 62f, 54f, 73f, 52f)
            blob(62f, 66f, 72f, 62f, 84f, 61f, 92f, 66f, 90f, 76f, 80f, 82f, 68f, 80f, 61f, 73f)
            curve(65f, 70f, 76f, 66.5f, 89f, 68.5f)
            curve(65f, 75f, 77f, 73f, 89f, 74f)
            curve(51f, 71f, 47f, 78f, 51f, 86f, 53f, 96f)
            curve(60f, 68f, 62f, 78f, 61f, 87f, 61f, 96f)
        },
        stamp("eye", G) {
            arc(48f, 50f, 34f, 34f, 205f, 515f)
            curve(17.2f, 35.6f, 9f, 42f, 9f, 58f, 17.2f, 64.4f)
            arc(48f, 50f, 30f, 30f, 212f, 508f, dashed = true)
            ellipse(26f, 50f, 5f, 12.5f)
            line(17.5f, 36.5f, 21.5f, 44f); line(17.5f, 63.5f, 21.5f, 56f)
            line(21f, 38f, 25.5f, 37.5f); line(21f, 62f, 25.5f, 62.5f)
            line(81.5f, 44.5f, 96f, 42f); line(81.5f, 55.5f, 96f, 58f)
            arc(82f, 50f, 2.5f, 3f, 90f, 270f)
        },
        stamp("liver", G) {
            blob(
                6f, 44f, 12f, 25f, 28f, 15f, 50f, 14f, 70f, 18f, 89f, 24f, 96f, 31f, 90f, 40f, 72f, 51f, 57f, 61f,
                43f, 72f, 28f, 79f, 14f, 73f, 7f, 59f,
            )
            curve(54f, 15f, 55f, 30f, 56f, 46f, 57f, 59f)
            blob(38f, 70f, 45f, 66f, 49f, 74f, 47f, 84f, 41f, 86f, 37f, 78f)
        },
        stamp("stomach", G) {
            curve(47f, 2f, 48f, 10f, 50f, 18f)
            curve(55f, 2f, 56f, 9f, 58f, 15f)
            curve(58f, 15f, 64f, 9f, 77f, 10f, 86f, 22f, 89f, 42f, 83f, 61f, 70f, 76f, 52f, 85f, 35f, 83f, 26f, 75f, 21f, 69f)
            curve(50f, 18f, 52f, 32f, 54f, 46f, 49f, 57f, 38f, 60f, 28f, 58f, 21f, 59f)
            line(21f, 59f, 6f, 58f); line(21f, 69f, 6f, 70f)
            line(20f, 59f, 22f, 64f, 20f, 69f)
            curve(62f, 30f, 70f, 40f, 72f, 54f)
            curve(56f, 58f, 64f, 66f, 72f, 66f)
        },
        stamp("neuron", G) {
            blob(13f, 42f, 21f, 37f, 30f, 43f, 33f, 51f, 27f, 60f, 16f, 59f, 11f, 50f)
            circle(22f, 49.5f, 4f)
            solidDot(22f, 49.5f, 1.2f)
            line(15f, 41f, 10f, 30f, 4f, 22f); line(10f, 30f, 15f, 19f)
            line(23f, 37.5f, 25f, 25f, 21f, 12f); line(25f, 25f, 33f, 17f)
            line(11.5f, 47f, 3f, 44f)
            line(14f, 57f, 8f, 67f, 4f, 78f); line(8f, 67f, 15f, 75f)
            line(25f, 60f, 28f, 72f, 23f, 83f); line(28f, 72f, 35f, 80f)
            line(33f, 50.5f, 38f, 50.5f)
            for (x in listOf(38f, 53f, 68f)) roundRect(x, 45.5f, 12f, 10f, 4f)
            line(50f, 50.5f, 53f, 50.5f); line(65f, 50.5f, 68f, 50.5f); line(80f, 50.5f, 84f, 50.5f)
            line(84f, 50.5f, 91f, 39f); line(84f, 50.5f, 93f, 47f); line(84f, 50.5f, 93f, 55f); line(84f, 50.5f, 91f, 63f)
            circle(92.5f, 37f, 2.3f); circle(95f, 46.5f, 2.3f); circle(95f, 55.5f, 2.3f); circle(92.5f, 65f, 2.3f)
        },
        stamp("head", G) {
            curve(
                40f, 97f, 38f, 85f, 33f, 80f, 25f, 79f, 21f, 75f, 22f, 70f, 19.5f, 67f, 22f, 64f, 19f, 61f, 20f, 58.5f,
                15f, 55f, 14f, 52f, 20f, 41f, 19f, 34f, 21f, 23f, 30f, 11f, 46f, 4f, 64f, 5f, 79f, 15f, 86f, 30f, 85f, 45f,
                81f, 57f, 74f, 67f, 72f, 78f, 72f, 97f,
            )
            curve(56f, 46f, 57f, 39f, 63f, 37f, 66f, 43f, 64f, 52f, 60f, 58f, 56f, 57f)
            curve(60f, 44f, 62f, 42f, 62f, 47f)
            curve(25f, 40f, 28f, 38.5f, 31f, 40f)
        },
        stamp("hand", G) {
            curve(
                36f, 97f, 34f, 84f, 27f, 73f, 17f, 63f, 9f, 54f, 8f, 46f, 12f, 41f, 18f, 42f, 25f, 49f, 31f, 55f,
                31f, 40f, 30f, 22f, 31f, 15f, 35.5f, 11f, 40f, 13f, 41.5f, 20f, 42.5f, 39f,
                43f, 20f, 43.5f, 9f, 48.5f, 5f, 53f, 8f, 54f, 18f, 54.5f, 39f,
                55.5f, 20f, 56.5f, 12f, 60.5f, 9f, 64.5f, 12f, 65.5f, 22f, 65.5f, 41f,
                67f, 30f, 69f, 24f, 72.5f, 22f, 76f, 25f, 76.5f, 34f, 75f, 50f, 74f, 64f, 70f, 78f, 66f, 86f, 65f, 97f,
            )
            curve(34f, 66f, 44f, 62f, 56f, 63f, 68f, 58f)
            curve(30f, 60f, 38f, 70f, 44f, 82f)
        },
        stamp("foot", G) {
            blob(23f, 36f, 38f, 31f, 56f, 31f, 71f, 33f, 79f, 40f, 78f, 58f, 72f, 74f, 68f, 88f, 58f, 97f, 45f, 96f, 39f, 86f, 40f, 70f, 34f, 56f, 23f, 46f)
            tiltedEllipse(30f, 21f, 8f, 10.5f, -10f)
            ellipse(45f, 17.5f, 5f, 7f)
            ellipse(56f, 19f, 4.5f, 6f)
            ellipse(65.5f, 22.5f, 4.2f, 5.5f)
            ellipse(74f, 28f, 3.8f, 4.8f)
        },
        stamp("ear", G) {
            curve(
                42f, 40f, 35f, 30f, 37f, 15f, 51f, 5f, 67f, 7f, 77f, 19f, 78f, 37f, 72f, 52f, 65f, 63f, 63f, 76f,
                59f, 89f, 50f, 95f, 41f, 92f, 38f, 83f, 39f, 74f,
            )
            curve(39f, 74f, 34f, 68f, 31f, 61f, 35f, 56f, 39f, 58f)
            curve(48f, 75f, 59f, 64f, 64f, 47f, 62f, 29f, 52f, 20f, 42f, 24f)
            curve(61f, 33f, 52f, 34f, 46f, 40f)
            curve(48f, 75f, 52f, 71f, 51f, 66f)
            ellipse(45f, 57f, 3.5f, 4.5f)
        },
        stamp("cell", G) {
            blob(50f, 5f, 72f, 9f, 89f, 24f, 95f, 47f, 89f, 71f, 72f, 88f, 50f, 95f, 27f, 90f, 11f, 74f, 5f, 50f, 11f, 27f, 28f, 11f)
            circle(42f, 44f, 15f)
            filled(ellipsePoints(39f, 41f, 5f, 4f, steps = 16), gap = 2f)
            turned(-30f, 72f, 66f) {
                ellipse(72f, 66f, 11f, 5.5f)
                line(63f, 66f, 65f, 63f, 67f, 69f, 70f, 62f, 73f, 70f, 76f, 62f, 79f, 69f, 81f, 66f)
            }
            turned(25f, 28f, 72f) {
                ellipse(28f, 72f, 8f, 4.5f)
                line(21.5f, 72f, 23f, 69.5f, 25.5f, 74.5f, 28f, 69f, 30.5f, 74.5f, 33f, 69.5f, 34.5f, 72f)
            }
            curve(60f, 28f, 66f, 36f, 67f, 48f)
            curve(65f, 22f, 73f, 32f, 74f, 46f)
            for ((x, y) in listOf(63f to 26f, 69f to 37f, 71f to 49f, 77f to 32f)) dot(x, y, .9f)
            arc(52f, 84f, 14f, 7f, 200f, 340f)
            arc(52f, 84f, 10f, 4.5f, 200f, 340f)
            arc(52f, 84f, 6f, 2.2f, 200f, 340f)
            circle(70f, 82f, 2.6f)
            circle(22f, 30f, 3f)
            circle(80f, 46f, 2.4f)
        },
        stamp("nephron", G) {
            arc(24f, 22f, 13f, 13f, 245f, 565f)
            circle(21f, 22f, 4f); circle(27.5f, 19f, 3.5f); circle(27f, 27f, 3.5f); circle(19.5f, 29f, 3f)
            line(4f, 11f, 17f, 19.5f); line(10f, 3f, 21f, 17f)
            curve(33f, 31f, 41f, 37f, 45f, 28f, 53f, 30f, 51f, 41f, 43f, 44f, 46f, 52f, 46f, 70f, 46f, 88f)
            arc(51f, 88f, 5f, 5f, 180f, 0f)
            line(56f, 88f, 56f, 55f)
            curve(56f, 55f, 61f, 46f, 55f, 39f, 62f, 32f, 70f, 39f, 74f, 32f, 80f, 31f)
            line(80f, 4f, 80f, 96f); line(87f, 4f, 87f, 96f)
        },
        stamp("alveoli", G) {
            // A terminal bronchiole opening into a grape-like cluster of alveoli.
            val cx = 59f; val cy = 59f; val d = .7071f
            line(cx - 9f * d + 5.5f * d, cy - 9f * d - 5.5f * d, cx - 68f * d + 5.5f * d, cy - 68f * d - 5.5f * d)
            line(cx - 9f * d - 5.5f * d, cy - 9f * d + 5.5f * d, cx - 68f * d - 5.5f * d, cy - 68f * d + 5.5f * d)
            circle(cx, cy, 11.5f)
            for (k in 1 until 6) {
                val a = (225f + 60f * k) * PI.toFloat() / 180f
                circle(cx + 24.5f * cos(a), cy + 24.5f * sin(a), 11.5f)
            }
        },
        stamp("blood-cells", G) {
            circle(25f, 27f, 18f)
            circle(25f, 27f, 7f)
            blob(53f, 27f, 56f, 19f, 63f, 18f, 72f, 23f, 81f, 18f, 88f, 19f, 91f, 27f, 88f, 35f, 81f, 36f, 72f, 31f, 63f, 36f, 56f, 35f)
            circle(52f, 72f, 23f)
            blob(37f, 67f, 40f, 61f, 47f, 62f, 51f, 66f, 56f, 60f, 63f, 59f, 67f, 65f, 63f, 72f, 60f, 79f, 54f, 84f, 47f, 82f, 47f, 75f, 40f, 73f)
            for ((x, y) in listOf(42f to 80f, 62f to 85f, 68f to 76f, 45f to 56f, 58f to 53f)) dot(x, y, .9f)
            blob(86f, 58f, 91f, 56f, 93f, 60f, 88f, 62f)
            blob(12f, 84f, 17f, 82f, 19f, 86f, 14f, 88f)
        },
        stamp("skeleton", G) {
            blob(50f, 3f, 57.5f, 5f, 59f, 12f, 56f, 18f, 44f, 18f, 41f, 12f, 42.5f, 5f)
            curve(45f, 17f, 46f, 21.5f, 50f, 22.5f, 54f, 21.5f, 55f, 17f)
            circle(46.5f, 10.5f, 2f); circle(53.5f, 10.5f, 2f)
            line(50f, 22.5f, 50f, 58f)
            line(38f, 26f, 49f, 24.5f); line(51f, 24.5f, 62f, 26f)
            for (i in 0 until 5) {
                val y = 28f + 4.2f * i; val w = 10f - kotlin.math.abs(i - 1.5f) * 1.2f
                curve(49f, y, 50f - w * .8f, y - .5f, 50f - w - 1f, y + 3f, 50f - w + .5f, y + 6.5f)
                curve(51f, y, 50f + w * .8f, y - .5f, 50f + w + 1f, y + 3f, 50f + w - .5f, y + 6.5f)
            }
            blob(36f, 59f, 42f, 55f, 50f, 59f, 58f, 55f, 64f, 59f, 62f, 66f, 56f, 70f, 50f, 67f, 44f, 70f, 38f, 66f)
            bone(37f, 27f, 34f, 45f, 2.2f); bone(34f, 46f, 31.5f, 62f, 2f)
            bone(63f, 27f, 66f, 45f, 2.2f); bone(66f, 46f, 68.5f, 62f, 2f)
            line(31f, 63f, 28f, 69f); line(31.5f, 63f, 31f, 70f); line(32f, 63f, 34f, 69f)
            line(69f, 63f, 72f, 69f); line(68.5f, 63f, 69f, 70f); line(68f, 63f, 66f, 69f)
            bone(44f, 67f, 43f, 81f, 2.4f); bone(43f, 82f, 43f, 94f, 2f)
            bone(56f, 67f, 57f, 81f, 2.4f); bone(57f, 82f, 57f, 94f, 2f)
            line(43f, 95.5f, 36f, 97f); line(57f, 95.5f, 64f, 97f)
        },
        stamp("vertebra", G) {
            blob(22f, 30f, 25f, 16f, 38f, 7f, 62f, 7f, 75f, 16f, 78f, 30f, 72f, 41f, 60f, 44f, 50f, 42f, 40f, 44f, 28f, 41f)
            curve(
                35f, 43f, 32f, 50f, 22f, 51f, 10f, 51f, 6f, 56f, 11f, 61f, 26f, 61f, 33f, 66f, 42f, 76f, 46f, 90f, 50f, 96f,
                54f, 90f, 58f, 76f, 67f, 66f, 74f, 61f, 89f, 61f, 94f, 56f, 90f, 51f, 78f, 51f, 68f, 50f, 65f, 43f,
            )
            blob(39f, 50f, 50f, 46f, 61f, 50f, 61f, 59f, 50f, 68f, 39f, 59f)
            ellipse(31f, 55f, 4f, 2.6f); ellipse(69f, 55f, 4f, 2.6f)
        },
        stamp("knee-joint", G) {
            curve(
                40f, 3f, 40f, 22f, 37f, 31f, 29f, 39f, 27f, 47f, 31f, 52f, 38f, 53f, 44f, 49f, 50f, 46f, 56f, 49f,
                62f, 53f, 69f, 52f, 73f, 47f, 71f, 39f, 63f, 31f, 60f, 22f, 60f, 3f,
            )
            ellipse(50f, 36f, 8f, 10f, dashed = true)
            curve(38f, 97f, 38f, 80f, 34f, 70f, 28f, 63f, 29f, 58f, 47f, 58f, 50f, 55f, 53f, 58f, 71f, 58f, 72f, 63f, 66f, 70f, 62f, 80f, 62f, 97f)
            shape(29f, 56.5f, 41f, 56.5f, 31f, 54f)
            shape(71f, 56.5f, 59f, 56.5f, 69f, 54f)
            blob(70f, 70f, 76f, 64f, 82f, 67f, 81f, 74f, 79f, 78f)
            line(73.5f, 76f, 73.5f, 97f); line(79f, 77f, 79f, 97f)
            line(46f, 50f, 54f, 57f); line(54f, 50f, 46f, 57f)
            line(27.5f, 45f, 30f, 66f)
            line(72.5f, 45f, 79f, 66f)
        },
        stamp("heart-chambers", G) {
            blob(18f, 32f, 26f, 22f, 40f, 21f, 54f, 20f, 70f, 19f, 82f, 27f, 87f, 44f, 82f, 62f, 68f, 80f, 55f, 94f, 42f, 82f, 28f, 66f, 18f, 48f)
            line(30f, 21f, 30f, 4f); line(38f, 21f, 38f, 4f)
            curve(46f, 20.5f, 46f, 8f, 56f, 3f, 68f, 4f, 75f, 10f, 76f, 21f)
            curve(53f, 20f, 53f, 13f, 59f, 9f, 65f, 10f, 69f, 15f, 69f, 19.5f)
            line(48f, 21f, 49f, 44f); line(52f, 21f, 52f, 43f)
            line(18.5f, 46f, 28f, 46f); line(28f, 46f, 32f, 54f); line(40f, 46f, 36f, 54f); line(40f, 46f, 49f, 46f)
            line(52f, 44f, 60f, 44f); line(60f, 44f, 64f, 52f); line(72f, 44f, 68f, 52f); line(72f, 44f, 86.5f, 44f)
            curve(49f, 46f, 49f, 62f, 52f, 78f, 55f, 88f)
            curve(53f, 44f, 56f, 62f, 58f, 76f, 56f, 86f)
        },
        stamp("syringe", G) {
            turned(-35f) {
                rect(24f, 40f, 46f, 20f)
                line(70f, 33f, 70f, 67f)
                rect(58f, 41.5f, 4f, 17f)
                line(62f, 50f, 90f, 50f)
                line(90f, 40f, 90f, 60f)
                shape(24f, 45f, 16f, 47.5f, 16f, 52.5f, 24f, 55f)
                line(16f, 50f, 0f, 50f)
                for (i in 0 until 6) line(28f + 5.5f * i, 40f, 28f + 5.5f * i, if (i % 2 == 0) 46f else 44f)
            }
        },
        stamp("capsule", G) {
            turned(-40f) {
                val left = arcHalf(30f, 50f, 14f, 90f, 270f) + floatArrayOf(50f, 36f, 50f, 64f)
                val right = arcHalf(70f, 50f, 14f, -90f, 90f) + floatArrayOf(50f, 64f, 50f, 36f)
                polygon(left); polygon(right)
                hatch(left, gap = 3.2f, angle = 90f)
                curve(60f, 41f, 70f, 40f, 78f, 44f)
            }
        },
        stamp("iv-bag", G) {
            curve(30f, 66f, 27f, 50f, 27f, 18f, 32f, 10f, 68f, 10f, 73f, 18f, 73f, 50f, 70f, 66f)
            line(30f, 66f, 44f, 74f); line(70f, 66f, 56f, 74f)
            line(44f, 74f, 56f, 74f)
            ellipse(50f, 16f, 6f, 3f)
            dashed(27.5f, 32f, 72.5f, 32f)
            for (i in 0 until 5) line(62f, 38f + 6f * i, 68f, 38f + 6f * i)
            rect(45f, 74f, 10f, 14f)
            blob(50f, 78f, 51.5f, 81f, 50f, 83f, 48.5f, 81f)
            line(50f, 88f, 50f, 97f)
        },
    )

    /** Points on a circle of radius [r] from [from] to [to] degrees. */
    private fun arcHalf(cx: Float, cy: Float, r: Float, from: Float, to: Float, steps: Int = 12) = traced(steps) { t ->
        val a = (from + (to - from) * t) * PI.toFloat() / 180f
        cx + r * cos(a) to cy + r * sin(a)
    }
}
