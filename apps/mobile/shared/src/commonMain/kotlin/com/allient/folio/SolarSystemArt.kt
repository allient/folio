package com.allient.folio

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Solar System on the first page of [StudyExample], drawn as ordinary filled shapes: the Sun looks in from the left and
 * lights the planets, whose far side is dark. Sizes and distances are for reading, not to scale.
 */
internal object SolarSystemArt {
    const val LEFT = .06f
    const val RIGHT = .94f
    const val TOP = .158f
    const val BOTTOM = .345f
    /** Where Earth stands on the page; its name is written under it. */
    const val EARTH = .365f
    private const val MIDDLE = .24f
    /** Height over width of the page the art is made for, so circles look round. */
    private const val RATIO = 1.6f
    private const val NIGHT = 0xFF141C36.toInt()

    /** One heavenly body: [u] and [v] of its shapes run from -1 to 1 over its disc. */
    private class Body(val x: Float, val radius: Float) {
        fun at(u: Float, v: Float) = InkPoint(x + radius * u, MIDDLE + radius * v / RATIO, 1f)
    }

    fun strokes(): List<InkStroke> = buildList {
        add(panel())
        stars()
        val sun = Body(LEFT, .088f)
        val bodies = listOf(Body(.205f, .015f), Body(.275f, .024f), Body(EARTH, .031f), Body(.45f, .02f), Body(.562f, .058f), Body(.715f, .041f), Body(.826f, .029f), Body(.895f, .027f))
        bodies.forEach { orbit(it.x - LEFT) }
        sunlight(sun)
        mercury(bodies[0]); venus(bodies[1]); earth(bodies[2]); mars(bodies[3]); jupiter(bodies[4]); saturn(bodies[5]); uranus(bodies[6]); neptune(bodies[7])
    }

    /** Whether [stroke] is a part of this drawing, and not something the person wrote or drew elsewhere on the page. */
    fun drew(stroke: InkStroke): Boolean = stroke.engine == "shape-v1" && stroke.brush == "Fineliner" && stroke.variant.isEmpty() && stroke.points.isNotEmpty() &&
        stroke.bounds.let { it.left > LEFT - .01f && it.right < RIGHT + .01f && it.top > TOP - .01f && it.bottom < BOTTOM + .01f }

    private fun fill(points: List<InkPoint>, color: Int) = InkStroke("Fineliner", 0, .5f, points, engine = "shape-v1", filled = true, fillColor = color)
    private fun line(points: List<InkPoint>, color: Int, width: Float) = InkStroke("Fineliner", color, width, points, engine = "shape-v1")
    private fun turn(from: Double, to: Double, steps: Int) = (0..steps).map { from + (to - from) * it / steps }

    private fun panel(): InkStroke {
        val wide = .025f; val tall = wide / RATIO
        fun corner(x: Float, y: Float, from: Double) = turn(from, from + PI / 2, 8).map { InkPoint(x + wide * cos(it).toFloat(), y + tall * sin(it).toFloat(), 1f) }
        return fill(corner(RIGHT - wide, BOTTOM - tall, 0.0) + corner(LEFT + wide, BOTTOM - tall, PI / 2) + corner(LEFT + wide, TOP + tall, PI) + corner(RIGHT - wide, TOP + tall, PI * 1.5), NIGHT)
    }

    private fun MutableList<InkStroke>.stars() {
        val places = listOf(.235f to .172f, .33f to .196f, .405f to .17f, .49f to .19f, .52f to .322f, .61f to .172f, .655f to .315f, .68f to .19f, .77f to .175f, .86f to .194f, .915f to .175f, .79f to .32f, .895f to .302f, .245f to .322f, .19f to .335f)
        places.forEachIndexed { index, (x, y) ->
            val size = if (index % 4 == 0) .0026f else .0015f
            add(fill(turn(0.0, 2 * PI, 10).map { InkPoint(x + size * cos(it).toFloat(), y + size * sin(it).toFloat() / RATIO, 1f) }, if (index % 3 == 1) 0xFFFFE9BF.toInt() else 0xFFC9D4EE.toInt()))
        }
    }

    /** The part of an orbit that fits the panel, around the Sun. */
    private fun MutableList<InkStroke>.orbit(distance: Float) {
        val half = asin(minOf(1f, (BOTTOM - MIDDLE - .004f) * RATIO / distance)).toDouble(); val up = asin(minOf(1f, (MIDDLE - TOP - .004f) * RATIO / distance)).toDouble()
        add(line(turn(-up, half, 32).map { InkPoint(LEFT + distance * cos(it).toFloat(), MIDDLE + distance * sin(it).toFloat() / RATIO, 1f) }, 0x33A9BCE8, 1f))
    }

