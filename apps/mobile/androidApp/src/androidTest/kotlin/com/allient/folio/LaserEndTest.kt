package com.allient.folio

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The laser is put away when a tool that adds or selects something is chosen, and by nothing else. */
class LaserEndTest {
    private fun laser() = LaserState(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("laser-end-test", Context.MODE_PRIVATE))

    @Test fun toolsThatAddOrSelectSomethingPutTheLaserAway() {
        // Rail names and panel names, in any case.
        for (tool in listOf("Lasso", "Shapes", "Fill", "Text", "text", "Table", "Stickers", "Sticky", "Insert", "insert")) {
            val laser = laser().apply { on = true; menu = true }
            laser.endFor(tool)
            assertFalse("$tool leaves the laser on", laser.on)
            assertFalse("$tool leaves its menu open", laser.menu)
        }
    }

    @Test fun panelsThatAddNothingLeaveTheLaserOn() {
        for (tool in listOf("Layers", "Pressure", "Gestures", "Zoom", "Pages", "Page layout", "templates", "share & export", "Ruler")) {
            val laser = laser().apply { on = true }
            laser.endFor(tool)
            assertTrue("$tool put the laser away", laser.on)
        }
    }

    @Test fun endAlwaysPutsItAway() {
        val laser = laser().apply { on = true; menu = true }
        laser.end()
        assertFalse(laser.on); assertFalse(laser.menu)
    }
}
