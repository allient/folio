package com.allient.folio

import android.content.SharedPreferences
import android.view.KeyEvent
import android.view.MotionEvent

/** What a short press (click) of a pen button does while the pen touches or hovers over the page. */
internal enum class PenClickAction(val key: String) {
    None("none"),
    /** Switches between the pen and the eraser. */
    SwitchEraser("switch-eraser"),
    /** Goes back to the tool used before the current one (pen, eraser, lasso…). */
    PreviousTool("previous-tool"),
    Lasso("lasso"),
    Undo("undo"),
    Redo("redo"),
    /** Opens the pen settings (pen case). */
    PenPicker("pen-picker");

    companion object { fun of(key: String?, default: PenClickAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** What holding a pen button does while the pen writes: the stroke becomes another tool until the button is let go. */
internal enum class PenHoldAction(val key: String) {
    None("none"), Erase("erase"), Lasso("lasso");

    companion object { fun of(key: String?, default: PenHoldAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** What a pen button does with the pen away from the screen (Bluetooth pens; passive pens send nothing there). */
internal enum class PenAwayAction(val key: String) {
    None("none"), NextPage("next-page"), PreviousPage("previous-page"), Undo("undo");

    companion object { fun of(key: String?, default: PenAwayAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** Pen button choices, shared by notebooks and the PDF reader and stored in the `editor` preferences. */
internal data class PenButtonSettings(
    val primaryClick: PenClickAction = PenClickAction.SwitchEraser,
    val secondaryClick: PenClickAction = PenClickAction.None,
    val hold: PenHoldAction = PenHoldAction.Erase,
    val awayPrimary: PenAwayAction = PenAwayAction.NextPage,
    val awaySecondary: PenAwayAction = PenAwayAction.PreviousPage,
) {
    /** Pen-away keys (Android 14+ sends pen buttons as keys) and page keys; null when the key isn't one of them. */
    fun awayAction(keyCode: Int): PenAwayAction? = when (keyCode) {
        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> awayPrimary
        KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> awaySecondary
        KeyEvent.KEYCODE_PAGE_DOWN -> PenAwayAction.NextPage
        KeyEvent.KEYCODE_PAGE_UP -> PenAwayAction.PreviousPage
        else -> null
    }

    fun save(preferences: SharedPreferences) {
        preferences.edit().putString(PRIMARY, primaryClick.key).putString(SECONDARY, secondaryClick.key).putString(HOLD, hold.key)
            .putString(AWAY_PRIMARY, awayPrimary.key).putString(AWAY_SECONDARY, awaySecondary.key).apply()
    }

    companion object {
        private const val PRIMARY = "penButtonPrimary"
        private const val SECONDARY = "penButtonSecondary"
        private const val HOLD = "penButtonHold"
        private const val AWAY_PRIMARY = "penAwayPrimary"
        private const val AWAY_SECONDARY = "penAwaySecondary"
        val KEYS = setOf(PRIMARY, SECONDARY, HOLD, AWAY_PRIMARY, AWAY_SECONDARY)
        /** A press shorter than this, with the pen never touching the page meanwhile, is a click. */
        const val CLICK_MS = 400L

        fun read(preferences: SharedPreferences): PenButtonSettings {
            val defaults = PenButtonSettings()
            return PenButtonSettings(
                PenClickAction.of(preferences.getString(PRIMARY, null), defaults.primaryClick),
                PenClickAction.of(preferences.getString(SECONDARY, null), defaults.secondaryClick),
                PenHoldAction.of(preferences.getString(HOLD, null), defaults.hold),
                PenAwayAction.of(preferences.getString(AWAY_PRIMARY, null), defaults.awayPrimary),
                PenAwayAction.of(preferences.getString(AWAY_SECONDARY, null), defaults.awaySecondary),
            )
        }
    }
}

/**
 * Tells a click from a hold, for one view. Feed it every pen event (touch and hover): a button pressed and let go within
 * [PenButtonSettings.CLICK_MS] without the pen touching the page meanwhile is a click; a button held when the pen touches
 * down is a hold for that stroke ([holdAt]).
 */
internal class PenButtonTracker {
    private var buttons = 0
    private var pressedAt = 0L
    private var held = false

    /** The click to run for [event], if it ends one. */
    fun update(event: MotionEvent, settings: PenButtonSettings): PenClickAction? {
        val now = event.buttonState and STYLUS_BUTTONS
        val pressed = now and buttons.inv()
        val released = buttons and now.inv()
        var click: PenClickAction? = null
        if (pressed != 0 && buttons == 0) { pressedAt = event.eventTime; held = false }
        if (released != 0 && now == 0 && !held && event.eventTime - pressedAt < PenButtonSettings.CLICK_MS) {
            click = (if (released and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) settings.primaryClick else settings.secondaryClick)
                .takeIf { it != PenClickAction.None }
        }
        buttons = now
        return click
    }

    /** At a pen touch-down: the hold action when a button is held, which also keeps that press from counting as a click. */
    fun holdAt(event: MotionEvent, settings: PenButtonSettings): PenHoldAction {
        if (event.buttonState and STYLUS_BUTTONS == 0 || settings.hold == PenHoldAction.None) return PenHoldAction.None
        held = true
        return settings.hold
    }

    private companion object { const val STYLUS_BUTTONS = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY }
}

/** Receives pen-away and page keys for the open notebook (MainActivity forwards them); null when no notebook is open. */
internal object PenAwayKeys {
    var handler: ((keyCode: Int) -> Boolean)? = null
}

/** For an activity's dispatchKeyEvent: sends pen-away and page keys to [handler] (once per press) and reports them as used. */
internal fun handlePenAwayKey(event: KeyEvent, handler: ((keyCode: Int) -> Boolean)?): Boolean {
    if (handler == null || PenButtonSettings().awayAction(event.keyCode) == null) return false
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) handler(event.keyCode)
    return true
}
