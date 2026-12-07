package com.allient.folio

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PagesToolTest {
    private val everyOther = setOf("Template", "Layers", "Shapes", "Lasso", "Fill", "Laser", "Pressure", "Gestures", "Zoom", "Page layout", "Text", "Insert", "Page +", "Share")

    @Test
    fun theSideBarOffersPagesNextToPagePlus() {
        val preferences = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("pages-tool-${System.nanoTime()}", Context.MODE_PRIVATE)
        val order = readRailOrder(preferences)
        assertEquals("Page +", order[order.indexOf("Pages") + 1])
        // A bar saved before the tool existed keeps its order and gets Pages next to Page +.
        saveRailOrder(preferences, order.filter { it != "Pages" })
        val migrated = readRailOrder(preferences)
        assertEquals("Page +", migrated[migrated.indexOf("Pages") + 1])
        assertEquals(order.size, migrated.size)
    }

    @Test
    fun aNewBarShowsPagesAndASavedBarGetsItOnce() {
        assertTrue("Pages" in initialToolbarTools(null, blocksAdded = true, laserAdded = true, pagesAdded = true))
        val saved = everyOther + setOf("Table", "Stickers", "Sticky", "Ruler")
        assertTrue("Pages" in initialToolbarTools(saved, blocksAdded = true, laserAdded = true, pagesAdded = false))
        // Once the user hides it, it stays hidden.
        assertEquals(saved, initialToolbarTools(saved, blocksAdded = true, laserAdded = true, pagesAdded = true))
    }
}