    private fun MutableList<InkStroke>.sunlight(sun: Body) {
        fun half(size: Float, color: Int) = add(fill(turn(-PI / 2, PI / 2, 40).map { sun.at(size * cos(it).toFloat(), size * sin(it).toFloat()) }, color))
        half(1.2f, 0x22FFB43A); half(1.1f, 0x44FFB43A); half(1f, 0xFFF79A26.toInt()); half(.86f, 0xFFFFB637.toInt()); half(.66f, 0xFFFFCB57.toInt())
        blot(sun, .42f, -.5f, .09f, .06f, 0x66F08A1D); blot(sun, .6f, .3f, .11f, .07f, 0x66F08A1D); blot(sun, .24f, .1f, .07f, .05f, 0x55F08A1D)
    }

    private fun MutableList<InkStroke>.disc(body: Body, color: Int) { add(fill(turn(0.0, 2 * PI, 44).map { body.at(cos(it).toFloat(), sin(it).toFloat()) }, color)) }

    /** The side away from the Sun, twice, so the edge between day and night is soft. */
    private fun MutableList<InkStroke>.night(body: Body, color: Int = 0x38060B1E) {
        for (edge in listOf(.28f, .62f)) add(fill(turn(-PI / 2, PI / 2, 22).map { body.at(cos(it).toFloat(), sin(it).toFloat()) } +
            turn(PI / 2, -PI / 2, 22).map { body.at(edge * cos(it).toFloat(), sin(it).toFloat()) }, color))
    }

    /** A belt between two heights of the disc, bent a little as on a ball. */
    private fun MutableList<InkStroke>.belt(body: Body, top: Float, bottom: Float, color: Int, bend: Float = .07f) {
        fun edge(v: Float): List<InkPoint> { val half = sqrt(maxOf(0f, 1 - v * v)); return (0..14).map { val u = -half + 2 * half * it / 14; val sag = if (half == 0f) 0f else bend * (1 - (u / half) * (u / half)); u to v + sag }
            .map { (u, y) -> val most = sqrt(maxOf(0f, 1 - y * y)); body.at(u.coerceIn(-most, most), y) } }
        add(fill(edge(top) + edge(bottom).asReversed(), color))
    }

    private fun MutableList<InkStroke>.blot(body: Body, u: Float, v: Float, wide: Float, tall: Float, color: Int) {
        add(fill(turn(0.0, 2 * PI, 18).map { body.at(u + wide * cos(it).toFloat(), v + tall * sin(it).toFloat()) }, color))
    }

    /** A patch of land with a soft outline through [corners]. */
    private fun MutableList<InkStroke>.land(body: Body, color: Int, vararg corners: Pair<Float, Float>) {
        val all = corners.toList(); val out = mutableListOf<InkPoint>()
        for (i in all.indices) {
            val a = all[i]; val b = all[(i + 1) % all.size]; val c = all[(i + 2) % all.size]
            val from = (a.first + b.first) / 2 to (a.second + b.second) / 2; val to = (b.first + c.first) / 2 to (b.second + c.second) / 2
            for (step in 0 until 6) { val t = step / 6f; val s = 1 - t; out += body.at(s * s * from.first + 2 * s * t * b.first + t * t * to.first, s * s * from.second + 2 * s * t * b.second + t * t * to.second) }
        }
        add(fill(out, color))
    }

    private fun MutableList<InkStroke>.mercury(body: Body) {
        disc(body, 0xFFB9B2AC.toInt()); blot(body, -.35f, -.3f, .24f, .22f, 0xFF978F89.toInt()); blot(body, .2f, .35f, .28f, .26f, 0xFF978F89.toInt()); blot(body, -.45f, .4f, .15f, .14f, 0xFF978F89.toInt()); night(body)
    }

    private fun MutableList<InkStroke>.venus(body: Body) {
        disc(body, 0xFFEBC27F.toInt()); belt(body, -.72f, -.42f, 0xFFF6DBA8.toInt(), .16f); belt(body, -.12f, .12f, 0xFFDCA85E.toInt(), .18f); belt(body, .42f, .62f, 0xFFF6DBA8.toInt(), .14f); night(body)
    }

