package com.allient.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val W = 1200f
private const val H = 1920f

class ShapeConnectionsTest {
    private fun shape(kind: ShapeKind, box: Rect, id: String = kind.name) = InkStroke("Fineliner", 0xFF000000.toInt(), 2f,
        ShapeGeometry.coded(kind, Offset(box.left / W, box.top / H), Offset(box.right / W, box.bottom / H), W, H).map { InkPoint(it.first.x, it.first.y, it.second) },
        id = id, engine = "shape-v1")

    private val a = shape(ShapeKind.Rectangle, Rect(100f, 100f, 300f, 200f), "a")
    private val b = shape(ShapeKind.Rectangle, Rect(700f, 800f, 900f, 900f), "b")

    private fun join(from: ShapeSide, to: ShapeSide, style: ConnectorStyle = ConnectorStyle(rounded = false), target: InkStroke = b) =
        ShapeConnections.draw(InkStroke("Pen", 1, 2f, emptyList(), id = "c"), style,
            ShapeConnections.endAt(a, from, W, H), ShapeConnections.endAt(target, to, W, H), W, H, false)

    private fun route(from: ShapeSide, to: ShapeSide, target: InkStroke = b) =
        ShapeConnections.route(ConnectorStyle(rounded = false), ShapeConnections.endAt(a, from, W, H), ShapeConnections.endAt(target, to, W, H), 2f)

    @Test fun aConnectorKnowsItsEndsAndStyle() {
        for (path in ConnectorPath.entries) for (end in ConnectorEnd.entries) {
            val style = ConnectorStyle(path, ConnectorEnd.None, end, path != ConnectorPath.Elbow)
            val c = join(ShapeSide.Right, ShapeSide.Up, style)
            assertEquals(style, ShapeConnections.style(c))
            assertEquals(Offset(300f, 150f), ShapeConnections.start(c, W, H))
            assertEquals(800f, ShapeConnections.end(c, W, H).y, .01f)
            assertEquals(end.solid, c.filled)
        }
    }

    @Test fun anErasedPieceIsNoConnector() {
        val c = join(ShapeSide.Right, ShapeSide.Up)
        assertFalse(ShapeConnections.isConnector(c.copy(points = c.points.drop(1))))
        assertFalse(ShapeConnections.isConnector(c.copy(engine = "legacy")))
    }

    @Test fun rightToTopTurnsOnce() = assertEquals(listOf(Offset(300f, 150f), Offset(800f, 150f), Offset(800f, 800f)), route(ShapeSide.Right, ShapeSide.Up))

    @Test fun shapesSideBySideAreJoinedStraightAcross() {
        for (gap in listOf(10f, 40f, 90f, 400f)) {
            val beside = shape(ShapeKind.Rectangle, Rect(300f + gap, 100f, 500f + gap, 200f))
            assertEquals(listOf(Offset(300f, 150f), Offset(300f + gap, 150f)), route(ShapeSide.Right, ShapeSide.Left, beside))
        }
    }

    @Test fun everyRouteHasRightAnglesLeavesBySideAndGoesAroundBothShapes() {
        val near = shape(ShapeKind.Rectangle, Rect(340f, 120f, 540f, 220f))
        for (target in listOf(b, near)) for (from in ShapeSide.entries) for (to in ShapeSide.entries) {
            val line = route(from, to, target); val name = "$from $to $line"
            for (i in 1 until line.size) assertTrue(abs(line[i].x - line[i - 1].x) < .6f || abs(line[i].y - line[i - 1].y) < .6f, name)
            val first = line[1] - line[0]; val last = line[line.size - 2] - line.last()
            assertTrue(first.x * from.dx + first.y * from.dy > 0f, name)
            assertTrue(last.x * to.dx + last.y * to.dy > 0f, name)
            if (target === b) for (step in 1 until 200) {
                val p = ShapeConnections.at(line, ShapeConnections.length(line) * step / 200f)
                assertFalse(Rect(102f, 102f, 298f, 198f).contains(p) || Rect(702f, 802f, 898f, 898f).contains(p), name)
            }
        }
    }

    @Test fun connectionPointsLieOnTheOutline() {
        val triangle = shape(ShapeKind.Triangle, Rect(100f, 100f, 300f, 300f))
        assertEquals(250f, ShapeConnections.node(triangle, ShapeSide.Right, W, H).x, .5f)
        assertEquals(300f, ShapeConnections.node(triangle, ShapeSide.Down, W, H).y, .5f)
        val round = shape(ShapeKind.Ellipse, Rect(100f, 100f, 300f, 300f))
        assertEquals(100f, ShapeConnections.node(round, ShapeSide.Left, W, H).x, .5f)
    }

