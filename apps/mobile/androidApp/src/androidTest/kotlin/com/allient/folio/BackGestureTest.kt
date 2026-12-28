package com.allient.folio

import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test

/**
 * Android can go on telling a menu or dialog about a Back gesture after it closed. navigationevent before 1.2.0 threw then
 * ("This input is not added to any dispatcher"), which closed the app.
 */
class BackGestureTest {
    @Test fun whatArrivesAfterAMenuClosedIsIgnored() = InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val dispatcher = NavigationEventDispatcher(); val menu = DirectNavigationEventInput()
        dispatcher.addInput(menu); menu.backStarted(NavigationEvent()); dispatcher.removeInput(menu)
        menu.backProgressed(NavigationEvent()); menu.backCancelled(); menu.backStarted(NavigationEvent()); menu.backCompleted()
    }
}
