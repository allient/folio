package com.allient.folio

import android.content.SharedPreferences
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.doOnLayout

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
        if (settings.hold == PenHoldAction.None) return PenHoldAction.None
        val button = event.buttonState and STYLUS_BUTTONS != 0
        if (button) held = true
        // Asked even then: a pen may report one press both ways.
        val key = usePenKeyHold()
        return if (button || key) settings.hold else PenHoldAction.None
    }

    private companion object { const val STYLUS_BUTTONS = MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY }
}

/** What a key press stands for: a pen button (a long press is the Lenovo pen's third gesture), or a page key from a keyboard. */
internal enum class PenKey { Primary, Secondary, LongPress, NextPage, PreviousPage }

/**
 * Pens reach apps in two ways: Android 14+ sends `KEYCODE_STYLUS_BUTTON_*`; many Bluetooth pens (Redmi Smart Pen, page-turn
 * remotes, S Pen remote) act as a separate input device that sends Page Down and Page Up. Those two are the primary and
 * secondary button when the device is not a full keyboard; from a real keyboard they stay plain page keys. The Xiaomi Focus Pen
 * Pro's squeeze arrives as Button 7, the primary button unless a game controller sent it. Null for any other key.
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
    // Not isPenDevice: what device HyperOS reports for the squeeze is unknown, so only game controllers are ruled out.
    KeyEvent.KEYCODE_BUTTON_7 -> if (isGameController(event)) null else PenKey.Primary
    else -> null
}

private const val LENOVO_PEN_CLICK = 600
private const val LENOVO_PEN_DOUBLE_CLICK = 601
private const val LENOVO_PEN_LONG_PRESS = 603

/** Those vendor keys arrive as a key-up only, so they act on release; every other pen key acts on press. */
internal fun KeyEvent.isVendorPenKey() = keyCode == LENOVO_PEN_CLICK || keyCode == LENOVO_PEN_DOUBLE_CLICK || keyCode == LENOVO_PEN_LONG_PRESS

private fun isGameController(event: KeyEvent) =
    event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)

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

/** The pen button sent as a key that is still down (Xiaomi and Redmi Smart Pens), and the press a stroke has used. */
private var heldPenKey = KeyEvent.KEYCODE_UNKNOWN
private var heldPenKeyAt = 0L
private var strokePenKeyPress = -1L

/** Longest a button counts as held: a release that never reached the app must not leave every later stroke erasing. */
internal const val PEN_KEY_HOLD_MAX_MS = 20_000L
/** The clock held buttons are timed by; tests set it. */
internal var penKeyClock: () -> Long = { android.os.SystemClock.uptimeMillis() }

/** At a pen touch-down: whether a button sent as a key is held, which also keeps that press from counting as a click. */
private fun usePenKeyHold(): Boolean {
    if (heldPenKey == KeyEvent.KEYCODE_UNKNOWN) return false
    if (penKeyClock() - heldPenKeyAt > PEN_KEY_HOLD_MAX_MS) { releasePenKeys(); return false }
    strokePenKeyPress = penKeyPress
    return true
}

/**
 * Whether [event]'s button belongs to a pen, so it can be held to erase. A page-turn remote or any other device that is
 * not a pen keeps acting on press, as it always did; only pen keys act on release.
 */
private fun isHoldablePenKey(event: KeyEvent): Boolean =
    event.keyCode == KeyEvent.KEYCODE_BUTTON_7 || event.keyCode == KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY || event.keyCode == KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY ||
        event.isFromSource(InputDevice.SOURCE_STYLUS) || event.isFromSource(InputDevice.SOURCE_BLUETOOTH_STYLUS) || (event.device?.isPenNamed() == true)

private fun InputDevice.isPenNamed() = name.orEmpty().lowercase().let { "pen" in it || "stylus" in it }

/** A pen's button has arrived as a key since the app started: this pen sends keys, so its presses are worth protecting. */
private var penKeySeen = false

