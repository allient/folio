package com.allient.folio

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The light theme must stay exactly the brand kit's colours; the dark one must be a real dark palette. */
class FolioColorsTest {
    @AfterTest fun back() { FolioColors.dark = false }

    @Test
    fun lightKeepsTheBrandColours() {
        FolioColors.dark = false
        assertEquals(Color(0xFF1E2B28), FolioColors.Ink)
        assertEquals(Color(0xFFECEEEF), FolioColors.Background)
        assertEquals(Color(0xFFECEEEF), FolioColors.Sidebar)
        assertEquals(Color.White, FolioColors.Surface)
        assertEquals(Color(0xFF2F7A68), FolioColors.Sage)
    }

    @Test
    fun darkSurfacesAreDarkAndTextIsLight() {
        FolioColors.dark = true
        for (surface in listOf(FolioColors.Background, FolioColors.Sidebar, FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.Tile, FolioColors.Desk, FolioColors.Well))
            assertTrue(luminance(surface) < .12f, "dark surface too bright: $surface")
        for (text in listOf(FolioColors.Ink, FolioColors.Muted, FolioColors.ChromeMuted))
            assertTrue(luminance(text) > .35f, "dark text too dim: $text")
        assertEquals(Color(0xFF232629), FolioColors.Surface, "cards are a step above the charcoal desk")
    }

    @Test
    fun textKeepsContrastOnItsSurfaceInBothThemes() {
        for (dark in listOf(false, true)) {
            FolioColors.dark = dark
            assertTrue(contrast(FolioColors.Ink, FolioColors.Background) >= 7f, "ink on background, dark=$dark")
            assertTrue(contrast(FolioColors.Ink, FolioColors.Surface) >= 7f, "ink on surface, dark=$dark")
            assertTrue(contrast(FolioColors.Muted, FolioColors.Surface) >= 4.5f, "muted on surface, dark=$dark")
            assertTrue(contrast(FolioColors.Ink, FolioColors.Well) >= 7f, "ink on a chosen row, dark=$dark")
            assertTrue(contrast(FolioColors.ChromeMuted, FolioColors.Background) >= 4.5f, "chrome muted on background, dark=$dark")
            assertTrue(contrast(FolioColors.OnMarker, FolioColors.Marker) >= 7f, "ink on the marker")
            assertTrue(contrast(FolioColors.Muted, FolioColors.Background) >= 4.5f, "muted on background, dark=$dark")
            for (dot in listOf(FolioColors.Online, FolioColors.Offline)) for (surface in listOf(FolioColors.Sidebar, FolioColors.Surface)) assertTrue(contrast(dot, surface) >= 3f, "connection dot, dark=$dark")
        }
    }

    @Test
    fun everyTokenChangesWithTheTheme() {
        fun tokens() = listOf(FolioColors.Background, FolioColors.Sidebar, FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.Tile,
            FolioColors.AccentSoft, FolioColors.Desk, FolioColors.Well, FolioColors.Ink, FolioColors.Muted, FolioColors.Hairline, FolioColors.Line, FolioColors.ChromeLine, FolioColors.Online, FolioColors.Offline)
        FolioColors.dark = false; val light = tokens()
        FolioColors.dark = true; val dark = tokens()
        light.indices.forEach { assertNotEquals(light[it], dark[it], "token $it is the same in both themes") }
    }

    private fun channel(v: Float) = if (v <= .03928f) v / 12.92f else ((v + .055f) / 1.055f).toDouble().pow(2.4).toFloat()
    private fun luminance(c: Color) = .2126f * channel(c.red) + .7152f * channel(c.green) + .0722f * channel(c.blue)
    private fun contrast(a: Color, b: Color): Float { val x = luminance(a); val y = luminance(b); return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f) }
}