    @Test fun shapesAreToldFromLines() {
        val box = Rect(100f, 100f, 300f, 300f)
        for (kind in listOf(ShapeKind.Rectangle, ShapeKind.Diamond, ShapeKind.Capsule, ShapeKind.Document, ShapeKind.PredefinedProcess, ShapeKind.Cylinder, ShapeKind.Ellipse))
            assertTrue(ShapeConnections.isShape(shape(kind, box), W, H), kind.name)
        for (kind in listOf(ShapeKind.Line, ShapeKind.Arrow, ShapeKind.DoubleArrow, ShapeKind.ElbowLine, ShapeKind.ElbowArrow, ShapeKind.SCurve, ShapeKind.WavyLine, ShapeKind.Curve))
            assertFalse(ShapeConnections.isShape(shape(kind, box), W, H), kind.name)
        assertFalse(ShapeConnections.isShape(join(ShapeSide.Right, ShapeSide.Up), W, H))
    }

    @Test fun theSmallestShapeUnderThePointIsTaken() {
        val frame = shape(ShapeKind.Rectangle, Rect(50f, 50f, 1000f, 1000f), "frame")
        assertEquals("a", ShapeConnections.shapeAt(listOf(a, frame), Offset(200f, 150f), 10f, W, H)?.id)
        assertEquals("frame", ShapeConnections.shapeAt(listOf(a, frame), Offset(500f, 500f), 10f, W, H)?.id)
        assertNull(ShapeConnections.shapeAt(listOf(a, b), Offset(500f, 500f), 10f, W, H))
    }

    @Test fun wordsLeaveAGap() {
        val gap = Rect(500f, 100f, 600f, 200f)
        val c = ShapeConnections.draw(InkStroke("Pen", 1, 2f, emptyList()), ConnectorStyle(rounded = false),
            ShapeConnections.endAt(a, ShapeSide.Right, W, H), ShapeConnections.endAt(b, ShapeSide.Up, W, H), W, H, false, listOf(gap))
        val lines = ShapeConnections.parts(c).filterNot { it.filled }
        assertEquals(3, lines.size) // two pieces of the line and the head's outline
        assertEquals(500f, lines[0].points.last().x * W, .1f); assertEquals(600f, lines[1].points.first().x * W, .1f)
    }

    @Test fun theNextShapeFindsAFreePlace() {
        val source = Rect(500f, 100f, 700f, 200f)
        val below = assertNotNull(ShapeConnections.nextBox(source, ShapeSide.Down, emptyList(), W, H, false))
        assertEquals(500f, below.left); assertTrue(below.top > 200f)
        val beside = assertNotNull(ShapeConnections.nextBox(source, ShapeSide.Down, listOf(below), W, H, false))
        assertFalse(beside.overlaps(below)); assertTrue(beside.top > 200f)
        assertNull(ShapeConnections.nextBox(Rect(0f, 0f, 1200f, 100f), ShapeSide.Right, emptyList(), W, H, false))
        assertNotNull(ShapeConnections.nextBox(Rect(0f, 0f, 1200f, 100f), ShapeSide.Right, emptyList(), W, H, true))
    }

    private val right get() = ShapeConnections.endAt(a, ShapeSide.Right, W, H)
    private fun bent(from: ShapeConnections.End, to: ShapeConnections.End, run: Int, at: Offset, bends: List<Offset> = emptyList()) =
        ShapeConnections.bent(from, to, ShapeConnections.corners(from, to, bends, 2f), run, at, 12f, 2f)

    private fun assertLine(expected: List<Offset>, actual: List<Offset>) {
        assertEquals(expected.size, actual.size, "$actual")
        expected.zip(actual).forEach { (p, q) -> assertTrue((p - q).getDistance() < .01f, "$expected $actual") }
    }