/** This pen sends keys: one has arrived, or a keyboard-like device named as a pen is connected. */
private fun penSendsKeys() = penKeySeen || penKeyDeviceConnected()

private fun penKeyDeviceConnected() = InputDevice.getDeviceIds().any { id ->
    InputDevice.getDevice(id)?.let { !it.isVirtual && it.supportsSource(InputDevice.SOURCE_KEYBOARD) && it.isPenNamed() } == true
}

/** For an activity that stops getting keys: a button whose release it will never see must not stay held. */
internal fun releasePenKeys() { heldPenKey = KeyEvent.KEYCODE_UNKNOWN }

/** Whether [handlePenAwayKey] took the key-down of this press, so it also gets the release. */
internal fun isPenKeyPress(event: KeyEvent) = event.downTime == penKeyPress

private const val PEN_KEY_FOCUS = "folio-pen-key-focus"

/**
 * Call when a pen comes over or onto a page. Android swallows the press of a page key that takes a window out of touch
 * mode (every press after writing) unless a view already has focus, and a swallowed press cannot be held. So a 1 px view
 * takes focus; it is outside Compose, so no list scrolls to show it.
 */
internal fun View.keepPenKeys() {
    // Pens that send no keys (every ordinary pen) never get this: the page is left exactly as it is.
    if (!penSendsKeys()) return
    val content = rootView.findViewById<ViewGroup>(android.R.id.content) ?: return
    // Posted: this is called while the view tree is dispatching the pen's event.
    content.post {
        // A text field being edited keeps its focus: the pen passing over the page must not close the keyboard.
        if (rootView.findFocus()?.let { it.tag != PEN_KEY_FOCUS && it.onCheckIsTextEditor() } == true) return@post
        val target = content.findViewWithTag<View>(PEN_KEY_FOCUS) ?: View(content.context).also {
            it.tag = PEN_KEY_FOCUS
            it.isFocusableInTouchMode = true
            it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (android.os.Build.VERSION.SDK_INT >= 26) it.defaultFocusHighlightEnabled = false
            content.addView(it, ViewGroup.LayoutParams(1, 1))
        }
        if (!target.isFocused) target.doOnLayout { if (rootView.findFocus()?.onCheckIsTextEditor() != true) it.requestFocus() }
    }
}

/**
 * For an activity's dispatchKeyEvent: sends pen buttons and page keys to [handler] (once per press) and reports them as used.
 * A pen button can be held to erase, so it acts on release, and only after a short press that no stroke used.
 * Page Up and Page Down are navigation keys: when one makes Android leave touch mode (right after a tap), its key-down is
 * swallowed and only the key-up arrives, so a key-up without its key-down acts too.
 */
internal fun handlePenAwayKey(event: KeyEvent, handler: ((PenKey) -> Boolean)?): Boolean {
    val key = penKey(event) ?: return false
    if (event.action == KeyEvent.ACTION_UP && event.keyCode == heldPenKey) releasePenKeys()
    if (handler == null) return false
    val holdable = (key == PenKey.Primary || key == PenKey.Secondary) && !event.isVendorPenKey() && isHoldablePenKey(event)
    val released = event.action == KeyEvent.ACTION_UP && !event.isCanceled
    if (event.action == KeyEvent.ACTION_DOWN) {
        penKeyPress = event.downTime
        if (holdable) { heldPenKey = event.keyCode; heldPenKeyAt = penKeyClock(); penKeySeen = true }
    }
    val fires = when {
        event.isVendorPenKey() -> event.action == KeyEvent.ACTION_UP
        holdable -> released && event.downTime != strokePenKeyPress && event.eventTime - event.downTime < PenButtonSettings.CLICK_MS
        event.action == KeyEvent.ACTION_DOWN -> event.repeatCount == 0
        else -> released && event.downTime != penKeyPress
    }
    if (fires) handler(key)
    return true
}
