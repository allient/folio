package com.allient.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Edit pens at the end of the pens, and the signs in the pen bar of the tools that are on. */
class EditPensTest : WebPanelScreen() {
    private fun saved() = BrushPresetStore(editor).load().presets.map { it.presetId }

    private fun threePens(): List<String> {
        val store = BrushPresetStore(editor); val pens = store.load().options.first().let { pen -> List(3) { pen.copy(presetId = "test-pen-$it", label = "Pen $it", color = 0xFF252525.toInt(), width = brushes.first { it.name == pen.name }.width, spare = null, onSecond = false) } }
        editor.edit().apply { repeat(40) { remove("brush-preset-id-$it") } }.commit()
        store.save(pens, pens); Thread.sleep(300)
        return pens.map { it.presetId }
    }

    @Test fun pensAreTakenOffBroughtBackMovedAndAdded() {
        val pens = threePens()
        notebook("Single Page", listOf(NotebookPage())) {
            tap("edit-pens"); await("the pens") { node("remove-pen-${pens[1]}") != null }; Thread.sleep(500)
            tap("remove-pen-${pens[1]}"); await("one pen less") { saved() == listOf(pens[0], pens[2]) }
            tap("edit-pens-undo"); await("the pen back in its place") { saved() == pens }; Thread.sleep(800) // The row comes back with an animation.
            val from = bounds(node("tool-row-${pens[0]}")!!); val to = bounds(node("tool-row-${pens[2]}")!!); val grip = from.left + 40f
            drag(grip to from.exactCenterY(), grip to to.exactCenterY()); await("the first pen moved down") { saved().last() == pens[0] }
            tap("edit-pens-add"); await("one pen more") { saved().size == 4 }
        }
    }

    @Test fun aPenInTheListIsChangedWithoutPuttingItInUse() {
        val pens = threePens()
        notebook("Single Page", listOf(NotebookPage())) {
            fun width() = BrushPresetStore(editor).load().presets.first { it.presetId == pens[1] }.width
            val before = width()
            tap("edit-pens"); await("the pens") { node("edit-pen-${pens[1]}") != null }; Thread.sleep(500)
            tap("edit-pen-${pens[1]}"); await("its settings") { node("pen-more") != null }; Thread.sleep(300)
            tap("action-increase-brush-width"); await("a wider pen") { width() > before }
            tap("edit-pen-done"); await("the list again") { node("remove-pen-${pens[1]}") != null }
            back(); await("the bar") { node("preset-${pens[0]}") != null }
            assertEquals("The pen in use changed", true, node("preset-${pens[0]}")?.run { isSelected || isChecked })
        }
    }

    @Test fun aToolThatIsOnShowsInTheBarWhileTheRailIsFolded() {
        editor.edit().putBoolean("sideTools", true).putBoolean("railFolded", false).putBoolean("railOnRight", false).commit()
        notebook("Single Page", listOf(NotebookPage())) {
            assertNull(node("on-ruler"))
            openTool("rail-ruler"); await("its sign") { node("on-ruler") != null }
            tap("rail-fold"); await("the rail folded") { node("rail-lasso") == null }
            assertNotNull(node("on-ruler"))
            tap("on-ruler"); await("the ruler off") { node("on-ruler") == null }
        }
    }

    @Test fun aPenKeepsTwoColoursAndTheOneInUseOpensThePalette() {
        val pens = threePens()
        notebook("Single Page", listOf(NotebookPage())) {
            fun colour() = BrushPresetStore(editor).load().presets.first { it.presetId == pens[0] }.color and 0xFFFFFF
            assertNull("One colour, not a row of them", node("quick-colour-1"))
            tap("pen-colour"); await("the palette") { node("quick-colour-3") != null }; Thread.sleep(400)
            tap("quick-colour-3"); await("the pen in red") { colour() == 0xC23B2F }
            await("the palette closed") { node("quick-colour-3") == null && node("pen-colour-other") != null }
            Thread.sleep(700)
            tap("pen-colour-other"); await("the second colour") { colour() == 0x2A4B9B }; Thread.sleep(300)
            tap("pen-colour"); await("the palette for it") { node("quick-colour-4") != null }; Thread.sleep(400)
            tap("quick-colour-4"); await("the second colour changed") { colour() == 0x2F7A68 }
            await("the palette closed again") { node("quick-colour-4") == null && node("pen-colour-other") != null }; Thread.sleep(700)
            tap("pen-colour-other"); await("the first colour as it was left") { colour() == 0xC23B2F }; Thread.sleep(300)
            tap("pen-colour"); await("the palette") { node("pen-colour-wheel") != null }; Thread.sleep(400)
            tap("pen-colour-wheel")
            // The picker's own window has the words of its button.
            fun shows(node: android.view.accessibility.AccessibilityNodeInfo?, words: String): Boolean =
                node != null && (node.text?.toString() == words || (0 until node.childCount).any { shows(node.getChild(it), words) })
            await("the picker") { node("pen-colour-wheel") == null && shows(instrumentation.uiAutomation.rootInActiveWindow, context.getString(R.string.brush_use_color)) }
        }
    }

    @Test fun theWidthButtonChangesThePenAndOpensAllItsSettings() {
        val pens = threePens()
        notebook("Single Page", listOf(NotebookPage())) {
            fun width() = BrushPresetStore(editor).load().presets.first { it.presetId == pens[0] }.width
            tap("pen-width"); await("the widths") { node("quick-width-3") != null }; Thread.sleep(400)
            val before = width()
            tap("quick-width-3"); await("a wider pen") { width() > before }
            tap("pen-all-settings"); await("all the settings") { node("quick-width-3") == null && node("pen-more") != null }
            back(); await("the panel closed") { node("pen-more") == null }
        }
    }

    @Test fun beautifyWaitsWhileTheLaserIsOn() {
        editor.edit().putBoolean("sideTools", true).putBoolean("railFolded", false).putBoolean("liveBeautify", true).commit()
        notebook("Single Page", listOf(NotebookPage())) {
            fun on(tag: String) = node(tag)?.run { isSelected || isChecked } == true
            // The language may not be on this device: its window then turns Beautify off, and there is nothing to test.
            org.junit.Assume.assumeTrue(node("on-beautify") != null)
            openTool("rail-laser"); await("the laser's menu") { node("on-beautify") == null }; Thread.sleep(700); back()
            await("the laser alone") { on("on-laser") && node("on-beautify") == null && !on("rail-beautify") }
            openTool("rail-beautify"); await("Beautify alone") { on("on-beautify") && node("on-laser") == null }
            assertEquals(true, editor.getBoolean("liveBeautify", false))
        }
    }

    @Test fun removingAPenKeepsTheOneInUseAndTheLastPenStays() {
        val pens = threePens(); val state = BrushPresetsState(BrushPresetStore(editor))
        state.selected = state.presets[0]
        state.remove(pens[1]); assertEquals(pens[0], state.selected.presetId)
        state.remove(pens[0]); assertEquals(pens[2], state.selected.presetId)
        assertEquals(false, state.remove(pens[2])); assertEquals(listOf(pens[2]), state.presets.map { it.presetId })
    }
}
