package com.allient.folio

import android.content.SharedPreferences
import android.view.InputDevice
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

/**
 * What a pen button sent as a key does (Bluetooth pens: with the pen away, hovering or touching). The tool actions run as
 * the matching click ([click]); passive pens send no keys.
 */
internal enum class PenAwayAction(val key: String, val click: PenClickAction? = null) {
    None("none"), NextPage("next-page"), PreviousPage("previous-page"),
    Undo("undo", PenClickAction.Undo), Redo("redo", PenClickAction.Redo), SwitchEraser("switch-eraser", PenClickAction.SwitchEraser),
    PreviousTool("previous-tool", PenClickAction.PreviousTool), Lasso("lasso", PenClickAction.Lasso), PenPicker("pen-picker", PenClickAction.PenPicker);

    companion object { fun of(key: String?, default: PenAwayAction) = entries.firstOrNull { it.key == key } ?: default }
}

/** Pen button choices, shared by notebooks and the PDF reader and stored in the `editor` preferences. */
internal data class PenButtonSettings(
    val primaryClick: PenClickAction = PenClickAction.SwitchEraser,
    val secondaryClick: PenClickAction = PenClickAction.None,
    val hold: PenHoldAction = PenHoldAction.Erase,
    val awayPrimary: PenAwayAction = PenAwayAction.NextPage,
    val awaySecondary: PenAwayAction = PenAwayAction.PreviousPage,
    val awayLong: PenAwayAction = PenAwayAction.None,
) {
    fun awayAction(key: PenKey): PenAwayAction = when (key) {
        PenKey.Primary -> awayPrimary
        PenKey.Secondary -> awaySecondary
        PenKey.LongPress -> awayLong
        PenKey.NextPage -> PenAwayAction.NextPage
        PenKey.PreviousPage -> PenAwayAction.PreviousPage
    }

    fun save(preferences: SharedPreferences) {
        preferences.edit().putString(PRIMARY, primaryClick.key).putString(SECONDARY, secondaryClick.key).putString(HOLD, hold.key)
            .putString(AWAY_PRIMARY, awayPrimary.key).putString(AWAY_SECONDARY, awaySecondary.key).putString(AWAY_LONG, awayLong.key).apply()
    }

    companion object {
        private const val PRIMARY = "penButtonPrimary"
        private const val SECONDARY = "penButtonSecondary"
        private const val HOLD = "penButtonHold"
        private const val AWAY_PRIMARY = "penAwayPrimary"
        private const val AWAY_SECONDARY = "penAwaySecondary"
        private const val AWAY_LONG = "penAwayLong"
        val KEYS = setOf(PRIMARY, SECONDARY, HOLD, AWAY_PRIMARY, AWAY_SECONDARY, AWAY_LONG)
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
                PenAwayAction.of(preferences.getString(AWAY_LONG, null), defaults.awayLong),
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

/** What a key press stands for: a pen button (a long press is the Lenovo pen's third gesture), or a page key from a keyboard. */
internal enum class PenKey { Primary, Secondary, LongPress, NextPage, PreviousPage }

/**
 * Pens reach apps in two ways: Android 14+ sends `KEYCODE_STYLUS_BUTTON_*`; many Bluetooth pens (Redmi Smart Pen, page-turn
 * remotes, S Pen remote) act as a separate input device that sends Page Down and Page Up. Those two are the primary and
 * secondary button when the device is not a full keyboard; from a real keyboard they stay plain page keys. Null for any other key.
 */
internal fun penKey(event: KeyEvent): PenKey? = when (event.keyCode) {
    KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> PenKey.Primary
    KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> PenKey.Secondary
    KeyEvent.KEYCODE_PAGE_DOWN -> if (isPenDevice(event)) PenKey.Primary else PenKey.NextPage
    KeyEvent.KEYCODE_PAGE_UP -> if (isPenDevice(event)) PenKey.Secondary else PenKey.PreviousPage
    // The Lenovo Tab Pen Plus has one button and sends a vendor key per gesture: 600 single click, 601 double click, 603 long press.
    LENOVO_PEN_CLICK -> if (isPenDevice(event)) PenKey.Primary else null
    LENOVO_PEN_DOUBLE_CLICK -> if (isPenDevice(event)) PenKey.Secondary else null
    LENOVO_PEN_LONG_PRESS -> if (isPenDevice(event)) PenKey.LongPress else null
    else -> null
}

private const val LENOVO_PEN_CLICK = 600
private const val LENOVO_PEN_DOUBLE_CLICK = 601
private const val LENOVO_PEN_LONG_PRESS = 603

/** Those vendor keys arrive as a key-up only, so they act on release; every other pen key acts on press. */
internal fun KeyEvent.isVendorPenKey() = keyCode == LENOVO_PEN_CLICK || keyCode == LENOVO_PEN_DOUBLE_CLICK || keyCode == LENOVO_PEN_LONG_PRESS

private fun isPenDevice(event: KeyEvent): Boolean {
    if (event.isFromSource(InputDevice.SOURCE_STYLUS) || event.isFromSource(InputDevice.SOURCE_BLUETOOTH_STYLUS)) return true
    val device = event.device ?: return false
    val name = device.name.orEmpty().lowercase()
    return device.supportsSource(InputDevice.SOURCE_STYLUS) || "pen" in name || "stylus" in name ||
        (!device.isVirtual && device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC)
}

/** Receives pen buttons sent as keys for the open notebook (MainActivity forwards them); null when no notebook is open. */
internal object PenAwayKeys {
    var handler: ((PenKey) -> Boolean)? = null
}

/** The press ([KeyEvent.getDownTime]) of the last pen key whose key-down arrived. */
private var penKeyPress = -1L

/**
 * For an activity's dispatchKeyEvent: sends pen buttons and page keys to [handler] (once per press) and reports them as used.
 * Page Up and Page Down are navigation keys: when one makes Android leave touch mode (right after a tap), its key-down is
 * swallowed and only the key-up arrives, so a key-up without its key-down acts too.
 */
internal fun handlePenAwayKey(event: KeyEvent, handler: ((PenKey) -> Boolean)?): Boolean {
    val key = penKey(event) ?: return false
    if (handler == null) return false
    val fires = when {
        event.isVendorPenKey() -> event.action == KeyEvent.ACTION_UP
        event.action == KeyEvent.ACTION_DOWN -> { penKeyPress = event.downTime; event.repeatCount == 0 }
        else -> event.action == KeyEvent.ACTION_UP && !event.isCanceled && event.downTime != penKeyPress
    }
    if (fires) handler(key)
    return true
}
