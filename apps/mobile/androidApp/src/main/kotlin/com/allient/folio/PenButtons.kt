package com.allient.folio

import android.content.SharedPreferences
import android.view.KeyEvent
import android.view.MotionEvent

/** What a pen button does while the pen touches or hovers over the page. */
internal enum class PenButtonAction(val key: String) {
    None("none"),
    /** While held, the pen erases; let go and it writes again. */
    HoldToErase("hold-erase"),
    /** Each press switches between the pen and the eraser. */
    SwitchEraser("switch-eraser"),
    /** Each press goes back to the pen used before the current one. */
    PreviousPen("previous-pen"),
    Undo("undo");

    companion object { fun of(key: String?, default: PenButtonAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** What a pen button does with the pen away from the screen (Bluetooth pens; passive pens send nothing there). */
internal enum class PenAwayAction(val key: String) {
    None("none"), NextPage("next-page"), PreviousPage("previous-page"), Undo("undo");

    companion object { fun of(key: String?, default: PenAwayAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** Pen button choices, shared by notebooks and the PDF reader and stored in the `editor` preferences. */
internal data class PenButtonSettings(
    val primary: PenButtonAction = PenButtonAction.HoldToErase,
    val secondary: PenButtonAction = PenButtonAction.SwitchEraser,
    val awayPrimary: PenAwayAction = PenAwayAction.NextPage,
    val awaySecondary: PenAwayAction = PenAwayAction.PreviousPage,
) {
    /** The action of the button held in [buttonState] (the primary wins when both are). */
    fun actionFor(buttonState: Int): PenButtonAction = when {
        buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0 -> primary
        buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0 -> secondary
        else -> PenButtonAction.None
    }

    /** Buttons newly pressed between two button states, as their actions (a press fires once, not while held). */
    fun pressed(before: Int, now: Int): List<PenButtonAction> = buildList {
        val down = now and before.inv()
        if (down and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) add(primary)
        if (down and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) add(secondary)
    }

    /** Pen-away keys (Android 14+ sends pen buttons as keys) and page keys; null when the key isn't one of them. */
    fun awayAction(keyCode: Int): PenAwayAction? = when (keyCode) {
        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> awayPrimary
        KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> awaySecondary
        KeyEvent.KEYCODE_PAGE_DOWN -> PenAwayAction.NextPage
        KeyEvent.KEYCODE_PAGE_UP -> PenAwayAction.PreviousPage
        else -> null
    }

    fun save(preferences: SharedPreferences) {
        preferences.edit().putString(PRIMARY, primary.key).putString(SECONDARY, secondary.key)
            .putString(AWAY_PRIMARY, awayPrimary.key).putString(AWAY_SECONDARY, awaySecondary.key).apply()
    }

    companion object {
        private const val PRIMARY = "penButtonPrimary"
        private const val SECONDARY = "penButtonSecondary"
        private const val AWAY_PRIMARY = "penAwayPrimary"
        private const val AWAY_SECONDARY = "penAwaySecondary"
        val KEYS = setOf(PRIMARY, SECONDARY, AWAY_PRIMARY, AWAY_SECONDARY)

        fun read(preferences: SharedPreferences): PenButtonSettings {
            val defaults = PenButtonSettings()
            return PenButtonSettings(
                PenButtonAction.of(preferences.getString(PRIMARY, null), defaults.primary),
                PenButtonAction.of(preferences.getString(SECONDARY, null), defaults.secondary),
                PenAwayAction.of(preferences.getString(AWAY_PRIMARY, null), defaults.awayPrimary),
                PenAwayAction.of(preferences.getString(AWAY_SECONDARY, null), defaults.awaySecondary),
            )
        }
    }
}
