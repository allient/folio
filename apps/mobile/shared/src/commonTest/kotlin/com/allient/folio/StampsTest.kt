package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StampsTest {
    @Test fun idsAreUniqueAndGroupsKnown() {
        assertEquals(Stamps.all.size, Stamps.all.map { it.id }.toSet().size)
        Stamps.all.forEach { assertTrue(it.group in Stamps.groups, "${it.id} has unknown group ${it.group}") }
        Stamps.groups.forEach { assertTrue(Stamps.inGroup(it).isNotEmpty(), "group $it is empty") }
    }

    @Test fun everyStampStaysInItsBox() {
        for (stamp in Stamps.all) {
            val line = Stamps.outline(stamp)
            assertTrue(line.size >= 6, "${stamp.id} draws nothing")
            assertEquals(Stamps.LIFT, line[2], "${stamp.id} must start with a lift")
            val (l, t, r, b) = Stamps.bounds(line)
            assertTrue(l >= -.5f && t >= -.5f && r <= 100.5f && b <= 100.5f, "${stamp.id} leaves its box: $l $t $r $b")
            assertTrue(r - l > 5f || b - t > 5f, "${stamp.id} is too small")
        }
    }

    @Test fun pathsBecomeCodedLines() {
        val s = stamp("t", Stamps.TEACHING) { line(0f, 0f, 10f, 0f); dashed(0f, 10f, 10f, 10f); rect(0f, 20f, 10f, 10f) }
        val line = Stamps.outline(s)
        val codes = (0 until line.size / 3).map { line[it * 3 + 2] }
        assertEquals(listOf(Stamps.LIFT, Stamps.EDGE, Stamps.LIFT, Stamps.HIDDEN, Stamps.LIFT, Stamps.EDGE, Stamps.EDGE, Stamps.EDGE, Stamps.EDGE), codes)
        // A closed rectangle returns to its first corner.
        assertEquals(0f, line[line.size - 3]); assertEquals(20f, line[line.size - 2])
    }

    @Test fun smoothLinesPassThroughTheirEnds() {
        val s = stamp("c", Stamps.TEACHING) { curve(0f, 0f, 50f, 100f, 100f, 0f) }
        val line = Stamps.outline(s)
        assertEquals(0f, line[0]); assertEquals(0f, line[1])
        assertEquals(100f, line[line.size - 3]); assertEquals(0f, line[line.size - 2])
        assertTrue(line.size / 3 > 3)
    }

    @Test fun placingKeepsShapeAndCentre() {
        val square = stamp("sq", Stamps.TEACHING) { rect(20f, 40f, 40f, 20f) }
        // A 40 x 20 drawing, 200 px on its long side, centred on a 1000 x 2000 page.
        val placed = Stamps.placed(square, .5f, .5f, 200f, 1000f, 2000f)
        val (l, t, r, b) = Stamps.bounds(placed)
        assertEquals(.4f, l, 1e-4f); assertEquals(.6f, r, 1e-4f)
        assertEquals(.475f, t, 1e-4f); assertEquals(.525f, b, 1e-4f)
        assertEquals(Stamps.LIFT, placed[2])
    }

    @Test fun recentListMovesToFront() {
        assertEquals(listOf("b", "a", "c"), Stamps.withRecent(listOf("a", "b", "c"), "b"))
        assertEquals(8, Stamps.withRecent((1..10).map { "$it" }, "x").size)
    }

    @Test fun shapeHelpersClose() {
        val s = stamp("o", Stamps.TEACHING) { circle(50f, 50f, 20f); roundRect(10f, 10f, 30f, 20f, 5f); arrow(0f, 50f, 40f, 50f) }
        assertEquals(4, s.paths.size)
        val (l, _, r, _) = Stamps.bounds(Stamps.outline(stamp("c", Stamps.TEACHING) { circle(50f, 50f, 20f) }))
        assertEquals(30f, l, .01f); assertEquals(70f, r, .01f)
    }

    private fun points(stamp: Stamps.Stamp) = Stamps.placed(stamp, .5f, .5f, 200f, 600f, 960f).let { line ->
        (0 until line.size / 3).map { InkPoint(line[it * 3], line[it * 3 + 1], line[it * 3 + 2]) }
    }

    @Test fun aFillPaintsTheClosedLinesOfAStamp() {
        // Two outlines, one inside the other and drawn the other way round, and an open line.
        val s = stamp("f", Stamps.TEACHING) {
            shape(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f); shape(20f, 20f, 20f, 40f, 40f, 40f, 40f, 20f); line(0f, 0f, 50f, 50f, 90f, 10f)
        }
        val fills = SolidPen.fills(points(s))
        assertEquals(2, fills.size)
        fun turn(line: List<InkPoint>) = line.indices.sumOf { i -> val a = line[i]; val b = line[(i + 1) % line.size]; (a.x * b.y - b.x * a.y).toDouble() }
        assertTrue(fills.all { turn(it) > 0 }, "Outlines that turn the same way leave no hole")
        assertTrue(SolidPen.fills(points(stamp("o", Stamps.TEACHING) { line(0f, 0f, 50f, 50f, 90f, 10f) })).isEmpty())
    }

    @Test fun everyClosedPathOfEveryStampCanBeFilled() {
        for (stamp in Stamps.all) {
            val closed = stamp.paths.count { it.closed && it.points.size >= 6 }
            assertTrue(SolidPen.fills(points(stamp)).size >= closed, "${stamp.id}: $closed closed lines")
        }
    }

    @Test fun aSolidIsStillFilledByItsSilhouette() {
        for (kind in SolidPen.kinds) {
            val coded = SolidPen.points(kind, androidx.compose.ui.geometry.Offset(.1f, .1f), androidx.compose.ui.geometry.Offset(.5f, .5f))!!
                .map { (at, code) -> InkPoint(at.x, at.y, code) }
            assertEquals(listOf(SolidPen.silhouette(coded)), SolidPen.fills(coded), "$kind")
        }
    }
}
