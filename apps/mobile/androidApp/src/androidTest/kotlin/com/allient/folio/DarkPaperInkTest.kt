package com.allient.folio

import android.graphics.Color
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** On dark paper only the default ink turns light, and only where it lands on the bare paper. */
@RunWith(AndroidJUnit4::class)
class DarkPaperInkTest {
    private val ink = Color.rgb(35, 41, 39)

    private fun written(color: Int = ink, setup: (InkCanvasView) -> Unit = {}): Int {
        var result = 0
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val canvas = InkCanvasView(instrumentation.targetContext) {}
            canvas.layout(0, 0, 1200, 1920)
            canvas.threshold = .1f
            canvas.paperColor = "dark"
            canvas.brush = brushes[0].copy(color = color)
            setup(canvas)
            // A stroke starting at the middle of the page.
            canvas.send(MotionEvent.ACTION_DOWN, 600f, 960f)
            canvas.send(MotionEvent.ACTION_MOVE, 700f, 1000f)
            canvas.send(MotionEvent.ACTION_UP, 800f, 1040f)
            result = canvas.strokes.last().color
        }
        return result
    }

    private fun InkCanvasView.send(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val coords = MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = .6f; size = 1f }
        val event = MotionEvent.obtain(now, now, action, 1, arrayOf(properties), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        onTouchEvent(event)
        event.recycle()
    }

    private val picture = InkImage(path = "/none.png", x = .25f, y = .25f, width = .5f, height = .5f)

    @Test fun defaultInkIsLightOnBareDarkPaper() = assertEquals(PagePaper.LIGHT_INK, written())

    /** Folio's own near-black pens (fountain pens, soft pencils, ballpoints…), so a preset with a new shade of black is not left out. */
    @Test fun everyNearBlackPresetIsLightOnBareDarkPaper() {
        val black = BrushCatalog.presets.filter { preset ->
            val rgb = listOf(Color.red(preset.color), Color.green(preset.color), Color.blue(preset.color))
            Color.alpha(preset.color) == 255 && rgb.max() < 0x30 && rgb.max() - rgb.min() < 0x10
        }
        assertEquals(true, black.any { it.name == "Fountain pen" } && black.any { it.name == "Pencil" })
        for (preset in black) assertEquals(preset.label, PagePaper.LIGHT_INK, written(preset.color))
    }

    @Test fun pickedBlackStaysBlack() = assertEquals(Color.BLACK, written(Color.BLACK))

    @Test fun inkOverAPictureStaysDark() = assertEquals(ink, written { it.images = listOf(picture) })

    @Test fun inkOverAnOwnTemplateStaysDark() = assertEquals(ink, written { canvas ->
        val page = NotebookPage().withTemplatePicture(picture)
        canvas.layers = page.layers; canvas.images = page.images
    })

    @Test fun inkOverAStickyNoteOrATableStaysDark() {
        for (kind in listOf(InkBlock.Sticky, InkBlock.Table)) {
            assertEquals(kind, ink, written { it.blocks = listOf(InkBlock(kind = kind, x = .25f, y = .25f, width = .5f, height = .5f)) })
        }
    }

    @Test fun aPictureElsewhereOrHiddenDoesNotKeepInkDark() {
        assertEquals(PagePaper.LIGHT_INK, written { it.images = listOf(picture.copy(x = 0f, y = 0f, width = .2f, height = .2f)) })
        assertEquals(PagePaper.LIGHT_INK, written {
            it.layers = listOf(InkLayer("ink", "Layer 1"), InkLayer("hidden", "h", visible = false)); it.images = listOf(picture.copy(layerId = "hidden"))
        })
    }

    @Test fun aShapeStartingOnAPictureStaysDark() {
        val shape: (InkCanvasView) -> Unit = { it.mode = CanvasMode.Shape; it.shapeKind = ShapeKind.Line; it.shapeColor = 0xFF252525.toInt() }
        assertEquals(PagePaper.LIGHT_INK, written(setup = shape))
        assertEquals(0xFF252525.toInt(), written { shape(it); it.images = listOf(picture) })
    }
}
