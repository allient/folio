package com.allient.folio

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Arrows drawn by hand and held (issue #56): every kind of its table, turned, small and large, with a hand that shakes. */
class ArrowGestureTest {
    private val none = ConnectorEnd.None
    private val head = ConnectorEnd.Arrow

    /** How the head is drawn once the line is at its point: back to it between its sides, closed, round at the point, or begun short of it. */
    private enum class HeadKind { Retraced, Across, Closed, Beyond }

    private fun arc(cx: Float, cy: Float, r: Float, from: Double, to: Double, steps: Int = 40) = List(steps + 1) {
        val a = (from + (to - from) * it / steps) * PI / 180; Offset(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat())
    }

    /** The points of a head at the end of [line], [size] long and opening [open] degrees to each side. */
    private fun headOf(line: List<Offset>, kind: HeadKind, size: Float, open: Double = 32.0): List<Offset> {
        val tip = line.last(); var i = line.lastIndex
        while (i > 0 && (line[i] - tip).getDistance() < size * .5f) i--
        val u = (line[i] - tip) / (line[i] - tip).getDistance()
        fun side(sign: Int): Offset { val a = open * sign * PI / 180; val c = cos(a).toFloat(); val s = sin(a).toFloat(); return tip + Offset(u.x * c - u.y * s, u.x * s + u.y * c) * size }
        return when (kind) {
            HeadKind.Retraced -> listOf(side(1), tip, side(-1))
            HeadKind.Across -> listOf(side(1), side(-1))
            HeadKind.Closed -> listOf(side(1), side(-1), tip)
            HeadKind.Beyond -> listOf(side(1), tip - u * size * .15f, side(-1))
        }
    }

    private fun turned(points: List<Offset>, degrees: Int, scale: Float): List<Offset> {
        val a = degrees * PI / 180; val c = cos(a).toFloat(); val s = sin(a).toFloat()
        return points.map { Offset((it.x * c - it.y * s) * scale + 3000f, (it.x * s + it.y * c) * scale + 3000f) }
    }

    /** As a pen reports it: a point every few units, each a little off, and still at the end of the hold. */
    private fun pen(points: List<Offset>, random: Random, held: Boolean = true): FloatArray {
        val out = ArrayList<Offset>()
        points.zipWithNext { p, q ->
            val steps = ((q - p).getDistance() / 5f).toInt().coerceAtLeast(1)
            repeat(steps) { out += p + (q - p) * (it / steps.toFloat()) + Offset(random.nextFloat() - .5f, random.nextFloat() - .5f) * 2f }
        }
        repeat(if (held) 20 else 1) { out += points.last() + Offset(random.nextFloat() - .5f, random.nextFloat() - .5f) }
        return FloatArray(out.size * 2) { if (it % 2 == 0) out[it / 2].x else out[it / 2].y }
    }

    private val straight = List(21) { Offset(it * 15f, 0f) }
    private val lines: Map<String, Pair<List<Offset>, ConnectorPath>> = mapOf(
        "straight" to (straight to ConnectorPath.Straight),
        "curved" to (arc(0f, 0f, 260f, 180.0, 275.0) to ConnectorPath.Free),
        "gently curved" to (arc(0f, 0f, 400f, 200.0, 250.0) to ConnectorPath.Free),
        "corner" to (listOf(Offset(0f, 0f), Offset(240f, 4f), Offset(236f, 220f)) to ConnectorPath.Free),
        "U turn with corners" to (listOf(Offset(0f, 0f), Offset(300f, 0f), Offset(300f, 160f), Offset(60f, 160f)) to ConnectorPath.Elbow),
        "round U turn" to (listOf(Offset(0f, -120f)) + arc(200f, 0f, 120f, -90.0, 90.0) + Offset(20f, 120f) to ConnectorPath.Free),
        "loop back to the start" to (arc(0f, 0f, 170f, 100.0, 420.0) to ConnectorPath.Free),
        "cycle" to (arc(0f, 0f, 170f, -170.0, 110.0) to ConnectorPath.Free),
        "zigzag" to (listOf(Offset(0f, 0f), Offset(120f, 170f), Offset(240f, 0f), Offset(360f, 170f), Offset(480f, 0f)) to ConnectorPath.Free),
    )

    private fun near(expected: Offset, actual: Offset, within: Float, what: String) = assertTrue((expected - actual).getDistance() <= within, "$what: $actual, not $expected")

    /** Runs [check] on [line] at every turn and at three sizes. */
    private fun everyWay(line: List<Offset>, check: (List<Offset>, Float, Random, String) -> Unit) {
        for (degrees in 0 until 360 step 15) for (scale in listOf(.35f, 1f, 3f)) check(turned(line, degrees, scale), scale, Random(degrees * 7 + 1), "turned $degrees at $scale")
    }

    @Test fun everyLineWithAHeadIsAnArrowWhicheverWayItPoints() {
        for ((name, line) in lines) for (kind in HeadKind.entries) everyWay(line.first) { at, scale, random, how ->
            val arrow = assertNotNull(recognizeArrow(pen(at + headOf(at, kind, 60f * scale), random), 30f), "$name, $kind, $how")
            assertEquals(none to head, arrow.start to arrow.end, "$name, $kind, $how")
            near(at.first(), arrow.from, 15f * scale + 3f, "$name, $kind, $how, tail"); near(at.last(), arrow.to, 20f * scale + 3f, "$name, $kind, $how, point")
            if (!how.contains("turned") || how.startsWith("turned 0 ")) assertEquals(line.second, arrow.path, "$name, $kind, $how")
        }
    }

    @Test fun headFirstAndThenTheLine() {
        for ((name, line) in lines) everyWay(line.first) { at, scale, random, how ->
            val drawn = (at + headOf(at, HeadKind.Retraced, 60f * scale)).asReversed()
            val arrow = assertNotNull(recognizeArrow(pen(drawn, random), 30f), "$name $how")
            assertEquals(head to none, arrow.start to arrow.end, "$name $how"); near(at.last(), arrow.from, 20f * scale + 3f, "$name $how")
        }
    }

    @Test fun aHeadAtEachEnd() {
        for ((name, line) in lines) everyWay(line.first) { at, scale, random, how ->
            val back = at.asReversed()
            val drawn = headOf(back, HeadKind.Retraced, 55f * scale) + at + headOf(at, HeadKind.Retraced, 55f * scale)
            val arrow = assertNotNull(recognizeArrow(pen(drawn, random), 30f), "$name $how")
            assertEquals(head to head, arrow.start to arrow.end, "$name $how")
        }
    }

    // A line that ends in a flat T stops something: it was made an arrow more often than arrows were.
    @Test fun aFlatBarIsABarAndNotAHead() = everyWay(straight) { at, scale, random, how ->
        for (slant in listOf(-10.0, 0.0, 10.0)) {
            val u = (at.last() - at.first()) / (at.last() - at.first()).getDistance(); val a = (90 + slant) * PI / 180
            val v = Offset((u.x * cos(a) - u.y * sin(a)).toFloat(), (u.x * sin(a) + u.y * cos(a)).toFloat()) * 50f * scale
            val arrow = assertNotNull(recognizeArrow(pen(at + listOf(at.last() + v, at.last() - v), random), 30f), "$how, slant $slant")
            assertEquals(none to ConnectorEnd.Bar, arrow.start to arrow.end, "$how, slant $slant")
        }
    }

    @Test fun theLineAndTheHeadCanBeTwoStrokes() {
        for ((name, line) in lines) for (gap in listOf(0f, 8f)) everyWay(line.first) { at, scale, random, how ->
            val v = headOf(at, HeadKind.Retraced, 60f * scale).map { it + Offset(gap, -gap) * scale }
            for (headFirst in listOf(false, true)) for (reversed in listOf(false, true)) {
                val shaft = pen(if (reversed) at.asReversed() else at, random, held = headFirst); val tip = pen(v, random, held = !headFirst)
                val arrow = assertNotNull(if (headFirst) recognizeArrow(shaft, 30f, tip) else recognizeArrow(tip, 30f, shaft), "$name $how gap $gap, head first $headFirst, reversed $reversed")
                assertEquals(head, arrow.end)
                near(at.last(), arrow.to, 35f * scale + 3f, "$name $how")
            }
        }
    }

    @Test fun aHeadElsewhereIsNotOfThatLine() {
        val random = Random(3)
        val v = listOf(Offset(0f, 0f), Offset(50f, 30f), Offset(0f, 60f))
        assertNull(recognizeArrow(pen(v.map { it + Offset(150f, 200f) }, random), 30f, pen(straight, random)), "Below its middle")
        assertNull(recognizeArrow(pen(v.map { it + Offset(140f, -30f) }, random), 30f, pen(straight, random)), "On its middle")
        assertNull(recognizeArrow(pen(listOf(Offset(300f, 0f), Offset(300f, 60f)), random), 30f, pen(straight, random)), "A plain line")
    }

    @Test fun shapesAndWritingAreNoArrows() = repeat(24) { turn ->
        val random = Random(turn)
        fun drawn(vararg p: Pair<Float, Float>) = pen(turned(p.map { Offset(it.first, it.second) }, turn * 15, 1f), random)
        fun not(what: String, points: FloatArray) = recognizeArrow(points, 30f).let { assertNull(it, "$what turned ${turn * 15} became ${it?.path} ${it?.start} ${it?.end}") }
        not("A line", drawn(0f to 0f, 400f to 5f))
        not("A box", drawn(0f to 0f, 400f to 0f, 400f to 250f, 0f to 250f, 0f to 0f))
        not("A flat box", drawn(0f to 0f, 400f to 0f, 400f to 80f, 0f to 80f, 0f to 0f))
        not("A box past its corner", drawn(0f to 0f, 0f to 250f, 400f to 250f, 400f to 0f, -30f to 0f))
        not("A triangle", drawn(200f to 0f, 400f to 350f, 0f to 350f, 200f to 0f))
        not("A thin triangle", drawn(0f to 0f, 400f to 60f, 400f to -60f, 0f to 0f))
        not("A diamond", drawn(0f to 0f, 150f to 200f, 0f to 400f, -150f to 200f, 0f to 0f))
        not("A tick", drawn(0f to 0f, 60f to 80f, 220f to -150f))
        not("A 7", drawn(0f to 0f, 120f to 0f, 40f to 220f))
        not("A Z", drawn(0f to 0f, 200f to 0f, 0f to 200f, 200f to 200f))
        not("A W", drawn(0f to 0f, 60f to 200f, 120f to 20f, 180f to 200f, 240f to 0f))
        not("A corner", drawn(0f to 0f, 300f to 0f, 300f to 200f))
        not("A scribble", drawn(0f to 0f, 300f to 10f, 0f to 20f, 300f to 30f, 0f to 40f, 300f to 50f))
        not("Half a head", drawn(0f to 0f, 400f to 0f, 330f to 45f))
        not("A circle", pen(arc(300f, 300f, 200f, 0.0, 365.0), random))
        not("A spiral", pen(List(120) { val a = it * .15; Offset((it * 2f) * cos(a).toFloat(), (it * 2f) * sin(a).toFloat()) }, random))
    }

    @Test fun aSmoothLineIsAsItWasDrawn() {
        for (name in listOf("curved", "round U turn", "loop back to the start", "cycle")) {
            val at = lines.getValue(name).first
            val arrow = assertNotNull(recognizeArrow(pen(at + headOf(at, HeadKind.Retraced, 60f), Random(5)), 30f))
            assertTrue(arrow.rounded, name)
            val line = ShapeConnections.smooth(listOf(arrow.from) + arrow.via + arrow.to)
            for (p in at) assertTrue(ShapeConnections.nearest(line, p).second < 22f, "$name at $p")
            assertTrue(arrow.via.size <= 6, "$name has few points to move: ${arrow.via.size}")
        }
    }

    @Test fun aFreeArrowKeepsItsPointsAndFollowsItsEnds() {
        val style = ConnectorStyle(ConnectorPath.Free, none, head, true)
        val via = listOf(Offset(200f, 100f), Offset(400f, 100f))
        val c = ShapeConnections.draw(InkStroke("Pen", 1, 2f, emptyList()), style, ShapeConnections.End(Offset(100f, 300f)), ShapeConnections.End(Offset(500f, 300f)), 600f, 600f, false, bends = via)
        assertEquals(style, ShapeConnections.style(c))
        ShapeConnections.bends(c, 600f, 600f).zip(via).forEach { (p, q) -> near(q, p, .01f, "Kept") }
        val both = ShapeConnections.bends(c, Offset(110f, 310f), Offset(510f, 310f), 600f, 600f)
        both.zip(via).forEach { (p, q) -> near(q + Offset(10f, 10f), p, .01f, "Moved whole") }
        val one = ShapeConnections.bends(c, Offset(100f, 300f), Offset(590f, 300f), 600f, 600f)
        assertTrue(one[1].x - via[1].x > one[0].x - via[0].x && one[0].x > via[0].x, "The nearer to the end that moved, the more")
        assertTrue(ShapeConnections.parts(c).none { part -> part.points.size == 2 && part.points.any { it.x == via[0].x / 600f } }, "Its points are not ink")
    }
}
