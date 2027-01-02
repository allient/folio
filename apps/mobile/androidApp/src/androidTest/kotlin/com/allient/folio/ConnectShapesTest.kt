package com.allient.folio

import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val W = 1200
private const val H = 1920

/** Joining shapes: arrow buttons, dragging, what comes next, words, and everything following. On a page and on the infinite canvas. */
@RunWith(AndroidJUnit4::class)
class ConnectShapesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var saves = 0

    private fun onBoth(block: (InkCanvasView) -> Unit) = listOf(false, true).forEach { infinite ->
        instrumentation.runOnMainSync {
            val canvas = InkCanvasView(instrumentation.targetContext) {}
            canvas.infiniteCanvas = infinite
            canvas.layout(0, 0, W, H)
            canvas.threshold = .1f
            canvas.layers = listOf(InkLayer("ink", "Layer 1")); canvas.activeLayerId = "ink"
            canvas.mode = CanvasMode.Lasso
            saves = 0
            canvas.onStrokesChanged = { saves++ }; canvas.onGroupChanged = { _, _, _, _ -> saves++ }
            canvas.strokes = listOf(box("a", Rect(300f, 500f, 500f, 600f)), box("b", Rect(700f, 1200f, 900f, 1300f)))
            canvas.selectedStrokeIds = setOf("a")
            block(canvas)
        }
    }

    private fun box(id: String, r: Rect, kind: ShapeKind = ShapeKind.Rectangle) = InkStroke("Fineliner", Color.BLACK, 2f,
        ShapeGeometry.coded(kind, Offset(r.left / W, r.top / H), Offset(r.right / W, r.bottom / H), 1200f, 1920f).map { InkPoint(it.first.x, it.first.y, it.second) }, id = id, engine = "shape-v1")

    private fun InkCanvasView.send(action: Int, p: Offset, finger: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { x = p.x; y = p.y; pressure = .6f; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, if (finger) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event); event.recycle()
    }
    private fun InkCanvasView.drag(from: Offset, to: Offset, finger: Boolean = false) {
        send(MotionEvent.ACTION_DOWN, from, finger)
        for (i in 1..8) send(MotionEvent.ACTION_MOVE, from + (to - from) * (i / 8f), finger)
        send(MotionEvent.ACTION_UP, to, finger)
    }
    private fun InkCanvasView.tap(p: Offset) { send(MotionEvent.ACTION_DOWN, p); send(MotionEvent.ACTION_UP, p) }
    private fun InkCanvasView.button(side: ShapeSide) = connect.buttons().first { it.first == side }.second
    private fun InkCanvasView.arrow() = strokes.single { ShapeConnections.isConnector(it) }
    private fun ends(c: InkStroke) = ShapeConnections.start(c, 1200f, 1920f) to ShapeConnections.end(c, 1200f, 1920f)
    private fun assertAt(x: Float, y: Float, p: Offset) { assertEquals("$p", x, p.x, 1.5f); assertEquals("$p", y, p.y, 1.5f) }
    private fun InkCanvasView.joined(finger: Boolean = false): InkStroke { drag(button(ShapeSide.Right), Offset(800f, 1215f), finger); return arrow() }

    @Test fun draggingAButtonOntoAShapeJoinsThem() = onBoth { canvas ->
        // The finger first: right after the pen it would be taken for the palm.
        for (finger in listOf(true, false)) {
            canvas.strokes = canvas.strokes.filterNot { ShapeConnections.isConnector(it) }; canvas.selectedStrokeIds = setOf("a"); saves = 0
            canvas.drag(canvas.button(ShapeSide.Right), Offset(800f, 1215f), finger)
            val (from, to) = ends(canvas.arrow())
            assertAt(500f, 550f, from); assertAt(800f, 1200f, to)
            assertEquals(1, saves); assertEquals(setOf(canvas.arrow().id), canvas.selectedStrokeIds)
            assertEquals(3, canvas.strokes.size)
        }
    }

    @Test fun anArrowLetGoOnPaperStaysFree() = onBoth { canvas ->
        canvas.drag(canvas.button(ShapeSide.Down), Offset(400f, 900f))
        assertAt(400f, 900f, ends(canvas.arrow()).second)
    }

    @Test fun aTapOnAButtonAsksWhatComesNext() = onBoth { canvas ->
        var asked: Pair<String, ShapeSide>? = null
        canvas.connect.onNext = { id, side -> asked = id to side }
        ShapeSide.entries.forEach { side -> canvas.tap(canvas.button(side)); assertEquals("a" to side, asked) }
        assertEquals(0, saves); assertEquals(2, canvas.strokes.size)
    }

    @Test fun theNextShapeIsJoinedAndSelected() = onBoth { canvas ->
        assertTrue(canvas.connect.addNext("a", ShapeSide.Down, ShapeKind.Diamond, "Is it ready?"))
        assertEquals(1, saves)
        val next = canvas.strokes.single { it.id in canvas.selectedStrokeIds }
        val (from, to) = ends(canvas.arrow())
        assertAt(400f, 600f, from); assertAt(400f, next.bounds.top * H, to)
        assertEquals(next.bounds.right - next.bounds.left, 200f / W, .002f)
        assertEquals("Is it ready?", canvas.texts.single().text.replace("\n", " "))
        // The chain goes on from the new shape.
        assertTrue(canvas.connect.addNext(next.id, ShapeSide.Right, null, ""))
        assertEquals(2, canvas.strokes.count { ShapeConnections.isConnector(it) })
    }

    @Test fun aCircleStaysInLineWithTheShapeBefore() = onBoth { canvas ->
        assertTrue(canvas.connect.addNext("a", ShapeSide.Down, ShapeKind.Circle, ""))
        val (from, to) = ends(canvas.arrow())
        assertEquals(400f, from.x, 1.5f); assertEquals(400f, to.x, 1.5f)
    }

    @Test fun aPageWithoutRoomSaysSo() = onBoth { canvas ->
        canvas.strokes = listOf(box("a", Rect(20f, 500f, 1180f, 600f)))
        assertEquals(canvas.infiniteCanvas, canvas.connect.addNext("a", ShapeSide.Right, null, ""))
    }

    @Test fun anArrowFollowsMovingStretchingAndTurning() = onBoth { canvas ->
        canvas.joined()
        canvas.selectedStrokeIds = setOf("b")
        canvas.drag(Offset(800f, 1250f), Offset(840f, 1450f))
        assertAt(840f, 1400f, ends(canvas.arrow()).second); assertAt(500f, 550f, ends(canvas.arrow()).first)
        // The right side grip widens the first box: its arrow starts from the new edge.
        canvas.selectedStrokeIds = setOf("a")
        canvas.drag(Offset(508f, 550f), Offset(608f, 550f))
        val a = canvas.strokes.first { it.id == "a" }
        assertTrue(a.bounds.right * W > 560f); assertAt(a.bounds.right * W, 550f, ends(canvas.arrow()).first)
        assertAt(840f, 1400f, ends(canvas.arrow()).second)
        assertTrue(ShapeConnections.isConnector(canvas.arrow()))
    }

    @Test fun anEndMovesToAnotherShape() = onBoth { canvas ->
        val made = canvas.joined()
        canvas.strokes = canvas.strokes + box("c", Rect(300f, 1500f, 500f, 1600f))
        saves = 0
        canvas.drag(ends(made).second, Offset(490f, 1550f))
        val (from, to) = ends(canvas.arrow())
        assertAt(500f, 550f, from); assertAt(500f, 1550f, to)
        assertEquals(made.id, canvas.arrow().id); assertEquals(1, saves)
    }

    @Test fun wordsSitOnTheArrowAndGoAlong() = onBoth { canvas ->
        val id = canvas.joined().id
        val whole = ShapeConnections.parts(canvas.arrow()).size
        saves = 0
        canvas.connect.write(id, "yes", 14f, null)
        assertEquals(1, saves)
        assertEquals("the line leaves a gap", whole + 1, ShapeConnections.parts(canvas.arrow()).size)
        val before = canvas.textBox(canvas.texts.single()).center
        canvas.selectedStrokeIds = setOf("b"); saves = 0
        canvas.drag(Offset(800f, 1250f), Offset(800f, 1650f))
        assertEquals(1, saves)
        assertTrue(canvas.textBox(canvas.texts.single()).center.y > before.y + 50f)
        assertEquals(whole + 1, ShapeConnections.parts(canvas.arrow()).size)
        canvas.connect.write(id, "", 14f, null)
        assertTrue(canvas.texts.isEmpty()); assertEquals(whole, ShapeConnections.parts(canvas.arrow()).size)
    }

    @Test fun wordsInAShapeGoWithIt() = onBoth { canvas ->
        canvas.connect.write("a", "Start", 14f, null)
        assertAt(400f, 550f, canvas.textBox(canvas.texts.single()).center)
        // Away from the middle, the words of another note stay.
        canvas.texts = canvas.texts + InkText(id = "other", text = "x", x = 310f / W, y = 530f / H, size = 8f)
        canvas.drag(Offset(450f, 590f), Offset(470f, 890f))
        val a = canvas.strokes.first { it.id == "a" }.bounds
        assertAt((a.left + a.right) / 2 * W, (a.top + a.bottom) / 2 * H, canvas.textBox(canvas.texts.first { it.text == "Start" }).center)
        assertEquals(530f / H, canvas.texts.first { it.id == "other" }.y, .0001f)
        assertEquals("Start", canvas.connect.wordsOf("a")?.text)
    }

    @Test fun deletingWordsClosesTheGap() = onBoth { canvas ->
        val id = canvas.joined().id
        val whole = ShapeConnections.parts(canvas.arrow()).size
        canvas.connect.write(id, "yes", 14f, null)
        val before = NotebookPage(id = "p", strokes = canvas.strokes, texts = canvas.texts, layers = canvas.layers)
        val after = canvas.connect.relabelled(before, before.copy(texts = emptyList()))
        assertEquals(whole, ShapeConnections.parts(after.strokes.single { ShapeConnections.isConnector(it) }).size)
    }

    @Test fun theStyleChangesAndIsStored() = onBoth { canvas ->
        val made = canvas.joined()
        val style = ConnectorStyle(ConnectorPath.Curved, ConnectorEnd.CircleOpen, ConnectorEnd.Bar, false)
        canvas.connect.restyle(made.id, style) { it.copy(width = 5f, color = Color.RED, lineStyle = "dashed") }
        val stored = canvas.arrow()
        assertEquals(style, ShapeConnections.style(stored)); assertEquals(5f, stored.width, 0f)
        assertEquals(ends(made).first, ends(stored).first)
    }

    @Test fun aTapSelectsAShapeOrAnArrow() = onBoth { canvas ->
        canvas.joined(); canvas.selectedStrokeIds = emptySet()
        canvas.tap(Offset(720f, 1290f)); assertEquals(setOf("b"), canvas.selectedStrokeIds)
        canvas.selectedStrokeIds = emptySet()
        canvas.tap(Offset(700f, 552f)); assertEquals(setOf(canvas.arrow().id), canvas.selectedStrokeIds)
        // The empty corner between the two ends is not the arrow.
        canvas.selectedStrokeIds = emptySet()
        canvas.tap(Offset(600f, 900f)); assertTrue(canvas.selectedStrokeIds.isEmpty())
    }

    @Test fun theShapesToolJoinsLinesDrawnFromShapeToShape() = onBoth { canvas ->
        canvas.selectedStrokeIds = emptySet(); canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Arrow
        canvas.drag(Offset(510f, 555f), Offset(800f, 1190f))
        val (from, to) = ends(canvas.arrow())
        assertAt(500f, 550f, from); assertAt(800f, 1200f, to)
        // Away from any shape an arrow can be changed the same way (issue #56); a line stays a plain one.
        canvas.selectedStrokeIds = emptySet()
        canvas.drag(Offset(100f, 1500f), Offset(300f, 1700f))
        val free = canvas.strokes.last(); assertEquals(ConnectorEnd.Arrow, ShapeConnections.style(free)!!.end)
        assertAt(100f, 1500f, ends(free).first); assertAt(300f, 1700f, ends(free).second)
        canvas.selectedStrokeIds = emptySet(); canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Line
        canvas.drag(Offset(100f, 1750f), Offset(300f, 1850f))
        assertEquals(StickyConnectors.Kind.Line, StickyConnectors.kind(canvas.strokes.last()))
    }

    @Test fun aTapOnBarePaperWithTheShapesToolLeavesNothing() = onBoth { canvas ->
        canvas.mode = CanvasMode.Shape
        for (kind in listOf(ShapeKind.Rectangle, ShapeKind.Line, ShapeKind.Leader)) {
            val before = canvas.strokes; val words = canvas.texts
            canvas.selectedStrokeIds = emptySet(); canvas.shapeKind = kind
            canvas.tap(Offset(200f, 1500f))
            assertEquals("$kind", before, canvas.strokes); assertEquals("$kind", words, canvas.texts)
            assertTrue("$kind", canvas.selectedStrokeIds.isEmpty())
        }
        // On a shape the same tap picks it.
        canvas.tap(Offset(720f, 1290f)); assertEquals(setOf("b"), canvas.selectedStrokeIds)
    }

    @Test fun theEraserCutsOnlyTheLine() = onBoth { canvas ->
        val c = canvas.joined()
        fun erase(at: Offset, whole: Boolean) = InkGeometry.erase(listOf(c), Offset(at.x / W, at.y / H), Offset(at.x / W, at.y / H), 10f, 1200f, 1920f, whole) { true }
        // Between the ends there is no ink, though the stroke's first two points span it.
        assertEquals(listOf(c), erase(Offset(650f, 875f), true))
        assertTrue(erase(Offset(650f, 550f), true).isEmpty())
        val pieces = erase(Offset(650f, 550f), false)
        assertTrue(pieces.size > 2); assertFalse(pieces.any { ShapeConnections.isConnector(it) })
        assertTrue(pieces.none { it.points.any { p -> p.pressure != SolidPen.EDGE } })
    }

    private fun InkCanvasView.bends() = ShapeConnections.bends(arrow(), 1200f, 1920f)

    @Test fun aRunOfAnArrowIsMovedAndStaysWhereItWasPut() = onBoth { canvas ->
        // The finger first: right after the pen it would be taken for the palm.
        val made = canvas.joined(finger = true)
        for (finger in listOf(true, false)) {
            saves = 0
            val run = canvas.connect.runs().first { kotlin.math.abs(it.y - (if (finger) 550f else 300f)) < 2f }
            canvas.drag(run, Offset(run.x, if (finger) 300f else 400f), finger)
            assertEquals(1, saves); assertEquals(made.id, canvas.arrow().id); assertEquals(setOf(made.id), canvas.selectedStrokeIds)
            val y = if (finger) 300f else 400f
            assertEquals(y, canvas.bends()[1].y, 1.5f); assertEquals(y, canvas.bends()[2].y, 1.5f)
        }
        assertAt(500f, 550f, ends(canvas.arrow()).first); assertAt(800f, 1200f, ends(canvas.arrow()).second)
        val y = canvas.bends()[1].y
        // Its shapes move: the ends follow, the run stays.
        canvas.selectedStrokeIds = setOf("b")
        canvas.drag(Offset(800f, 1250f), Offset(860f, 1450f))
        assertAt(860f, 1400f, ends(canvas.arrow()).second); assertEquals(y, canvas.bends()[1].y, 1.5f)
        // A new look keeps the way; a straight arrow has none.
        canvas.connect.restyle(made.id, ShapeConnections.style(canvas.arrow())!!.copy(rounded = false))
        assertEquals(y, canvas.bends()[1].y, 1.5f)
        saves = 0; canvas.connect.straighten(made.id)
        assertTrue(canvas.bends().isEmpty()); assertEquals(1, saves)
        canvas.selectedStrokeIds = setOf(made.id)
        canvas.connect.restyle(made.id, ConnectorStyle(ConnectorPath.Straight)); assertTrue(canvas.connect.runs().isEmpty())
    }

    @Test fun wordsGoWithAMovedRunAndKeepTheirGap() = onBoth { canvas ->
        val id = canvas.joined().id
        canvas.connect.write(id, "yes", 14f, null)
        val run = canvas.connect.runs()[0]
        saves = 0; canvas.drag(run, Offset(run.x, 250f))
        assertEquals(1, saves); assertEquals(listOf("yes"), canvas.links(emptySet()).labelsOf(canvas.arrow()).map { it.text })
        val line = ShapeConnections.parts(canvas.arrow()).filterNot { it.filled }
        assertEquals(3, line.size)
    }

    @Test fun movingTheWholeArrowTakesItsRunsAlong() = onBoth { canvas ->
        val made = canvas.joined(); val run = canvas.connect.runs()[0]
        canvas.drag(run, Offset(run.x, 300f))
        val before = canvas.bends()
        canvas.strokes = canvas.strokes.filter { it.id == made.id }
        canvas.changePage(canvas.strokes.map { s -> s.copy(points = s.points.map { it.copy(x = it.x + .05f, y = it.y + .05f) }) }, canvas.texts, setOf(made.id))
        canvas.bends().zip(before).forEach { (p, q) -> assertAt(q.x + .05f * W, q.y + .05f * H, p) }
        assertTrue(ShapeConnections.isConnector(canvas.arrow()))
    }

    /** One MOVE that brings several points of the pen, each with its pressure, as a tablet sends them between two frames. */
    private fun InkCanvasView.batch(vararg points: Pair<Offset, Float>) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        fun coords(p: Pair<Offset, Float>) = arrayOf(MotionEvent.PointerCoords().apply { x = p.first.x; y = p.first.y; pressure = p.second; size = 1f })
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1, arrayOf(properties), coords(points[0]), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        points.drop(1).forEach { event.addBatch(now, coords(it), 0) }
        onTouchEvent(event); event.recycle()
    }

    @Test fun aShapeFollowsThePenWhenAFrameBringsManyPoints() = onBoth { canvas ->
        canvas.joined(); canvas.selectedStrokeIds = setOf("b"); saves = 0
        canvas.send(MotionEvent.ACTION_DOWN, Offset(800f, 1250f))
        canvas.batch(Offset(790f, 1260f) to .6f, Offset(820f, 1290f) to .6f, Offset(860f, 1450f) to .6f)
        assertAt(860f, 1400f, ends(canvas.arrow()).second)
        // While the pen barely touches it moves nothing, also in the middle of a batch.
        canvas.batch(Offset(860f, 1460f) to .6f, Offset(700f, 1300f) to .01f, Offset(700f, 1330f) to .6f)
        assertAt(860f, 1440f, ends(canvas.arrow()).second)
        canvas.send(MotionEvent.ACTION_UP, Offset(700f, 1330f)); assertEquals(1, saves)
    }

    @Test fun aTouchBesideAnArrowLetsItGo() = onBoth { canvas ->
        // Inside the box of the arrow, which goes from (500, 550) to (800, 1200) with corners, but not on its line.
        val beside = Offset(560f, 1100f); val blank = Offset(1000f, 1700f)
        for (spot in listOf(beside, blank)) {
            canvas.strokes = canvas.strokes.filterNot { ShapeConnections.isConnector(it) }; canvas.selectedStrokeIds = setOf("a")
            val made = canvas.joined(); val before = canvas.strokes; saves = 0
            assertEquals(setOf(made.id), canvas.selectedStrokeIds)
            canvas.tap(spot)
            assertTrue("$spot", canvas.selectedStrokeIds.isEmpty()); assertEquals(before, canvas.strokes); assertEquals(0, saves)
        }
        // Its line still takes it, and a pen that starts to write elsewhere lets it go.
        val id = canvas.arrow().id
        canvas.selectedStrokeIds = setOf(id); canvas.mode = CanvasMode.Write
        canvas.drag(blank, blank + Offset(60f, 40f))
        assertTrue(canvas.selectedStrokeIds.isEmpty())
    }

    @Test fun aFingerThatDoesNotDrawLetsAnArrowGoToo() = onBoth { canvas ->
        val made = canvas.joined(finger = true)
        canvas.fingerDrawing = false; canvas.singlePageFingerSwipeEnabled = true
        canvas.send(MotionEvent.ACTION_DOWN, Offset(1000f, 1700f), finger = true); canvas.send(MotionEvent.ACTION_UP, Offset(1000f, 1700f), finger = true)
        assertTrue(canvas.selectedStrokeIds.isEmpty())
        // A finger that moves the page keeps the selection.
        canvas.selectedStrokeIds = setOf(made.id)
        canvas.send(MotionEvent.ACTION_DOWN, Offset(1000f, 1500f), finger = true); canvas.send(MotionEvent.ACTION_MOVE, Offset(1000f, 1700f), finger = true)
        canvas.send(MotionEvent.ACTION_UP, Offset(1000f, 1700f), finger = true)
        assertEquals(setOf(made.id), canvas.selectedStrokeIds)
    }

    /** What the view shows, drawn in software. */
    private fun InkCanvasView.picture() = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888).also { draw(android.graphics.Canvas(it)) }

    @Test fun whatADragLiftsIsDrawnOnceAndGoesBack() = onBoth { canvas ->
        val made = canvas.joined(); canvas.connect.write(made.id, "yes", 14f, null)
        canvas.selectedStrokeIds = setOf("b"); canvas.picture()
        canvas.send(MotionEvent.ACTION_DOWN, Offset(800f, 1250f))
        for (y in listOf(1300f, 1400f, 1450f)) { canvas.send(MotionEvent.ACTION_MOVE, Offset(800f, y)); canvas.picture() }
        val during = canvas.picture()
        // The shape shows at its new place and left the old one (its bottom edge was at 1300).
        assertEquals(Color.BLACK, during.getPixel(720, 1500)); assertTrue(during.getPixel(720, 1300) != Color.BLACK)
        assertTrue(during.getPixel(400, 500) == Color.BLACK) // the shape that did not move
        canvas.send(MotionEvent.ACTION_UP, Offset(800f, 1450f)); canvas.selectedStrokeIds = emptySet()
        val after = canvas.picture()
        val fresh = InkCanvasView(instrumentation.targetContext) {}.also {
            it.infiniteCanvas = canvas.infiniteCanvas; it.layout(0, 0, W, H); it.layers = canvas.layers; it.activeLayerId = "ink"; it.mode = CanvasMode.Lasso
            it.strokes = canvas.strokes; it.texts = canvas.texts
        }.picture()
        assertTrue("the page after a drag is the page opened anew", after.sameAs(fresh))
    }

    /** The pen (id 0) at [pen] with the side of the hand (id 1) at [palm]; [action] is the hand's or the pen's. */
    private fun InkCanvasView.sendWithPalm(action: Int, pen: Offset, palm: Offset, flags: Int = 0) {
        val now = SystemClock.uptimeMillis()
        val properties = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = if (i == 0) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(2) { i -> MotionEvent.PointerCoords().apply { val p = if (i == 0) pen else palm; x = p.x; y = p.y; pressure = .6f; size = 1f } }
        val event = MotionEvent.obtain(now, now, action, 2, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, flags)
        onTouchEvent(event); event.recycle()
    }

    @Test fun aPalmBesideThePenLeavesTheDragAlone() = onBoth { canvas ->
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT; val palm = Offset(1000f, 1700f)
        val made = canvas.joined(); val before = canvas.strokes; saves = 0
        // The end that held "b" goes to bare paper while the hand lands and is taken back by the system.
        canvas.send(MotionEvent.ACTION_DOWN, Offset(800f, 1200f)); canvas.send(MotionEvent.ACTION_MOVE, Offset(850f, 1000f))
        canvas.sendWithPalm(MotionEvent.ACTION_POINTER_DOWN or second, Offset(850f, 1000f), palm)
        canvas.sendWithPalm(MotionEvent.ACTION_MOVE, Offset(950f, 900f), palm)
        canvas.sendWithPalm(MotionEvent.ACTION_POINTER_UP or second, Offset(950f, 900f), palm, MotionEvent.FLAG_CANCELED)
        canvas.send(MotionEvent.ACTION_MOVE, Offset(1000f, 900f))
        assertTrue(canvas.hasPendingEdits)
        canvas.send(MotionEvent.ACTION_UP, Offset(1000f, 900f))
        assertAt(1000f, 900f, ends(canvas.arrow()).second); assertEquals(1, saves); assertFalse(canvas.hasPendingEdits)
        // A drag that is called off leaves the page as it was, with nothing saved.
        canvas.strokes = before; canvas.selectedStrokeIds = setOf(made.id); saves = 0
        canvas.send(MotionEvent.ACTION_DOWN, Offset(800f, 1200f)); canvas.send(MotionEvent.ACTION_MOVE, Offset(950f, 900f))
        canvas.send(MotionEvent.ACTION_CANCEL, Offset(950f, 900f))
        assertEquals(before, canvas.strokes); assertEquals(0, saves); assertFalse(canvas.hasPendingEdits)
    }

    @Test fun arrowsFollowAShapeMovedTogetherWithItsWords() = onBoth { canvas ->
        canvas.joined(); canvas.connect.write("b", "yes", 14f, null); saves = 0
        val words = canvas.texts.single(); val at = canvas.textBox(words).center
        canvas.selectGroupIds(GroupMembers(strokes = setOf("b"), texts = setOf(words.id)))
        canvas.drag(Offset(760f, 1250f), Offset(820f, 1350f))
        assertAt(860f, 1300f, ends(canvas.arrow()).second); assertAt(500f, 550f, ends(canvas.arrow()).first)
        assertAt(at.x + 60f, at.y + 100f, canvas.textBox(canvas.texts.single()).center); assertEquals(1, saves)
    }

    @Test fun shapesAreFoundByTheirNames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun resources(tag: String) = context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration)
            .apply { setLocale(java.util.Locale.forLanguageTag(tag)) }).resources
        val english = resources("en"); val spanish = resources("es")
        assertEquals(listOf(ShapeKind.Circle), searchShapes("circle", english, english))
        assertEquals(listOf(ShapeKind.Circle), searchShapes("CIRCULO", spanish, english))
        assertEquals(listOf(ShapeKind.Circle), searchShapes("circle", spanish, english))
        assertTrue(ShapeKind.Diamond in searchShapes("decision", english, english)) // by its place in a flowchart
        assertTrue(searchShapes("zzz", english, english).isEmpty())
        assertTrue(searchShapes("arrow", english, english).none { it == ShapeKind.Arrow || it == ShapeKind.DoubleArrow }) // lines cannot be joined
    }

    @Test fun undoneTouchesLeaveNothing() = onBoth { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, canvas.button(ShapeSide.Right))
        canvas.send(MotionEvent.ACTION_MOVE, Offset(800f, 1215f))
        canvas.send(MotionEvent.ACTION_CANCEL, Offset(800f, 1215f))
        assertEquals(2, canvas.strokes.size); assertEquals(0, saves); assertFalse(canvas.connect.dragging)
        // An arrow that is on the page moves there while it is dragged, once, and goes back.
        val made = canvas.joined(); val words = canvas.texts; saves = 0
        val run = canvas.connect.runs()[0]
        canvas.send(MotionEvent.ACTION_DOWN, run); canvas.send(MotionEvent.ACTION_MOVE, Offset(run.x, 300f))
        assertEquals(1, canvas.strokes.count { ShapeConnections.isConnector(it) }); assertFalse(canvas.bends().isEmpty())
        assertTrue(canvas.hasPendingEdits); assertEquals(0, saves)
        canvas.send(MotionEvent.ACTION_CANCEL, Offset(run.x, 300f))
        assertEquals(made, canvas.arrow()); assertEquals(words, canvas.texts); assertFalse(canvas.hasPendingEdits); assertEquals(0, saves)
    }

    @Test fun buttonsAreOnlyForOneShapeAndStayOffTheEraser() = onBoth { canvas ->
        assertEquals(4, canvas.connect.buttons().size)
        canvas.selectedStrokeIds = setOf("a", "b"); assertTrue(canvas.connect.buttons().isEmpty())
        canvas.selectedStrokeIds = setOf("a")
        canvas.layers = listOf(InkLayer("ink", "Layer 1", locked = true)); assertNull(canvas.connect.shape())
    }
}