    @Test fun aRunMovedByHandKeepsItsPlaceWhileTheShapesMove() {
        val top = ShapeConnections.endAt(b, ShapeSide.Up, W, H)
        val bends = bent(right, top, 0, Offset(500f, 50f))
        assertLine(listOf(Offset(360f, 150f), Offset(360f, 50f), Offset(800f, 50f)), bends)
        val c = ShapeConnections.draw(InkStroke("Pen", 1, 2f, emptyList()), ConnectorStyle(), right, top, W, H, false, bends = bends)
        assertEquals(ConnectorStyle(), ShapeConnections.style(c))
        ShapeConnections.bends(c, W, H).zip(bends).forEach { (p, q) -> assertTrue((p - q).getDistance() < .01f) }
        // The corners are not ink: the first part starts at the shape.
        assertEquals(300f, ShapeConnections.parts(c).first().points.first().x * W, .01f)
        // The other shape goes lower and right: the moved run stays at y = 50.
        val moved = shape(ShapeKind.Rectangle, Rect(900f, 1000f, 1100f, 1100f))
        assertLine(listOf(Offset(300f, 150f), Offset(360f, 150f), Offset(360f, 50f), Offset(1000f, 50f), Offset(1000f, 1000f)),
            ShapeConnections.corners(right, ShapeConnections.endAt(moved, ShapeSide.Up, W, H), bends, 2f))
        // Taken by another side, the line gets one more run there.
        assertLine(listOf(Offset(300f, 150f), Offset(360f, 150f), Offset(360f, 50f), Offset(640f, 50f), Offset(640f, 850f), Offset(700f, 850f)),
            ShapeConnections.corners(right, ShapeConnections.endAt(b, ShapeSide.Left, W, H), bends, 2f))
    }

    @Test fun aRunBackInLineLetsTheConnectorFindItsWay() =
        assertTrue(bent(right, ShapeConnections.endAt(b, ShapeSide.Up, W, H), 0, Offset(500f, 156f)).isEmpty())

    @Test fun aStraightConnectorCanGoAround() {
        val beside = shape(ShapeKind.Rectangle, Rect(700f, 100f, 900f, 200f))
        assertLine(listOf(Offset(360f, 150f), Offset(360f, 400f), Offset(640f, 400f), Offset(640f, 150f)),
            bent(right, ShapeConnections.endAt(beside, ShapeSide.Left, W, H), 0, Offset(500f, 400f)))
    }

    @Test fun movedRunsKeepRightAnglesAndLeaveBothShapesByTheirSides() {
        val near = shape(ShapeKind.Rectangle, Rect(340f, 120f, 540f, 220f))
        for (target in listOf(b, near)) for (from in ShapeSide.entries) for (to in ShapeSide.entries) {
            val one = ShapeConnections.endAt(a, from, W, H); val two = ShapeConnections.endAt(target, to, W, H)
            val runs = ShapeConnections.corners(one, two, emptyList(), 2f).size - 1
            for (run in 0 until runs) for (at in listOf(Offset(20f, 20f), Offset(320f, 160f), Offset(600f, 500f), Offset(1150f, 1500f))) {
                val line = ShapeConnections.corners(one, two, bent(one, two, run, at), 2f); val name = "$from $to $run $at $line"
                assertEquals(one.at, line.first(), name); assertEquals(two.at, line.last(), name)
                for (i in 1 until line.size) assertTrue(abs(line[i].x - line[i - 1].x) < .6f || abs(line[i].y - line[i - 1].y) < .6f, name)
                val first = line[1] - line[0]; val last = line[line.size - 2] - line.last()
                assertTrue(first.x * from.dx + first.y * from.dy > 0f, name); assertTrue(last.x * to.dx + last.y * to.dy > 0f, name)
            }
        }
    }

    @Test fun theFastRouteIsTheOneTheSlowSearchChose() {
        val random = kotlin.random.Random(5)
        fun end(): ShapeConnections.End {
            val left = random.nextFloat() * 1000f; val top = random.nextFloat() * 1600f
            if (random.nextInt(6) == 0) return ShapeConnections.End(Offset(left, top))
            val kind = listOf(ShapeKind.Rectangle, ShapeKind.Diamond, ShapeKind.Triangle)[random.nextInt(3)]
            return ShapeConnections.endAt(shape(kind, Rect(left, top, left + 20f + random.nextFloat() * 300f, top + 20f + random.nextFloat() * 300f)), ShapeSide.entries[random.nextInt(4)], W, H)
        }
        repeat(4000) {
            val from = end(); val to = end()
            assertEquals(LegacyElbow.route(from, to, 60f), ShapeConnections.elbow(from, to, 60f), "$from $to")
        }
    }

    @Test fun aLineWhoseWordsCoverItStaysALine() {
        val plain = ConnectorStyle(path = ConnectorPath.Straight, start = ConnectorEnd.None, end = ConnectorEnd.None)
        val base = InkStroke("Fineliner", 0, 2f, emptyList(), engine = "shape-v1")
        val from = ShapeConnections.End(Offset(300f, 500f)); val to = ShapeConnections.End(Offset(360f, 500f))
        val covered = ShapeConnections.draw(base, plain, from, to, W, H, false, listOf(Rect(250f, 480f, 420f, 520f)))
        assertEquals(plain, ShapeConnections.style(covered))
        assertEquals(1, ShapeConnections.parts(covered).size)
    }
}
