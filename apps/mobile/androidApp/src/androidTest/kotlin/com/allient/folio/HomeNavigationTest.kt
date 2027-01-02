package com.allient.folio

import android.content.Context
import android.graphics.Rect
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.allient.folio.home.HomeNavigationStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** Preferences opened from the library's menu start at its group; opened from their tab they start at the top. */
    @Test fun theMenuOfTheLibraryOpensItsPreferences() = open(HomeNavigationStyle.TABS) {
        fun top() = bounds(node("pref-navigation")!!).top
        tap("nav-preferences"); await("the preferences") { node("pref-navigation") != null }; Thread.sleep(800); val low = top()
        tap("nav-home"); menu("Preferences"); await("the library's group") { node("pref-navigation") != null }; Thread.sleep(1_200)
        assertTrue("scrolled: $low to ${top()}", top() < low - 100)
        tap("nav-home"); tap("nav-preferences"); await("the preferences") { node("pref-navigation") != null }; Thread.sleep(1_000)
        assertEquals("from the top", low, top())
    }

    private fun menu(vararg names: String) { tap("home-library-menu"); Thread.sleep(600); names.forEach { press(it); Thread.sleep(600) } }

    /** What changes how the library looks is chosen in its own menu too. */
    @Test fun theMenuChangesTheLookOfTheLibrary() {
        store.write(store.read().copy(viewMode = "grid", byKind = false))
        open(HomeNavigationStyle.TABS) {
            menu("View", "List"); await("the list") { store.read().viewMode == "list" }
            menu("Library layout", "By category"); await("the categories") { store.read().byKind }
            menu("Bottom bar", "Liquid glass"); await("the glass") { store.read().glassBar }; assertNotNull(node("nav-calendar"))
            menu("Navigation", "Sidebar with folders"); await("the sidebar") { node("home-toggle-sidebar") != null && node("nav-calendar") == null }
            menu("Navigation", "Tabs"); await("the tabs") { node("nav-calendar") != null }
        }
    }

    /** Mixed is one grid; By category gives each kind a title, and folds it beside others (cards: one row, list: four lines). */
    @Test fun theLibraryIsMixedOrByCategory() {
        val storage = NotebookStorage(context); val seed = "by-kind-${System.nanoTime()}"; val soon = System.currentTimeMillis() + 1_000_000
        storage.save(storage.load() + (0..8).flatMap { n -> listOf(Notebook(id = "$seed-n$n", title = "Note $n", updatedAt = soon - n), Notebook(id = "$seed-c$n", title = "Canvas $n", updatedAt = soon - n, infiniteCanvas = true)) })
        try {
            store.write(store.read().copy(viewMode = "grid", sort = com.allient.folio.home.HomeSort.Edited, byKind = false))
            open(HomeNavigationStyle.TABS) {
                assertNull("mixed has no titles", node("section-notes")); assertNotNull(node("notebook-$seed-c0"))
                tap("nav-preferences"); await("the choice") { node("pref-by-kind") != null }
                repeat(6) { if (bounds(node("pref-by-kind")!!).height() < 40 || bounds(node("pref-by-kind")!!).bottom > bounds(node("nav-home")!!).top) drag(600f to 1100f, 600f to 800f) }
                tap("pref-by-kind"); Thread.sleep(600); press("By category")
                tap("nav-home"); await("the titles") { node("section-notes") != null }
                assertEquals(true, store.read().byKind)
                assertNotNull("one row", node("section-row-notes")); assertNull("out of the row", node("notebook-$seed-n8"))
                tap("fold-notes"); await("all notes") { node("notebook-$seed-n8") != null }; assertNull(node("section-row-notes"))
                tap("fold-notes"); await("one row again") { node("section-row-notes") != null }
                tap("segment-canvas"); await("one kind is whole") { node("notebook-$seed-c8") != null && node("section-row-canvas") == null }
            }
            store.write(store.read().copy(viewMode = "list"))
            open(HomeNavigationStyle.TABS) {
                await("the titles") { node("section-notes") != null }; assertNotNull(node("notebook-$seed-n3")); assertNull("four lines", node("notebook-$seed-n4"))
                tap("fold-notes"); await("all lines") { node("notebook-$seed-n4") != null }
            }
        } finally { storage.save(storage.load().filterNot { it.id.startsWith(seed) }) }
    }
}
