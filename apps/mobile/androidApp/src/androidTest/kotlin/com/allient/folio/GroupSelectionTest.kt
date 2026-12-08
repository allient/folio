package com.allient.folio

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A lasso that encloses several texts, images, notes or ink selects them together, and they move, scale, turn and go as one. */
@RunWith(AndroidJUnit4::class)
class GroupSelectionTest {
    private fun onCanvas(block: (InkCanvasView) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val canvas = InkCanvasView(instrumentation.targetContext) {}
            canvas.layout(0, 0, 1200, 1920)
            canvas.threshold = .1f
            block(canvas)
        }
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float, pressure: Float = .5f) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event)
        event.recycle()
    }

    private fun InkCanvasView.drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        send(MotionEvent.ACTION_DOWN, fromX, fromY)
        send(MotionEvent.ACTION_MOVE, (fromX + toX) / 2f, (fromY + toY) / 2f)
        send(MotionEvent.ACTION_MOVE, toX, toY)
        send(MotionEvent.ACTION_UP, toX, toY, 0f)
    }

    private fun text(id: String, y: Float, x: Float = .1f, layer: String = "ink") = InkText(id = id, text = "word", x = x, y = y, size = 22f, layerId = layer)
    private fun line(id: String = "line", y: Float = .3f) = InkStroke("Fineliner", android.graphics.Color.BLACK, 2f,
        listOf(InkPoint(.1f, y, .4f, 0), InkPoint(.5f, y, .8f, 100)), id = id, engine = JetpackInkEngine.FORMAT)

    private fun InkCanvasView.lassoAll() {
        mode = CanvasMode.Lasso; lassoKind = LassoKind.Rectangle
        drag(40f, 150f, 1150f, 1500f)
    }

    @Test fun lassoAroundTwoTextsSelectsBothAndOneDragMovesThemInOneCommit() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f), text("b", .4f))
        var commits = 0; var moved: List<InkText> = emptyList()
        canvas.onGroupChanged = { _, texts, _, _ -> commits++; moved = texts }
        canvas.lassoAll()
        assertTrue(canvas.hasGroupSelection)
        val box = canvas.groupBoundsPx!!
        canvas.drag(box.centerX(), box.centerY(), box.centerX() + 120f, box.centerY() + 60f)
        assertEquals(1, commits)
        assertEquals(.1f + 120f / 1200f, moved.first { it.id == "a" }.x, .003f)
        assertEquals(.1f + 120f / 1200f, moved.first { it.id == "b" }.x, .003f)
        assertEquals(.2f + 60f / 1920f, moved.first { it.id == "a" }.y, .003f)
        assertEquals(.4f + 60f / 1920f, moved.first { it.id == "b" }.y, .003f)
    }

    @Test fun inkAndTextAreSelectedTogetherAndMoveTogether() = onCanvas { canvas ->
        canvas.strokes = listOf(line(y = .3f)); canvas.texts = listOf(text("a", .4f))
        var strokes: List<InkStroke> = emptyList(); var texts: List<InkText> = emptyList()
        canvas.onGroupChanged = { s, t, _, _ -> strokes = s; texts = t }
        canvas.lassoAll()
        assertTrue(canvas.hasGroupSelection)
        val box = canvas.groupBoundsPx!!
        canvas.drag(box.centerX(), box.centerY(), box.centerX() + 100f, box.centerY())
        assertEquals(.1f + 100f / 1200f, strokes.single().points.first().x, .003f)
        assertEquals(.1f + 100f / 1200f, texts.single().x, .003f)
    }

    @Test fun oneObjectInTheLassoStaysASingleSelection() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f))
        var picked: String? = null; canvas.onObjectSelectionChanged = { id, _ -> picked = id }
        canvas.lassoAll()
        assertFalse(canvas.hasGroupSelection)
        assertEquals("a", picked)
    }

    @Test fun inkOnlyLassoStaysAnInkSelection() = onCanvas { canvas ->
        canvas.strokes = listOf(line("a", .3f), line("b", .4f))
        canvas.lassoAll()
        assertFalse(canvas.hasGroupSelection)
        assertEquals(setOf("a", "b"), canvas.selectedStrokeIds)
    }

    @Test fun lockedLayerObjectsAreNotPartOfTheGroup() = onCanvas { canvas ->
        canvas.layers = listOf(InkLayer(id = "ink", name = "Layer 1"), InkLayer(id = "locked", name = "Locked", locked = true))
        canvas.texts = listOf(text("a", .2f), text("b", .3f), text("c", .4f, layer = "locked"))
        var texts: List<InkText> = emptyList(); canvas.onGroupChanged = { _, t, _, _ -> texts = t }
        canvas.lassoAll()
        val box = canvas.groupBoundsPx!!
        canvas.drag(box.centerX(), box.centerY(), box.centerX() + 100f, box.centerY())
        assertEquals(.1f, texts.first { it.id == "c" }.x, .0001f)
        assertTrue(texts.first { it.id == "a" }.x > .15f)
    }

    @Test fun deleteRemovesEveryItemInOneCommit() = onCanvas { canvas ->
        canvas.strokes = listOf(line()); canvas.texts = listOf(text("a", .2f), text("b", .4f))
        var commits = 0; var left: Triple<Int, Int, Int>? = null
        canvas.onGroupChanged = { s, t, i, _ -> commits++; left = Triple(s.size, t.size, i.size) }
        canvas.lassoAll()
        canvas.runGroupAction(CanvasAction.Delete)
        assertEquals(1, commits); assertEquals(Triple(0, 0, 0), left)
        assertFalse(canvas.hasGroupSelection)
    }

    @Test fun draggingACornerOutwardScalesEveryText() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f), text("b", .4f))
        var texts: List<InkText> = emptyList(); canvas.onGroupChanged = { _, t, _, _ -> texts = t }
        canvas.lassoAll()
        val box = canvas.groupBoundsPx!!
        canvas.drag(box.right, box.bottom, box.right + 300f, box.bottom + 300f)
        assertTrue(texts.all { it.size > 30f })
        assertTrue(texts.first { it.id == "b" }.x > texts.first { it.id == "a" }.x - .0001f)
    }

    @Test fun draggingTheKnobTurnsEveryText() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f), text("b", .4f))
        var texts: List<InkText> = emptyList(); canvas.onGroupChanged = { _, t, _, _ -> texts = t }
        canvas.lassoAll()
        val box = canvas.groupBoundsPx!!
        val knobY = box.top - 40f * InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        canvas.drag(box.centerX(), knobY, box.right + 100f, box.centerY())
        assertTrue(texts.all { it.rotation != 0f })
    }

    @Test fun touchingOutsideLetsTheGroupGo() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f), text("b", .4f))
        canvas.lassoAll()
        assertNotNull(canvas.groupBoundsPx)
        canvas.drag(1190f, 1900f, 1190f, 1900f)
        assertFalse(canvas.hasGroupSelection)
    }

    @Test fun theBarCopiesCutsAndDeletes() = onCanvas { canvas ->
        canvas.texts = listOf(text("a", .2f), text("b", .4f))
        val actions = mutableListOf<CanvasAction>(); canvas.onGroupAction = { actions += it }
        var changes = 0; canvas.onGroupChanged = { _, _, _, _ -> changes++ }
        canvas.lassoAll()
        val bar = canvas.groupActionRects()!!
        assertEquals(3, bar.size)
        canvas.drag(bar[0].centerX(), bar[0].centerY(), bar[0].centerX(), bar[0].centerY())
        assertEquals(listOf(CanvasAction.Copy), actions); assertTrue(canvas.hasGroupSelection)
        canvas.drag(bar[1].centerX(), bar[1].centerY(), bar[1].centerX(), bar[1].centerY())
        assertEquals(listOf(CanvasAction.Copy, CanvasAction.Cut), actions)
        assertEquals(0, changes)
        canvas.drag(bar[2].centerX(), bar[2].centerY(), bar[2].centerX(), bar[2].centerY())
        assertEquals(1, changes); assertTrue(canvas.texts.isEmpty())
    }

    @Test fun groupItemsAreWhatIsSelectedOnEditableLayers() = onCanvas { canvas ->
        canvas.layers = listOf(InkLayer(id = "ink", name = "Layer 1"), InkLayer(id = "locked", name = "Locked", locked = true))
        canvas.texts = listOf(text("a", .2f), text("b", .3f), text("c", .4f, layer = "locked"))
        canvas.lassoAll()
        assertEquals(setOf("a", "b"), canvas.groupItems()!!.texts.map { it.id }.toSet())
    }

    @Test fun pastedItemsCanBeSelectedAsAGroup() = onCanvas { canvas ->
        canvas.texts = listOf(text("p", .2f), text("q", .3f))
        canvas.selectGroupIds(GroupMembers(texts = setOf("p", "q")))
        assertTrue(canvas.hasGroupSelection)
        assertNotNull(canvas.groupBoundsPx)
    }
}
