package com.allient.folio

import com.allient.folio.home.AccentPresets
import com.allient.folio.home.CornerStyles
import com.allient.folio.home.HomePreferences
import com.allient.folio.home.HomeSort
import com.allient.folio.home.RecentSearches
import com.allient.folio.home.ThemeModes
import platform.Foundation.NSUserDefaults

/** The library preferences, under the same keys as Android. Unknown stored values fall back to the defaults. */
internal class IosPreferences(private val store: NSUserDefaults = NSUserDefaults.standardUserDefaults) {
    fun read(): HomePreferences {
        val defaults = HomePreferences()
        fun text(key: String, fallback: String, known: (String) -> Boolean) = store.stringForKey(key)?.takeIf(known) ?: fallback
        return HomePreferences(
            accent = text("accent", defaults.accent) { id -> AccentPresets.any { it.id == id } },
            corners = text("corners", defaults.corners) { id -> CornerStyles.any { it.first == id } },
            viewMode = text("view_mode", defaults.viewMode) { it == "grid" || it == "list" },
            sort = text("sort", defaults.sort) { id -> HomeSort.all.any { it.first == id } },
            trashRetentionDays = if (store.objectForKey("trash_retention_days") == null) defaults.trashRetentionDays
                else store.integerForKey("trash_retention_days").toInt().takeIf { it in setOf(0, 7, 30) } ?: defaults.trashRetentionDays,
            profession = Professions.stored(store.stringForKey("profession")),
            theme = text("theme", defaults.theme) { it in ThemeModes },
            searchHandwriting = store.boolForKey("search_handwriting"),
            foldedFolders = store.stringArrayForKey("folded_folders").orEmpty().filterIsInstance<String>().toSet(),
            ownColours = InkColours.decode(store.stringForKey("own_colours").orEmpty()),
            recentSearches = RecentSearches.decode(store.stringForKey("recent_searches").orEmpty()),
        )
    }

    fun write(value: HomePreferences) {
        store.setObject(value.accent, "accent"); store.setObject(value.corners, "corners"); store.setObject(value.viewMode, "view_mode")
        store.setObject(value.sort, "sort"); store.setInteger(value.trashRetentionDays.toLong(), "trash_retention_days")
        store.setObject(value.profession, "profession"); store.setObject(value.theme, "theme")
        store.setBool(value.searchHandwriting, "search_handwriting"); store.setObject(value.foldedFolders.toList(), "folded_folders")
        store.setObject(InkColours.encode(value.ownColours), "own_colours")
        store.setObject(RecentSearches.encode(value.recentSearches), "recent_searches")
    }
}
