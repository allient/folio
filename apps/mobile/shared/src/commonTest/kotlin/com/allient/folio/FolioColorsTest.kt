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
    @AfterTest fun back() { FolioColors.dark = false; FolioColors.darkBackground = DarkBackground.Folio }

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
        for (surface in listOf(FolioColors.Background, FolioColors.Sheet, FolioColors.Sidebar, FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.Tile, FolioColors.Desk, FolioColors.Well))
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
            assertTrue(contrast(FolioColors.Muted, FolioColors.Sheet) >= 4.5f, "muted on the sheet, dark=$dark")
            assertTrue(contrast(FolioColors.Muted, FolioColors.Background) >= 4.5f, "muted on background, dark=$dark")
            for (dot in listOf(FolioColors.Online, FolioColors.Offline)) for (surface in listOf(FolioColors.Sidebar, FolioColors.Surface)) assertTrue(contrast(dot, surface) >= 3f, "connection dot, dark=$dark")
        }
    }

    /** Every pair of text and fill the dialogs and panels use must be readable, whichever theme shows them (issue #51). */
    @Test
    fun dialogsAndPanelsAreReadableInBothThemes() {
        for (dark in listOf(false, true)) {
            FolioColors.dark = dark
            val panels = listOf(FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.AccentSoft) +
                com.allient.folio.home.AccentPresets.flatMap { folioColorScheme(it, dark).run { listOf(surfaceContainer, surfaceContainerHigh) } }
            for (panel in panels) {
                assertTrue(contrast(FolioColors.Ink, panel) >= 7f, "ink on $panel, dark=$dark")
                assertTrue(contrast(FolioColors.SageText, panel) >= 4.5f, "sage text on $panel, dark=$dark")
                assertTrue(contrast(FolioColors.Danger, panel) >= 4.5f, "danger on $panel, dark=$dark")
                assertTrue(contrast(FolioColors.SwatchChosen, panel) >= 3f, "chosen swatch on $panel, dark=$dark")
                assertTrue(contrast(FolioColors.ToolEdge, panel) >= 4.5f, "pen outline on $panel, dark=$dark")
            }
            for (preset in com.allient.folio.home.AccentPresets) folioColorScheme(preset, dark).run {
                assertTrue(contrast(primary, surfaceContainerHigh) >= 2.8f, "${preset.id} text button, dark=$dark: ${contrast(primary, surfaceContainerHigh)}")
                assertTrue(contrast(onPrimary, primary) >= 2.8f, "${preset.id} button, dark=$dark: ${contrast(onPrimary, primary)}")
            }
            assertTrue(contrast(FolioColors.Recording, FolioColors.Surface) >= 4.5f, "recording, dark=$dark")
            assertTrue(contrast(FolioColors.OnAccent, FolioColors.DangerStrong) >= 4.5f, "delete button, dark=$dark")
            assertTrue(contrast(FolioColors.OnInkAccent, FolioColors.Ink) >= 4.5f, "update bar, dark=$dark")
            assertTrue(contrast(FolioColors.Ink, FolioColors.FavouriteSoft) >= 7f, "favourite, dark=$dark")
        }
    }

    /** Whatever background is chosen, text, accents and lines must stay readable on every surface derived from it. */
    @Test
    fun everyDarkBackgroundKeepsItsTextReadable() {
        val own = listOf(0xFFFFFFFF, 0xFFFF0000, 0xFF0000FF, 0xFF00FF00, 0xFFFFEE00, 0xFF402060, 0xFF2A2A2A).map { DarkBackground.own(it.toInt()) }
        FolioColors.dark = true
        for (id in DarkBackground.presets.map { it.first } + own) {
            assertEquals(id, DarkBackground.known(id))
            FolioColors.darkBackground = DarkBackground.colour(id)
            assertEquals(DarkBackground.colour(id), FolioColors.Background)
            assertNotEquals(FolioColors.Background, FolioColors.Well, "a chosen row on $id")
            assertNotEquals(FolioColors.Background, FolioColors.Surface, "a card on $id")
            val panels = listOf(FolioColors.Background, FolioColors.Sheet, FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.Tile, FolioColors.Well)
            for (panel in panels) {
                assertTrue(contrast(FolioColors.Ink, panel) >= 7f, "ink on $id: ${contrast(FolioColors.Ink, panel)}")
                assertTrue(contrast(FolioColors.Muted, panel) >= 4.5f, "muted on $id: ${contrast(FolioColors.Muted, panel)}")
                assertTrue(contrast(FolioColors.Danger, panel) >= 4.5f, "danger on $id")
            }
            for (preset in com.allient.folio.home.AccentPresets) folioColorScheme(preset, true).run {
                assertTrue(contrast(primary, surfaceContainerHigh) >= 2.8f, "${preset.id} on $id: ${contrast(primary, surfaceContainerHigh)}")
            }
        }
    }

    @Test
    fun aBackgroundNobodyKnowsIsFolios() {
        for (stored in listOf(null, "", "purple", "#12", "#GGGGGG")) assertEquals(DarkBackground.DEFAULT, DarkBackground.known(stored))
        assertEquals("#000000", DarkBackground.own(0xFF000000.toInt()))
        assertEquals("#101820", DarkBackground.own(0xFF101820.toInt()), "a dark colour is kept as picked")
    }

    /** A role the scheme leaves out is Material's own purple: the reader's tab strip was. */
    @Test
    fun noRoleIsMaterialsOwn() {
        for (dark in listOf(false, true)) {
            FolioColors.dark = dark
            val own = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()
            fun androidx.compose.material3.ColorScheme.roles() = mapOf("primary" to primary, "primaryContainer" to primaryContainer, "onPrimaryContainer" to onPrimaryContainer,
                "inversePrimary" to inversePrimary, "secondary" to secondary, "secondaryContainer" to secondaryContainer, "onSecondaryContainer" to onSecondaryContainer,
                "tertiary" to tertiary, "tertiaryContainer" to tertiaryContainer, "onTertiaryContainer" to onTertiaryContainer, "background" to background, "onBackground" to onBackground,
                "surface" to surface, "onSurface" to onSurface, "surfaceVariant" to surfaceVariant, "onSurfaceVariant" to onSurfaceVariant, "surfaceTint" to surfaceTint,
                "inverseSurface" to inverseSurface, "inverseOnSurface" to inverseOnSurface, "errorContainer" to errorContainer, "outline" to outline, "outlineVariant" to outlineVariant,
                "surfaceBright" to surfaceBright, "surfaceDim" to surfaceDim, "surfaceContainer" to surfaceContainer, "surfaceContainerHigh" to surfaceContainerHigh,
                "surfaceContainerHighest" to surfaceContainerHighest, "surfaceContainerLow" to surfaceContainerLow)
            val material = own.roles()
            assertEquals(emptyList(), folioColorScheme(com.allient.folio.home.AccentPresets.first(), dark).roles().filter { (role, colour) -> material[role] == colour }.keys.toList(), "dark=$dark")
        }
    }

    @Test
    fun everyTokenChangesWithTheTheme() {
        fun tokens() = listOf(FolioColors.Background, FolioColors.Sheet, FolioColors.Sidebar, FolioColors.Surface, FolioColors.SurfaceRaised, FolioColors.Tile,
            FolioColors.AccentSoft, FolioColors.Desk, FolioColors.Well, FolioColors.Ink, FolioColors.Muted, FolioColors.Hairline, FolioColors.Line, FolioColors.ChromeLine, FolioColors.Online, FolioColors.Offline,
            FolioColors.Disabled, FolioColors.ToolEdge, FolioColors.HolderTop, FolioColors.HolderFront, FolioColors.HolderHole, FolioColors.HolderEdge, FolioColors.SwatchLine, FolioColors.SwatchChosen, FolioColors.PageFrame, FolioColors.PageFrameStrong, FolioColors.SageText,
            FolioColors.OnInkAccent, FolioColors.DangerStrong, FolioColors.Recording, FolioColors.Attention, FolioColors.Idle, FolioColors.FavouriteSoft)
        FolioColors.dark = false; val light = tokens()
        FolioColors.dark = true; val dark = tokens()
        light.indices.forEach { assertNotEquals(light[it], dark[it], "token $it is the same in both themes") }
    }

    private fun channel(v: Float) = if (v <= .03928f) v / 12.92f else ((v + .055f) / 1.055f).toDouble().pow(2.4).toFloat()
    private fun luminance(c: Color) = .2126f * channel(c.red) + .7152f * channel(c.green) + .0722f * channel(c.blue)
    private fun contrast(a: Color, b: Color): Float { val x = luminance(a); val y = luminance(b); return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f) }
}
