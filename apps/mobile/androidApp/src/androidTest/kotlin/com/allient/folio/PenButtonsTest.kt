package com.allient.folio

import android.content.Context
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

/** Pen button settings and the click/hold detector shared by notebooks and the reader. */
class PenButtonsTest {
    private fun pen(action: Int, buttons: Int, time: Long): MotionEvent = MotionEvent.obtain(0, time, action, 1,
        arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }),
        arrayOf(MotionEvent.PointerCoords().apply { x = 100f; y = 100f; pressure = .5f }), 0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)

    @Test fun settingsAreSavedAndReadBackWithDefaultsForMissingValues() {
        val name = "pen-buttons-${UUID.randomUUID()}"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            assertEquals(PenButtonSettings(), PenButtonSettings.read(preferences))
            val chosen = PenButtonSettings(PenClickAction.Undo, PenClickAction.PenPicker, PenHoldAction.Lasso, PenAwayAction.None, PenAwayAction.Undo)
            chosen.save(preferences)
            Thread.sleep(50)
            assertEquals(chosen, PenButtonSettings.read(preferences))
        } finally { context.deleteSharedPreferences(name) }
    }

    @Test fun shortPressIsAClickLongPressIsNot() {
        val tracker = PenButtonTracker(); val settings = PenButtonSettings(secondaryClick = PenClickAction.Redo)
        assertNull(tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.BUTTON_STYLUS_PRIMARY, 1000), settings))
        assertEquals(PenClickAction.SwitchEraser, tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, 0, 1200), settings))
        tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.BUTTON_STYLUS_SECONDARY, 2000), settings)
        assertEquals(PenClickAction.Redo, tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, 0, 2100), settings))
        tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.BUTTON_STYLUS_PRIMARY, 3000), settings)
        assertNull("A press held past the click time is not a click", tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, 0, 3000 + PenButtonSettings.CLICK_MS + 100), settings))
    }

    @Test fun buttonHeldWhenThePenTouchesIsAHoldNotAClick() {
        val tracker = PenButtonTracker(); val settings = PenButtonSettings()
        tracker.update(pen(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.BUTTON_STYLUS_PRIMARY, 1000), settings)
        val down = pen(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_STYLUS_PRIMARY, 1050)
        assertNull(tracker.update(down, settings))
        assertEquals(PenHoldAction.Erase, tracker.holdAt(down, settings))
        assertNull("Letting go after a hold never also clicks", tracker.update(pen(MotionEvent.ACTION_UP, 0, 1150), settings))
        assertEquals(PenHoldAction.None, tracker.holdAt(pen(MotionEvent.ACTION_DOWN, 0, 2000), settings))
    }

    @Test fun penAwayAndPageKeysMapToTheirActions() {
        val settings = PenButtonSettings(awayPrimary = PenAwayAction.Undo)
        fun action(code: Int) = penKey(KeyEvent(KeyEvent.ACTION_DOWN, code))?.let(settings::awayAction)
        assertEquals(PenAwayAction.Undo, action(KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY))
        assertEquals(PenAwayAction.PreviousPage, action(KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY))
        assertEquals(PenAwayAction.NextPage, action(KeyEvent.KEYCODE_PAGE_DOWN))
        assertEquals(PenAwayAction.PreviousPage, action(KeyEvent.KEYCODE_PAGE_UP))
        assertNull(action(KeyEvent.KEYCODE_A))
    }

    @Test fun pageKeysFromAPenDeviceAreThePensButtonsAndFromAKeyboardStayPageKeys() {
        val settings = PenButtonSettings(awayPrimary = PenAwayAction.SwitchEraser, awaySecondary = PenAwayAction.Redo)
        fun key(code: Int, source: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source)
        fun action(code: Int, source: Int) = penKey(key(code, source))?.let(settings::awayAction)
        val pen = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS
        assertEquals("Page Down from a pen is the primary button", PenAwayAction.SwitchEraser, action(KeyEvent.KEYCODE_PAGE_DOWN, pen))
        assertEquals("Page Up from a pen is the secondary button", PenAwayAction.Redo, action(KeyEvent.KEYCODE_PAGE_UP, pen))
        assertEquals(PenAwayAction.NextPage, action(KeyEvent.KEYCODE_PAGE_DOWN, InputDevice.SOURCE_KEYBOARD))
        assertEquals(PenAwayAction.PreviousPage, action(KeyEvent.KEYCODE_PAGE_UP, InputDevice.SOURCE_KEYBOARD))
    }

    @Test fun lenovoPenGesturesAreItsButtonsAndActOnRelease() {
        val settings = PenButtonSettings(awayPrimary = PenAwayAction.SwitchEraser, awaySecondary = PenAwayAction.Redo, awayLong = PenAwayAction.Undo)
        fun key(code: Int, action: Int, source: Int) = KeyEvent(0L, 0L, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source)
        val pen = InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS
        fun action(code: Int, source: Int = pen) = penKey(key(code, KeyEvent.ACTION_UP, source))?.let(settings::awayAction)
        assertEquals("600 is the single click", PenAwayAction.SwitchEraser, action(600))
        assertEquals("601 is the double click", PenAwayAction.Redo, action(601))
        assertEquals("603 is the long press", PenAwayAction.Undo, action(603))
        assertNull("604 is unknown, so it is left alone", action(604))
        assertNull("The codes mean nothing from a keyboard", action(600, InputDevice.SOURCE_KEYBOARD))
        val seen = mutableListOf<PenKey>()
        val up = key(600, KeyEvent.ACTION_UP, pen)
        val down = key(600, KeyEvent.ACTION_DOWN, pen)
        assertEquals(true, handlePenAwayKey(down) { seen += it; true })
        assertEquals("A vendor key does nothing on press", emptyList<PenKey>(), seen)
        assertEquals(true, handlePenAwayKey(up) { seen += it; true })
        assertEquals("It acts once, on release", listOf(PenKey.Primary), seen)
    }

    @Test fun xiaomiFocusPenProSqueezeIsThePrimaryButtonButAGamepadsButtonIsNot() {
        fun key(source: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_7, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, source)
        assertEquals(PenKey.Primary, penKey(key(InputDevice.SOURCE_KEYBOARD)))
        assertNull(penKey(key(InputDevice.SOURCE_GAMEPAD)))
        assertNull(penKey(key(InputDevice.SOURCE_JOYSTICK)))
    }

    @Test fun aPenKeyHeldAsThePenTouchesErasesAndDoesNotAlsoClick() {
        fun key(action: Int, downTime: Long, eventTime: Long = downTime) = KeyEvent(downTime, eventTime, action, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS)
        val clicks = mutableListOf<PenKey>()
        fun send(event: KeyEvent) = handlePenAwayKey(event) { clicks += it; true }
        val tracker = PenButtonTracker(); val settings = PenButtonSettings()
        val touch = pen(MotionEvent.ACTION_DOWN, 0, 5000)
        releasePenKeys()

        send(key(KeyEvent.ACTION_DOWN, 1000))
        assertEquals(PenHoldAction.Erase, tracker.holdAt(touch, settings))
        assertEquals("Every stroke while it stays down erases", PenHoldAction.Erase, tracker.holdAt(touch, settings))
        send(key(KeyEvent.ACTION_UP, 1000, 1100))
        assertEquals("A press a stroke used is not a click", emptyList<PenKey>(), clicks)
        assertEquals("Let go, the pen writes again", PenHoldAction.None, tracker.holdAt(touch, settings))

        send(key(KeyEvent.ACTION_DOWN, 2000))
        assertEquals("Nothing happens until the button is let go", emptyList<PenKey>(), clicks)
        send(key(KeyEvent.ACTION_UP, 2000, 2100))
        assertEquals(listOf(PenKey.Primary), clicks)

        send(key(KeyEvent.ACTION_DOWN, 3000))
        send(key(KeyEvent.ACTION_UP, 3000, 3000 + PenButtonSettings.CLICK_MS + 100))
        assertEquals("A long press that touched nothing is not a click", listOf(PenKey.Primary), clicks)

        send(key(KeyEvent.ACTION_DOWN, 4000))
        releasePenKeys()
        assertEquals("A paused screen forgets the button", PenHoldAction.None, tracker.holdAt(touch, settings))
    }

    @Test fun longPressSettingIsSavedAndDefaultsToNothing() {
        val preferences = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("pen-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        assertEquals(PenAwayAction.None, PenButtonSettings.read(preferences).awayLong)
        PenButtonSettings(awayLong = PenAwayAction.Lasso).save(preferences)
        assertEquals(PenAwayAction.Lasso, PenButtonSettings.read(preferences).awayLong)
    }

    @Test fun aPenKeyThatNeverCameUpIsLetGoByItselfSoStrokesDoNotKeepErasing() {
        val tracker = PenButtonTracker(); val settings = PenButtonSettings()
        val touch = pen(MotionEvent.ACTION_DOWN, 0, 5000)
        releasePenKeys()
        try {
            penKeyClock = { 1000L }
            handlePenAwayKey(KeyEvent(1000, 1000, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_STYLUS)) { true }
            penKeyClock = { 1500L }
            assertEquals("Still held a moment later", PenHoldAction.Erase, tracker.holdAt(touch, settings))
            penKeyClock = { 1000L + PEN_KEY_HOLD_MAX_MS + 1 }
            assertEquals("Its release never came: ordinary writing", PenHoldAction.None, tracker.holdAt(touch, settings))
        } finally { penKeyClock = { android.os.SystemClock.uptimeMillis() }; releasePenKeys() }
    }

    @Test fun aPenWithoutKeysKeepsItsButtonsExactlyAsBefore() {
        val tracker = PenButtonTracker(); val settings = PenButtonSettings()
        releasePenKeys()
        assertEquals(PenHoldAction.None, tracker.holdAt(pen(MotionEvent.ACTION_DOWN, 0, 1000), settings))
        assertEquals(PenHoldAction.Erase, tracker.holdAt(pen(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_STYLUS_PRIMARY, 2000), settings))
    }
}
