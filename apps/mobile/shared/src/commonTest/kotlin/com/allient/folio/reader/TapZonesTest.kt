package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TapZonesTest {
    @Test fun folioTurnsAtTheSidesAndShowsTheBarsInTheMiddle() {
        val zones = TapZones()
        assertEquals(TapAction.Next, zones.at(.9f, .1f)); assertEquals(TapAction.Previous, zones.at(.1f, .9f))
        assertEquals(TapAction.Menu, zones.at(.5f, .5f)); assertEquals(TapAction.Menu, zones.at(.28f, .72f))
        assertEquals(TapAction.Nothing, zones.at(.5f, .1f)); assertEquals(TapAction.Nothing, zones.at(.75f, .5f)); assertEquals(TapAction.Nothing, zones.at(.2f, .5f))
        assertEquals(TapAction.Previous, zones.at(.9f, .5f, fromRight = true)); assertEquals(TapAction.Next, zones.at(.1f, .5f, fromRight = true))
    }

    @Test fun presetsFollowTheBook() {
        assertEquals(TapAction.Next, TapZones.Forward.at(.05f, .5f)); assertEquals(TapAction.Next, TapZones.Forward.at(.95f, .5f)); assertEquals(TapAction.Menu, TapZones.Forward.at(.5f, .05f))
        assertEquals(TapAction.Previous, TapZones.Corner.at(.95f, .1f)); assertEquals(TapAction.Next, TapZones.Corner.at(.05f, .9f))
        assertEquals(TapAction.Next, TapZones.Corner.at(.95f, .5f)); assertEquals(TapAction.Previous, TapZones.Corner.at(.95f, .5f, fromRight = true))
    }

    @Test fun ownZonesStayWhereTheyWerePut() {
        val own = TapZones.Thirds.changed(0)
        assertEquals(TapAction.Menu, own.at(0f, 0f)); assertEquals(TapAction.Menu, own.at(0f, 0f, fromRight = true))
        assertEquals(TapAction.Next, own.at(1f, 1f, fromRight = true))
        assertEquals(own, TapZones.of(own.stored()))
    }

    @Test fun thereIsAlwaysAWayToTheBars() {
        var zones = TapZones.Thirds
        repeat(40) { zones = zones.changed(it % 9); assertTrue(TapAction.Menu in zones.squares) }
        assertTrue(TapZones.of("NNNNNNNNN").standard); assertTrue(TapZones.of("PMN").standard); assertTrue(TapZones.of("PMNPMNPMX").standard); assertTrue(TapZones.of(null).standard)
        assertEquals("", TapZones().stored())
    }
}
