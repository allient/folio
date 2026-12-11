package com.allient.folio

import kotlin.math.PI
import kotlin.math.sin

/** Electronic circuit symbols, drawn left to right with their leads at the middle. */
internal object WorkStampsCircuits {
    private const val C = Stamps.CIRCUITS

    /** The diode body between leads: triangle pointing right with its bar at x 64. */
    private fun StampBuilder.diodeBody() { line(4f, 50f, 36f, 50f); shape(36f, 32f, 36f, 68f, 64f, 50f); line(64f, 50f, 96f, 50f) }

    /** A round meter or source on the lead. */
    private fun StampBuilder.roundOnLead(r: Float) { circle(50f, 50f, r); line(4f, 50f, 50f - r, 50f); line(50f + r, 50f, 96f, 50f) }

    /** The back of an OR gate, shifted by [dx]. */
    private fun orBack(dx: Float) = WorkDraw.arcPts(2f + dx, 50f, 31.2f, 31.2f, 50.2f, -50.2f, 12)

    private fun StampBuilder.orBody(tip: Float) = with(WorkDraw) {
        shape(*join(quadPts(22f, 26f, 58f, 26f, tip, 50f), quadPts(tip, 50f, 58f, 74f, 22f, 74f), orBack(0f)))
    }

    private fun StampBuilder.andBody() = with(WorkDraw) {
        shape(*join(floatArrayOf(26f, 74f, 26f, 26f, 50f, 26f), arcPts(50f, 50f, 24f, 24f, -90f, 90f, 20)))
        line(4f, 36f, 26f, 36f); line(4f, 64f, 26f, 64f)
    }