    private fun MutableList<InkStroke>.earth(body: Body) {
        disc(body, 0xFF3C8FE0.toInt())
        val green = 0xFF5DB36B.toInt()
        land(body, green, -.72f to -.5f, -.3f to -.8f, .08f to -.62f, -.12f to -.38f, -.2f to -.12f, -.45f to -.08f, -.62f to -.25f)
        land(body, green, -.32f to .02f, .02f to .08f, .14f to .3f, -.04f to .62f, -.2f to .84f, -.28f to .42f)
        land(body, green, .42f to -.62f, .8f to -.4f, .92f to 0f, .7f to .3f, .5f to .08f, .34f to -.24f)
        belt(body, -1f, -.86f, 0xFFF4F9FF.toInt(), .03f); belt(body, .88f, 1f, 0xFFF4F9FF.toInt(), 0f)
        blot(body, -.42f, .24f, .3f, .055f, 0xCCFFFFFF.toInt()); blot(body, .22f, -.28f, .34f, .06f, 0xCCFFFFFF.toInt()); blot(body, .34f, .56f, .26f, .05f, 0xCCFFFFFF.toInt())
        night(body)
    }

    private fun MutableList<InkStroke>.mars(body: Body) {
        disc(body, 0xFFDC6B43.toInt()); land(body, 0xFFB44E2F.toInt(), -.7f to -.1f, -.2f to -.3f, .3f to -.1f, .6f to .15f, .1f to .3f, -.4f to .2f)
        blot(body, -.2f, .58f, .28f, .12f, 0xFFB44E2F.toInt()); belt(body, -1f, -.8f, 0xFFFBEDE4.toInt(), .05f); night(body)
    }

    private fun MutableList<InkStroke>.jupiter(body: Body) {
        disc(body, 0xFFEBD3B0.toInt())
        belt(body, -1f, -.76f, 0xFFC9A27C.toInt()); belt(body, -.52f, -.26f, 0xFFC07F55.toInt()); belt(body, -.08f, .02f, 0xFFF7E8D0.toInt()); belt(body, .14f, .38f, 0xFFB9744C.toInt())
        belt(body, .56f, .66f, 0xFFD3A67E.toInt()); belt(body, .8f, 1f, 0xFFC9A27C.toInt(), 0f)
        blot(body, .16f, .4f, .25f, .15f, 0xFFF3DCC0.toInt()); blot(body, .16f, .4f, .19f, .105f, 0xFFD2553A.toInt()); night(body)
    }

    private fun MutableList<InkStroke>.saturn(body: Body) {
        // The far half of the rings lies behind the planet and the near half before it.
        fun rings(from: Double) {
            fun half(outer: Float, inner: Float, color: Int) {
                fun tilted(size: Float, at: Double): InkPoint { val u = size * cos(at).toFloat(); val v = size * .3f * sin(at).toFloat(); return body.at(u * .95f + v * .31f, -u * .31f + v * .95f) }
                add(fill(turn(from, from + PI, 32).map { tilted(outer, it) } + turn(from + PI, from, 32).map { tilted(inner, it) }, color))
            }
            half(1.95f, 1.62f, 0xFFD9BE8C.toInt()); half(1.56f, 1.28f, 0xFFF1E0B6.toInt())
        }
        rings(PI)
        disc(body, 0xFFEFD59A.toInt()); belt(body, -.7f, -.46f, 0xFFDDB973.toInt()); belt(body, -.2f, 0f, 0xFFF8E8C2.toInt()); belt(body, .3f, .5f, 0xFFDDB973.toInt()); belt(body, .78f, 1f, 0xFFD0A964.toInt(), 0f); night(body)
        rings(0.0)
    }

    private fun MutableList<InkStroke>.uranus(body: Body) {
        disc(body, 0xFF9ADBE0.toInt()); belt(body, -.9f, -.45f, 0xFFB8EAEC.toInt(), .12f); belt(body, .3f, .55f, 0xFF83CCD4.toInt(), .1f); night(body)
    }

    private fun MutableList<InkStroke>.neptune(body: Body) {
        disc(body, 0xFF4C74DE.toInt()); belt(body, -.62f, -.4f, 0xFF6C90EC.toInt(), .1f); belt(body, .42f, .62f, 0xFF3B5FC6.toInt(), .1f)
        blot(body, -.22f, .1f, .27f, .15f, 0xFF3452B4.toInt()); blot(body, .02f, -.14f, .24f, .045f, 0xFFDCE8FF.toInt()); night(body)
    }
}
