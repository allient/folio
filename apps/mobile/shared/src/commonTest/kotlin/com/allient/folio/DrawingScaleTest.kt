package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals

class DrawingScaleTest {
    @Test fun pageMillimetresFollowTheShortSide() {
        // 1050 px wide page: 5 px per mm, so 100 px is 20 mm.
        assertEquals(20f, DrawingScale.millimetres(100f, 0f, 1050f, 1680f, 1), .001f)
        assertEquals(400f, DrawingScale.millimetres(60f, 80f, 1050f, 1680f, 20), .01f)
        // A wide page measures by its height.
        assertEquals(20f, DrawingScale.millimetres(100f, 0f, 1680f, 1050f, 1), .001f)
    }

    @Test fun labels() {
        assertEquals("450 mm", DrawingScale.label(450.2f))
        assertEquals("1 m", DrawingScale.label(999.6f))
        assertEquals("3.45 m", DrawingScale.label(3449f))
        assertEquals("3.5 m", DrawingScale.label(3500f))
        assertEquals("12 m", DrawingScale.label(12_000f))
        assertEquals("2,05 m", DrawingScale.label(2050f, ','))
        assertEquals("1:100", DrawingScale.name(100))
    }
}
