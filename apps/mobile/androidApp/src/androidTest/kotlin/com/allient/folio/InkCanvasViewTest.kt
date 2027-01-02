package com.allient.folio

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic input verifies segmentation, not physical stylus calibration. */
@RunWith(AndroidJUnit4::class)
class InkCanvasViewTest {
    private fun onCanvas(block: (InkCanvasView) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val canvas = InkCanvasView(instrumentation.targetContext) {}
            canvas.layout(0, 0, 1200, 1920)
            canvas.threshold = .1f
            block(canvas)
        }
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float, pressure: Float, finger: Boolean = false, mouse: Boolean = false, eraser: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = if (eraser) MotionEvent.TOOL_TYPE_ERASER else if (mouse) MotionEvent.TOOL_TYPE_MOUSE else if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, if (finger) InputDevice.SOURCE_TOUCHSCREEN else InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event)
        event.recycle()
    }

    @Test fun lowPressureEndsSegmentAndNeverConnectsNextContact() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 200f, 150f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 400f, 400f, .02f)
        canvas.send(MotionEvent.ACTION_MOVE, 800f, 800f, .6f)
        canvas.send(MotionEvent.ACTION_MOVE, 900f, 850f, .6f)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 1800f, 0f)
        assertEquals(2, canvas.strokes.size)
        assertTrue(canvas.strokes.first().points.all { it.x < .3f })
        assertTrue(canvas.strokes.last().points.all { it.x > .6f })
        assertEquals(2, canvas.strokes.last().points.size)
        assertTrue(canvas.strokes.map { it.id }.distinct().size == 2)
    }

    // Issue #28: the pen is light for a moment on the curves of a small "8" or "S".
    @Test fun aShortLightTouchDoesNotBreakAStroke() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 110f, 104f, .3f)
        canvas.send(MotionEvent.ACTION_MOVE, 120f, 110f, .06f)
        canvas.send(MotionEvent.ACTION_MOVE, 128f, 118f, .04f)
        canvas.send(MotionEvent.ACTION_MOVE, 132f, 128f, .3f)
        canvas.send(MotionEvent.ACTION_UP, 132f, 128f, 0f)
        assertEquals("One stroke", 1, canvas.strokes.size)
        assertEquals("With its light part", listOf(100f, 110f, 120f, 128f, 132f), canvas.strokes.single().points.map { Math.round(it.x * 1200f).toFloat() })
    }

    @Test fun aStrokeThatEndsLightlyGetsNoTail() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 110f, 104f, .3f)
        canvas.send(MotionEvent.ACTION_MOVE, 140f, 110f, .06f)
        canvas.send(MotionEvent.ACTION_UP, 140f, 110f, 0f)
        assertEquals(2, canvas.strokes.single().points.size)
    }

    @Test fun aLongLightTouchStillSeparatesStrokes() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 110f, 104f, .3f)
        canvas.send(MotionEvent.ACTION_MOVE, 140f, 110f, .06f)
        Thread.sleep(200)
        canvas.send(MotionEvent.ACTION_MOVE, 300f, 110f, .3f)
        canvas.send(MotionEvent.ACTION_MOVE, 310f, 114f, .3f)
        canvas.send(MotionEvent.ACTION_UP, 310f, 114f, 0f)
        assertEquals(listOf(2, 2), canvas.strokes.map { it.points.size })
    }

    @Test fun holdingForShapesIsOffUntilTheUserTurnsItOn() = onCanvas { canvas ->
        assertFalse(canvas.holdForShapes)
        assertFalse(canvas.scribbleErases)
    }

    @Test fun aHeldStrokeBecomesAStraightLineAndTheLiftAddsNothing() = onCanvas { canvas ->
        canvas.holdForShapes = true
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 500f, .5f)
        for (step in 1..10) canvas.send(MotionEvent.ACTION_MOVE, 100f + step * 80f, 500f + step % 2 * 6f, .5f)
        canvas.snapHeldShape()
        canvas.send(MotionEvent.ACTION_MOVE, 950f, 900f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 950f, 900f, 0f)
        val line = canvas.strokes.single()
        assertEquals("shape-v1", line.engine)
        assertEquals(2, line.points.size)
        assertEquals(line.points.first().y, line.points.last().y, 0f)
    }

    // Issue #45.
    @Test fun aHeldArrowBecomesTheShapesToolsArrow() = onCanvas { canvas ->
        canvas.holdForShapes = true
        canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE)
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 500f, .5f)
        for (step in 1..10) canvas.send(MotionEvent.ACTION_MOVE, 100f + step * 80f, 500f + step % 2 * 6f, .5f)
        for ((x, y) in listOf(840f to 450f, 780f to 400f, 840f to 450f, 900f to 500f, 840f to 550f, 780f to 600f)) canvas.send(MotionEvent.ACTION_MOVE, x, y, .5f)
        canvas.snapHeldShape()
        canvas.send(MotionEvent.ACTION_UP, 780f, 600f, 0f)
        val arrow = canvas.strokes.single()
        assertEquals("shape-v1", arrow.engine)
        assertEquals(android.graphics.Color.BLUE, arrow.color)
        assertTrue("It has a head", arrow.points.size > 2)
        assertEquals("Its tip", 900f / 1200f, arrow.points.maxOf { it.x }, .01f)
    }

    private fun InkCanvasView.pen(vararg at: Pair<Float, Float>, held: Boolean = false) {
        send(MotionEvent.ACTION_DOWN, at[0].first, at[0].second, .5f)
        for ((p, q) in at.toList().zipWithNext()) for (step in 1..12) send(MotionEvent.ACTION_MOVE, p.first + (q.first - p.first) * step / 12f, p.second + (q.second - p.second) * step / 12f, .5f)
        if (held) snapHeldShape()
        send(MotionEvent.ACTION_UP, at.last().first, at.last().second, 0f)
    }

    // Issue #56: the line first and then its head, or the head first, in two strokes.
    @Test fun aHeldHeadJoinsTheLineWrittenJustBefore() = onCanvas { canvas ->
        val head = arrayOf(620f to 440f, 700f to 500f, 620f to 560f)
        for (headFirst in listOf(false, true)) {
            canvas.strokes = emptyList(); canvas.holdForShapes = true
            canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE)
            var saves = 0; canvas.onStrokesChanged = { saves++ }
            if (headFirst) { canvas.pen(*head); canvas.pen(200f to 500f, 700f to 500f, held = true) } else { canvas.pen(200f to 500f, 700f to 500f); canvas.pen(*head, held = true) }
            val arrow = canvas.strokes.single()
            assertEquals("One arrow, the line gone into it", "shape-v1", arrow.engine); assertEquals(android.graphics.Color.BLUE, arrow.color)
            assertEquals("The join is one change", 2, saves)
            assertEquals(700f / 1200f, arrow.points.maxOf { it.x }, .01f)
        }
    }

    @Test fun aHeldLineOfAnotherColourStaysApart() = onCanvas { canvas ->
        canvas.holdForShapes = true
        canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE); canvas.pen(200f to 500f, 700f to 500f)
        canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.RED); canvas.pen(620f to 440f, 700f to 500f, 620f to 560f, held = true)
        assertEquals(2, canvas.strokes.size)
    }

    // Issue #56: they became straight arrows, boxes or nothing.
    @Test fun aHeldBentArrowKeepsItsWayAndItsPointsCanBeMoved() = listOf(false, true).forEach { infinite -> onCanvas { canvas ->
        canvas.infiniteCanvas = infinite; canvas.holdForShapes = true
        canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE)
        val curve = Array(25) { val a = Math.PI * (1 + it / 24.0); (600f + 300f * kotlin.math.cos(a).toFloat()) to (800f + 300f * kotlin.math.sin(a).toFloat()) }
        canvas.pen(*curve, 840f to 730f, 900f to 800f, 960f to 730f, held = true)
        val arrow = canvas.strokes.single()
        val style = ShapeConnections.style(arrow)!!
        assertEquals(ConnectorPath.Free, style.path); assertEquals(ConnectorEnd.Arrow, style.end); assertEquals(ConnectorEnd.None, style.start)
        val way = ShapeConnections.bends(arrow, 1200f, 1920f)
        assertTrue("It goes over the top, not straight", way.any { it.y < 540f })
        canvas.mode = CanvasMode.Lasso; canvas.selectedStrokeIds = setOf(arrow.id)
        val top = way.minBy { it.y }
        canvas.send(MotionEvent.ACTION_DOWN, top.x, top.y, .5f)
        for (step in 1..8) canvas.send(MotionEvent.ACTION_MOVE, top.x, top.y - step * 15f, .5f)
        canvas.send(MotionEvent.ACTION_UP, top.x, top.y - 120f, 0f)
        val moved = ShapeConnections.bends(canvas.strokes.single(), 1200f, 1920f)
        assertEquals("The point that was dragged", top.y - 120f, moved.minOf { it.y }, 2f); assertEquals(way.size, moved.size)
    } }

    // Issue #56: level and upright arrows could only be stretched as a box.
    @Test fun aHeldStraightArrowIsChangedLikeTheOthers() = listOf(false, true).forEach { infinite -> onCanvas { canvas ->
        canvas.infiniteCanvas = infinite; canvas.holdForShapes = true; canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE)
        for ((tail, tip, head) in listOf(Triple(200f to 500f, 700f to 500f, listOf(620f to 440f, 700f to 500f, 620f to 560f)), Triple(500f to 1100f, 500f to 600f, listOf(440f to 680f, 500f to 600f, 560f to 680f)),
            Triple(700f to 500f, 200f to 500f, listOf(280f to 440f, 200f to 500f, 280f to 560f)))) {
            canvas.strokes = emptyList(); canvas.mode = CanvasMode.Write; canvas.pen(tail, tip, *head.toTypedArray(), held = true)
            val arrow = canvas.strokes.single(); val style = ShapeConnections.style(arrow)!!
            assertEquals(ConnectorPath.Straight, style.path); assertEquals(setOf(ConnectorEnd.None, ConnectorEnd.Arrow), setOf(style.start, style.end))
            canvas.mode = CanvasMode.Lasso; canvas.selectedStrokeIds = setOf(arrow.id)
            canvas.send(MotionEvent.ACTION_DOWN, tip.first, tip.second, .5f)
            for (step in 1..8) canvas.send(MotionEvent.ACTION_MOVE, tip.first + step * 15f, tip.second + step * 20f, .5f)
            canvas.send(MotionEvent.ACTION_UP, tip.first + 120f, tip.second + 160f, 0f)
            val now = canvas.strokes.single(); val ends = listOf(ShapeConnections.start(now, 1200f, 1920f), ShapeConnections.end(now, 1200f, 1920f))
            fun near(x: Float, y: Float) = ends.any { kotlin.math.hypot(it.x - x, it.y - y) < 12f }
            assertTrue("its tip went along: $ends", near(tip.first + 120f, tip.second + 160f)); assertTrue("its tail stayed: $ends", near(tail.first, tail.second))
            canvas.connect.write(now.id, "yes", 16f, null); assertEquals("yes", canvas.connect.wordsOf(now.id)?.text)
        }
    } }

    @Test fun aHeldLineWithABarStaysABar() = onCanvas { canvas ->
        canvas.holdForShapes = true; canvas.brush = BrushStyle("Pen", 3f, android.graphics.Color.BLUE)
        canvas.pen(200f to 500f, 700f to 500f, 700f to 420f, 700f to 580f, held = true)
        assertEquals(ConnectorEnd.Bar, ShapeConnections.style(canvas.strokes.single())!!.end)
    }

    private fun InkCanvasView.holdAndDrag(jitter: Float = 0f) {
        send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f)
        send(MotionEvent.ACTION_MOVE, 300f + jitter, 300f, .5f)
        eraseHeldTouch()
        for (step in 1..10) send(MotionEvent.ACTION_MOVE, 300f, 300f + step * 40f, .5f)
        send(MotionEvent.ACTION_UP, 300f, 700f, 0f)
    }

    @Test fun holdingThePenWhereItLandsErasesUntilItLifts() = onCanvas { canvas ->
        val eraser = canvas.eraserMode
        canvas.eraserMode = EraserMode.Stroke
        canvas.wobblyLine()
        canvas.holdAndDrag()
        assertEquals("Off by default: it draws", 2, canvas.strokes.size)
        canvas.strokes = canvas.strokes.take(1)
        canvas.holdErases = true
        var changes = 0
        canvas.onStrokesChanged = { changes++ }
        canvas.holdAndDrag(jitter = 2f)
        assertEquals("The line is erased and the hold left no dot", 0, canvas.strokes.size)
        assertEquals("One undo step", 1, changes)
        canvas.wobblyLine()
        assertEquals("The pen writes again", 1, canvas.strokes.size)
        canvas.eraserMode = eraser
    }

    @Test fun aStrokeAlreadyMovingNeverTurnsIntoTheEraser() = onCanvas { canvas ->
        canvas.holdErases = true
        canvas.wobblyLine()
        canvas.holdAndDrag(jitter = 60f)
        assertEquals(2, canvas.strokes.size)
    }

    private val highlighter = BrushStyle("Highlighter", 20f, 0x55EAC243, variant = "text")

    private fun InkCanvasView.wobblyLine() {
        send(MotionEvent.ACTION_DOWN, 100f, 500f, .5f)
        for (step in 1..10) send(MotionEvent.ACTION_MOVE, 100f + step * 80f, 500f + step % 2 * 6f, .5f)
        send(MotionEvent.ACTION_UP, 900f, 500f, 0f)
    }

    @Test fun straightHighlighterIsOffUntilTheUserTurnsItOn() = onCanvas { canvas ->
        assertFalse(canvas.straightHighlighter)
        canvas.brush = highlighter
        canvas.wobblyLine()
        val mark = canvas.strokes.single()
        assertEquals("Off: the mark is kept as drawn", "text", mark.variant)
        assertTrue(mark.points.map { it.y }.distinct().size > 1)
    }

    @Test fun aNearlyStraightHighlighterMarkBecomesStraightKeepingItsPen() = onCanvas { canvas ->
        canvas.straightHighlighter = true
        canvas.brush = highlighter
        canvas.wobblyLine()
        val mark = canvas.strokes.single()
        assertEquals("Highlighter", mark.brush)
        assertEquals("The pen keeps its own tip", "text", mark.variant)
        assertEquals(highlighter.color, mark.color)
        assertEquals(highlighter.width, mark.width, 0f)
        assertEquals(JetpackInkEngine.FORMAT, mark.engine)
        assertEquals("Levelled", 1, mark.points.map { it.y }.distinct().size)
        assertEquals(100f / 1200f, mark.points.first().x, .001f)
        assertEquals(900f / 1200f, mark.points.last().x, .001f)
    }

    @Test fun theRoundHighlighterPresetDrawsRoundAndStraightenedMarksKeepIt() = onCanvas { canvas ->
        val round = BrushCatalog.presets.first { it.name == "Highlighter" && it.variant == JetpackInkEngine.ROUND_HIGHLIGHTER }
        canvas.straightHighlighter = true
        canvas.brush = round
        canvas.wobblyLine()
        val mark = canvas.strokes.single()
        assertEquals(JetpackInkEngine.ROUND_HIGHLIGHTER, mark.variant)
        assertEquals("Levelled", 1, mark.points.map { it.y }.distinct().size)
    }

    @Test fun straightHighlighterLeavesCurvedMarksAndOtherPensAlone() = onCanvas { canvas ->
        canvas.straightHighlighter = true
        canvas.brush = highlighter
        // Down one line and back along the next: not a line.
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 500f, .5f)
        for (step in 1..8) canvas.send(MotionEvent.ACTION_MOVE, 100f + step * 90f, 500f, .5f)
        for (step in 1..8) canvas.send(MotionEvent.ACTION_MOVE, 820f - step * 90f, 560f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 100f, 560f, 0f)
        assertEquals("text", canvas.strokes.single().variant)
        canvas.strokes = emptyList()
        canvas.brush = BrushStyle("Pen", 2f, android.graphics.Color.BLACK)
        canvas.wobblyLine()
        assertTrue("A pen is never straightened", canvas.strokes.single().points.map { it.y }.distinct().size > 1)
    }

    @Test fun aHeldHighlighterLineStaysAHighlighter() = onCanvas { canvas ->
        canvas.holdForShapes = true
        canvas.brush = highlighter
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 500f, .5f)
        for (step in 1..10) canvas.send(MotionEvent.ACTION_MOVE, 100f + step * 80f, 500f + step % 2 * 6f, .5f)
        canvas.snapHeldShape()
        canvas.send(MotionEvent.ACTION_UP, 900f, 500f, 0f)
        val mark = canvas.strokes.single()
        assertEquals("Highlighter", mark.brush)
        assertEquals("The pen keeps its own tip", "text", mark.variant)
        assertEquals(highlighter.color, mark.color)
    }

    @Test fun aScribbleOverInkErasesItOnlyWhenTurnedOn() = onCanvas { canvas ->
        fun write() {
            canvas.send(MotionEvent.ACTION_DOWN, 300f, 480f, .5f)
            canvas.send(MotionEvent.ACTION_MOVE, 320f, 540f, .5f)
            canvas.send(MotionEvent.ACTION_UP, 320f, 540f, 0f)
        }
        fun scribble() {
            canvas.send(MotionEvent.ACTION_DOWN, 200f, 495f, .5f)
            for (pass in 1..7) canvas.send(MotionEvent.ACTION_MOVE, if (pass % 2 == 0) 200f else 450f, 495f + pass * 6f, .5f)
            canvas.send(MotionEvent.ACTION_UP, 450f, 540f, 0f)
        }
        write(); scribble()
        assertEquals("Off by default: the scribble is ink", 2, canvas.strokes.size)
        canvas.strokes = emptyList()
        canvas.scribbleErases = true
        write(); scribble()
        assertEquals("Both the writing and the scribble are gone", 0, canvas.strokes.size)
        scribble()
        assertEquals("Over bare paper a scribble is ink", 1, canvas.strokes.size)
    }

    @Test fun aScribbleOverALineOfTextStrikesItOutAndLeavesTheRest() = onCanvas { canvas ->
        canvas.scribbleErases = true
        val struck = InkText(id = "struck", text = "hola mundo", x = .2f, y = .25f, size = 24f)
        val kept = InkText(id = "kept", text = "stays here", x = .2f, y = .6f, size = 24f)
        canvas.texts = listOf(struck, kept)
        var reported: List<String>? = null
        canvas.onGroupChanged = { _, texts, _, _ -> reported = texts.map { it.id } }
        // Back and forth over the first line: its y is the baseline, so the letters sit just above it.
        canvas.send(MotionEvent.ACTION_DOWN, 230f, 445f, .5f)
        for (pass in 1..7) canvas.send(MotionEvent.ACTION_MOVE, if (pass % 2 == 0) 230f else 520f, 445f + pass * 6f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 520f, 487f, 0f)
        assertEquals(listOf("kept"), canvas.texts.map { it.id })
        assertEquals("Reported as one change", listOf("kept"), reported)
        assertEquals("The scribble that struck it out is not ink", 0, canvas.strokes.size)
    }

    @Test fun aScribbleOverTextDoesNothingWhenTurnedOff() = onCanvas { canvas ->
        canvas.texts = listOf(InkText(id = "text", text = "hola mundo", x = .2f, y = .25f, size = 24f))
        canvas.send(MotionEvent.ACTION_DOWN, 230f, 445f, .5f)
        for (pass in 1..7) canvas.send(MotionEvent.ACTION_MOVE, if (pass % 2 == 0) 230f else 520f, 445f + pass * 6f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 520f, 487f, 0f)
        assertEquals(listOf("text"), canvas.texts.map { it.id })
        assertEquals("Off by default: the scribble is ink", 1, canvas.strokes.size)
    }

    @Test fun flushWithoutUpCommitsExactlyOnce() = onCanvas { canvas ->
        var commits = 0
        canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 200f, 200f, .5f)
        assertTrue(canvas.strokes.isEmpty())
        canvas.flushInput()
        assertEquals(1, canvas.strokes.size)
        assertEquals(1, commits)
        canvas.flushInput()
        canvas.send(MotionEvent.ACTION_UP, 1000f, 1800f, 0f)
        assertEquals(1, canvas.strokes.size)
        assertEquals(1, commits)
        assertEquals(2, canvas.strokes.single().points.size)
    }

    @Test fun historicalZeroPressureAlsoBreaksStroke() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        fun coords(xValue: Float, p: Float) = arrayOf(MotionEvent.PointerCoords().apply { x = xValue; y = 100f; pressure = p })
        val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1, arrayOf(properties), coords(200f, .5f), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        event.addBatch(now + 5, coords(400f, 0f), 0)
        event.addBatch(now + 10, coords(800f, .5f), 0)
        canvas.onTouchEvent(event); event.recycle()
        canvas.send(MotionEvent.ACTION_UP, 800f, 100f, 0f)
        assertEquals(2, canvas.strokes.size)
        assertEquals(2, canvas.strokes.first().points.size)
        assertEquals(1, canvas.strokes.last().points.size)
    }

    @Test fun fingerAndLockedLayerDoNotWrite() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 200f, 200f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 200f, 200f, 0f, finger = true)
        assertTrue(canvas.strokes.isEmpty())
        canvas.layers = listOf(InkLayer(id = "ink", name = "Locked", locked = true))
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f)
        canvas.send(MotionEvent.ACTION_UP, 100f, 100f, 0f)
        assertTrue(canvas.strokes.isEmpty())
    }

    @Test fun disabledFingerDrawingNeverWritesWhilePageSwipeIsEnabled() = onCanvas { canvas ->
        canvas.fingerDrawing = false
        canvas.singlePageFingerSwipeEnabled = true
        var swipes = 0
        canvas.onHorizontalFingerSwipe = { swipes++ }
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 110f, 300f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 110f, 300f, 0f, finger = true)
        assertTrue(canvas.strokes.isEmpty())
        assertEquals(0, swipes)
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 1100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 100f, 0f, finger = true)
        assertTrue(canvas.strokes.isEmpty())
        assertEquals(1, swipes)
        // Disabling finger drawing must not disable the pen.
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 300f, 300f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 300f, 300f, 0f)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun zoomedPageSwipePansUntilTheEdgeThenTurnsThePage() = onCanvas { canvas ->
        // Issue #24: zoomed in, a sideways finger swipe pans; only at the page's edge does it turn the page.
        canvas.fingerDrawing = false
        canvas.singlePageFingerSwipeEnabled = true
        var swipes = mutableListOf<Int>()
        canvas.onHorizontalFingerSwipe = { swipes += it }
        canvas.jumpTo(.5f, .5f, 2f)
        val centre = canvas.viewportCenterX
        canvas.send(MotionEvent.ACTION_DOWN, 900f, 900f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 905f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 300f, 910f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 300f, 910f, 0f, finger = true)
        assertTrue(swipes.isEmpty())
        assertTrue("the page should have moved left, centre $centre -> ${canvas.viewportCenterX}", canvas.viewportCenterX > centre + .1f)
        assertTrue(canvas.strokes.isEmpty())
        // At the right edge a swipe to the left turns to the next page, and one to the right pans back.
        canvas.jumpTo(1f, .5f, 2f)
        canvas.send(MotionEvent.ACTION_DOWN, 900f, 900f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 905f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 300f, 910f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 300f, 910f, 0f, finger = true)
        assertEquals(listOf(1), swipes)
        canvas.jumpTo(1f, .5f, 2f)
        val edge = canvas.viewportCenterX
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 900f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 905f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 900f, 910f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 900f, 910f, 0f, finger = true)
        assertEquals(listOf(1), swipes)
        assertTrue(canvas.viewportCenterX < edge - .1f)
        // At the left edge a swipe to the right turns back.
        canvas.jumpTo(0f, .5f, 2f)
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 900f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 905f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 900f, 910f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 900f, 910f, 0f, finger = true)
        assertEquals(listOf(1, -1), swipes)
    }

    @Test fun enabledFingerDrawingWritesHorizontalInkInsteadOfChangingPage() = onCanvas { canvas ->
        canvas.fingerDrawing = true
        canvas.singlePageFingerSwipeEnabled = true
        var swipes = 0
        canvas.onHorizontalFingerSwipe = { swipes++ }
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 1100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 100f, 0f, finger = true)
        assertEquals(1, canvas.strokes.size)
        assertEquals(0, swipes)
        canvas.fingerDrawing = false
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 400f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 110f, 700f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 110f, 700f, 0f, finger = true)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun fingerCanDrawOnInfiniteCanvasWhileTwoFingerScrollIsEnabled() = onCanvas { canvas ->
        canvas.fingerDrawing = true
        canvas.singleFingerVerticalSwipe = false
        canvas.twoFingerVerticalScroll = true
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 200f, 200f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 200f, 200f, 0f, finger = true)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun infiniteCanvasWritesBeyondEveryOriginalEdgeAndPreservesCoordinates() = onCanvas { canvas ->
        canvas.infiniteCanvas = true
        listOf(-2f to .5f, 3f to .5f, .5f to -2f, .5f to 3f).forEach { (x,y) ->
            canvas.jumpTo(x,y)
            canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .6f)
            canvas.send(MotionEvent.ACTION_MOVE, 650f, 980f, .6f)
            canvas.send(MotionEvent.ACTION_UP, 650f, 980f, 0f)
        }
        assertEquals(4, canvas.strokes.size)
        val note = Notebook(title = "Infinite", infiniteCanvas = true, pages = listOf(NotebookPage(strokes = canvas.strokes)),
            pins = listOf(CanvasPin(name = "Far away", x = -2f, y = 3f)))
        val restored = NotebookStorage.deserializeNotebook(NotebookStorage.serializeNotebook(note))
        // Storage rounds points to 5 decimals; everything else must survive unchanged.
        assertEquals(note.copy(pages = emptyList()), restored.copy(pages = emptyList()))
        note.pages.single().strokes.zip(restored.pages.single().strokes).forEach { (a, b) ->
            assertEquals(a.copy(points = emptyList()), b.copy(points = emptyList()))
            a.points.zip(b.points).forEach { (p, q) -> assertEquals(p.x, q.x, 1e-5f); assertEquals(p.y, q.y, 1e-5f) }
        }
        assertTrue(restored.pages.single().strokes.any { it.points.first().x < 0f })
        assertTrue(restored.pages.single().strokes.any { it.points.first().y > 1f })
    }
    @Test fun infiniteCanvasPansWithFingerAtOneHundredPercentWithoutWriting() = onCanvas { canvas ->
        canvas.infiniteCanvas = true; canvas.fingerDrawing = false
        canvas.send(MotionEvent.ACTION_DOWN, 500f, 500f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 1000f, 1400f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 1000f, 1400f, 0f, finger = true)
        assertTrue(canvas.viewportCenterX < .2f)
        assertTrue(canvas.viewportCenterY < .1f)
        assertTrue(canvas.strokes.isEmpty())
    }

    @Test fun shapeCommitsAtCutoffAndModeSwitchEndsInk() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape
        canvas.shapeKind = ShapeKind.Rectangle
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 400f, 500f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 700f, 700f, .01f)
        assertEquals(1, canvas.strokes.size)
        assertEquals(5, canvas.strokes.first().points.size)
        canvas.send(MotionEvent.ACTION_UP, 1000f, 1000f, 0f)
        assertEquals(1, canvas.strokes.size)
        canvas.mode = CanvasMode.Write
        canvas.send(MotionEvent.ACTION_DOWN, 800f, 800f, .5f)
        canvas.mode = CanvasMode.Lasso
        assertEquals(2, canvas.strokes.size)
        canvas.send(MotionEvent.ACTION_MOVE, 1000f, 1000f, .5f)
        assertEquals(2, canvas.strokes.size)
    }

    @Test fun objectDragCommitsOnceAndHonorsLockedLayers() = onCanvas { canvas ->
        canvas.images = listOf(InkImage(id = "image", path = "unused", x = .1f, y = .1f, width = .2f, height = .2f))
        canvas.mode = CanvasMode.Objects
        var commits = 0
        canvas.onObjectsChanged = { _, _ -> commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 180f, 300f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 300f, 492f, .5f)
        assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 1700f, 0f)
        assertEquals(1, commits)
        assertEquals(.2f, canvas.images.single().x, .001f)
        assertEquals(.2f, canvas.images.single().y, .001f)
        canvas.layers = listOf(InkLayer(id = "ink", name = "Locked", locked = true))
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 492f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 500f, 700f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 500f, 700f, 0f)
        assertEquals(1, commits)
        assertEquals(.2f, canvas.images.single().x, .001f)
    }

    @Test fun sparseShapeEdgeCanBeErasedAndFillIsStored() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape
        canvas.shapeKind = ShapeKind.Rectangle
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 500f, 500f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 500f, 500f, 0f)
        canvas.mode = CanvasMode.Fill
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 300f, 300f, 0f)
        assertTrue(canvas.strokes.single().filled)
        canvas.mode = CanvasMode.Write
        canvas.brush = brushes.first { it.eraser }
        canvas.eraserMode = EraserMode.Pixel
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 300f, 100f, 0f)
        assertFalse(canvas.strokes.isEmpty())
        assertTrue(canvas.strokes.all { it.filled && it.engine == FilledInkEraser.FORMAT })
        canvas.eraserMode = EraserMode.Stroke
        canvas.send(MotionEvent.ACTION_DOWN, 500f, 300f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 500f, 300f, 0f)
        assertTrue(canvas.strokes.size < 2)
    }
    private fun line(id: String = "line", layer: String = "ink", y: Float = .5f) = InkStroke(
        "Fineliner", android.graphics.Color.BLACK, 2f,
        listOf(InkPoint(.1f, y, .4f, 0), InkPoint(.9f, y, .8f, 100)), id = id, layerId = layer,
        tags = listOf("test"), engine = JetpackInkEngine.FORMAT)

    @Test fun partialEraserSplitsSparseInkAndPreservesMetadata() = onCanvas { canvas ->
        val original = line()
        canvas.strokes = listOf(original); canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Pixel
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f)
        assertEquals(2, canvas.strokes.size)
        canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f)
        assertTrue(canvas.strokes.all { it.color == original.color && it.tags == original.tags && it.engine == original.engine })
        assertTrue(canvas.strokes.first().points.last().x < .49f)
        assertTrue(canvas.strokes.last().points.first().x > .51f)
        assertEquals(original.points.first(), canvas.strokes.first().points.first())
        assertEquals(original.points.last(), canvas.strokes.last().points.last())
        assertTrue(canvas.strokes.map { it.id }.distinct().size == 2)
    }

    @Test fun fastEraserSweepsBetweenEventsAndPublishesOnce() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Stroke
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 700f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 1200f, .5f)
        assertTrue(canvas.strokes.isEmpty()); assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_UP, 600f, 1200f, 0f)
        assertEquals(1, commits)
        canvas.flushInput(); assertEquals(1, commits)
    }

    @Test fun cancelledEraserRestoresInkWithoutPublishing() = onCanvas { canvas ->
        val original = listOf(line()); canvas.strokes = original; canvas.brush = brushes.last()
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f)
        assertTrue(canvas.strokes.isEmpty())
        canvas.send(MotionEvent.ACTION_CANCEL, 600f, 960f, 0f)
        assertEquals(original, canvas.strokes); assertEquals(0, commits)
    }

    @Test fun erasedHoverDoesNotJoinTwoEraserGestures() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.brush = brushes.last()
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 700f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 900f, .01f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 1200f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 600f, 1200f, 0f)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun eraserScopesProtectHiddenAndLockedLayers() = onCanvas { canvas ->
        canvas.layers = listOf(InkLayer("ink", "Ink"), InkLayer("other", "Other"),
            InkLayer("locked", "Locked", locked = true), InkLayer("hidden", "Hidden", visible = false))
        canvas.strokes = canvas.layers.map { line(it.id, it.id) }; canvas.brush = brushes.last()
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f); canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f)
        assertEquals(setOf("other", "locked", "hidden"), canvas.strokes.map { it.layerId }.toSet())
        canvas.eraseActiveLayerOnly = false
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f); canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f)
        assertEquals(setOf("locked", "hidden"), canvas.strokes.map { it.layerId }.toSet())
    }

    private fun InkCanvasView.loop() {
        send(MotionEvent.ACTION_DOWN, 400f, 800f, .5f)
        send(MotionEvent.ACTION_MOVE, 800f, 800f, .5f)
        send(MotionEvent.ACTION_MOVE, 800f, 1100f, .5f)
        send(MotionEvent.ACTION_MOVE, 400f, 1100f, .5f)
        send(MotionEvent.ACTION_UP, 400f, 800f, 0f)
    }

    @Test fun penTouchIsReportedSoFingerWritingCanTurnOffButFingerTouchIsNot() = onCanvas { canvas ->
        var pens = 0
        canvas.onPenDown = { pens++ }
        canvas.send(MotionEvent.ACTION_DOWN, 400f, 800f, .5f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 400f, 800f, 0f, finger = true)
        assertEquals(0, pens)
        canvas.send(MotionEvent.ACTION_DOWN, 400f, 800f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 400f, 800f, 0f)
        assertEquals(1, pens)
    }

    /** One event with several pointers; each is (pen?, x, y), with pointer id = index. */
    private fun InkCanvasView.touch(action: Int, vararg pointers: Triple<Boolean, Float, Float>, actionIndex: Int = 0,
                                    time: Long = SystemClock.uptimeMillis(), flags: Int = 0) {
        val properties = Array(pointers.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = if (pointers[i].first) MotionEvent.TOOL_TYPE_STYLUS else MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(pointers.size) { i -> MotionEvent.PointerCoords().apply { x = pointers[i].second; y = pointers[i].third; pressure = .5f; size = 1f } }
        val event = MotionEvent.obtain(time, time, action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), pointers.size, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN or InputDevice.SOURCE_STYLUS, flags)
        onTouchEvent(event); event.recycle()
    }
    private fun pen(x: Float, y: Float) = Triple(true, x, y)
    private fun palm(x: Float, y: Float) = Triple(false, x, y)

    @Test fun palmCancelledByAndroidKeepsThePenStrokeInProgress() = onCanvas { canvas ->
        canvas.touch(MotionEvent.ACTION_DOWN, pen(100f, 100f))
        canvas.touch(MotionEvent.ACTION_POINTER_DOWN, pen(100f, 100f), palm(900f, 1500f), actionIndex = 1)
        canvas.touch(MotionEvent.ACTION_MOVE, pen(400f, 400f), palm(900f, 1500f))
        canvas.touch(MotionEvent.ACTION_POINTER_UP, pen(400f, 400f), palm(900f, 1500f), actionIndex = 1, flags = MotionEvent.FLAG_CANCELED)
        canvas.touch(MotionEvent.ACTION_MOVE, pen(600f, 600f))
        canvas.touch(MotionEvent.ACTION_UP, pen(600f, 600f))
        assertEquals("The pen stroke survives the palm Android rejected", 1, canvas.strokes.size)
        assertTrue(canvas.strokes.single().points.any { it.x >= .45f })
    }

    /** Two fingers that never land together: the first at (500, 900), moved by [drift], and the second [gap] ms later; then they spread. */
    private fun InkCanvasView.pinch(gap: Long, drift: Float = 0f) {
        val down = SystemClock.uptimeMillis()
        fun step(action: Int, at: Long, vararg fingers: Pair<Float, Float>) {
            val properties = Array(fingers.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(fingers.size) { i -> MotionEvent.PointerCoords().apply { x = fingers[i].first; y = fingers[i].second; pressure = .5f; size = 1f } }
            val event = MotionEvent.obtain(down, down + at, action, fingers.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            onTouchEvent(event); event.recycle()
        }
        val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val x = 500f - drift
        step(MotionEvent.ACTION_DOWN, 0, 500f to 900f)
        if (drift != 0f) for (i in 1..4) step(MotionEvent.ACTION_MOVE, gap * i / 5, 500f - drift * i / 4 to 900f)
        step(second, gap, x to 900f, 700f to 900f)
        for (i in 1..8) step(MotionEvent.ACTION_MOVE, gap + 16L * i, x - 20f * i to 900f, 700f + 20f * i to 900f)
        step(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), gap + 150, x - 160f to 900f, 860f to 900f)
        step(MotionEvent.ACTION_UP, gap + 170, x - 160f to 900f)
    }

    /** Play review of 1.0.51: with "Write with finger" on, zooming left dots on the page. */
    @Test fun pinchingLeavesNoDotOnAnyKindOfPage() = listOf(false, true).forEach { infinite ->
        listOf(40L to 0f, 120L to 8f, 120L to 60f, 600L to 0f).forEach { (gap, drift) ->
            onCanvas { canvas ->
                canvas.infiniteCanvas = infinite; canvas.fingerDrawing = true
                var saves = 0
                canvas.onStrokesChanged = { saves++ }
                repeat(3) { canvas.pinch(gap, drift) }
                assertEquals("infinite=$infinite gap=$gap drift=$drift", 0, canvas.strokes.size)
                assertEquals("Nothing is saved either", 0, saves)
            }
        }
    }

    @Test fun pinchingWithTheEraserErasesNothing() = listOf(false, true).forEach { infinite ->
        onCanvas { canvas ->
            canvas.infiniteCanvas = infinite; canvas.fingerDrawing = true
            canvas.send(MotionEvent.ACTION_DOWN, 450f, 900f, 1f, finger = true)
            canvas.send(MotionEvent.ACTION_MOVE, 550f, 900f, 1f, finger = true)
            canvas.send(MotionEvent.ACTION_UP, 550f, 900f, 0f, finger = true)
            val written = canvas.strokes
            assertEquals(1, written.size)
            canvas.brush = brushes.first { it.eraser }
            canvas.pinch(80)
            assertEquals("infinite=$infinite", written, canvas.strokes)
        }
    }

    @Test fun aFingerStrokeUnderWayIsKeptWhenAnotherFingerLands() = listOf(false, true).forEach { infinite ->
        onCanvas { canvas ->
            canvas.infiniteCanvas = infinite; canvas.fingerDrawing = true
            canvas.pinch(600, 300f)
            assertEquals("infinite=$infinite", 1, canvas.strokes.size)
        }
    }

    @Test fun fingerIsIgnoredWhileThePenHoversNearby() = onCanvas { canvas ->
        canvas.fingerDrawing = true
        val now = SystemClock.uptimeMillis()
        val hover = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
            arrayOf(MotionEvent.PointerCoords().apply { x = 100f; y = 100f }), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        canvas.onHoverEvent(hover); hover.recycle()
        canvas.touch(MotionEvent.ACTION_DOWN, palm(900f, 1500f), time = now + 100)
        canvas.touch(MotionEvent.ACTION_MOVE, palm(950f, 1550f), time = now + 150)
        canvas.touch(MotionEvent.ACTION_UP, palm(950f, 1550f), time = now + 200)
        assertTrue("A hand resting while the pen hovers must not write", canvas.strokes.isEmpty())
        canvas.touch(MotionEvent.ACTION_DOWN, palm(300f, 300f), time = now + 1000)
        canvas.touch(MotionEvent.ACTION_MOVE, palm(500f, 500f), time = now + 1050)
        canvas.touch(MotionEvent.ACTION_UP, palm(500f, 500f), time = now + 1100)
        assertEquals("Away from the pen, a finger writes as before", 1, canvas.strokes.size)
    }

    @Test fun fingerInkUnderwayWhenThePenLandsIsDropped() = onCanvas { canvas ->
        canvas.fingerDrawing = true
        canvas.touch(MotionEvent.ACTION_DOWN, palm(900f, 1500f))
        canvas.touch(MotionEvent.ACTION_MOVE, palm(950f, 1550f))
        canvas.touch(MotionEvent.ACTION_POINTER_DOWN, palm(950f, 1550f), pen(100f, 100f), actionIndex = 1)
        canvas.touch(MotionEvent.ACTION_MOVE, palm(950f, 1550f), pen(300f, 300f))
        canvas.touch(MotionEvent.ACTION_POINTER_UP, palm(950f, 1550f), pen(300f, 300f), actionIndex = 1)
        canvas.touch(MotionEvent.ACTION_UP, palm(950f, 1550f))
        assertEquals("Only the pen stroke is kept", 1, canvas.strokes.size)
        assertTrue(canvas.strokes.single().points.all { it.x < .5f })
    }

    @Test fun smallFingerMarkJustBeforeThePenIsTakenBackButOlderWritingStays() = onCanvas { canvas ->
        canvas.fingerDrawing = true
        canvas.touch(MotionEvent.ACTION_DOWN, palm(900f, 1500f)); canvas.touch(MotionEvent.ACTION_MOVE, palm(905f, 1505f)); canvas.touch(MotionEvent.ACTION_UP, palm(905f, 1505f))
        assertEquals(1, canvas.strokes.size)
        val soon = SystemClock.uptimeMillis() + 200
        canvas.touch(MotionEvent.ACTION_DOWN, pen(100f, 100f), time = soon); canvas.touch(MotionEvent.ACTION_MOVE, pen(300f, 300f), time = soon + 20); canvas.touch(MotionEvent.ACTION_UP, pen(300f, 300f), time = soon + 40)
        assertEquals("The palm dot is removed, the pen stroke stays", 1, canvas.strokes.size)
        assertTrue(canvas.strokes.single().points.all { it.x < .5f })

        val written = canvas.strokes.size
        canvas.touch(MotionEvent.ACTION_DOWN, palm(600f, 900f), time = soon + 2000); canvas.touch(MotionEvent.ACTION_MOVE, palm(605f, 905f), time = soon + 2020); canvas.touch(MotionEvent.ACTION_UP, palm(605f, 905f), time = soon + 2040)
        val later = SystemClock.uptimeMillis() + 1000
        canvas.touch(MotionEvent.ACTION_DOWN, pen(100f, 600f), time = later); canvas.touch(MotionEvent.ACTION_MOVE, pen(300f, 700f), time = later + 20); canvas.touch(MotionEvent.ACTION_UP, pen(300f, 700f), time = later + 40)
        assertEquals("A finger mark a second before the pen is kept", written + 2, canvas.strokes.size)
    }

    private fun InkCanvasView.penWithButtons(action: Int, x: Float, y: Float, buttons: Int, time: Long = SystemClock.uptimeMillis()) {
        val event = MotionEvent.obtain(time, time, action, 1, arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
            arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .5f; size = 1f }), 0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        if (action == MotionEvent.ACTION_HOVER_MOVE) onHoverEvent(event) else onTouchEvent(event)
        event.recycle()
    }

    @Test fun holdingThePenButtonErasesInsteadOfWritingAndNeverClicks() = onCanvas { canvas ->
        val clicks = mutableListOf<PenClickAction>(); canvas.onPenButton = { clicks += it }
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 800f, .5f); canvas.send(MotionEvent.ACTION_MOVE, 1100f, 800f, .5f); canvas.send(MotionEvent.ACTION_UP, 1100f, 800f, 0f)
        val line = canvas.strokes.single().id
        val button = MotionEvent.BUTTON_STYLUS_PRIMARY
        canvas.penWithButtons(MotionEvent.ACTION_DOWN, 600f, 500f, button)
        canvas.penWithButtons(MotionEvent.ACTION_MOVE, 600f, 800f, button)
        canvas.penWithButtons(MotionEvent.ACTION_MOVE, 600f, 1100f, button)
        canvas.penWithButtons(MotionEvent.ACTION_UP, 600f, 1100f, 0)
        assertTrue("The held button erased the line", canvas.strokes.none { it.id == line })
        assertTrue("Nothing new was written", canvas.strokes.none { stroke -> stroke.points.all { kotlin.math.abs(it.x - .5f) < .01f } })
        assertTrue(clicks.isEmpty())
    }

    @Test fun holdingThePenButtonForTheLassoSelects() = onCanvas { canvas ->
        canvas.penButtons = PenButtonSettings(hold = PenHoldAction.Lasso)
        canvas.send(MotionEvent.ACTION_DOWN, 500f, 900f, .5f); canvas.send(MotionEvent.ACTION_MOVE, 700f, 900f, .5f); canvas.send(MotionEvent.ACTION_UP, 700f, 900f, 0f)
        val dash = canvas.strokes.single().id
        val button = MotionEvent.BUTTON_STYLUS_PRIMARY
        listOf(400f to 800f, 800f to 800f, 800f to 1000f, 400f to 1000f, 400f to 800f).forEachIndexed { i, (x, y) ->
            canvas.penWithButtons(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, x, y, button)
        }
        canvas.penWithButtons(MotionEvent.ACTION_UP, 400f, 800f, 0)
        assertEquals(setOf(dash), canvas.selectedStrokeIds)
        assertEquals("The loop selected, it didn't write", 1, canvas.strokes.size)
    }

    /** A box over most of the page with three dots in it, as someone wrote to the project (issue #36). */
    private fun InkCanvasView.dotsInABox(filled: Boolean): List<InkStroke> {
        val box = InkStroke("Fineliner", android.graphics.Color.BLUE, 3f,
            listOf(InkPoint(.1f, .1f, 1f), InkPoint(.9f, .1f, 1f), InkPoint(.9f, .7f, 1f), InkPoint(.1f, .7f, 1f), InkPoint(.1f, .1f, 1f)),
            id = "box", engine = "shape-v1", filled = filled, fillColor = if (filled) android.graphics.Color.YELLOW else null)
        val dots = listOf(.4f, .5f, .6f).mapIndexed { i, x -> line().copy(id = "dot$i", points = listOf(InkPoint(x, .3f, .5f), InkPoint(x + .002f, .3f, .5f, 20))) }
        selectedStrokeIds = emptySet(); strokes = listOf(box) + dots; mode = CanvasMode.Lasso; fingerDrawing = true
        return dots
    }
    private fun InkCanvasView.loop(vararg at: Pair<Float, Float>) {
        at.forEachIndexed { i, (x, y) -> send(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, x, y, 1f, finger = true) }
        send(MotionEvent.ACTION_UP, at.last().first, at.last().second, 0f, finger = true)
    }

    @Test fun theExactAreaLassoCutsWhatCrossesTheLoopAndSmartDoesNot() = onCanvas { canvas ->
        val written = line().copy(points = listOf(InkPoint(.1f, .5f, .5f), InkPoint(.5f, .5f, .5f, 20), InkPoint(.9f, .5f, .5f, 40)))
        fun loop(kind: LassoKind) {
            canvas.selectedStrokeIds = emptySet(); canvas.strokes = listOf(written); canvas.mode = CanvasMode.Lasso; canvas.fingerDrawing = true; canvas.lassoKind = kind
            canvas.loop(300f to 700f, 1100f to 700f, 1100f to 1200f, 300f to 1200f, 300f to 700f)
        }
        loop(LassoKind.Smart)
        assertEquals(listOf(written), canvas.strokes); assertEquals(setOf("line"), canvas.selectedStrokeIds)
        var saved: List<InkStroke>? = null; var cut: List<String> = emptyList()
        canvas.onStrokesChanged = { saved = it }; canvas.onStrokesCut = { cut = it }
        loop(LassoKind.Freeform)
        assertEquals("the part inside is a stroke of its own", canvas.strokes, saved); assertTrue(canvas.strokes.size > 1)
        assertEquals(canvas.strokes.map { it.id }.toSet(), cut.toSet())
        val taken = canvas.strokes.single { it.id in canvas.selectedStrokeIds }
        assertTrue(taken.points.minOf { it.x } > .15f); assertEquals(.1f, canvas.strokes.minOf { s -> s.points.minOf { it.x } }, 1e-4f)
    }

    @Test fun aLoopAroundDotsInABoxTakesTheDotsAndNotTheBox() = onCanvas { canvas ->
        for (filled in listOf(false, true)) {
            canvas.dotsInABox(filled)
            canvas.loop(420f to 500f, 780f to 500f, 780f to 660f, 420f to 660f, 420f to 500f)
            assertEquals("filled: $filled", setOf("dot0", "dot1", "dot2"), canvas.selectedStrokeIds)
            // Nothing else in the loop: the filled box is what was meant, as before.
            canvas.selectedStrokeIds = emptySet()
            canvas.loop(420f to 900f, 780f to 900f, 780f to 1060f, 420f to 1060f, 420f to 900f)
            assertEquals("filled: $filled", if (filled) setOf("box") else emptySet<String>(), canvas.selectedStrokeIds)
            // A loop that only crosses the box's line still leaves the box: it lies mostly outside.
            canvas.selectedStrokeIds = emptySet()
            canvas.loop(420f to 100f, 780f to 100f, 780f to 660f, 420f to 660f, 420f to 100f)
            assertEquals("filled: $filled", setOf("dot0", "dot1", "dot2"), canvas.selectedStrokeIds)
            // A loop around the whole box takes it with the dots.
            canvas.selectedStrokeIds = emptySet()
            canvas.loop(60f to 100f, 1140f to 100f, 1140f to 1440f, 60f to 1440f, 60f to 100f)
            assertEquals("filled: $filled", setOf("box", "dot0", "dot1", "dot2"), canvas.selectedStrokeIds)
        }
    }

    @Test fun aTapOrTinyLoopOnADotInABoxTakesTheDot() = onCanvas { canvas ->
        for (filled in listOf(false, true)) {
            canvas.dotsInABox(filled)
            canvas.loop(600f to 576f)
            assertEquals("tap, filled: $filled", setOf("dot1"), canvas.selectedStrokeIds)
            canvas.selectedStrokeIds = emptySet()
            canvas.loop(597f to 573f, 605f to 573f, 605f to 579f, 597f to 579f)
            assertEquals("tiny loop, filled: $filled", setOf("dot1"), canvas.selectedStrokeIds)
            // The empty paper of the box still picks the box.
            canvas.selectedStrokeIds = emptySet()
            canvas.loop(600f to 1000f)
            assertEquals("empty, filled: $filled", setOf("box"), canvas.selectedStrokeIds)
        }
    }

    @Test fun theLassoEraserLeavesTheFilledBoxAroundTheDots() = onCanvas { canvas ->
        canvas.dotsInABox(true); canvas.mode = CanvasMode.Write
        canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Lasso
        canvas.loop(420f to 500f, 780f to 500f, 780f to 660f, 420f to 660f, 420f to 500f)
        assertEquals(listOf("box"), canvas.strokes.map { it.id })
    }

    @Test fun holdingThePenButtonForPanMovesTheCanvasAndWritesNothing() = onCanvas { canvas ->
        canvas.infiniteCanvas = true
        canvas.penButtons = PenButtonSettings(hold = PenHoldAction.Pan)
        val clicks = mutableListOf<PenClickAction>(); canvas.onPenButton = { clicks += it }
        val startX = canvas.viewportCenterX; val startY = canvas.viewportCenterY
        val button = MotionEvent.BUTTON_STYLUS_PRIMARY
        canvas.penWithButtons(MotionEvent.ACTION_DOWN, 600f, 900f, button)
        canvas.penWithButtons(MotionEvent.ACTION_MOVE, 900f, 1100f, button)
        canvas.penWithButtons(MotionEvent.ACTION_UP, 900f, 1100f, 0)
        assertTrue("The page moved with the pen", canvas.viewportCenterX < startX && canvas.viewportCenterY < startY)
        assertTrue(canvas.strokes.isEmpty())
        assertTrue(clicks.isEmpty())
    }

    @Test fun penPanInTheScrollLayoutScrollsThePageList() = onCanvas { canvas ->
        canvas.penState = DocumentPenState()
        canvas.penButtons = PenButtonSettings(secondaryHold = PenHoldAction.Pan)
        val scrolled = mutableListOf<Float>(); canvas.onVerticalFingerScroll = { scrolled += it }
        val button = MotionEvent.BUTTON_STYLUS_SECONDARY
        canvas.penWithButtons(MotionEvent.ACTION_DOWN, 600f, 1200f, button)
        canvas.penWithButtons(MotionEvent.ACTION_MOVE, 600f, 900f, button)
        canvas.penWithButtons(MotionEvent.ACTION_UP, 600f, 900f, 0)
        assertEquals("Pen up 300 px: the list goes 300 px on", 300f, scrolled.sum(), .5f)
        assertTrue(canvas.strokes.isEmpty())
    }

    @Test fun hoveringWithTheButtonHeldErasesWhenWorkWhileHoveringIsOn() = onCanvas { canvas ->
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 800f, .5f); canvas.send(MotionEvent.ACTION_MOVE, 1100f, 800f, .5f); canvas.send(MotionEvent.ACTION_UP, 1100f, 800f, 0f)
        val line = canvas.strokes.single().id
        val clicks = mutableListOf<PenClickAction>(); canvas.onPenButton = { clicks += it }
        val button = MotionEvent.BUTTON_STYLUS_PRIMARY
        val now = SystemClock.uptimeMillis()
        // Off (the default): hovering never erases.
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 500f, button, now)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 1100f, button, now + 600)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 1100f, 0, now + 700)
        assertTrue(canvas.strokes.any { it.id == line })
        canvas.penButtons = PenButtonSettings(holdWhileHovering = true)
        val later = now + 2000
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 500f, button, later)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 600f, button, later + PenButtonSettings.CLICK_MS + 50)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 800f, button, later + PenButtonSettings.CLICK_MS + 80)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 1100f, button, later + PenButtonSettings.CLICK_MS + 110)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 600f, 1100f, 0, later + PenButtonSettings.CLICK_MS + 140)
        assertTrue("The hovering pen erased the line", canvas.strokes.none { it.id == line })
        assertTrue("Nothing was written", canvas.strokes.isEmpty())
        assertTrue(clicks.isEmpty())
        // The pen writes again once the button is let go.
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 300f, .5f); canvas.send(MotionEvent.ACTION_MOVE, 500f, 300f, .5f); canvas.send(MotionEvent.ACTION_UP, 500f, 300f, 0f)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun shortPenButtonPressWhileHoveringRunsTheClickAction() = onCanvas { canvas ->
        val clicks = mutableListOf<PenClickAction>(); canvas.onPenButton = { clicks += it }
        val now = SystemClock.uptimeMillis()
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 300f, 300f, 0, now)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 300f, 300f, MotionEvent.BUTTON_STYLUS_PRIMARY, now + 10)
        canvas.penWithButtons(MotionEvent.ACTION_HOVER_MOVE, 300f, 300f, 0, now + 120)
        assertEquals(listOf(PenClickAction.SwitchEraser), clicks)
        assertTrue(canvas.strokes.isEmpty())
    }

    @Test fun lassoEraserErasesCrossingSparseStrokesInOneAction() = onCanvas { canvas ->
        canvas.strokes = listOf(line(), line("outside", y = .2f))
        canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Lasso
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.loop()
        assertEquals(listOf("outside"), canvas.strokes.map { it.id }); assertEquals(1, commits)
        assertTrue(canvas.selectedStrokeIds.isEmpty())
    }

    @Test fun rectangleSelectionFindsSparseCrossingAndCanDrag() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.mode = CanvasMode.Lasso; canvas.lassoKind = LassoKind.Rectangle
        canvas.send(MotionEvent.ACTION_DOWN, 400f, 800f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 800f, 1100f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 800f, 1100f, 0f)
        assertEquals(setOf("line"), canvas.selectedStrokeIds)
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 1100f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 600f, 1100f, 0f)
        assertEquals(1, commits); assertTrue(canvas.strokes.single().points.all { it.y > .5f })
    }

    @Test fun partialEraserHasSameDocumentSizeWhenZoomed() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Pixel
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f); canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f)
        val gapAtFit = canvas.strokes.last().points.first().x - canvas.strokes.first().points.last().x
        canvas.strokes = listOf(line()); canvas.setZoom(2f)
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f); canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f)
        val gapAtZoom = canvas.strokes.last().points.first().x - canvas.strokes.first().points.last().x
        assertEquals(gapAtFit, gapAtZoom, .0001f)
    }

    @Test fun shapeToolsProduceFiniteClosedAndOpenGeometry() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape; canvas.shapeFilled = true
        for (kind in ShapeKind.entries) {
            canvas.strokes = emptyList(); canvas.shapeKind = kind
            canvas.send(MotionEvent.ACTION_DOWN, 200f, 300f, .4f)
            canvas.send(MotionEvent.ACTION_MOVE, 700f, 900f, .7f)
            canvas.send(MotionEvent.ACTION_UP, 1000f, 1400f, 0f)
            val stroke = canvas.strokes.single()
            assertEquals(kind.closed, stroke.filled)
            assertTrue(stroke.points.all { it.x.isFinite() && it.y.isFinite() && it.x in 0f..1f && it.y in 0f..1f })
            if (kind == ShapeKind.Circle || kind == ShapeKind.Square) {
                val w = (stroke.points.maxOf { it.x } - stroke.points.minOf { it.x }) * 1200f
                val h = (stroke.points.maxOf { it.y } - stroke.points.minOf { it.y }) * 1920f
                assertEquals(w, h, .01f)
            }
        }
    }

    @Test fun textDraggingContinuesForMultipleMovesAndCommitsOnce() = onCanvas { canvas ->
        canvas.texts = listOf(InkText(id = "text", text = "Hello", x = .1f, y = .2f))
        canvas.mode = CanvasMode.Objects
        var commits = 0; canvas.onObjectsChanged = { _, _ -> commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 130f, 380f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 250f, 480f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 370f, 580f, .5f)
        assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_UP, 370f, 580f, 0f)
        assertEquals(1, commits); assertEquals(.3f, canvas.texts.single().x, .001f)
        assertTrue(canvas.texts.single().y > .3f)
    }

    @Test fun fillGesturePublishesOnceAndCancellationRestoresIt() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Rectangle
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 600f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 600f, 600f, 0f)
        canvas.mode = CanvasMode.Fill
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f)
        assertTrue(canvas.strokes.single().filled); assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_CANCEL, 300f, 300f, 0f)
        assertFalse(canvas.strokes.single().filled); assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 300f, 300f, 0f)
        assertTrue(canvas.strokes.single().filled); assertEquals(1, commits)
    }

    @Test fun partlyErasedFilledShapeKeepsItsBorderColour() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Rectangle; canvas.shapeFilled = true
        canvas.shapeColor = android.graphics.Color.BLACK; canvas.shapeFillColor = android.graphics.Color.BLUE; canvas.shapeWidth = 12f
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 600f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 600f, 600f, 0f)
        canvas.mode = CanvasMode.Write; canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Pixel
        fun pixel(x: Int, y: Int): Int {
            val bitmap = android.graphics.Bitmap.createBitmap(600, 960, android.graphics.Bitmap.Config.ARGB_8888)
            val saved = deserializeNotebook(serializeNotebook(Notebook(title = "Cut", pages = listOf(NotebookPage(strokes = canvas.strokes))))).pages.single()
            NotebookRenderer.drawPage(android.graphics.Canvas(bitmap), saved, 600, 960)
            return bitmap.getPixel(x, y).also { bitmap.recycle() }
        }
        // A hole in the middle: the fill is cut there, the black border stays all round.
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f); canvas.send(MotionEvent.ACTION_UP, 300f, 300f, 0f)
        assertEquals(android.graphics.Color.WHITE, pixel(150, 150))
        assertEquals(android.graphics.Color.BLUE, pixel(200, 200))
        assertEquals(android.graphics.Color.BLACK, pixel(50, 150))
        assertEquals(android.graphics.Color.BLACK, pixel(300, 150))
        // Then through the left edge: border and fill are both gone there, the other edges stay black.
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 450f, .5f); canvas.send(MotionEvent.ACTION_UP, 100f, 450f, 0f)
        assertEquals(android.graphics.Color.WHITE, pixel(50, 225))
        assertEquals(android.graphics.Color.BLACK, pixel(300, 150))
        assertEquals(android.graphics.Color.BLUE, pixel(200, 200))
    }

    @Test fun partialEraserCutsHoleInFilledShapeAndExportsAsVector() = onCanvas { canvas ->
        canvas.mode = CanvasMode.Shape; canvas.shapeKind = ShapeKind.Rectangle; canvas.shapeFilled = true
        // A visible fill: the default is white, which the pixel checks below could not tell from a hole.
        canvas.shapeFillColor = android.graphics.Color.BLUE
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 600f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 600f, 600f, 0f)
        canvas.mode = CanvasMode.Write; canvas.brush = brushes.last(); canvas.eraserMode = EraserMode.Pixel
        canvas.send(MotionEvent.ACTION_DOWN, 300f, 300f, .5f); canvas.send(MotionEvent.ACTION_UP, 300f, 300f, 0f)
        // The black border and the blue fill are two pieces; the fill, first, is the one with the hole.
        assertEquals(2, canvas.strokes.size)
        assertTrue(canvas.strokes.all { it.filled && it.engine == FilledInkEraser.FORMAT })
        val result = canvas.strokes.first()
        val bitmap = android.graphics.Bitmap.createBitmap(600, 960, android.graphics.Bitmap.Config.ARGB_8888)
        val drawing = android.graphics.Canvas(bitmap); drawing.drawColor(android.graphics.Color.WHITE)
        NotebookRenderer.drawStroke(drawing, result, 600f, 960f)
        assertEquals(android.graphics.Color.WHITE, bitmap.getPixel(150, 150))
        assertFalse(android.graphics.Color.WHITE == bitmap.getPixel(200, 200))
        val hole = listOf(androidx.compose.ui.geometry.Offset(.249f, .155f), androidx.compose.ui.geometry.Offset(.251f, .155f),
            androidx.compose.ui.geometry.Offset(.251f, .157f), androidx.compose.ui.geometry.Offset(.249f, .157f))
        assertFalse(InkGeometry.intersects(result, hole))
        val note = Notebook(title = "Cut vector", pages = listOf(NotebookPage(strokes = listOf(result))))
        val restored = deserializeNotebook(serializeNotebook(note)).pages.single().strokes.single()
        // Points are saved with 5 decimals (NotebookStorage.compact), so they come back close, not bit for bit.
        assertEquals(result.copy(points = emptyList()), restored.copy(points = emptyList()))
        assertEquals(result.points.size, restored.points.size)
        result.points.zip(restored.points).forEach { (before, after) ->
            assertEquals(before.x, after.x, .00001f); assertEquals(before.y, after.y, .00001f)
            assertEquals(before.pressure, after.pressure, .00001f); assertEquals(before.elapsedMillis, after.elapsedMillis)
        }
        bitmap.recycle()
    }

    @Test fun selectionTransformsPreserveGroupAndStayOnPage() = onCanvas {
        val original = line()
        val changed = InkSelection.transform(listOf(original), setOf(original.id), scale = 2f, rotation = 90f).single()
        assertTrue(changed.points.all { it.x in 0f..1f && it.y in 0f..1f })
        assertEquals(original.tags, changed.tags)
        assertEquals(original.points.map { it.pressure }, changed.points.map { it.pressure })
        assertEquals(changed.points.first().x, changed.points.last().x, .001f)
        assertTrue(changed.points.first().y < changed.points.last().y)
        val flipped = InkSelection.transform(listOf(original), setOf(original.id), flipX = true).single()
        assertEquals(.9f, flipped.points.first().x, .0001f)
        assertEquals(.1f, flipped.points.last().x, .0001f)
    }

    @Test fun mouseDrawsWithPalmRejectionEnabled() = onCanvas { canvas ->
        assertFalse(canvas.fingerDrawing)
        canvas.send(MotionEvent.ACTION_DOWN, 100f, 100f, 1f, mouse = true)
        canvas.send(MotionEvent.ACTION_MOVE, 200f, 200f, 1f, mouse = true)
        canvas.send(MotionEvent.ACTION_UP, 200f, 200f, 0f, mouse = true)
        assertEquals(1, canvas.strokes.size)
    }

    @Test fun everyBrushRendersWithJetpackInk() = onCanvas {
        val bitmap = android.graphics.Bitmap.createBitmap(600, 960, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        for (brush in brushes.filterNot { it.eraser }) {
            canvas.drawColor(android.graphics.Color.WHITE)
            val stroke = line().copy(brush = brush.name, color = brush.color, width = brush.width)
            NotebookRenderer.drawStroke(canvas, stroke, 600f, 960f)
            assertFalse("${brush.name} must render", bitmap.getPixel(300, 480) == android.graphics.Color.WHITE)
        }
        bitmap.recycle()
    }

    @Test fun autoReturnCallbackHappensOnceAtPressureCutoff() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.brush = brushes.last()
        var finishes = 0; canvas.onEraseFinished = { finishes++ }
        canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 1000f, .01f)
        assertEquals(1, finishes)
        canvas.send(MotionEvent.ACTION_MOVE, 800f, 1000f, .01f)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 1700f, 0f)
        assertEquals(1, finishes)
    }

    @Test fun imageResizeAndCancelledTextDragHonorTransactions() = onCanvas { canvas ->
        canvas.images = listOf(InkImage(id = "image", path = "unused", x = .1f, y = .1f, width = .2f, height = .2f))
        canvas.mode = CanvasMode.Objects
        canvas.send(MotionEvent.ACTION_DOWN, 180f, 300f, .5f); canvas.send(MotionEvent.ACTION_UP, 180f, 300f, 0f)
        var commits = 0; canvas.onObjectsChanged = { _, _ -> commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 360f, 576f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 480f, 768f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 480f, 768f, 0f)
        assertEquals(.3f, canvas.images.single().width, .001f)
        assertEquals(.3f, canvas.images.single().height, .001f); assertEquals(1, commits)
        val original = listOf(InkText(id = "text", text = "Hello", x = .1f, y = .2f))
        canvas.texts = original
        canvas.send(MotionEvent.ACTION_DOWN, 130f, 380f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 250f, 480f, .5f)
        canvas.send(MotionEvent.ACTION_CANCEL, 250f, 480f, 0f)
        assertEquals(original, canvas.texts); assertEquals(1, commits)
    }

    @Test fun hardwareEraserOverridesShapeAndSelectionTools() = onCanvas { canvas ->
        for (tool in listOf(CanvasMode.Shape, CanvasMode.Lasso, CanvasMode.Objects, CanvasMode.Pan)) {
            canvas.strokes = listOf(line()); canvas.mode = tool
            canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f, .5f, eraser = true)
            canvas.send(MotionEvent.ACTION_UP, 600f, 960f, 0f, eraser = true)
            assertTrue("Hardware eraser in $tool", canvas.strokes.isEmpty())
            assertFalse(canvas.brush.eraser)
        }
    }

    private fun InkCanvasView.selectCompactInk(): InkStroke {
        val stroke = line().copy(points = listOf(InkPoint(.2f, .3f, .4f, 0), InkPoint(.35f, .4f, .8f, 100)))
        strokes = listOf(stroke); mode = CanvasMode.Lasso; selectedStrokeIds = setOf(stroke.id)
        return stroke
    }

    @Test fun selectedInkCanBeDraggedByFingerWithFingerDrawingOff() = onCanvas { canvas ->
        canvas.selectCompactInk()
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 330f, 672f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 690f, 1056f, 1f, finger = true)
        assertEquals(0, commits)
        canvas.send(MotionEvent.ACTION_UP, 690f, 1056f, 0f, finger = true)
        assertEquals(.5f, canvas.strokes.single().points.first().x, .0001f)
        assertEquals(.5f, canvas.strokes.single().points.first().y, .0001f)
        assertEquals(setOf("line"), canvas.selectedStrokeIds); assertEquals(1, commits)
        assertFalse(canvas.fingerDrawing)
    }

    @Test fun shapeRendererKeepsFillAndBorderSeparate() = onCanvas {
        val shape = InkStroke("Fineliner", android.graphics.Color.BLUE, 8f,
            listOf(InkPoint(.2f,.2f,1f),InkPoint(.6f,.2f,1f),InkPoint(.6f,.6f,1f),InkPoint(.2f,.6f,1f),InkPoint(.2f,.2f,1f)),
            engine = "shape-v1", filled = true, fillColor = android.graphics.Color.YELLOW)
        val bitmap = android.graphics.Bitmap.createBitmap(600,960,android.graphics.Bitmap.Config.ARGB_8888)
        try {
            NotebookRenderer.drawPage(android.graphics.Canvas(bitmap), NotebookPage(strokes = listOf(shape)),600,960)
            assertEquals(android.graphics.Color.YELLOW, bitmap.getPixel(240,384))
            assertEquals(android.graphics.Color.BLUE, bitmap.getPixel(120,384))
        } finally { bitmap.recycle() }
    }

    @Test fun pencilMovesSmallSelectedShapeFromCenterWithoutResizing() = onCanvas { canvas ->
        val shape = line().copy(points = listOf(
            InkPoint(.25f, .25f, .5f), InkPoint(.27f, .25f, .5f),
            InkPoint(.27f, .265f, .5f), InkPoint(.25f, .265f, .5f), InkPoint(.25f, .25f, .5f)))
        canvas.strokes = listOf(shape); canvas.mode = CanvasMode.Lasso; canvas.selectedStrokeIds = setOf(shape.id)
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 312f, 494.4f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 432f, 686.4f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 432f, 686.4f, 0f)
        val moved = canvas.strokes.single()
        assertEquals(.35f, moved.points.first().x, .0001f)
        assertEquals(.35f, moved.points.first().y, .0001f)
        assertEquals(shape.width, moved.width, .0001f)
        assertEquals(.02f, moved.points[1].x - moved.points[0].x, .0001f)
        assertEquals(setOf(shape.id), canvas.selectedStrokeIds); assertEquals(1, commits)
    }

    @Test fun eraserPresetDoesNotClearSelectionWhenDragging() = onCanvas { canvas ->
        canvas.brush = brushes.last(); canvas.selectCompactInk()
        canvas.send(MotionEvent.ACTION_DOWN, 330f, 672f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 450f, 864f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 450f, 864f, 0f)
        assertEquals(setOf("line"), canvas.selectedStrokeIds)
        assertEquals(.3f, canvas.strokes.single().points.first().x, .0001f)
        assertEquals(.4f, canvas.strokes.single().points.first().y, .0001f)
    }

    @Test fun moveModeCanStartOutsideSelectionAndRetainItAfterDrop() = onCanvas { canvas ->
        canvas.selectCompactInk(); canvas.mode = CanvasMode.MoveSelection
        canvas.send(MotionEvent.ACTION_DOWN, 1000f, 100f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 1120f, 292f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 1120f, 292f, 0f, finger = true)
        assertEquals(.3f, canvas.strokes.single().points.first().x, .0001f)
        assertEquals(.4f, canvas.strokes.single().points.first().y, .0001f)
        assertEquals(setOf("line"), canvas.selectedStrokeIds)
    }

    @Test fun fingerDragsSelectionInsteadOfPanningWhenZoomed() = onCanvas { canvas ->
        canvas.selectCompactInk()
        canvas.strokes = listOf(line().copy(points = listOf(InkPoint(.4f, .4f, .5f), InkPoint(.5f, .5f, .5f))))
        canvas.setZoom(2f)
        canvas.send(MotionEvent.ACTION_DOWN, 480f, 768f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 720f, 960f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 720f, 960f, 0f, finger = true)
        assertEquals(.5f, canvas.strokes.single().points.first().x, .0001f)
        assertEquals(.45f, canvas.strokes.single().points.first().y, .0001f)
        assertEquals(2f, canvas.zoom, .0001f)
    }

    @Test fun selectionDragClampsAtPageEdgeWithoutDistortionOrDrift() = onCanvas { canvas ->
        val original = canvas.selectCompactInk()
        canvas.send(MotionEvent.ACTION_DOWN, 330f, 672f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 5000f, 5000f, .5f)
        val points = canvas.strokes.single().points
        assertEquals(1f, points.last().x, .0001f); assertEquals(1f, points.last().y, .0001f)
        assertEquals(.15f, points.last().x - points.first().x, .0001f)
        assertEquals(.1f, points.last().y - points.first().y, .0001f)
        canvas.send(MotionEvent.ACTION_MOVE, 330f, 672f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 330f, 672f, 0f)
        assertEquals(original, canvas.strokes.single())
    }

    @Test fun pressureCutoffPausesSelectionDragAndIgnoresFalseHoverMoves() = onCanvas { canvas ->
        canvas.selectCompactInk()
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        canvas.send(MotionEvent.ACTION_DOWN, 330f, 672f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 450f, 864f, .5f)
        canvas.send(MotionEvent.ACTION_MOVE, 600f, 1000f, .01f)
        canvas.send(MotionEvent.ACTION_MOVE, 900f, 1200f, .5f)
        canvas.send(MotionEvent.ACTION_UP, 900f, 1200f, 0f)
        assertEquals(1, commits); assertEquals(setOf("line"), canvas.selectedStrokeIds)
        // The too-light sample moves nothing; the drag resumes from there on the next firm press (.3 + .25).
        assertEquals(.55f, canvas.strokes.single().points.first().x, .0001f)
    }

    @Test fun draggingSelectionCornerResizesProportionallyInOneEdit() = onCanvas { canvas ->
        val original = canvas.selectCompactInk()
        var commits = 0; canvas.onStrokesChanged = { commits++ }
        // Bottom-right handle is eight page pixels beyond the selected points.
        canvas.send(MotionEvent.ACTION_DOWN, 428f, 776f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 616f, 976f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 616f, 976f, 0f, finger = true)
        val changed = canvas.strokes.single()
        assertEquals(.2f, changed.points.first().x, .0001f); assertEquals(.3f, changed.points.first().y, .0001f)
        assertEquals(.5f, changed.points.last().x, .0001f); assertEquals(.5f, changed.points.last().y, .0001f)
        assertEquals(original.width * 2f, changed.width, .0001f)
        assertEquals(original.points.map { it.pressure }, changed.points.map { it.pressure })
        assertEquals(1, commits)
    }

    @Test fun cancelledMoveOrResizeRestoresSelectionWithoutSaving() = onCanvas { canvas ->
        for (resize in listOf(false, true)) {
            val original = canvas.selectCompactInk()
            var commits = 0; canvas.onStrokesChanged = { commits++ }
            val x = if (resize) 428f else 330f; val y = if (resize) 776f else 672f
            canvas.send(MotionEvent.ACTION_DOWN, x, y, .5f)
            canvas.send(MotionEvent.ACTION_MOVE, x + 120f, y + 192f, .5f)
            canvas.send(MotionEvent.ACTION_CANCEL, x + 120f, y + 192f, 0f)
            assertEquals(original, canvas.strokes.single()); assertEquals(0, commits)
            assertEquals(setOf("line"), canvas.selectedStrokeIds)
        }
    }

    @Test fun fingerOutsideSelectionStillDoesNotWrite() = onCanvas { canvas ->
        val original = canvas.selectCompactInk()
        canvas.send(MotionEvent.ACTION_DOWN, 1000f, 1300f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_MOVE, 1100f, 1500f, 1f, finger = true)
        canvas.send(MotionEvent.ACTION_UP, 1100f, 1500f, 0f, finger = true)
        assertEquals(listOf(original), canvas.strokes)
        assertEquals(setOf("line"), canvas.selectedStrokeIds)
    }

}