    val all: List<Stamps.Stamp> = with(WorkDraw) {
        listOf(
            stamp("resistor", C) {
                line(4f, 50f, 26f, 50f, 30f, 40f, 38f, 60f, 46f, 40f, 54f, 60f, 62f, 40f, 70f, 60f, 74f, 50f, 96f, 50f)
            },
            stamp("capacitor", C) { line(4f, 50f, 44f, 50f); line(44f, 28f, 44f, 72f); line(56f, 28f, 56f, 72f); line(56f, 50f, 96f, 50f) },
            stamp("polarized-capacitor", C) {
                line(4f, 50f, 44f, 50f); line(44f, 28f, 44f, 72f)
                arc(80f, 50f, 26f, 26f, 122f, 238f); line(54f, 50f, 96f, 50f)
                plus(32f, 32f, 5f)
            },
            stamp("inductor", C) {
                line(*join(floatArrayOf(4f, 50f),
                    arcPts(23f, 50f, 9f, 9f, 180f, 360f, 10), arcPts(41f, 50f, 9f, 9f, 180f, 360f, 10),
                    arcPts(59f, 50f, 9f, 9f, 180f, 360f, 10), arcPts(77f, 50f, 9f, 9f, 180f, 360f, 10),
                    floatArrayOf(96f, 50f)))
            },
            stamp("diode", C) { diodeBody(); line(64f, 32f, 64f, 68f) },
            stamp("led", C) {
                diodeBody(); line(64f, 32f, 64f, 68f)
                arrow(50f, 30f, 61f, 17f, 5f); arrow(59f, 34f, 70f, 21f, 5f)
            },
            stamp("zener-diode", C) { diodeBody(); line(58f, 26f, 64f, 32f, 64f, 68f, 70f, 74f) },
            stamp("npn-transistor", C) {
                circle(56f, 50f, 30f); line(4f, 50f, 40f, 50f); line(40f, 32f, 40f, 68f)
                line(40f, 42f, 66f, 28f, 66f, 4f); line(40f, 58f, 66f, 72f, 66f, 96f)
                head(62f, 69.8f, 40f, 58f, 7f)
            },
            stamp("pnp-transistor", C) {
                circle(56f, 50f, 30f); line(4f, 50f, 40f, 50f); line(40f, 32f, 40f, 68f)
                line(40f, 42f, 66f, 28f, 66f, 4f); line(40f, 58f, 66f, 72f, 66f, 96f)
                head(45f, 60.7f, 66f, 72f, 7f)
            },
            stamp("ground", C) { line(50f, 14f, 50f, 52f); line(24f, 52f, 76f, 52f); line(33f, 63f, 67f, 63f); line(42f, 74f, 58f, 74f) },
            stamp("battery", C) {
                line(4f, 50f, 34f, 50f); line(34f, 28f, 34f, 72f); line(44f, 38f, 44f, 62f)
                line(56f, 28f, 56f, 72f); line(66f, 38f, 66f, 62f); line(66f, 50f, 96f, 50f)
                plus(22f, 32f, 5f); minus(78f, 32f, 5f)
            },
            stamp("dc-source", C) { roundOnLead(22f); plus(41f, 50f, 5f); minus(61f, 50f, 5f) },
            stamp("ac-source", C) {
                roundOnLead(22f)
                line(*FloatArray(50) { i ->
                    val x = 36f + 28f * (i / 2) / 24f
                    if (i % 2 == 0) x else 50f - 8f * sin(2.0 * PI * (x - 36f) / 28f).toFloat()
                })
            },
            stamp("switch", C) {
                line(4f, 56f, 29.8f, 56f); circle(32f, 56f, 2.2f); line(33.8f, 54.8f, 68f, 32f)
                circle(70f, 56f, 2.2f); line(72.2f, 56f, 96f, 56f)
            },
            stamp("push-button", C) {
                line(4f, 62f, 29.8f, 62f); circle(32f, 62f, 2.2f); circle(68f, 62f, 2.2f); line(70.2f, 62f, 96f, 62f)
                line(26f, 50f, 74f, 50f); line(50f, 50f, 50f, 30f); line(42f, 30f, 58f, 30f)
            },
            stamp("lamp", C) {
                roundOnLead(20f); line(35.9f, 35.9f, 64.1f, 64.1f); line(64.1f, 35.9f, 35.9f, 64.1f)
            },
            stamp("fuse", C) { rect(28f, 41f, 44f, 18f); line(4f, 50f, 96f, 50f) },
            stamp("op-amp", C) {
                shape(24f, 14f, 24f, 86f, 84f, 50f)
                line(4f, 32f, 24f, 32f); line(4f, 68f, 24f, 68f); line(84f, 50f, 96f, 50f)
                minus(33f, 32f, 4.5f); plus(33f, 68f, 4.5f)
            },
            stamp("and-gate", C) { andBody(); line(74f, 50f, 96f, 50f) },
            stamp("or-gate", C) {
                orBody(82f); line(4f, 36f, 29.9f, 36f); line(4f, 64f, 29.9f, 64f); line(82f, 50f, 96f, 50f)
            },
            stamp("not-gate", C) {
                shape(28f, 26f, 28f, 74f, 70f, 50f); circle(74.5f, 50f, 4.5f); line(4f, 50f, 28f, 50f); line(79f, 50f, 96f, 50f)
            },
            stamp("nand-gate", C) { andBody(); circle(78.5f, 50f, 4.5f); line(83f, 50f, 96f, 50f) },
            stamp("nor-gate", C) {
                orBody(80f); line(4f, 36f, 29.9f, 36f); line(4f, 64f, 29.9f, 64f)
                circle(84.5f, 50f, 4.5f); line(89f, 50f, 96f, 50f)
            },
            stamp("xor-gate", C) {
                orBody(82f); line(*orBack(-8f)); line(4f, 36f, 21.9f, 36f); line(4f, 64f, 21.9f, 64f); line(82f, 50f, 96f, 50f)
            },
            stamp("voltmeter", C) { roundOnLead(22f); line(41f, 40f, 50f, 61f, 59f, 40f) },
            stamp("ammeter", C) { roundOnLead(22f); line(41f, 61f, 50f, 39f, 59f, 61f); line(44.8f, 53f, 55.2f, 53f) },
        )
    }
}
