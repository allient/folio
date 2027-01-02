package com.allient.folio

import android.content.Context
import com.allient.folio.home.AccentPresets
import com.allient.folio.home.CornerStyles
import com.allient.folio.home.HomeNavigationStyle
import com.allient.folio.home.HomePreferences
import com.allient.folio.home.HomeSort
import com.allient.folio.home.RecentSearches
import com.allient.folio.home.ThemeModes
import com.allient.folio.home.WhatsNew

/** App-private preferences `home-preferences`. Unknown stored values fall back to the defaults. */
internal class HomePreferencesStore(private val context: Context) {
    private val preferences = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun read(): HomePreferences {
        val defaults = HomePreferences()
        return HomePreferences(
            accent = preferences.getString(ACCENT, null)?.takeIf { id -> AccentPresets.any { it.id == id } } ?: defaults.accent,
            corners = preferences.getString(CORNERS, null)?.takeIf { id -> CornerStyles.any { it.first == id } } ?: defaults.corners,
            viewMode = preferences.getString(VIEW, null)?.takeIf { it in setOf("grid", "list") } ?: defaults.viewMode,
            sort = preferences.getString(SORT, null)?.takeIf { id -> HomeSort.all.any { it.first == id } } ?: defaults.sort,
            startFullscreen = preferences.getBoolean(FULLSCREEN, defaults.startFullscreen),
            searchHandwriting = preferences.getBoolean(INK_SEARCH, defaults.searchHandwriting),
            trashRetentionDays = preferences.getInt(RETENTION, defaults.trashRetentionDays).takeIf { it in setOf(0, 7, 30) } ?: defaults.trashRetentionDays,
            // The language lives with the platform (AppLocales), so Android 13's per-app setting and this one stay the same.
            language = AppLocales.choice(context),
            profession = Professions.stored(preferences.getString(PROFESSION, null)),
            theme = preferences.getString(THEME, null)?.takeIf { it in ThemeModes } ?: defaults.theme,
            darkBackground = DarkBackground.known(preferences.getString(DARK_BACKGROUND, null)),
            ownColours = InkColours.decode(preferences.getString(OWN_COLOURS, null).orEmpty()),
            recentSearches = RecentSearches.decode(preferences.getString(SEARCHES, null).orEmpty()),
            appLock = AppLock.enabled(context),
            // Up to 1.1.0 there was only a switch for the tabs at the side.
            navigation = preferences.getString(NAVIGATION, null)?.takeIf { it in HomeNavigationStyle.all } ?: if (preferences.getBoolean(SIDE_TABS, false)) HomeNavigationStyle.SIDE else defaults.navigation,
            glassBar = preferences.getBoolean(GLASS_BAR, defaults.glassBar), byKind = preferences.getBoolean(BY_KIND, defaults.byKind),
        )
    }

    fun write(value: HomePreferences) {
        preferences.edit().putString(ACCENT, value.accent).putString(CORNERS, value.corners).putString(VIEW, value.viewMode)
            .putString(SORT, value.sort).putBoolean(FULLSCREEN, value.startFullscreen).putString(NAVIGATION, value.navigation).putBoolean(GLASS_BAR, value.glassBar).putBoolean(BY_KIND, value.byKind).putBoolean(INK_SEARCH, value.searchHandwriting).putInt(RETENTION, value.trashRetentionDays)
            .putString(PROFESSION, value.profession).putString(THEME, value.theme).putString(DARK_BACKGROUND, value.darkBackground).putString(OWN_COLOURS, InkColours.encode(value.ownColours))
            .putString(SEARCHES, RecentSearches.encode(value.recentSearches)).apply()
    }

    /**
     * Whether this start shows What's new ([WhatsNew.due]). A Dev build has never told anything and is updated all day, so it
     * only does when the number was set by hand; what is new is always in About.
     */
    fun whatsNewDue(): Boolean {
        val seen = if (preferences.contains(WHATS_NEW)) preferences.getInt(WHATS_NEW, 0) else null
        val updated = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0 && runCatching { context.packageManager.getPackageInfo(context.packageName, 0).run { lastUpdateTime > firstInstallTime } }.getOrDefault(false)
        val due = WhatsNew.due(seen, updated)
        // On a fresh install everything is new: only a later version has something to tell.
        if (!due && seen == null) whatsNewSeen()
        return due
    }

    fun whatsNewSeen() = preferences.edit().putInt(WHATS_NEW, WhatsNew.RELEASE).apply()

    companion object {
        const val NAME = "home-preferences"
        const val ACCENT = "accent"
        const val CORNERS = "corners"
        const val VIEW = "view_mode"
        const val SORT = "sort"
        private const val SIDE_TABS = "side_tabs"
        const val NAVIGATION = "navigation"
        const val GLASS_BAR = "glass_bar"
        const val BY_KIND = "library_by_kind"
        const val FULLSCREEN = "start_fullscreen"
        private const val INK_SEARCH = "search-handwriting"
        const val RETENTION = "trash_retention_days"
        const val PROFESSION = "profession"
        const val THEME = "theme"
        private const val DARK_BACKGROUND = "dark_background"
        const val WHATS_NEW = "whats_new_seen"
        private const val OWN_COLOURS = "own_colours"
        private const val SEARCHES = "recent_searches"

        /** What the person uses Folio for, for the editor's stamps and symbols. */
        fun profession(context: Context): String =
            Professions.stored(context.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(PROFESSION, null))
    }
}
