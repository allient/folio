package com.allient.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * The one place that defines the colours of Folio's interface, light and dark side by side. A screen never writes a
 * chrome colour of its own: it reads a token from here (or `MaterialTheme.colorScheme`, which [folioColorScheme] builds
 * from the same tokens), so the Theme preference (System, Light, Dark) reaches everything at once.
 *
 * Each token is a getter that reads [dark], which is Compose state: composition and draw code that read a token are
 * redrawn when the theme changes. [FolioTheme] sets [dark] from the Theme preference and the device setting.
 *
 * What does NOT turn dark: page paper, templates, ink and brush colours, picture content, exports and thumbnails of a
 * page (the person's work stays as made); only the chrome around the page changes. Those colours stay where they are
 * (`PaperTemplates`, `PagePaper`, `BrushStyle`…), never here.
 *
 * To add a colour: add a token below with both values, use it, and never a literal `Color(0xFF…)` or `Color.White`
 * for a surface or text in a screen. See `docs/architecture/theming.md`.
 */
object FolioColors {
    /** True while the dark theme is showing. */
    var dark by mutableStateOf(false)

    private fun pick(light: Long, dark: Long) = Color(if (this.dark) dark else light)

    // Only paper is white. Everything around it is one neutral grey desk (charcoal in the dark theme), so pages, covers and
    // pens carry the colour. The accent is lifted a little in the dark theme so sage reads on it.

    // ---- Surfaces
    /** Screen background (the library, preferences, the area behind sheets). */
    val Background: Color get() = pick(0xFFECEEEF, 0xFF17191B)
    /** Sidebar and navigation backgrounds. */
    val Sidebar: Color get() = pick(0xFFECEEEF, 0xFF17191B)
    /** Cards, sheets, dialogs, panels, menus: white in the light theme, a lighter charcoal in the dark one. */
    val Surface: Color get() = if (dark) Color(0xFF232629) else Color.White
    /** A panel one step above [Surface] (a field, a chip, a pressed row). */
    val SurfaceRaised: Color get() = pick(0xFFF3F4F5, 0xFF2B2E31)
    /** The tile behind a folder, book or template thumbnail. */
    val Tile: Color get() = pick(0xFFDEE2E4, 0xFF2B2E31)
    /** Tint of the accent used for selected rows and soft buttons when the preset's own tint is not at hand. */
    val AccentSoft: Color get() = pick(0xFFE3EFEA, 0xFF213B35)
    /** The grey desk around a notebook page (the page itself is never this). */
    val Desk: Color get() = pick(0xFFECEEEF, 0xFF17191B)

    /** A chosen row or a pressed key set into the desk. */
    val Well: Color get() = pick(0xFFDDE1E2, 0xFF0F1112)
    /** The marker yellow that means "you are here": the page a book is open at, the minute a session is in. Paper, so the same in both themes. */
    val Marker = Color(0xFFFFD43B)
    val OnMarker = Color(0xFF1E2B28)

    // ---- Text and icons
    val Ink: Color get() = pick(0xFF1E2B28, 0xFFF0F1F1)
    val Muted: Color get() = pick(0xFF505A5C, 0xFFA9AFB2)
    /** Secondary text and icons in the editor and reader chrome. */
    val ChromeMuted: Color get() = pick(0xFF5F696B, 0xFFA9AFB2)
    /** Text and icons on the accent colour. */
    val OnAccent: Color get() = Color.White

    // ---- Lines
    val Hairline: Color get() = pick(0xFFDADEE0, 0xFF33373A)
    /** Borders stronger than [Hairline]. */
    val Line: Color get() = pick(0xFFBFC6C8, 0xFF4A4F53)
    /** Dividers and outlines in the editor and reader chrome. */
    val ChromeLine: Color get() = pick(0xFFDADEE0, 0xFF33373A)

    // ---- Accent
    /** The accent preset's colour as it is shown: lifted a little in the dark theme so it reads on dark surfaces. */
    fun accent(base: Color): Color = if (dark) androidx.compose.ui.graphics.lerp(base, Color.White, .2f) else base
    /** Sage for chrome that is not tied to the chosen accent (selected checks, the add-page arrow). */
    val Sage: Color get() = if (dark) Color(0xFF4F9A86) else Color(0xFF2F7A68)
    /** Darker sage for primary buttons in the editor chrome. */
    val SageStrong: Color get() = if (dark) Color(0xFF3F8F7A) else Color(0xFF287463)

    // ---- Status
    val Danger: Color get() = pick(0xFFB3261E, 0xFFF2B8B5)
    /** The dot beside “Connected” and “Disconnected”. Never alone: the word says it too. */
    val Online: Color get() = pick(0xFF1E8E3E, 0xFF5BC27A)
    val Offline: Color get() = pick(0xFFC5221F, 0xFFF0736A)
    /** Error banners. */
    val DangerContainer: Color get() = pick(0xFFFCEAE7, 0xFF402725)
    val OnDangerContainer: Color get() = pick(0xFF8A2A1D, 0xFFF2B8B5)
    /** Notices that warn without being errors. */
    val WarningContainer: Color get() = pick(0xFFFFF4D6, 0xFF3B3419)
    /** Selection frames and handles on a page: readable on white paper and on dark paper alike, so it does not change. */
    val Selection = Color(0xFF376CB1)
}
