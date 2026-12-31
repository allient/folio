package com.allient.folio.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeTabTest {
    @Test fun searchIsAPageAndFavoritesATab() =
        assertEquals(listOf("home", "favorites", "today", "backups", "preferences"), HomeTab.shown(study = true, backups = true).map { it.id })

    @Test fun aHostWithoutABackupPageHasNoTabForIt() =
        assertEquals(listOf("home", "favorites", "preferences"), HomeTab.shown(study = false, backups = false).map { it.id })

    @Test fun theCalendarStandsAfterStudy() {
        assertEquals(listOf("home", "favorites", "today", "calendar", "backups", "preferences"), HomeTab.shown(study = true, backups = true, calendar = true).map { it.id })
        assertEquals(HomeTab.Calendar, HomeTab.of("calendar", favorites = true))
    }

    @Test fun aPageLightsTheTabItWasOpenedFrom() {
        for (page in listOf("home", "search", "trash")) {
            assertEquals(HomeTab.Library, HomeTab.of(page, favorites = false), page)
            assertEquals(HomeTab.Favorites, HomeTab.of(page, favorites = true), page)
        }
        assertEquals(HomeTab.Preferences, HomeTab.of("about", favorites = true))
        assertEquals(HomeTab.Backups, HomeTab.of("backups", favorites = true))
        assertEquals(HomeTab.Study, HomeTab.of("today", favorites = true))
    }

    private fun BarOnScroll.drag(moved: Float, left: Float = 0f) = onPostScroll(Offset(0f, moved), Offset(0f, left), NestedScrollSource.UserInput)

    @Test fun theBarLeavesOnTheWayDownAndIsBackOnTheWayUp() {
        val bar = BarOnScroll(away = 24f, back = 12f)
        bar.drag(-20f); assertFalse(bar.hidden, "a tremble")
        bar.drag(-20f); assertTrue(bar.hidden)
        bar.drag(8f); assertTrue(bar.hidden, "a tremble back")
        bar.drag(-5f); bar.drag(8f); assertTrue(bar.hidden, "each turn counts from zero")
        bar.drag(8f); assertFalse(bar.hidden)
    }

    @Test fun aPageThatCannotMoveNeverLosesItsBar() {
        val bar = BarOnScroll(away = 24f, back = 12f)
        bar.drag(0f, left = -500f); assertFalse(bar.hidden, "nothing went under it")
        bar.drag(-100f); assertTrue(bar.hidden)
        bar.drag(0f, left = 30f); assertFalse(bar.hidden, "pulled down at the top")
    }

    @Test fun rowsThatScrollSidewaysLeaveTheBarAlone() {
        val bar = BarOnScroll(away = 24f, back = 12f)
        bar.onPostScroll(Offset(-300f, 0f), Offset.Zero, NestedScrollSource.UserInput); assertFalse(bar.hidden)
    }
}
