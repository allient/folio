package com.allient.folio

import android.content.Context
import android.graphics.Rect
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.allient.folio.home.HomeNavigationStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The ways to move through the library: Material's bar, the bar of glass and the sidebar (issue #61). */
@RunWith(AndroidJUnit4::class)
class HomeNavigationTest : WebPanelScreen() {
    private val home = context.getSharedPreferences("home-preferences", Context.MODE_PRIVATE)
    private val before = home.all.toMap()
    private val store get() = HomePreferencesStore(context)

    @Before fun asked() { home.edit().putString("profession", "student").commit() }
    @After fun putBack() { restore(home, before) }

    private fun open(navigation: String, glass: Boolean = false, block: () -> Unit) {
        store.write(store.read().copy(navigation = navigation, glassBar = glass)); Thread.sleep(300)
        ActivityScenario.launch(MainActivity::class.java).use { screen = it; await("the library") { node("home-search") != null || node("nav-calendar") != null || node("home-toggle-sidebar") != null }; Thread.sleep(800); block() }
    }

    @Test fun theSwitchOfOlderVersionsIsKept() {
        home.edit().remove("navigation").putBoolean("side_tabs", true).commit()
        assertEquals(HomeNavigationStyle.SIDE, store.read().navigation)
        home.edit().putBoolean("side_tabs", false).commit(); assertEquals(HomeNavigationStyle.TABS, store.read().navigation)
        home.edit().putString("navigation", "unknown").commit(); assertEquals(HomeNavigationStyle.TABS, store.read().navigation)
    }

    @Test fun theCalendarKeepsItsBar() = listOf(false, true).forEach { glass ->
        open(HomeNavigationStyle.TABS, glass) {
            tap("nav-calendar"); tap("segment-week"); Thread.sleep(1_000)
            val bar: Rect = bounds(node("nav-calendar")!!); val x = bar.exactCenterX()
            repeat(2) { drag(x to bar.top * .8f, x to bar.top * .4f) }; Thread.sleep(800)
            assertEquals("glass: $glass", bar, bounds(node("nav-calendar")!!))
            tap("nav-preferences"); await("the preferences") { node("pref-navigation") != null }
        }
    }

    @Test fun theSidebarGoesToThePagesAndComesBack() = open(HomeNavigationStyle.SIDEBAR) {
        await("the library") { node("home-toggle-sidebar") != null }
        assertNull("no bar at the bottom", node("nav-calendar"))
        tap("home-toggle-sidebar"); tap("sidebar-calendar"); await("the calendar") { node("segment-week") != null && node("home-sidebar") == null }
        tap("home-toggle-sidebar"); await("the sidebar") { node("home-sidebar") != null }
        tap("sidebar-preferences"); await("the preferences") { node("pref-navigation") != null }
        assertNull("the bar's look is of no use here", node("pref-bar"))
    }
}
